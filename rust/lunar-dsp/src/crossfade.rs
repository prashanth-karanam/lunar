use std::f32::consts::FRAC_PI_2;

/// Equal-power crossfade gains `(fade_out, fade_in)` for `t` in `[0.0, 1.0]`.
#[inline(always)]
pub fn equal_power_gains(t: f32) -> (f32, f32) {
    let clamped = t.clamp(0.0, 1.0);
    let theta = clamped * FRAC_PI_2;
    (theta.cos(), theta.sin())
}

/// Scans interleaved PCM frames and returns `(start_frame, end_frame_exclusive)`
/// trimming leading and trailing silence below `threshold_db` (e.g. -52.0 dBFS).
pub fn trim_silence_bounds(
    pcm_interleaved: &[f32],
    channels: usize,
    sample_rate: u32,
    threshold_db: f32,
) -> (usize, usize) {
    if channels == 0 || pcm_interleaved.is_empty() {
        return (0, 0);
    }
    let total_frames = pcm_interleaved.len() / channels;
    if total_frames == 0 {
        return (0, 0);
    }

    let threshold_lin = 10.0_f32.powf(threshold_db / 20.0);
    let block_frames = (sample_rate as usize / 100).max(16); // 10 ms blocks

    let mut start_frame = 0;
    let mut found_start = false;
    let mut f = 0;
    while f < total_frames {
        let block_end = (f + block_frames).min(total_frames);
        let mut peak = 0.0_f32;
        for frame in f..block_end {
            let base = frame * channels;
            for c in 0..channels {
                peak = peak.max(pcm_interleaved[base + c].abs());
            }
        }
        if peak >= threshold_lin {
            start_frame = f;
            found_start = true;
            break;
        }
        f = block_end;
    }

    if !found_start {
        return (0, 0);
    }

    let mut end_frame = total_frames;
    let mut rf = total_frames;
    while rf > start_frame {
        let block_start = rf.saturating_sub(block_frames).max(start_frame);
        let mut peak = 0.0_f32;
        for frame in block_start..rf {
            let base = frame * channels;
            for c in 0..channels {
                peak = peak.max(pcm_interleaved[base + c].abs());
            }
        }
        if peak >= threshold_lin {
            end_frame = rf;
            break;
        }
        rf = block_start;
    }

    (start_frame, end_frame.max(start_frame))
}
