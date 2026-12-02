package com.lunar.music.ui.components

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lunar.music.model.DspSettings
import com.lunar.music.model.SpatialMode
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig
import com.lunar.music.ui.theme.LunarThemePreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LunarDynamicBackdrop(
    config: LunarThemeConfig,
    palette: LunarPalette,
    artworkUri: String?,
    spectrumBands: List<Float>,
    isPlaying: Boolean,
    animate: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // Feed / Search / Library screens use a zero-invalidation cached ambient gradient so 120Hz scrolling stays locked with zero redraw churn.
    if (!animate && config.preset != LunarThemePreset.BLENDED_PROXIMA && config.preset != LunarThemePreset.RETRO_CARD_BLUR) {
        Box(
            modifier = modifier
                .background(palette.backdropDeep)
                .drawWithCache {
                    val primaryGlow = palette.glow.copy(alpha = if (config.preset == LunarThemePreset.OBSIDIAN_GLASS) 0.08f else 0.20f)
                    val secondaryGlow = palette.secondary.copy(alpha = if (config.preset == LunarThemePreset.OBSIDIAN_GLASS) 0.04f else 0.12f)
                    val bTop = Brush.radialGradient(
                        listOf(primaryGlow, Color.Transparent),
                        center = Offset(size.width * 0.80f, size.height * 0.10f),
                        radius = size.width * 0.85f
                    )
                    val bLeft = Brush.radialGradient(
                        listOf(secondaryGlow, Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.35f),
                        radius = size.width * 0.70f
                    )
                    onDrawBehind {
                        drawRect(bTop)
                        drawRect(bLeft)
                    }
                }
        )
        return
    }

    val bassEnergy = (spectrumBands.take(4).average().toFloat()).coerceIn(0f, 1f)
    val inf = rememberInfiniteTransition(label = "lunar_backdrop")
    val drift by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7_500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "drift"
    )

    Box(modifier = modifier.background(palette.backdropDeep)) {
        when (config.preset) {
            LunarThemePreset.BLENDED_PROXIMA -> {
                if (!artworkUri.isNullOrBlank()) {
                    AsyncImage(
                        model = artworkUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                            .alpha(0.58f)
                            .then(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Modifier.blur(12.dp)
                                } else Modifier
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to palette.backdropDeep.copy(alpha = 0.25f),
                                0.45f to palette.backdropDeep.copy(alpha = 0.85f),
                                1.0f to palette.backdropDeep,
                            )
                        )
                )
            }

            LunarThemePreset.RETRO_CARD_BLUR -> {
                if (!artworkUri.isNullOrBlank()) {
                    AsyncImage(
                        model = artworkUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.45f)
                            .then(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Modifier.blur(config.glassDensity.blurDp.dp)
                                } else Modifier
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    palette.backdropDeep.copy(alpha = 0.45f),
                                    palette.backdropDeep.copy(alpha = 0.78f),
                                    palette.backdropDeep.copy(alpha = 0.94f),
                                )
                            )
                        )
                )
            }

            LunarThemePreset.FLOWING_STREAMER -> {
                val activeEnergy = if (isPlaying) 0.14f + bassEnergy * 0.26f else 0.12f
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    for (layer in 0..2) {
                        val phase = drift + layer * 1.4f
                        val path = Path().apply {
                            val baseY = h * (0.24f + layer * 0.18f)
                            moveTo(0f, baseY)
                            cubicTo(
                                w * 0.30f, baseY + sin(phase) * h * 0.12f,
                                w * 0.70f, baseY + cos(phase * 1.3f) * h * 0.14f,
                                w, baseY + sin(phase + 1f) * h * 0.08f
                            )
                        }
                        val col = when (layer) {
                            0 -> palette.primary
                            1 -> palette.secondary
                            else -> palette.glow
                        }
                        drawPath(
                            path = path,
                            brush = Brush.horizontalGradient(
                                listOf(Color.Transparent, col.copy(alpha = activeEnergy), Color.Transparent)
                            ),
                            style = Stroke(width = (85f + layer * 35f), cap = StrokeCap.Round)
                        )
                    }
                }
            }

            LunarThemePreset.LIQUID_MESH -> {
                val pulse = if (isPlaying) 1f + bassEnergy * 0.22f else 1f
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val c1 = Offset(w * (0.25f + 0.18f * cos(drift)), h * (0.22f + 0.12f * sin(drift)))
                    val c2 = Offset(w * (0.76f + 0.15f * sin(drift * 0.8f)), h * (0.48f + 0.14f * cos(drift)))
                    val c3 = Offset(w * (0.42f + 0.20f * sin(drift + 2f)), h * (0.78f + 0.08f * cos(drift)))

                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(palette.primary.copy(alpha = 0.42f), Color.Transparent),
                            center = c1,
                            radius = w * 0.75f * pulse
                        ),
                        center = c1,
                        radius = w * 0.75f * pulse
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(palette.secondary.copy(alpha = 0.38f), Color.Transparent),
                            center = c2,
                            radius = w * 0.80f * pulse
                        ),
                        center = c2,
                        radius = w * 0.80f * pulse
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(palette.glow.copy(alpha = 0.30f), Color.Transparent),
                            center = c3,
                            radius = w * 0.65f
                        ),
                        center = c3,
                        radius = w * 0.65f
                    )
                }
            }

            LunarThemePreset.OBSIDIAN_GLASS -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(palette.primary.copy(alpha = 0.13f), Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.14f),
                            radius = size.width * 0.72f
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.14f),
                        radius = size.width * 0.72f
                    )
                }
            }

            LunarThemePreset.LUNAR_ECLIPSE -> {
                val pulse = if (isPlaying) 1f + bassEnergy * 0.24f else 1f
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cTop = Offset(
                        size.width * (0.50f + 0.22f * cos(drift)),
                        size.height * (0.24f + 0.08f * sin(drift))
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(palette.glow.copy(alpha = 0.48f), Color.Transparent),
                            center = cTop,
                            radius = size.width * 0.78f * pulse
                        ),
                        center = cTop,
                        radius = size.width * 0.78f * pulse
                    )
                    val cBot = Offset(
                        size.width * (0.28f + 0.18f * sin(drift)),
                        size.height * (0.76f + 0.06f * cos(drift))
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(palette.secondary.copy(alpha = 0.34f), Color.Transparent),
                            center = cBot,
                            radius = size.width * 0.72f * pulse
                        ),
                        center = cBot,
                        radius = size.width * 0.72f * pulse
                    )
                }
            }
        }
    }
}

