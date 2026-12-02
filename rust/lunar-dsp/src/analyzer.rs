use std::f32::consts::PI;
use crate::biquad::Biquad;

pub const SPECTRUM_BANDS: usize = 24;
const FFT_SIZE: usize = 256;

/// Zero-allocation 24-band real-time FFT spectrum analyzer for glassmorphic UI visualizers.
pub struct SpectrumAnalyzer {
    ring: [f32; FFT_SIZE],
    ring_idx: usize,
    samples_since_fft: usize,
    window: [f32; FFT_SIZE],
    re: [f32; FFT_SIZE],
    im: [f32; FFT_SIZE],
    bands: [f32; SPECTRUM_BANDS],
    sample_rate: f32,
}

impl SpectrumAnalyzer {
    pub fn new(sample_rate: f32) -> Self {
        let mut window = [0.0_f32; FFT_SIZE];
        for i in 0..FFT_SIZE {
            window[i] = 0.5 * (1.0 - (2.0 * PI * i as f32 / (FFT_SIZE - 1) as f32).cos());
        }
        Self {
            ring: [0.0; FFT_SIZE],
            ring_idx: 0,
            samples_since_fft: 0,
            window,
            re: [0.0; FFT_SIZE],
            im: [0.0; FFT_SIZE],
            bands: [0.0; SPECTRUM_BANDS],
            sample_rate: sample_rate.max(8000.0),
        }
    }

    pub fn reset(&mut self) {
        self.ring.fill(0.0);
        self.bands.fill(0.0);
        self.ring_idx = 0;
        self.samples_since_fft = 0;
    }

    #[inline(always)]
    pub fn push_mono(&mut self, sample: f32) {
        self.ring[self.ring_idx] = sample;
        self.ring_idx = (self.ring_idx + 1) % FFT_SIZE;
        self.samples_since_fft += 1;
        if self.samples_since_fft >= FFT_SIZE {
            self.samples_since_fft = 0;
            self.compute_fft_bands();
        }
    }

    pub fn bands(&self) -> &[f32; SPECTRUM_BANDS] {
        &self.bands
    }

    fn compute_fft_bands(&mut self) {
        for i in 0..FFT_SIZE {
            let src = (self.ring_idx + i) % FFT_SIZE;
            self.re[i] = self.ring[src] * self.window[i];
            self.im[i] = 0.0;
        }

        // Bit-reversal permutation
        let mut j = 0usize;
        for i in 1..FFT_SIZE {
            let mut bit = FFT_SIZE >> 1;
            while j & bit != 0 {
                j ^= bit;
                bit >>= 1;
            }
            j ^= bit;
            if i < j {
                self.re.swap(i, j);
                self.im.swap(i, j);
            }
        }

        // Cooley-Tukey iterative radix-2 FFT
        let mut len = 2usize;
        while len <= FFT_SIZE {
            let half = len >> 1;
            let ang = -2.0 * PI / len as f32;
            let wlen_re = ang.cos();
            let wlen_im = ang.sin();
            for i in (0..FFT_SIZE).step_by(len) {
                let mut w_re = 1.0_f32;
                let mut w_im = 0.0_f32;
                for k in 0..half {
                    let u_re = self.re[i + k];
                    let u_im = self.im[i + k];
                    let v_re = self.re[i + k + half] * w_re - self.im[i + k + half] * w_im;
                    let v_im = self.re[i + k + half] * w_im + self.im[i + k + half] * w_re;
                    self.re[i + k] = u_re + v_re;
                    self.im[i + k] = u_im + v_im;
                    self.re[i + k + half] = u_re - v_re;
                    self.im[i + k + half] = u_im - v_im;

                    let next_re = w_re * wlen_re - w_im * wlen_im;
                    w_im = w_re * wlen_im + w_im * wlen_re;
                    w_re = next_re;
                }
            }
            len <<= 1;
        }

        // Map bins onto 24 logarithmic bands from 45 Hz to 14 kHz
        let bin_hz = self.sample_rate / FFT_SIZE as f32;
        let min_f = 45.0_f32;
        let max_f = 14_000.0_f32.min(self.sample_rate * 0.45);
        let ratio = (max_f / min_f).powf(1.0 / SPECTRUM_BANDS as f32);

        for b in 0..SPECTRUM_BANDS {
            let f_lo = min_f * ratio.powi(b as i32);
            let f_hi = min_f * ratio.powi((b + 1) as i32);
            let bin_lo = ((f_lo / bin_hz).floor() as usize).clamp(1, FFT_SIZE / 2 - 1);
            let bin_hi = ((f_hi / bin_hz).ceil() as usize).clamp(bin_lo, FFT_SIZE / 2 - 1);

            let mut max_mag = 0.0_f32;
            for bin in bin_lo..=bin_hi {
                let mag = (self.re[bin] * self.re[bin] + self.im[bin] * self.im[bin]).sqrt()
                    / (FFT_SIZE as f32 * 0.5);
                max_mag = max_mag.max(mag);
            }
            // Convert to perceptually scaled 0..1 bar height
            let db = 20.0 * (max_mag + 1e-6).log10();
            let norm = ((db + 54.0) / 48.0).clamp(0.0, 1.0);
            self.bands[b] = self.bands[b] * 0.55 + norm * 0.45;
        }
    }
}

