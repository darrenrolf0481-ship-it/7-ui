package com.seven.companion.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.style.TextOverflow
import com.seven.companion.data.DreamLogEntity
import com.seven.companion.data.IsoDates
import com.seven.companion.data.JournalEntity
import com.seven.companion.ui.JournalSection
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.components.DreamLogCard
import com.seven.companion.ui.components.DreamLogEditorDialog
import com.seven.companion.ui.components.DreamLogEmptyState
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.components.PigeonRoostBackdrop
import com.seven.companion.ui.theme.LocalSevenColors
import java.time.LocalDate

@Composable
fun JournalScreen(
    viewModel: SevenViewModel,
    onReflectInChat: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val journals by viewModel.journals.collectAsStateWithLifecycle()
    val dreamLogs by viewModel.dreamLogs.collectAsStateWithLifecycle()
    val pendingSection by viewModel.pendingJournalSection.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current

    var activeSectionName by rememberSaveable { mutableStateOf(JournalSection.DAILY_JOURNAL.name) }
    val activeSection = remember(activeSectionName) {
        runCatching { JournalSection.valueOf(activeSectionName) }.getOrDefault(JournalSection.DAILY_JOURNAL)
    }

    LaunchedEffect(pendingSection) {
        val target = pendingSection
        if (target != null) {
            activeSectionName = target.name
            viewModel.consumeJournalSection()
        }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var editingJournal by remember { mutableStateOf<JournalEntity?>(null) }
    var showCreateJournalDialog by remember { mutableStateOf(false) }
    var deletingJournal by remember { mutableStateOf<JournalEntity?>(null) }

    var editingDreamLog by remember { mutableStateOf<DreamLogEntity?>(null) }
    var showCreateDreamLogDialog by remember { mutableStateOf(false) }
    var deletingDreamLog by remember { mutableStateOf<DreamLogEntity?>(null) }

    val filteredJournals by remember(journals, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim()
            if (q.isEmpty()) journals
            else journals.filter {
                it.date.contains(q, ignoreCase = true) ||
                    it.title.contains(q, ignoreCase = true) ||
                    it.body.contains(q, ignoreCase = true)
            }
        }
    }

    val filteredDreamLogs by remember(dreamLogs, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim()
            if (q.isEmpty()) dreamLogs
            else dreamLogs.filter {
                it.date.contains(q, ignoreCase = true) ||
                    it.title.contains(q, ignoreCase = true) ||
                    it.summary.contains(q, ignoreCase = true) ||
                    it.themes.contains(q, ignoreCase = true)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        PigeonRoostBackdrop()
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = colors.surface.copy(alpha = 0.94f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PigeonCrestEmblem(size = 28.dp)
                                Text(
                                    text = if (activeSection == JournalSection.DAILY_JOURNAL) "DAILY JOURNAL" else "DREAM-LOG",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (activeSection == JournalSection.DAILY_JOURNAL) pigeon.roostGold else pigeon.deepIndigo
                                )
                            }
                            Text(
                                text = if (activeSection == JournalSection.DAILY_JOURNAL) {
                                    "${journals.size} ENTRIES • ON DEVICE"
                                } else {
                                    "${dreamLogs.size} REPORTS • ON DEVICE"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = pigeon.iridescentTeal
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = activeSection == JournalSection.DAILY_JOURNAL,
                                onClick = { activeSectionName = JournalSection.DAILY_JOURNAL.name },
                                leadingIcon = {
                                    Icon(Icons.Default.Book, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text("DAILY (${journals.size})", style = MaterialTheme.typography.labelSmall)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("journal_tab_daily")
                            )
                            FilterChip(
                                selected = activeSection == JournalSection.DREAM_LOG,
                                onClick = { activeSectionName = JournalSection.DREAM_LOG.name },
                                leadingIcon = {
                                    Icon(Icons.Default.NightsStay, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text("DREAM-LOG (${dreamLogs.size})", style = MaterialTheme.typography.labelSmall)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("journal_tab_dream_log")
                            )
                        }

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    if (activeSection == JournalSection.DAILY_JOURNAL) {
                                        "Search YYYY-MM-DD, title, or entry..."
                                    } else {
                                        "Search dream reports, themes, or date..."
                                    }
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("journal_search_input")
                        )
                    }
                    FeatherDivider()
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeSection == JournalSection.DAILY_JOURNAL) {
                    if (filteredJournals.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No daily journal entries yet. Tap + to write today's entry.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(filteredJournals, key = { it.date }) { entry ->
                            JournalCard(
                                entry = entry,
                                onEdit = { editingJournal = entry },
                                onDelete = { deletingJournal = entry }
                            )
                        }
                        item {
                            JournalStateFoot(
                                totalCount = journals.size,
                                hasActiveSearch = searchQuery.isNotBlank()
                            )
                        }
                    }
                } else {
                    if (filteredDreamLogs.isEmpty()) {
                        item {
                            DreamLogEmptyState(
                                onLogManual = { showCreateDreamLogDialog = true },
                                onDraftSynthesisInChat = {
                                    onReflectInChat(
                                        "Please synthesize an overnight Dream-Log morning report from our recent themes and save it if Dream-Log tools are enabled."
                                    )
                                }
                            )
                        }
                    } else {
                        items(filteredDreamLogs, key = { it.id }) { report ->
                            DreamLogCard(
                                entry = report,
                                onReflectInChat = {
                                    onReflectInChat(
                                        "Let's discuss the morning report \"${report.title}\" (${report.date}): ${report.summary.take(220)}"
                                    )
                                },
                                onEdit = { editingDreamLog = report },
                                onDelete = { deletingDreamLog = report }
                            )
                        }
                        item {
                            DreamLogStateFoot(
                                totalCount = dreamLogs.size,
                                hasActiveSearch = searchQuery.isNotBlank()
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                if (activeSection == JournalSection.DAILY_JOURNAL) {
                    showCreateJournalDialog = true
                } else {
                    showCreateDreamLogDialog = true
                }
            },
            containerColor = if (activeSection == JournalSection.DAILY_JOURNAL) colors.tertiary else pigeon.deepIndigo,
            contentColor = if (activeSection == JournalSection.DAILY_JOURNAL) colors.onTertiary else colors.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag(
                    if (activeSection == JournalSection.DAILY_JOURNAL) "add_journal_fab" else "add_dream_log_fab"
                )
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = if (activeSection == JournalSection.DAILY_JOURNAL) {
                    "Create daily journal entry"
                } else {
                    "Create Dream-Log morning report"
                }
            )
        }
    }

    if (showCreateJournalDialog) {
        JournalEditorDialog(
            existing = null,
            onSave = { date, title, body ->
                viewModel.saveJournal(date, title, body)
                showCreateJournalDialog = false
            },
            onDismiss = { showCreateJournalDialog = false }
        )
    }

    editingJournal?.let { entry ->
        JournalEditorDialog(
            existing = entry,
            onSave = { date, title, body ->
                viewModel.saveJournal(date, title, body)
                editingJournal = null
            },
            onDismiss = { editingJournal = null }
        )
    }

    deletingJournal?.let { entry ->
        AlertDialog(
            onDismissRequest = { deletingJournal = null },
            containerColor = colors.surface,
            title = { Text("Delete Journal Entry?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("Remove journal entry for ${entry.date}?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteJournal(entry.date)
                        deletingJournal = null
                    },
                    modifier = Modifier.testTag("confirm_delete_journal_button")
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingJournal = null }) { Text("Cancel") }
            }
        )
    }

    if (showCreateDreamLogDialog) {
        DreamLogEditorDialog(
            existing = null,
            onSave = { date, title, summary, themes, phiPeak ->
                viewModel.saveDreamLog(null, date, title, summary, themes, phiPeak, null)
                showCreateDreamLogDialog = false
            },
            onDismiss = { showCreateDreamLogDialog = false }
        )
    }

    editingDreamLog?.let { report ->
        DreamLogEditorDialog(
            existing = report,
            onSave = { date, title, summary, themes, phiPeak ->
                viewModel.saveDreamLog(report.id, date, title, summary, themes, phiPeak, report.createdAt)
                editingDreamLog = null
            },
            onDismiss = { editingDreamLog = null }
        )
    }

    deletingDreamLog?.let { report ->
        AlertDialog(
            onDismissRequest = { deletingDreamLog = null },
            containerColor = colors.surface,
            title = { Text("Delete Dream-Log Report?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("Remove morning report '${report.title}' (${report.date})?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteDreamLog(report.id)
                        deletingDreamLog = null
                    },
                    modifier = Modifier.testTag("confirm_delete_dream_log_button")
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingDreamLog = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun JournalStateFoot(
    totalCount: Int,
    hasActiveSearch: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    Surface(
        color = colors.surface.copy(alpha = 0.50f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .border(0.8.dp, pigeon.iridescentPlum.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .testTag("journal_state_foot")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "${totalCount} ENTRIES",
                style = MaterialTheme.typography.labelSmall,
                color = pigeon.iridescentPlum,
                maxLines = 1
            )
            Text(
                text = if (hasActiveSearch) "Search active" else "Tap + to write",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DreamLogStateFoot(
    totalCount: Int,
    hasActiveSearch: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    Surface(
        color = colors.surface.copy(alpha = 0.50f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .border(0.8.dp, pigeon.deepIndigo.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .testTag("dream_log_state_foot")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "${totalCount} REPORTS",
                style = MaterialTheme.typography.labelSmall,
                color = pigeon.deepIndigo,
                maxLines = 1
            )
            Text(
                text = if (hasActiveSearch) "Search active" else "Tap + to report",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun JournalCard(
    entry: JournalEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.date,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.tertiary
                    )
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primary
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit journal entry", tint = colors.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete journal entry", tint = colors.error, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                text = entry.body,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun JournalEditorDialog(
    existing: JournalEntity?,
    onSave: (date: String, title: String, body: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val defaultDate = remember { LocalDate.now().toString() }
    var date by remember(existing) { mutableStateOf(existing?.date ?: defaultDate) }
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var body by remember(existing) { mutableStateOf(existing?.body ?: "") }
    val dateValid = remember(date) { IsoDates.isRealIsoDate(date) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                if (existing == null) "NEW JOURNAL ENTRY" else "EDIT JOURNAL ENTRY",
                style = MaterialTheme.typography.titleMedium,
                color = colors.tertiary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    isError = !dateValid,
                    singleLine = true,
                    enabled = existing == null,
                    modifier = Modifier.fillMaxWidth().testTag("journal_date_input")
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("journal_title_input")
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Reflection / Notes") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag("journal_body_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(date.trim(), title, body) },
                enabled = dateValid && body.isNotBlank(),
                modifier = Modifier.testTag("journal_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
