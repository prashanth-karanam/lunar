pub mod analyzer;
pub mod auto_hd;
pub mod biquad;
pub mod crossfade;
pub mod spatial;
pub mod vocal;

use analyzer::{SpectrumAnalyzer, SPECTRUM_BANDS};
use auto_hd::AutoHdProcessor;
pub use spatial::SpatialMode;
use spatial::SpatialProcessor;
use vocal::VocalProcessor;

#[derive(Clone, Copy, Debug)]
pub struct DspParams {
    pub auto_hd: bool,
    pub spatial_mode: SpatialMode,
    pub vocal_mode: bool,
    pub master_gain: f32,
    pub duck_gain: f32,
}

impl Default for DspParams {
    fn default() -> Self {
        Self {
            auto_hd: true,
            spatial_mode: SpatialMode::Off,
            vocal_mode: false,
            master_gain: 1.0,
            duck_gain: 1.0,
        }
    }
}

/// Complete zero-allocation stereo DSP chain for Lunar.
pub struct LunarDspChain {
    sample_rate: f32,
    auto_hd: AutoHdProcessor,
    spatial: SpatialProcessor,
    vocal: VocalProcessor,
    spectrum: SpectrumAnalyzer,
    smoothed_gain: f32,
    gain_smooth_coeff: f32,
}

impl LunarDspChain {
    pub fn new(sample_rate: u32) -> Self {
        let fs = (sample_rate as f32).max(8000.0);
        Self {
            sample_rate: fs,
            auto_hd: AutoHdProcessor::new(fs),
            spatial: SpatialProcessor::new(fs),
            vocal: VocalProcessor::new(fs),
            spectrum: SpectrumAnalyzer::new(fs),
            smoothed_gain: 1.0,
            gain_smooth_coeff: (-1.0 / (0.045 * fs)).exp(), // ~45 ms zipper-free gain ramp
        }
    }

    pub fn sample_rate(&self) -> f32 {
        self.sample_rate
    }

    pub fn reset(&mut self) {
        self.auto_hd.reset();
        self.spatial.reset();
        self.vocal.reset();
        self.spectrum.reset();
        self.smoothed_gain = 1.0;
    }

    pub fn spectrum_bands(&self) -> &[f32; SPECTRUM_BANDS] {
        self.spectrum.bands()
    }

    /// Processes an interleaved stereo float buffer in-place.
    /// Safe to run on an AAudio / Oboe real-time callback thread (zero heap allocations).
    pub fn process_stereo_interleaved(&mut self, buffer: &mut [f32], params: DspParams) {
        let target_gain = (params.master_gain * params.duck_gain).clamp(0.0, 1.5);
        for frame in buffer.chunks_exact_mut(2) {
            let mut l = frame[0];
            let mut r = frame[1];

            if params.vocal_mode {
                (l, r) = self.vocal.process_stereo(l, r);
            } else if params.auto_hd {
                (l, r) = self.auto_hd.process_stereo(l, r);
            }

            if params.spatial_mode != SpatialMode::Off {
                (l, r) = self.spatial.process_stereo(params.spatial_mode, l, r);
            }

            self.smoothed_gain =
                self.gain_smooth_coeff * self.smoothed_gain + (1.0 - self.gain_smooth_coeff) * target_gain;

            l = (l * self.smoothed_gain).clamp(-1.0, 1.0);
            r = (r * self.smoothed_gain).clamp(-1.0, 1.0);

            frame[0] = l;
            frame[1] = r;
            self.spectrum.push_mono(0.5 * (l + r));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dsp_chain_outputs_finite_bounded_audio() {
        let mut chain = LunarDspChain::new(48_000);
        let mut buf = vec![0.0_f32; 4096 * 2];
        for i in 0..4096 {
            let t = i as f32 / 48_000.0;
            let s = 0.4 * (2.0 * std::f32::consts::PI * 440.0 * t).sin()
                + 0.25 * (2.0 * std::f32::consts::PI * 60.0 * t).sin();
            buf[i * 2] = s;
            buf[i * 2 + 1] = s;
        }
        for mode in [SpatialMode::Off, SpatialMode::Mode8D, SpatialMode::Mode16D] {
            let mut copy = buf.clone();
            chain.process_stereo_interleaved(
                &mut copy,
                DspParams {
                    auto_hd: true,
                    spatial_mode: mode,
                    vocal_mode: false,
                    master_gain: 1.0,
                    duck_gain: 1.0,
                },
            );
            assert!(copy.iter().all(|v| v.is_finite() && v.abs() <= 1.0));
            assert!(copy.iter().any(|v| v.abs() > 0.05));
        }
        assert!(chain.spectrum_bands().iter().any(|&b| b > 0.0));
    }

    #[test]
    fn silence_trimmer_strips_leading_and_trailing_dead_air() {
        let sr = 1000;
        let mut pcm = vec![0.0_f32; 2000 * 2];
        for i in 400..1500 {
            pcm[i * 2] = 0.5;
            pcm[i * 2 + 1] = 0.5;
        }
        let (start, end) = crossfade::trim_silence_bounds(&pcm, 2, sr, -52.0);
        assert!(start >= 390 && start <= 410, "start={start}");
        assert!(end >= 1490 && end <= 1510, "end={end}");
    }

    #[test]
    fn equal_power_crossfade_preserves_energy() {
        let (g_out, g_in) = crossfade::equal_power_gains(0.5);
        let power = g_out * g_out + g_in * g_in;
        assert!((power - 1.0).abs() < 1e-5);
    }

    #[test]
    fn awareness_detector_detects_speech_in_ram() {
        let mut det = analyzer::AwarenessDetector::new(16_000.0);
        let quiet = vec![0.001_f32; 320];
        let (st, gain) = det.analyze_frame(&quiet, true, true);
        assert_eq!(st, analyzer::AwarenessState::Clear);
        assert_eq!(gain, 1.0);

        let mut speech = vec![0.0_f32; 320];
        for (i, s) in speech.iter_mut().enumerate() {
            let t = i as f32 / 16_000.0;
            *s = 0.25 * (2.0 * std::f32::consts::PI * 950.0 * t).sin();
        }
        let (st2, gain2) = det.analyze_frame(&speech, true, false);
        assert_eq!(st2, analyzer::AwarenessState::SpeechDetected);
        assert!(gain2 < 0.2);
    }
}
