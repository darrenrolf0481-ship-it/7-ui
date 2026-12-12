package com.seven.companion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.avatar.AvatarCustomizerDialog
import com.seven.companion.ui.avatar.ChatAvatarCanvas
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.components.PigeonRoostBackdrop
import com.seven.companion.ui.theme.LocalSevenColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: SevenViewModel,
    onOpenCamera: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val avatarConfig by viewModel.avatarConfig.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val statusMessage by viewModel.chatStatusMessage.collectAsStateWithLifecycle()
    val pendingSnapshot by viewModel.pendingSnapshot.collectAsStateWithLifecycle()

    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val successColor = pigeon.success
    val listState = rememberLazyListState()

    var inputText by rememberSaveable { mutableStateOf("") }
    // Collapsible 148.dp Live Portrait Stage — collapsed by default per spec
    var stageExpanded by rememberSaveable { mutableStateOf(false) }
    var showCustomizer by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val isLoopback = settings.llmEndpoint.startsWith("http://127.0.0.1")
    val endpointReady = settings.hasLlmApiKey || isLoopback
    val statusBadgeText = when {
        isSending -> "IN FLIGHT"
        endpointReady -> "AT THE ROOST"
        else -> "KEY REQUIRED"
    }
    val statusBadgeColor = when {
        isSending -> pigeon.roostGold
        endpointReady -> pigeon.iridescentTeal
        else -> colors.error
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Moonlit roost & drifting iridescent feathers backdrop (cosmetic)
        PigeonRoostBackdrop()

        Column(modifier = Modifier.fillMaxSize()) {
        // Header bar with iridescent pigeon shimmer accent
        Surface(
            color = colors.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(modifier = Modifier.size(42.dp)) {
                    ChatAvatarCanvas(config = avatarConfig, isThinking = isSending)
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PigeonCrestEmblem(size = 20.dp, showMoonHalo = false)
                        Text(
                            text = "SEVEN",
                            style = MaterialTheme.typography.titleMedium,
                            color = pigeon.iridescentTeal
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(statusBadgeColor, CircleShape)
                        )
                        Text(
                            text = statusBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusBadgeColor
                        )
                        if (settings.includeMemoryContext) {
                            Text("MEM", style = MaterialTheme.typography.labelSmall, color = pigeon.iridescentPlum)
                        }
                        if (settings.includeJournalContext) {
                            Text("JRN", style = MaterialTheme.typography.labelSmall, color = pigeon.roostGold)
                        }
                    }
                }

                IconButton(
                    onClick = { stageExpanded = !stageExpanded },
                    modifier = Modifier.testTag("toggle_portrait_stage_button")
                ) {
                    Icon(
                        imageVector = if (stageExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (stageExpanded) "Collapse Live Portrait Stage" else "Expand Live Portrait Stage",
                        tint = pigeon.iridescentTeal
                    )
                }

                IconButton(
                    onClick = { showCustomizer = true },
                    modifier = Modifier.testTag("open_avatar_customizer_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Customize Avatar",
                        tint = pigeon.iridescentPlum
                    )
                }

                IconButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier.testTag("clear_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Clear Chat History",
                        tint = colors.onSurfaceVariant
                    )
                }
            }
            FeatherDivider()
            }
        }

        // Collapsible 148.dp Live Portrait Stage
        AnimatedVisibility(
            visible = stageExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                colors.surface.copy(alpha = 0.92f),
                                pigeon.iridescentPlum.copy(alpha = 0.10f),
                                pigeon.iridescentTeal.copy(alpha = 0.08f),
                                colors.surface.copy(alpha = 0.92f),
                            )
                        )
                    )
                    .border(
                        width = 0.8.dp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                pigeon.iridescentTeal.copy(alpha = 0.45f),
                                pigeon.iridescentPlum.copy(alpha = 0.55f),
                                pigeon.roostGold.copy(alpha = 0.35f),
                            )
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("live_portrait_stage"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(modifier = Modifier.size(130.dp)) {
                        ChatAvatarCanvas(config = avatarConfig, isThinking = isSending)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PigeonCrestEmblem(size = 18.dp, showMoonHalo = false)
                            Text(
                                text = "PERCHED PORTRAIT",
                                style = MaterialTheme.typography.labelMedium,
                                color = pigeon.iridescentTeal
                            )
                        }
                        Text(
                            text = "MODE: ${avatarConfig.mode.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            text = "MOOD: ${avatarConfig.mood.name} • ${(avatarConfig.energy * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            text = if (settings.allowAiAvatarControl) "AI DIRECTIVES: ON" else "AI DIRECTIVES: LOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.allowAiAvatarControl) successColor else pigeon.roostGold
                        )
                    }
                }
            }
        }

        // Status banner if any
        statusMessage?.let { msg ->
            Surface(
                color = colors.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .border(1.dp, colors.tertiary.copy(alpha = 0.45f), RoundedCornerShape(8.dp)),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = viewModel::dismissChatStatus, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss status", tint = colors.tertiary)
                    }
                }
            }
        }

        // Messages list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 48.dp, start = 24.dp, end = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.size(104.dp)) {
                            ChatAvatarCanvas(config = avatarConfig)
                        }
                        PigeonCrestEmblem(size = 38.dp, showMoonHalo = true)
                        Text(
                            text = "SEVEN • THE ROOST",
                            style = MaterialTheme.typography.titleMedium,
                            color = pigeon.iridescentTeal
                        )
                        FeatherDivider(modifier = Modifier.widthIn(max = 180.dp))
                        Text(
                            text = "Local-first roost active. Configure your HTTPS or 127.0.0.1 endpoint in Settings, then send a message below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    ChatBubble(
                        message = msg,
                        ttsEnabled = settings.sensorSpeechTtsEnabled,
                        onSpeak = { viewModel.speakMessage(msg.content) }
                    )
                }
            }

            if (isSending) {
                item {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.primary
                        )
                        Text(
                            text = "SYNTHESIZING RESPONSE...",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary
                        )
                    }
                }
            }
        }

        // Pending in-memory camera snapshot chip
        pendingSnapshot?.let { snap ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "IN-MEMORY SNAPSHOT (${snap.width}x${snap.height} px)",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = viewModel::clearPendingSnapshot, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Discard snapshot", tint = colors.error)
                }
            }
        }

        // Composer bar (soft pill-curved wing style)
        Surface(
            color = colors.surface.copy(alpha = 0.95f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
            FeatherDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onOpenCamera,
                    enabled = !isSending,
                    modifier = Modifier.testTag("camera_snapshot_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = "Open CameraX snapshot preview",
                        tint = if (settings.sensorCameraSnapshotEnabled) pigeon.iridescentTeal else colors.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "Send a note to Seven...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    },
                    shape = RoundedCornerShape(24.dp),
                    singleLine = false,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = pigeon.iridescentTeal,
                        unfocusedBorderColor = colors.outline,
                        focusedContainerColor = colors.background.copy(alpha = 0.85f),
                        unfocusedContainerColor = colors.background.copy(alpha = 0.85f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_input_field")
                )

                IconButton(
                    onClick = {
                        val toSend = inputText
                        inputText = ""
                        viewModel.sendUserMessage(toSend)
                    },
                    enabled = !isSending && (inputText.isNotBlank() || pendingSnapshot != null),
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            brush = Brush.linearGradient(
                                colors = if (!isSending && (inputText.isNotBlank() || pendingSnapshot != null)) {
                                    listOf(
                                        pigeon.iridescentTeal.copy(alpha = 0.24f),
                                        pigeon.iridescentPlum.copy(alpha = 0.24f),
                                    )
                                } else {
                                    listOf(Color.Transparent, Color.Transparent)
                                }
                            ),
                            shape = CircleShape
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    pigeon.iridescentTeal.copy(alpha = 0.60f),
                                    pigeon.iridescentPlum.copy(alpha = 0.55f),
                                )
                            ),
                            shape = CircleShape
                        )
                        .testTag("send_message_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send message",
                        tint = pigeon.iridescentTeal
                    )
                }
            }
            }
        }
        }
    }

    if (showCustomizer) {
        AvatarCustomizerDialog(
            initialConfig = avatarConfig,
            allowAiControl = settings.allowAiAvatarControl,
            onAllowAiControlChange = viewModel::setAllowAiAvatarControl,
            onApply = {
                viewModel.updateAvatarConfig(it)
                showCustomizer = false
            },
            onDismiss = { showCustomizer = false }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = colors.surface,
            title = { Text("Clear Chat History?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "This removes all local chat messages. Your Memory Vault and Journal entries are NOT deleted.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearChatOnly()
                        showClearDialog = false
                    },
                    modifier = Modifier.testTag("confirm_clear_chat_button")
                ) {
                    Text("Clear Chat", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessageEntity,
    ttsEnabled: Boolean,
    onSpeak: () -> Unit
) {
    val isUser = message.role == "user"
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val timestampText = remember(message.timestamp) { timeFormatter.format(Date(message.timestamp)) }
    val bubbleShape = if (isUser) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .background(
                    brush = if (isUser) {
                        Brush.linearGradient(
                            colors = listOf(
                                pigeon.iridescentTeal.copy(alpha = 0.15f),
                                pigeon.iridescentTeal.copy(alpha = 0.08f),
                            )
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(
                                colors.surface.copy(alpha = 0.92f),
                                pigeon.iridescentPlum.copy(alpha = 0.13f),
                            )
                        )
                    },
                    shape = bubbleShape
                )
                .border(
                    width = 1.dp,
                    brush = if (isUser) {
                        Brush.linearGradient(
                            colors = listOf(
                                pigeon.iridescentTeal.copy(alpha = 0.45f),
                                pigeon.iridescentTeal.copy(alpha = 0.22f),
                            )
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(
                                pigeon.iridescentPlum.copy(alpha = 0.50f),
                                pigeon.iridescentTeal.copy(alpha = 0.40f),
                            )
                        )
                    },
                    shape = bubbleShape
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (!isUser) {
                        PigeonCrestEmblem(size = 14.dp, showMoonHalo = false)
                    }
                    Text(
                        text = if (isUser) "YOU" else "SEVEN",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) pigeon.iridescentTeal else pigeon.iridescentPlum
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (message.hasSnapshotAttachment) {
                        Text(
                            text = "[SNAPSHOT] ",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.tertiary
                        )
                    }
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                    if (!isUser && ttsEnabled) {
                        IconButton(onClick = onSpeak, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = "Speak reply aloud",
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface
            )
        }
    }
}
