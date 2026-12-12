package com.seven.companion.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.style.TextOverflow
import com.seven.companion.R
import com.seven.companion.data.MemoryEntity
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.components.PigeonRoostBackdrop
import com.seven.companion.ui.theme.LocalSevenColors

@Composable
private fun MemoryVaultStateFoot(
    totalCount: Int,
    pinnedCount: Int,
    hasActiveSearch: Boolean,
    isPinnedOnly: Boolean,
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
            .testTag("memory_vault_state_foot")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "${totalCount} ITEMS",
                style = MaterialTheme.typography.labelSmall,
                color = pigeon.iridescentPlum,
                maxLines = 1
            )
            Text(
                "${pinnedCount} PINNED",
                style = MaterialTheme.typography.labelSmall,
                color = pigeon.roostGold,
                maxLines = 1
            )
            Text(
                text = when {
                    isPinnedOnly -> "Pinned only"
                    hasActiveSearch -> "Search active"
                    else -> "Tap + to add"
                },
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
fun MemoryVaultScreen(
    viewModel: SevenViewModel,
    onOpenVisualization: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val allMemories by viewModel.memories.collectAsStateWithLifecycle()
    val backupBanner by viewModel.backupBanner.collectAsStateWithLifecycle()
    val pendingVaultQuery by viewModel.pendingVaultQuery.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<MemoryEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var deletingMemory by remember { mutableStateOf<MemoryEntity?>(null) }

    LaunchedEffect(pendingVaultQuery) {
        val incoming = pendingVaultQuery
        if (incoming != null) {
            searchQuery = incoming
            pinnedOnly = false
            viewModel.consumePendingVaultQuery()
        }
    }

    val filtered by remember(allMemories, searchQuery, pinnedOnly) {
        derivedStateOf {
            allMemories.filter { m ->
                val matchesPin = !pinnedOnly || m.pinned
                val q = searchQuery.trim()
                val matchesQuery = q.isEmpty() ||
                    m.title.contains(q, ignoreCase = true) ||
                    m.body.contains(q, ignoreCase = true) ||
                    m.tags.contains(q, ignoreCase = true)
                matchesPin && matchesQuery
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportBackup(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importBackup(uri)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        PigeonRoostBackdrop()
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Vault Header + SAF Backup Actions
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
                            PigeonCrestEmblem(size = 30.dp)
                            Column {
                                Text("MEMORY VAULT", style = MaterialTheme.typography.titleMedium, color = LocalSevenColors.current.iridescentTeal)
                                Text(
                                    "${allMemories.size} ITEMS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LocalSevenColors.current.iridescentPlum
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenVisualization,
                            modifier = Modifier.testTag("open_memory_visualization_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Hub,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.memory_viz_open_button),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { exportLauncher.launch(null) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("saf_export_button")
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Export SAF", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("saf_import_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Import JSON", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search title, body, tags...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("memory_search_input")
                        )
                        FilterChip(
                            selected = pinnedOnly,
                            onClick = { pinnedOnly = !pinnedOnly },
                            label = { Text("Pinned", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("memory_pinned_filter")
                        )
                    }
                }
                FeatherDivider()
                }
            }

            backupBanner?.let { banner ->
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .border(1.dp, successColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodySmall,
                            color = successColor,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = viewModel::dismissBackupBanner, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss backup banner", tint = successColor)
                        }
                    }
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
                                text = "No memories yet. Tap + to create one or Import JSON from SAF.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { mem ->
                        MemoryCard(
                            memory = mem,
                            onTogglePin = { viewModel.toggleMemoryPin(mem) },
                            onEdit = { editingMemory = mem },
                            onDelete = { deletingMemory = mem }
                        )
                    }
                    item {
                        MemoryVaultStateFoot(
                            totalCount = allMemories.size,
                            pinnedCount = allMemories.count { it.pinned },
                            hasActiveSearch = searchQuery.isNotBlank(),
                            isPinnedOnly = pinnedOnly
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateDialog = true },
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_memory_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "Create memory")
        }
    }

    if (showCreateDialog) {
        MemoryEditorDialog(
            existing = null,
            onSave = { title, body, tags, pinned ->
                viewModel.saveMemory(null, title, body, tags, pinned, null)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    editingMemory?.let { mem ->
        MemoryEditorDialog(
            existing = mem,
            onSave = { title, body, tags, pinned ->
                viewModel.saveMemory(mem.id, title, body, tags, pinned, mem.createdAt)
                editingMemory = null
            },
            onDismiss = { editingMemory = null }
        )
    }

    deletingMemory?.let { mem ->
        AlertDialog(
            onDismissRequest = { deletingMemory = null },
            containerColor = colors.surface,
            title = { Text("Delete Memory?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("Permanently remove '${mem.title}' from the local Memory Vault?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMemory(mem.id)
                        deletingMemory = null
                    },
                    modifier = Modifier.testTag("confirm_delete_memory_button")
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemory = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MemoryCard(
    memory: MemoryEntity,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (memory.pinned) colors.tertiary.copy(alpha = 0.55f) else colors.outline,
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = memory.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (memory.pinned) colors.tertiary else colors.primary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onTogglePin, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = if (memory.pinned) "Unpin memory" else "Pin memory",
                        tint = if (memory.pinned) colors.tertiary else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit memory", tint = colors.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete memory", tint = colors.error, modifier = Modifier.size(18.dp))
                }
            }

            if (memory.body.isNotBlank()) {
                Text(
                    text = memory.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (memory.tags.isNotBlank()) {
                Text(
                    text = "TAGS: ${memory.tags}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.secondary
                )
            }
        }
    }
}

@Composable
private fun MemoryEditorDialog(
    existing: MemoryEntity?,
    onSave: (title: String, body: String, tags: String, pinned: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var body by remember(existing) { mutableStateOf(existing?.body ?: "") }
    var tags by remember(existing) { mutableStateOf(existing?.tags ?: "") }
    var pinned by remember(existing) { mutableStateOf(existing?.pinned ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                if (existing == null) "NEW MEMORY" else "EDIT MEMORY",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("memory_title_input")
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Content") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("memory_body_input")
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("memory_tags_input")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = pinned, onCheckedChange = { pinned = it })
                    Text("Pin to top & priority context", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, body, tags, pinned) },
                enabled = title.isNotBlank() || body.isNotBlank(),
                modifier = Modifier.testTag("memory_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
