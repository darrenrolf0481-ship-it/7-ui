package com.seven.companion.ui.avatar

import android.graphics.BitmapFactory
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.seven.companion.R
import com.seven.companion.avatar.AvatarAttire
import com.seven.companion.avatar.AvatarAura
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarMode
import com.seven.companion.avatar.AvatarMood
import com.seven.companion.avatar.AvatarPalette
import com.seven.companion.avatar.GeometricForm
import com.seven.companion.avatar.HairStyle
import com.seven.companion.avatar.PortraitStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class PaletteColors(
    val primary: Color,
    val secondary: Color,
    val highlight: Color,
    val hairBase: Color,
    val hairShade: Color,
    val skinLight: Color,
    val skinMid: Color,
    val skinShadow: Color,
    val attirePrimary: Color,
    val attireAccent: Color
)

private fun resolvePalette(palette: AvatarPalette): PaletteColors = when (palette) {
    AvatarPalette.NEON_CYAN -> PaletteColors(
        primary = Color(0xFF00F3FF),
        secondary = Color(0xFF7B2FFF),
        highlight = Color(0xFFA8FCFF),
        hairBase = Color(0xFF14243D),
        hairShade = Color(0xFF0A1224),
        skinLight = Color(0xFFF6DFD2),
        skinMid = Color(0xFFE3BFA9),
        skinShadow = Color(0xFFB38672),
        attirePrimary = Color(0xFF11182E),
        attireAccent = Color(0xFF00F3FF)
    )
    AvatarPalette.COSMIC_VIOLET -> PaletteColors(
        primary = Color(0xFFB84DFF),
        secondary = Color(0xFF00D4FF),
        highlight = Color(0xFFE8C4FF),
        hairBase = Color(0xFF281345),
        hairShade = Color(0xFF140826),
        skinLight = Color(0xFFF5DDD6),
        skinMid = Color(0xFFDFB9AE),
        skinShadow = Color(0xFFA87D75),
        attirePrimary = Color(0xFF19102E),
        attireAccent = Color(0xFFB84DFF)
    )
    AvatarPalette.AMBER_PULSE -> PaletteColors(
        primary = Color(0xFFFFB300),
        secondary = Color(0xFFFF5722),
        highlight = Color(0xFFFFE599),
        hairBase = Color(0xFF2C1B12),
        hairShade = Color(0xFF170D08),
        skinLight = Color(0xFFF3D5BE),
        skinMid = Color(0xFFD9AE8F),
        skinShadow = Color(0xFFA6795C),
        attirePrimary = Color(0xFF221810),
        attireAccent = Color(0xFFFFB300)
    )
    AvatarPalette.EMERALD_VOID -> PaletteColors(
        primary = Color(0xFF00FF99),
        secondary = Color(0xFF00B8D4),
        highlight = Color(0xFFB8FFE2),
        hairBase = Color(0xFF0E2924),
        hairShade = Color(0xFF061614),
        skinLight = Color(0xFFF2DDD1),
        skinMid = Color(0xFFDAB9A7),
        skinShadow = Color(0xFFA48070),
        attirePrimary = Color(0xFF0B1F1C),
        attireAccent = Color(0xFF00FF99)
    )
    AvatarPalette.CRIMSON_SYNTH -> PaletteColors(
        primary = Color(0xFFFF2A6D),
        secondary = Color(0xFF9D00FF),
        highlight = Color(0xFFFFACC8),
        hairBase = Color(0xFF331122),
        hairShade = Color(0xFF190710),
        skinLight = Color(0xFFF6DFD8),
        skinMid = Color(0xFFE1BCAE),
        skinShadow = Color(0xFFAC8276),
        attirePrimary = Color(0xFF230E19),
        attireAccent = Color(0xFFFF2A6D)
    )
    AvatarPalette.SILVER_LUNAR -> PaletteColors(
        primary = Color(0xFFD6E4FF),
        secondary = Color(0xFF6E8BFF),
        highlight = Color(0xFFFFFFFF),
        hairBase = Color(0xFF32394D),
        hairShade = Color(0xFF1A1F2E),
        skinLight = Color(0xFFF4E2DA),
        skinMid = Color(0xFFDDC1B5),
        skinShadow = Color(0xFFA9897E),
        attirePrimary = Color(0xFF181D2B),
        attireAccent = Color(0xFFD6E4FF)
    )
}

/**
 * 100% Pure Jetpack Compose Canvas Avatar (zero WebView, zero external assets).
 * Supports 4 Human Portrait styles, 5 Hairstyles, 4 Attires, 5 3D-feel Geometric forms,
 * 6 Moods, 6 Palettes, 5 Auras, energy slider, blinking, and LOD scaling (`minDim >= 110f`).
 * Cosmetic depth only: lip volume, cheek rim light, hair strands, and inner form facets.
 */
