package com.lunar.music.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val paletteMemoryCache = LruCache<String, LunarPalette>(64)

@Composable
fun rememberAnimatedLunarPalette(
    artworkUri: String?,
    config: LunarThemeConfig,
): LunarPalette {
    val context = LocalContext.current
    var target by remember { mutableStateOf(basePaletteForPreset(config.preset)) }

    LaunchedEffect(artworkUri, config.preset, config.dynamicAlbumTint) {
        val base = basePaletteForPreset(config.preset)
        if (!config.dynamicAlbumTint || artworkUri.isNullOrBlank()) {
            target = base
            return@LaunchedEffect
        }
        val key = "${config.preset.name}|$artworkUri"
        val cached = paletteMemoryCache.get(key)
        if (cached != null) {
            target = cached
            return@LaunchedEffect
        }
        val extracted = extractArtworkPalette(context, artworkUri, config.preset)
        if (extracted != null) {
            paletteMemoryCache.put(key, extracted)
            target = extracted
        } else {
            target = base
        }
    }

    val animSpec = tween<Color>(durationMillis = 550)
    val primary by animateColorAsState(target.primary, animSpec, label = "primary")
    val secondary by animateColorAsState(target.secondary, animSpec, label = "secondary")
    val glow by animateColorAsState(target.glow, animSpec, label = "glow")
    val deep by animateColorAsState(target.backdropDeep, animSpec, label = "deep")
    val glass by animateColorAsState(target.glassTint, animSpec, label = "glass")

    return remember(primary, secondary, glow, deep, glass, target.onSurface, target.onSurfaceMuted) {
        LunarPalette(
            primary = primary,
            secondary = secondary,
            glow = glow,
            backdropDeep = deep,
            glassTint = glass,
            onSurface = target.onSurface,
            onSurfaceMuted = target.onSurfaceMuted,
        )
    }
}

private fun basePaletteForPreset(preset: LunarThemePreset): LunarPalette = when (preset) {
    LunarThemePreset.LUNAR_ECLIPSE -> LunarPalette(
        primary = Color(0xFF1ED760),
        secondary = Color(0xFF22D3EE),
        glow = Color(0xFF10B981),
        backdropDeep = Color(0xFF07080B),
        glassTint = Color(0xFF14161E),
    )
    LunarThemePreset.LIQUID_MESH -> LunarPalette(
        primary = Color(0xFFFA2D55),
        secondary = Color(0xFFA855F7),
        glow = Color(0xFFEC4899),
        backdropDeep = Color(0xFF0B0710),
        glassTint = Color(0xFF17111F),
    )
    LunarThemePreset.FLOWING_STREAMER -> LunarPalette(
        primary = Color(0xFF06B6D4),
        secondary = Color(0xFF3B82F6),
        glow = Color(0xFF22D3EE),
        backdropDeep = Color(0xFF05080D),
        glassTint = Color(0xFF101622),
    )
    LunarThemePreset.BLENDED_PROXIMA -> LunarPalette(
        primary = Color(0xFFF59E0B),
        secondary = Color(0xFFFB7185),
        glow = Color(0xFFFBBF24),
        backdropDeep = Color(0xFF0B0907),
        glassTint = Color(0xFF181411),
    )
    LunarThemePreset.RETRO_CARD_BLUR -> LunarPalette(
        primary = Color(0xFF8B5CF6),
        secondary = Color(0xFFEC4899),
        glow = Color(0xFFA78BFA),
        backdropDeep = Color(0xFF090A13),
        glassTint = Color(0xFF151727),
    )
    LunarThemePreset.OBSIDIAN_GLASS -> LunarPalette(
        primary = Color(0xFFF8FAFC),
        secondary = Color(0xFF94A3B8),
        glow = Color(0xFF60A5FA),
        backdropDeep = Color(0xFF000000),
        glassTint = Color(0xFF101115),
    )
}

private suspend fun extractArtworkPalette(
    context: Context,
    artworkUri: String,
    preset: LunarThemePreset,
): LunarPalette? = withContext(Dispatchers.IO) {
    try {
        val loader = context.imageLoader
        val req = ImageRequest.Builder(context)
            .data(artworkUri)
            .size(96, 96)
            .allowHardware(false)
            .build()
        val result = loader.execute(req) as? SuccessResult ?: return@withContext null
        val bitmap: Bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@withContext null
        val sw = Palette.from(bitmap).maximumColorCount(10).generate()

        val base = basePaletteForPreset(preset)
        val vibrant = sw.vibrantSwatch?.rgb?.let(::Color)
            ?: sw.lightVibrantSwatch?.rgb?.let(::Color)
            ?: base.primary
        val muted = sw.darkVibrantSwatch?.rgb?.let(::Color)
            ?: sw.mutedSwatch?.rgb?.let(::Color)
            ?: base.secondary
        val darkDom = sw.darkMutedSwatch?.rgb?.let(::Color)
            ?: sw.dominantSwatch?.rgb?.let(::Color)
            ?: base.backdropDeep

        val isAmoled = preset == LunarThemePreset.OBSIDIAN_GLASS
        val deep = if (isAmoled) {
            Color.Black
        } else {
            lerp(base.backdropDeep, darkDom, 0.44f)
        }
        val glass = if (isAmoled) {
            Color(0xFF0E1014)
        } else {
            lerp(base.glassTint, darkDom, 0.36f)
        }
        val accentedPrimary = if (preset == LunarThemePreset.OBSIDIAN_GLASS) {
            base.primary
        } else {
            lerp(vibrant, base.primary, 0.14f)
        }

        LunarPalette(
            primary = lerp(accentedPrimary, Color.White, 0.12f),
            secondary = lerp(muted, Color.White, 0.16f),
            glow = vibrant,
            backdropDeep = deep,
            glassTint = glass,
        )
    } catch (_: Throwable) {
        null
    }
}
