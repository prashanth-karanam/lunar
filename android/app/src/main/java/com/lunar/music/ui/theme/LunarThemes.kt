package com.lunar.music.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class LunarThemePreset(
    val title: String,
    val inspiration: String,
    val description: String,
    val previewPrimary: Color,
    val previewSecondary: Color,
    val previewDeep: Color,
) {
    LUNAR_ECLIPSE(
        title = "Obsidian Mint",
        inspiration = "Spotify × Tidal Pro",
        description = "Pitch-dark carbon surfaces, razor contrast & electric emerald accents",
        previewPrimary = Color(0xFF1ED760),
        previewSecondary = Color(0xFF22D3EE),
        previewDeep = Color(0xFF07080B),
    ),
    LIQUID_MESH(
        title = "Velvet Pulse",
        inspiration = "Apple Music Liquid",
        description = "Rich midnight plum bloom with crimson-rose glow & silky frosted cards",
        previewPrimary = Color(0xFFFA2D55),
        previewSecondary = Color(0xFFA855F7),
        previewDeep = Color(0xFF0B0710),
    ),
    FLOWING_STREAMER(
        title = "Cyber Stream",
        inspiration = "Salt Neon Edition",
        description = "Abyssal black canvas with vivid cyan aurora & sapphire highlights",
        previewPrimary = Color(0xFF06B6D4),
        previewSecondary = Color(0xFF3B82F6),
        previewDeep = Color(0xFF05080D),
    ),
    BLENDED_PROXIMA(
        title = "Amber Vinyl",
        inspiration = "Warm Tube Hi-Fi",
        description = "Warm espresso dark glass with rich vinyl gold & coral highlights",
        previewPrimary = Color(0xFFF59E0B),
        previewSecondary = Color(0xFFFB7185),
        previewDeep = Color(0xFF0B0907),
    ),
    RETRO_CARD_BLUR(
        title = "Ultraviolet Glass",
        inspiration = "Studio Nocturne",
        description = "Blurred cover-art atmosphere with electric violet & rose frost",
        previewPrimary = Color(0xFF8B5CF6),
        previewSecondary = Color(0xFFEC4899),
        previewDeep = Color(0xFF090A13),
    ),
    OBSIDIAN_GLASS(
        title = "Pure AMOLED",
        inspiration = "Titanium Zero",
        description = "True #000000 OLED black with crisp titanium white contrast",
        previewPrimary = Color(0xFFF8FAFC),
        previewSecondary = Color(0xFF94A3B8),
        previewDeep = Color(0xFF000000),
    ),
}

@Immutable
enum class GlassDensity(val label: String, val fillAlpha: Float, val borderAlpha: Float, val blurDp: Float) {
    SUBTLE("Minimal", 0.14f, 0.08f, 18f),
    FROSTED("Carbon", 0.24f, 0.12f, 34f),
    LIQUID("Frosted", 0.34f, 0.18f, 52f),
}

@Immutable
data class LunarThemeConfig(
    val preset: LunarThemePreset = LunarThemePreset.LUNAR_ECLIPSE,
    val dynamicAlbumTint: Boolean = true,
    val glassDensity: GlassDensity = GlassDensity.FROSTED,
    val cornerRadiusDp: Int = 22,
    val showVisualizer: Boolean = true,
)

@Immutable
data class LunarPalette(
    val primary: Color = Color(0xFF1ED760),
    val secondary: Color = Color(0xFF22D3EE),
    val glow: Color = Color(0xFF10B981),
    val backdropDeep: Color = Color(0xFF07080B),
    val glassTint: Color = Color(0xFF14161E),
    val onSurface: Color = Color(0xFFFFFFFF),
    val onSurfaceMuted: Color = Color(0xFFA1A7B8),
) {
    companion object {
        val DefaultEclipse = LunarPalette()
    }
}
