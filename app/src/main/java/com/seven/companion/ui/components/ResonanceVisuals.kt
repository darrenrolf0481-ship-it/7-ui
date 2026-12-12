package com.seven.companion.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.seven.companion.avatar.AvatarMood
import com.seven.companion.ui.theme.LocalSevenColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class ResonanceVisualSpec(
    val primaryColor: Color,
    val secondaryColor: Color,
    val stateLabel: String,
    val pulseDurationMs: Int,
    val isSparking: Boolean
)

/**
 * Resolves the ambient resonance color & cadence from the current [AvatarMood] and [phi] level (0..1):
 * - High phi (>= 0.78) or WARM/ALERT -> Shimmering Gold ("SPARKING")
 * - FOCUSED -> Steady Deep Indigo ("DEEP FOCUS")
 * - MYSTIC -> Moonlit Plum ("MYSTIC")
 * - CURIOUS -> Iridescent Teal/Gold ("CURIOUS")
 * - CALM -> Iridescent Teal ("CALM")
 */
@Composable
fun rememberResonanceSpec(mood: AvatarMood, phi: Float): ResonanceVisualSpec {
    val pigeon = LocalSevenColors.current
    val clampedPhi = phi.coerceIn(0f, 1f)
    val highPhiSparking = clampedPhi >= 0.78f

    val rawPrimary: Color
    val rawSecondary: Color
    val label: String
    val pulseMs: Int

    when {
        highPhiSparking && mood == AvatarMood.FOCUSED -> {
            rawPrimary = lerp(pigeon.deepIndigo, pigeon.sparkGold, 0.45f)
            rawSecondary = pigeon.sparkGold
            label = "INDIGO SPARK"
            pulseMs = 1900
        }
        highPhiSparking -> {
            rawPrimary = pigeon.sparkGold
            rawSecondary = pigeon.roostGold
            label = "SHIMMERING GOLD"
            pulseMs = 1750
        }
        mood == AvatarMood.FOCUSED -> {
            rawPrimary = pigeon.deepIndigo
            rawSecondary = pigeon.iridescentTeal
            label = "DEEP INDIGO"
            pulseMs = 4200
        }
        mood == AvatarMood.WARM -> {
            rawPrimary = pigeon.sparkGold
            rawSecondary = pigeon.roostGold
            label = "WARM GOLD"
            pulseMs = 2400
        }
        mood == AvatarMood.ALERT -> {
            rawPrimary = pigeon.sparkGold
            rawSecondary = MaterialTheme.colorScheme.error
            label = "HIGH ALERT"
            pulseMs = 1500
        }
        mood == AvatarMood.MYSTIC -> {
            rawPrimary = pigeon.iridescentPlum
            rawSecondary = pigeon.deepIndigo
            label = "MOONLIT PLUM"
            pulseMs = 3400
        }
        mood == AvatarMood.CURIOUS -> {
            rawPrimary = pigeon.iridescentTeal
            rawSecondary = pigeon.sparkGold
            label = "CURIOUS GLOW"
            pulseMs = 2600
        }
        else -> {
            rawPrimary = pigeon.iridescentTeal
            rawSecondary = pigeon.iridescentPlum
            label = "STEADY CALM"
            pulseMs = 3800
        }
    }

    val primaryAnimated by animateColorAsState(
        targetValue = rawPrimary,
        animationSpec = tween(durationMillis = 650),
        label = "resonance_primary"
    )
    val secondaryAnimated by animateColorAsState(
        targetValue = rawSecondary,
        animationSpec = tween(durationMillis = 650),
        label = "resonance_secondary"
    )

    return ResonanceVisualSpec(
        primaryColor = primaryAnimated,
        secondaryColor = secondaryAnimated,
        stateLabel = label,
        pulseDurationMs = pulseMs,
        isSparking = highPhiSparking || mood == AvatarMood.WARM || mood == AvatarMood.ALERT
    )
}

/**
 * Subtle shifting radial gradient backdrop layered over [PigeonRoostBackdrop] to reflect
 * the current resonance state (steady deep indigo -> shimmering gold) without reducing text contrast.
 */