@Composable
fun ChatAvatarCanvas(
    config: AvatarConfig,
    isThinking: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val stormPigeonBitmap: ImageBitmap? = remember(context) {
        runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.seven_avatar_storm_pigeon)?.asImageBitmap()
        }.getOrNull()
    }
    val palette = resolvePalette(config.palette)
    val smoothEnergy by animateFloatAsState(
        targetValue = config.energy.coerceIn(0f, 1f),
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "avatar_energy"
    )
    val moodLift by animateFloatAsState(
        targetValue = when (config.mood) {
            AvatarMood.WARM -> 1f
            AvatarMood.CURIOUS -> 0.55f
            AvatarMood.CALM -> 0.25f
            AvatarMood.MYSTIC -> 0.1f
            AvatarMood.FOCUSED -> -0.25f
            AvatarMood.ALERT -> -0.65f
        },
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "avatar_mood_lift"
    )

    val infinite = rememberInfiniteTransition(label = "avatar_motion")
    val pulsePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isThinking) 1600 else 3600,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_phase"
    )
    val orbitDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isThinking) 4200 else 11000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_deg"
    )
    val blinkCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "blink_cycle"
    )

    // Brief natural blink near end of cycle
    val eyeOpenness = when {
        blinkCycle > 0.96f -> 1f - ((1f - blinkCycle) / 0.04f)
        blinkCycle > 0.92f -> (0.96f - blinkCycle) / 0.04f
        else -> 1f
    }.coerceIn(0.08f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "Seven avatar (${config.mode.name.lowercase()}, ${config.mood.name.lowercase()})"
            }
    ) {
        val minDim = min(size.width, size.height)
        val highDetail = minDim >= 110f
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = minDim * 0.46f
        val breathOffset = sin(pulsePhase) * minDim * (0.012f + smoothEnergy * 0.014f)

        // Deep obsidian radial backdrop glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.primary.copy(alpha = 0.22f + smoothEnergy * 0.16f),
                    palette.secondary.copy(alpha = 0.12f),
                    Color(0xFF040410)
                ),
                center = center,
                radius = radius * 1.15f
            ),
            radius = radius * 1.06f,
            center = center
        )

        // Back 3D aura layer
        drawBackAura(
            aura = config.aura,
            center = center,
            radius = radius,
            palette = palette,
            energy = smoothEnergy,
            orbitDeg = orbitDeg,
            pulsePhase = pulsePhase,
            highDetail = highDetail
        )

        if (config.mode == AvatarMode.PORTRAIT) {
            if (stormPigeonBitmap != null) {
                drawStormPigeonPortrait(
                    bitmap = stormPigeonBitmap,
                    config = config,
                    palette = palette,
                    center = center,
                    radius = radius,
                    moodLift = moodLift,
                    energy = smoothEnergy,
                    pulsePhase = pulsePhase,
                    orbitDeg = orbitDeg,
                    isThinking = isThinking,
                    highDetail = highDetail
                )
            } else {
                drawPortraitAvatar(
                    config = config,
                    palette = palette,
                    center = Offset(center.x, center.y + breathOffset * 0.55f),
                    radius = radius,
                    moodLift = moodLift,
                    eyeOpenness = eyeOpenness,
                    energy = smoothEnergy,
                    pulsePhase = pulsePhase,
                    highDetail = highDetail
                )
            }
        } else {
            drawGeometricAvatar(
                form = config.geometricForm,
                palette = palette,
                center = Offset(center.x, center.y + breathOffset),
                radius = radius * 0.72f,
                orbitDeg = orbitDeg,
                pulsePhase = pulsePhase,
                energy = smoothEnergy,
                highDetail = highDetail
            )
        }

        // Front 3D aura sheen / orbital particles
        drawFrontAura(
            aura = config.aura,
            center = center,
            radius = radius,
            palette = palette,
            energy = smoothEnergy,
            orbitDeg = orbitDeg,
            pulsePhase = pulsePhase,
            highDetail = highDetail
        )

        // Orbiting thinking sparks when synthesizing a reply
        if (isThinking) {
            drawThinkingSparks(
                isPortrait = config.mode == AvatarMode.PORTRAIT,
                center = center,
                radius = radius,
                palette = palette,
                orbitDeg = orbitDeg,
                pulsePhase = pulsePhase
            )
        }

        // Rotating sweep-gradient holographic bezel
        rotate(degrees = orbitDeg, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        palette.primary.copy(alpha = 0.90f),
                        palette.secondary.copy(alpha = 0.45f),
                        palette.highlight.copy(alpha = 0.85f),
                        palette.primary.copy(alpha = 0.90f)
                    ),
                    center = center
                ),
                radius = radius * 1.03f,
                center = center,
                style = Stroke(width = if (highDetail) 2.4f else 1.5f)
            )
        }
    }
}

private fun DrawScope.drawStormPigeonPortrait(
    bitmap: ImageBitmap,
    config: AvatarConfig,
    palette: PaletteColors,
    center: Offset,
    radius: Float,
    moodLift: Float,
    energy: Float,
    pulsePhase: Float,
    orbitDeg: Float,
    isThinking: Boolean,
    highDetail: Boolean
) {
    val portraitRadius = radius * 0.94f
    val clipCircle = Path().apply {
        addOval(
            Rect(
                left = center.x - portraitRadius,
                top = center.y - portraitRadius,
                right = center.x + portraitRadius,
                bottom = center.y + portraitRadius
            )
        )
    }

    val breathScale = 1.03f + sin(pulsePhase) * (0.015f + energy * 0.022f) + if (isThinking) 0.015f else 0f
    val moodTilt = when (config.mood) {
        AvatarMood.CURIOUS -> -3.5f + sin(pulsePhase) * 1.4f
        AvatarMood.WARM -> 1.8f + sin(pulsePhase) * 1.0f
        AvatarMood.ALERT -> -1.5f + sin(pulsePhase * 2f) * 1.2f
        AvatarMood.MYSTIC -> sin(pulsePhase) * 2.2f
        AvatarMood.FOCUSED -> 0.8f
        AvatarMood.CALM -> sin(pulsePhase) * 0.8f
    }

    // Center-crop square biased slightly upward so the storm pigeon's eye, beak, iridescent neck & lightning shine
    val imgW = bitmap.width
    val imgH = bitmap.height
    val side = minOf(imgW, imgH)
    val srcX = ((imgW - side) / 2).coerceAtLeast(0)
    val srcY = (((imgH - side) * 0.20f).toInt()).coerceIn(0, (imgH - side).coerceAtLeast(0))

    val dstSizePx = (portraitRadius * 2f).toInt().coerceAtLeast(1)
    val dstLeft = (center.x - portraitRadius).toInt()
    val dstTop = (center.y - portraitRadius).toInt()

    clipPath(clipCircle) {
        scale(scale = breathScale, pivot = center) {
            rotate(degrees = moodTilt, pivot = center) {
                drawImage(
                    image = bitmap,
                    srcOffset = IntOffset(srcX, srcY),
                    srcSize = IntSize(side, side),
                    dstOffset = IntOffset(dstLeft, dstTop),
                    dstSize = IntSize(dstSizePx, dstSizePx)
                )
            }
        }

        // Mood & Palette atmospheric rim lighting so every AI avatar control visibly transforms the Storm Pigeon
        val moodTint = when (config.mood) {
            AvatarMood.WARM -> Color(0xFFFFB300)
            AvatarMood.ALERT -> Color(0xFFFF2A6D)
            AvatarMood.MYSTIC -> Color(0xFFB84DFF)
            AvatarMood.CURIOUS -> Color(0xFF00F3FF)
            AvatarMood.FOCUSED -> palette.primary
            AvatarMood.CALM -> palette.secondary
        }
        val washAlpha = (0.14f + energy * 0.14f + 0.05f * kotlin.math.abs(sin(pulsePhase))).coerceIn(0.08f, 0.34f)
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color.Transparent,
                0.62f to Color.Transparent,
                0.88f to palette.primary.copy(alpha = washAlpha * 0.7f),
                1.0f to moodTint.copy(alpha = washAlpha)
            ),
            radius = portraitRadius,
            center = center
        )

        // PortraitStyle-driven finish overlays so style=cyber|ethereal|flowing|structured all have distinct looks
        when (config.portraitStyle) {
            PortraitStyle.CYBER -> {
                val arcAlpha = (0.35f + energy * 0.35f + 0.18f * kotlin.math.abs(sin(pulsePhase * 1.6f))).coerceAtMost(0.85f)
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(Color.Transparent, palette.primary.copy(alpha = arcAlpha), palette.highlight.copy(alpha = arcAlpha), Color.Transparent),
                        center = center
                    ),
                    startAngle = (orbitDeg * 1.4f) % 360f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(center.x - portraitRadius * 0.92f, center.y - portraitRadius * 0.92f),
                    size = Size(portraitRadius * 1.84f, portraitRadius * 1.84f),
                    style = Stroke(width = if (highDetail) 2.4f else 1.5f, cap = StrokeCap.Round)
                )
            }
            PortraitStyle.ETHEREAL -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to palette.highlight.copy(alpha = 0.06f + energy * 0.08f),
                        0.75f to palette.secondary.copy(alpha = 0.10f),
                        1.0f to palette.primary.copy(alpha = 0.24f)
                    ),
                    radius = portraitRadius,
                    center = center
                )
            }
            PortraitStyle.FLOWING -> {
                drawArc(
                    brush = Brush.linearGradient(
                        listOf(palette.primary.copy(alpha = 0.42f), palette.secondary.copy(alpha = 0.36f))
                    ),
                    startAngle = 195f + sin(pulsePhase) * 18f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(center.x - portraitRadius * 0.90f, center.y - portraitRadius * 0.90f),
                    size = Size(portraitRadius * 1.80f, portraitRadius * 1.80f),
                    style = Stroke(width = if (highDetail) 2.2f else 1.3f, cap = StrokeCap.Round)
                )
            }
            PortraitStyle.STRUCTURED -> {
                drawCircle(
                    color = palette.primary.copy(alpha = 0.32f + moodLift * 0.08f),
                    radius = portraitRadius * 0.92f,
                    center = center,
                    style = Stroke(width = if (highDetail) 2.0f else 1.2f)
                )
            }
        }

        // Subtle inner glass vignette
        if (highDetail) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.74f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = 0.36f),
                    center = center,
                    radius = portraitRadius
                ),
                radius = portraitRadius,
                center = center
            )
        }
    }
}

