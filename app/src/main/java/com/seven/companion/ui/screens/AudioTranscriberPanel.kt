package com.seven.companion.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.seven.companion.ui.AudioStudioUiState
import com.seven.companion.ui.theme.LocalSevenColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioTranscriberPanel(
    state: AudioStudioUiState,
    onPickAudio: (Uri) -> Unit,
    onSaveToVault: () -> Unit,
    onSaveToJournal: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val clipboard = LocalClipboardManager.current

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onPickAudio(uri)
    }

    val launchPicker = {
        audioPicker.launch(arrayOf("audio/*"))
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("studio_audio_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state) {
                is AudioStudioUiState.Idle -> {
                    item {
                        Surface(
                            color = colors.surface.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, pigeon.iridescentPlum.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                                .testTag("studio_audio_empty_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = pigeon.iridescentPlum,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "GEMINI AUDIO TRANSCRIBER",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = pigeon.iridescentPlum
                                        )
                                        Text(
                                            text = "VERBATIM TRANSCRIPT • SPEAKERS • KEY TAKEAWAYS",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = pigeon.iridescentTeal
                                        )
                                    }
                                }

                                Text(
                                    text = "Upload any voice note, interview, lecture, or meeting recording to generate an accurate verbatim transcript with timestamps, speaker highlights, and action items.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurface
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("MP3", "WAV", "M4A", "OGG", "FLAC", "AAC").forEach { fmt ->
                                        AssistChip(
                                            onClick = launchPicker,
                                            label = { Text(fmt, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }

                                Button(
                                    onClick = launchPicker,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("studio_audio_upload_button")
                                ) {
                                    Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(8.dp))
                                    Text("Select Audio File to Transcribe")
                                }

                                Text(
                                    text = "Audio files up to 18 MB • Zero storage or microphone permissions needed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                is AudioStudioUiState.Loading -> {
                    item {
                        Surface(
                            color = colors.surface.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, pigeon.iridescentPlum.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                .testTag("studio_audio_loading_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = pigeon.iridescentPlum,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = state.fileName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = state.status,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                is AudioStudioUiState.Error -> {
                    item {
                        Surface(
                            color = colors.errorContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, colors.error.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                .testTag("studio_audio_error_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = "Transcription error",
                                        tint = colors.error
                                    )
                                    Text(
                                        text = "TRANSCRIPTION FAILED",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.onErrorContainer
                                    )
                                }
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onErrorContainer
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = launchPicker,
                                        modifier = Modifier.testTag("studio_audio_retry_button")
                                    ) {
                                        Text("Choose Another Audio")
                                    }
                                    OutlinedButton(onClick = onReset) {
                                        Text("Clear")
                                    }
                                }
                            }
                        }
                    }
                }

                is AudioStudioUiState.Success -> {
                    item {
                        Surface(
                            color = colors.surface.copy(alpha = 0.94f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, pigeon.iridescentPlum.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                .testTag("studio_audio_result_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.GraphicEq,
                                            contentDescription = null,
                                            tint = pigeon.iridescentPlum
                                        )
                                        Column {
                                            Text(
                                                text = state.result.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = colors.onSurface
                                            )
                                            Text(
                                                text = "${state.result.language} • ${state.audio.displayName} • ${formatByteSize(state.audio.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = pigeon.iridescentTeal
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = launchPicker,
                                        modifier = Modifier.testTag("studio_audio_replace_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Transcribe another audio file",
                                            tint = pigeon.iridescentPlum
                                        )
                                    }
                                }

                                if (state.result.summary.isNotBlank()) {
                                    HorizontalDivider(color = colors.outlineVariant)
                                    Text(
                                        text = "SUMMARY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pigeon.iridescentTeal
                                    )
                                    Text(
                                        text = state.result.summary,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.onSurface
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(state.result.transcript))
                                            onCopiedNotice("Transcript copied to clipboard.")
                                        },
                                        modifier = Modifier.testTag("studio_audio_copy_button")
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text("Copy Text")
                                    }
                                    OutlinedButton(
                                        onClick = onSaveToVault,
                                        enabled = !state.savedToVault,
                                        modifier = Modifier.testTag("studio_audio_save_vault_button")
                                    ) {
                                        Icon(
                                            imageVector = if (state.savedToVault) Icons.Default.BookmarkAdded else Icons.Default.BookmarkBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(if (state.savedToVault) "In Vault" else "Save Vault")
                                    }
                                    OutlinedButton(
                                        onClick = onSaveToJournal,
                                        enabled = !state.savedToJournal,
                                        modifier = Modifier.testTag("studio_audio_save_journal_button")
                                    ) {
                                        Icon(Icons.Default.Book, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(if (state.savedToJournal) "In Journal" else "To Journal")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            color = colors.surface.copy(alpha = 0.90f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(0.8.dp, colors.outlineVariant, RoundedCornerShape(16.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "VERBATIM TRANSCRIPT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pigeon.iridescentPlum
                                )
                                Text(
                                    text = state.result.transcript,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurface
                                )
                            }
                        }
                    }

                    if (state.result.segments.isNotEmpty()) {
                        item {
                            Surface(
                                color = colors.surface.copy(alpha = 0.90f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(0.8.dp, pigeon.iridescentTeal.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "TIMELINE HIGHLIGHTS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pigeon.iridescentTeal
                                    )
                                    state.result.segments.forEachIndexed { idx, seg ->
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    text = seg.timestamp,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = pigeon.roostGold,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = seg.speaker,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = pigeon.iridescentPlum
                                                )
                                            }
                                            Text(
                                                text = seg.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.onSurface
                                            )
                                        }
                                        if (idx < state.result.segments.lastIndex) {
                                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.result.actionItems.isNotEmpty()) {
                        item {
                            Surface(
                                color = colors.surface.copy(alpha = 0.90f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(0.8.dp, pigeon.roostGold.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "KEY TAKEAWAYS & ACTION ITEMS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pigeon.roostGold
                                    )
                                    state.result.actionItems.forEach { itemText ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Text(
                                                text = "•",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = pigeon.roostGold,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = itemText,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}
