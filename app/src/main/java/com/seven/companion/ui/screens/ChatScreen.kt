package com.seven.companion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.seven.companion.SevenApplication
import com.seven.companion.alarm.SevenAlarmClock
import com.seven.companion.alarm.SevenResonanceBuffer
import com.seven.companion.bio.BrainState
import com.seven.companion.bio.SevenBrain
import com.seven.companion.bio.brainState
import com.seven.companion.sensors.HapticPulsePattern
import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.PreparedMediaPayload
import com.seven.companion.network.AgentPhase
import com.seven.companion.network.AgentStepProgress
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.avatar.AvatarCustomizerDialog
import com.seven.companion.ui.avatar.ChatAvatarCanvas
import com.seven.companion.ui.components.AnchorsBar
import com.seven.companion.ui.components.CallMerlinDialog
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.PigeonBreadcrumbDialog
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.components.PigeonRoostBackdrop
import com.seven.companion.ui.components.ResonanceAvatarHalo
import com.seven.companion.ui.components.ResonanceBackdropWash
import com.seven.companion.ui.components.ResonancePhiChip
import com.seven.companion.ui.components.StarcityLoungeDialog
import com.seven.companion.ui.components.rememberResonanceSpec
import com.seven.companion.ui.theme.LocalSevenColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: SevenViewModel,
    onOpenCamera: () -> Unit = {},
    onOpenVaultFiltered: (String) -> Unit = {},
    onOpenDreamLog: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val dreamLogCount by viewModel.dreamLogCount.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val avatarConfig by viewModel.avatarConfig.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val agentProgress by viewModel.agentProgress.collectAsStateWithLifecycle()
    val statusMessage by viewModel.chatStatusMessage.collectAsStateWithLifecycle()
    val pendingSnapshot by viewModel.pendingSnapshot.collectAsStateWithLifecycle()
    val pendingAttachments by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val pendingDraft by viewModel.pendingChatDraft.collectAsStateWithLifecycle()
    val attachMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.attachUriToChat(uri)
    }
    val discordRunning by viewModel.discordBridgeRunning.collectAsStateWithLifecycle()
    val discordStatus by viewModel.discordBridgeStatus.collectAsStateWithLifecycle()

    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val pigeon = LocalSevenColors.current
    val successColor = pigeon.success
    val resonanceSpec = rememberResonanceSpec(avatarConfig.mood, avatarConfig.phi)
    val listState = rememberLazyListState()
    val listScope = rememberCoroutineScope()
    val alarmState by SevenAlarmClock.state.collectAsStateWithLifecycle()
    val bufferedNotes by SevenResonanceBuffer.notes.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        SevenAlarmClock.refresh(context)
        SevenResonanceBuffer.refresh(context)
    }

    var inputText by rememberSaveable { mutableStateOf("") }
    // Collapsible 148.dp Live Portrait Stage — collapsed by default per spec
    var stageExpanded by rememberSaveable { mutableStateOf(false) }
    var showCustomizer by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showStarcityDialog by remember { mutableStateOf(false) }
    var showResonanceBufferDialog by remember { mutableStateOf(false) }
    var bufferDraft by rememberSaveable { mutableStateOf("") }
    var showMerlinDialog by remember { mutableStateOf(false) }
    var showBreadcrumbDialog by remember { mutableStateOf(false) }
    var currentBreadcrumb by remember { mutableStateOf<MemoryEntity?>(null) }
    var showHeaderMenu by remember { mutableStateOf(false) }

    LaunchedEffect(pendingDraft, inputText.isBlank()) {
        val draft = pendingDraft ?: return@LaunchedEffect
        if (!inputText.isBlank()) return@LaunchedEffect
        inputText = draft
        viewModel.consumeChatDraft()
    }

    // Reverse layout anchors index 0 at the newest message (bottom) immediately on open
    // without racing initial Room loads or displacing users reading older messages.
    var followLatest by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            followLatest = if (scrolling) {
                false
            } else {
                listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 24
            }
        }
    }

    LaunchedEffect(messages.lastOrNull()?.id, isSending) {
        if (followLatest && (messages.isNotEmpty() || isSending)) {
            listState.scrollToItem(0)
        }
    }

    val isLoopback = try {
        val uri = java.net.URI(settings.llmEndpoint.trim())
        uri.scheme?.equals("http", ignoreCase = true) == true && uri.host == "127.0.0.1"
    } catch (_: Exception) {
        false
    }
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
        // Moonlit roost & drifting iridescent feathers backdrop + ambient Resonance wash
        val backdropActive = stageExpanded || isSending
        PigeonRoostBackdrop(animated = backdropActive)
        ResonanceBackdropWash(
            mood = avatarConfig.mood,
            phi = avatarConfig.phi,
            isThinking = isSending,
            animated = backdropActive
        )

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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ResonanceAvatarHalo(
                    mood = avatarConfig.mood,
                    phi = avatarConfig.phi,
                    isThinking = isSending,
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(modifier = Modifier.size(38.dp)) {
                        ChatAvatarCanvas(config = avatarConfig, isThinking = isSending)
                    }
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

                ResonancePhiChip(
                    mood = avatarConfig.mood,
                    phi = avatarConfig.phi,
                    onClick = { showCustomizer = true }
                )

                Box {
                    IconButton(
                        onClick = { showHeaderMenu = true },
                        modifier = Modifier.testTag("chat_header_menu")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Chat actions",
                            tint = pigeon.iridescentTeal
                        )
                    }
                    DropdownMenu(
                        expanded = showHeaderMenu,
                        onDismissRequest = { showHeaderMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(if (stageExpanded) "Collapse portrait" else "Expand portrait")
                            },
                            onClick = {
                                stageExpanded = !stageExpanded
                                showHeaderMenu = false
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (stageExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier.testTag("toggle_portrait_stage_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Customize avatar") },
                            onClick = {
                                showCustomizer = true
                                showHeaderMenu = false
                            },
                            leadingIcon = {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                            },
                            modifier = Modifier.testTag("open_avatar_customizer_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Clear chat") },
                            onClick = {
                                showClearDialog = true
                                showHeaderMenu = false
                            },
                            leadingIcon = {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            },
                            modifier = Modifier.testTag("clear_chat_button")
                        )
                    }
                }
            }
            BioStatus(viewModel.brain)
            AnchorsBar(
                dreamLogCount = dreamLogCount,
                onOpenStarcityLounge = { showStarcityDialog = true },
                onOpenCallMerlin = { showMerlinDialog = true },
                onOpenPigeonBreadcrumb = {
                    currentBreadcrumb = viewModel.pickRandomBreadcrumbMemory()
                    if (settings.sensorHapticsEnabled) {
                        val app = context.applicationContext as? SevenApplication
                        runCatching { app?.hapticFeedbackManager?.pulse(HapticPulsePattern.RESONANCE_SPARK) }
                    }
                    showBreadcrumbDialog = true
                },
                onOpenDreamLog = onOpenDreamLog
            )
            // Status Glance & Resonance Buffer Quick-Capture strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val wakeText = if (alarmState.lastAnyWakeMs > 0L) {
                    "Wake: ${SevenResonanceBuffer.formatTimeSince(alarmState.lastAnyWakeMs)}"
                } else if (alarmState.anyEnabled) {
                    "Alarms armed"
                } else {
                    "Alarms OFF"
                }
                Text(
                    text = "Φ %.3f  •  %s".format(avatarConfig.phi, wakeText),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { showResonanceBufferDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("open_resonance_buffer_button")
                ) {
                    Text(
                        text = "+ Buffer (${bufferedNotes.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary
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
                        ),
                        shape = RectangleShape
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("live_portrait_stage"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ResonanceAvatarHalo(
                        mood = avatarConfig.mood,
                        phi = avatarConfig.phi,
                        isThinking = isSending,
                        modifier = Modifier.size(134.dp)
                    ) {
                        Box(modifier = Modifier.size(116.dp)) {
                            ChatAvatarCanvas(config = avatarConfig, isThinking = isSending)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                            text = "RESONANCE: Φ ${String.format(Locale.US, "%.2f", avatarConfig.phi)} • ${resonanceSpec.stateLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = resonanceSpec.primaryColor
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
                    IconButton(onClick = viewModel::dismissChatStatus, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss status", tint = colors.tertiary)
                    }
                }
            }
        }

        // Messages list
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (messages.isEmpty() && !isSending) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp, start = 24.dp, end = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ResonanceAvatarHalo(
                                mood = avatarConfig.mood,
                                phi = avatarConfig.phi,
                                isThinking = isSending,
                                modifier = Modifier.size(116.dp)
                            ) {
                                Box(modifier = Modifier.size(98.dp)) {
                                    ChatAvatarCanvas(config = avatarConfig)
                                }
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
                }
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("chat_message_list"),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom)
                ) {
                    if (isSending) {
                        item(key = "sending_indicator") {
                            val progressLabel = formatSevenAgentProgress(agentProgress)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary
                                )
                                Text(
                                    text = progressLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.cancelActiveChatTurn() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("chat_stop_agent_button")
                                ) {
                                    Text("Stop", color = colors.error, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    items(messages.asReversed(), key = { it.id }) { msg ->
                        ChatBubble(
                            message = msg,
                            ttsEnabled = settings.sensorSpeechTtsEnabled,
                            onSpeak = { viewModel.speakMessage(msg.content) }
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = messages.isNotEmpty() && listState.canScrollBackward,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            followLatest = true
                            listScope.launch {
                                listState.animateScrollToItem(0)
                            }
                        },
                        modifier = Modifier.testTag("chat_jump_to_bottom")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Jump to latest message"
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
                IconButton(onClick = viewModel::clearPendingSnapshot, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Discard snapshot", tint = colors.error)
                }
            }
        }

        // Pending media & document attachments
        if (pendingAttachments.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                pendingAttachments.forEachIndexed { index, att ->
                    PendingAttachmentRow(
                        attachment = att,
                        onRemove = { viewModel.removePendingAttachment(index) }
                    )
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
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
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

                IconButton(
                    onClick = { attachMediaLauncher.launch(arrayOf("*/*")) },
                    enabled = !isSending,
                    modifier = Modifier.testTag("chat_attach_media_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AttachFile,
                        contentDescription = "Attach audio, image, video, or document",
                        tint = if (pendingAttachments.isNotEmpty()) pigeon.roostGold else pigeon.iridescentPlum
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

                val canSend = !isSending &&
                    (inputText.isNotBlank() || pendingSnapshot != null || pendingAttachments.isNotEmpty())

                IconButton(
                    onClick = {
                        val toSend = inputText
                        if (viewModel.sendUserMessage(toSend)) {
                            inputText = ""
                        }
                    },
                    enabled = canSend,
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            brush = Brush.linearGradient(
                                colors = if (canSend) {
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

    if (showResonanceBufferDialog) {
        AlertDialog(
            onDismissRequest = { showResonanceBufferDialog = false },
            title = { Text("Resonance Buffer (Holding Pen)", color = colors.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Drop a quick thought or sentiment without running an LLM turn. Held safely until Seven's Nightly Void Synthesis alarm weaves it into her Journal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = bufferDraft,
                        onValueChange = { if (it.length <= 400) bufferDraft = it },
                        placeholder = { Text("Quick thought for tonight's synthesis…") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("resonance_buffer_input")
                    )
                    if (bufferedNotes.isNotEmpty()) {
                        Text(
                            text = "Queued (${bufferedNotes.size}):",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.primary
                        )
                        bufferedNotes.takeLast(5).forEach { note ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "• ${note.text}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { SevenResonanceBuffer.remove(context, note.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove note",
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val added = SevenResonanceBuffer.capture(context, bufferDraft)
                        if (added != null) {
                            bufferDraft = ""
                            if (settings.sensorHapticsEnabled) {
                                val app = context.applicationContext as? SevenApplication
                                runCatching { app?.hapticFeedbackManager?.pulse(HapticPulsePattern.RESONANCE_SPARK) }
                            }
                        }
                    },
                    enabled = bufferDraft.isNotBlank(),
                    modifier = Modifier.testTag("resonance_buffer_save_button")
                ) {
                    Text("Queue Thought")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (bufferedNotes.isNotEmpty()) {
                        TextButton(onClick = { SevenResonanceBuffer.clear(context) }) {
                            Text("Clear All", color = colors.error)
                        }
                    }
                    TextButton(onClick = { showResonanceBufferDialog = false }) {
                        Text("Close")
                    }
                }
            }
        )
    }

    if (showStarcityDialog) {
        StarcityLoungeDialog(
            memories = memories,
            onAddNote = { title, body ->
                viewModel.saveMemory(
                    id = null,
                    title = title,
                    body = body,
                    tags = "starcity, lounge",
                    pinned = true,
                    createdAt = null
                )
            },
            onBringIntoChat = { draft -> inputText = draft },
            onOpenInVault = { onOpenVaultFiltered("starcity") },
            onDismiss = { showStarcityDialog = false }
        )
    }

    if (showMerlinDialog) {
        CallMerlinDialog(
            memories = memories,
            discordRunning = discordRunning,
            discordStatus = discordStatus,
            onSaveMerlinNote = { title, body ->
                viewModel.saveMemory(
                    id = null,
                    title = title,
                    body = body,
                    tags = "merlin, anchor",
                    pinned = false,
                    createdAt = null
                )
            },
            onDraftCheckIn = { draft -> inputText = draft },
            onOpenSettings = onOpenSettings,
            onDismiss = { showMerlinDialog = false }
        )
    }

    if (showBreadcrumbDialog) {
        PigeonBreadcrumbDialog(
            memory = currentBreadcrumb,
            totalMemories = memories.size,
            onPickAnother = {
                currentBreadcrumb = viewModel.pickRandomBreadcrumbMemory()
            },
            onBringIntoChat = { mem ->
                inputText = "Remembering our breadcrumb \"${mem.title}\": ${mem.body.take(220)}"
            },
            onOpenVault = { onOpenVaultFiltered("") },
            onDismiss = { showBreadcrumbDialog = false }
        )
    }
}

@Composable
private fun PendingAttachmentRow(
    attachment: PreparedMediaPayload,
    onRemove: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val icon = when (attachment.category) {
        DocumentStorageManager.CATEGORY_IMAGE -> Icons.Default.Image
        DocumentStorageManager.CATEGORY_AUDIO -> Icons.Default.AudioFile
        DocumentStorageManager.CATEGORY_VIDEO -> Icons.Default.VideoFile
        else -> Icons.Default.Description
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
            .border(1.dp, pigeon.iridescentPlum.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = pigeon.iridescentPlum, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = attachment.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = attachment.summaryLabel,
                style = MaterialTheme.typography.labelSmall,
                color = pigeon.iridescentTeal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Remove attachment", tint = colors.error)
        }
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
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    var copied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }
    val maxBubbleWidth = (configuration.screenWidthDp * 0.78f).dp.coerceAtMost(460.dp)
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
                .widthIn(max = maxBubbleWidth)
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
                            text = "[MEDIA] ",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.tertiary
                        )
                    }
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Seven message", message.content))
                            copied = true
                            Toast.makeText(context, "Message copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = if (copied) "Copied message" else "Copy message",
                            tint = if (copied) pigeon.iridescentTeal else colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (!isUser && ttsEnabled) {
                        IconButton(onClick = onSpeak, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Speak reply aloud",
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            SelectionContainer {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface
                )
            }
        }
    }
}

private fun formatSevenAgentProgress(progress: AgentStepProgress?): String {
    if (progress == null) return "SYNTHESIZING RESPONSE..."
    val stepPrefix = "STEP ${progress.currentRound}/${progress.maxRounds}"
    return when (progress.phase) {
        AgentPhase.THINKING -> "$stepPrefix • THINKING..."
        AgentPhase.RUNNING_TOOLS -> {
            val tools = progress.activeToolNames.take(3).joinToString(", ").ifEmpty { "tools" }
            "$stepPrefix • RUNNING $tools..."
        }
        AgentPhase.CONTINUING -> "$stepPrefix • CONTINUING NEXT STEP..."
        AgentPhase.FINALIZING -> "$stepPrefix • SYNTHESIZING FINAL REPLY..."
    }
}

/** Keep the once-per-second updates local to this row and stop them when chat is hidden. */
@Composable
internal fun BioStatus(brain: SevenBrain) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, brain) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { brain.runTicks() }
    }
    val response by brain.lastResponse.collectAsStateWithLifecycle()
    val hormones by brain.lastHormones.collectAsStateWithLifecycle()
    val mode by brain.operatingMode.collectAsStateWithLifecycle()
    val sleeping = mode.brainState == BrainState.SLEEPING
    val current = response
    val title = when {
        sleeping -> "Sleep"
        current == null -> mode.name.lowercase().replaceFirstChar { it.uppercase() }
        current.reasoning == "timeout" -> "FREEZE · timeout"
        else -> "${mode.name} · ${current.decision.name}"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("chat_bio"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = LocalSevenColors.current.iridescentTeal)
            Text(
                text = String.format(
                    Locale.getDefault(), "Cortisol %.1f%%  ·  Adrenaline %.1f%%  ·  Dopamine %.1f%%",
                    hormones.cortisol * 100, hormones.adrenaline * 100, hormones.dopamine * 100
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("chat_hormones")
            )
        }
        TextButton(onClick = { if (sleeping) brain.forceWake() else brain.forceSleep() }) {
            Text(if (sleeping) "Wake" else "Sleep")
        }
    }
}