@Composable
fun LunarGlassSurface(
    palette: LunarPalette,
    config: LunarThemeConfig,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = config.cornerRadiusDp.dp,
    minFillAlpha: Float = 0f,
    useGradient: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseAlpha = if (config.preset == LunarThemePreset.OBSIDIAN_GLASS) {
        0.72f
    } else {
        (config.glassDensity.fillAlpha + 0.56f).coerceAtMost(0.92f)
    }
    val fillAlpha = baseAlpha.coerceAtLeast(minFillAlpha)
    val borderCol = Color.White.copy(alpha = (config.glassDensity.borderAlpha * 0.55f).coerceIn(0.05f, 0.14f))

    val styledModifier = if (useGradient) {
        modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.glassTint.copy(alpha = fillAlpha),
                        palette.backdropDeep.copy(alpha = (fillAlpha + 0.12f).coerceAtMost(0.97f)),
                    )
                )
            )
            .border(width = 0.8.dp, color = borderCol, shape = shape)
    } else {
        modifier
            .clip(shape)
            .background(palette.glassTint.copy(alpha = fillAlpha))
            .border(width = 0.7.dp, color = borderCol, shape = shape)
    }

    Box(modifier = styledModifier, content = content)
}

@Composable
fun LunarArtworkThumbnail(
    artworkUri: String?,
    title: String?,
    palette: LunarPalette,
    isCurrent: Boolean = false,
    iconSize: Dp = 22.dp,
    decodeSizePx: Int = 360,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var loadFailed by remember(artworkUri) { mutableStateOf(false) }
    var isLoading by remember(artworkUri) { mutableStateOf(!artworkUri.isNullOrBlank()) }
    val showFallback = artworkUri.isNullOrBlank() || loadFailed || isLoading
    val cropLetterbox = artworkUri?.contains("hqdefault.jpg", ignoreCase = true) == true
    val request = remember(artworkUri, decodeSizePx) {
        if (artworkUri.isNullOrBlank()) null
        else ImageRequest.Builder(context)
            .data(artworkUri)
            .size(decodeSizePx)
            .crossfade(140)
            .build()
    }

    Box(
        modifier = modifier.background(palette.glassTint),
        contentAlignment = Alignment.Center
    ) {
        if (request != null && !loadFailed) {
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                onLoading = { isLoading = true },
                onError = {
                    isLoading = false
                    loadFailed = true
                },
                onSuccess = {
                    isLoading = false
                    loadFailed = false
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (cropLetterbox) {
                            scaleX = 1.38f
                            scaleY = 1.38f
                        }
                    }
            )
        }
        if (showFallback) {
            Icon(
                imageVector = if (isCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = palette.primary.copy(alpha = 0.82f),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun RustSpectrumVisualizer(
    bands: List<Float>,
    palette: LunarPalette,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (bands.isEmpty()) return@Canvas
        val count = bands.size
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val maxHeight = size.height

        for (i in 0 until count) {
            val mag = bands[i].coerceIn(0.03f, 1.0f)
            val h = (mag * maxHeight).coerceAtLeast(4.dp.toPx())
            val x = i * (barWidth + gap)
            val y = maxHeight - h
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(palette.primary, palette.secondary.copy(alpha = 0.65f))
                ),
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun DspQuickPillsRow(
    dsp: DspSettings,
    palette: LunarPalette,
    onToggleAutoHd: () -> Unit,
    onCycleSpatial: () -> Unit,
    onToggleVocal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LunarTogglePill(
            label = "Auto-HD",
            active = dsp.autoHd,
            palette = palette,
            onClick = onToggleAutoHd,
            modifier = Modifier.weight(1f)
        )
        LunarTogglePill(
            label = if (dsp.spatialMode == SpatialMode.OFF) "8D / 16D" else dsp.spatialMode.label,
            active = dsp.spatialMode != SpatialMode.OFF,
            palette = palette,
            onClick = onCycleSpatial,
            modifier = Modifier.weight(1f)
        )
        LunarTogglePill(
            label = "Vocal",
            active = dsp.vocalMode,
            palette = palette,
            onClick = onToggleVocal,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun LunarTogglePill(
    label: String,
    active: Boolean,
    palette: LunarPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (active) palette.primary.copy(alpha = 0.20f)
                else palette.glassTint.copy(alpha = 0.85f)
            )
            .border(
                width = 0.8.dp,
                color = if (active) palette.primary.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.09f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) palette.primary else palette.onSurfaceMuted,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
