package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.search.audio.TtsExportFormat
import com.example.search.audio.TtsUiState
import com.example.search.engine.TextAnalysis
import java.util.Locale

private val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
private val SLEEP_PRESETS_MINUTES = listOf(0, 5, 15, 30, 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsReaderSheet(
    state: TtsUiState,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onStepChunk: (Int) -> Unit,
    onJumpToChunk: (Int) -> Unit,
    onSelectVoice: (String) -> Unit,
    onToggleShowAllVoices: (Boolean) -> Unit,
    onRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onExportFormatChange: (TtsExportFormat) -> Unit = {},
    onSleepTimerChange: (Int) -> Unit = {},
    onExportAudio: () -> Unit,
    onInstallVoices: () -> Unit,
    onDismissError: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Play regardless of whether user grants notification permission
        onPlay()
    }

    val handlePlayWithNotificationCheck = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onPlay()
        }
    }

    LaunchedEffect(state.currentChunkIndex, state.chunks.size) {
        if (state.chunks.isNotEmpty() && state.currentChunkIndex in state.chunks.indices) {
            listState.animateScrollToItem(state.currentChunkIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("tts_reader_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = state.sourceType.badge,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.title.ifBlank { "TTS Audio Reader" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val host = if (state.sourceUrl.isNotBlank()) TextAnalysis.extractHost(state.sourceUrl) else "On-device Australian voice reader"
                    Text(
                        text = host,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("tts_close_sheet_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close TTS Reader")
                }
            }

            if (state.isPreparingText) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = if (state.sourceType.badge == "PDF") {
                                "Downloading & extracting text from PDF..."
                            } else {
                                "Extracting clean readable text..."
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (state.resumedFromChunk != null && state.chunks.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.History,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Resumed from section ${state.resumedFromChunk + 1} of ${state.chunks.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onJumpToChunk(0) }) {
                            Text("Start over", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Dismiss error",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            if (!state.lastSavedAudioPath.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DownloadForOffline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Saved audio: ${state.lastSavedAudioPath}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Transcript with live word-level highlighting
            if (state.chunks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Section ${state.currentChunkIndex + 1} of ${state.chunks.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.sleepRemainingSeconds > 0) {
                            val mins = state.sleepRemainingSeconds / 60
                            val secs = state.sleepRemainingSeconds % 60
                            Text(
                                text = "Sleep ${String.format(Locale.US, "%d:%02d", mins, secs)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "Tap any section to jump",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { state.progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    val wordHighlightBg = MaterialTheme.colorScheme.tertiaryContainer
                    val wordHighlightFg = MaterialTheme.colorScheme.onTertiaryContainer
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 110.dp, max = 190.dp)
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(state.chunks) { idx, chunkText ->
                                val isActive = idx == state.currentChunkIndex
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToChunk(idx) }
                                        .testTag("tts_chunk_$idx")
                                ) {
                                    val annotated = if (
                                        isActive &&
                                        state.spokenRangeStart >= 0 &&
                                        state.spokenRangeEnd > state.spokenRangeStart &&
                                        state.spokenRangeEnd <= chunkText.length
                                    ) {
                                        buildAnnotatedString {
                                            append(chunkText)
                                            addStyle(
                                                style = SpanStyle(
                                                    background = wordHighlightBg,
                                                    color = wordHighlightFg,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                start = state.spokenRangeStart,
                                                end = state.spokenRangeEnd
                                            )
                                        }
                                    } else null

                                    if (annotated != null) {
                                        Text(
                                            text = annotated,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    } else {
                                        Text(
                                            text = chunkText,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Playback controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onStepChunk(-1) },
                    enabled = state.hasDocument && state.currentChunkIndex > 0,
                    modifier = Modifier.testTag("tts_prev_button")
                ) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous section")
                }
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = { if (state.isPlaying) onPause() else handlePlayWithNotificationCheck() },
                    enabled = state.hasDocument && !state.isExportingAudio,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("tts_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onStop,
                    enabled = state.hasDocument,
                    modifier = Modifier.testTag("tts_stop_button")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = "Stop")
                }
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = { onStepChunk(1) },
                    enabled = state.hasDocument && state.currentChunkIndex < state.chunks.lastIndex,
                    modifier = Modifier.testTag("tts_next_button")
                ) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next section")
                }
            }

            HorizontalDivider()

            // Australian Voice Picker
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.RecordVoiceOver,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (state.hasAustralianVoice) {
                                "Australian Voices (en-AU)"
                            } else {
                                "Voices (No en-AU installed)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (state.voices.isNotEmpty() && state.hasAustralianVoice) {
                        TextButton(
                            onClick = { onToggleShowAllVoices(!state.showAllEnglishVoices) },
                            modifier = Modifier.testTag("tts_toggle_all_voices_button")
                        ) {
                            Text(if (state.showAllEnglishVoices) "AU only" else "All EN")
                        }
                    }
                }

                val visibleVoices = if (state.showAllEnglishVoices || !state.hasAustralianVoice) {
                    state.voices
                } else {
                    state.australianVoices
                }

                if (visibleVoices.isEmpty()) {
                    Text(
                        text = if (state.isInitialized) "Using system default TTS voice." else "Initializing device speech voices...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        visibleVoices.forEach { voice ->
                            FilterChip(
                                selected = voice.id == state.selectedVoiceId,
                                onClick = { onSelectVoice(voice.id) },
                                label = { Text(voice.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("tts_voice_chip_${voice.localeTag}")
                            )
                        }
                    }
                }

                if (state.isInitialized && !state.hasAustralianVoice) {
                    OutlinedButton(
                        onClick = onInstallVoices,
                        modifier = Modifier.testTag("tts_install_au_voice_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Install Australian (en-AU) voice pack")
                    }
                }
            }

            // Speed & Pitch + Sleep Timer
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Speed ${String.format(Locale.US, "%.2f", state.speechRate)}×",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SPEED_PRESETS.forEach { speed ->
                        FilterChip(
                            selected = kotlin.math.abs(state.speechRate - speed) < 0.05f,
                            onClick = { onRateChange(speed) },
                            label = { Text("${String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')}×") },
                            modifier = Modifier.testTag("tts_speed_${(speed * 100).toInt()}")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Pitch ${String.format(Locale.US, "%.2f", state.pitch)}×",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(76.dp)
                    )
                    Slider(
                        value = state.pitch,
                        onValueChange = onPitchChange,
                        valueRange = 0.75f..1.5f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tts_pitch_slider")
                    )
                }

                // Sleep timer chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.Bedtime,
                        contentDescription = "Sleep timer",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SLEEP_PRESETS_MINUTES.forEach { mins ->
                        FilterChip(
                            selected = state.sleepTimerMinutes == mins,
                            onClick = { onSleepTimerChange(mins) },
                            label = { Text(if (mins == 0) "Off" else "${mins}m") },
                            modifier = Modifier.testTag("tts_sleep_$mins")
                        )
                    }
                }
            }

            // Audio Export Format & Button (M4A / WAV)
            if (state.isExportingAudio) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Rendering ${state.exportFormat.label} audio (${state.exportCompleted}/${state.exportTotal} sections)...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(
                        progress = {
                            if (state.exportTotal <= 0) 0f
                            else state.exportCompleted.toFloat() / state.exportTotal.toFloat()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TtsExportFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = state.exportFormat == fmt,
                        onClick = { onExportFormatChange(fmt) },
                        label = { Text(fmt.label) },
                        modifier = Modifier.testTag("tts_export_fmt_${fmt.code}")
                    )
                }
                Button(
                    onClick = onExportAudio,
                    enabled = state.hasDocument && state.isInitialized && !state.isExportingAudio,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("tts_download_wav_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (state.isExportingAudio) {
                            "Exporting..."
                        } else {
                            "Download .${state.exportFormat.label}"
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Compact docked mini-player bar shown whenever a TTS document is loaded and the full sheet is closed.
 */
@Composable
fun TtsMiniPlayerBar(
    state: TtsUiState,
    onExpand: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable { onExpand() }
            .testTag("tts_mini_player_bar"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Filled.Headphones,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title.ifBlank { "TTS Reader" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val voiceTag = if (state.selectedVoice?.isAustralian == true) "en-AU" else (state.selectedVoice?.localeTag ?: "TTS")
                val sleepSuffix = if (state.sleepRemainingSeconds > 0) " · ${state.sleepRemainingSeconds / 60 + 1}m" else ""
                Text(
                    text = "${state.sourceType.badge} · $voiceTag · ${state.currentChunkIndex + 1}/${state.chunks.size}$sleepSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            IconButton(
                onClick = { if (state.isPlaying) onPause() else onPlay() },
                modifier = Modifier.testTag("tts_mini_play_pause_button")
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause audio" else "Play audio",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            IconButton(
                onClick = onExpand,
                modifier = Modifier.testTag("tts_mini_expand_button")
            ) {
                Icon(
                    Icons.Filled.ExpandLess,
                    contentDescription = "Open TTS reader",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("tts_mini_close_button")
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Close audio player",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
