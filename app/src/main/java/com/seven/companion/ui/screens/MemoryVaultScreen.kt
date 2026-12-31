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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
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
import com.seven.companion.data.DocumentEntity
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.MemoryAuditState
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.SecurityContextPolicy
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.MemoryHealthPanel
import com.seven.companion.ui.components.MemoryReviewPanel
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
    onOpenChat: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val allMemories by viewModel.memories.collectAsStateWithLifecycle()
    val allDocuments by viewModel.documents.collectAsStateWithLifecycle()
    val memoryAuditState by viewModel.memoryAuditState.collectAsStateWithLifecycle()
    val memoryReviewHistory by viewModel.memoryReviewHistory.collectAsStateWithLifecycle()
    val reviewStatusMessage by viewModel.reviewStatusMessage.collectAsStateWithLifecycle()
    val settingsSnapshot by viewModel.settings.collectAsStateWithLifecycle()
    val backupBanner by viewModel.backupBanner.collectAsStateWithLifecycle()
    val backupNeedingFolder by viewModel.backupNeedingFolder.collectAsStateWithLifecycle()
    val pendingVaultQuery by viewModel.pendingVaultQuery.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success

    var vaultMode by rememberSaveable { mutableStateOf("MEMORIES") } // "MEMORIES" or "DOCUMENTS"
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<MemoryEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var deletingMemory by remember { mutableStateOf<MemoryEntity?>(null) }
    var editingDocument by remember { mutableStateOf<DocumentEntity?>(null) }
    var deletingDocument by remember { mutableStateOf<DocumentEntity?>(null) }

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

    val filteredDocuments by remember(allDocuments, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim()
            if (q.isEmpty()) {
                allDocuments
            } else {
                allDocuments.filter { d ->
                    d.fileName.contains(q, ignoreCase = true) ||
                        d.category.contains(q, ignoreCase = true) ||
                        d.mimeType.contains(q, ignoreCase = true) ||
                        d.notes.contains(q, ignoreCase = true) ||
                        d.tags.contains(q, ignoreCase = true) ||
                        d.extractedText.contains(q, ignoreCase = true)
                }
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

    val uploadDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.uploadDocument(uri)
    }

    val backupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { folder ->
        val backup = viewModel.backupNeedingFolder.value
        if (folder != null && backup != null) viewModel.importBackup(backup, folder)
    }
    backupNeedingFolder?.let { backup ->
        AlertDialog(
            onDismissRequest = viewModel::cancelBackupImport,
            title = { Text("Restore document files?") },
            text = {
                Text("This backup stores files separately. Choose its Obsidian/Documents folder to restore them, or skip those documents and import the rest.")
            },
            confirmButton = {
                TextButton(onClick = { backupFolderLauncher.launch(null) }) { Text("Choose folder") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.importBackup(backup, skipExternal = true) }) { Text("Skip files") }
                TextButton(onClick = viewModel::cancelBackupImport) { Text("Cancel") }
            }
        )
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
                                    "${allMemories.size} MEMORIES • ${allDocuments.size} DOCS",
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
                                imageVector = Icons.Default.Stars,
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = vaultMode == "MEMORIES",
                            onClick = { vaultMode = "MEMORIES" },
                            label = { Text("Memories (${allMemories.size})", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("vault_mode_memories_chip")
                        )
                        FilterChip(
                            selected = vaultMode == "DOCUMENTS",
                            onClick = { vaultMode = "DOCUMENTS" },
                            label = { Text("Documents (${allDocuments.size})", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                            },
                            modifier = Modifier.testTag("vault_mode_documents_chip")
                        )
                        FilterChip(
                            selected = vaultMode == "HEALTH",
                            onClick = {
                                vaultMode = "HEALTH"
                                if (memoryAuditState is MemoryAuditState.Idle) {
                                    viewModel.refreshMemoryAudit()
                                }
                            },
                            label = { Text("Health", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(15.dp))
                            },
                            modifier = Modifier.testTag("vault_mode_health_chip")
                        )
                        FilterChip(
                            selected = vaultMode == "REVIEW",
                            onClick = { vaultMode = "REVIEW" },
                            label = { Text("Review", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(15.dp))
                            },
                            modifier = Modifier.testTag("vault_mode_review_chip")
                        )
                    }

                    if (vaultMode != "HEALTH" && vaultMode != "REVIEW") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    if (vaultMode == "DOCUMENTS") "Search filename, type, notes..."
                                    else "Search title, body, tags..."
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("memory_search_input")
                        )
                        if (vaultMode == "MEMORIES") {
                            FilterChip(
                                selected = pinnedOnly,
                                onClick = { pinnedOnly = !pinnedOnly },
                                label = { Text("Pinned", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("memory_pinned_filter")
                            )
                        }
                    }

                    if (vaultMode == "DOCUMENTS") {
                        Button(
                            onClick = { uploadDocumentLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("upload_document_button")
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Upload Document (Text, PDF, Image, Audio…)", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(
                            text = "Documents stay locally (up to 100 MB each) and export outside the APK in SAF backups. Camera stays RAM-only.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                FeatherDivider()
                }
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

            if (vaultMode == "REVIEW") {
                MemoryReviewPanel(
                    memories = allMemories,
                    history = memoryReviewHistory,
                    legacyAllowlist = SecurityContextPolicy.parseAllowlistCsv(settingsSnapshot.legacyCoreAllowlistCsv),
                    statusMessage = reviewStatusMessage,
                    onApplySingle = viewModel::applySingleMemoryReview,
                    onApplyBulk = viewModel::applyBulkMemoryReview,
                    onUndoBatch = viewModel::undoReviewBatch,
                    onUndoEntry = viewModel::undoSingleReviewEntry,
                    onDismissStatus = viewModel::dismissReviewStatus,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else if (vaultMode == "HEALTH") {
                MemoryHealthPanel(
                    state = memoryAuditState,
                    onRefresh = viewModel::refreshMemoryAudit,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (vaultMode == "DOCUMENTS") {
                    if (filteredDocuments.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 48.dp, start = 16.dp, end = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (allDocuments.isEmpty()) {
                                        "No documents uploaded yet. Upload text, PDF, images, audio, or other files — they persist locally and export outside the APK in SAF backups."
                                    } else {
                                        "No documents match your search."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(filteredDocuments, key = { it.id }) { doc ->
                            SevenDocumentCard(
                                document = doc,
                                onAttachToChat = {
                                    viewModel.attachDocumentToChat(doc)
                                    onOpenChat()
                                },
                                onEdit = { editingDocument = doc },
                                onDelete = { deletingDocument = doc }
                            )
                        }
                    }
                } else if (filtered.isEmpty()) {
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
        }

        if (vaultMode != "HEALTH" && vaultMode != "REVIEW") {
        FloatingActionButton(
            onClick = {
                if (vaultMode == "DOCUMENTS") {
                    uploadDocumentLauncher.launch(arrayOf("*/*"))
                } else {
                    showCreateDialog = true
                }
            },
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_memory_fab")
        ) {
            Icon(
                imageVector = if (vaultMode == "DOCUMENTS") Icons.Default.AttachFile else Icons.Default.Add,
                contentDescription = if (vaultMode == "DOCUMENTS") "Upload document" else "Create memory"
            )
        }
        }
    }

    editingDocument?.let { doc ->
        SevenDocumentMetadataDialog(
            document = doc,
            onSave = { notes, tags ->
                viewModel.updateDocumentMetadata(doc, notes, tags)
                editingDocument = null
            },
            onDismiss = { editingDocument = null }
        )
    }

    deletingDocument?.let { doc ->
        AlertDialog(
            onDismissRequest = { deletingDocument = null },
            containerColor = colors.surface,
            title = { Text("Delete Document?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("Permanently remove '${doc.fileName}' from local storage? Export a SAF backup first if you want to keep a copy.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteDocument(doc)
                        deletingDocument = null
                    },
                    modifier = Modifier.testTag("confirm_delete_document_button")
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingDocument = null }) { Text("Cancel") }
            }
        )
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

@Composable
private fun SevenDocumentCard(
    document: DocumentEntity,
    onAttachToChat: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, pigeon.iridescentTeal.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = pigeon.iridescentPlum.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = document.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = pigeon.iridescentTeal,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = document.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = DocumentStorageManager.formatByteSize(document.byteSize),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }

            if (document.notes.isNotBlank()) {
                Text(
                    text = document.notes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (document.extractedText.isNotBlank()) {
                Text(
                    text = document.extractedText.take(260),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = document.mimeType,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onAttachToChat, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Attach to chat", tint = pigeon.iridescentTeal, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit notes", tint = colors.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete document", tint = colors.error, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun SevenDocumentMetadataDialog(
    document: DocumentEntity,
    onSave: (notes: String, tags: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var notes by remember(document) { mutableStateOf(document.notes) }
    var tags by remember(document) { mutableStateOf(document.tags) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("EDIT DOCUMENT NOTES", style = MaterialTheme.typography.titleMedium, color = colors.primary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${document.fileName} (${document.category}, ${DocumentStorageManager.formatByteSize(document.byteSize)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes / Context for Seven") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(notes, tags) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