/// RAM-only acoustic detector for Conversation Awareness & Hazard Alert Ducking.
/// Processes 16 kHz mono mic frames strictly in memory; zero audio is ever saved.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum AwarenessState {
    Clear,
    SpeechDetected,
    HazardSpike,
}

pub struct AwarenessDetector {
    speech_bpf: Biquad,
    horn_bpf: Biquad,
    noise_floor: f32,
    speech_hold_frames: u32,
    hazard_hold_frames: u32,
    hold_duration_frames: u32,
}

impl AwarenessDetector {
    pub fn new(sample_rate: f32) -> Self {
        let fs = sample_rate.max(8000.0);
        Self {
            speech_bpf: Biquad::band_pass(fs, 1100.0, 0.75), // ~300 Hz - 3 kHz vocal core
            horn_bpf: Biquad::band_pass(fs, 2600.0, 1.8),    // piercing horn/siren band
            noise_floor: 0.004,
            speech_hold_frames: 0,
            hazard_hold_frames: 0,
            // ~2.4s hangover at 20 ms buffers = 120 frames
            hold_duration_frames: 120,
        }
    }

    pub fn reset(&mut self) {
        self.speech_bpf.reset();
        self.horn_bpf.reset();
        self.noise_floor = 0.004;
        self.speech_hold_frames = 0;
        self.hazard_hold_frames = 0;
    }

    /// Evaluates one short RAM-only mic buffer (e.g. 320 samples @ 16 kHz = 20 ms)
    /// and returns `(AwarenessState, recommended_duck_gain)`.
    pub fn analyze_frame(
        &mut self,
        mono_samples: &[f32],
        enable_conversation: bool,
        enable_hazard: bool,
    ) -> (AwarenessState, f32) {
        if mono_samples.is_empty() || (!enable_conversation && !enable_hazard) {
            return (AwarenessState::Clear, 1.0);
        }

        let mut total_sq = 0.0_f32;
        let mut speech_sq = 0.0_f32;
        let mut horn_sq = 0.0_f32;
        let mut zcr_count = 0u32;
        let mut prev = mono_samples[0];

        for &s in mono_samples {
            total_sq += s * s;
            let sp = self.speech_bpf.process_sample(0, s);
            let hr = self.horn_bpf.process_sample(0, s);
            speech_sq += sp * sp;
            horn_sq += hr * hr;
            if (s >= 0.0 && prev < 0.0) || (s < 0.0 && prev >= 0.0) {
                zcr_count += 1;
            }
            prev = s;
        }

        let n = mono_samples.len() as f32;
        let rms = (total_sq / n).sqrt();
        let speech_rms = (speech_sq / n).sqrt();
        let horn_rms = (horn_sq / n).sqrt();
        let zcr = zcr_count as f32 / n;

        // Track quiet ambient floor slowly
        if rms < self.noise_floor * 1.4 {
            self.noise_floor = self.noise_floor * 0.92 + rms.max(0.001) * 0.08;
        } else {
            self.noise_floor = self.noise_floor * 0.996 + rms * 0.004;
        }

        let speech_ratio = speech_rms / (rms + 1e-5);
        let speech_hit = enable_conversation
            && speech_rms > (self.noise_floor * 3.1).max(0.022)
            && speech_ratio > 0.42
            && zcr < 0.32;

        let hazard_hit = enable_hazard
            && horn_rms > (self.noise_floor * 5.2).max(0.065)
            && (horn_rms / (rms + 1e-5)) > 0.48;

        if hazard_hit {
            self.hazard_hold_frames = self.hold_duration_frames / 2;
        } else if self.hazard_hold_frames > 0 {
            self.hazard_hold_frames -= 1;
        }

        if speech_hit {
            self.speech_hold_frames = self.hold_duration_frames;
        } else if self.speech_hold_frames > 0 {
            self.speech_hold_frames -= 1;
        }

        if self.hazard_hold_frames > 0 {
            (AwarenessState::HazardSpike, 0.10)
        } else if self.speech_hold_frames > 0 {
            (AwarenessState::SpeechDetected, 0.13)
        } else {
            (AwarenessState::Clear, 1.0)
        }
    }
}
