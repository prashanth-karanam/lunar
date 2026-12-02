//! Dedicated `brain` placeholder crate for Lunar.
//!
//! All future AI playlist construction, acoustic vibe extraction, and pinpoint
//! listening telemetry ranking connect through this boundary. No AI logic or
//! model dependencies are bundled yet.

pub const VIBE_DIMS: usize = 32;

#[derive(Clone, Debug)]
pub struct VibeSignature {
    pub dims: [f32; VIBE_DIMS],
    pub populated: bool,
}

impl Default for VibeSignature {
    fn default() -> Self {
        Self {
            dims: [0.0; VIBE_DIMS],
            populated: false,
        }
    }
}

#[derive(Clone, Debug)]
pub struct TelemetrySignal {
    pub track_id: String,
    pub source: String,
    pub duration_ms: u64,
    pub listened_ms: u64,
    pub skip_at_ms: Option<u64>,
    pub seek_backs: u32,
    pub seek_forwards: u32,
    pub search_origin: bool,
    pub manual_queue: bool,
}

#[derive(Clone, Debug, Default)]
pub struct PlaybackContext {
    pub hour_of_day: u8,
    pub earphones_connected: bool,
    pub active_dsp_mode: String,
}

#[derive(Clone, Debug)]
pub struct NextTrackDecision {
    pub track_id: String,
    pub reason: String,
}

pub trait LunarBrain: Send + Sync {
    fn name(&self) -> &'static str;
    fn on_telemetry(&mut self, signal: &TelemetrySignal);
    fn extract_vibe(&self, _pcm_preview: &[f32], _sample_rate: u32) -> VibeSignature;
    fn pick_next_track(
        &self,
        context: &PlaybackContext,
        current_track_id: Option<&str>,
        candidate_ids: &[String],
    ) -> Option<NextTrackDecision>;
}

/// Placeholder Brain used until the real AI / Vibe Brain is designed and attached.
#[derive(Default)]
pub struct PlaceholderBrain {
    pub recorded_signals: usize,
}

impl LunarBrain for PlaceholderBrain {
    fn name(&self) -> &'static str {
        "lunar-brain-placeholder"
    }

    fn on_telemetry(&mut self, _signal: &TelemetrySignal) {
        self.recorded_signals += 1;
    }

    fn extract_vibe(&self, _pcm_preview: &[f32], _sample_rate: u32) -> VibeSignature {
        VibeSignature::default()
    }

    fn pick_next_track(
        &self,
        _context: &PlaybackContext,
        current_track_id: Option<&str>,
        candidate_ids: &[String],
    ) -> Option<NextTrackDecision> {
        let next = candidate_ids
            .iter()
            .find(|id| Some(id.as_str()) != current_track_id)
            .or_else(|| candidate_ids.first())?;
        Some(NextTrackDecision {
            track_id: next.clone(),
            reason: "PlaceholderBrain deterministic fallback".to_string(),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn placeholder_brain_records_and_picks_next() {
        let mut brain = PlaceholderBrain::default();
        brain.on_telemetry(&TelemetrySignal {
            track_id: "t1".into(),
            source: "local".into(),
            duration_ms: 180_000,
            listened_ms: 175_000,
            skip_at_ms: None,
            seek_backs: 1,
            seek_forwards: 0,
            search_origin: true,
            manual_queue: false,
        });
        assert_eq!(brain.recorded_signals, 1);
        let decision = brain
            .pick_next_track(
                &PlaybackContext::default(),
                Some("t1"),
                &["t1".into(), "t2".into()],
            )
            .unwrap();
        assert_eq!(decision.track_id, "t2");
    }
}