private fun DrawScope.drawThinkingSparks(
    isPortrait: Boolean,
    center: Offset,
    radius: Float,
    palette: PaletteColors,
    orbitDeg: Float,
    pulsePhase: Float
) {
    val originY = if (isPortrait) center.y - radius * 0.62f else center.y
    val spread = if (isPortrait) radius * 0.22f else radius * 0.48f
    val orbitRad = Math.toRadians(orbitDeg.toDouble()).toFloat()
    for (i in 0 until 3) {
        val a = orbitRad * 2.2f + (i * 2f * PI.toFloat()) / 3f
        val px = center.x + cos(a) * spread
        val py = originY + sin(a) * if (isPortrait) radius * 0.06f else spread
        val alpha = (0.45f + 0.40f * kotlin.math.abs(sin(pulsePhase + i))).coerceIn(0.25f, 0.95f)
        val sparkColor = if (i == 1) palette.highlight else palette.primary
        drawCircle(
            color = sparkColor.copy(alpha = alpha),
            radius = radius * (0.020f + if (i == 1) 0.009f else 0f),
            center = Offset(px, py)
        )
    }
}

private fun DrawScope.drawBackAura(
    aura: AvatarAura,
    center: Offset,
    radius: Float,
    palette: PaletteColors,
    energy: Float,
    orbitDeg: Float,
    pulsePhase: Float,
    highDetail: Boolean
) {
    when (aura) {
        AvatarAura.NONE -> Unit
        AvatarAura.HALO_RING -> {
            rotate(orbitDeg * 0.35f, pivot = center) {
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(palette.primary.copy(alpha = 0.65f), palette.secondary.copy(alpha = 0.25f))
                    ),
                    topLeft = Offset(center.x - radius * 0.92f, center.y - radius * 0.88f),
                    size = Size(radius * 1.84f, radius * 1.76f),
                    style = Stroke(width = if (highDetail) 2.8f else 1.8f)
                )
            }
        }
        AvatarAura.ORBIT_PARTICLES -> {
            val count = if (highDetail) 10 else 5
            for (i in 0 until count) {
                val angle = Math.toRadians((orbitDeg + i * (360f / count)).toDouble())
                val rX = radius * (0.82f + 0.08f * sin(pulsePhase + i))
                val rY = radius * 0.68f
                val px = center.x + (cos(angle) * rX).toFloat()
                val py = center.y + (sin(angle) * rY).toFloat()
                if (sin(angle) < 0.0) {
                    drawCircle(
                        color = palette.secondary.copy(alpha = 0.55f + energy * 0.3f),
                        radius = if (highDetail) 3.6f else 2.2f,
                        center = Offset(px, py)
                    )
                }
            }
        }
        AvatarAura.SOLAR_FLARE -> {
            val rays = if (highDetail) 16 else 8
            for (i in 0 until rays) {
                val a = Math.toRadians((orbitDeg * 0.5f + i * (360f / rays)).toDouble())
                val inner = radius * 0.68f
                val outer = radius * (0.92f + 0.09f * sin(pulsePhase * 2f + i) * (0.4f + energy))
                drawLine(
                    color = palette.primary.copy(alpha = 0.35f + energy * 0.3f),
                    start = Offset(center.x + (cos(a) * inner).toFloat(), center.y + (sin(a) * inner).toFloat()),
                    end = Offset(center.x + (cos(a) * outer).toFloat(), center.y + (sin(a) * outer).toFloat()),
                    strokeWidth = if (highDetail) 2.2f else 1.4f,
                    cap = StrokeCap.Round
                )
            }
        }
        AvatarAura.PRISM_SHIELD -> {
            val path = regularPolygonPath(center, radius * 0.93f, 6, orbitDeg * 0.25f)
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    listOf(palette.primary.copy(alpha = 0.45f), palette.secondary.copy(alpha = 0.45f))
                ),
                style = Stroke(width = if (highDetail) 2.5f else 1.6f)
            )
        }
    }
}

