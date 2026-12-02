use std::ffi::c_void;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicU8, Ordering};
use std::sync::Mutex;

use lunar_dsp::analyzer::{AwarenessDetector, AwarenessState, SPECTRUM_BANDS};
use lunar_dsp::crossfade::equal_power_gains;
use lunar_dsp::{DspParams, LunarDspChain, SpatialMode};
use ringbuf::traits::{Consumer, Observer, Producer, Split};
use ringbuf::{HeapCons, HeapProd, HeapRb};

use crate::aaudio::{AAudioHandle, AAUDIO_CALLBACK_RESULT_CONTINUE};

const RING_BUFFER_SAMPLES: usize = 48_000 * 2 * 6; // ~6 seconds stereo @ 48 kHz
const RENDER_SCRATCH_MAX: usize = 4096 * 2;

pub struct SharedControls {
    pub playing: AtomicBool,
    pub active_deck: AtomicU8, // 0 = A, 1 = B
    pub crossfade_active: AtomicBool,
    pub crossfade_pos_frames: AtomicU64,
    pub crossfade_total_frames: AtomicU64,
    pub auto_hd: AtomicBool,
    pub spatial_mode: AtomicU8,
    pub vocal_mode: AtomicBool,
    pub master_gain_bits: AtomicU32,
    pub duck_gain_bits: AtomicU32,
    pub spectrum_bits: [AtomicU32; SPECTRUM_BANDS],
    pub frames_rendered: AtomicU64,
}

impl SharedControls {
    pub fn new() -> Self {
        Self {
            playing: AtomicBool::new(false),
            active_deck: AtomicU8::new(0),
            crossfade_active: AtomicBool::new(false),
            crossfade_pos_frames: AtomicU64::new(0),
            crossfade_total_frames: AtomicU64::new(48_000 * 3),
            auto_hd: AtomicBool::new(true),
            spatial_mode: AtomicU8::new(0),
            vocal_mode: AtomicBool::new(false),
            master_gain_bits: AtomicU32::new(1.0_f32.to_bits()),
            duck_gain_bits: AtomicU32::new(1.0_f32.to_bits()),
            spectrum_bits: std::array::from_fn(|_| AtomicU32::new(0.0_f32.to_bits())),
            frames_rendered: AtomicU64::new(0),
        }
    }

    pub fn dsp_params(&self) -> DspParams {
        DspParams {
            auto_hd: self.auto_hd.load(Ordering::Relaxed),
            spatial_mode: SpatialMode::from_u8(self.spatial_mode.load(Ordering::Relaxed)),
            vocal_mode: self.vocal_mode.load(Ordering::Relaxed),
            master_gain: f32::from_bits(self.master_gain_bits.load(Ordering::Relaxed)),
            duck_gain: f32::from_bits(self.duck_gain_bits.load(Ordering::Relaxed)),
        }
    }
}

pub struct RenderState {
    pub controls: &'static SharedControls,
    pub cons_a: HeapCons<f32>,
    pub cons_b: HeapCons<f32>,
    pub dsp: LunarDspChain,
    pub scratch_a: Vec<f32>,
    pub scratch_b: Vec<f32>,
    pub mix_buf: Vec<f32>,
}

