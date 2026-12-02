use crate::biquad::Biquad;

/// Auto-HD psychoacoustic clarity processor:
/// 1. Subsonic safety HPF (22 Hz)
/// 2. Musical sub-bass warmth (+2.6 dB @ 68 Hz)
/// 3. Vocal & transient clarity lift (+1.6 dB @ 3.2 kHz)
/// 4. Harmonic exciter (high-passed asymmetric soft saturation blended subtly)
/// 5. Gentle glue compressor + soft-clipping peak limiter
pub struct AutoHdProcessor {
    subsonic_hpf: Biquad,
    bass_warmth: Biquad,
    presence_bell: Biquad,
    exciter_hpf: Biquad,
    exciter_dc_block: Biquad,
    envelope: f32,
    attack_coeff: f32,
    release_coeff: f32,
}

impl AutoHdProcessor {
    pub fn new(sample_rate: f32) -> Self {
        let fs = sample_rate.max(8000.0);
        Self {
            subsonic_hpf: Biquad::high_pass(fs, 22.0, 0.707),
            bass_warmth: Biquad::low_shelf(fs, 68.0, 2.6, 0.72),
            presence_bell: Biquad::peaking(fs, 3200.0, 1.6, 0.85),
            exciter_hpf: Biquad::high_pass(fs, 2600.0, 0.707),
            exciter_dc_block: Biquad::high_pass(fs, 120.0, 0.707),
            envelope: 0.0,
            attack_coeff: (-1.0 / (0.008 * fs)).exp(),
            release_coeff: (-1.0 / (0.095 * fs)).exp(),
        }
    }

    pub fn reset(&mut self) {
        self.subsonic_hpf.reset();
        self.bass_warmth.reset();
        self.presence_bell.reset();
        self.exciter_hpf.reset();
        self.exciter_dc_block.reset();
        self.envelope = 0.0;
    }

    #[inline(always)]
    fn harmonic_excite(x: f32) -> f32 {
        // Gentle even + odd harmonic enrichment without harsh clipping
        let driven = x * 1.85;
        let sym = driven.tanh();
        let asym = (driven + 0.14 * driven * driven).clamp(-1.0, 1.0);
        0.55 * sym + 0.45 * asym - x * 0.65
    }

    #[inline(always)]
    pub fn process_stereo(&mut self, l: f32, r: f32) -> (f32, f32) {
        let (l, r) = self.subsonic_hpf.process_stereo(l, r);
        let (wl, wr) = self.bass_warmth.process_stereo(l, r);
        let (pl, pr) = self.presence_bell.process_stereo(wl, wr);

        // Sidechain harmonic exciter on upper mids/highs
        let (hl, hr) = self.exciter_hpf.process_stereo(l, r);
        let ex_l = Self::harmonic_excite(hl);
        let ex_r = Self::harmonic_excite(hr);
        let (ex_l, ex_r) = self.exciter_dc_block.process_stereo(ex_l, ex_r);

        let mixed_l = pl + ex_l * 0.11;
        let mixed_r = pr + ex_r * 0.11;

        // Linked stereo glue compressor
        let peak = mixed_l.abs().max(mixed_r.abs());
        let coeff = if peak > self.envelope {
            self.attack_coeff
        } else {
            self.release_coeff
        };
        self.envelope = coeff * self.envelope + (1.0 - coeff) * peak;

        // Soft knee threshold around -14 dBFS (0.20)
        let threshold = 0.20_f32;
        let gain = if self.envelope > threshold {
            let over_db = 20.0 * (self.envelope / threshold).log10();
            let ratio = 2.2_f32;
            let reduced_db = over_db * (1.0 - 1.0 / ratio);
            10.0_f32.powf(-reduced_db / 20.0)
        } else {
            1.0
        };

        let makeup = 1.16_f32; // +1.3 dB gentle loudness lift
        let out_l = (mixed_l * gain * makeup).tanh() * 0.96;
        let out_r = (mixed_r * gain * makeup).tanh() * 0.96;
        (out_l, out_r)
    }
}
