package com.lunar.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lunar.music.model.DspSettings
import com.lunar.music.model.SmartSettings
import com.lunar.music.ui.components.LunarGlassSurface
import com.lunar.music.ui.components.LunarTogglePill
import com.lunar.music.ui.theme.GlassDensity
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig
import com.lunar.music.ui.theme.LunarThemePreset
import kotlin.math.roundToInt

@Composable
fun SettingsThemesScreen(
    themeConfig: LunarThemeConfig,
    palette: LunarPalette,
    dsp: DspSettings,
    smart: SmartSettings,
    aaudioActive: Boolean,
    onSelectPreset: (LunarThemePreset) -> Unit,
    onUpdateTheme: ((LunarThemeConfig) -> LunarThemeConfig) -> Unit,
    onUpdateDsp: ((DspSettings) -> DspSettings) -> Unit,
    onToggleAwarenessConversation: (Boolean) -> Unit,
    onToggleHazardDucking: (Boolean) -> Unit,
    onTogglePocketDoubleTap: (Boolean) -> Unit,
    onToggleFaceDownMute: (Boolean) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onToggleFloatingMiniPill: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 160.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Themes & Smart Engine",
                    color = palette.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Inspired by top players • ${if (aaudioActive) "AAudio Native Active" else "AudioTrack + Rust DSP"}",
                    color = palette.onSurfaceMuted,
                    fontSize = 12.sp
                )
            }
        }

        // Theme Studio
        item {
            Text(
                text = "Glassmorphic Theme Presets",
                color = palette.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(LunarThemePreset.entries, key = { it.name }) { preset ->
                    val selected = themeConfig.preset == preset
                    LunarGlassSurface(
                        palette = palette,
                        config = themeConfig,
                        cornerRadius = 20.dp,
                        modifier = Modifier
                            .width(205.dp)
                            .border(
                                width = if (selected) 1.5.dp else 0.7.dp,
                                color = if (selected) preset.previewPrimary else Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(20.dp)
                            )
                            .clickable { onSelectPreset(preset) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = preset.inspiration.uppercase(),
                                    color = preset.previewPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(preset.previewDeep, preset.previewPrimary, preset.previewSecondary).forEach { dot ->
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(dot)
                                                .border(0.6.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(5.dp))
                                        )
                                    }
                                }
                            }
                            Text(
                                text = preset.title,
                                color = if (selected) preset.previewPrimary else palette.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = preset.description,
                                color = palette.onSurfaceMuted,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }

        item {
            LunarGlassSurface(palette = palette, config = themeConfig, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingSwitchRow(
                        title = "Dynamic Album-Art Tinting",
                        subtitle = "Smoothly morph glass & accents to match current cover art",
                        checked = themeConfig.dynamicAlbumTint,
                        palette = palette,
                        onCheckedChange = { v -> onUpdateTheme { it.copy(dynamicAlbumTint = v) } }
                    )
                    SettingSwitchRow(
                        title = "Live Rust FFT Spectrum",
                        subtitle = "24-band audio-reactive bar meter on Now Playing",
                        checked = themeConfig.showVisualizer,
                        palette = palette,
                        onCheckedChange = { v -> onUpdateTheme { it.copy(showVisualizer = v) } }
                    )

                    Text("Glass Density", color = palette.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassDensity.entries.forEach { d ->
                            LunarTogglePill(
                                label = d.label,
                                active = themeConfig.glassDensity == d,
                                palette = palette,
                                onClick = { onUpdateTheme { it.copy(glassDensity = d) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Seamless Playback & Rust DSP
        item {
            Text(
                text = "Seamless Transitions & Rust DSP",
                color = palette.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            LunarGlassSurface(palette = palette, config = themeConfig, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingSwitchRow(
                        title = "Auto Silence Trimmer",
                        subtitle = "Cuts leading dead air before playback starts",
                        checked = dsp.silenceTrim,
                        palette = palette,
                        onCheckedChange = { v -> onUpdateDsp { it.copy(silenceTrim = v) } }
                    )

                    Text(
                        text = "Auto-Crossfade Duration: ${dsp.crossfadeSeconds}s",
                        color = palette.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = dsp.crossfadeSeconds.toFloat(),
                        onValueChange = { v -> onUpdateDsp { it.copy(crossfadeSeconds = v.roundToInt()) } },
                        valueRange = 1f..10f,
                        steps = 8,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.onSurface,
                            activeTrackColor = palette.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                        )
                    )
                }
            }
        }

        // Smart Earphone & Zero-Touch Intelligence
        item {
            Text(
                text = "Smart Earphone & Zero-Touch Controls",
                color = palette.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            LunarGlassSurface(palette = palette, config = themeConfig, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingSwitchRow(
                        title = "Conversation Awareness (Auto-Duck)",
                        subtitle = "RAM-only mic speech detection fades music to ~13% when earphones connected",
                        checked = smart.conversationAwareness,
                        palette = palette,
                        onCheckedChange = onToggleAwarenessConversation
                    )
                    SettingSwitchRow(
                        title = "Hazard / Alert Ducking",
                        subtitle = "Ducks briefly on sudden loud horn or siren spikes",
                        checked = smart.hazardDucking,
                        palette = palette,
                        onCheckedChange = onToggleHazardDucking
                    )
                    SettingSwitchRow(
                        title = "Pocket Double-Tap",
                        subtitle = "Double-tap phone in pocket while covered to Play/Pause",
                        checked = smart.pocketDoubleTap,
                        palette = palette,
                        onCheckedChange = onTogglePocketDoubleTap
                    )
                    SettingSwitchRow(
                        title = "Face-Down Quick Mute",
                        subtitle = "Flip phone face-down on desk to mute; flip up to resume",
                        checked = smart.faceDownMute,
                        palette = palette,
                        onCheckedChange = onToggleFaceDownMute
                    )
                    SettingSwitchRow(
                        title = "Movable Floating Mini-Pill Overlay",
                        subtitle = "Draggable glass pill over other apps (overlay permission only — zero Accessibility)",
                        checked = smart.floatingMiniPill,
                        palette = palette,
                        onCheckedChange = onToggleFloatingMiniPill
                    )

                    Text("Sleep Fade-Out Timer", color = palette.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m").forEach { (mins, lbl) ->
                            LunarTogglePill(
                                label = lbl,
                                active = smart.sleepFadeMinutes == mins,
                                palette = palette,
                                onClick = { onSetSleepTimerMinutes(mins) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    palette: LunarPalette,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = palette.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.onSurfaceMuted, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF060913),
                checkedTrackColor = palette.primary,
                uncheckedThumbColor = palette.onSurfaceMuted,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}
