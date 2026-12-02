package com.lunar.music

import com.lunar.music.model.AudioSource
import com.lunar.music.model.DspSettings
import com.lunar.music.model.SpatialMode
import com.lunar.music.model.Track
import com.lunar.music.model.formatCompactCount
import com.lunar.music.ui.screens.formatDurationMs
import com.lunar.music.ui.theme.LunarThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LunarCoreModelsTest {

    @Test
    fun dspSummaryTagReflectsActiveModes() {
        assertEquals("Auto-HD", DspSettings().summaryTag())
        assertEquals(
            "Auto-HD • 16D Hall • Vocal",
            DspSettings(autoHd = true, spatialMode = SpatialMode.MODE_16D, vocalMode = true).summaryTag()
        )
        assertEquals(
            "Direct",
            DspSettings(autoHd = false, spatialMode = SpatialMode.OFF, vocalMode = false).summaryTag()
        )
    }

    @Test
    fun formatDurationFormatsMinutesAndSeconds() {
        assertEquals("0:00", formatDurationMs(0L))
        assertEquals("3:05", formatDurationMs(185_000L))
        assertEquals("12:40", formatDurationMs(760_000L))
    }

    @Test
    fun curatedThemePresetsHaveSixDistinctEntries() {
        assertEquals(6, LunarThemePreset.entries.size)
        assertTrue(LunarThemePreset.entries.any { it.name == "LUNAR_ECLIPSE" })
        assertTrue(LunarThemePreset.entries.any { it.name == "LIQUID_MESH" })
    }

    @Test
    fun trackSupportsYtMusicAndFallbackUris() {
        val t = Track(
            id = "saavn:1",
            title = "Test",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L,
            source = AudioSource.YT_MUSIC,
            mediaUri = "https://example.com/320.mp4",
            fallbackUris = listOf("https://example.com/160.mp4", "https://example.com/96.mp4"),
            bitrateLabel = "Hi-Fi AAC",
            playCount = 1_500_000_000L,
            isVerifiedArtist = true,
        )
        assertEquals("Catalog", t.source.badge)
        assertEquals(2, t.fallbackUris.size)
        assertEquals("1.5B plays", formatCompactCount(t.playCount))
        assertEquals("445M plays", formatCompactCount(445_000_000L))
        assertEquals("420K plays", formatCompactCount(420_000L))
    }
}