private fun DrawScope.drawFrontAura(
    aura: AvatarAura,
    center: Offset,
    radius: Float,
    palette: PaletteColors,
    energy: Float,
    orbitDeg: Float,
    pulsePhase: Float,
    highDetail: Boolean
) {
    when (aura) {
        AvatarAura.NONE -> Unit
        AvatarAura.HALO_RING -> {
            if (highDetail) {
                drawArc(
                    color = palette.highlight.copy(alpha = 0.5f + energy * 0.35f),
                    startAngle = (orbitDeg % 360f),
                    sweepAngle = 55f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius * 0.94f, center.y - radius * 0.94f),
                    size = Size(radius * 1.88f, radius * 1.88f),
                    style = Stroke(width = 2.6f, cap = StrokeCap.Round)
                )
            }
        }
        AvatarAura.ORBIT_PARTICLES -> {
            val count = if (highDetail) 10 else 5
            for (i in 0 until count) {
                val angle = Math.toRadians((orbitDeg + i * (360f / count)).toDouble())
                val rX = radius * (0.86f + 0.06f * cos(pulsePhase + i))
                val rY = radius * 0.72f
                val px = center.x + (cos(angle) * rX).toFloat()
                val py = center.y + (sin(angle) * rY).toFloat()
                if (sin(angle) >= 0.0) {
                    drawCircle(
                        color = palette.highlight.copy(alpha = 0.78f),
                        radius = if (highDetail) 4.2f else 2.5f,
                        center = Offset(px, py)
                    )
                }
            }
        }
        AvatarAura.SOLAR_FLARE -> {
            if (highDetail) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.Transparent, palette.primary.copy(alpha = 0.16f + energy * 0.14f)),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }
        }
        AvatarAura.PRISM_SHIELD -> {
            val innerHex = regularPolygonPath(center, radius * 0.98f, 6, -orbitDeg * 0.18f)
            drawPath(
                path = innerHex,
                color = palette.highlight.copy(alpha = 0.28f + energy * 0.22f),
                style = Stroke(width = 1.4f)
            )
        }
    }
}

private fun DrawScope.drawPortraitAvatar(
    config: AvatarConfig,
    palette: PaletteColors,
    center: Offset,
    radius: Float,
    moodLift: Float,
    eyeOpenness: Float,
    energy: Float,
    pulsePhase: Float,
    highDetail: Boolean
) {
    val headCenter = Offset(center.x, center.y - radius * 0.06f)
    val headW = radius * when (config.portraitStyle) {
        PortraitStyle.STRUCTURED -> 0.72f
        PortraitStyle.FLOWING -> 0.68f
        PortraitStyle.ETHEREAL -> 0.66f
        PortraitStyle.CYBER -> 0.70f
    }
    val headH = radius * 0.84f

    // 1. Back Hair Volume
    drawBackHair(config.hairStyle, headCenter, headW, headH, palette)

    // 2. Shoulders & Attire
    drawAttire(config.attire, center, radius, palette, highDetail)

    // 3. Neck & Chin Cast Shadow
    val neckW = headW * 0.34f
    val neckTop = headCenter.y + headH * 0.34f
    val neckH = radius * 0.34f
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(palette.skinShadow, palette.skinMid),
            startY = neckTop,
            endY = neckTop + neckH
        ),
        topLeft = Offset(center.x - neckW / 2f, neckTop),
        size = Size(neckW, neckH),
        cornerRadius = CornerRadius(neckW * 0.35f, neckW * 0.35f)
    )

    // 4. Illustrated Face with Multi-Stop Radial Skin Shading
    val facePath = Path().apply {
        val left = headCenter.x - headW * 0.5f
        val right = headCenter.x + headW * 0.5f
        val top = headCenter.y - headH * 0.48f
        val jawY = headCenter.y + headH * 0.24f
        val chinY = headCenter.y + headH * 0.50f
        val chinWidth = if (config.portraitStyle == PortraitStyle.STRUCTURED) headW * 0.16f else headW * 0.09f

        moveTo(headCenter.x, top)
        cubicTo(right * 1.01f, top, right, headCenter.y - headH * 0.05f, right * 0.985f, jawY)
        cubicTo(right * 0.94f, chinY * 0.96f, headCenter.x + chinWidth, chinY, headCenter.x, chinY)
        cubicTo(headCenter.x - chinWidth, chinY, left + (right - left) * 0.06f, chinY * 0.96f, left + (right - left) * 0.015f, jawY)
        cubicTo(left, headCenter.y - headH * 0.05f, left * 0.99f, top, headCenter.x, top)
        close()
    }

    drawPath(
        path = facePath,
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to palette.skinLight,
                0.62f to palette.skinMid,
                1.0f to palette.skinShadow
            ),
            center = Offset(headCenter.x - headW * 0.12f, headCenter.y - headH * 0.12f),
            radius = headH * 0.72f
        )
    )

    // Subtle cheek blush & chin shadow for portrait depth
    if (highDetail) {
        val blushAlpha = if (config.mood == AvatarMood.WARM) 0.24f else 0.12f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFFF7A96).copy(alpha = blushAlpha), Color.Transparent),
                center = Offset(headCenter.x - headW * 0.28f, headCenter.y + headH * 0.1f),
                radius = headW * 0.2f
            ),
            radius = headW * 0.2f,
            center = Offset(headCenter.x - headW * 0.28f, headCenter.y + headH * 0.1f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFFF7A96).copy(alpha = blushAlpha), Color.Transparent),
                center = Offset(headCenter.x + headW * 0.28f, headCenter.y + headH * 0.1f),
                radius = headW * 0.2f
            ),
            radius = headW * 0.2f,
            center = Offset(headCenter.x + headW * 0.28f, headCenter.y + headH * 0.1f)
        )
        // Forehead bangs shadow
        drawOval(
            color = palette.skinShadow.copy(alpha = 0.28f),
            topLeft = Offset(headCenter.x - headW * 0.42f, headCenter.y - headH * 0.36f),
            size = Size(headW * 0.84f, headH * 0.20f)
        )
    }

    // 5. Layered Expressive Eyes (sclera, limbal ring, radial iris, pupil, dual catchlights, lashes)
    val eyeY = headCenter.y + headH * 0.01f
    val eyeSpacing = headW * 0.22f
    val eyeW = headW * 0.21f
    val eyeH = headH * 0.125f * eyeOpenness

    drawExpressiveEye(
        center = Offset(headCenter.x - eyeSpacing, eyeY),
        eyeW = eyeW,
        eyeH = eyeH,
        palette = palette,
        highDetail = highDetail,
        isLeft = true
    )
    drawExpressiveEye(
        center = Offset(headCenter.x + eyeSpacing, eyeY),
        eyeW = eyeW,
        eyeH = eyeH,
        palette = palette,
        highDetail = highDetail,
        isLeft = false
    )

    // 6. Curved Expressive Brows
    val browY = eyeY - headH * 0.12f - (moodLift * headH * 0.025f)
    val browTilt = when (config.mood) {
        AvatarMood.FOCUSED, AvatarMood.ALERT -> headH * 0.032f
        AvatarMood.CURIOUS -> -headH * 0.028f
        else -> -headH * 0.012f
    }
    val browStroke = Stroke(width = if (highDetail) 3.2f else 2.0f, cap = StrokeCap.Round)
    val leftBrow = Path().apply {
        moveTo(headCenter.x - eyeSpacing - eyeW * 0.6f, browY + browTilt * 0.4f)
        quadraticTo(
            headCenter.x - eyeSpacing,
            browY - headH * 0.04f,
            headCenter.x - eyeSpacing + eyeW * 0.55f,
            browY + browTilt
        )
    }
    val rightBrow = Path().apply {
        moveTo(headCenter.x + eyeSpacing - eyeW * 0.55f, browY + browTilt)
        quadraticTo(
            headCenter.x + eyeSpacing,
            browY - headH * 0.04f,
            headCenter.x + eyeSpacing + eyeW * 0.6f,
            browY + browTilt * 0.4f
        )
    }
    drawPath(leftBrow, color = palette.hairBase, style = browStroke)
    drawPath(rightBrow, color = palette.hairBase, style = browStroke)

    // 7. Subtle Nose & Expressive Mouth
    if (highDetail) {
        val noseY = headCenter.y + headH * 0.14f
        drawLine(
            color = palette.skinShadow.copy(alpha = 0.55f),
            start = Offset(headCenter.x, eyeY + headH * 0.07f),
            end = Offset(headCenter.x - headW * 0.018f, noseY),
            strokeWidth = 1.6f,
            cap = StrokeCap.Round
        )
    }
    val mouthY = headCenter.y + headH * 0.27f
    val mouthW = headW * 0.24f
    val mouthCurve = moodLift * headH * 0.065f
    val mouthPath = Path().apply {
        moveTo(headCenter.x - mouthW * 0.5f, mouthY)
        quadraticTo(headCenter.x, mouthY + mouthCurve, headCenter.x + mouthW * 0.5f, mouthY)
    }
    drawPath(
        path = mouthPath,
        color = Color(0xFF9E4B5A),
        style = Stroke(width = if (highDetail) 2.8f else 2.0f, cap = StrokeCap.Round)
    )

    // 8. Portrait Style Accent Details (Cyber visor marks / Ethereal forehead sigil)
    if (highDetail) {
        when (config.portraitStyle) {
            PortraitStyle.CYBER -> {
                val glow = palette.primary.copy(alpha = 0.65f + 0.25f * sin(pulsePhase))
                drawLine(
                    color = glow,
                    start = Offset(headCenter.x - headW * 0.42f, eyeY + headH * 0.06f),
                    end = Offset(headCenter.x - headW * 0.26f, eyeY + headH * 0.11f),
                    strokeWidth = 1.8f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = glow,
                    start = Offset(headCenter.x + headW * 0.42f, eyeY + headH * 0.06f),
                    end = Offset(headCenter.x + headW * 0.26f, eyeY + headH * 0.11f),
                    strokeWidth = 1.8f,
                    cap = StrokeCap.Round
                )
            }
            PortraitStyle.ETHEREAL -> {
                drawCircle(
                    color = palette.highlight.copy(alpha = 0.7f + energy * 0.25f),
                    radius = headW * 0.032f,
                    center = Offset(headCenter.x, browY - headH * 0.06f)
                )
            }
            else -> Unit
        }
    }

    // 9. Front Bangs & Hair Sheen
    drawFrontHairAndSheen(config.hairStyle, headCenter, headW, headH, palette, highDetail)

    // 10. Cosmetic finish — lip volume, rim light, strands, style marks (no layout change)
    drawPortraitFinish(
        config = config,
        palette = palette,
        headCenter = headCenter,
        headW = headW,
        headH = headH,
        moodLift = moodLift,
        energy = energy,
        pulsePhase = pulsePhase,
        highDetail = highDetail,
        mouthY = mouthY,
        mouthW = mouthW
    )
}

