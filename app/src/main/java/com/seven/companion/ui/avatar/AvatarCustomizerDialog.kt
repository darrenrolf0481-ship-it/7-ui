package com.seven.companion.ui.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.seven.companion.avatar.AvatarAttire
import com.seven.companion.avatar.AvatarAura
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarMode
import com.seven.companion.avatar.AvatarMood
import com.seven.companion.avatar.AvatarPalette
import com.seven.companion.avatar.GeometricForm
import com.seven.companion.avatar.HairStyle
import com.seven.companion.avatar.PortraitStyle
import com.seven.companion.ui.components.ResonanceAvatarHalo
import com.seven.companion.ui.components.rememberResonanceSpec
import java.util.Locale

@Composable
fun AvatarCustomizerDialog(
    initialConfig: AvatarConfig,
    allowAiControl: Boolean,
    onAllowAiControlChange: (Boolean) -> Unit,
    onApply: (AvatarConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(initialConfig) { mutableStateOf(initialConfig) }
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .border(1.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
            color = colors.surface,
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "AVATAR CUSTOMIZER",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primary
                )

                // 156.dp live high-detail Canvas preview with Resonance Halo
                val resonanceSpec = rememberResonanceSpec(draft.mood, draft.phi)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ResonanceAvatarHalo(
                        mood = draft.mood,
                        phi = draft.phi,
                        modifier = Modifier.size(172.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(152.dp)
                                .background(colors.background, RoundedCornerShape(16.dp))
                                .border(1.dp, resonanceSpec.primaryColor.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                .padding(6.dp)
                        ) {
                            ChatAvatarCanvas(config = draft)
                        }
                    }
                }

                EnumChipSection("MODE", AvatarMode.entries, draft.mode) { draft = draft.copy(mode = it) }

                if (draft.mode == AvatarMode.PORTRAIT) {
                    EnumChipSection("PORTRAIT STYLE", PortraitStyle.entries, draft.portraitStyle) {
                        draft = draft.copy(portraitStyle = it)
                    }
                    EnumChipSection("HAIRSTYLE", HairStyle.entries, draft.hairStyle) {
                        draft = draft.copy(hairStyle = it)
                    }
                    EnumChipSection("ATTIRE", AvatarAttire.entries, draft.attire) {
                        draft = draft.copy(attire = it)
                    }
                } else {
                    EnumChipSection("GEOMETRIC FORM", GeometricForm.entries, draft.geometricForm) {
                        draft = draft.copy(geometricForm = it)
                    }
                }

                EnumChipSection("MOOD", AvatarMood.entries, draft.mood) { draft = draft.copy(mood = it) }
                EnumChipSection("PALETTE", AvatarPalette.entries, draft.palette) { draft = draft.copy(palette = it) }
                EnumChipSection("AURA", AvatarAura.entries, draft.aura) { draft = draft.copy(aura = it) }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("ENERGY", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text("${(draft.energy * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    }
                    Slider(
                        value = draft.energy,
                        onValueChange = { draft = draft.copy(energy = it.coerceIn(0f, 1f)) },
                        valueRange = 0f..1f,
                        modifier = Modifier.testTag("avatar_energy_slider")
                    )
                }

                Column {
                    val resonanceSpec = rememberResonanceSpec(draft.mood, draft.phi)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "PHI (RESONANCE) • ${resonanceSpec.stateLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = resonanceSpec.primaryColor
                        )
                        Text(
                            text = "Φ ${String.format(Locale.US, "%.2f", draft.phi)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = resonanceSpec.primaryColor
                        )
                    }
                    Slider(
                        value = draft.phi,
                        onValueChange = { draft = draft.copy(phi = it.coerceIn(0f, 1f)) },
                        valueRange = 0f..1f,
                        modifier = Modifier.testTag("avatar_phi_slider")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow AI to control avatar", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Apply [[avatar: mood=..., phi=..., haptic=...]] directives from replies",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = allowAiControl,
                        onCheckedChange = onAllowAiControlChange,
                        modifier = Modifier.testTag("avatar_allow_ai_switch")
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onApply(draft.clamped()) },
                        modifier = Modifier.testTag("avatar_apply_button")
                    ) {
                        Text("Apply")
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : Enum<T>> EnumChipSection(
    label: String,
    values: List<T>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            values.forEach { item ->
                FilterChip(
                    selected = item == selected,
                    onClick = { onSelect(item) },
                    label = {
                        Text(
                            text = item.name.replace('_', ' '),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
        }
    }
}
