package com.lunar.music.brain

import com.lunar.music.model.Track
import kotlinx.coroutines.flow.StateFlow

enum class ExitReason {
    COMPLETED,
    AUTO_CROSSFADE,
    SKIP_EARLY,
    SKIP_MID,
    SKIP_LATE,
    PAUSED_OR_REPLACED,
}

/**
 * Granular listening event captured for the future Lunar Brain.
 */
data class TelemetryEvent(
    val trackId: String,
    val trackTitle: String,
    val artist: String,
    val source: String,
    val trackDurationMs: Long,
    val listenedMs: Long,
    val skipAtMs: Long?,
    val exitReason: ExitReason,
    val seekBackCount: Int,
    val seekForwardCount: Int,
    val repeatCount: Int,
    val searchQueryOrigin: String?,
    val manualQueueAfterTrackId: String?,
    val hourBucket: Int,
    val earphonesConnected: Boolean,
    val activeDspLabel: String,
    val recordedAtMs: Long = System.currentTimeMillis(),
)

data class BrainSnapshot(
    val hourOfDay: Int,
    val earphonesConnected: Boolean,
    val activeDspLabel: String,
    val recentTrackIds: List<String>,
)

data class BrainNextDecision(
    val track: Track,
    val reason: String,
    val isPlaceholder: Boolean = true,
)

data class BrainPlaylistDraft(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    val statusMessage: String,
    val isPlaceholder: Boolean = true,
)

data class BrainStatus(
    val attached: Boolean = false,
    val engineName: String = "Brain Slot (Placeholder)",
    val recordedTelemetryCount: Int = 0,
    val recordedSearchCount: Int = 0,
    val lastSignalSummary: String = "Waiting for playback signals...",
)

/**
 * Dedicated `brain` interface boundary.
 * All future AI playlist construction, acoustic vibe matching, and pinpoint
 * next-song ranking plug into this contract without modifying UI or DSP layers.
 */
interface LunarBrain {
    val statusFlow: StateFlow<BrainStatus>

    suspend fun recordTelemetry(event: TelemetryEvent)

    suspend fun recordSearch(query: String, selectedTrackId: String?)

    suspend fun pickBestNextSong(
        currentTrack: Track?,
        snapshot: BrainSnapshot,
        candidates: List<Track>,
    ): BrainNextDecision?

    suspend fun buildPlaylist(
        prompt: String,
        seedTrack: Track?,
        pool: List<Track>,
    ): BrainPlaylistDraft

    suspend fun loadRecentLogs(limit: Int = 12): List<String>
}
