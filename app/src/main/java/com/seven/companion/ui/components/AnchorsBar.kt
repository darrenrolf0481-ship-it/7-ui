package com.seven.companion.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.seven.companion.data.MemoryEntity
import com.seven.companion.ui.theme.LocalSevenColors

/**
 * Compact horizontal Quick-Access Anchors bar for ChatScreen:
 * - Starcity Lounge notes
 * - Call Merlin shortcut
 * - Pigeon-Breadcrumb random cherished memory
 * - Dream-Log morning reports shortcut
 */
@Composable
fun AnchorsBar(
    dreamLogCount: Int,
    onOpenStarcityLounge: () -> Unit,
    onOpenCallMerlin: () -> Unit,
    onOpenPigeonBreadcrumb: () -> Unit,
    onOpenDreamLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current

    Surface(
        color = colors.surface.copy(alpha = 0.86f),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnchorChipButton(
                label = "STARCITY LOUNGE",
                icon = Icons.Default.Stars,
                accentColor = pigeon.iridescentPlum,
                testTag = "anchor_starcity_lounge_button",
                onClick = onOpenStarcityLounge
            )
            AnchorChipButton(
                label = "CALL MERLIN",
                icon = Icons.Default.PhoneInTalk,
                accentColor = pigeon.iridescentTeal,
                testTag = "anchor_call_merlin_button",
                onClick = onOpenCallMerlin
            )
            AnchorChipButton(
                label = "BREADCRUMB",
                icon = Icons.Default.Shuffle,
                accentColor = pigeon.sparkGold,
                testTag = "anchor_pigeon_breadcrumb_button",
                onClick = onOpenPigeonBreadcrumb
            )
            AnchorChipButton(
                label = if (dreamLogCount > 0) "DREAM-LOG ($dreamLogCount)" else "DREAM-LOG",
                icon = Icons.Default.NightsStay,
                accentColor = pigeon.deepIndigo,
                testTag = "anchor_dream_log_button",
                onClick = onOpenDreamLog
            )
        }
    }
}

