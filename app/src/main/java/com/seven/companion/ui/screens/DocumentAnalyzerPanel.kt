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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.seven.companion.ai.OfficeDocumentExtractor
import com.seven.companion.ui.DocumentStudioUiState
import com.seven.companion.ui.theme.LocalSevenColors
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentAnalyzerPanel(
    state: DocumentStudioUiState,
    onPickDocument: (Uri) -> Unit,
    onAskQuestion: (String) -> Unit,
    onSaveToVault: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onPickDocument(uri)
    }

    val launchPicker = {
        documentPicker.launch(OfficeDocumentExtractor.SUPPORTED_DOC_MIMES)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("studio_docs_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state) {
                is DocumentStudioUiState.Idle -> {
                    item {
                        DocumentHeroEmptyCard(onPickFile = launchPicker)
                    }
                }

                is DocumentStudioUiState.Loading -> {
                    item {
                        Surface(
                            color = colors.surface.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, pigeon.iridescentTeal.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                .testTag("studio_docs_loading_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = pigeon.iridescentTeal,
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

                is DocumentStudioUiState.Error -> {
                    item {
                        Surface(
                            color = colors.errorContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, colors.error.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                .testTag("studio_docs_error_card")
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
                                        contentDescription = "Analysis error",
                                        tint = colors.error
                                    )
                                    Text(
                                        text = "DOCUMENT ANALYSIS FAILED",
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
                                        modifier = Modifier.testTag("studio_docs_retry_button")
                                    ) {
                                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text("Choose File")
                                    }
                                    OutlinedButton(onClick = onReset) {
                                        Text("Clear")
                                    }
                                }
                            }
                        }
                    }
                }

                is DocumentStudioUiState.Ready -> {
                    item {
                        Surface(
                            color = colors.surface.copy(alpha = 0.94f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, pigeon.iridescentTeal.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                .testTag("studio_docs_summary_card")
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
                                            imageVector = Icons.Default.Description,
                                            contentDescription = null,
                                            tint = pigeon.iridescentTeal
                                        )
                                        Column {
                                            Text(
                                                text = state.analysis.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = colors.onSurface
                                            )
                                            Text(
                                                text = "${state.analysis.documentType} • ${state.document.kind.label} • ${formatByteSize(state.document.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = pigeon.iridescentPlum
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = launchPicker,
                                        modifier = Modifier.testTag("studio_docs_replace_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Analyze another document",
                                            tint = pigeon.iridescentTeal
                                        )
                                    }
                                }

                                HorizontalDivider(color = colors.outlineVariant)

                                Text(
                                    text = "EXECUTIVE SUMMARY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pigeon.iridescentTeal
                                )
                                Text(
                                    text = state.analysis.executiveSummary,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurface
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onSaveToVault,
                                        enabled = !state.savedToVault,
                                        modifier = Modifier.testTag("studio_docs_save_vault_button")
                                    ) {
                                        Icon(
                                            imageVector = if (state.savedToVault) Icons.Default.BookmarkAdded else Icons.Default.BookmarkBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(if (state.savedToVault) "Saved to Vault" else "Save to Vault")
                                    }
                                    OutlinedButton(
                                        onClick = launchPicker,
                                        modifier = Modifier.testTag("studio_docs_new_file_button")
                                    ) {
                                        Text("New File")
                                    }
                                }
                            }
                        }
                    }

                    if (state.analysis.keyPoints.isNotEmpty()) {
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
                                        text = "KEY POINTS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pigeon.roostGold
                                    )
                                    state.analysis.keyPoints.forEach { point ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Text(
                                                text = "•",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = pigeon.iridescentTeal,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = point,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.analysis.extractedFields.isNotEmpty()) {
                        item {
                            Surface(
                                color = colors.surface.copy(alpha = 0.90f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(0.8.dp, pigeon.iridescentPlum.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "EXTRACTED STRUCTURED DATA",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pigeon.iridescentPlum
                                    )
                                    state.analysis.extractedFields.forEachIndexed { idx, field ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Text(
                                                text = field.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colors.onSurfaceVariant,
                                                modifier = Modifier.weight(0.38f)
                                            )
                                            Text(
                                                text = field.value,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.onSurface,
                                                modifier = Modifier.weight(0.62f)
                                            )
                                        }
                                        if (idx < state.analysis.extractedFields.lastIndex) {
                                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        DocumentQaSection(
                            state = state,
                            onAskQuestion = onAskQuestion
                        )
                    }

                    items(state.qaHistory, key = { it.id }) { turn ->
                        Surface(
                            color = colors.surfaceVariant.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Q: ${turn.question}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = pigeon.iridescentTeal
                                )
                                Text(
                                    text = turn.answer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurface
                                )
                            }
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentHeroEmptyCard(onPickFile: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    Surface(
        color = colors.surface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, pigeon.iridescentTeal.copy(alpha = 0.40f), RoundedCornerShape(20.dp))
            .testTag("studio_docs_empty_card")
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
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = pigeon.iridescentTeal,
                    modifier = Modifier.size(26.dp)
                )
                Column {
                    Text(
                        text = "GEMINI DOCUMENT ANALYZER",
                        style = MaterialTheme.typography.titleMedium,
                        color = pigeon.iridescentTeal
                    )
                    Text(
                        text = "SUMMARIZE • EXTRACT DATA • GROUNDED Q&A",
                        style = MaterialTheme.typography.labelSmall,
                        color = pigeon.iridescentPlum
                    )
                }
            }

            Text(
                text = "Upload a PDF, Word document, Excel workbook, or PowerPoint deck to summarize key insights, extract structured fields, and ask grounded follow-up questions.",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("PDF", "DOCX", "XLSX", "PPTX", "TXT / CSV").forEach { badge ->
                    AssistChip(
                        onClick = onPickFile,
                        label = { Text(badge, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            Button(
                onClick = onPickFile,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_docs_upload_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Upload Document to Analyze")
            }

            Text(
                text = "Files up to 100 MB • Zero storage permissions required (Android SAF)",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentQaSection(
    state: DocumentStudioUiState.Ready,
    onAskQuestion: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    var draftQuestion by rememberSaveable { mutableStateOf("") }

    Surface(
        color = colors.surface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.8.dp, pigeon.iridescentTeal.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .testTag("studio_docs_qa_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "ASK THIS DOCUMENT",
                style = MaterialTheme.typography.labelSmall,
                color = pigeon.iridescentTeal
            )

            if (state.analysis.suggestedQuestions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.analysis.suggestedQuestions.forEach { suggested ->
                        SuggestionChip(
                            onClick = { onAskQuestion(suggested) },
                            enabled = !state.isAsking,
                            label = {
                                Text(
                                    text = suggested,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draftQuestion,
                    onValueChange = { draftQuestion = it },
                    placeholder = { Text("Ask a question grounded in this file...") },
                    singleLine = false,
                    maxLines = 3,
                    enabled = !state.isAsking,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_docs_qa_input")
                )
                IconButton(
                    onClick = {
                        val q = draftQuestion.trim()
                        if (q.isNotEmpty()) {
                            onAskQuestion(q)
                            draftQuestion = ""
                        }
                    },
                    enabled = !state.isAsking && draftQuestion.isNotBlank(),
                    modifier = Modifier.testTag("studio_docs_qa_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Ask document question",
                        tint = pigeon.iridescentTeal
                    )
                }
            }

            if (state.isAsking) {
                Surface(
                    color = colors.surfaceVariant.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = pigeon.iridescentTeal,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (state.streamingAnswer.isBlank()) "Reading document..." else "Streaming answer...",
                                style = MaterialTheme.typography.labelSmall,
                                color = pigeon.iridescentTeal
                            )
                        }
                        if (state.streamingAnswer.isNotBlank()) {
                            Text(
                                text = state.streamingAnswer,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface
                            )
                        }
                    }
                }
            }

            if (!state.qaError.isNullOrBlank()) {
                Text(
                    text = state.qaError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error
                )
            }
        }
    }
}

internal fun formatByteSize(bytes: Long): String {
    val kb = bytes / 1024.0
    return when {
        kb < 1024.0 -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        else -> String.format(Locale.US, "%.2f MB", kb / 1024.0)
    }
}
