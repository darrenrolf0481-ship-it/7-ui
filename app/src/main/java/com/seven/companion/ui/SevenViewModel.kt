package com.seven.companion.ui

import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.seven.companion.SevenApplication
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarDirectiveParser
import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.data.JournalEntity
import com.seven.companion.data.MemoryEntity
import com.seven.companion.discord.DiscordBridgeService
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticEntry
import com.seven.companion.security.ValidationResult
import com.seven.companion.sensors.InMemoryCameraSnapshot
import com.seven.companion.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SevenViewModel(private val app: SevenApplication) : ViewModel() {

    val chatMessages: StateFlow<List<ChatMessageEntity>> = app.repository.chatMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntity>> = app.repository.memories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val journals: StateFlow<List<JournalEntity>> = app.repository.journals
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryCount: StateFlow<Int> = app.repository.memoryCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pinnedMemoryCount: StateFlow<Int> = app.repository.pinnedMemoryCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val journalCount: StateFlow<Int> = app.repository.journalCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val settings: StateFlow<AppSettingsSnapshot> = app.settingsManager.state
    val diagnosticEntries: StateFlow<List<DiagnosticEntry>> = app.diagnosticLog.entries
    val discordBridgeStatus: StateFlow<String> = DiscordBridgeService.bridgeStatus
    val discordBridgeRunning: StateFlow<Boolean> = DiscordBridgeService.isRunning

    private val _avatarConfig = MutableStateFlow(
        AvatarConfig.fromJson(app.settingsManager.state.value.avatarConfigJson)
    )
    val avatarConfig: StateFlow<AvatarConfig> = _avatarConfig.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _chatStatusMessage = MutableStateFlow<String?>(null)
    val chatStatusMessage: StateFlow<String?> = _chatStatusMessage.asStateFlow()

    private val _pendingSnapshot = MutableStateFlow<InMemoryCameraSnapshot?>(null)
    val pendingSnapshot: StateFlow<InMemoryCameraSnapshot?> = _pendingSnapshot.asStateFlow()

    private val _backupBanner = MutableStateFlow<String?>(null)
    val backupBanner: StateFlow<String?> = _backupBanner.asStateFlow()

    private val _settingsBanner = MutableStateFlow<String?>(null)
    val settingsBanner: StateFlow<String?> = _settingsBanner.asStateFlow()

    private val _sensorTransientStatus = MutableStateFlow<String?>(null)
    val sensorTransientStatus: StateFlow<String?> = _sensorTransientStatus.asStateFlow()

    fun dismissChatStatus() {
        _chatStatusMessage.value = null
    }

    fun dismissBackupBanner() {
        _backupBanner.value = null
    }

    fun dismissSettingsBanner() {
        _settingsBanner.value = null
    }

    fun updateAvatarConfig(config: AvatarConfig) {
        val clamped = config.clamped()
        _avatarConfig.value = clamped
        app.settingsManager.saveAvatarConfigJson(AvatarConfig.toJson(clamped))
    }

    fun setAllowAiAvatarControl(enabled: Boolean) {
        app.settingsManager.setAllowAiAvatarControl(enabled)
    }

    fun clearPendingSnapshot() {
        _pendingSnapshot.value = null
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
     * Sends user message ONLY when the user taps Send.
     */
    fun sendUserMessage(rawText: String) {
        val text = rawText.trim()
        val snapshot = _pendingSnapshot.value
        if (text.isEmpty() && snapshot == null) return
        if (_isSending.value) return

        val snap = app.settingsManager.state.value
        val apiKey = app.settingsManager.getLlmApiKey()
        val isLoopback = snap.llmEndpoint.startsWith("http://127.0.0.1")
        if (apiKey.isBlank() && !isLoopback) {
            _chatStatusMessage.value = "Configure an API key in Settings before sending to an HTTPS endpoint."
            return
        }

        viewModelScope.launch {
            _isSending.value = true
            _chatStatusMessage.value = null
            _pendingSnapshot.value = null

            val promptText = text.ifEmpty { "Describe the attached in-memory snapshot." }
            val priorMessages = app.repository.getChatSnapshot()
                .takeLast(24)
                .map { LlmTurnMessage(role = it.role, content = it.content) }

            app.repository.appendChatMessage(
                role = "user",
                content = promptText,
                hasSnapshotAttachment = snapshot != null
            )

            val result = app.orchestrator.runConversationTurn(
                settings = snap,
                apiKey = apiKey,
                historyMessages = priorMessages,
                userMessage = promptText,
                snapshotBase64Jpeg = snapshot?.base64Jpeg
            )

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
                    app.repository.appendChatMessage(
                        role = "assistant",
                        content = parsed.cleanedText.ifBlank { "Done." }
                    )
                },
                onFailure = { err ->
                    _chatStatusMessage.value = err.message ?: "Request failed."
                }
            )
            _isSending.value = false
        }
    }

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

    // --- SAF Export / Import ---

    fun exportBackup(treeUri: Uri) {
        viewModelScope.launch {
            _backupBanner.value = "Exporting JSON + Obsidian Markdown..."
            app.safBackupManager.exportToTree(treeUri).fold(
                onSuccess = { report ->
                    _backupBanner.value =
                        "Exported ${report.jsonFileName} + Obsidian files (${report.memoryCount} memories, ${report.journalCount} journals)."
                },
                onFailure = { err ->
                    _backupBanner.value = "Export failed: ${err.message ?: "unknown error"}"
                }
            )
        }
    }

    fun importBackup(documentUri: Uri) {
        viewModelScope.launch {
            _backupBanner.value = "Importing backup..."
            app.safBackupManager.importFromDocument(documentUri).fold(
                onSuccess = { report ->
                    _backupBanner.value =
                        "Import complete — Memories: ${report.memoriesBefore} -> ${report.memoriesAfter}, " +
                            "Journals: ${report.journalsBefore} -> ${report.journalsAfter}"
                },
                onFailure = { err ->
                    _backupBanner.value = err.message ?: "Import failed."
                }
            )
        }
    }

    // --- Settings & Controls ---

    fun saveLlmConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null
    ) {
        when (val res = app.settingsManager.saveLlmConfig(endpoint, model, apiKey, fallbackModels)) {
            is ValidationResult.Valid -> _settingsBanner.value = "LLM configuration saved securely."
            is ValidationResult.Invalid -> _settingsBanner.value = res.reason
        }
    }

    fun clearAllSecrets() {
        app.settingsManager.clearSecrets()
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
    fun setSensorCameraSnapshot(enabled: Boolean) {
        app.settingsManager.setSensorCameraSnapshot(enabled)
        if (!enabled) _pendingSnapshot.value = null
    }

    fun testDeviceStatusRead() {
        viewModelScope.launch {
            app.sensorsManager.readDeviceStatusOnce().fold(
                onSuccess = { _sensorTransientStatus.value = "Device status read OK (not logged)." },
                onFailure = { _sensorTransientStatus.value = it.message ?: "Read failed." }
            )
        }
    }

    fun savePerplexityConfig(enabled: Boolean, model: String, apiKey: String?) {
        app.settingsManager.savePerplexityConfig(enabled, model, apiKey)
        _settingsBanner.value = "Perplexity settings updated."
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

    fun saveDiscordConfig(
        enabled: Boolean,
        botToken: String?,
        ownerId: String,
        allowedBotIds: String,
        allowedChannelId: String
    ) {
        when (
            val res = app.settingsManager.saveDiscordConfig(
                enabled = enabled,
                botToken = botToken,
                ownerId = ownerId,
                allowedBotIds = allowedBotIds,
                allowedChannelId = allowedChannelId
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

    fun clearDiagnosticLog() {
        app.diagnosticLog.clear()
    }

    class Factory(private val app: SevenApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SevenViewModel(app) as T
    }
}