private fun DrawScope.drawPortraitFinish(
    config: AvatarConfig,
    palette: PaletteColors,
    headCenter: Offset,
    headW: Float,
    headH: Float,
    moodLift: Float,
    energy: Float,
    pulsePhase: Float,
    highDetail: Boolean,
    mouthY: Float,
    mouthW: Float
) {
    if (!highDetail) return

    drawArc(
        color = palette.highlight.copy(alpha = 0.26f + energy * 0.14f),
        startAngle = -78f,
        sweepAngle = 70f,
        useCenter = false,
        topLeft = Offset(headCenter.x - headW * 0.40f, headCenter.y - headH * 0.40f),
        size = Size(headW * 0.86f, headH * 0.92f),
        style = Stroke(width = 2.1f, cap = StrokeCap.Round)
    )

    drawLine(
        color = palette.skinLight.copy(alpha = 0.5f),
        start = Offset(headCenter.x - headW * 0.012f, headCenter.y + headH * 0.02f),
        end = Offset(headCenter.x - headW * 0.028f, headCenter.y + headH * 0.15f),
        strokeWidth = 1.35f,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = palette.skinShadow.copy(alpha = 0.32f),
        radius = headW * 0.016f,
        center = Offset(headCenter.x - headW * 0.04f, headCenter.y + headH * 0.17f)
    )
    drawCircle(
        color = palette.skinShadow.copy(alpha = 0.32f),
        radius = headW * 0.016f,
        center = Offset(headCenter.x + headW * 0.018f, headCenter.y + headH * 0.17f)
    )

    val lip = Path().apply {
        val lift = moodLift * headH * 0.035f
        moveTo(headCenter.x - mouthW * 0.42f, mouthY + headH * 0.012f)
        quadraticTo(
            headCenter.x,
            mouthY + headH * 0.05f + lift,
            headCenter.x + mouthW * 0.42f,
            mouthY + headH * 0.012f
        )
        quadraticTo(
            headCenter.x,
            mouthY - headH * 0.008f + lift * 0.25f,
            headCenter.x - mouthW * 0.42f,
            mouthY + headH * 0.012f
        )
        close()
    }
    drawPath(path = lip, color = Color(0xFFC46B78).copy(alpha = 0.7f))

    when (config.hairStyle) {
        HairStyle.LONG_WAVE, HairStyle.HIGH_PONY -> {
            val strand = palette.primary.copy(alpha = 0.18f + 0.08f * kotlin.math.abs(sin(pulsePhase)))
            drawLine(
                color = strand,
                start = Offset(headCenter.x - headW * 0.46f, headCenter.y - headH * 0.04f),
                end = Offset(headCenter.x - headW * 0.60f, headCenter.y + headH * 0.58f),
                strokeWidth = 1.8f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = strand.copy(alpha = strand.alpha * 0.8f),
                start = Offset(headCenter.x + headW * 0.48f, headCenter.y),
                end = Offset(headCenter.x + headW * 0.64f, headCenter.y + headH * 0.64f),
                strokeWidth = 1.5f,
                cap = StrokeCap.Round
            )
        }
        HairStyle.BRAIDED_CROWN -> {
            for (i in 0 until 7) {
                val t = i / 6f
                val ang = Math.toRadians((206.0 + t * 128.0))
                val bx = headCenter.x + (cos(ang) * headW * 0.50f).toFloat()
                val by = headCenter.y - headH * 0.18f + (sin(ang) * headH * 0.16f).toFloat()
                drawCircle(
                    color = if (i % 2 == 0) palette.hairBase else palette.hairShade,
                    radius = headW * 0.05f,
                    center = Offset(bx, by)
                )
            }
        }
        else -> Unit
    }

    when (config.portraitStyle) {
        PortraitStyle.ETHEREAL -> {
            drawOval(
                color = palette.highlight.copy(alpha = 0.10f + energy * 0.08f),
                topLeft = Offset(headCenter.x - headW * 0.72f, headCenter.y - headH * 0.70f),
                size = Size(headW * 1.44f, headH * 1.32f),
                style = Stroke(width = 1.3f)
            )
        }
        PortraitStyle.CYBER -> {
            val glow = palette.primary.copy(alpha = 0.42f + 0.18f * sin(pulsePhase))
            drawLine(
                color = glow,
                start = Offset(headCenter.x - headW * 0.16f, headCenter.y - headH * 0.20f),
                end = Offset(headCenter.x + headW * 0.20f, headCenter.y - headH * 0.22f),
                strokeWidth = 1.15f,
                cap = StrokeCap.Round
            )
        }
        PortraitStyle.STRUCTURED -> {
            drawLine(
                color = palette.skinShadow.copy(alpha = 0.32f),
                start = Offset(headCenter.x + headW * 0.16f, headCenter.y + headH * 0.08f),
                end = Offset(headCenter.x + headW * 0.30f, headCenter.y + headH * 0.22f),
                strokeWidth = 1.2f,
                cap = StrokeCap.Round
            )
        }
        PortraitStyle.FLOWING -> {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(palette.highlight.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(headCenter.x - headW * 0.08f, headCenter.y - headH * 0.18f),
                    radius = headW * 0.42f
                ),
                radius = headW * 0.42f,
                center = Offset(headCenter.x - headW * 0.08f, headCenter.y - headH * 0.18f)
            )
        }
    }
}

