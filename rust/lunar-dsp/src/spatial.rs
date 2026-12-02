use std::f32::consts::{FRAC_PI_2, PI};
use crate::biquad::{Biquad, Lr4Crossover};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum SpatialMode {
    Off = 0,
    Mode8D = 1,
    Mode16D = 2,
}

impl SpatialMode {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Mode8D,
            2 => Self::Mode16D,
            _ => Self::Off,
        }
    }
}

/// Pre-allocated fixed-size delay line for Haas ITD & early room reflections.
struct DelayLine {
    buf: Vec<f32>,
    idx: usize,
}

impl DelayLine {
    fn new(max_samples: usize) -> Self {
        Self {
            buf: vec![0.0; max_samples.max(8)],
            idx: 0,
        }
    }

    fn reset(&mut self) {
        self.buf.fill(0.0);
        self.idx = 0;
    }

    #[inline(always)]
    fn push_and_read_linear(&mut self, input: f32, delay_samples: f32) -> f32 {
        let len = self.buf.len();
        self.buf[self.idx] = input;
        let d = delay_samples.clamp(0.0, (len - 2) as f32);
        let d_int = d as usize;
        let frac = d - d_int as f32;
        let i0 = (self.idx + len - d_int) % len;
        let i1 = (self.idx + len - d_int - 1) % len;
        let out = self.buf[i0] * (1.0 - frac) + self.buf[i1] * frac;
        self.idx = (self.idx + 1) % len;
        out
    }

    #[inline(always)]
    fn tap_fixed(&self, delay_samples: usize) -> f32 {
        let len = self.buf.len();
        let d = delay_samples.min(len - 1);
        let pos = (self.idx + len - d) % len;
        self.buf[pos]
    }

    #[inline(always)]
    fn push(&mut self, input: f32) {
        self.buf[self.idx] = input;
        self.idx = (self.idx + 1) % self.buf.len();
    }
}

/// Dynamic 1-pole head-shadow / pinna low-pass filter (zero-allocation, smooth per-sample cutoff updates).
struct OnePoleLp {
    z: f32,
}

impl OnePoleLp {
    fn new() -> Self {
        Self { z: 0.0 }
    }

    fn reset(&mut self) {
        self.z = 0.0;
    }

    #[inline(always)]
    fn process(&mut self, x: f32, alpha: f32) -> f32 {
        self.z += alpha * (x - self.z);
        if self.z.abs() < 1e-20 {
            self.z = 0.0;
        }
        self.z
    }
}

/// Warm damped comb + allpass velvet room reverb tuned to sit behind vocals without metallic ring.
struct CombFilter {
    line: DelayLine,
    filter_store: f32,
    feedback: f32,
    damp1: f32,
    damp2: f32,
}

impl CombFilter {
    fn new(delay_samples: usize, feedback: f32, damp: f32) -> Self {
        Self {
            line: DelayLine::new(delay_samples + 1),
            filter_store: 0.0,
            feedback,
            damp1: damp,
            damp2: 1.0 - damp,
        }
    }

    fn reset(&mut self) {
        self.line.reset();
        self.filter_store = 0.0;
    }

    #[inline(always)]
    fn process(&mut self, input: f32) -> f32 {
        let output = self.line.tap_fixed(self.line.buf.len() - 1);
        self.filter_store = output * self.damp2 + self.filter_store * self.damp1;
        if self.filter_store.abs() < 1e-20 {
            self.filter_store = 0.0;
        }
        self.line.push(input + self.filter_store * self.feedback);
        output
    }
}

struct AllpassFilter {
    line: DelayLine,
}

impl AllpassFilter {
    fn new(delay_samples: usize) -> Self {
        Self {
            line: DelayLine::new(delay_samples + 1),
        }
    }

    fn reset(&mut self) {
        self.line.reset();
    }

    #[inline(always)]
    fn process(&mut self, input: f32) -> f32 {
        let bufout = self.line.tap_fixed(self.line.buf.len() - 1);
        let output = -input + bufout;
        self.line.push(input + bufout * 0.5);
        output
    }
}

struct StereoRoom {
    early_l: DelayLine,
    early_r: DelayLine,
    comb_l: [CombFilter; 4],
    comb_r: [CombFilter; 4],
    allpass_l: [AllpassFilter; 2],
    allpass_r: [AllpassFilter; 2],
    er_taps_l: [usize; 4],
    er_taps_r: [usize; 4],
    tail_lp_l: OnePoleLp,
    tail_lp_r: OnePoleLp,
    tail_lp_alpha: f32,
}

