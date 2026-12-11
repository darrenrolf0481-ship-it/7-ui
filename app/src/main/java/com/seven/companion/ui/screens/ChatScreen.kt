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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.avatar.AvatarCustomizerDialog
import com.seven.companion.ui.avatar.ChatAvatarCanvas
import com.seven.companion.ui.theme.AmberPulse
import com.seven.companion.ui.theme.CrimsonAlert
import com.seven.companion.ui.theme.DeepSpacePanel
import com.seven.companion.ui.theme.ElevatedPanel
import com.seven.companion.ui.theme.EmeraldSignal
import com.seven.companion.ui.theme.NeonCyan
import com.seven.companion.ui.theme.NeonViolet
import com.seven.companion.ui.theme.ObsidianVoid
import com.seven.companion.ui.theme.PanelBorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: SevenViewModel,
    modifier: Modifier = Modifier
) {
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val avatarConfig by viewModel.avatarConfig.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val statusMessage by viewModel.chatStatusMessage.collectAsStateWithLifecycle()
    val pendingSnapshot by viewModel.pendingSnapshot.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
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
        isSending -> "TRANSMITTING"
        endpointReady -> "LINK READY"
        else -> "KEY REQUIRED"
    }
    val statusBadgeColor = when {
        isSending -> AmberPulse
        endpointReady -> EmeraldSignal
        else -> CrimsonAlert
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .drawBehind {
                // Subtle holographic obsidian coordinate grid
                val step = 48.dp.toPx()
                val gridColor = NeonCyan.copy(alpha = 0.04f)
                var x = 0f
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
            }
    ) {
        // Header bar
        Surface(
            color = DeepSpacePanel,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, PanelBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(modifier = Modifier.size(40.dp)) {
                    ChatAvatarCanvas(config = avatarConfig, isThinking = isSending)
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SEVEN",
                        style = MaterialTheme.typography.titleMedium,
                        color = NeonCyan
                    )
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
                            Text("MEM", style = MaterialTheme.typography.labelSmall, color = NeonViolet)
                        }
                        if (settings.includeJournalContext) {
                            Text("JRN", style = MaterialTheme.typography.labelSmall, color = AmberPulse)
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
                        tint = NeonCyan
                    )
                }

                IconButton(
                    onClick = { showCustomizer = true },
                    modifier = Modifier.testTag("open_avatar_customizer_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Customize Avatar",
                        tint = NeonViolet
                    )
                }

                IconButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier.testTag("clear_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Clear Chat History",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
                    .background(DeepSpacePanel.copy(alpha = 0.85f))
                    .border(0.5.dp, NeonViolet.copy(alpha = 0.35f))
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
                        Text(
                            text = "LIVE PORTRAIT STAGE",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonCyan
                        )
                        Text(
                            text = "MODE: ${avatarConfig.mode.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "MOOD: ${avatarConfig.mood.name} • ${(avatarConfig.energy * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (settings.allowAiAvatarControl) "AI DIRECTIVES: ON" else "AI DIRECTIVES: LOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.allowAiAvatarControl) EmeraldSignal else AmberPulse
                        )
                    }
                }
            }
        }

        // Status banner if any
        statusMessage?.let { msg ->
            Surface(
                color = ElevatedPanel,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .border(1.dp, AmberPulse.copy(alpha = 0.45f), RoundedCornerShape(8.dp)),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberPulse,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = viewModel::dismissChatStatus, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss status", tint = AmberPulse)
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
                        Box(modifier = Modifier.size(96.dp)) {
                            ChatAvatarCanvas(config = avatarConfig)
                        }
                        Text(
                            text = "LOCAL COMPANION TERMINAL",
                            style = MaterialTheme.typography.titleMedium,
                            color = NeonCyan
                        )
                        Text(
                            text = "Local-first storage active. Configure your HTTPS or 127.0.0.1 endpoint in Settings, then send a message below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            color = NeonCyan
                        )
                        Text(
                            text = "SYNTHESIZING RESPONSE...",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan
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
                    .background(ElevatedPanel, RoundedCornerShape(8.dp))
                    .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "IN-MEMORY SNAPSHOT (${snap.width}x${snap.height} px)",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = viewModel::clearPendingSnapshot, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Discard snapshot", tint = CrimsonAlert)
                }
            }
        }

        // Composer bar
        Surface(
            color = DeepSpacePanel,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, PanelBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (settings.sensorCameraSnapshotEnabled) {
                    IconButton(
                        onClick = { viewModel.captureSnapshotForChat(lifecycleOwner) },
                        enabled = !isSending,
                        modifier = Modifier.testTag("camera_snapshot_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Capture in-memory camera snapshot",
                            tint = NeonCyan
                        )
                    }
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "Transmit message to Seven...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    singleLine = false,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = PanelBorder,
                        focusedContainerColor = ObsidianVoid,
                        unfocusedContainerColor = ObsidianVoid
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
                            if (!isSending && (inputText.isNotBlank() || pendingSnapshot != null))
                                NeonCyan.copy(alpha = 0.16f) else Color.Transparent,
                            RoundedCornerShape(10.dp)
                        )
                        .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .testTag("send_message_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send message",
                        tint = NeonCyan
                    )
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
            containerColor = DeepSpacePanel,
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
                    Text("Clear Chat", color = CrimsonAlert)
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
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val timestampText = remember(message.timestamp) { timeFormatter.format(Date(message.timestamp)) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .background(
                    color = if (isUser) NeonCyan.copy(alpha = 0.09f) else NeonViolet.copy(alpha = 0.11f),
                    shape = RoundedCornerShape(10.dp)
                )
                .border(
                    width = 1.dp,
                    color = if (isUser) NeonCyan.copy(alpha = 0.35f) else NeonViolet.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isUser) "YOU" else "SEVEN",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isUser) NeonCyan else NeonViolet
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (message.hasSnapshotAttachment) {
                        Text(
                            text = "[SNAPSHOT] ",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberPulse
                        )
                    }
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isUser && ttsEnabled) {
                        IconButton(onClick = onSpeak, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = "Speak reply aloud",
                                tint = NeonCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
