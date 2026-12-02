mod aaudio;
mod engine;

use std::sync::{Mutex, OnceLock};
use std::sync::atomic::Ordering;

use engine::LunarAudioEngine;
use jni::objects::{JClass, JFloatArray, JShortArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, JNI_TRUE};
use jni::JNIEnv;
use lunar_brain::{LunarBrain, PlaceholderBrain, TelemetrySignal};
use lunar_dsp::analyzer::{AwarenessState, SPECTRUM_BANDS};
use lunar_dsp::crossfade::trim_silence_bounds;

static ENGINE: OnceLock<Mutex<Option<LunarAudioEngine>>> = OnceLock::new();
static BRAIN_SLOT: OnceLock<Mutex<PlaceholderBrain>> = OnceLock::new();

fn engine_lock() -> &'static Mutex<Option<LunarAudioEngine>> {
    ENGINE.get_or_init(|| Mutex::new(None))
}

fn brain_lock() -> &'static Mutex<PlaceholderBrain> {
    BRAIN_SLOT.get_or_init(|| Mutex::new(PlaceholderBrain::default()))
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeInit(
    _env: JNIEnv,
    _class: JClass,
    sample_rate: jint,
) -> jboolean {
    let engine = LunarAudioEngine::new(sample_rate.max(8000) as u32);
    let using_aaudio = engine.using_aaudio.load(Ordering::Relaxed);
    *engine_lock().lock().unwrap() = Some(engine);
    if using_aaudio { JNI_TRUE } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeGetSampleRate(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    let guard = engine_lock().lock().unwrap();
    guard.as_ref().map(|e| e.sample_rate as jint).unwrap_or(48_000)
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeSetPlaying(
    _env: JNIEnv,
    _class: JClass,
    playing: jboolean,
) {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.set_playing(playing != 0);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeWritePcmI16(
    env: JNIEnv,
    _class: JClass,
    deck: jint,
    pcm: JShortArray,
    length: jint,
) -> jint {
    let len = length.max(0) as usize;
    if len == 0 {
        return 0;
    }
    let mut buf = vec![0_i16; len];
    if env.get_short_array_region(&pcm, 0, &mut buf).is_err() {
        return 0;
    }
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.write_pcm_i16(deck as u8, &buf) as jint
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeAvailableWriteSamples(
    _env: JNIEnv,
    _class: JClass,
    deck: jint,
) -> jint {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.available_write_samples(deck as u8) as jint
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeBufferedSamples(
    _env: JNIEnv,
    _class: JClass,
    deck: jint,
) -> jint {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.buffered_samples(deck as u8) as jint
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeSwitchDeckImmediate(
    _env: JNIEnv,
    _class: JClass,
    deck: jint,
) {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.controls().crossfade_active.store(false, Ordering::Relaxed);
        e.controls().active_deck.store((deck & 1) as u8, Ordering::Relaxed);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeClearDeck(
    _env: JNIEnv,
    _class: JClass,
    deck: jint,
) {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.clear_deck((deck & 1) as u8);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeTriggerCrossfade(
    _env: JNIEnv,
    _class: JClass,
    duration_ms: jint,
) {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.trigger_crossfade(duration_ms.max(100) as u32);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeSetDspConfig(
    _env: JNIEnv,
    _class: JClass,
    auto_hd: jboolean,
    spatial_mode: jint,
    vocal_mode: jboolean,
    master_gain: jfloat,
    duck_gain: jfloat,
) {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        let c = e.controls();
        c.auto_hd.store(auto_hd != 0, Ordering::Relaxed);
        c.spatial_mode.store(spatial_mode.clamp(0, 2) as u8, Ordering::Relaxed);
        c.vocal_mode.store(vocal_mode != 0, Ordering::Relaxed);
        c.master_gain_bits.store(master_gain.clamp(0.0, 1.5).to_bits(), Ordering::Relaxed);
        c.duck_gain_bits.store(duck_gain.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeSetDuckGain(
    _env: JNIEnv,
    _class: JClass,
    duck_gain: jfloat,
) {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.controls()
            .duck_gain_bits
            .store(duck_gain.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativePullAudioFallback(
    env: JNIEnv,
    _class: JClass,
    out: JShortArray,
    length: jint,
) {
    let len = length.max(0) as usize;
    if len == 0 {
        return;
    }
    let mut buf = vec![0_i16; len];
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.pull_pcm_i16_fallback(&mut buf);
    }
    let _ = env.set_short_array_region(&out, 0, &buf);
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeGetSpectrumBands(
    env: JNIEnv,
    _class: JClass,
    out: JFloatArray,
) {
    let mut vals = [0.0_f32; SPECTRUM_BANDS];
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        let c = e.controls();
        for (i, dst) in vals.iter_mut().enumerate() {
            *dst = f32::from_bits(c.spectrum_bits[i].load(Ordering::Relaxed));
        }
    }
    let _ = env.set_float_array_region(&out, 0, &vals);
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeGetFramesRendered(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        e.controls().frames_rendered.load(Ordering::Relaxed) as jlong
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeAnalyzeMicAwareness(
    env: JNIEnv,
    _class: JClass,
    pcm: JShortArray,
    length: jint,
    enable_conversation: jboolean,
    enable_hazard: jboolean,
) -> jint {
    let len = length.max(0) as usize;
    if len == 0 {
        return 0;
    }
    let mut buf = vec![0_i16; len];
    if env.get_short_array_region(&pcm, 0, &mut buf).is_err() {
        return 0;
    }
    if let Some(ref e) = *engine_lock().lock().unwrap() {
        let (st, _) = e.analyze_mic_awareness(
            &buf,
            enable_conversation != 0,
            enable_hazard != 0,
        );
        match st {
            AwarenessState::Clear => 0,
            AwarenessState::SpeechDetected => 1,
            AwarenessState::HazardSpike => 2,
        }
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeFindSilenceTrimStartMs(
    env: JNIEnv,
    _class: JClass,
    pcm: JShortArray,
    length: jint,
    channels: jint,
    sample_rate: jint,
) -> jint {
    let len = length.max(0) as usize;
    if len == 0 || channels <= 0 || sample_rate <= 0 {
        return 0;
    }
    let mut buf = vec![0_i16; len];
    if env.get_short_array_region(&pcm, 0, &mut buf).is_err() {
        return 0;
    }
    let floats: Vec<f32> = buf.iter().map(|&s| s as f32 / 32768.0).collect();
    let (start_frame, _) = trim_silence_bounds(&floats, channels as usize, sample_rate as u32, -52.0);
    ((start_frame as u64 * 1000) / sample_rate as u64) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeBrainRecordTelemetry(
    mut env: JNIEnv,
    _class: JClass,
    track_id: JString,
    source: JString,
    duration_ms: jlong,
    listened_ms: jlong,
    skip_at_ms: jlong,
    seek_backs: jint,
    seek_forwards: jint,
    search_origin: jboolean,
    manual_queue: jboolean,
) -> jint {
    let tid: String = env.get_string(&track_id).map(|s| s.into()).unwrap_or_default();
    let src: String = env.get_string(&source).map(|s| s.into()).unwrap_or_default();
    let mut brain = brain_lock().lock().unwrap();
    brain.on_telemetry(&TelemetrySignal {
        track_id: tid,
        source: src,
        duration_ms: duration_ms.max(0) as u64,
        listened_ms: listened_ms.max(0) as u64,
        skip_at_ms: if skip_at_ms >= 0 { Some(skip_at_ms as u64) } else { None },
        seek_backs: seek_backs.max(0) as u32,
        seek_forwards: seek_forwards.max(0) as u32,
        search_origin: search_origin != 0,
        manual_queue: manual_queue != 0,
    });
    brain.recorded_signals as jint
}

#[no_mangle]
pub extern "system" fn Java_com_lunar_music_audio_NativeBridge_nativeShutdown(
    _env: JNIEnv,
    _class: JClass,
) {
    *engine_lock().lock().unwrap() = None;
}
