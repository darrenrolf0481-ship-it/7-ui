package com.seven.companion.ui

import android.net.Uri
import android.os.PowerManager
import com.seven.companion.bio.SevenBrain
import androidx.camera.core.ImageCapture
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.messaging.FirebaseMessaging
import com.seven.companion.SevenApplication
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarDirectiveParser
import com.seven.companion.background.SevenBackgroundPolicy
import com.seven.companion.background.SevenBackgroundScheduler
import com.seven.companion.background.SevenNotificationManager
import com.seven.companion.background.SevenPresenceService
import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.data.DocumentEntity
import com.seven.companion.data.DocumentFolderRequired
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.DreamLogEntity
import com.seven.companion.data.JournalEntity
import com.seven.companion.data.BulkReviewPreview
import com.seven.companion.data.MemoryAuditState
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.MemoryReviewAction
import com.seven.companion.data.MemoryReviewHistoryEntity
import com.seven.companion.data.PreparedMediaPayload
import com.seven.companion.discord.DiscordBridgeService
import com.seven.companion.network.AgentStepProgress
import com.seven.companion.network.EistTtsClient
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.network.OpenAiEndpointResolver
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticEntry
import com.seven.companion.security.LlmProvider
import com.seven.companion.security.ValidationResult
import com.seven.companion.security.WebSearchProvider
import com.seven.companion.sensors.BioVoiceSnapshot
import com.seven.companion.sensors.BiometricVoiceModulator
import com.seven.companion.sensors.BiometricVoiceStateBus
import com.seven.companion.sensors.HapticPulsePattern
import com.seven.companion.sensors.HapticPulsePolicy
import com.seven.companion.sensors.InMemoryCameraSnapshot
import com.seven.companion.ui.theme.AppThemeMode
import com.seven.companion.widget.SevenWidgetStatsLoader
import com.seven.companion.widget.SevenWidgetUpdater
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class JournalSection { DAILY_JOURNAL, DREAM_LOG }

private data class WidgetSyncCounts(
    val memories: Int,
    val pinned: Int,
    val journals: Int,
    val dreams: Int,
    val docs: Int
)

class SevenViewModel(private val app: SevenApplication) : ViewModel() {

    internal val brain: SevenBrain = app.brain

    val chatMessages: StateFlow<List<ChatMessageEntity>> = app.repository.chatMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntity>> = app.repository.memories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val journals: StateFlow<List<JournalEntity>> = app.repository.journals
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dreamLogs: StateFlow<List<DreamLogEntity>> = app.repository.dreamLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documents: StateFlow<List<DocumentEntity>> = app.repository.documents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryCount: StateFlow<Int> = app.repository.memoryCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pinnedMemoryCount: StateFlow<Int> = app.repository.pinnedMemoryCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val journalCount: StateFlow<Int> = app.repository.journalCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val dreamLogCount: StateFlow<Int> = app.repository.dreamLogCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val documentCount: StateFlow<Int> = app.repository.documentCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val settings: StateFlow<AppSettingsSnapshot> = app.settingsManager.state
    val diagnosticEntries: StateFlow<List<DiagnosticEntry>> = app.diagnosticLog.entries
    val discordBridgeStatus: StateFlow<String> = DiscordBridgeService.bridgeStatus
    val discordBridgeRunning: StateFlow<Boolean> = DiscordBridgeService.isRunning
    val presenceRunning: StateFlow<Boolean> = SevenPresenceService.isRunning
    val presenceStatus: StateFlow<String> = SevenPresenceService.statusText

    private val _avatarConfig = MutableStateFlow(
        AvatarConfig.fromJson(app.settingsManager.state.value.avatarConfigJson)
    )
    val avatarConfig: StateFlow<AvatarConfig> = _avatarConfig.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _agentProgress = MutableStateFlow<AgentStepProgress?>(null)
    val agentProgress: StateFlow<AgentStepProgress?> = _agentProgress.asStateFlow()

    private var activeChatJob: Job? = null

    private val _chatStatusMessage = MutableStateFlow<String?>(null)
    val chatStatusMessage: StateFlow<String?> = _chatStatusMessage.asStateFlow()

    private val _pendingSnapshot = MutableStateFlow<InMemoryCameraSnapshot?>(null)
    val pendingSnapshot: StateFlow<InMemoryCameraSnapshot?> = _pendingSnapshot.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<PreparedMediaPayload>>(emptyList())
    val pendingAttachments: StateFlow<List<PreparedMediaPayload>> = _pendingAttachments.asStateFlow()

    private val _backupBanner = MutableStateFlow<String?>(null)
    val backupBanner: StateFlow<String?> = _backupBanner.asStateFlow()

    private val _backupNeedingFolder = MutableStateFlow<Uri?>(null)
    val backupNeedingFolder: StateFlow<Uri?> = _backupNeedingFolder.asStateFlow()

    private val _settingsBanner = MutableStateFlow<String?>(null)
    val settingsBanner: StateFlow<String?> = _settingsBanner.asStateFlow()

    private val _sensorTransientStatus = MutableStateFlow<String?>(null)
    val sensorTransientStatus: StateFlow<String?> = _sensorTransientStatus.asStateFlow()

    private val _eistStatusMessage = MutableStateFlow<String?>(null)
    val eistStatusMessage: StateFlow<String?> = _eistStatusMessage.asStateFlow()

    private val _isTestingEist = MutableStateFlow(false)
    val isTestingEist: StateFlow<Boolean> = _isTestingEist.asStateFlow()

    private val _discoveredModels = MutableStateFlow<List<String>>(emptyList())
    val discoveredModels: StateFlow<List<String>> = _discoveredModels.asStateFlow()

    private val _modelsDiscoveryStatus = MutableStateFlow<String?>(null)
    val modelsDiscoveryStatus: StateFlow<String?> = _modelsDiscoveryStatus.asStateFlow()

    private val _isDiscoveringModels = MutableStateFlow(false)
    val isDiscoveringModels: StateFlow<Boolean> = _isDiscoveringModels.asStateFlow()

    private val _isVerifyingEndpoint = MutableStateFlow(false)
    val isVerifyingEndpoint: StateFlow<Boolean> = _isVerifyingEndpoint.asStateFlow()

    private val _endpointVerifyStatus = MutableStateFlow<String?>(null)
    val endpointVerifyStatus: StateFlow<String?> = _endpointVerifyStatus.asStateFlow()

    private val _endpointVerifyOk = MutableStateFlow<Boolean?>(null)
    val endpointVerifyOk: StateFlow<Boolean?> = _endpointVerifyOk.asStateFlow()

    val liveBioVoiceSnapshot: StateFlow<BioVoiceSnapshot> = BiometricVoiceStateBus.snapshot

    private val _pendingChatDraft = MutableStateFlow<String?>(null)
    val pendingChatDraft: StateFlow<String?> = _pendingChatDraft.asStateFlow()

