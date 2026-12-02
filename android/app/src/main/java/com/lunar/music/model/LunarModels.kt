package com.lunar.music.model

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class AudioSource(val badge: String) {
    LOCAL("On Device"),
    YT_MUSIC("Catalog"),
    JIOSAAVN("Hi-Fi"),
    YOUTUBE("Mixes"),
}

enum class SearchSortMode(val label: String) {
    SMART_POPULAR("Most Popular"),
    MOST_PLAYED("Top Views"),
    RELEVANCE("Best Match"),
}

enum class SpatialMode(val code: Int, val label: String) {
    OFF(0, "Off"),
    MODE_8D(1, "8D Orbit"),
    MODE_16D(2, "16D Hall"),
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

enum class AwarenessStatus(val label: String) {
    INACTIVE("Off"),
    LISTENING("Listening (RAM)"),
    SPEECH_DUCKING("Voice Detected • Ducked"),
    HAZARD_DUCKING("Alert Detected • Ducked"),
}

@Immutable
data class DspSettings(
    val autoHd: Boolean = true,
    val spatialMode: SpatialMode = SpatialMode.OFF,
    val vocalMode: Boolean = false,
    val crossfadeSeconds: Int = 3,
    val silenceTrim: Boolean = true,
) {
    fun summaryTag(): String = buildList {
        if (autoHd) add("Auto-HD")
        if (spatialMode != SpatialMode.OFF) add(spatialMode.label)
        if (vocalMode) add("Vocal")
    }.ifEmpty { listOf("Direct") }.joinToString(" • ")
}

@Immutable
data class SmartSettings(
    val conversationAwareness: Boolean = false,
    val hazardDucking: Boolean = false,
    val pocketDoubleTap: Boolean = false,
    val faceDownMute: Boolean = false,
    val sleepFadeMinutes: Int = 0,
    val floatingMiniPill: Boolean = false,
)

@Immutable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val source: AudioSource,
    val mediaUri: String,
    val fallbackUris: List<String> = emptyList(),
    val artworkUri: String? = null,
    val bitrateLabel: String = "Hi-Fi",
    val streamResolveId: String? = null,
    val playCount: Long = 0L,
    val isVerifiedArtist: Boolean = false,
)

@Immutable
data class HomeShelfPlaylist(
    val id: String,
    val title: String,
    val subtitle: String,
    val imageUrl: String?,
    val sourceType: String, // "saavn_playlist" | "query"
    val queryOrListId: String,
)

@Immutable
data class HomeFeedData(
    val quickPicks: List<Track> = emptyList(),
    val editorialPlaylists: List<HomeShelfPlaylist> = emptyList(),
    val trendingTracks: List<Track> = emptyList(),
    val chillTracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val errorNote: String? = null,
)

@Immutable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val dsp: DspSettings = DspSettings(),
    val smart: SmartSettings = SmartSettings(),
    val awarenessStatus: AwarenessStatus = AwarenessStatus.INACTIVE,
    val earphonesConnected: Boolean = false,
    val sleepRemainingSeconds: Int? = null,
    val aaudioActive: Boolean = false,
    val statusBanner: String? = null,
)

fun formatCompactCount(count: Long): String = when {
    count >= 1_000_000_000L -> String.format(Locale.US, "%.1fB plays", count / 1_000_000_000.0).replace(".0B", "B")
    count >= 1_000_000L -> String.format(Locale.US, "%.1fM plays", count / 1_000_000.0).replace(".0M", "M")
    count >= 1_000L -> String.format(Locale.US, "%.0fK plays", count / 1_000.0)
    count > 0L -> "$count plays"
    else -> ""
}