impl RenderState {
    pub fn render_stereo(&mut self, output: &mut [f32]) {
        let samples = output.len();
        if !self.controls.playing.load(Ordering::Relaxed) {
            output.fill(0.0);
            return;
        }

        if self.mix_buf.len() < samples {
            output.fill(0.0);
            return;
        }

        let frames = samples / 2;
        let active = self.controls.active_deck.load(Ordering::Relaxed);
        let crossfading = self.controls.crossfade_active.load(Ordering::Relaxed);

        if crossfading {
            let total = self.controls.crossfade_total_frames.load(Ordering::Relaxed).max(1);
            let mut pos = self.controls.crossfade_pos_frames.load(Ordering::Relaxed);

            let read_a = self.cons_a.pop_slice(&mut self.scratch_a[..samples]);
            self.scratch_a[read_a..samples].fill(0.0);
            let read_b = self.cons_b.pop_slice(&mut self.scratch_b[..samples]);
            self.scratch_b[read_b..samples].fill(0.0);

            for f in 0..frames {
                let t = (pos as f32 / total as f32).clamp(0.0, 1.0);
                let (g_out, g_in) = equal_power_gains(t);
                let (ga, gb) = if active == 0 { (g_out, g_in) } else { (g_in, g_out) };
                let i = f * 2;
                self.mix_buf[i] = self.scratch_a[i] * ga + self.scratch_b[i] * gb;
                self.mix_buf[i + 1] = self.scratch_a[i + 1] * ga + self.scratch_b[i + 1] * gb;
                pos += 1;
            }

            if pos >= total {
                self.controls.active_deck.store(if active == 0 { 1 } else { 0 }, Ordering::Relaxed);
                self.controls.crossfade_active.store(false, Ordering::Relaxed);
                self.controls.crossfade_pos_frames.store(0, Ordering::Relaxed);
                if active == 0 {
                    self.cons_a.clear();
                } else {
                    self.cons_b.clear();
                }
            } else {
                self.controls.crossfade_pos_frames.store(pos, Ordering::Relaxed);
            }
        } else {
            let cons = if active == 0 { &mut self.cons_a } else { &mut self.cons_b };
            let read = cons.pop_slice(&mut self.mix_buf[..samples]);
            self.mix_buf[read..samples].fill(0.0);
        }

        let params = self.controls.dsp_params();
        self.dsp.process_stereo_interleaved(&mut self.mix_buf[..samples], params);
        output.copy_from_slice(&self.mix_buf[..samples]);

        let bands = self.dsp.spectrum_bands();
        for (i, &val) in bands.iter().enumerate() {
            self.controls.spectrum_bits[i].store(val.to_bits(), Ordering::Relaxed);
        }
        self.controls.frames_rendered.fetch_add(frames as u64, Ordering::Relaxed);
    }
}

pub struct LunarAudioEngine {
    pub sample_rate: u32,
    pub controls: *mut SharedControls,
    pub prod_a: Mutex<HeapProd<f32>>,
    pub prod_b: Mutex<HeapProd<f32>>,
    pub render_mutex: *mut Mutex<RenderState>,
    pub aaudio: Mutex<Option<AAudioHandle>>,
    pub awareness: Mutex<AwarenessDetector>,
    pub using_aaudio: AtomicBool,
}

unsafe impl Send for LunarAudioEngine {}
unsafe impl Sync for LunarAudioEngine {}