impl StereoRoom {
    fn new(sample_rate: f32) -> Self {
        let scale = sample_rate / 44100.0;
        let s = |n: usize| ((n as f32 * scale).round() as usize).max(16);
        let ms = |m: f32| ((m * 0.001 * sample_rate).round() as usize).max(8);
        let fb = 0.73;
        let damp = 0.48;
        let max_er = ms(45.0) + 4;
        Self {
            early_l: DelayLine::new(max_er),
            early_r: DelayLine::new(max_er),
            comb_l: [
                CombFilter::new(s(1116), fb, damp),
                CombFilter::new(s(1188), fb, damp),
                CombFilter::new(s(1277), fb, damp),
                CombFilter::new(s(1356), fb, damp),
            ],
            comb_r: [
                CombFilter::new(s(1139), fb, damp),
                CombFilter::new(s(1211), fb, damp),
                CombFilter::new(s(1300), fb, damp),
                CombFilter::new(s(1379), fb, damp),
            ],
            allpass_l: [AllpassFilter::new(s(556)), AllpassFilter::new(s(441))],
            allpass_r: [AllpassFilter::new(s(579)), AllpassFilter::new(s(464))],
            er_taps_l: [ms(8.3), ms(14.7), ms(22.1), ms(31.4)],
            er_taps_r: [ms(10.1), ms(17.3), ms(25.7), ms(35.2)],
            tail_lp_l: OnePoleLp::new(),
            tail_lp_r: OnePoleLp::new(),
            tail_lp_alpha: (2.0 * PI * 4800.0 / sample_rate).clamp(0.05, 0.85),
        }
    }

    fn reset(&mut self) {
        self.early_l.reset();
        self.early_r.reset();
        for c in &mut self.comb_l {
            c.reset();
        }
        for c in &mut self.comb_r {
            c.reset();
        }
        for a in &mut self.allpass_l {
            a.reset();
        }
        for a in &mut self.allpass_r {
            a.reset();
        }
        self.tail_lp_l.reset();
        self.tail_lp_r.reset();
    }

    #[inline(always)]
    fn process(&mut self, l: f32, r: f32, tail_mix: f32) -> (f32, f32) {
        // Decorrelated early reflections localize physical room space around the listener
        self.early_l.push(l * 0.72 + r * 0.28);
        self.early_r.push(r * 0.72 + l * 0.28);
        let er_l = 0.42 * self.early_l.tap_fixed(self.er_taps_l[0])
            + 0.28 * self.early_l.tap_fixed(self.er_taps_l[1])
            + 0.18 * self.early_l.tap_fixed(self.er_taps_l[2])
            + 0.12 * self.early_l.tap_fixed(self.er_taps_l[3]);
        let er_r = 0.42 * self.early_r.tap_fixed(self.er_taps_r[0])
            + 0.28 * self.early_r.tap_fixed(self.er_taps_r[1])
            + 0.18 * self.early_r.tap_fixed(self.er_taps_r[2])
            + 0.12 * self.early_r.tap_fixed(self.er_taps_r[3]);

        let mono_in = (l + r) * 0.014;
        let mut out_l = 0.0;
        let mut out_r = 0.0;
        for c in &mut self.comb_l {
            out_l += c.process(mono_in);
        }
        for c in &mut self.comb_r {
            out_r += c.process(mono_in);
        }
        for a in &mut self.allpass_l {
            out_l = a.process(out_l);
        }
        for a in &mut self.allpass_r {
            out_r = a.process(out_r);
        }

        let warm_tail_l = self.tail_lp_l.process(out_l, self.tail_lp_alpha);
        let warm_tail_r = self.tail_lp_r.process(out_r, self.tail_lp_alpha);
        (
            er_l * 0.16 + warm_tail_l * tail_mix,
            er_r * 0.16 + warm_tail_r * tail_mix,
        )
    }
}

/// Phase-coherent 360-degree binaural HRTF spatializer:
/// - **Mode8D (360° Orbit):** True azimuth (sin θ L/R + cos θ front/back) using Woodworth ITD,
///   contralateral head-shadowing LP, front/rear pinna filtering, and externalized early reflections.
/// - **Mode16D (3D Concert Dome):** Sub-bass anchored centered (<115 Hz), primary 360° phase-coherent vocal
///   orbit + orthogonal quadrature stereo-width halo & velvet concert hall (zero crossover comb tearing).
pub struct SpatialProcessor {
    sample_rate: f32,
    phase_primary: f32,
    phase_halo: f32,
    itd_l: DelayLine,
    itd_r: DelayLine,
    halo_d_l: DelayLine,
    halo_d_r: DelayLine,
    shadow_l: OnePoleLp,
    shadow_r: OnePoleLp,
    pinna_l: OnePoleLp,
    pinna_r: OnePoleLp,
    front_presence: Biquad,
    sub_crossover: Lr4Crossover,
    room: StereoRoom,
}

