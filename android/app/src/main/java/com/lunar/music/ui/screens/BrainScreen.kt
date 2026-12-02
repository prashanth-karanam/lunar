package com.lunar.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lunar.music.brain.BrainNextDecision
import com.lunar.music.brain.BrainPlaylistDraft
import com.lunar.music.brain.PlaceholderBrain
import com.lunar.music.model.Track
import com.lunar.music.ui.components.LunarGlassSurface
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig
import kotlinx.coroutines.launch

/**
 * Dedicated `brain` slot inspector & playlist placeholder workbench.
 * Lets you verify pinpoint telemetry signals & test the Brain boundary before
 * attaching the real AI / Vibe Brain later.
 */
@Composable
fun BrainScreen(
    brain: PlaceholderBrain,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onBuildPlaylistPreview: suspend (String) -> BrainPlaylistDraft,
    onNextSongPreview: suspend () -> BrainNextDecision?,
    onPlayTracks: (Track, List<Track>) -> Unit,
) {
    val status by brain.statusFlow.collectAsState()
    val scope = rememberCoroutineScope()

    var prompt by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<BrainPlaylistDraft?>(null) }
    var nextDecision by remember { mutableStateOf<BrainNextDecision?>(null) }
    var recentLogs by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(status.recordedTelemetryCount) {
        recentLogs = brain.loadRecentLogs(10)
    }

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
                    text = "Lunar Brain Slot",
                    color = palette.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Dedicated `brain` placeholder • Ready to plug AI & Vibe Ranking later",
                    color = palette.onSurfaceMuted,
                    fontSize = 12.sp
                )
            }
        }

        // Status Card
        item {
            LunarGlassSurface(palette = palette, config = themeConfig, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column {
                            Text(
                                text = status.engineName,
                                color = palette.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Rust `lunar-brain` + Kotlin `com.lunar.music.brain` wired",
                                color = palette.secondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatChip(
                            label = "Listen Signals",
                            value = status.recordedTelemetryCount.toString(),
                            palette = palette,
                            modifier = Modifier.weight(1f)
                        )
                        StatChip(
                            label = "Search Logs",
                            value = status.recordedSearchCount.toString(),
                            palette = palette,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        text = "Latest: ${status.lastSignalSummary}",
                        color = palette.onSurfaceMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Playlist Prompt Slot Tester
        item {
            LunarGlassSurface(palette = palette, config = themeConfig, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "AI Playlist Builder (Brain Slot)",
                        color = palette.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        placeholder = {
                            Text("e.g. Late night rain drive, warm sub-bass...", color = palette.onSurfaceMuted, fontSize = 13.sp)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primary,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                            focusedTextColor = palette.onSurface,
                            unfocusedTextColor = palette.onSurface,
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(listOf(palette.primary, palette.secondary)))
                                .clickable {
                                    scope.launch { draft = onBuildPlaylistPreview(prompt) }
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = Color(0xFF060913), modifier = Modifier.size(16.dp))
                                Text("Test Playlist Slot", color = Color(0xFF060913), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, palette.primary.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                .clickable {
                                    scope.launch { nextDecision = onNextSongPreview() }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Next Song Slot", color = palette.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    nextDecision?.let { d ->
                        Text(
                            text = "Best Next Placeholder → ${d.track.title} (${d.reason})",
                            color = palette.primary,
                            fontSize = 12.sp
                        )
                    }

                    draft?.let { res ->
                        Spacer(Modifier.height(4.dp))
                        Text(res.title, color = palette.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(res.statusMessage, color = palette.secondary, fontSize = 12.sp)
                        res.tracks.forEach { t ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .clickable { onPlayTracks(t, res.tracks) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(t.title, color = palette.onSurface, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(t.artist, color = palette.onSurfaceMuted, fontSize = 11.sp, maxLines = 1)
                                }
                                Icon(Icons.Rounded.PlayArrow, null, tint = palette.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Captured Telemetry Feed
        item {
            Text(
                text = "Captured Pinpoint Signals (Local SQLite)",
                color = palette.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (recentLogs.isEmpty()) {
            item {
                Text(
                    text = "Play, skip, rewind, or search tracks — pinpoint events appear here automatically ready for Brain.",
                    color = palette.onSurfaceMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            items(recentLogs) { row ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(text = row, color = palette.onSurfaceMuted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun StatChip(
    label: String,
    value: String,
    palette: LunarPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(10.dp)
    ) {
        Text(value, color = palette.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = palette.onSurfaceMuted, fontSize = 11.sp)
    }
}