@Composable
private fun AnchorChipButton(
    label: String,
    icon: ImageVector,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .background(accentColor.copy(alpha = 0.13f), shape)
                .border(1.dp, accentColor.copy(alpha = 0.45f), shape)
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun StarcityLoungeDialog(
    memories: List<MemoryEntity>,
    onAddNote: (title: String, body: String) -> Unit,
    onBringIntoChat: (String) -> Unit,
    onOpenInVault: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val loungeNotes = remember(memories) {
        memories.filter { m ->
            m.tags.contains("starcity", ignoreCase = true) ||
                m.tags.contains("lounge", ignoreCase = true) ||
                m.title.contains("starcity", ignoreCase = true) ||
                m.title.contains("lounge", ignoreCase = true)
        }
    }
    var showAddForm by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newBody by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Stars, contentDescription = null, tint = pigeon.iridescentPlum)
                Text("STARCITY LOUNGE", style = MaterialTheme.typography.titleMedium, color = pigeon.iridescentPlum)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Pinned and tagged notes for Starcity Lounge (stored locally in Memory Vault).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )

                if (showAddForm) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Note title") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("starcity_note_title_input")
                    )
                    OutlinedTextField(
                        value = newBody,
                        onValueChange = { newBody = it },
                        label = { Text("Lounge note") },
                        minLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("starcity_note_body_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showAddForm = false }) { Text("Cancel") }
                        Button(
                            onClick = {
                                if (newTitle.isNotBlank() || newBody.isNotBlank()) {
                                    onAddNote(newTitle.ifBlank { "Starcity Lounge Note" }, newBody)
                                    newTitle = ""
                                    newBody = ""
                                    showAddForm = false
                                }
                            },
                            modifier = Modifier.testTag("starcity_save_note_button")
                        ) {
                            Text("Save Note")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { showAddForm = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("starcity_add_note_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Add Lounge Note")
                    }
                }

                if (loungeNotes.isEmpty()) {
                    Text(
                        text = "No Starcity Lounge notes yet. Tap \"Add Lounge Note\" above or tag any Memory Vault note with \"starcity\" or \"lounge\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    loungeNotes.take(8).forEach { note ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.background.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                                .border(1.dp, pigeon.iridescentPlum.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .clickable {
                                    onBringIntoChat("Let's revisit our Starcity Lounge note \"${note.title}\": ${note.body.take(180)}")
                                    onDismiss()
                                }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = note.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = pigeon.iridescentPlum,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = note.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Tap to bring into chat",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onOpenInVault()
                    onDismiss()
                },
                modifier = Modifier.testTag("starcity_open_vault_button")
            ) {
                Text("Open in Vault")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun CallMerlinDialog(
    memories: List<MemoryEntity>,
    discordRunning: Boolean,
    discordStatus: String,
    onSaveMerlinNote: (title: String, body: String) -> Unit,
    onDraftCheckIn: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val merlinNotes = remember(memories) {
        memories.filter { m ->
            m.tags.contains("merlin", ignoreCase = true) ||
                m.title.contains("merlin", ignoreCase = true)
        }
    }
    var showNoteForm by remember { mutableStateOf(false) }
    var noteBody by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.PhoneInTalk, contentDescription = null, tint = pigeon.iridescentTeal)
                Text("CALL MERLIN", style = MaterialTheme.typography.titleMedium, color = pigeon.iridescentTeal)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live Discord Bridge status readout (never makes unauthorized network calls)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.background, RoundedCornerShape(10.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(if (discordRunning) pigeon.success else colors.onSurfaceVariant, CircleShape)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (discordRunning) "DISCORD BRIDGE ACTIVE" else "DISCORD BRIDGE OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (discordRunning) pigeon.success else colors.onSurfaceVariant
                        )
                        Text(
                            text = discordStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = {
                            onOpenSettings()
                            onDismiss()
                        }
                    ) {
                        Text("Bridge")
                    }
                }

                Button(
                    onClick = {
                        onDraftCheckIn("Merlin check-in: Let's sync up on our latest threads and notes.")
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("merlin_draft_checkin_button")
                ) {
                    Text("Draft Check-In in Chat")
                }

                if (showNoteForm) {
                    OutlinedTextField(
                        value = noteBody,
                        onValueChange = { noteBody = it },
                        label = { Text("Note for Merlin") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("merlin_note_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showNoteForm = false }) { Text("Cancel") }
                        Button(
                            onClick = {
                                if (noteBody.isNotBlank()) {
                                    onSaveMerlinNote("Merlin Anchor Note", noteBody)
                                    noteBody = ""
                                    showNoteForm = false
                                }
                            },
                            modifier = Modifier.testTag("merlin_save_note_button")
                        ) {
                            Text("Save")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { showNoteForm = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("merlin_add_note_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Leave a Local Note for Merlin")
                    }
                }

                if (merlinNotes.isNotEmpty()) {
                    Text(
                        text = "MERLIN NOTES (${merlinNotes.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = pigeon.iridescentTeal
                    )
                    merlinNotes.take(5).forEach { note ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.background.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                                .border(1.dp, pigeon.iridescentTeal.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(note.title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                            Text(
                                text = note.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun PigeonBreadcrumbDialog(
    memory: MemoryEntity?,
    totalMemories: Int,
    onPickAnother: () -> Unit,
    onBringIntoChat: (MemoryEntity) -> Unit,
    onOpenVault: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PigeonCrestEmblem(size = 24.dp, showMoonHalo = false)
                Text("PIGEON-BREADCRUMB", style = MaterialTheme.typography.titleMedium, color = pigeon.sparkGold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (memory == null) {
                    Text(
                        text = "Your Memory Vault is currently empty. Add cherished memories in the Vault (pin your favorites) and Pigeon-Breadcrumb will surface one at random.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .background(colors.background, RoundedCornerShape(14.dp))
                            .border(1.dp, pigeon.sparkGold.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (memory.pinned) {
                                Icon(
                                    imageVector = Icons.Default.PushPin,
                                    contentDescription = "Pinned memory",
                                    tint = pigeon.sparkGold,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = memory.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = pigeon.sparkGold
                            )
                        }
                        Text(
                            text = memory.body,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurface
                        )
                        if (memory.tags.isNotBlank()) {
                            Text(
                                text = memory.tags.split(",")
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .joinToString("  ") { "#$it" },
                                style = MaterialTheme.typography.labelSmall,
                                color = pigeon.iridescentTeal
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickAnother,
                            enabled = totalMemories > 1,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("breadcrumb_shuffle_button")
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Another")
                        }
                        Button(
                            onClick = {
                                onBringIntoChat(memory)
                                onDismiss()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("breadcrumb_bring_to_chat_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Into Chat")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (memory == null) {
                TextButton(
                    onClick = {
                        onOpenVault()
                        onDismiss()
                    }
                ) {
                    Text("Open Vault")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (memory == null) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}
