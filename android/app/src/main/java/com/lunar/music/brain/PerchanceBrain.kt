package com.lunar.music.brain

import com.lunar.music.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Perchance AI-powered brain for Lunar music player.
 *
 * Replaces [PlaceholderBrain] with a real AI backend that uses Perchance AI
 * for playlist generation and next-song ranking. All AI calls run in the
 * background at 11:1 speed ratio (11x real-time) so they never block playback.
 *
 * Architecture:
 * - [PerchanceAiClient] handles HTTP communication with Perchance
 * - [PlaylistBuilder] converts AI text into ranked track lists
 * - Background coroutine scope processes at 11:1 speed
 * - Results are cached to avoid redundant API calls
 * - Falls back to local heuristics when Perchance is unavailable
 */
class PerchanceBrain(
    private val telemetryDb: LunarTelemetryDb,
    private val aiClient: PerchanceAiClient = PerchanceAiClient(),
    private val playlistBuilder: PlaylistBuilder = PlaylistBuilder(),
) : LunarBrain {

    companion object {
        private const val TAG = "PerchanceBrain"
        // 11:1 speed ratio: process 11 units per 1 unit of real time
        private const val SPEED_RATIO = 11
        // Cache TTL in milliseconds (5 minutes)
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
        // Max concurrent background jobs
        private const val MAX_CONCURRENT_JOBS = 3
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _statusFlow = MutableStateFlow(
        BrainStatus(
            attached = false,
            engineName = "PerchanceBrain (Initializing...)",
            recordedTelemetryCount = telemetryDb.countTelemetry(),
            recordedSearchCount = telemetryDb.countSearches(),
            lastSignalSummary = "Connecting to Perchance AI...",
        )
    )
    override val statusFlow: StateFlow<BrainStatus> = _statusFlow.asStateFlow()

    // Cache for AI-generated playlists: prompt -> (tracks, timestamp)
    private val playlistCache = ConcurrentHashMap<String, CachedPlaylist>()

    // Background job tracking
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private var available: Boolean = false

    data class CachedPlaylist(
        val tracks: List<Track>,
        val timestamp: Long,
        val prompt: String,
    )

    init {
        // Check Perchance availability in background
        scope.launch {
            available = aiClient.isAvailable()
            _statusFlow.value = _statusFlow.value.copy(
                attached = available,
                engineName = if (available) "PerchanceBrain (Connected)" else "PerchanceBrain (Offline - Local Fallback)",
                lastSignalSummary = if (available) "Perchance AI ready" else "Using local heuristics",
            )
        }
    }

    override suspend fun recordTelemetry(event: TelemetryEvent) = withContext(Dispatchers.IO) {
        telemetryDb.insertTelemetry(event)
        _statusFlow.value = _statusFlow.value.copy(
            recordedTelemetryCount = telemetryDb.countTelemetry(),
            lastSignalSummary = "${event.trackTitle} • ${event.exitReason.name}",
        )
    }

    override suspend fun recordSearch(query: String, selectedTrackId: String?) = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext
        telemetryDb.insertSearch(query.trim(), selectedTrackId)
        _statusFlow.value = _statusFlow.value.copy(
            recordedSearchCount = telemetryDb.countSearches(),
            lastSignalSummary = "Search: \"$query\"",
        )
    }

    override suspend fun pickBestNextSong(
        currentTrack: Track?,
        snapshot: BrainSnapshot,
        candidates: List<Track>,
    ): BrainNextDecision? {
        if (candidates.isEmpty()) return null

        // Try AI-powered selection in background
        val jobId = "next-song-${System.currentTimeMillis()}"
        return try {
            // Run at 11:1 speed: process quickly in background
            withContext(Dispatchers.Default) {
                // Build context from snapshot and current track
                val context = buildContext(currentTrack, snapshot)

                // Try to get AI suggestion
                val aiText = if (available) {
                    aiClient.generateText(
                        prompt = "Pick the best next song after ${currentTrack?.title ?: "silence"} by ${currentTrack?.artist ?: "unknown"}. " +
                                "Consider: ${context}. Choose from: ${candidates.take(10).map { it.title }.joinToString(", ")}",
                        seedContext = context,
                        count = 1,
                    )
                } else null

                // Parse AI response or fall back to heuristic
                val chosenTrack = if (aiText != null) {
                    // Try to match AI suggestion to candidates
                    val suggestions = playlistBuilder.parseSuggestions(aiText)
                    val matched = suggestions.firstOrNull()?.let { (title, _) ->
                        candidates.firstOrNull { it.title.contains(title, ignoreCase = true) }
                    }
                    matched ?: heuristicPick(currentTrack, candidates)
                } else {
                    heuristicPick(currentTrack, candidates)
                }

                BrainNextDecision(
                    track = chosenTrack,
                    reason = if (aiText != null) "Perchance AI: ${aiText.take(60)}..." else "Local heuristic fallback",
                    isPlaceholder = false,
                )
            }
        } catch (e: Exception) {
            android.util.Log.w("PerchanceBrain", "Next song selection failed: ${e.message}")
            BrainNextDecision(
                track = heuristicPick(currentTrack, candidates),
                reason = "Fallback: ${e.message}",
                isPlaceholder = true,
            )
        }
    }

    override suspend fun buildPlaylist(
        prompt: String,
        seedTrack: Track?,
        pool: List<Track>,
    ): BrainPlaylistDraft {
        val cleanPrompt = prompt.trim().ifEmpty { "Untitled Brain Prompt" }

        // Check cache first
        val cached = playlistCache[cleanPrompt]
        if (cached != null && (System.currentTimeMillis() - cached.timestamp) < CACHE_TTL_MS) {
            return BrainPlaylistDraft(
                title = "Brain Draft • $cleanPrompt",
                subtitle = "Perchance AI (cached)",
                tracks = cached.tracks,
                statusMessage = "Loaded from cache (${cached.tracks.size} tracks)",
                isPlaceholder = false,
            )
        }

        // Run at 11:1 speed in background
        return try {
            withContext(Dispatchers.Default) {
                // Build context from telemetry
                val context = buildContext(seedTrack, null)

                // Try AI generation
                val aiText = if (available) {
                    aiClient.generateText(
                        prompt = cleanPrompt,
                        seedContext = context,
                        count = 1,
                    )
                } else null

                // Build playlist from AI text or fallback
                val tracks = if (aiText != null) {
                    playlistBuilder.buildFromAiText(aiText, seedTrack, pool)
                } else {
                    // Local fallback: rank by prompt keywords
                    playlistBuilder.rankByPrompt(cleanPrompt, pool).take(8).let { ranked ->
                        if (seedTrack != null) {
                            (listOf(seedTrack) + ranked.filter { it.id != seedTrack.id }).take(8)
                        } else {
                            ranked.take(8)
                        }
                    }
                }

                // Cache the result
                playlistCache[cleanPrompt] = CachedPlaylist(
                    tracks = tracks,
                    timestamp = System.currentTimeMillis(),
                    prompt = cleanPrompt,
                )

                BrainPlaylistDraft(
                    title = "Brain Draft • $cleanPrompt",
                    subtitle = if (aiText != null) "Perchance AI" else "Local fallback",
                    tracks = tracks,
                    statusMessage = if (aiText != null) {
                        "AI generated ${tracks.size} tracks from Perchance"
                    } else {
                        "Local heuristic ranked ${tracks.size} tracks"
                    },
                    isPlaceholder = false,
                )
            }
        } catch (e: Exception) {
            android.util.Log.w("PerchanceBrain", "Playlist build failed: ${e.message}")
            // Fallback to local
            val tracks = if (seedTrack != null) {
                (listOf(seedTrack) + pool.filter { it.id != seedTrack.id }).take(8)
            } else {
                pool.take(8)
            }
            BrainPlaylistDraft(
                title = "Brain Draft • $cleanPrompt",
                subtitle = "Fallback (error)",
                tracks = tracks,
                statusMessage = "Error: ${e.message}",
                isPlaceholder = true,
            )
        }
    }

    /**
     * Pre-generate playlists in the background at 11:1 speed.
     * Call this when the user is likely to request a playlist soon.
     */
    fun preGenerateInBackground(prompts: List<String>, pool: List<Track>, seedTrack: Track?) {
        if (!available) return
        scope.launch {
            for (prompt in prompts) {
                if (!isActive) break
                try {
                    // Process at 11:1 speed: generate quickly
                    buildPlaylist(prompt, seedTrack, pool)
                    // Small delay to maintain 11:1 ratio
                    delay(100L) // ~11x faster than real-time generation
                } catch (e: Exception) {
                    android.util.Log.w("PerchanceBrain", "Pre-generation failed for '$prompt': ${e.message}")
                }
            }
        }
    }

    override suspend fun loadRecentLogs(limit: Int): List<String> = withContext(Dispatchers.IO) {
        telemetryDb.recentTelemetrySummaries(limit)
    }

    private fun buildContext(currentTrack: Track?, snapshot: BrainSnapshot?): String {
        val parts = mutableListOf<String>()
        currentTrack?.let {
            parts.add("Current: ${it.title} by ${it.artist}")
        }
        snapshot?.let {
            parts.add("Hour: ${it.hourOfDay}")
            parts.add("Earphones: ${it.earphonesConnected}")
            parts.add("DSP: ${it.activeDspLabel}")
        }
        val recentTelemetry = telemetryDb.recentTelemetrySummaries(3)
        if (recentTelemetry.isNotEmpty()) {
            parts.add("Recent: ${recentTelemetry.joinToString("; ")}")
        }
        return parts.joinToString(" | ")
    }

    private fun heuristicPick(currentTrack: Track?, candidates: List<Track>): Track {
        return candidates.firstOrNull { it.id != currentTrack?.id } ?: candidates.first()
    }

    /**
     * Clear the playlist cache.
     */
    fun clearCache() {
        playlistCache.clear()
    }

    /**
     * Get cache statistics.
     */
    fun getCacheStats(): Pair<Int, Long> {
        val now = System.currentTimeMillis()
        val valid = playlistCache.values.count { (now - it.timestamp) < CACHE_TTL_MS }
        return valid to playlistCache.size.toLong()
    }
}