impl SpatialProcessor {
    pub fn new(sample_rate: f32) -> Self {
        let fs = sample_rate.max(8000.0);
        let max_itd = ((0.002 * fs) as usize).max(48);
        let max_halo = ((0.035 * fs) as usize).max(128);
        Self {
            sample_rate: fs,
            phase_primary: 0.0,
            phase_halo: FRAC_PI_2,
            itd_l: DelayLine::new(max_itd),
            itd_r: DelayLine::new(max_itd),
            halo_d_l: DelayLine::new(max_halo),
            halo_d_r: DelayLine::new(max_halo),
            shadow_l: OnePoleLp::new(),
            shadow_r: OnePoleLp::new(),
            pinna_l: OnePoleLp::new(),
            pinna_r: OnePoleLp::new(),
            front_presence: Biquad::peaking(fs, 3300.0, 1.4, 0.9),
            sub_crossover: Lr4Crossover::new(fs, 115.0),
            room: StereoRoom::new(fs),
        }
    }

    pub fn reset(&mut self) {
        self.phase_primary = 0.0;
        self.phase_halo = FRAC_PI_2;
        self.itd_l.reset();
        self.itd_r.reset();
        self.halo_d_l.reset();
        self.halo_d_r.reset();
        self.shadow_l.reset();
        self.shadow_r.reset();
        self.pinna_l.reset();
        self.pinna_r.reset();
        self.front_presence.reset();
        self.sub_crossover.reset();
        self.room.reset();
    }

    #[inline(always)]
    fn lp_alpha(&self, cutoff_hz: f32) -> f32 {
        let f = cutoff_hz.clamp(400.0, self.sample_rate * 0.44);
        1.0 - (-2.0 * PI * f / self.sample_rate).exp()
    }

    #[inline(always)]
    fn apply_360_binaural(&mut self, l: f32, r: f32, theta: f32, width: f32) -> (f32, f32, f32) {
        // lr in [-1 (Left) .. +1 (Right)], fb in [+1 (Front) .. -1 (Behind head)]
        let lr = theta.sin();
        let fb = theta.cos();

        // Keep slight stereo spread while centering main phantom source onto 360 circle
        let mid = 0.5 * (l + r);
        let side = 0.5 * (l - r);
        let azimuth_pan = lr * 0.86;
        let angle = (azimuth_pan + 1.0) * 0.5 * FRAC_PI_2;
        let g_l = angle.cos() * 1.4142135;
        let g_r = angle.sin() * 1.4142135;

        // Crossfeed natural contralateral bleed + front/back distance warmth
        let front_factor = (fb + 1.0) * 0.5; // 1.0 front -> 0.0 behind
        let side_scale = width * (0.65 + 0.25 * (1.0 - lr.abs()));
        let mut p_l = 0.22 * l + 0.78 * (mid * g_l + side * side_scale);
        let mut p_r = 0.22 * r + 0.78 * (mid * g_r - side * side_scale);

        // Front presence vs rear behind-head pinna darkening
        let (pr_l, pr_r) = self.front_presence.process_stereo(p_l, p_r);
        let presence_mix = front_factor * 0.75;
        p_l = p_l * (1.0 - presence_mix) + pr_l * presence_mix;
        p_r = p_r * (1.0 - presence_mix) + pr_r * presence_mix;

        // Woodworth spherical-head ITD (smooth up to ~0.62ms)
        let max_itd = 0.00062 * self.sample_rate;
        let delay_l = if lr > 0.0 { lr * max_itd } else { 0.0 };
        let delay_r = if lr < 0.0 { (-lr) * max_itd } else { 0.0 };
        let d_l = self.itd_l.push_and_read_linear(p_l, delay_l);
        let d_r = self.itd_r.push_and_read_linear(p_r, delay_r);

        // Contralateral head shadow low-pass: far ear smoothly rolls off HF down to ~2.4 kHz
        let shadow_cut_l = if lr > 0.0 { 16500.0 - lr * 13800.0 } else { 16500.0 };
        let shadow_cut_r = if lr < 0.0 { 16500.0 - (-lr) * 13800.0 } else { 16500.0 };
        let a_l = self.lp_alpha(shadow_cut_l);
        let a_r = self.lp_alpha(shadow_cut_r);
        let hs_l = self.shadow_l.process(d_l, a_l);
        let hs_r = self.shadow_r.process(d_r, a_r);

        // Behind-the-head pinna acoustic shadow (~4.6 kHz when directly behind, open ~17 kHz in front)
        let rear_amt = (1.0 - front_factor).powf(1.2);
        let pinna_cut = 17500.0 - rear_amt * 12400.0;
        let pa = self.lp_alpha(pinna_cut);
        let out_l = self.pinna_l.process(hs_l, pa);
        let out_r = self.pinna_r.process(hs_r, pa);

        (out_l, out_r, rear_amt)
    }

