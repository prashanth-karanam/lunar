package com.lunar.music.brain

import com.lunar.music.audio.NativeBridge
import com.lunar.music.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Placeholder implementation for the `brain` slot.
 * Captures pinpoint telemetry cleanly into SQLite & Rust `lunar-brain` without
 * running AI models yet. Swap this class when Lunar's Brain is finalized.
 */
class PlaceholderBrain(
    private val telemetryDb: LunarTelemetryDb,
) : LunarBrain {

    private val _statusFlow = MutableStateFlow(
        BrainStatus(
            attached = false,
            engineName = "PlaceholderBrain (Slot Ready)",
            recordedTelemetryCount = telemetryDb.countTelemetry(),
            recordedSearchCount = telemetryDb.countSearches(),
            lastSignalSummary = telemetryDb.recentTelemetrySummaries(1).firstOrNull()
                ?: "Waiting for listening signals...",
        )
    )
    override val statusFlow: StateFlow<BrainStatus> = _statusFlow.asStateFlow()

    override suspend fun recordTelemetry(event: TelemetryEvent) = withContext(Dispatchers.IO) {
        telemetryDb.insertTelemetry(event)
        NativeBridge.safeRecordBrainTelemetry(
            trackId = event.trackId,
            source = event.source,
            durationMs = event.trackDurationMs,
            listenedMs = event.listenedMs,
            skipAtMs = event.skipAtMs ?: -1L,
            seekBacks = event.seekBackCount,
            seekForwards = event.seekForwardCount,
            searchOrigin = event.searchQueryOrigin != null,
            manualQueue = event.manualQueueAfterTrackId != null,
        )
        val pct = if (event.trackDurationMs > 0) {
            ((event.listenedMs * 100) / event.trackDurationMs).coerceIn(0, 100)
        } else 0
        _statusFlow.value = BrainStatus(
            attached = false,
            engineName = "PlaceholderBrain (Slot Ready)",
            recordedTelemetryCount = telemetryDb.countTelemetry(),
            recordedSearchCount = telemetryDb.countSearches(),
            lastSignalSummary = "${event.trackTitle} • $pct% (${event.exitReason.name})",
        )
    }

    override suspend fun recordSearch(query: String, selectedTrackId: String?) =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext
            telemetryDb.insertSearch(query.trim(), selectedTrackId)
            _statusFlow.value = _statusFlow.value.copy(
                recordedSearchCount = telemetryDb.countSearches(),
                lastSignalSummary = "Search logged: \"${query.trim()}\"",
            )
        }

    override suspend fun pickBestNextSong(
        currentTrack: Track?,
        snapshot: BrainSnapshot,
        candidates: List<Track>,
    ): BrainNextDecision? {
        if (candidates.isEmpty()) return null
        val fallback = candidates.firstOrNull { it.id != currentTrack?.id } ?: candidates.first()
        return BrainNextDecision(
            track = fallback,
            reason = "Placeholder slot: linear fallback (Brain not attached)",
            isPlaceholder = true,
        )
    }

    override suspend fun buildPlaylist(
        prompt: String,
        seedTrack: Track?,
        pool: List<Track>,
    ): BrainPlaylistDraft {
        val cleanPrompt = prompt.trim().ifEmpty { "Untitled Brain Prompt" }
        val previewTracks = if (seedTrack != null) {
            (listOf(seedTrack) + pool.filter { it.id != seedTrack.id }).take(8)
        } else {
            pool.take(8)
        }
        return BrainPlaylistDraft(
            title = "Brain Draft • $cleanPrompt",
            subtitle = "Placeholder slot — connect Lunar Brain to rank by acoustic vibe & pinpoint history",
            tracks = previewTracks,
            statusMessage = "Brain slot received prompt (\"$cleanPrompt\") and ${pool.size} candidate tracks.",
            isPlaceholder = true,
        )
    }

    override suspend fun loadRecentLogs(limit: Int): List<String> = withContext(Dispatchers.IO) {
        telemetryDb.recentTelemetrySummaries(limit)
    }
}