extern "C" fn aaudio_callback(
    _stream: *mut c_void,
    user_data: *mut c_void,
    audio_data: *mut c_void,
    num_frames: i32,
) -> i32 {
    if user_data.is_null() || audio_data.is_null() || num_frames <= 0 {
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    let total_samples = (num_frames as usize) * 2;
    let out_slice = unsafe { std::slice::from_raw_parts_mut(audio_data as *mut f32, total_samples) };
    let mutex = unsafe { &*(user_data as *const Mutex<RenderState>) };
    if let Ok(mut guard) = mutex.try_lock() {
        guard.render_stereo(out_slice);
    } else {
        out_slice.fill(0.0);
    }
    AAUDIO_CALLBACK_RESULT_CONTINUE
}

impl LunarAudioEngine {
    pub fn new(sample_rate: u32) -> Self {
        let rb_a = HeapRb::<f32>::new(RING_BUFFER_SAMPLES);
        let rb_b = HeapRb::<f32>::new(RING_BUFFER_SAMPLES);
        let (prod_a, cons_a) = rb_a.split();
        let (prod_b, cons_b) = rb_b.split();

        let controls_ptr = Box::into_raw(Box::new(SharedControls::new()));
        let controls_ref: &'static SharedControls = unsafe { &*controls_ptr };

        let render_mutex_ptr = Box::into_raw(Box::new(Mutex::new(RenderState {
            controls: controls_ref,
            cons_a,
            cons_b,
            dsp: LunarDspChain::new(sample_rate),
            scratch_a: vec![0.0; RENDER_SCRATCH_MAX],
            scratch_b: vec![0.0; RENDER_SCRATCH_MAX],
            mix_buf: vec![0.0; RENDER_SCRATCH_MAX],
        })));

        let aaudio_res = unsafe {
            AAudioHandle::open(sample_rate, 2, aaudio_callback, render_mutex_ptr as *mut c_void)
        };
        let (aaudio_opt, actual_rate, is_aaudio) = match aaudio_res {
            Ok(handle) if handle.is_float && handle.channels == 2 => {
                let r = handle.sample_rate;
                if r != sample_rate {
                    unsafe {
                        if let Ok(mut guard) = (*render_mutex_ptr).lock() {
                            guard.dsp = LunarDspChain::new(r);
                        }
                    }
                }
                (Some(handle), r, true)
            }
            _ => (None, sample_rate, false),
        };

        Self {
            sample_rate: actual_rate,
            controls: controls_ptr,
            prod_a: Mutex::new(prod_a),
            prod_b: Mutex::new(prod_b),
            render_mutex: render_mutex_ptr,
            aaudio: Mutex::new(aaudio_opt),
            awareness: Mutex::new(AwarenessDetector::new(16_000.0)),
            using_aaudio: AtomicBool::new(is_aaudio),
        }
    }

    pub fn controls(&self) -> &SharedControls {
        unsafe { &*self.controls }
    }

    pub fn set_playing(&self, play: bool) {
        self.controls().playing.store(play, Ordering::Relaxed);
        if let Ok(guard) = self.aaudio.lock() {
            if let Some(ref handle) = *guard {
                if play {
                    handle.start();
                } else {
                    handle.pause();
                }
            }
        }
    }

    pub fn write_pcm_i16(&self, deck: u8, pcm: &[i16]) -> usize {
        let mut prod = if deck == 0 {
            self.prod_a.lock().unwrap()
        } else {
            self.prod_b.lock().unwrap()
        };
        let mut written = 0usize;
        let inv = 1.0_f32 / 32768.0_f32;
        for &s in pcm {
            if prod.try_push(s as f32 * inv).is_ok() {
                written += 1;
            } else {
                break;
            }
        }
        written
    }

    pub fn available_write_samples(&self, deck: u8) -> usize {
        let prod = if deck == 0 {
            self.prod_a.lock().unwrap()
        } else {
            self.prod_b.lock().unwrap()
        };
        prod.vacant_len()
    }

    pub fn buffered_samples(&self, deck: u8) -> usize {
        let prod = if deck == 0 {
            self.prod_a.lock().unwrap()
        } else {
            self.prod_b.lock().unwrap()
        };
        prod.occupied_len()
    }

    pub fn clear_deck(&self, deck: u8) {
        let mutex = unsafe { &*self.render_mutex };
        if let Ok(mut guard) = mutex.lock() {
            if deck == 0 {
                guard.cons_a.clear();
            } else {
                guard.cons_b.clear();
            }
        }
    }

    pub fn trigger_crossfade(&self, duration_ms: u32) {
        let frames = ((self.sample_rate as u64) * (duration_ms as u64) / 1000).max(1);
        self.controls().crossfade_pos_frames.store(0, Ordering::Relaxed);
        self.controls().crossfade_total_frames.store(frames, Ordering::Relaxed);
        self.controls().crossfade_active.store(true, Ordering::Relaxed);
    }

    pub fn pull_pcm_i16_fallback(&self, out: &mut [i16]) {
        if self.using_aaudio.load(Ordering::Relaxed) {
            out.fill(0);
            return;
        }
        let mut tmp = vec![0.0_f32; out.len()];
        let mutex = unsafe { &*self.render_mutex };
        if let Ok(mut guard) = mutex.lock() {
            guard.render_stereo(&mut tmp);
        }
        for (dst, &src) in out.iter_mut().zip(tmp.iter()) {
            *dst = (src.clamp(-1.0, 1.0) * 32767.0) as i16;
        }
    }

    pub fn analyze_mic_awareness(
        &self,
        samples_i16: &[i16],
        enable_conversation: bool,
        enable_hazard: bool,
    ) -> (AwarenessState, f32) {
        let mut floats = Vec::with_capacity(samples_i16.len());
        let inv = 1.0_f32 / 32768.0_f32;
        for &s in samples_i16 {
            floats.push(s as f32 * inv);
        }
        let mut det = self.awareness.lock().unwrap();
        let res = det.analyze_frame(&floats, enable_conversation, enable_hazard);
        self.controls().duck_gain_bits.store(res.1.to_bits(), Ordering::Relaxed);
        res
    }
}

impl Drop for LunarAudioEngine {
    fn drop(&mut self) {
        if let Ok(mut guard) = self.aaudio.lock() {
            *guard = None;
        }
        if !self.render_mutex.is_null() {
            unsafe {
                drop(Box::from_raw(self.render_mutex));
            }
            self.render_mutex = std::ptr::null_mut();
        }
        if !self.controls.is_null() {
            unsafe {
                drop(Box::from_raw(self.controls));
            }
            self.controls = std::ptr::null_mut();
        }
    }
}