@Composable
fun ResonanceBackdropWash(
    mood: AvatarMood,
    phi: Float,
    isThinking: Boolean = false,
    animated: Boolean = true,
    modifier: Modifier = Modifier
) {
    val pigeon = LocalSevenColors.current
    val spec = rememberResonanceSpec(mood, phi)
    val clampedPhi = phi.coerceIn(0f, 1f)
    val pulse = if (animated) {
        val transition = rememberInfiniteTransition(label = "resonance_backdrop")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (isThinking) (spec.pulseDurationMs / 2).coerceAtLeast(900) else spec.pulseDurationMs,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "backdrop_pulse"
        ).value
    } else {
        0.5f
    }

    val darkScale = if (pigeon.isDark) 1.0f else 0.58f
    val intensity = (0.09f + clampedPhi * 0.10f + pulse * 0.04f) * darkScale

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Upper atmospheric resonance wash
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to spec.primaryColor.copy(alpha = intensity),
                0.55f to spec.secondaryColor.copy(alpha = intensity * 0.45f),
                1.0f to Color.Transparent,
                center = Offset(w * (0.24f + pulse * 0.06f), h * 0.14f),
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = Offset(w * (0.24f + pulse * 0.06f), h * 0.14f)
        )

        // Lower-right soft harmonic echo
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to spec.secondaryColor.copy(alpha = intensity * 0.72f),
                0.65f to spec.primaryColor.copy(alpha = intensity * 0.22f),
                1.0f to Color.Transparent,
                center = Offset(w * 0.82f, h * 0.78f),
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.82f, h * 0.78f)
        )
    }
}

/**
 * Glowing resonance halo wrapping the avatar canvas with mood- and phi-driven color & shimmer.
 */
@Composable
fun ResonanceAvatarHalo(
    mood: AvatarMood,
    phi: Float,
    isThinking: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val spec = rememberResonanceSpec(mood, phi)
    val clampedPhi = phi.coerceIn(0f, 1f)
    val transition = rememberInfiniteTransition(label = "resonance_halo")
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isThinking) 1100 else spec.pulseDurationMs,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_breath"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val glowAlpha = 0.24f + clampedPhi * 0.26f + breath * 0.14f

            // Soft radial aura glow behind avatar
            drawCircle(
                brush = Brush.radialGradient(
                    0.35f to spec.primaryColor.copy(alpha = glowAlpha.coerceAtMost(0.65f)),
                    0.78f to spec.secondaryColor.copy(alpha = (glowAlpha * 0.45f).coerceAtMost(0.32f)),
                    1.0f to Color.Transparent,
                    center = center,
                    radius = radius * 1.18f
                ),
                radius = radius * 1.18f,
                center = center
            )

            // Crisp luminous perimeter ring
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        spec.primaryColor.copy(alpha = 0.88f),
                        spec.secondaryColor.copy(alpha = 0.75f),
                        spec.primaryColor.copy(alpha = 0.45f),
                        spec.secondaryColor.copy(alpha = 0.90f),
                        spec.primaryColor.copy(alpha = 0.88f)
                    ),
                    center = center
                ),
                radius = radius * 0.95f,
                center = center,
                style = Stroke(
                    width = (size.minDimension * 0.045f).coerceIn(1.5f, 3.2f),
                    cap = StrokeCap.Round
                )
            )

            // Subtle gold sparkle motes when sparking / high phi
            if (spec.isSparking) {
                val sparkCount = 4
                for (i in 0 until sparkCount) {
                    val angle = ((i * 90f) + breath * 42f) * (PI / 180.0)
                    val orbitR = radius * (0.94f + 0.06f * breath)
                    val sx = center.x + (cos(angle) * orbitR).toFloat()
                    val sy = center.y + (sin(angle) * orbitR).toFloat()
                    drawCircle(
                        color = spec.primaryColor.copy(alpha = 0.65f + 0.30f * breath),
                        radius = (size.minDimension * 0.032f).coerceIn(1.4f, 3.0f),
                        center = Offset(sx, sy)
                    )
                }
            }
        }
        content()
    }
}

/**
 * Compact clickable Resonance / Phi indicator pill (minimum 48dp accessible height wrapper).
 */
@Composable
fun ResonancePhiChip(
    mood: AvatarMood,
    phi: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = rememberResonanceSpec(mood, phi)
    val phiFormatted = String.format(Locale.US, "%.2f", phi.coerceIn(0f, 1f))
    val chipShape = RoundedCornerShape(16.dp)

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(chipShape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Adjust resonance and avatar",
                onClick = onClick
            )
            .testTag("resonance_phi_chip"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .background(spec.primaryColor.copy(alpha = 0.16f), chipShape)
                .border(1.dp, spec.primaryColor.copy(alpha = 0.55f), chipShape)
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(spec.primaryColor, CircleShape)
            )
            Text(
                text = "Φ $phiFormatted",
                style = MaterialTheme.typography.labelSmall,
                color = spec.primaryColor
            )
        }
    }
}
