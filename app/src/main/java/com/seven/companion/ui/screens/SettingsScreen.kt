package com.seven.companion.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.theme.AmberPulse
import com.seven.companion.ui.theme.CrimsonAlert
import com.seven.companion.ui.theme.DeepSpacePanel
import com.seven.companion.ui.theme.ElevatedPanel
import com.seven.companion.ui.theme.EmeraldSignal
import com.seven.companion.ui.theme.NeonCyan
import com.seven.companion.ui.theme.NeonViolet
import com.seven.companion.ui.theme.ObsidianVoid
import com.seven.companion.ui.theme.PanelBorder

@Composable
fun SettingsScreen(
    viewModel: SevenViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val memoryCount by viewModel.memoryCount.collectAsStateWithLifecycle()
    val pinnedCount by viewModel.pinnedMemoryCount.collectAsStateWithLifecycle()
    val journalCount by viewModel.journalCount.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnosticEntries.collectAsStateWithLifecycle()
    val settingsBanner by viewModel.settingsBanner.collectAsStateWithLifecycle()
    val sensorTransient by viewModel.sensorTransientStatus.collectAsStateWithLifecycle()
    val discordStatus by viewModel.discordBridgeStatus.collectAsStateWithLifecycle()

    // Draft form states (never pre-populated with plaintext secrets)
    var llmEndpoint by remember(settings.llmEndpoint) { mutableStateOf(settings.llmEndpoint) }
    var llmModel by remember(settings.llmModel) { mutableStateOf(settings.llmModel) }
    var llmApiKeyInput by remember { mutableStateOf("") }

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

    var showClearSecretsDialog by remember { mutableStateOf(false) }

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
    ) { _ ->
        viewModel.saveDiscordConfig(
            enabled = true,
            botToken = discordTokenInput.takeIf { it.isNotBlank() },
            ownerId = discordOwnerId,
            allowedBotIds = discordAllowedBots,
            allowedChannelId = discordChannelId
        )
        discordTokenInput = ""
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Banner
        settingsBanner?.let { banner ->
            item {
                Surface(
                    color = ElevatedPanel,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(banner, style = MaterialTheme.typography.bodySmall, color = NeonCyan, modifier = Modifier.weight(1f))
                        IconButton(onClick = viewModel::dismissSettingsBanner, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss settings banner", tint = NeonCyan)
                        }
                    }
                }
            }
        }

        // 1. Live Status Counters
        item {
            SettingsPanel("STATUS OVERVIEW", NeonCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatTile("MEMORIES", "$memoryCount", NeonCyan, Modifier.weight(1f))
                    StatTile("PINNED", "$pinnedCount", AmberPulse, Modifier.weight(1f))
                    StatTile("JOURNALS", "$journalCount", NeonViolet, Modifier.weight(1f))
                    StatTile("DISCORD", discordStatus, EmeraldSignal, Modifier.weight(1f))
                }
            }
        }

        // 2. LLM Endpoint & Encrypted Key Config
        item {
            SettingsPanel("LLM ENDPOINT (ENCRYPTED KEYSTORE)", NeonCyan) {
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
                    label = { Text("Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("llm_model_input")
                )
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.saveLlmConfig(llmEndpoint, llmModel, llmApiKeyInput.takeIf { it.isNotBlank() })
                            llmApiKeyInput = ""
                        },
                        modifier = Modifier.weight(1f).testTag("save_llm_config_button")
                    ) {
                        Text("Save LLM")
                    }
                    OutlinedButton(
                        onClick = { showClearSecretsDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
                        modifier = Modifier.testTag("clear_secrets_button")
                    ) {
                        Text("Clear Secrets")
                    }
                }
            }
        }

        // 3. Context Toggles (Strict OFF Enforcement)
        item {
            SettingsPanel("CONTEXT & LOCAL TOOL GATES (STRICT OFF)", NeonViolet) {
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
            }
        }

        // 4. In-App Phone Sensors (ALL 4 OFF by default)
        item {
            SettingsPanel("IN-APP PHONE SENSORS (ALL OFF BY DEFAULT)", AmberPulse) {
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
                            Text(it, style = MaterialTheme.typography.bodySmall, color = EmeraldSignal)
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
                    subtitle = "On-device TextToSpeech (1–400 chars), released in finally.",
                    checked = settings.sensorSpeechTtsEnabled,
                    onCheckedChange = viewModel::setSensorSpeechTts,
                    testTag = "toggle_sensor_tts"
                )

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
            }
        }

        // 5. External Tools (ALL OFF by default)
        item {
            SettingsPanel("EXTERNAL TOOLS (ALL OFF BY DEFAULT)", NeonCyan) {
                // Perplexity
                ToggleRow(
                    title = "Perplexity Web Search",
                    subtitle = "Switch-gated HTTPS calls to api.perplexity.ai/chat/completions.",
                    checked = settings.perplexityEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.savePerplexityConfig(enabled, perplexityModel, perplexityKeyInput.takeIf { it.isNotBlank() })
                        perplexityKeyInput = ""
                    },
                    testTag = "toggle_tool_perplexity"
                )
                OutlinedTextField(
                    value = perplexityModel,
                    onValueChange = { perplexityModel = it },
                    label = { Text("Perplexity Model (default: sonar)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = perplexityKeyInput,
                    onValueChange = { perplexityKeyInput = it },
                    label = {
                        Text(
                            if (settings.hasPerplexityKey) "Perplexity Key (${settings.maskedPerplexityKey})"
                            else "Perplexity API Key"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        viewModel.savePerplexityConfig(settings.perplexityEnabled, perplexityModel, perplexityKeyInput.takeIf { it.isNotBlank() })
                        perplexityKeyInput = ""
                    }
                ) { Text("Save Perplexity") }

                Spacer(Modifier.height(6.dp))

                // Read-Only GitHub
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

                Spacer(Modifier.height(6.dp))

                // HTTP JSON-RPC MCP Client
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
            }
        }

        // 6. Optional Discord Bridge (OFF by default, no auto-start at boot)
        item {
            SettingsPanel("OPTIONAL DISCORD BRIDGE (OFF BY DEFAULT)", NeonViolet) {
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
                                allowedChannelId = discordChannelId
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
                    label = { Text("Allowed Channel ID (snowflake)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        viewModel.saveDiscordConfig(
                            enabled = settings.discordEnabled,
                            botToken = discordTokenInput.takeIf { it.isNotBlank() },
                            ownerId = discordOwnerId,
                            allowedBotIds = discordAllowedBots,
                            allowedChannelId = discordChannelId
                        )
                        discordTokenInput = ""
                    }
                ) { Text("Save Discord Config") }
            }
        }

        // 7. Diagnostic Log (Closed Action Codes Only — Last 100 Entries)
        item {
            SettingsPanel("DIAGNOSTIC LOG (CLOSED CODES ONLY • LAST 100)", EmeraldSignal) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "(timestamp | action_code | OK/FAIL) — zero content or secrets",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::clearDiagnosticLog) {
                        Text("Clear", color = CrimsonAlert)
                    }
                }

                if (diagnostics.isEmpty()) {
                    Text("No diagnostic events recorded.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianVoid, RoundedCornerShape(6.dp))
                            .border(0.5.dp, PanelBorder, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        diagnostics.take(30).forEach { entry ->
                            Text(
                                text = entry.formatLine(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (entry.ok) EmeraldSignal else CrimsonAlert
                            )
                        }
                        if (diagnostics.size > 30) {
                            Text(
                                text = "... +${diagnostics.size - 30} older entries (100 max buffer)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
            containerColor = DeepSpacePanel,
            title = { Text("Clear All Stored Secrets?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("This wipes your LLM API key, Perplexity key, GitHub PAT, MCP token, and Discord Bot token from EncryptedSharedPreferences.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllSecrets()
                        showClearSecretsDialog = false
                    },
                    modifier = Modifier.testTag("confirm_clear_secrets_button")
                ) {
                    Text("Clear Secrets", color = CrimsonAlert)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSecretsDialog = false }) { Text("Cancel") }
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
    Surface(
        color = DeepSpacePanel,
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
    Column(
        modifier = modifier
            .background(ObsidianVoid, RoundedCornerShape(8.dp))
            .border(0.5.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