    #[inline(always)]
    pub fn process_stereo(&mut self, mode: SpatialMode, l: f32, r: f32) -> (f32, f32) {
        if mode == SpatialMode::Off {
            return (l, r);
        }

        match mode {
            SpatialMode::Off => (l, r),
            SpatialMode::Mode8D => {
                // Full 360-degree revolution every ~10 seconds
                self.phase_primary += 2.0 * PI * 0.10 / self.sample_rate;
                if self.phase_primary >= 2.0 * PI {
                    self.phase_primary -= 2.0 * PI;
                }

                // Keep solid sub-bass center while upper band orbits full 360 smoothly
                let ((sub_l, sub_r), (hi_l, hi_r)) = self.sub_crossover.split_stereo(l, r);
                let sub_mono = (sub_l + sub_r) * 0.5;

                let (orb_l, orb_r, rear_amt) =
                    self.apply_360_binaural(hi_l, hi_r, self.phase_primary, 0.70);

                // Deeper external room reflection when orbiting behind head -> real out-of-head 360 illusion
                let tail_mix = 0.08 + rear_amt * 0.14;
                let (rv_l, rv_r) = self.room.process(orb_l, orb_r, tail_mix);

                (
                    (sub_mono * 0.88 + orb_l * 0.90 + rv_l).clamp(-1.0, 1.0),
                    (sub_mono * 0.88 + orb_r * 0.90 + rv_r).clamp(-1.0, 1.0),
                )
            }
            SpatialMode::Mode16D => {
                // Primary phase-coherent vocal + core orbit (~11.5s) + quadrature spatial stereo-halo orbit
                self.phase_primary += 2.0 * PI * 0.087 / self.sample_rate;
                if self.phase_primary >= 2.0 * PI {
                    self.phase_primary -= 2.0 * PI;
                }
                self.phase_halo -= 2.0 * PI * 0.13 / self.sample_rate;
                if self.phase_halo < 0.0 {
                    self.phase_halo += 2.0 * PI;
                }

                let ((sub_l, sub_r), (upper_l, upper_r)) = self.sub_crossover.split_stereo(l, r);
                let sub_mono = (sub_l + sub_r) * 0.5;

                // Core signal orbits full 360 with crystal-clear vocal phase integrity
                let (core_l, core_r, rear_amt) =
                    self.apply_360_binaural(upper_l, upper_r, self.phase_primary, 0.62);

                // Harmonic Side-channel (L - R) ambient dome (never splits lead vocal center across crossovers!)
                let side = (upper_l - upper_r) * 0.5;
                let halo_lfo = self.phase_halo.sin();
                let halo_fb = self.phase_halo.cos();
                let halo_delay_l = (0.011 + 0.005 * (1.0 + halo_lfo)) * self.sample_rate;
                let halo_delay_r = (0.013 + 0.005 * (1.0 - halo_lfo)) * self.sample_rate;
                let halo_l = self.halo_d_l.push_and_read_linear(side, halo_delay_l) * (0.28 + 0.14 * (1.0 - halo_fb));
                let halo_r = self.halo_d_r.push_and_read_linear(-side, halo_delay_r) * (0.28 + 0.14 * (1.0 - halo_fb));

                let tail_mix = 0.16 + rear_amt * 0.12;
                let (rv_l, rv_r) = self.room.process(core_l + halo_l, core_r + halo_r, tail_mix);

                (
                    (sub_mono * 0.90 + core_l * 0.84 + halo_l + rv_l).clamp(-1.0, 1.0),
                    (sub_mono * 0.90 + core_r * 0.84 + halo_r + rv_r).clamp(-1.0, 1.0),
                )
            }
        }
    }
}