    private val _pendingVaultQuery = MutableStateFlow<String?>(null)
    val pendingVaultQuery: StateFlow<String?> = _pendingVaultQuery.asStateFlow()

    private val _pendingJournalSection = MutableStateFlow<JournalSection?>(null)
    val pendingJournalSection: StateFlow<JournalSection?> = _pendingJournalSection.asStateFlow()

    private var lastBreadcrumbId: String? = null

    init {
        viewModelScope.launch {
            combine(brain.lastHormones, _avatarConfig) { hormones, avatar ->
                hormones to avatar.phi
            }
                .distinctUntilChanged()
                .collect { (hormones, phi) ->
                    BiometricVoiceStateBus.update(hormones, phi)
                }
        }
        viewModelScope.launch {
            val countsFlow = combine(
                app.repository.memoryCount,
                app.repository.pinnedMemoryCount,
                app.repository.journalCount,
                app.repository.dreamLogCount,
                app.repository.documentCount
            ) { mem, pinned, jrn, dreams, docs ->
                WidgetSyncCounts(mem, pinned, jrn, dreams, docs)
            }
            combine(countsFlow, _avatarConfig) { counts, avatar ->
                counts to Triple(avatar.mood, avatar.phi, avatar.energy)
            }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    SevenWidgetUpdater.refreshAll(app)
                }
        }
    }

    fun setChatDraft(text: String) {
        _pendingChatDraft.value = text
    }

    fun consumeChatDraft() {
        _pendingChatDraft.value = null
    }

    fun setPendingVaultQuery(query: String?) {
        _pendingVaultQuery.value = query
    }

    fun consumePendingVaultQuery() {
        _pendingVaultQuery.value = null
    }

    fun requestJournalSection(section: JournalSection) {
        _pendingJournalSection.value = section
    }

    fun consumeJournalSection() {
        _pendingJournalSection.value = null
    }

    /**
     * Picks a random cherished memory for the Pigeon-Breadcrumb anchor,
     * preferring pinned memories when available and avoiding immediate repeats.
     */
    fun pickRandomBreadcrumbMemory(): MemoryEntity? {
        val all = memories.value
        if (all.isEmpty()) return null
        val pinned = all.filter { it.pinned }
        val pool = if (pinned.size > 1 || (pinned.size == 1 && all.size == 1)) pinned else all
        val candidates = if (pool.size > 1 && lastBreadcrumbId != null) {
            pool.filterNot { it.id == lastBreadcrumbId }.ifEmpty { pool }
        } else {
            pool
        }
        val picked = candidates.random()
        lastBreadcrumbId = picked.id
        if (settings.value.sensorHapticsEnabled) {
            app.hapticFeedbackManager.pulse(HapticPulsePattern.GENTLE_NUDGE)
        }
        return picked
    }

    fun dismissChatStatus() {
        _chatStatusMessage.value = null
    }

    fun dismissBackupBanner() {
        _backupBanner.value = null
    }

    fun dismissSettingsBanner() {
        _settingsBanner.value = null
    }

    fun showSettingsBanner(message: String) {
        _settingsBanner.value = message
    }

    fun updateAvatarConfig(config: AvatarConfig) {
        val clamped = config.clamped()
        _avatarConfig.value = clamped
        app.settingsManager.saveAvatarConfigJson(AvatarConfig.toJson(clamped))
    }

    fun setAllowAiAvatarControl(enabled: Boolean) {
        app.settingsManager.setAllowAiAvatarControl(enabled)
    }

    fun setAssociativeContextWarmingEnabled(enabled: Boolean) {
        app.settingsManager.setAssociativeContextWarmingEnabled(enabled)
    }

    fun clearPendingSnapshot() {
        _pendingSnapshot.value = null
    }

    fun attachUriToChat(uri: Uri) {
        viewModelScope.launch {
            if (_pendingAttachments.value.size >= MAX_PENDING_ATTACHMENTS) {
                _chatStatusMessage.value = "You can attach up to $MAX_PENDING_ATTACHMENTS files per message."
                return@launch
            }
            _chatStatusMessage.value = "Processing attachment..."
            app.documentStorageManager.prepareFromSafUri(uri).fold(
                onSuccess = { payload ->
                    _pendingAttachments.value = (_pendingAttachments.value + payload).take(MAX_PENDING_ATTACHMENTS)
                    _chatStatusMessage.value = "Attached ${payload.displayName} (${payload.summaryLabel})."
                },
                onFailure = { err ->
                    _chatStatusMessage.value = err.message ?: "Could not process selected file."
                }
            )
        }
    }

    fun removePendingAttachment(index: Int) {
        val current = _pendingAttachments.value
        if (index in current.indices) {
            _pendingAttachments.value = current.filterIndexed { i, _ -> i != index }
        }
    }

    fun clearPendingAttachments() {
        _pendingAttachments.value = emptyList()
    }

    /**
     * Strictly user-button-triggered in-memory CameraX capture (never exposed as a model tool).
     */
    fun captureSnapshotForChat(lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            _chatStatusMessage.value = "Capturing in-memory snapshot..."
            app.sensorsManager.captureCameraSnapshotInMemory(lifecycleOwner).fold(
                onSuccess = { snap ->
                    _pendingSnapshot.value = snap
                    _chatStatusMessage.value = "In-memory snapshot ready (${snap.width}x${snap.height} px, zero disk writes)."
                },
                onFailure = { err ->
                    _chatStatusMessage.value = err.message ?: "Camera snapshot unavailable."
                }
            )
        }
    }

    /**
     * Captures a single frame in memory from the live CameraX preview screen's bound ImageCapture.
     * Strictly user-button-triggered — never exposed as a model tool.
     */
    suspend fun captureFromPreview(imageCapture: ImageCapture): Result<InMemoryCameraSnapshot> {
        return app.sensorsManager.captureFromImageCaptureInMemory(imageCapture)
    }

    fun attachCapturedSnapshot(snapshot: InMemoryCameraSnapshot) {
        _pendingSnapshot.value = snapshot
        _chatStatusMessage.value =
            "In-memory snapshot ready (${snapshot.width}x${snapshot.height} px, zero disk writes)."
    }

    fun speakMessage(text: String) {
        viewModelScope.launch {
            app.sensorsManager.speakOnce(text.take(400)).onFailure { err ->
                _chatStatusMessage.value = err.message ?: "TTS unavailable."
            }
        }
    }

    /**
     * Sends a user message only when the user taps Send.
     * Returns false when the send is rejected immediately so the composer can keep the draft.
     * A failed request removes the optimistic user row and restores the draft.
     */
    fun sendUserMessage(rawText: String): Boolean {
        val text = rawText.trim()
        val snapshot = _pendingSnapshot.value
        val attachments = _pendingAttachments.value
        if (text.isEmpty() && snapshot == null && attachments.isEmpty()) return false
        if (_isSending.value) return false

        val snap = app.settingsManager.state.value
        val apiKey = app.settingsManager.getActiveLlmApiKey()
        val isLoopback = isLoopbackHttpEndpoint(snap.activeLlmEndpoint)
        if (apiKey.isBlank() && !isLoopback) {
            _chatStatusMessage.value = "Configure an API key in Settings for ${snap.llmProvider.displayLabel} before sending to an HTTPS endpoint."
            return false
        }

        _isSending.value = true
        _agentProgress.value = null
        activeChatJob = viewModelScope.launch {
            var userMessageId: Long? = null
            var anyToolsCompleted = 0
            try {
                _chatStatusMessage.value = null
                _pendingSnapshot.value = null
                _pendingAttachments.value = emptyList()
                val stimulusStartMs = System.currentTimeMillis()
                brain.perceiveChatMessage(text, snapshot != null || attachments.isNotEmpty(), source = "chat")
                val stimulusEndMs = System.currentTimeMillis()

                val basePrompt = when {
                    text.isNotEmpty() -> text
                    snapshot != null && attachments.isEmpty() -> "Describe the attached in-memory snapshot."
                    else -> "Please analyze the attached file(s)."
                }
                val attachmentSummary = attachments.joinToString(", ") {
                    "${it.displayName} (${it.summaryLabel})"
                }
                val displayContent = when {
                    attachments.isEmpty() -> basePrompt
                    text.isNotEmpty() -> "$text\n\n[Attached: $attachmentSummary]"
                    else -> "[Attached: $attachmentSummary]"
                }
                val contextBlocks = attachments.mapNotNull { it.textContext.takeIf { ctx -> ctx.isNotBlank() } }
                val llmPrompt = if (contextBlocks.isEmpty()) {
                    basePrompt
                } else {
                    buildString {
                        appendLine(basePrompt)
                        appendLine()
                        append(contextBlocks.joinToString("\n\n"))
                    }.trim()
                }
                val llmAttachments = attachments.flatMap { it.llmAttachments }

                val priorMessages = app.repository.getChatSnapshot()
                    .takeLast(24)
                    .map { LlmTurnMessage(role = it.role, content = it.content) }

                userMessageId = app.repository.appendChatMessage(
                    role = "user",
                    content = displayContent,
                    hasSnapshotAttachment = snapshot != null || attachments.isNotEmpty()
                )

                val promptBuildMs = System.currentTimeMillis()
                val result = app.orchestrator.runConversationTurn(
                    settings = snap,
                    apiKey = apiKey,
                    historyMessages = priorMessages,
                    userMessage = llmPrompt,
                    snapshotBase64Jpeg = snapshot?.base64Jpeg,
                    attachments = llmAttachments,
                    onProgress = { progress ->
                        anyToolsCompleted = progress.completedToolCount
                        _agentProgress.value = progress
                    }
                )
                if (com.seven.companion.security.InferencePathDiagnostics.enabled) {
                    val outcome = result.getOrNull()
                    val replyText = outcome?.finalText.orEmpty()
                    val resolvedModel = outcome?.resolvedModel?.ifBlank { "UNKNOWN" } ?: "UNKNOWN"
                    val fallbackUsed = outcome?.fallbackUsed
                    val memStats = com.seven.companion.security.InferencePathDiagnostics.lastMemoryStats
                    val secOrder = com.seven.companion.security.InferencePathDiagnostics.lastSystemSectionOrder
                    val secSizes = LinkedHashMap(com.seven.companion.security.InferencePathDiagnostics.lastSystemSectionSizes)
                    secSizes["user_prompt"] = llmPrompt.length
                    secSizes["history_chars"] = priorMessages.sumOf { it.content?.length ?: 0 }
                    com.seven.companion.security.InferencePathDiagnostics.record(
                        com.seven.companion.security.InferenceTraceRecord(
                            source = "native_ui",
                            audience = "OWNER_PRIVATE",
                            stimulusStartMs = stimulusStartMs,
                            stimulusEndMs = stimulusEndMs,
                            promptBuildMs = promptBuildMs,
                            resolvedModel = resolvedModel,
                            fallbackUsed = fallbackUsed,
                            memoryStatsAvailable = memStats.available,
                            memoryEligibleCount = memStats.eligible,
                            memoryExcludedCount = memStats.excluded,
                            memorySelectedCount = memStats.selected,
                            memoryTruncatedCount = memStats.truncated,
                            identityCoreCount = memStats.identityCore,
                            sectionOrder = secOrder,
                            sectionSizes = secSizes,
                            estimatedPromptTokens = com.seven.companion.security.InferencePathDiagnostics.estimateTokens(
                                secSizes.values.sum()
                            ),
                            strippedThinkingTags = false,
                            strippedAvatarDirective = replyText.contains("[[avatar:")
                        )
                    )
                }

                result.fold(
                    onSuccess = { outcome ->
                        val parsed = AvatarDirectiveParser.parseAndStrip(
                            rawText = outcome.finalText,
                            current = _avatarConfig.value,
                            allowAiControl = snap.allowAiAvatarControl
                        )
                        if (parsed.directiveFound) {
                            app.diagnosticLog.record(DiagnosticAction.AVATAR_DIRECTIVE, parsed.applied)
                        }
                        if (parsed.applied) {
                            updateAvatarConfig(parsed.config)
                        }
                        if (snap.sensorHapticsEnabled) {
                            when {
                                parsed.requestedHaptic != null -> {
                                    app.hapticFeedbackManager.pulse(parsed.requestedHaptic)
                                }
                                parsed.applied && HapticPulsePolicy.shouldAutoPulseForResonance(parsed.config.phi) -> {
                                    app.hapticFeedbackManager.pulse(HapticPulsePattern.RESONANCE_SPARK)
                                }
                            }
                        }
                        app.repository.appendChatMessage(
                            role = "assistant",
                            content = parsed.cleanedText.ifBlank { "Done." }
                        )
                    },
                    onFailure = { err ->
                        app.repository.deleteChatMessage(userMessageId)
                        if (_pendingSnapshot.value == null) _pendingSnapshot.value = snapshot
                        if (_pendingAttachments.value.isEmpty()) _pendingAttachments.value = attachments
                        if (text.isNotEmpty() && _pendingChatDraft.value.isNullOrBlank()) {
                            _pendingChatDraft.value = text
                        }
                        _chatStatusMessage.value = err.message ?: "Request failed."
                    }
                )
            } catch (err: kotlinx.coroutines.CancellationException) {
                if (anyToolsCompleted == 0) {
                    userMessageId?.let { runCatching { app.repository.deleteChatMessage(it) } }
                    if (text.isNotEmpty() && _pendingChatDraft.value.isNullOrBlank()) {
                        _pendingChatDraft.value = text
                    }
                    _chatStatusMessage.value = "Stopped."
                } else {
                    _chatStatusMessage.value = "Stopped after $anyToolsCompleted tool step(s)."
                }
                throw err
            } catch (err: Exception) {
                userMessageId?.let { runCatching { app.repository.deleteChatMessage(it) } }
                if (_pendingSnapshot.value == null) _pendingSnapshot.value = snapshot
                if (_pendingAttachments.value.isEmpty()) _pendingAttachments.value = attachments
                if (text.isNotEmpty() && _pendingChatDraft.value.isNullOrBlank()) {
                    _pendingChatDraft.value = text
                }
                _chatStatusMessage.value = err.message ?: "Request failed."
            } finally {
                _agentProgress.value = null
                _isSending.value = false
                activeChatJob = null
            }
        }
        return true
    }

    fun cancelActiveChatTurn() {
        activeChatJob?.cancel()
    }

    private val _memoryAuditState = MutableStateFlow<MemoryAuditState>(MemoryAuditState.Idle)
    val memoryAuditState: StateFlow<MemoryAuditState> = _memoryAuditState.asStateFlow()

    val memoryReviewHistory: StateFlow<List<MemoryReviewHistoryEntity>> =
        app.repository.memoryReviewHistory.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _reviewStatusMessage = MutableStateFlow<String?>(null)
    val reviewStatusMessage: StateFlow<String?> = _reviewStatusMessage.asStateFlow()

    fun dismissReviewStatus() {
        _reviewStatusMessage.value = null
    }

    private fun persistLegacyAllowlist(ids: Set<String>) {
        app.settingsManager.setLegacyCoreAllowlist(ids.sorted().joinToString(", "))
    }

    fun applySingleMemoryReview(memory: MemoryEntity, action: MemoryReviewAction) {
        viewModelScope.launch {
            val result = app.repository.applySingleMemoryReview(memory, action, ::persistLegacyAllowlist)
            _reviewStatusMessage.value = result.reason
            refreshMemoryAudit()
        }
    }

    fun applyBulkMemoryReview(preview: BulkReviewPreview) {
        viewModelScope.launch {
            val result = app.repository.applyBulkMemoryReview(preview, ::persistLegacyAllowlist)
            _reviewStatusMessage.value =
                "Applied ${result.appliedCount} • Skipped stale: ${result.skippedStaleCount} • Skipped quarantined: ${result.skippedQuarantinedCount} • Skipped UNKNOWN: ${result.skippedUnknownCount}."
            refreshMemoryAudit()
        }
    }

    fun undoReviewBatch(batchId: String) {
        viewModelScope.launch {
            val count = app.repository.undoReviewBatch(batchId, ::persistLegacyAllowlist)
            _reviewStatusMessage.value = "Undid batch ($count records restored)."
            refreshMemoryAudit()
        }
    }

    fun undoSingleReviewEntry(entry: MemoryReviewHistoryEntity) {
        viewModelScope.launch {
            val ok = app.repository.undoSingleReviewEntry(entry, ::persistLegacyAllowlist)
            _reviewStatusMessage.value = if (ok) "Decision undone." else "Entry could not be undone."
            refreshMemoryAudit()
        }
    }

    fun refreshMemoryAudit() {
        if (_memoryAuditState.value is MemoryAuditState.Loading) return
        _memoryAuditState.value = MemoryAuditState.Loading
        viewModelScope.launch {
            _memoryAuditState.value = app.repository.runMemoryAudit()
        }
    }

    suspend fun gatewayMemoryAudit(): MemoryAuditState =
        app.repository.runMemoryAudit()

    /** Submits a single-flight chat turn from the local agent gateway (never attaches sensors/camera). */
    suspend fun gatewayMessagesSnapshot(limit: Int = 50): List<ChatMessageEntity> =
        app.repository.getChatSnapshot().takeLast(limit.coerceIn(1, 100))

    suspend fun sendGatewayChat(rawPrompt: String): Result<String> {
        val text = rawPrompt.trim()
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("Prompt cannot be empty."))
        if (_isSending.value) return Result.failure(IllegalStateException("Seven is already replying."))
        val previousId = app.repository.getChatSnapshot().lastOrNull { it.role == "assistant" }?.id
        val started = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            sendUserMessage(text)
        }
        if (!started) {
            return Result.failure(IllegalStateException(_chatStatusMessage.value ?: "Chat request rejected."))
        }
        activeChatJob?.join()
        val latest = app.repository.getChatSnapshot().lastOrNull { it.role == "assistant" }
        return if (latest != null && latest.id != previousId) {
            Result.success(latest.content)
        } else {
            Result.failure(IllegalStateException(_chatStatusMessage.value ?: "Chat turn failed."))
        }
    }

    private fun isLoopbackHttpEndpoint(endpoint: String): Boolean =
        OpenAiEndpointResolver.isLoopbackHttpEndpoint(endpoint)

    fun clearChatOnly() {
        viewModelScope.launch {
            app.repository.clearChatHistory()
            _chatStatusMessage.value = "Chat history cleared. Saved memories untouched."
        }
    }

    // --- Memory Vault CRUD ---

    fun saveMemory(id: String?, title: String, body: String, tags: String, pinned: Boolean, createdAt: Long?) {
        if (title.isBlank() && body.isBlank()) return
        viewModelScope.launch {
            app.repository.saveMemory(
                id = id,
                title = title.ifBlank { "Untitled" },
                body = body,
                tags = tags,
                pinned = pinned,
                createdAt = createdAt
            )
        }
    }

    fun toggleMemoryPin(memory: MemoryEntity) {
        viewModelScope.launch {
            app.repository.saveMemory(
                id = memory.id,
                title = memory.title,
                body = memory.body,
                tags = memory.tags,
                pinned = !memory.pinned,
                createdAt = memory.createdAt
            )
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            app.repository.deleteMemory(id)
        }
    }

    // --- Journal CRUD ---

    fun saveJournal(date: String, title: String, body: String) {
        if (date.isBlank()) return
        viewModelScope.launch {
            app.repository.saveJournal(
                date = date,
                title = title.ifBlank { "Journal $date" },
                body = body
            )
        }
    }

    fun deleteJournal(date: String) {
        viewModelScope.launch {
            app.repository.deleteJournal(date)
        }
    }

    // --- Dream-Log CRUD ---

    fun saveDreamLog(
        id: String?,
        date: String,
        title: String,
        summary: String,
        themes: String,
        phiPeak: Float,
        createdAt: Long?
    ) {
        if (title.isBlank() && summary.isBlank()) return
        viewModelScope.launch {
            app.repository.saveDreamLog(
                id = id,
                date = date.ifBlank { java.time.LocalDate.now().toString() },
                title = title.ifBlank { "Morning Report $date" },
                summary = summary,
                themes = themes,
                phiPeak = phiPeak,
                createdAt = createdAt
            )
        }
    }

    fun deleteDreamLog(id: String) {
        viewModelScope.launch {
            app.repository.deleteDreamLog(id)
        }
    }

    // --- Persistent SAF Document Uploads ---

    fun uploadDocument(uri: Uri) {
        viewModelScope.launch {
            _backupBanner.value = "Importing document..."
            app.documentStorageManager.importFromSafUri(uri).fold(
                onSuccess = { doc ->
                    app.repository.saveDocument(doc)
                    app.diagnosticLog.record(DiagnosticAction.DOCUMENT_SAVE, true)
                    _backupBanner.value =
                        "Saved ${doc.fileName} (${doc.category}, ${DocumentStorageManager.formatByteSize(doc.byteSize)}). Included automatically in SAF backups."
                },
                onFailure = { err ->
                    app.diagnosticLog.record(DiagnosticAction.DOCUMENT_SAVE, false)
                    _backupBanner.value = err.message ?: "Document upload failed."
                }
            )
        }
    }

    fun updateDocumentMetadata(document: DocumentEntity, notes: String, tags: String) {
        viewModelScope.launch {
            app.repository.updateDocumentMetadata(document, notes, tags)
            app.diagnosticLog.record(DiagnosticAction.DOCUMENT_SAVE, true)
        }
    }

    fun deleteDocument(document: DocumentEntity) {
        viewModelScope.launch {
            app.repository.deleteDocument(document.id)
            app.documentStorageManager.deleteFile(document.storageFileName)
            app.diagnosticLog.record(DiagnosticAction.DOCUMENT_DELETE, true)
            _backupBanner.value = "Removed ${document.fileName} from local storage."
        }
    }

    fun attachDocumentToChat(document: DocumentEntity) {
        viewModelScope.launch {
            if (_pendingAttachments.value.size >= MAX_PENDING_ATTACHMENTS) {
                _backupBanner.value = "Chat composer already has $MAX_PENDING_ATTACHMENTS attached files."
                _chatStatusMessage.value = "Chat composer already has $MAX_PENDING_ATTACHMENTS attached files."
                return@launch
            }
            _chatStatusMessage.value = "Preparing ${document.fileName}..."
            app.documentStorageManager.prepareDocumentForLlm(document).fold(
                onSuccess = { payload ->
                    _pendingAttachments.value = (_pendingAttachments.value + payload).take(MAX_PENDING_ATTACHMENTS)
                    _backupBanner.value = "Attached ${payload.displayName} (${payload.summaryLabel}) to Chat."
                    _chatStatusMessage.value = "Attached ${payload.displayName} (${payload.summaryLabel})."
                },
                onFailure = { err ->
                    val reason = err.message ?: "Could not prepare document attachment."
                    _backupBanner.value = reason
                    _chatStatusMessage.value = reason
                }
            )
        }
    }

    // --- SAF Export / Import ---

    fun exportBackup(treeUri: Uri) {
        viewModelScope.launch {
            _backupBanner.value = "Exporting JSON + Obsidian Markdown..."
            app.safBackupManager.exportToTree(treeUri).fold(
                onSuccess = { report ->
                    _backupBanner.value =
                        "Exported ${report.jsonFileName} + Obsidian files (${report.memoryCount} memories, ${report.journalCount} journals, ${report.dreamLogCount} dream-logs, ${report.documentCount} documents)." +
                            if (report.needsDocumentFolder) " Keep Obsidian/Documents with the JSON to restore the files." else ""
                },
                onFailure = { err ->
                    _backupBanner.value = "Export failed: ${err.message ?: "unknown error"}"
                }
            )
        }
    }

    fun cancelBackupImport() {
        _backupNeedingFolder.value = null
        _backupBanner.value = null
    }

    fun importBackup(documentUri: Uri, documentsTreeUri: Uri? = null, skipExternal: Boolean = false) {
        _backupNeedingFolder.value = null
        viewModelScope.launch {
            _backupBanner.value = "Importing backup..."
            app.safBackupManager.importFromDocument(documentUri, documentsTreeUri, skipExternal).fold(
                onSuccess = { report ->
                    _backupBanner.value =
                        "Import complete — Memories: ${report.memoriesBefore} -> ${report.memoriesAfter}, " +
                            "Journals: ${report.journalsBefore} -> ${report.journalsAfter}, " +
                            "Dream-Logs: ${report.dreamLogsBefore} -> ${report.dreamLogsAfter}, " +
                            "Documents: ${report.documentsBefore} -> ${report.documentsAfter}" +
                            if (skipExternal) ". Skipped documents stored outside the JSON." else ""
                },
                onFailure = { err ->
                    if (err is DocumentFolderRequired) {
                        _backupNeedingFolder.value = documentUri
                        _backupBanner.value = null
                    } else {
                        _backupBanner.value = err.message ?: "Import failed."
                    }
                }
            )
        }
    }

    // --- Settings & Controls ---

    fun saveLlmConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null,
        openRouterAudioEndpointUrl: String? = null,
        openRouterAudioModelId: String? = null,
        openRouterVideoEndpointUrl: String? = null,
        openRouterVideoModelId: String? = null
    ) {
        when (
            val res = app.settingsManager.saveLlmConfig(
                endpoint = endpoint,
                model = model,
                apiKey = apiKey,
                fallbackModels = fallbackModels,
                openRouterAudioEndpointUrl = openRouterAudioEndpointUrl,
                openRouterAudioModelId = openRouterAudioModelId,
                openRouterVideoEndpointUrl = openRouterVideoEndpointUrl,
                openRouterVideoModelId = openRouterVideoModelId
            )
        ) {
            is ValidationResult.Valid -> _settingsBanner.value = "LLM configuration saved securely."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun setLlmProvider(provider: LlmProvider) {
        app.settingsManager.setLlmProvider(provider)
        _discoveredModels.value = emptyList()
        _modelsDiscoveryStatus.value = null
        _endpointVerifyStatus.value = null
        _endpointVerifyOk.value = null
        _settingsBanner.value = "Active LLM provider switched to ${provider.displayLabel}."
    }

    fun saveOpenAiProfile(
        id: String?,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String = "",
        selectAsActive: Boolean = true
    ): Boolean {
        return when (
            val res = app.settingsManager.saveOpenAiProfile(
                id = id,
                name = name,
                endpoint = endpoint,
                model = model,
                apiKey = apiKey,
                fallbackModels = fallbackModels,
                selectAsActive = selectAsActive
            )
        ) {
            is ValidationResult.Valid -> {
                _settingsBanner.value = "Profile '${name.trim()}' saved securely."
                true
            }
            is ValidationResult.Invalid -> {
                _settingsBanner.value = res.reason
                false
            }
        }
    }

    fun selectOpenAiProfile(profileId: String) {
        if (app.settingsManager.selectOpenAiProfile(profileId)) {
            _discoveredModels.value = emptyList()
            _modelsDiscoveryStatus.value = null
            _endpointVerifyStatus.value = null
            _endpointVerifyOk.value = null
            val activeName = app.settingsManager.state.value.openAiProfiles
                .firstOrNull { it.id == profileId }?.name ?: "profile"
            _settingsBanner.value = "Switched OpenAI profile to '$activeName'."
        }
    }

    fun deleteOpenAiProfile(profileId: String) {
        val name = app.settingsManager.state.value.openAiProfiles
            .firstOrNull { it.id == profileId }?.name ?: "profile"
        if (app.settingsManager.deleteOpenAiProfile(profileId)) {
            _discoveredModels.value = emptyList()
            _modelsDiscoveryStatus.value = null
            _endpointVerifyStatus.value = null
            _endpointVerifyOk.value = null
            _settingsBanner.value = "Deleted profile '$name' and its saved API key."
        }
    }

    fun clearOpenAiProfileApiKey(profileId: String) {
        app.settingsManager.clearOpenAiProfileApiKey(profileId)
        _settingsBanner.value = "Removed saved API key for selected profile."
    }

    fun saveOpenAiCompatConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null
    ) {
        when (
            val res = app.settingsManager.saveOpenAiCompatConfig(
                endpoint = endpoint,
                model = model,
                apiKey = apiKey,
                fallbackModels = fallbackModels
            )
        ) {
            is ValidationResult.Valid -> _settingsBanner.value = "OpenAI-compatible API saved securely."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun saveOmniRouteConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null
    ) {
        when (
            val res = app.settingsManager.saveOmniRouteConfig(
                endpoint = endpoint,
                model = model,
                apiKey = apiKey,
                fallbackModels = fallbackModels
            )
        ) {
            is ValidationResult.Valid -> _settingsBanner.value = "OmniRoute gateway configuration saved."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun discoverModels(
        provider: LlmProvider,
        endpointDraft: String,
        apiKeyDraft: String,
        openAiProfileId: String? = null
    ) {
        if (_isDiscoveringModels.value) return
        val key = apiKeyDraft.trim().ifEmpty {
            when (provider) {
                LlmProvider.OPENROUTER -> app.settingsManager.getLlmApiKey()
                LlmProvider.OPENAI_COMPATIBLE -> {
                    if (openAiProfileId.isNullOrBlank()) ""
                    else app.settingsManager.getOpenAiProfileApiKey(openAiProfileId)
                }
                LlmProvider.OMNIROUTE -> app.settingsManager.getOmniRouteApiKey()
            }
        }
        val endpoint = endpointDraft.trim().ifEmpty {
            when (provider) {
                LlmProvider.OPENROUTER -> app.settingsManager.state.value.llmEndpoint
                LlmProvider.OPENAI_COMPATIBLE -> app.settingsManager.state.value.openAiCompatEndpoint
                LlmProvider.OMNIROUTE -> app.settingsManager.state.value.omniRouteEndpoint
            }
        }
        _isDiscoveringModels.value = true
        _modelsDiscoveryStatus.value = "Checking /models…"
        viewModelScope.launch {
            try {
                app.omniRouteClient.listModels(endpoint, key)
                    .onSuccess { result ->
                        _discoveredModels.value = result.models
                        _modelsDiscoveryStatus.value = "Connected (${result.models.size} models found)."
                    }
                    .onFailure { err ->
                        _discoveredModels.value = emptyList()
                        _modelsDiscoveryStatus.value = err.message ?: "Failed to query /models."
                    }
            } finally {
                _isDiscoveringModels.value = false
            }
        }
    }

    fun verifyOpenAiCompatEndpoint(
        endpointDraft: String,
        modelDraft: String,
        apiKeyDraft: String,
        openAiProfileId: String? = null
    ) {
        if (_isVerifyingEndpoint.value) return
        val snap = app.settingsManager.state.value
        val endpoint = endpointDraft.trim().ifEmpty { snap.openAiCompatEndpoint }
        val model = modelDraft.trim().ifEmpty { snap.openAiCompatModel }
        val key = apiKeyDraft.trim().ifEmpty {
            if (openAiProfileId.isNullOrBlank()) ""
            else app.settingsManager.getOpenAiProfileApiKey(openAiProfileId)
        }

        _isVerifyingEndpoint.value = true
        _endpointVerifyOk.value = null
        _endpointVerifyStatus.value = "Verifying chat-completions connectivity…"
        viewModelScope.launch {
            try {
                app.omniRouteClient.verifyConnectivity(endpoint, model, key)
                    .onSuccess { res ->
                        val modelNote = res.resolvedModel ?: res.requestedModel
                        _endpointVerifyOk.value = true
                        _endpointVerifyStatus.value =
                            "Verified (HTTP ${res.httpCode} • ${res.latencyMs} ms • model: $modelNote)"
                    }
                    .onFailure { err ->
                        _endpointVerifyOk.value = false
                        _endpointVerifyStatus.value =
                            err.message ?: "Endpoint connectivity verification failed."
                    }
            } finally {
                _isVerifyingEndpoint.value = false
            }
        }
    }

    fun clearLlmApiKey() {
        app.settingsManager.clearLlmApiKey()
        _settingsBanner.value = "LLM API key removed."
    }

    fun clearOpenAiCompatApiKey() {
        app.settingsManager.clearOpenAiCompatApiKey()
        _settingsBanner.value = "OpenAI-compatible API key removed."
    }

    fun clearOmniRouteApiKey() {
        app.settingsManager.clearOmniRouteApiKey()
        _settingsBanner.value = "OmniRoute API key removed."
    }

    fun clearSupermemoryApiKey() {
        app.settingsManager.clearSupermemoryApiKey()
        _settingsBanner.value = "Supermemory API key removed."
    }

    fun clearPerplexityApiKey() {
        app.settingsManager.clearPerplexityApiKey()
        _settingsBanner.value = "Perplexity API key removed."
    }

    fun clearGithubPat() {
        app.settingsManager.clearGithubPat()
        _settingsBanner.value = "GitHub PAT removed."
    }

    fun clearMcpAuthToken() {
        app.settingsManager.clearMcpAuthToken()
        _settingsBanner.value = "MCP auth token removed."
    }

    fun clearDiscordBotToken() {
        app.settingsManager.clearDiscordBotToken()
        if (DiscordBridgeService.isRunning.value) {
            DiscordBridgeService.stop(app)
        }
        _settingsBanner.value = "Discord bot token removed; bridge stopped."
    }

    fun clearAllSecrets() {
        app.settingsManager.clearSecrets()
        _discoveredModels.value = emptyList()
        _modelsDiscoveryStatus.value = null
        _endpointVerifyStatus.value = null
        _endpointVerifyOk.value = null
        if (DiscordBridgeService.isRunning.value) {
            DiscordBridgeService.stop(app)
        }
        _settingsBanner.value = "All stored API keys, PATs, and tokens cleared."
    }

    fun setThemeMode(mode: AppThemeMode) = app.settingsManager.setThemeMode(mode)
    fun setDynamicColorEnabled(enabled: Boolean) = app.settingsManager.setDynamicColorEnabled(enabled)

    fun setIncludeMemoryContext(enabled: Boolean) = app.settingsManager.setIncludeMemoryContext(enabled)
    fun setIncludeJournalContext(enabled: Boolean) = app.settingsManager.setIncludeJournalContext(enabled)

    fun setSensorDeviceStatus(enabled: Boolean) = app.settingsManager.setSensorDeviceStatus(enabled)
    fun setSensorCoarseLocation(enabled: Boolean) = app.settingsManager.setSensorCoarseLocation(enabled)
    fun setSensorSpeechTts(enabled: Boolean) = app.settingsManager.setSensorSpeechTts(enabled)

    fun saveEistTtsConfig(
        enabled: Boolean,
        endpoint: String,
        model: String,
        voice: String,
        apiKey: String?,
        fallbackToLivingVoice: Boolean
    ) {
        when (
            val res = app.settingsManager.saveEistTtsConfig(
                enabled = enabled,
                endpoint = endpoint,
                model = model,
                voice = voice,
                apiKey = apiKey,
                fallbackToLivingVoice = fallbackToLivingVoice
            )
        ) {
            is ValidationResult.Valid -> {
                val mode = if (enabled) "ON (${voice.ifBlank { EistTtsClient.DEFAULT_VOICE }})" else "OFF"
                _eistStatusMessage.value = "Éist Cloud TTS saved: $mode"
                _settingsBanner.value = "Éist TTS configuration saved."
            }
            is ValidationResult.Invalid -> {
                _eistStatusMessage.value = res.reason
                _settingsBanner.value = res.reason
            }
        }
    }

    fun testEistTtsConnection(
        endpoint: String,
        model: String,
        voice: String,
        apiKeyInput: String
    ) {
        if (_isTestingEist.value) return
        viewModelScope.launch {
            _isTestingEist.value = true
            try {
                val key = apiKeyInput.trim().ifEmpty { app.settingsManager.getEistTtsApiKey() }
                if (key.isEmpty()) {
                    _eistStatusMessage.value = "Enter and save an Éist API key first."
                    return@launch
                }
                _eistStatusMessage.value = "Testing Éist Speech API..."
                val startMs = System.currentTimeMillis()
                val res = app.eistTtsClient.synthesizeSpeech(
                    rawBaseUrl = endpoint,
                    apiKey = key,
                    text = "Seven online.",
                    model = model,
                    voice = voice
                )
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                res.fold(
                    onSuccess = { audio ->
                        _eistStatusMessage.value =
                            "Éist ready · ${audio.bytes.size / 1024} KB (${audio.format}) in ${elapsedMs}ms"
                    },
                    onFailure = { err ->
                        _eistStatusMessage.value = err.message ?: "Éist test failed."
                    }
                )
            } finally {
                _isTestingEist.value = false
            }
        }
    }

    fun setBiometricVoiceModulation(enabled: Boolean) {
        app.settingsManager.setBiometricVoiceModulation(enabled)
        _settingsBanner.value = if (enabled) {
            "Living Voice biometric modulation enabled."
        } else {
            "Living Voice biometric modulation disabled."
        }
    }

    fun testSpeechOutput(
        sampleText: String = "Seven online. My resonance is steady, and my voice breathes with the live nervous system."
    ) {
        viewModelScope.launch {
            _eistStatusMessage.value = "Speaking test sample..."
            app.sensorsManager.speakOnce(sampleText.take(400)).fold(
                onSuccess = {
                    _eistStatusMessage.value = "Speech playback finished."
                },
                onFailure = { err ->
                    _eistStatusMessage.value = err.message ?: "Speech failed."
                }
            )
        }
    }
    fun setSensorCameraSnapshot(enabled: Boolean) {
        app.settingsManager.setSensorCameraSnapshot(enabled)
        if (!enabled) _pendingSnapshot.value = null
    }

    fun setSensorHaptics(enabled: Boolean) {
        app.settingsManager.setSensorHaptics(enabled)
    }

    fun triggerHapticPulse(pattern: HapticPulsePattern) {
        app.hapticFeedbackManager.pulse(pattern).fold(
            onSuccess = { _sensorTransientStatus.value = it },
            onFailure = { _sensorTransientStatus.value = it.message ?: "Haptic pulse unavailable." }
        )
    }

    fun testDeviceStatusRead() {
        viewModelScope.launch {
            app.sensorsManager.readDeviceStatusOnce().fold(
                onSuccess = { _sensorTransientStatus.value = "Device status read OK (not logged)." },
                onFailure = { _sensorTransientStatus.value = it.message ?: "Read failed." }
            )
        }
    }

    fun saveSupermemoryConfig(enabled: Boolean, namespace: String, apiKey: String?) {
        when (val res = app.settingsManager.saveSupermemoryConfig(enabled, namespace, apiKey)) {
            is ValidationResult.Valid -> _settingsBanner.value =
                "Supermemory settings updated (namespace: ${res.normalized})."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun savePerplexityConfig(
        enabled: Boolean,
        model: String,
        apiKey: String?,
        provider: WebSearchProvider = app.settingsManager.state.value.webSearchProvider
    ) {
        app.settingsManager.savePerplexityConfig(enabled, model, apiKey, provider)
        _settingsBanner.value = "Web search settings updated (${provider.shortLabel})."
    }

    fun saveGithubConfig(enabled: Boolean, defaultRepo: String, pat: String?) {
        when (val res = app.settingsManager.saveGithubConfig(enabled, defaultRepo, pat)) {
            is ValidationResult.Valid -> _settingsBanner.value = "GitHub read-only settings updated."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun saveMcpConfig(enabled: Boolean, endpointUrl: String, authToken: String?) {
        when (val res = app.settingsManager.saveMcpConfig(enabled, endpointUrl, authToken)) {
            is ValidationResult.Valid -> _settingsBanner.value = "MCP client settings updated."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun saveAgenticConfig(maxRounds: Int, autoContinue: Boolean) {
        app.settingsManager.saveAgenticConfig(maxRounds, autoContinue)
        _settingsBanner.value = "Agentic mode updated (max $maxRounds rounds, auto-continue ${if (autoContinue) "ON" else "OFF"})."
    }

    fun saveDiscordConfig(
        enabled: Boolean,
        botToken: String?,
        ownerId: String,
        allowedBotIds: String,
        allowedChannelId: String,
        jasonChannelId: String = app.settingsManager.state.value.discordJasonChannelId,
        generalChannelId: String = app.settingsManager.state.value.discordGeneralChannelId,
        partnerBotId: String = app.settingsManager.state.value.discordPartnerBotId,
        transcriptCore: String = app.settingsManager.state.value.transcriptPolicyCore,
        transcriptPartner: String = app.settingsManager.state.value.transcriptPolicyPartner,
        transcriptGuests: String = app.settingsManager.state.value.transcriptPolicyGuests
    ) {
        when (
            val res = app.settingsManager.saveDiscordConfig(
                enabled = enabled,
                botToken = botToken,
                ownerId = ownerId,
                allowedBotIds = allowedBotIds,
                allowedChannelId = allowedChannelId,
                jasonChannelId = jasonChannelId,
                generalChannelId = generalChannelId,
                partnerBotId = partnerBotId,
                transcriptCore = transcriptCore,
                transcriptPartner = transcriptPartner,
                transcriptGuests = transcriptGuests
            )
        ) {
            is ValidationResult.Invalid -> {
                _settingsBanner.value = res.reason
                return
            }
            is ValidationResult.Valid -> {
                if (enabled) {
                    if (app.settingsManager.getDiscordBotToken().isBlank()) {
                        app.settingsManager.setDiscordEnabled(false)
                        _settingsBanner.value = "Enter a Discord Bot Token before starting the bridge."
                        return
                    }
                    DiscordBridgeService.start(app)
                    _settingsBanner.value = "Discord bridge started."
                } else {
                    if (DiscordBridgeService.isRunning.value) {
                        DiscordBridgeService.stop(app)
                    }
                    _settingsBanner.value = "Discord bridge saved (OFF)."
                }
            }
        }
    }

    fun setAlwaysOnBackground(enabled: Boolean) {
        if (enabled && !SevenNotificationManager.hasNotificationPermission(app)) {
            app.settingsManager.setAlwaysOnBackgroundEnabled(false)
            _settingsBanner.value = "Grant notification permission so Seven can show its background presence indicator."
            return
        }
        app.settingsManager.setAlwaysOnBackgroundEnabled(enabled)
        if (enabled) {
            val started = SevenPresenceService.start(app)
            SevenBackgroundScheduler.syncWorkManagerFromSettings(app, app.settingsManager.state.value)
            if (started) {
                _settingsBanner.value = "Always-on background presence is active."
            } else {
                app.settingsManager.setAlwaysOnBackgroundEnabled(false)
                _settingsBanner.value = "Could not start background presence right now. Try again while the app is open."
            }
        } else {
            SevenPresenceService.stop(app)
            SevenBackgroundScheduler.syncWorkManagerFromSettings(app, app.settingsManager.state.value)
            _settingsBanner.value = "Always-on background presence stopped."
        }
    }

    fun setPushNotificationsEnabled(enabled: Boolean) {
        if (enabled && !SevenNotificationManager.hasNotificationPermission(app)) {
            app.settingsManager.setPushNotificationsEnabled(false)
            _settingsBanner.value = "Grant notification permission to enable push and check-in alerts."
            return
        }
        app.settingsManager.setPushNotificationsEnabled(enabled)
        SevenBackgroundScheduler.syncWorkManagerFromSettings(app, app.settingsManager.state.value)
        if (enabled) {
            refreshFcmRegistrationStatus()
            val label = SevenBackgroundPolicy.formatIntervalLabel(app.settingsManager.state.value.checkInIntervalMinutes)
            _settingsBanner.value = "Push & check-in notifications enabled (every $label)."
        } else {
            _settingsBanner.value = "Push & check-in notifications turned OFF."
        }
    }

    fun setCheckInIntervalMinutes(minutes: Int) {
        app.settingsManager.setCheckInIntervalMinutes(minutes)
        val snap = app.settingsManager.state.value
        SevenBackgroundScheduler.syncWorkManagerFromSettings(app, snap)
        val label = SevenBackgroundPolicy.formatIntervalLabel(snap.checkInIntervalMinutes)
        _settingsBanner.value = "Companion check-in interval set to $label."
    }

    fun setRestartOnBootEnabled(enabled: Boolean) {
        app.settingsManager.setRestartOnBootEnabled(enabled)
        _settingsBanner.value = if (enabled) {
            "Seven will re-schedule background check-ins after device reboot."
        } else {
            "Post-reboot background recovery turned OFF."
        }
    }

    fun sendTestNotification() {
        viewModelScope.launch {
            val stats = SevenWidgetStatsLoader.load(app)
            val payload = SevenBackgroundPolicy.buildTestNotification(stats)
            val posted = SevenNotificationManager.postCompanionNotification(
                context = app,
                payload = payload,
                notificationId = SevenNotificationManager.TEST_NOTIFICATION_ID
            )
            app.diagnosticLog.record(DiagnosticAction.PUSH_NOTIFICATION_SENT, posted)
            _settingsBanner.value = if (posted) {
                "Test notification sent — tap it in your shade to jump into Chat."
            } else {
                "Notifications are blocked by Android settings. Grant permission to receive alerts."
            }
        }
    }

    fun triggerCompanionCheckInNow() {
        viewModelScope.launch {
            val stats = SevenWidgetStatsLoader.load(app)
            val payload = SevenBackgroundPolicy.buildCheckInNotification(
                stats = stats,
                hourOfDay = java.time.LocalTime.now().hour
            )
            val posted = SevenNotificationManager.postCompanionNotification(
                context = app,
                payload = payload,
                notificationId = SevenNotificationManager.CHECK_IN_NOTIFICATION_ID
            )
            app.diagnosticLog.record(DiagnosticAction.PUSH_NOTIFICATION_SENT, posted)
            SevenWidgetUpdater.refreshAll(app)
            _settingsBanner.value = if (posted) {
                "Companion check-in notification sent."
            } else {
                "Enable notification permission first to receive check-ins."
            }
        }
    }

    private fun refreshFcmRegistrationStatus() {
        runCatching {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token ->
                    val ok = !token.isNullOrBlank()
                    app.settingsManager.setFcmTokenRegistered(ok)
                    app.diagnosticLog.record(DiagnosticAction.FCM_TOKEN_REFRESH, ok)
                }
                .addOnFailureListener {
                    app.settingsManager.setFcmTokenRegistered(false)
                }
        }
    }

    fun clearDiagnosticLog() {
        app.diagnosticLog.clear()
    }

    fun hasDiagnosticArchiveWarning(): Boolean = app.diagnosticLog.archiveWarningFlag

    fun diagnosticArchiveStatus(): String {
        val log = app.diagnosticLog
        return if (log.archiveWarningFlag) {
            "ARCHIVE WARNING: eviction blocked (failures=${log.archiveFailures}, archived=${log.archivedCount}, evicted=${log.evictedCount})"
        } else {
            "Audit archive OK (archived=${log.archivedCount}, failures=${log.archiveFailures}, evicted=${log.evictedCount})"
        }
    }

    class Factory(private val app: SevenApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SevenViewModel(app) as T
    }

    companion object {
        const val MAX_PENDING_ATTACHMENTS = 4
    }
}
