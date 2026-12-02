use crate::biquad::Biquad;

/// Vocal / Podcast clarity mode:
/// Removes sub-100Hz rumble, cuts boxy low-mids, lifts 2.4 kHz presence,
/// softens harsh sibilance, and gently levels speech dynamics.
pub struct VocalProcessor {
    rumble_hpf: Biquad,
    box_cut: Biquad,
    speech_lift: Biquad,
    de_harsh: Biquad,
    envelope: f32,
    attack_coeff: f32,
    release_coeff: f32,
}

impl VocalProcessor {
    pub fn new(sample_rate: f32) -> Self {
        let fs = sample_rate.max(8000.0);
        Self {
            rumble_hpf: Biquad::high_pass(fs, 100.0, 0.707),
            box_cut: Biquad::peaking(fs, 260.0, -1.8, 1.1),
            speech_lift: Biquad::peaking(fs, 2400.0, 3.6, 0.9),
            de_harsh: Biquad::high_shelf(fs, 7500.0, -2.5, 0.7),
            envelope: 0.0,
            attack_coeff: (-1.0 / (0.005 * fs)).exp(),
            release_coeff: (-1.0 / (0.140 * fs)).exp(),
        }
    }

    pub fn reset(&mut self) {
        self.rumble_hpf.reset();
        self.box_cut.reset();
        self.speech_lift.reset();
        self.de_harsh.reset();
        self.envelope = 0.0;
    }

    #[inline(always)]
    pub fn process_stereo(&mut self, l: f32, r: f32) -> (f32, f32) {
        let (l, r) = self.rumble_hpf.process_stereo(l, r);
        let (l, r) = self.box_cut.process_stereo(l, r);
        let (l, r) = self.speech_lift.process_stereo(l, r);
        let (l, r) = self.de_harsh.process_stereo(l, r);

        let peak = l.abs().max(r.abs());
        let coeff = if peak > self.envelope {
            self.attack_coeff
        } else {
            self.release_coeff
        };
        self.envelope = coeff * self.envelope + (1.0 - coeff) * peak;

        let threshold = 0.16_f32;
        let gain = if self.envelope > threshold {
            let over_db = 20.0 * (self.envelope / threshold).log10();
            let reduced_db = over_db * (1.0 - 1.0 / 3.0);
            10.0_f32.powf(-reduced_db / 20.0)
        } else {
            1.0
        };

        let makeup = 1.24_f32;
        ((l * gain * makeup).tanh() * 0.95, (r * gain * makeup).tanh() * 0.95)
    }
}