private fun DrawScope.drawExpressiveEye(
    center: Offset,
    eyeW: Float,
    eyeH: Float,
    palette: PaletteColors,
    highDetail: Boolean,
    isLeft: Boolean
) {
    // Sclera
    drawOval(
        color = Color(0xFFF7FAFF),
        topLeft = Offset(center.x - eyeW * 0.5f, center.y - eyeH * 0.5f),
        size = Size(eyeW, eyeH)
    )

    val irisR = min(eyeW * 0.34f, eyeH * 0.46f)
    if (irisR > 1.2f) {
        // Limbal ring
        drawCircle(
            color = palette.hairShade,
            radius = irisR * 1.08f,
            center = center
        )
        // Radial iris
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.highlight, palette.primary, palette.secondary),
                center = Offset(center.x, center.y + irisR * 0.15f),
                radius = irisR
            ),
            radius = irisR,
            center = center
        )
        // Pupil
        drawCircle(
            color = Color(0xFF070712),
            radius = irisR * 0.46f,
            center = center
        )
        // Dual catchlights
        if (highDetail) {
            drawCircle(
                color = Color.White.copy(alpha = 0.95f),
                radius = irisR * 0.24f,
                center = Offset(center.x - irisR * 0.32f, center.y - irisR * 0.32f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.7f),
                radius = irisR * 0.12f,
                center = Offset(center.x + irisR * 0.28f, center.y + irisR * 0.25f)
            )
        }
    }

    // Tapered upper lash arc
    val lashPath = Path().apply {
        val wing = if (isLeft) -eyeW * 0.12f else eyeW * 0.12f
        moveTo(center.x - eyeW * 0.54f + if (isLeft) wing else 0f, center.y)
        quadraticTo(center.x, center.y - eyeH * 0.72f, center.x + eyeW * 0.54f + if (!isLeft) wing else 0f, center.y)
    }
    drawPath(
        path = lashPath,
        color = Color(0xFF0B0A18),
        style = Stroke(width = if (highDetail) 3.2f else 2.0f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawBackHair(
    hairStyle: HairStyle,
    headCenter: Offset,
    headW: Float,
    headH: Float,
    palette: PaletteColors
) {
    val hairBrush = Brush.verticalGradient(
        listOf(palette.hairBase, palette.hairShade),
        startY = headCenter.y - headH * 0.65f,
        endY = headCenter.y + headH * 0.9f
    )
    when (hairStyle) {
        HairStyle.LONG_WAVE -> {
            val path = Path().apply {
                moveTo(headCenter.x - headW * 0.66f, headCenter.y - headH * 0.2f)
                cubicTo(
                    headCenter.x - headW * 0.85f, headCenter.y + headH * 0.35f,
                    headCenter.x - headW * 0.70f, headCenter.y + headH * 0.88f,
                    headCenter.x - headW * 0.35f, headCenter.y + headH * 0.92f
                )
                lineTo(headCenter.x + headW * 0.35f, headCenter.y + headH * 0.92f)
                cubicTo(
                    headCenter.x + headW * 0.70f, headCenter.y + headH * 0.88f,
                    headCenter.x + headW * 0.85f, headCenter.y + headH * 0.35f,
                    headCenter.x + headW * 0.66f, headCenter.y - headH * 0.2f
                )
                cubicTo(
                    headCenter.x + headW * 0.58f, headCenter.y - headH * 0.72f,
                    headCenter.x - headW * 0.58f, headCenter.y - headH * 0.72f,
                    headCenter.x - headW * 0.66f, headCenter.y - headH * 0.2f
                )
                close()
            }
            drawPath(path, brush = hairBrush)
        }
        HairStyle.SLEEK_BOB -> {
            drawOval(
                brush = hairBrush,
                topLeft = Offset(headCenter.x - headW * 0.66f, headCenter.y - headH * 0.60f),
                size = Size(headW * 1.32f, headH * 1.18f)
            )
        }
        HairStyle.HIGH_PONY -> {
            // High ponytail plume behind crown
            drawOval(
                brush = hairBrush,
                topLeft = Offset(headCenter.x - headW * 0.26f, headCenter.y - headH * 0.86f),
                size = Size(headW * 0.52f, headH * 0.52f)
            )
            drawOval(
                brush = hairBrush,
                topLeft = Offset(headCenter.x - headW * 0.58f, headCenter.y - headH * 0.58f),
                size = Size(headW * 1.16f, headH * 0.96f)
            )
        }
        HairStyle.SHORT_CROP -> {
            drawOval(
                brush = hairBrush,
                topLeft = Offset(headCenter.x - headW * 0.58f, headCenter.y - headH * 0.60f),
                size = Size(headW * 1.16f, headH * 0.84f)
            )
        }
        HairStyle.BRAIDED_CROWN -> {
            drawOval(
                brush = hairBrush,
                topLeft = Offset(headCenter.x - headW * 0.64f, headCenter.y - headH * 0.66f),
                size = Size(headW * 1.28f, headH * 1.06f)
            )
            drawArc(
                color = palette.primary.copy(alpha = 0.55f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(headCenter.x - headW * 0.56f, headCenter.y - headH * 0.60f),
                size = Size(headW * 1.12f, headH * 0.55f),
                style = Stroke(width = 4.5f, cap = StrokeCap.Round)
            )
        }
    }
}

private fun DrawScope.drawFrontHairAndSheen(
    hairStyle: HairStyle,
    headCenter: Offset,
    headW: Float,
    headH: Float,
    palette: PaletteColors,
    highDetail: Boolean
) {
    val bangsPath = Path().apply {
        val topY = headCenter.y - headH * 0.55f
        moveTo(headCenter.x - headW * 0.54f, headCenter.y - headH * 0.08f)
        cubicTo(
            headCenter.x - headW * 0.50f, topY,
            headCenter.x + headW * 0.50f, topY,
            headCenter.x + headW * 0.54f, headCenter.y - headH * 0.08f
        )
        when (hairStyle) {
            HairStyle.SLEEK_BOB, HairStyle.SHORT_CROP -> {
                quadraticTo(headCenter.x + headW * 0.16f, headCenter.y - headH * 0.25f, headCenter.x, headCenter.y - headH * 0.18f)
                quadraticTo(headCenter.x - headW * 0.22f, headCenter.y - headH * 0.28f, headCenter.x - headW * 0.54f, headCenter.y - headH * 0.08f)
            }
            else -> {
                quadraticTo(headCenter.x + headW * 0.22f, headCenter.y - headH * 0.30f, headCenter.x + headW * 0.05f, headCenter.y - headH * 0.14f)
                quadraticTo(headCenter.x - headW * 0.12f, headCenter.y - headH * 0.30f, headCenter.x - headW * 0.54f, headCenter.y - headH * 0.08f)
            }
        }
        close()
    }
    drawPath(
        path = bangsPath,
        brush = Brush.verticalGradient(
            listOf(palette.hairBase, palette.hairShade),
            startY = headCenter.y - headH * 0.6f,
            endY = headCenter.y
        )
    )

    if (highDetail) {
        // Hair sheen highlight arc
        drawArc(
            color = palette.primary.copy(alpha = 0.36f),
            startAngle = 215f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(headCenter.x - headW * 0.42f, headCenter.y - headH * 0.48f),
            size = Size(headW * 0.84f, headH * 0.38f),
            style = Stroke(width = 3.0f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawAttire(
    attire: AvatarAttire,
    center: Offset,
    radius: Float,
    palette: PaletteColors,
    highDetail: Boolean
) {
    val shoulderTop = center.y + radius * 0.46f
    val shoulderPath = Path().apply {
        moveTo(center.x - radius * 0.72f, center.y + radius * 0.96f)
        quadraticTo(center.x - radius * 0.58f, shoulderTop, center.x, shoulderTop - radius * 0.04f)
        quadraticTo(center.x + radius * 0.58f, shoulderTop, center.x + radius * 0.72f, center.y + radius * 0.96f)
        close()
    }
    drawPath(
        path = shoulderPath,
        brush = Brush.verticalGradient(
            listOf(palette.attirePrimary, Color(0xFF060612)),
            startY = shoulderTop,
            endY = center.y + radius
        )
    )

    if (!highDetail) return

    when (attire) {
        AvatarAttire.CYBER_JACKET -> {
            val collar = Path().apply {
                moveTo(center.x - radius * 0.30f, shoulderTop + radius * 0.05f)
                lineTo(center.x - radius * 0.16f, shoulderTop + radius * 0.32f)
                lineTo(center.x + radius * 0.16f, shoulderTop + radius * 0.32f)
                lineTo(center.x + radius * 0.30f, shoulderTop + radius * 0.05f)
            }
            drawPath(collar, color = palette.attireAccent.copy(alpha = 0.85f), style = Stroke(width = 2.6f, join = StrokeJoin.Round))
        }
        AvatarAttire.TACTICAL_COLLAR -> {
            drawLine(
                color = palette.attireAccent.copy(alpha = 0.8f),
                start = Offset(center.x - radius * 0.24f, shoulderTop + radius * 0.08f),
                end = Offset(center.x + radius * 0.24f, shoulderTop + radius * 0.08f),
                strokeWidth = 3.2f,
                cap = StrokeCap.Round
            )
        }
        AvatarAttire.ETHEREAL_DRAPE -> {
            drawArc(
                color = palette.highlight.copy(alpha = 0.65f),
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.36f, shoulderTop - radius * 0.08f),
                size = Size(radius * 0.72f, radius * 0.34f),
                style = Stroke(width = 2.2f)
            )
        }
        AvatarAttire.MINIMAL_TURTLENECK -> {
            drawRoundRect(
                color = palette.attirePrimary,
                topLeft = Offset(center.x - radius * 0.18f, shoulderTop - radius * 0.10f),
                size = Size(radius * 0.36f, radius * 0.22f),
                cornerRadius = CornerRadius(8f, 8f)
            )
        }
    }
}

private fun DrawScope.drawGeometricAvatar(
    form: GeometricForm,
    palette: PaletteColors,
    center: Offset,
    radius: Float,
    orbitDeg: Float,
    pulsePhase: Float,
    energy: Float,
    highDetail: Boolean
) {
    val pulseScale = 1f + sin(pulsePhase) * (0.04f + energy * 0.05f)
    val r = radius * pulseScale

    when (form) {
        GeometricForm.CRYSTAL -> {
            val diamond = Path().apply {
                moveTo(center.x, center.y - r)
                lineTo(center.x + r * 0.72f, center.y)
                lineTo(center.x, center.y + r)
                lineTo(center.x - r * 0.72f, center.y)
                close()
            }
            drawPath(
                path = diamond,
                brush = Brush.linearGradient(
                    listOf(palette.highlight, palette.primary, palette.secondary),
                    start = Offset(center.x - r, center.y - r),
                    end = Offset(center.x + r, center.y + r)
                )
            )
            if (highDetail) {
                // 3D inner facets
                drawLine(palette.highlight.copy(alpha = 0.85f), Offset(center.x, center.y - r), Offset(center.x, center.y + r), 2f)
                drawLine(palette.highlight.copy(alpha = 0.55f), Offset(center.x - r * 0.72f, center.y), Offset(center.x + r * 0.72f, center.y), 1.8f)
                val facet = Path().apply {
                    moveTo(center.x, center.y - r * 0.88f)
                    lineTo(center.x + r * 0.26f, center.y - r * 0.04f)
                    lineTo(center.x, center.y + r * 0.16f)
                    lineTo(center.x - r * 0.16f, center.y - r * 0.06f)
                    close()
                }
                drawPath(path = facet, color = palette.highlight.copy(alpha = 0.26f))
                drawPath(diamond, color = palette.highlight, style = Stroke(width = 2.2f))
            }
        }
        GeometricForm.ORB -> {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to palette.highlight,
                        0.45f to palette.primary,
                        0.82f to palette.secondary,
                        1.0f to Color(0xFF0A0A22)
                    ),
                    center = Offset(center.x - r * 0.28f, center.y - r * 0.28f),
                    radius = r * 1.25f
                ),
                radius = r * 0.82f,
                center = center
            )
            if (highDetail) {
                rotate(orbitDeg * 0.6f, pivot = center) {
                    drawOval(
                        color = palette.highlight.copy(alpha = 0.65f),
                        topLeft = Offset(center.x - r * 1.05f, center.y - r * 0.30f),
                        size = Size(r * 2.10f, r * 0.60f),
                        style = Stroke(width = 2.4f)
                    )
                }
                drawCircle(
                    color = Color.White.copy(alpha = 0.55f),
                    radius = r * 0.11f,
                    center = Offset(center.x - r * 0.26f, center.y - r * 0.30f)
                )
            }
        }
        GeometricForm.STAR -> {
            val star = starPolygonPath(center, r, r * 0.44f, 6, orbitDeg * 0.35f)
            drawPath(
                path = star,
                brush = Brush.radialGradient(
                    listOf(palette.highlight, palette.primary, palette.secondary),
                    center = center,
                    radius = r
                )
            )
            if (highDetail) {
                drawPath(star, color = palette.highlight.copy(alpha = 0.85f), style = Stroke(width = 2f))
                val innerStar = starPolygonPath(center, r * 0.38f, r * 0.14f, 6, orbitDeg * 0.35f)
                drawPath(innerStar, color = Color.White.copy(alpha = 0.24f))
            }
        }
        GeometricForm.HEX -> {
            val outer = regularPolygonPath(center, r * 0.94f, 6, orbitDeg * 0.25f)
            val inner = regularPolygonPath(center, r * 0.54f, 6, -orbitDeg * 0.4f)
            drawPath(
                path = outer,
                brush = Brush.linearGradient(listOf(palette.primary.copy(alpha = 0.85f), palette.secondary.copy(alpha = 0.85f)))
            )
            drawPath(
                path = inner,
                color = Color(0xFF07071A)
            )
            drawPath(
                path = inner,
                color = palette.highlight,
                style = Stroke(width = if (highDetail) 2.5f else 1.5f)
            )
            if (highDetail) {
                drawCircle(
                    color = palette.primary.copy(alpha = 0.20f),
                    radius = r * 0.18f,
                    center = center
                )
                for (i in 0 until 6) {
                    val ang = Math.toRadians((orbitDeg * 0.25f + i * 60f).toDouble())
                    drawLine(
                        color = palette.highlight.copy(alpha = 0.36f),
                        start = Offset(
                            center.x + (cos(ang) * r * 0.54f).toFloat(),
                            center.y + (sin(ang) * r * 0.54f).toFloat()
                        ),
                        end = Offset(
                            center.x + (cos(ang) * r * 0.94f).toFloat(),
                            center.y + (sin(ang) * r * 0.94f).toFloat()
                        ),
                        strokeWidth = 1.3f
                    )
                }
            }
        }
        GeometricForm.PULSE_RING -> {
            val ringCount = if (highDetail) 4 else 2
            for (i in 0 until ringCount) {
                val frac = ((pulsePhase / (2f * PI.toFloat())) + i / ringCount.toFloat()) % 1f
                val ringR = r * (0.28f + frac * 0.78f)
                drawCircle(
                    color = palette.primary.copy(alpha = (1f - frac) * 0.9f),
                    radius = ringR,
                    center = center,
                    style = Stroke(width = if (highDetail) 3.2f else 2f)
                )
            }
            drawCircle(
                brush = Brush.radialGradient(listOf(palette.highlight, palette.primary), center = center, radius = r * 0.32f),
                radius = r * 0.28f,
                center = center
            )
        }
    }
}

private fun regularPolygonPath(center: Offset, radius: Float, sides: Int, rotationDeg: Float): Path {
    val path = Path()
    for (i in 0 until sides) {
        val angle = Math.toRadians((rotationDeg + i * (360f / sides)).toDouble())
        val x = center.x + (cos(angle) * radius).toFloat()
        val y = center.y + (sin(angle) * radius).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private fun starPolygonPath(
    center: Offset,
    outerR: Float,
    innerR: Float,
    points: Int,
    rotationDeg: Float
): Path {
    val path = Path()
    val total = points * 2
    for (i in 0 until total) {
        val r = if (i % 2 == 0) outerR else innerR
        val angle = Math.toRadians((rotationDeg + i * (360f / total)).toDouble())
        val x = center.x + (cos(angle) * r).toFloat()
        val y = center.y + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}
