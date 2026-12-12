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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.seven.companion.data.JournalEntity
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.components.PigeonRoostBackdrop
import com.seven.companion.ui.theme.LocalSevenColors
import java.time.LocalDate

@Composable
fun JournalScreen(
    viewModel: SevenViewModel,
    modifier: Modifier = Modifier
) {
    val journals by viewModel.journals.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var editingJournal by remember { mutableStateOf<JournalEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var deletingJournal by remember { mutableStateOf<JournalEntity?>(null) }

    val filtered by remember(journals, searchQuery) {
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
                            Text("DAILY JOURNAL", style = MaterialTheme.typography.titleMedium, color = LocalSevenColors.current.roostGold)
                        }
                        Text(
                            "${journals.size} ENTRIES • SAF SYNCED",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalSevenColors.current.iridescentTeal
                        )
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search YYYY-MM-DD, title, or entry...") },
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
                if (filtered.isEmpty()) {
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
                    items(filtered, key = { it.date }) { entry ->
                        JournalCard(
                            entry = entry,
                            onEdit = { editingJournal = entry },
                            onDelete = { deletingJournal = entry }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateDialog = true },
            containerColor = colors.tertiary,
            contentColor = colors.onTertiary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_journal_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "Create daily journal entry")
        }
    }

    if (showCreateDialog) {
        JournalEditorDialog(
            existing = null,
            onSave = { date, title, body ->
                viewModel.saveJournal(date, title, body)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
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
                IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit journal entry", tint = colors.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete journal entry", tint = colors.error, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                text = entry.body,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface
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
    val dateValid = remember(date) { date.trim().matches(Regex("""\d{4}-\d{2}-\d{2}""")) }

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
