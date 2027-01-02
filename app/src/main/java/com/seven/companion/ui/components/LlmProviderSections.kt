package com.seven.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.seven.companion.network.OpenAiEndpointResolver
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.LlmProvider
import com.seven.companion.security.OpenAiEndpointProfile
import com.seven.companion.ui.theme.LocalSevenColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LlmProviderSelectorRow(
    selectedProvider: LlmProvider,
    settings: AppSettingsSnapshot,
    onSelectProvider: (LlmProvider) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Active provider (each slot stores its own URL, model, and encrypted key)",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LlmProvider.entries.forEach { provider ->
                val tag = when (provider) {
                    LlmProvider.OPENROUTER -> "llm_provider_openrouter"
                    LlmProvider.OPENAI_COMPATIBLE -> "llm_provider_openai_compat"
                    LlmProvider.OMNIROUTE -> "llm_provider_omniroute"
                }
                FilterChip(
                    selected = selectedProvider == provider,
                    onClick = { onSelectProvider(provider) },
                    label = { Text(provider.shortLabel, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(tag)
                )
            }
        }
        val activeHost = OpenAiEndpointResolver.displayHost(settings.activeLlmEndpoint)
        val profileSuffix = if (selectedProvider == LlmProvider.OPENAI_COMPATIBLE) {
            settings.openAiProfiles
                .firstOrNull { it.id == settings.activeOpenAiProfileId }
                ?.name
                ?.let { " ($it)" }
                .orEmpty()
        } else {
            ""
        }
        Text(
            text = "Active route: ${selectedProvider.displayLabel}$profileSuffix • $activeHost • ${settings.activeLlmModel}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.primary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpenAiCompatibleSection(
    profiles: List<OpenAiEndpointProfile>,
    activeProfileId: String,
    editingProfileId: String?,
    onSelectProfile: (OpenAiEndpointProfile) -> Unit,
    onNewProfile: () -> Unit,
    onRequestDeleteProfile: (OpenAiEndpointProfile) -> Unit,
    profileName: String,
    onProfileNameChange: (String) -> Unit,
    endpoint: String,
    onEndpointChange: (String) -> Unit,
    model: String,
    onModelChange: (String) -> Unit,
    fallbackModels: String,
    onFallbackModelsChange: (String) -> Unit,
    apiKeyInput: String,
    onApiKeyInputChange: (String) -> Unit,
    hasSavedKey: Boolean,
    maskedSavedKey: String,
    isDiscovering: Boolean,
    discoveryStatus: String?,
    discoveredModels: List<String>,
    onDiscoverModels: () -> Unit,
    isVerifying: Boolean,
    verifyStatus: String?,
    verifyOk: Boolean?,
    onVerifyEndpoint: () -> Unit,
    onSave: () -> Unit,
    onClearSecrets: () -> Unit,
    onClearKey: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success

    Text(
        text = "Save multiple OpenAI-compatible endpoints (OpenAI, Groq, Together, DeepSeek, LiteLLM, vLLM, Ollama). Each profile keeps its own URL, model, and encrypted API key.",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Saved Profiles (${profiles.size})",
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface
        )
        OutlinedButton(
            onClick = onNewProfile,
            modifier = Modifier.heightIn(min = 48.dp).testTag("openai_new_profile_button")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text("New Profile")
        }
    }

    if (profiles.isEmpty()) {
        Text(
            text = "No saved profiles yet. Name and save your first endpoint below.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            profiles.forEachIndexed { idx, profile ->
                val isActive = profile.id == activeProfileId
                val isEditing = profile.id == editingProfileId
                Surface(
                    onClick = { onSelectProfile(profile) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActive) colors.primaryContainer.copy(alpha = 0.45f)
                    else colors.surfaceVariant.copy(alpha = 0.4f),
                    border = BorderStroke(
                        width = if (isActive || isEditing) 1.5.dp else 1.dp,
                        color = if (isActive) colors.primary else colors.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("openai_profile_card_$idx")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isActive) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Active profile",
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${OpenAiEndpointResolver.displayHost(profile.endpoint)} • ${profile.model}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (profile.hasApiKey) "Key saved (${profile.maskedApiKey})"
                                else "No key saved",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (profile.hasApiKey) successColor else colors.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onRequestDeleteProfile(profile) },
                            modifier = Modifier.testTag("openai_delete_profile_button_$idx")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete profile ${profile.name}",
                                tint = colors.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    Text(
        text = if (editingProfileId == null) "Create New Profile" else "Edit Profile",
        style = MaterialTheme.typography.titleSmall,
        color = colors.primary
    )
    OutlinedTextField(
        value = profileName,
        onValueChange = onProfileNameChange,
        label = { Text("Profile Name") },
        placeholder = { Text("e.g. OpenAI Prod, Groq Fast, Local Ollama") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("openai_profile_name_input")
    )
    OutlinedTextField(
        value = endpoint,
        onValueChange = onEndpointChange,
        label = { Text("Base or Endpoint URL (https:// or http://127.0.0.1)") },
        placeholder = { Text(AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_ENDPOINT) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("openai_compat_endpoint_input")
    )
    OutlinedTextField(
        value = model,
        onValueChange = onModelChange,
        label = { Text("Model ID") },
        placeholder = { Text(AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("openai_compat_model_input")
    )
    OutlinedTextField(
        value = fallbackModels,
        onValueChange = onFallbackModelsChange,
        label = { Text("Fallback Models (optional, one per line)") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth().testTag("openai_compat_fallback_models_input")
    )
    OutlinedTextField(
        value = apiKeyInput,
        onValueChange = onApiKeyInputChange,
        label = {
            Text(
                if (hasSavedKey) "API Key (saved: $maskedSavedKey)"
                else "API Key (encrypted; optional for 127.0.0.1)"
            )
        },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("openai_compat_apikey_input")
    )
    OutlinedButton(
        onClick = onVerifyEndpoint,
        enabled = !isVerifying,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("openai_compat_verify_button")
    ) {
        Text(if (isVerifying) "Verifying Endpoint…" else "Verify Endpoint Connectivity")
    }
    if (!verifyStatus.isNullOrBlank()) {
        val statusColor = when (verifyOk) {
            true -> successColor
            false -> colors.error
            null -> colors.onSurfaceVariant
        }
        Text(
            text = verifyStatus,
            style = MaterialTheme.typography.bodySmall,
            color = statusColor,
            modifier = Modifier.testTag("openai_compat_verify_status")
        )
    }
    OutlinedButton(
        onClick = onDiscoverModels,
        enabled = !isDiscovering,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("openai_compat_list_models_button")
    ) {
        Text(if (isDiscovering) "Checking /models…" else "List Available Models (/v1/models)")
    }
    DiscoveryResultsSection(
        status = discoveryStatus,
        models = discoveredModels,
        successColor = successColor,
        errorColor = colors.error,
        chipTagPrefix = "openai_compat_model_chip",
        onPickModel = onModelChange
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onSave,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_openai_compat_button")
        ) {
            Text(if (editingProfileId == null) "Save New Profile" else "Save Profile")
        }
        OutlinedButton(
            onClick = onClearSecrets,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_secrets_button")
        ) {
            Text("Clear Secrets")
        }
    }
    if (hasSavedKey && editingProfileId != null) {
        TextButton(
            onClick = onClearKey,
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_openai_compat_key_button")
        ) {
            Text("Remove saved key for this profile", color = colors.error)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OmniRouteSection(
    endpoint: String,
    onEndpointChange: (String) -> Unit,
    model: String,
    onModelChange: (String) -> Unit,
    fallbackModels: String,
    onFallbackModelsChange: (String) -> Unit,
    apiKeyInput: String,
    onApiKeyInputChange: (String) -> Unit,
    hasSavedKey: Boolean,
    maskedSavedKey: String,
    isDiscovering: Boolean,
    discoveryStatus: String?,
    discoveredModels: List<String>,
    onDiscoverModels: () -> Unit,
    onSave: () -> Unit,
    onClearSecrets: () -> Unit,
    onClearKey: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success

    Text(
        text = "Routes through OmniRoute with quota-aware fallback and combos. Use http://127.0.0.1:20128/v1 for local loopback/port-forward or https:// for a remote gateway (cleartext HTTP is restricted to 127.0.0.1).",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant
    )
    OutlinedTextField(
        value = endpoint,
        onValueChange = onEndpointChange,
        label = { Text("OmniRoute Base or Endpoint URL") },
        placeholder = { Text("http://127.0.0.1:20128/v1") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("omniroute_endpoint_input")
    )
    OutlinedTextField(
        value = model,
        onValueChange = onModelChange,
        label = { Text("Routing Mode or Model / Combo ID") },
        placeholder = { Text(AppSettingsSnapshot.DEFAULT_OMNIROUTE_MODEL) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("omniroute_model_input")
    )
    Text(
        text = "Quick OmniRoute routing presets:",
        style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OpenAiEndpointResolver.OMNIROUTE_ROUTING_PRESETS.forEach { preset ->
            val tag = "omniroute_preset_${preset.replace('/', '_')}"
            FilterChip(
                selected = model.trim().equals(preset, ignoreCase = true),
                onClick = { onModelChange(preset) },
                label = { Text(preset, maxLines = 1) },
                modifier = Modifier.heightIn(min = 48.dp).testTag(tag)
            )
        }
    }
    OutlinedTextField(
        value = fallbackModels,
        onValueChange = onFallbackModelsChange,
        label = { Text("Fallback Combos / Models (optional, one per line)") },
        supportingText = {
            Text(
                "OmniRoute auto-routes on the gateway; list extra local fallbacks if needed.",
                style = MaterialTheme.typography.labelSmall
            )
        },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth().testTag("omniroute_fallback_models_input")
    )
    OutlinedTextField(
        value = apiKeyInput,
        onValueChange = onApiKeyInputChange,
        label = {
            Text(
                if (hasSavedKey) "OmniRoute API Key (saved: $maskedSavedKey)"
                else "OmniRoute API Key (optional for keyless local mode)"
            )
        },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("omniroute_apikey_input")
    )
    OutlinedButton(
        onClick = onDiscoverModels,
        enabled = !isDiscovering,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("omniroute_list_models_button")
    ) {
        Text(if (isDiscovering) "Checking OmniRoute /models…" else "Test OmniRoute & List Models")
    }
    DiscoveryResultsSection(
        status = discoveryStatus,
        models = discoveredModels,
        successColor = successColor,
        errorColor = colors.error,
        chipTagPrefix = "omniroute_model_chip",
        onPickModel = onModelChange
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onSave,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_omniroute_button")
        ) {
            Text("Save OmniRoute")
        }
        OutlinedButton(
            onClick = onClearSecrets,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_secrets_button")
        ) {
            Text("Clear Secrets")
        }
    }
    if (hasSavedKey) {
        TextButton(
            onClick = onClearKey,
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_omniroute_key_button")
        ) {
            Text("Remove saved OmniRoute key", color = colors.error)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoveryResultsSection(
    status: String?,
    models: List<String>,
    successColor: androidx.compose.ui.graphics.Color,
    errorColor: androidx.compose.ui.graphics.Color,
    chipTagPrefix: String,
    onPickModel: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    if (!status.isNullOrBlank()) {
        val isOk = status.startsWith("Connected")
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall,
            color = if (isOk) successColor else errorColor,
            modifier = Modifier.testTag("${chipTagPrefix}_status")
        )
    }
    if (models.isNotEmpty()) {
        Text(
            text = "Tap a discovered model to select it (showing up to 24):",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            models.take(24).forEachIndexed { idx, modelId ->
                FilterChip(
                    selected = false,
                    onClick = { onPickModel(modelId) },
                    label = { Text(modelId, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("${chipTagPrefix}_$idx")
                )
            }
        }
    }
}
