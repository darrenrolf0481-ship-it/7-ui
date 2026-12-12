package com.seven.companion.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.style.TextOverflow
import com.seven.companion.data.IsoDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.seven.companion.data.DreamLogEntity
import com.seven.companion.ui.theme.LocalSevenColors
import java.time.LocalDate
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DreamLogCard(
    entry: DreamLogEntity,
    onReflectInChat: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val phiColor = if (entry.phiPeak >= 0.78f) pigeon.sparkGold else pigeon.deepIndigo
    val themeList = remember(entry.themes) {
        entry.themes.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, phiColor.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.NightsStay,
                    contentDescription = null,
                    tint = phiColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = entry.date,
                            style = MaterialTheme.typography.labelMedium,
                            color = pigeon.iridescentPlum
                        )
                        Box(
                            modifier = Modifier
                                .background(phiColor.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                                .border(0.8.dp, phiColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Φ ${String.format(Locale.US, "%.2f", entry.phiPeak)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = phiColor
                            )
                        }
                    }
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit Dream-Log report",
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete Dream-Log report",
                        tint = colors.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = entry.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )

            if (themeList.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    themeList.forEach { theme ->
                        Box(
                            modifier = Modifier
                                .background(pigeon.deepIndigo.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .border(0.8.dp, pigeon.deepIndigo.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "#$theme",
                                style = MaterialTheme.typography.labelSmall,
                                color = pigeon.iridescentTeal
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onReflectInChat,
                    modifier = Modifier.testTag("dream_log_reflect_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.size(5.dp))
                    Text("Reflect in Chat", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun DreamLogEmptyState(
    onLogManual: () -> Unit,
    onDraftSynthesisInChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 36.dp, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.NightsStay,
            contentDescription = null,
            tint = pigeon.deepIndigo,
            modifier = Modifier.size(44.dp)
        )
        Text(
            text = "DREAM-LOG • MORNING REPORTS",
            style = MaterialTheme.typography.titleMedium,
            color = pigeon.deepIndigo
        )
        Text(
            text = "Store overnight REM synthesis reports, recurring themes, and peak Φ resonance snapshots. Reports export automatically to Obsidian/Dreams/ via SAF backup.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onLogManual,
                modifier = Modifier
                    .weight(1f)
                    .testTag("dream_log_empty_add_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(5.dp))
                Text("New Report")
            }
            OutlinedButton(
                onClick = onDraftSynthesisInChat,
                modifier = Modifier
                    .weight(1f)
                    .testTag("dream_log_empty_chat_button")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(5.dp))
                Text("Ask in Chat")
            }
        }
    }
}

@Composable
fun DreamLogEditorDialog(
    existing: DreamLogEntity?,
    onSave: (date: String, title: String, summary: String, themes: String, phiPeak: Float) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val defaultDate = remember { LocalDate.now().toString() }
    var date by remember(existing) { mutableStateOf(existing?.date ?: defaultDate) }
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var summary by remember(existing) { mutableStateOf(existing?.summary ?: "") }
    var themes by remember(existing) { mutableStateOf(existing?.themes ?: "") }
    var phiPeak by remember(existing) { mutableFloatStateOf(existing?.phiPeak ?: 0.72f) }
    val dateValid = remember(date) { IsoDates.isRealIsoDate(date) }
    val phiColor = if (phiPeak >= 0.78f) pigeon.sparkGold else pigeon.deepIndigo

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = if (existing == null) "NEW DREAM-LOG REPORT" else "EDIT DREAM-LOG REPORT",
                style = MaterialTheme.typography.titleMedium,
                color = pigeon.deepIndigo
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    isError = !dateValid,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dream_log_date_input")
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Morning Report Title") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dream_log_title_input")
                )
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Overnight Synthesis / Dream Dump") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dream_log_summary_input")
                )
                OutlinedTextField(
                    value = themes,
                    onValueChange = { themes = it },
                    label = { Text("Themes / Motifs (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dream_log_themes_input")
                )
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "PEAK RESONANCE (Φ)",
                            style = MaterialTheme.typography.labelMedium,
                            color = phiColor
                        )
                        Text(
                            text = "Φ ${String.format(Locale.US, "%.2f", phiPeak)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = phiColor
                        )
                    }
                    Slider(
                        value = phiPeak,
                        onValueChange = { phiPeak = it.coerceIn(0f, 1f) },
                        valueRange = 0f..1f,
                        modifier = Modifier.testTag("dream_log_phi_slider")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(date.trim(), title, summary, themes, phiPeak) },
                enabled = dateValid && (title.isNotBlank() || summary.isNotBlank()),
                modifier = Modifier.testTag("dream_log_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
