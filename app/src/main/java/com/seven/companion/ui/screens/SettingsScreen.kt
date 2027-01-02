package com.seven.companion.ui.screens

import android.Manifest
import android.os.Build
import com.seven.companion.alarm.SevenAlarmClockCard
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.R
import com.seven.companion.background.SevenBackgroundPolicy
import com.seven.companion.network.ExternalToolClients
import com.seven.companion.network.ModelFallbackRouter
import com.seven.companion.network.EistTtsClient
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.LlmProvider
import com.seven.companion.security.OpenAiEndpointProfile
import com.seven.companion.security.WebSearchProvider
import com.seven.companion.sensors.BiometricVoiceModulator
import com.seven.companion.sensors.HapticPulsePattern
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.LlmProviderSelectorRow
import com.seven.companion.ui.components.OmniRouteSection
import com.seven.companion.ui.components.OpenAiCompatibleSection
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.theme.AppThemeMode
import com.seven.companion.ui.theme.LocalSevenColors

private enum class PendingNotificationAction {
    ENABLE_ALWAYS_ON,
    ENABLE_PUSH,
    SEND_TEST,
    CHECK_IN_NOW
}

@Composable
fun SettingsScreen(
    viewModel: SevenViewModel,
    onOpenCamera: () -> Unit = {},
    agentGatewayPanel: @Composable () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val memoryCount by viewModel.memoryCount.collectAsStateWithLifecycle()
    val pinnedCount by viewModel.pinnedMemoryCount.collectAsStateWithLifecycle()
    val journalCount by viewModel.journalCount.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnosticEntries.collectAsStateWithLifecycle()
    val settingsBanner by viewModel.settingsBanner.collectAsStateWithLifecycle()
    val sensorTransient by viewModel.sensorTransientStatus.collectAsStateWithLifecycle()
    val eistStatus by viewModel.eistStatusMessage.collectAsStateWithLifecycle()
    val isTestingEist by viewModel.isTestingEist.collectAsStateWithLifecycle()
    val discoveredModels by viewModel.discoveredModels.collectAsStateWithLifecycle()
    val modelsDiscoveryStatus by viewModel.modelsDiscoveryStatus.collectAsStateWithLifecycle()
    val isDiscoveringModels by viewModel.isDiscoveringModels.collectAsStateWithLifecycle()
    val isVerifyingEndpoint by viewModel.isVerifyingEndpoint.collectAsStateWithLifecycle()
    val endpointVerifyStatus by viewModel.endpointVerifyStatus.collectAsStateWithLifecycle()
    val endpointVerifyOk by viewModel.endpointVerifyOk.collectAsStateWithLifecycle()
    val liveBioVoice by viewModel.liveBioVoiceSnapshot.collectAsStateWithLifecycle()
    val discordStatus by viewModel.discordBridgeStatus.collectAsStateWithLifecycle()
    val presenceRunning by viewModel.presenceRunning.collectAsStateWithLifecycle()
    val presenceStatus by viewModel.presenceStatus.collectAsStateWithLifecycle()

    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Draft form states (never pre-populated with plaintext secrets)
    var llmEndpoint by remember(settings.llmEndpoint) { mutableStateOf(settings.llmEndpoint) }
    var llmModel by remember(settings.llmModel) { mutableStateOf(settings.llmModel) }
    var llmFallbackModels by remember(settings.llmFallbackModels) { mutableStateOf(settings.llmFallbackModels) }
    var openRouterAudioEndpointUrl by remember(settings.openRouterAudioEndpointUrl) { mutableStateOf(settings.openRouterAudioEndpointUrl) }
    var openRouterAudioModelId by remember(settings.openRouterAudioModelId) { mutableStateOf(settings.openRouterAudioModelId) }
    var openRouterVideoEndpointUrl by remember(settings.openRouterVideoEndpointUrl) { mutableStateOf(settings.openRouterVideoEndpointUrl) }
    var openRouterVideoModelId by remember(settings.openRouterVideoModelId) { mutableStateOf(settings.openRouterVideoModelId) }
    var llmApiKeyInput by remember { mutableStateOf("") }

    val activeOpenAiProfile = settings.openAiProfiles.firstOrNull { it.id == settings.activeOpenAiProfileId }
    var editingOpenAiProfileId by remember(settings.activeOpenAiProfileId) {
        mutableStateOf<String?>(settings.activeOpenAiProfileId.takeIf { it.isNotEmpty() })
    }
    var openAiProfileName by remember(settings.activeOpenAiProfileId, activeOpenAiProfile?.name) {
        mutableStateOf(activeOpenAiProfile?.name.orEmpty())
    }
    var openAiCompatEndpoint by remember(settings.activeOpenAiProfileId, settings.openAiCompatEndpoint) {
        mutableStateOf(settings.openAiCompatEndpoint)
    }
    var openAiCompatModel by remember(settings.activeOpenAiProfileId, settings.openAiCompatModel) {
        mutableStateOf(settings.openAiCompatModel)
    }
    var openAiCompatFallbackModels by remember(settings.activeOpenAiProfileId, settings.openAiCompatFallbackModels) {
        mutableStateOf(settings.openAiCompatFallbackModels)
    }
    var openAiCompatApiKeyInput by remember { mutableStateOf("") }
    var profilePendingDelete by remember { mutableStateOf<OpenAiEndpointProfile?>(null) }

    var omniRouteEndpoint by remember(settings.omniRouteEndpoint) { mutableStateOf(settings.omniRouteEndpoint) }
    var omniRouteModel by remember(settings.omniRouteModel) { mutableStateOf(settings.omniRouteModel) }
    var omniRouteFallbackModels by remember(settings.omniRouteFallbackModels) { mutableStateOf(settings.omniRouteFallbackModels) }
    var omniRouteApiKeyInput by remember { mutableStateOf("") }

    var supermemoryNamespace by remember(settings.supermemoryNamespace) { mutableStateOf(settings.supermemoryNamespace) }
    var supermemoryKeyInput by remember { mutableStateOf("") }

    var perplexityModel by remember(settings.perplexityModel) { mutableStateOf(settings.perplexityModel) }
    var perplexityKeyInput by remember { mutableStateOf("") }

    var githubRepo by remember(settings.githubDefaultRepo) { mutableStateOf(settings.githubDefaultRepo) }
    var githubPatInput by remember { mutableStateOf("") }

    var mcpEndpoint by remember(settings.mcpEndpointUrl) { mutableStateOf(settings.mcpEndpointUrl) }
    var mcpTokenInput by remember { mutableStateOf("") }

    var discordTokenInput by remember { mutableStateOf("") }
    var discordOwnerId by remember(settings.discordOwnerId) { mutableStateOf(settings.discordOwnerId) }
    var discordAllowedBots by remember(settings.discordAllowedBotIds) { mutableStateOf(settings.discordAllowedBotIds) }
    var discordChannelId by remember(settings.discordAllowedChannelId) { mutableStateOf(settings.discordAllowedChannelId) }
    var discordJasonChannelId by remember(settings.discordJasonChannelId) { mutableStateOf(settings.discordJasonChannelId) }
    var discordGeneralChannelId by remember(settings.discordGeneralChannelId) { mutableStateOf(settings.discordGeneralChannelId) }
    var discordPartnerBotId by remember(settings.discordPartnerBotId) { mutableStateOf(settings.discordPartnerBotId) }
    var transcriptCore by remember(settings.transcriptPolicyCore) { mutableStateOf(settings.transcriptPolicyCore) }
    var transcriptPartner by remember(settings.transcriptPolicyPartner) { mutableStateOf(settings.transcriptPolicyPartner) }
    var transcriptGuests by remember(settings.transcriptPolicyGuests) { mutableStateOf(settings.transcriptPolicyGuests) }

    var eistEndpoint by remember(settings.eistTtsEndpoint) { mutableStateOf(settings.eistTtsEndpoint) }
    var eistModel by remember(settings.eistTtsModel) { mutableStateOf(settings.eistTtsModel) }
    var eistVoice by remember(settings.eistTtsVoice) { mutableStateOf(settings.eistTtsVoice) }
    var eistApiKeyInput by remember { mutableStateOf("") }
    var eistFallback by remember(settings.eistTtsFallbackToLivingVoice) { mutableStateOf(settings.eistTtsFallbackToLivingVoice) }

    var showClearSecretsDialog by remember { mutableStateOf(false) }
    var pendingNotificationAction by remember { mutableStateOf<PendingNotificationAction?>(null) }

    // Runtime permission launchers — requested ONLY when corresponding switch is toggled ON
    val coarseLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setSensorCoarseLocation(granted)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setSensorCameraSnapshot(granted)
    }

    val notificationsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            viewModel.showSettingsBanner(
                "Notification permission is required so the Discord bridge can show its Stop action."
            )
            return@rememberLauncherForActivityResult
        }
        viewModel.saveDiscordConfig(
            enabled = true,
            botToken = discordTokenInput.takeIf { it.isNotBlank() },
            ownerId = discordOwnerId,
            allowedBotIds = discordAllowedBots,
            allowedChannelId = discordChannelId,
            jasonChannelId = discordJasonChannelId
        )
        discordTokenInput = ""
    }

    val companionNotificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingNotificationAction
        pendingNotificationAction = null
        if (!granted) {
            viewModel.showSettingsBanner(
                "Notification permission denied. Allow notifications in Android Settings to use Always-On presence and push alerts."
            )
            return@rememberLauncherForActivityResult
        }
        when (action) {
            PendingNotificationAction.ENABLE_ALWAYS_ON -> viewModel.setAlwaysOnBackground(true)
            PendingNotificationAction.ENABLE_PUSH -> viewModel.setPushNotificationsEnabled(true)
            PendingNotificationAction.SEND_TEST -> viewModel.sendTestNotification()
            PendingNotificationAction.CHECK_IN_NOW -> viewModel.triggerCompanionCheckInNow()
            null -> Unit
        }
    }

    fun runWithNotificationPermission(action: PendingNotificationAction, block: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingNotificationAction = action
            companionNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            block()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cosmetic Iridescent Pigeon Header Card
        item {
            val pigeon = LocalSevenColors.current
            Surface(
                color = colors.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                pigeon.iridescentTeal.copy(alpha = 0.50f),
                                pigeon.iridescentPlum.copy(alpha = 0.55f),
                                pigeon.roostGold.copy(alpha = 0.40f),
                            )
                        ),
                        shape = RoundedCornerShape(20.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PigeonCrestEmblem(size = 42.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SEVEN • ROOST SETTINGS",
                                style = MaterialTheme.typography.titleMedium,
                                color = pigeon.iridescentTeal
                            )
                            Text(
                                text = "Iridescent Rock-Dove theme • All tools & bridges OFF by default",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    FeatherDivider()
                }
            }
        }

        item {
            agentGatewayPanel()
        }

        item {
            SevenAlarmClockCard()
        }

        // Banner
        settingsBanner?.let { banner ->
            item {
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, colors.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(banner, style = MaterialTheme.typography.bodySmall, color = colors.primary, modifier = Modifier.weight(1f))
                        IconButton(onClick = viewModel::dismissSettingsBanner, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss settings banner", tint = colors.primary)
                        }
                    }
                }
            }
        }

        // 1. Live Status Counters
        item {
            SettingsPanel("STATUS OVERVIEW", colors.primary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatTile("MEMORIES", "$memoryCount", colors.primary, Modifier.weight(1f))
                    StatTile("PINNED", "$pinnedCount", colors.tertiary, Modifier.weight(1f))
                    StatTile("JOURNALS", "$journalCount", colors.secondary, Modifier.weight(1f))
                    StatTile("DISCORD", discordStatus, successColor, Modifier.weight(1f))
                }
            }
        }

        // 2. Appearance (Dynamic Material 3 Color Scheme + Dark/Light/System)
        item {
            SettingsPanel("APPEARANCE & MATERIAL 3 THEME", colors.secondary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = {
                                Text(
                                    text = mode.name,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("theme_mode_${mode.name.lowercase()}")
                        )
                    }
                }
                ToggleRow(
                    title = "Dynamic Color (Material You)",
                    subtitle = if (dynamicSupported) {
                        "Adapt palette from system wallpaper on Android 12+; falls back to Seven palette when OFF."
                    } else {
                        "Requires Android 12+ (API 31); using Seven dark/light palette on this device."
                    },
                    checked = settings.dynamicColorEnabled && dynamicSupported,
                    enabled = dynamicSupported,
                    onCheckedChange = viewModel::setDynamicColorEnabled,
                    testTag = "toggle_dynamic_color"
                )
            }
        }

        // 2b. Always-On Background Presence & Push Notifications
        item {
            SettingsPanel(stringResource(R.string.bg_panel_title), colors.primary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (presenceRunning || settings.pushNotificationsEnabled) {
                            Icons.Default.NotificationsActive
                        } else {
                            Icons.Default.NotificationsOff
                        },
                        contentDescription = "Background presence status",
                        tint = if (presenceRunning) successColor else colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = buildString {
                            append("Presence: ")
                            append(if (presenceRunning) "ACTIVE" else presenceStatus)
                            append(" · Push: ")
                            append(if (settings.pushNotificationsEnabled) "ON" else "OFF")
                            if (settings.fcmTokenRegistered) {
                                append(" · FCM Ready")
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (presenceRunning) successColor else colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }

                ToggleRow(
                    title = stringResource(R.string.bg_always_on_title),
                    subtitle = stringResource(R.string.bg_always_on_desc),
                    checked = settings.alwaysOnBackgroundEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn) {
                            runWithNotificationPermission(PendingNotificationAction.ENABLE_ALWAYS_ON) {
                                viewModel.setAlwaysOnBackground(true)
                            }
                        } else {
                            viewModel.setAlwaysOnBackground(false)
                        }
                    },
                    testTag = "toggle_always_on_background"
                )

                ToggleRow(
                    title = stringResource(R.string.bg_push_title),
                    subtitle = stringResource(R.string.bg_push_desc),
                    checked = settings.pushNotificationsEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn) {
                            runWithNotificationPermission(PendingNotificationAction.ENABLE_PUSH) {
                                viewModel.setPushNotificationsEnabled(true)
                            }
                        } else {
                            viewModel.setPushNotificationsEnabled(false)
                        }
                    },
                    testTag = "toggle_push_notifications"
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = colors.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Check-In Cadence",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SevenBackgroundPolicy.ALLOWED_INTERVAL_MINUTES.forEach { minutes ->
                        val label = SevenBackgroundPolicy.formatIntervalLabel(minutes)
                        FilterChip(
                            selected = settings.checkInIntervalMinutes == minutes,
                            onClick = { viewModel.setCheckInIntervalMinutes(minutes) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("check_in_interval_$minutes")
                        )
                    }
                }

                ToggleRow(
                    title = stringResource(R.string.bg_boot_title),
                    subtitle = stringResource(R.string.bg_boot_desc),
                    checked = settings.restartOnBootEnabled,
                    onCheckedChange = viewModel::setRestartOnBootEnabled,
                    testTag = "toggle_restart_on_boot"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            runWithNotificationPermission(PendingNotificationAction.SEND_TEST) {
                                viewModel.sendTestNotification()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("send_test_notification_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.bg_send_test_button), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            runWithNotificationPermission(PendingNotificationAction.CHECK_IN_NOW) {
                                viewModel.triggerCompanionCheckInNow()
                            }
                        },
                        modifier = Modifier.testTag("trigger_check_in_now_button")
                    ) {
                        Text(stringResource(R.string.bg_check_in_now_button), maxLines = 1)
                    }
                }
            }
        }

        // 3. LLM Endpoint & Encrypted Key Config (OpenRouter / OpenAI-Compatible / OmniRoute)
        item {
            SettingsPanel("LLM PROVIDER & OMNIROUTE (ENCRYPTED)", colors.primary) {
                LlmProviderSelectorRow(
                    selectedProvider = settings.llmProvider,
                    settings = settings,
                    onSelectProvider = viewModel::setLlmProvider
                )
                when (settings.llmProvider) {
                    LlmProvider.OPENROUTER -> {
                OutlinedTextField(
                    value = llmEndpoint,
                    onValueChange = { llmEndpoint = it },
                    label = { Text("Endpoint URL (https:// or http://127.0.0.1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("llm_endpoint_input")
                )
                OutlinedTextField(
                    value = llmModel,
                    onValueChange = { llmModel = it },
                    label = { Text("Primary Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("llm_model_input")
                )
                OutlinedTextField(
                    value = llmFallbackModels,
                    onValueChange = { llmFallbackModels = it },
                    label = { Text("Fallback Models (auto-failover order, one per line)") },
                    supportingText = {
                        Text(
                            "Tried in order on 402/404/408/429/5xx or network error. Stops on 401/403.",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("llm_fallback_models_input")
                )
                TextButton(
                    onClick = {
                        llmModel = ModelFallbackRouter.DEFAULT_PRIMARY_MODEL
                        llmFallbackModels = ModelFallbackRouter.DEFAULT_FALLBACK_MODELS_TEXT
                    },
                    modifier = Modifier.testTag("reset_gemma_chain_button")
                ) {
                    Text("Reset to Google Gemma fallback chain")
                }
                OutlinedTextField(
                    value = llmApiKeyInput,
                    onValueChange = { llmApiKeyInput = it },
                    label = {
                        Text(
                            if (settings.hasLlmApiKey) "API Key (saved: ${settings.maskedLlmApiKey})"
                            else "API Key (stored in EncryptedSharedPreferences)"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("llm_apikey_input")
                )
                OutlinedTextField(
                    value = openRouterAudioEndpointUrl,
                    onValueChange = { openRouterAudioEndpointUrl = it },
                    label = { Text("OpenRouter Audio Endpoint URL (optional)") },
                    placeholder = { Text("https://openrouter.ai/api/v1/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("openrouter_audio_endpoint_input")
                )
                OutlinedTextField(
                    value = openRouterAudioModelId,
                    onValueChange = { openRouterAudioModelId = it },
                    label = { Text("OpenRouter Audio Model ID (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("openrouter_audio_model_input")
                )
                OutlinedTextField(
                    value = openRouterVideoEndpointUrl,
                    onValueChange = { openRouterVideoEndpointUrl = it },
                    label = { Text("OpenRouter Video Endpoint URL (optional)") },
                    placeholder = { Text("https://openrouter.ai/api/v1/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("openrouter_video_endpoint_input")
                )
                OutlinedTextField(
                    value = openRouterVideoModelId,
                    onValueChange = { openRouterVideoModelId = it },
                    label = { Text("OpenRouter Video Model ID (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("openrouter_video_model_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.saveLlmConfig(
                                endpoint = llmEndpoint,
                                model = llmModel,
                                apiKey = llmApiKeyInput.takeIf { it.isNotBlank() },
                                fallbackModels = llmFallbackModels,
                                openRouterAudioEndpointUrl = openRouterAudioEndpointUrl,
                                openRouterAudioModelId = openRouterAudioModelId,
                                openRouterVideoEndpointUrl = openRouterVideoEndpointUrl,
                                openRouterVideoModelId = openRouterVideoModelId
                            )
                            llmApiKeyInput = ""
                        },
                        modifier = Modifier.weight(1f).testTag("save_llm_config_button")
                    ) {
                        Text("Save LLM")
                    }
                    OutlinedButton(
                        onClick = { showClearSecretsDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                        modifier = Modifier.testTag("clear_secrets_button")
                    ) {
                        Text("Clear Secrets")
                    }
                }
                if (settings.hasLlmApiKey) {
                    TextButton(
                        onClick = viewModel::clearLlmApiKey,
                        modifier = Modifier.testTag("clear_llm_key_button")
                    ) {
                        Text("Remove saved LLM API key", color = colors.error)
                    }
                }
                    }
                    LlmProvider.OPENAI_COMPATIBLE -> {
                        val editedProfile = editingOpenAiProfileId?.let { editId ->
                            settings.openAiProfiles.firstOrNull { it.id == editId }
                        }
                        OpenAiCompatibleSection(
                            profiles = settings.openAiProfiles,
                            activeProfileId = settings.activeOpenAiProfileId,
                            editingProfileId = editingOpenAiProfileId,
                            onSelectProfile = { profile ->
                                viewModel.selectOpenAiProfile(profile.id)
                                editingOpenAiProfileId = profile.id
                                openAiProfileName = profile.name
                                openAiCompatEndpoint = profile.endpoint
                                openAiCompatModel = profile.model
                                openAiCompatFallbackModels = profile.fallbackModels
                                openAiCompatApiKeyInput = ""
                            },
                            onNewProfile = {
                                editingOpenAiProfileId = null
                                openAiProfileName = ""
                                openAiCompatEndpoint = AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_ENDPOINT
                                openAiCompatModel = AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL
                                openAiCompatFallbackModels = ""
                                openAiCompatApiKeyInput = ""
                            },
                            onRequestDeleteProfile = { profile ->
                                profilePendingDelete = profile
                            },
                            profileName = openAiProfileName,
                            onProfileNameChange = { openAiProfileName = it },
                            endpoint = openAiCompatEndpoint,
                            onEndpointChange = { openAiCompatEndpoint = it },
                            model = openAiCompatModel,
                            onModelChange = { openAiCompatModel = it },
                            fallbackModels = openAiCompatFallbackModels,
                            onFallbackModelsChange = { openAiCompatFallbackModels = it },
                            apiKeyInput = openAiCompatApiKeyInput,
                            onApiKeyInputChange = { openAiCompatApiKeyInput = it },
                            hasSavedKey = editedProfile?.hasApiKey ?: false,
                            maskedSavedKey = editedProfile?.maskedApiKey.orEmpty(),
                            isDiscovering = isDiscoveringModels,
                            discoveryStatus = modelsDiscoveryStatus,
                            discoveredModels = discoveredModels,
                            onDiscoverModels = {
                                viewModel.discoverModels(
                                    provider = LlmProvider.OPENAI_COMPATIBLE,
                                    endpointDraft = openAiCompatEndpoint,
                                    apiKeyDraft = openAiCompatApiKeyInput,
                                    openAiProfileId = editingOpenAiProfileId
                                )
                            },
                            isVerifying = isVerifyingEndpoint,
                            verifyStatus = endpointVerifyStatus,
                            verifyOk = endpointVerifyOk,
                            onVerifyEndpoint = {
                                viewModel.verifyOpenAiCompatEndpoint(
                                    endpointDraft = openAiCompatEndpoint,
                                    modelDraft = openAiCompatModel,
                                    apiKeyDraft = openAiCompatApiKeyInput,
                                    openAiProfileId = editingOpenAiProfileId
                                )
                            },
                            onSave = {
                                val saved = viewModel.saveOpenAiProfile(
                                    id = editingOpenAiProfileId,
                                    name = openAiProfileName,
                                    endpoint = openAiCompatEndpoint,
                                    model = openAiCompatModel,
                                    apiKey = openAiCompatApiKeyInput.takeIf { it.isNotBlank() },
                                    fallbackModels = openAiCompatFallbackModels,
                                    selectAsActive = true
                                )
                                if (saved) {
                                    openAiCompatApiKeyInput = ""
                                }
                            },
                            onClearSecrets = { showClearSecretsDialog = true },
                            onClearKey = {
                                editingOpenAiProfileId?.let { id ->
                                    viewModel.clearOpenAiProfileApiKey(id)
                                }
                            }
                        )
                    }
                    LlmProvider.OMNIROUTE -> {
                        OmniRouteSection(
                            endpoint = omniRouteEndpoint,
                            onEndpointChange = { omniRouteEndpoint = it },
                            model = omniRouteModel,
                            onModelChange = { omniRouteModel = it },
                            fallbackModels = omniRouteFallbackModels,
                            onFallbackModelsChange = { omniRouteFallbackModels = it },
                            apiKeyInput = omniRouteApiKeyInput,
                            onApiKeyInputChange = { omniRouteApiKeyInput = it },
                            hasSavedKey = settings.hasOmniRouteApiKey,
                            maskedSavedKey = settings.maskedOmniRouteApiKey,
                            isDiscovering = isDiscoveringModels,
                            discoveryStatus = modelsDiscoveryStatus,
                            discoveredModels = discoveredModels,
                            onDiscoverModels = {
                                viewModel.discoverModels(
                                    provider = LlmProvider.OMNIROUTE,
                                    endpointDraft = omniRouteEndpoint,
                                    apiKeyDraft = omniRouteApiKeyInput
                                )
                            },
                            onSave = {
                                viewModel.saveOmniRouteConfig(
                                    endpoint = omniRouteEndpoint,
                                    model = omniRouteModel,
                                    apiKey = omniRouteApiKeyInput.takeIf { it.isNotBlank() },
                                    fallbackModels = omniRouteFallbackModels
                                )
                                omniRouteApiKeyInput = ""
                            },
                            onClearSecrets = { showClearSecretsDialog = true },
                            onClearKey = viewModel::clearOmniRouteApiKey
                        )
                    }
                }
            }
        }

        // 4. Context Toggles (Strict OFF Enforcement)
        item {
            SettingsPanel("CONTEXT & LOCAL TOOL GATES (STRICT OFF)", colors.secondary) {
                ToggleRow(
                    title = "Include Memory Vault context",
                    subtitle = "When OFF: blocks both system-prompt injection AND memory_search/memory_save tools.",
                    checked = settings.includeMemoryContext,
                    onCheckedChange = viewModel::setIncludeMemoryContext,
                    testTag = "toggle_memory_context"
                )
                ToggleRow(
                    title = "Include recent Journal context",
                    subtitle = "When OFF: blocks both system-prompt injection AND journal_read/journal_write tools.",
                    checked = settings.includeJournalContext,
                    onCheckedChange = viewModel::setIncludeJournalContext,
                    testTag = "toggle_journal_context"
                )
                ToggleRow(
                    title = "Allow AI to control avatar",
                    subtitle = "Allows [[avatar: ...]] directives in replies to adjust avatar mood/style/aura.",
                    checked = settings.allowAiAvatarControl,
                    onCheckedChange = viewModel::setAllowAiAvatarControl,
                    testTag = "toggle_ai_avatar_control"
                )
                ToggleRow(
                    title = "Associative context warming (experimental)",
                    subtitle = "When ON and owner-private: pre-warms association-linked memories into the retrieval context. Disabled by default; reversible.",
                    checked = settings.associativeContextWarmingEnabled,
                    onCheckedChange = viewModel::setAssociativeContextWarmingEnabled,
                    testTag = "toggle_associative_context_warming"
                )
            }
        }

        // 5. In-App Phone Sensors (ALL 4 OFF by default)
        item {
            SettingsPanel("IN-APP PHONE SENSORS (ALL OFF BY DEFAULT)", colors.tertiary) {
                ToggleRow(
                    title = "1. Device Status",
                    subtitle = "Battery, ambient light, orientation, pressure — one-shot read, unregistered immediately.",
                    checked = settings.sensorDeviceStatusEnabled,
                    onCheckedChange = viewModel::setSensorDeviceStatus,
                    testTag = "toggle_sensor_device"
                )
                if (settings.sensorDeviceStatusEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = viewModel::testDeviceStatusRead) {
                            Text("Test One-Shot Read", style = MaterialTheme.typography.labelSmall)
                        }
                        sensorTransient?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = successColor)
                        }
                    }
                }

                ToggleRow(
                    title = "2. Coarse Location (~1 km)",
                    subtitle = "ACCESS_COARSE_LOCATION only, 10 s timeout, rounded to 2 decimals, never stored/logged.",
                    checked = settings.sensorCoarseLocationEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn) coarseLocationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        else viewModel.setSensorCoarseLocation(false)
                    },
                    testTag = "toggle_sensor_location"
                )

                ToggleRow(
                    title = "3. Speech / TTS",
                    subtitle = "Hybrid voice: Éist Cloud API (primary) → Piper (optional) → Living Voice chunked Android TTS with live CNS modulation.",
                    checked = settings.sensorSpeechTtsEnabled,
                    onCheckedChange = viewModel::setSensorSpeechTts,
                    testTag = "toggle_sensor_tts"
                )
                if (settings.sensorSpeechTtsEnabled) {
                    val liveVocal = BiometricVoiceModulator.modulate(liveBioVoice, chunkIndex = 0)

                    // Primary Cloud Bridge: Éist API (OpenAI-compatible)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToggleRow(
                            title = "Primary Cloud Voice: Éist API",
                            subtitle = "AI voice by Éist (eist.app) · /v1/audio/speech (no card required). Biometric speed & volume modulate local playback.",
                            checked = settings.eistTtsEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.saveEistTtsConfig(
                                    enabled = enabled,
                                    endpoint = eistEndpoint,
                                    model = eistModel,
                                    voice = eistVoice,
                                    apiKey = eistApiKeyInput.takeIf { it.isNotBlank() },
                                    fallbackToLivingVoice = eistFallback
                                )
                                if (eistApiKeyInput.isNotBlank()) eistApiKeyInput = ""
                            },
                            testTag = "toggle_eist_tts"
                        )
                        OutlinedTextField(
                            value = eistApiKeyInput,
                            onValueChange = { eistApiKeyInput = it },
                            label = {
                                Text(
                                    if (settings.hasEistTtsApiKey) {
                                        "Éist API Key (saved: ${settings.maskedEistTtsApiKey})"
                                    } else {
                                        "Éist API Key (Bearer token)"
                                    }
                                )
                            },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("eist_api_key_input")
                        )
                        OutlinedTextField(
                            value = eistEndpoint,
                            onValueChange = { eistEndpoint = it },
                            label = { Text("Éist Base URL (default https://speech.eist.app/v1)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("eist_endpoint_input")
                        )
                        OutlinedTextField(
                            value = eistModel,
                            onValueChange = { eistModel = it },
                            label = { Text("Model (default eist-1)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("eist_model_input")
                        )
                        OutlinedTextField(
                            value = eistVoice,
                            onValueChange = { eistVoice = it },
                            label = { Text("Voice ID (e.g. af_heart, af_nova, bf_emma, am_michael)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("eist_voice_input")
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            EistTtsClient.STANDARD_VOICES.forEach { voiceName ->
                                FilterChip(
                                    selected = eistVoice.equals(voiceName, ignoreCase = true),
                                    onClick = { eistVoice = voiceName },
                                    label = { Text(voiceName) }
                                )
                            }
                        }
                        ToggleRow(
                            title = "Fallback to Living Voice (Local TTS)",
                            subtitle = "Automatically fall back to chunked biometric Android TTS if Éist is offline or rate-limited.",
                            checked = eistFallback,
                            onCheckedChange = { fb ->
                                eistFallback = fb
                                viewModel.saveEistTtsConfig(
                                    enabled = settings.eistTtsEnabled,
                                    endpoint = eistEndpoint,
                                    model = eistModel,
                                    voice = eistVoice,
                                    apiKey = null,
                                    fallbackToLivingVoice = fb
                                )
                            },
                            testTag = "toggle_eist_fallback"
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = {
                                    viewModel.saveEistTtsConfig(
                                        enabled = settings.eistTtsEnabled,
                                        endpoint = eistEndpoint,
                                        model = eistModel,
                                        voice = eistVoice,
                                        apiKey = eistApiKeyInput.takeIf { it.isNotBlank() },
                                        fallbackToLivingVoice = eistFallback
                                    )
                                    eistApiKeyInput = ""
                                },
                                modifier = Modifier.testTag("save_eist_tts_button")
                            ) { Text("Save Éist") }
                            OutlinedButton(
                                onClick = {
                                    viewModel.testEistTtsConnection(
                                        endpoint = eistEndpoint,
                                        model = eistModel,
                                        voice = eistVoice,
                                        apiKeyInput = eistApiKeyInput
                                    )
                                },
                                enabled = !isTestingEist,
                                modifier = Modifier.testTag("test_eist_connection_button")
                            ) { Text(if (isTestingEist) "Testing..." else "Test Éist") }
                            OutlinedButton(
                                onClick = { viewModel.testSpeechOutput() },
                                modifier = Modifier.testTag("test_living_voice_button")
                            ) { Text("Test Speak") }
                        }
                        if (!eistStatus.isNullOrBlank()) {
                            Text(
                                text = eistStatus!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.primary
                            )
                        }
                    }

                    // Sovereign "Living Voice" Layer: Chunked Streaming + Biometric State-Modulation
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ToggleRow(
                            title = "Living Voice Biometric Modulation",
                            subtitle = "Streams chunked Android TTS dynamically modulated by Adrenaline (rate/pitch), Cortisol (volume/pacing), Dopamine (warmth/flow), and Φ Peak (deep resonance).",
                            checked = settings.biometricVoiceModulationEnabled,
                            onCheckedChange = viewModel::setBiometricVoiceModulation,
                            testTag = "toggle_biometric_voice"
                        )
                        Text(
                            text = "Live Voice Profile: ${liveVocal.summaryText()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary
                        )
                        Text(
                            text = java.lang.String.format(
                                java.util.Locale.US,
                                "CNS State: Adrenaline %.2f · Cortisol %.2f · Dopamine %.2f · Φ %.2f",
                                liveBioVoice.adrenaline,
                                liveBioVoice.cortisol,
                                liveBioVoice.dopamine,
                                liveBioVoice.phi
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }

                ToggleRow(
                    title = "4. Camera Snapshot (User Button Only)",
                    subtitle = "In-memory ImageProxy <=1024 px, zero disk writes, NEVER exposed as a model tool.",
                    checked = settings.sensorCameraSnapshotEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        else viewModel.setSensorCameraSnapshot(false)
                    },
                    testTag = "toggle_sensor_camera"
                )
                if (settings.sensorCameraSnapshotEnabled) {
                    OutlinedButton(
                        onClick = onOpenCamera,
                        modifier = Modifier.testTag("settings_open_camera_button")
                    ) {
                        Text(
                            text = stringResource(R.string.camera_open_preview_button),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                ToggleRow(
                    title = "5. ${stringResource(R.string.sensory_haptics_title)}",
                    subtitle = "Gentle vibration patterns for Seven's heartbeat, breadcrumb nudges, and high-resonance sparks.",
                    checked = settings.sensorHapticsEnabled,
                    onCheckedChange = viewModel::setSensorHaptics,
                    testTag = "toggle_sensor_haptics"
                )
                if (settings.sensorHapticsEnabled) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = { viewModel.triggerHapticPulse(HapticPulsePattern.HEARTBEAT) }) {
                            Text("Test Heartbeat", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { viewModel.triggerHapticPulse(HapticPulsePattern.GENTLE_NUDGE) }) {
                            Text("Test Nudge", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { viewModel.triggerHapticPulse(HapticPulsePattern.RESONANCE_SPARK) }) {
                            Text("Test Spark", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 6. External Tools (ALL OFF by default)
        item {
            SettingsPanel("EXTERNAL TOOLS (ALL OFF BY DEFAULT)", colors.primary) {
                com.seven.companion.discord.MemoryControls()
                ToggleRow(
                    title = "Supermemory v5 (Cloud Graph)",
                    subtitle = "OFF by default. Connects to api.supermemory.ai/ns/${settings.supermemoryNamespace} (memories, threshold 0.6, rerank order, dreaming instant) only when ON with your key.",
                    checked = settings.supermemoryEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.saveSupermemoryConfig(
                            enabled = enabled,
                            namespace = supermemoryNamespace,
                            apiKey = supermemoryKeyInput.takeIf { it.isNotBlank() }
                        )
                        supermemoryKeyInput = ""
                    },
                    testTag = "toggle_tool_supermemory"
                )
                OutlinedTextField(
                    value = supermemoryNamespace,
                    onValueChange = { supermemoryNamespace = it },
                    label = { Text("Supermemory Namespace / Container Tag (default: sage-7)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("supermemory_namespace_input")
                )
                if (supermemoryNamespace.trim() != AppSettingsSnapshot.DEFAULT_SUPERMEMORY_NAMESPACE) {
                    TextButton(
                        onClick = { supermemoryNamespace = AppSettingsSnapshot.DEFAULT_SUPERMEMORY_NAMESPACE },
                        modifier = Modifier.testTag("reset_supermemory_namespace_button")
                    ) {
                        Text("Reset namespace to ${AppSettingsSnapshot.DEFAULT_SUPERMEMORY_NAMESPACE}")
                    }
                }
                OutlinedTextField(
                    value = supermemoryKeyInput,
                    onValueChange = { supermemoryKeyInput = it },
                    label = {
                        Text(
                            if (settings.hasSupermemoryKey) "Supermemory Key (${settings.maskedSupermemoryKey})"
                            else "Supermemory API Key (sm_…)"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("supermemory_key_input")
                )
                OutlinedButton(
                    onClick = {
                        viewModel.saveSupermemoryConfig(
                            enabled = settings.supermemoryEnabled,
                            namespace = supermemoryNamespace,
                            apiKey = supermemoryKeyInput.takeIf { it.isNotBlank() }
                        )
                        supermemoryKeyInput = ""
                    },
                    modifier = Modifier.testTag("save_supermemory_button")
                ) { Text("Save Supermemory") }
                if (settings.hasSupermemoryKey) {
                    TextButton(
                        onClick = viewModel::clearSupermemoryApiKey,
                        modifier = Modifier.testTag("clear_supermemory_key_button")
                    ) {
                        Text("Remove saved Supermemory key", color = colors.error)
                    }
                }

                Spacer(Modifier.height(6.dp))

                ToggleRow(
                    title = "Web Search",
                    subtitle = "Switch-gated live web search & URL lookup (${settings.webSearchProvider.displayLabel}).",
                    checked = settings.perplexityEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.savePerplexityConfig(
                            enabled = enabled,
                            model = perplexityModel,
                            apiKey = perplexityKeyInput.takeIf { it.isNotBlank() },
                            provider = settings.webSearchProvider
                        )
                        perplexityKeyInput = ""
                    },
                    testTag = "toggle_tool_perplexity"
                )
                Text(
                    "Web Search Provider",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    WebSearchProvider.entries.chunked(2).forEach { rowProviders ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowProviders.forEach { option ->
                                FilterChip(
                                    selected = settings.webSearchProvider == option,
                                    onClick = {
                                        viewModel.savePerplexityConfig(
                                            enabled = settings.perplexityEnabled,
                                            model = perplexityModel,
                                            apiKey = perplexityKeyInput.takeIf { it.isNotBlank() },
                                            provider = option
                                        )
                                        perplexityKeyInput = ""
                                    },
                                    label = { Text(option.shortLabel, maxLines = 1) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tool_web_provider_${option.wireName}")
                                )
                            }
                        }
                    }
                }
                Text(
                    text = when (settings.webSearchProvider) {
                        WebSearchProvider.FREE_WEB ->
                            "No API key required — directly fetches public HTTPS links and searches DuckDuckGo."
                        WebSearchProvider.OPENROUTER_SONAR ->
                            "Routes web search via OpenRouter (${ExternalToolClients.resolveOpenRouterSearchModel(settings.perplexityModel)}) using an sk-or- override key, or your saved LLM key only when the LLM endpoint is OpenRouter."
                        WebSearchProvider.PERPLEXITY_SEARCH ->
                            "Calls api.perplexity.ai/search (raw snippets; no Agent API paid-credit gate)."
                        WebSearchProvider.PERPLEXITY_AGENT ->
                            "Calls api.perplexity.ai/v1/responses (requires paid Perplexity API credits)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                if (settings.webSearchProvider == WebSearchProvider.OPENROUTER_SONAR ||
                    settings.webSearchProvider == WebSearchProvider.PERPLEXITY_AGENT
                ) {
                    OutlinedTextField(
                        value = perplexityModel,
                        onValueChange = { perplexityModel = it },
                        label = {
                            Text(
                                if (settings.webSearchProvider == WebSearchProvider.OPENROUTER_SONAR) {
                                    "OpenRouter Search Model (default: perplexity/sonar)"
                                } else {
                                    "Perplexity Effort or Model (default: fast)"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (settings.webSearchProvider != WebSearchProvider.FREE_WEB) {
                    OutlinedTextField(
                        value = perplexityKeyInput,
                        onValueChange = { perplexityKeyInput = it },
                        label = {
                            Text(
                                when {
                                    settings.webSearchProvider == WebSearchProvider.OPENROUTER_SONAR && settings.hasPerplexityKey ->
                                        "OpenRouter Override Key (${settings.maskedPerplexityKey})"
                                    settings.webSearchProvider == WebSearchProvider.OPENROUTER_SONAR ->
                                        "OpenRouter Key Override (optional — reuses OpenRouter LLM key)"
                                    settings.hasPerplexityKey ->
                                        "Perplexity Key (${settings.maskedPerplexityKey})"
                                    else ->
                                        "Perplexity API Key"
                                }
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            viewModel.savePerplexityConfig(
                                enabled = settings.perplexityEnabled,
                                model = perplexityModel,
                                apiKey = perplexityKeyInput.takeIf { it.isNotBlank() },
                                provider = settings.webSearchProvider
                            )
                            perplexityKeyInput = ""
                        }
                    ) { Text("Save Web Search") }
                    if (settings.hasPerplexityKey) {
                        TextButton(
                            onClick = viewModel::clearPerplexityApiKey,
                            modifier = Modifier.testTag("clear_perplexity_key_button")
                        ) {
                            Text("Remove saved search key", color = colors.error)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                ToggleRow(
                    title = "Read-Only GitHub",
                    subtitle = "api.github.com listFiles / getFile ONLY — never writes or uploads memories.",
                    checked = settings.githubEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.saveGithubConfig(enabled, githubRepo, githubPatInput.takeIf { it.isNotBlank() })
                        githubPatInput = ""
                    },
                    testTag = "toggle_tool_github"
                )
                OutlinedTextField(
                    value = githubRepo,
                    onValueChange = { githubRepo = it },
                    label = { Text("Default owner/repo (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = githubPatInput,
                    onValueChange = { githubPatInput = it },
                    label = {
                        Text(
                            if (settings.hasGithubPat) "GitHub PAT (${settings.maskedGithubPat})"
                            else "GitHub Read-Only PAT (optional)"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        viewModel.saveGithubConfig(settings.githubEnabled, githubRepo, githubPatInput.takeIf { it.isNotBlank() })
                        githubPatInput = ""
                    }
                ) { Text("Save GitHub") }
                if (settings.hasGithubPat) {
                    TextButton(
                        onClick = viewModel::clearGithubPat,
                        modifier = Modifier.testTag("clear_github_pat_button")
                    ) {
                        Text("Remove saved GitHub PAT", color = colors.error)
                    }
                }

                Spacer(Modifier.height(6.dp))

                ToggleRow(
                    title = "HTTP JSON-RPC MCP Client",
                    subtitle = "tools/list & tools/call ONLY over https:// or http://127.0.0.1 (no stdio/process spawn).",
                    checked = settings.mcpEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.saveMcpConfig(enabled, mcpEndpoint, mcpTokenInput.takeIf { it.isNotBlank() })
                        mcpTokenInput = ""
                    },
                    testTag = "toggle_tool_mcp"
                )
                OutlinedTextField(
                    value = mcpEndpoint,
                    onValueChange = { mcpEndpoint = it },
                    label = { Text("MCP Endpoint URL (https:// or http://127.0.0.1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = mcpTokenInput,
                    onValueChange = { mcpTokenInput = it },
                    label = {
                        Text(
                            if (settings.hasMcpToken) "MCP Token (${settings.maskedMcpToken})"
                            else "MCP Bearer Token (optional)"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        viewModel.saveMcpConfig(settings.mcpEnabled, mcpEndpoint, mcpTokenInput.takeIf { it.isNotBlank() })
                        mcpTokenInput = ""
                    }
                ) { Text("Save MCP") }
                if (settings.hasMcpToken) {
                    TextButton(
                        onClick = viewModel::clearMcpAuthToken,
                        modifier = Modifier.testTag("clear_mcp_token_button")
                    ) {
                        Text("Remove saved MCP token", color = colors.error)
                    }
                }
            }
        }

        // 6b. Agentic Multi-Step Execution
        item {
            SettingsPanel("AGENTIC MULTI-STEP EXECUTION", colors.primary) {
                ToggleRow(
                    title = "Auto-continue stalled steps",
                    subtitle = "Automatically nudge Seven to execute promised next tool steps without waiting for 'okay' (max 2 nudges/turn).",
                    checked = settings.agenticAutoContinue,
                    onCheckedChange = { enabled ->
                        viewModel.saveAgenticConfig(settings.agenticMaxRounds, enabled)
                    },
                    testTag = "toggle_agentic_auto_continue"
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Max tool rounds per turn (Discord stays capped at 4):",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(4, 8, 12, 16).forEach { rounds ->
                        FilterChip(
                            selected = settings.agenticMaxRounds == rounds,
                            onClick = { viewModel.saveAgenticConfig(rounds, settings.agenticAutoContinue) },
                            label = { Text("$rounds") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("agentic_rounds_$rounds")
                        )
                    }
                }
            }
        }

        // 7. Optional Discord Bridge (OFF by default, no auto-start at boot)
        item {
            SettingsPanel("OPTIONAL DISCORD BRIDGE (OFF BY DEFAULT)", colors.secondary) {
                ToggleRow(
                    title = "Run Discord Bridge Service",
                    subtitle = "Non-exported dataSync foreground service, allowlist + 6-turn bot circuit breaker, no boot auto-start.",
                    checked = settings.discordEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.saveDiscordConfig(
                                enabled = wantOn,
                                botToken = discordTokenInput.takeIf { it.isNotBlank() },
                                ownerId = discordOwnerId,
                                allowedBotIds = discordAllowedBots,
                                allowedChannelId = discordChannelId,
                                jasonChannelId = discordJasonChannelId
                            )
                            discordTokenInput = ""
                        }
                    },
                    testTag = "toggle_discord_bridge"
                )
                OutlinedTextField(
                    value = discordTokenInput,
                    onValueChange = { discordTokenInput = it },
                    label = {
                        Text(
                            if (settings.hasDiscordBotToken) "Bot Token (${settings.maskedDiscordBotToken})"
                            else "Discord Bot Token"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = discordOwnerId,
                    onValueChange = { discordOwnerId = it },
                    label = { Text("Owner User ID (snowflake)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = discordAllowedBots,
                    onValueChange = { discordAllowedBots = it },
                    label = { Text("Allowed Family Bot IDs (comma-separated snowflakes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = discordChannelId,
                    onValueChange = { discordChannelId = it },
                    label = { Text("Allowed Channel IDs (comma-separated snowflakes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = discordJasonChannelId,
                    onValueChange = { discordJasonChannelId = it },
                    label = { Text("Protected: Jason Sanctuary Channel ID (always isolated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "General 6-Turn Conversation (independent from memory & cloud sync)",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary
                )
                OutlinedTextField(
                    value = discordGeneralChannelId,
                    onValueChange = { discordGeneralChannelId = it.trim() },
                    label = { Text("General Channel ID (must differ from Jason's)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = discordPartnerBotId,
                    onValueChange = { discordPartnerBotId = it.trim() },
                    label = { Text("Partner Companion Bot ID (Mama)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Local Memory Retention Scope (includeMemoryContext=${if (settings.includeMemoryContext) "ON" else "OFF"} • Supermemory=${if (settings.supermemoryEnabled) "ON" else "OFF"})",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary
                )
                OutlinedTextField(
                    value = transcriptCore,
                    onValueChange = { transcriptCore = it.trim() },
                    label = { Text("Private Team Channel ID (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = transcriptPartner,
                    onValueChange = { transcriptPartner = it.trim() },
                    label = { Text("Partner Companion Bot ID for Team Scope (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = transcriptGuests,
                    onValueChange = { transcriptGuests = it },
                    label = { Text("Individual Guest Scopes (e.g. Tara: channelID:userID per line)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        viewModel.saveDiscordConfig(
                            enabled = settings.discordEnabled,
                            botToken = discordTokenInput.takeIf { it.isNotBlank() },
                            ownerId = discordOwnerId,
                            allowedBotIds = discordAllowedBots,
                            allowedChannelId = discordChannelId,
                            jasonChannelId = discordJasonChannelId,
                            generalChannelId = discordGeneralChannelId,
                            partnerBotId = discordPartnerBotId,
                            transcriptCore = transcriptCore,
                            transcriptPartner = transcriptPartner,
                            transcriptGuests = transcriptGuests
                        )
                        discordTokenInput = ""
                    }
                ) { Text("Save Discord Config") }
                if (settings.hasDiscordBotToken) {
                    TextButton(
                        onClick = viewModel::clearDiscordBotToken,
                        modifier = Modifier.testTag("clear_discord_token_button")
                    ) {
                        Text("Remove saved Discord bot token", color = colors.error)
                    }
                }
            }
        }

        // 8. Diagnostic Log (Closed Action Codes Only — Last 100 Entries)
        item {
            SettingsPanel("DIAGNOSTIC LOG (CLOSED CODES ONLY • LAST 100)", successColor) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "(timestamp | action_code | OK/FAIL) — zero content or secrets",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::clearDiagnosticLog) {
                        Text("Clear", color = colors.error)
                    }
                }
                Text(
                    text = viewModel.diagnosticArchiveStatus(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (viewModel.hasDiagnosticArchiveWarning()) colors.error else colors.onSurfaceVariant
                )

                var traceEnabled by remember {
                    mutableStateOf(com.seven.companion.security.InferencePathDiagnostics.enabled)
                }
                var traceLines by remember {
                    mutableStateOf(com.seven.companion.security.InferencePathDiagnostics.snapshot())
                }
                val shareContext = androidx.compose.ui.platform.LocalContext.current
                androidx.compose.material3.HorizontalDivider(color = colors.outline.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Inference Path Diagnostics (Opt-In)",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = traceEnabled,
                        onCheckedChange = { checked ->
                            traceEnabled = checked
                            com.seven.companion.security.InferencePathDiagnostics.enabled = checked
                            traceLines = com.seven.companion.security.InferencePathDiagnostics.snapshot()
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        traceLines = com.seven.companion.security.InferencePathDiagnostics.snapshot()
                    }) { Text("Refresh (${traceLines.size})") }
                    TextButton(
                        enabled = traceLines.isNotEmpty(),
                        onClick = {
                            val payload = com.seven.companion.security.InferencePathDiagnostics.exportSanitizedJsonl()
                            val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_SUBJECT, "Seven Sanitized Inference Diagnostics")
                                putExtra(android.content.Intent.EXTRA_TEXT, payload)
                            }
                            shareContext.startActivity(
                                android.content.Intent.createChooser(sendIntent, "Export Sanitized Diagnostics")
                            )
                        }
                    ) { Text("Export") }
                    TextButton(onClick = {
                        com.seven.companion.security.InferencePathDiagnostics.clear()
                        traceLines = emptyList()
                    }) { Text("Clear", color = colors.error) }
                }
                if (traceLines.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.background, RoundedCornerShape(6.dp))
                            .border(0.5.dp, colors.outline, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        traceLines.take(10).forEach { rec ->
                            Text(
                                text = rec.formatSummaryLine(),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }

                if (diagnostics.isEmpty()) {
                    Text("No diagnostic events recorded.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.background, RoundedCornerShape(6.dp))
                            .border(0.5.dp, colors.outline, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        diagnostics.take(30).forEach { entry ->
                            Text(
                                text = entry.formatLine(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (entry.ok) successColor else colors.error
                            )
                        }
                        if (diagnostics.size > 30) {
                            Text(
                                text = "... +${diagnostics.size - 30} older entries (100 max buffer)",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearSecretsDialog) {
        AlertDialog(
            onDismissRequest = { showClearSecretsDialog = false },
            containerColor = colors.surface,
            title = { Text("Clear All Stored Secrets?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("This wipes your OpenRouter, OpenAI-compatible, OmniRoute, Supermemory, Perplexity, GitHub PAT, MCP token, and Discord Bot token from EncryptedSharedPreferences.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllSecrets()
                        showClearSecretsDialog = false
                    },
                    modifier = Modifier.testTag("confirm_clear_secrets_button")
                ) {
                    Text("Clear Secrets", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSecretsDialog = false }) { Text("Cancel") }
            }
        )
    }

    profilePendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { profilePendingDelete = null },
            containerColor = colors.surface,
            title = { Text("Delete Profile?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("Delete '${pending.name}' and remove its saved API key from EncryptedSharedPreferences?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteOpenAiProfile(pending.id)
                        if (editingOpenAiProfileId == pending.id) {
                            editingOpenAiProfileId = null
                            openAiProfileName = ""
                            openAiCompatApiKeyInput = ""
                        }
                        profilePendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_openai_profile_button")
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { profilePendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsPanel(
    title: String,
    accent: Color,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = accent)
            content()
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .background(colors.background, RoundedCornerShape(8.dp))
            .border(0.5.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
