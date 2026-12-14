package com.seven.companion.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.seven.companion.ui.theme.LocalSevenColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure Jetpack Compose Canvas emblem of an iridescent rock pigeon (Columba livia) in profile,
 * with a shimmering teal-to-plum neck collar, twin dark wing-bars, warm amber eye glint,
 * and a delicate moonlit halo. Cosmetic only; zero external assets.
 */
@Composable
fun PigeonCrestEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    showMoonHalo: Boolean = true,
    animated: Boolean = showMoonHalo,
) {
    val pigeon = LocalSevenColors.current
    val shimmer = if (animated) {
        val transition = rememberInfiniteTransition(label = "pigeon_shimmer")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "neck_shimmer",
        ).value
    } else {
        0.5f
    }

    val teal = pigeon.iridescentTeal
    val plum = pigeon.iridescentPlum
    val gold = pigeon.roostGold
    val silver = pigeon.doveSilver
    val slate = pigeon.wingBarSlate
    val isDark = pigeon.isDark

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val minDim = this.size.minDimension
        val center = Offset(w / 2f, h / 2f)

        if (showMoonHalo) {
            // Soft moonlit crest disc
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to lerp(teal, plum, shimmer).copy(alpha = if (isDark) 0.24f else 0.16f),
                    0.7f to plum.copy(alpha = if (isDark) 0.08f else 0.05f),
                    1.0f to Color.Transparent,
                    center = Offset(w * 0.48f, h * 0.44f),
                    radius = minDim * 0.50f,
                ),
                radius = minDim * 0.50f,
                center = center,
            )
            // Delicate crescent shimmer arc
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(teal.copy(alpha = 0.72f), plum.copy(alpha = 0.65f), gold.copy(alpha = 0.55f)),
                    start = Offset(0f, 0f),
                    end = Offset(w, h),
                ),
                startAngle = 195f,
                sweepAngle = 210f,
                useCenter = false,
                topLeft = Offset(minDim * 0.06f, minDim * 0.06f),
                size = Size(minDim * 0.88f, minDim * 0.88f),
                style = Stroke(width = (minDim * 0.045f).coerceAtLeast(1.1f), cap = StrokeCap.Round),
            )
        }

        // Sculpted pigeon body & swept tail silhouette
        val bodyColorLight = if (isDark) lerp(Color(0xFF9AA5BF), silver, 0.35f) else Color(0xFF7B859E)
        val bodyColorDark = if (isDark) Color(0xFF3E4761) else Color(0xFF47506B)

        val bodyPath = Path().apply {
            // Start at chest curve, sweep to tail, up across wing & crown
            moveTo(w * 0.56f, h * 0.26f)
            // Crown & forehead
            cubicTo(w * 0.68f, h * 0.20f, w * 0.78f, h * 0.26f, w * 0.76f, h * 0.36f)
            // Throat & rounded breast
            cubicTo(w * 0.76f, h * 0.48f, w * 0.73f, h * 0.64f, w * 0.56f, h * 0.72f)
            // Belly to swept tail tip
            cubicTo(w * 0.40f, h * 0.78f, w * 0.22f, h * 0.80f, w * 0.14f, h * 0.74f)
            // Tail upper edge
            lineTo(w * 0.28f, h * 0.60f)
            // Back & neck curve up to crown
            cubicTo(w * 0.34f, h * 0.46f, w * 0.44f, h * 0.34f, w * 0.56f, h * 0.26f)
            close()
        }
        drawPath(
            path = bodyPath,
            brush = Brush.linearGradient(
                colors = listOf(bodyColorLight, bodyColorDark),
                start = Offset(w * 0.65f, h * 0.24f),
                end = Offset(w * 0.18f, h * 0.78f),
            ),
        )

        // Iridescent teal -> plum neck collar sheen
        val neckCollar = Path().apply {
            moveTo(w * 0.53f, h * 0.35f)
            quadraticTo(w * 0.65f, h * 0.37f, w * 0.74f, h * 0.42f)
            quadraticTo(w * 0.72f, h * 0.52f, w * 0.62f, h * 0.53f)
            quadraticTo(w * 0.52f, h * 0.50f, w * 0.49f, h * 0.42f)
            close()
        }
        drawPath(
            path = neckCollar,
            brush = Brush.linearGradient(
                colors = listOf(
                    lerp(teal, plum, shimmer * 0.45f),
                    lerp(plum, teal, shimmer * 0.45f),
                ),
                start = Offset(w * 0.50f, h * 0.34f),
                end = Offset(w * 0.74f, h * 0.54f),
            ),
        )

        // Folded dove wing with iconic twin dark wing-bars
        val wingPath = Path().apply {
            moveTo(w * 0.50f, h * 0.48f)
            cubicTo(w * 0.58f, h * 0.52f, w * 0.56f, h * 0.67f, w * 0.26f, h * 0.70f)
            cubicTo(w * 0.30f, h * 0.58f, w * 0.38f, h * 0.48f, w * 0.50f, h * 0.48f)
            close()
        }
        drawPath(
            path = wingPath,
            color = lerp(bodyColorLight, silver, 0.22f),
        )
        val barStroke = (minDim * 0.048f).coerceAtLeast(1.2f)
        drawLine(
            color = slate.copy(alpha = 0.92f),
            start = Offset(w * 0.47f, h * 0.54f),
            end = Offset(w * 0.36f, h * 0.66f),
            strokeWidth = barStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = slate.copy(alpha = 0.85f),
            start = Offset(w * 0.53f, h * 0.57f),
            end = Offset(w * 0.44f, h * 0.67f),
            strokeWidth = barStroke * 0.85f,
            cap = StrokeCap.Round,
        )

        // Sleek beak + cere
        val beakPath = Path().apply {
            moveTo(w * 0.74f, h * 0.31f)
            lineTo(w * 0.86f, h * 0.34f)
            lineTo(w * 0.75f, h * 0.37f)
            close()
        }
        drawPath(path = beakPath, color = bodyColorDark)
        drawCircle(
            color = silver.copy(alpha = 0.92f),
            radius = (minDim * 0.032f).coerceAtLeast(1.0f),
            center = Offset(w * 0.745f, h * 0.32f),
        )

        // Warm amber pigeon eye glint
        drawCircle(
            color = gold,
            radius = (minDim * 0.042f).coerceAtLeast(1.3f),
            center = Offset(w * 0.69f, h * 0.31f),
        )
        drawCircle(
            color = Color(0xFF0A0D18),
            radius = (minDim * 0.020f).coerceAtLeast(0.7f),
            center = Offset(w * 0.695f, h * 0.31f),
        )
        // Catchlight — cosmetic glint only
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = (minDim * 0.012f).coerceAtLeast(0.6f),
            center = Offset(w * 0.678f, h * 0.298f),
        )
        // Second neck speckle so the collar reads as feather, not a flat patch
        drawCircle(
            color = lerp(teal, Color.White, 0.35f).copy(alpha = 0.55f),
            radius = (minDim * 0.018f).coerceAtLeast(0.7f),
            center = Offset(w * 0.60f, h * 0.44f),
        )
    }
}

/**
 * Serene, ultra-subtle Moonlit Roost & Drifting Iridescent Feathers backdrop.
 * Replaces harsh coordinate grids while keeping foreground text contrast effortless.
 */
@Composable
fun PigeonRoostBackdrop(
    modifier: Modifier = Modifier,
    animated: Boolean = true,
) {
    val pigeon = LocalSevenColors.current
    val drift: Float
    val breathe: Float
    if (animated) {
        val transition = rememberInfiniteTransition(label = "roost_backdrop")
        drift = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 16000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "feather_drift",
        ).value
        breathe = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "moon_breathe",
        ).value
    } else {
        drift = 0f
        breathe = 0.5f
    }

    val teal = pigeon.iridescentTeal
    val plum = pigeon.iridescentPlum
    val gold = pigeon.roostGold
    val isDark = pigeon.isDark
    val alphaScale = if (isDark) 1.0f else 0.55f

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Top-right soft iridescent twilight zenith bloom
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to plum.copy(alpha = (0.12f + 0.04f * breathe) * alphaScale),
                0.55f to teal.copy(alpha = 0.05f * alphaScale),
                1.0f to Color.Transparent,
                center = Offset(w * 0.86f, h * 0.10f),
                radius = w * 0.72f,
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.86f, h * 0.10f),
        )

        // Bottom-left soft teal feather mist
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to teal.copy(alpha = 0.09f * alphaScale),
                0.6f to plum.copy(alpha = 0.03f * alphaScale),
                1.0f to Color.Transparent,
                center = Offset(w * 0.12f, h * 0.88f),
                radius = w * 0.65f,
            ),
            radius = w * 0.65f,
            center = Offset(w * 0.12f, h * 0.88f),
        )

        // Delicate crescent moon watermark in upper-right sky
        val moonCenter = Offset(w * 0.86f, h * 0.12f)
        val moonR = (w * 0.055f).coerceIn(16f, 28f)
        drawArc(
            color = gold.copy(alpha = (0.20f + 0.06f * breathe) * alphaScale),
            startAngle = 30f,
            sweepAngle = 220f,
            useCenter = false,
            topLeft = Offset(moonCenter.x - moonR, moonCenter.y - moonR),
            size = Size(moonR * 2f, moonR * 2f),
            style = Stroke(width = 2.2f, cap = StrokeCap.Round),
        )

        // Subtle perched wire horizon + two quiet resting pigeon silhouettes near the bottom
        val wireY = h * 0.91f
        val wirePath = Path().apply {
            moveTo(0f, wireY - 10f)
            quadraticTo(w * 0.5f, wireY + 12f, w, wireY - 6f)
        }
        drawPath(
            path = wirePath,
            color = teal.copy(alpha = 0.09f * alphaScale),
            style = Stroke(width = 1.4f, cap = StrokeCap.Round),
        )
        drawRestingPigeonSilhouette(
            perchPoint = Offset(w * 0.78f, wireY + 2f),
            scale = (w * 0.055f).coerceIn(18f, 30f),
            facingLeft = true,
            color = plum.copy(alpha = 0.13f * alphaScale),
        )
        drawRestingPigeonSilhouette(
            perchPoint = Offset(w * 0.86f, wireY - 1f),
            scale = (w * 0.044f).coerceIn(14f, 24f),
            facingLeft = true,
            color = teal.copy(alpha = 0.11f * alphaScale),
        )

        // 5 slow drifting iridescent feathers
        for (i in 0 until 5) {
            val phase = (drift + i * 0.21f) % 1f
            val baseX = w * (0.14f + i * 0.19f)
            val swayX = sin((phase * 2.0 * PI) + i).toFloat() * 24f
            val fy = h * (0.08f + phase * 0.78f)
            val angle = -28f + cos((phase * 2.0 * PI) + i).toFloat() * 22f
            val featherColor = when (i % 3) {
                0 -> teal
                1 -> plum
                else -> gold
            }
            val fadeEdge = (sin(phase * PI).toFloat()).coerceIn(0f, 1f)
            drawDriftingFeather(
                center = Offset(baseX + swayX, fy),
                length = (22f + (i % 3) * 8f),
                angleDeg = angle,
                color = featherColor.copy(alpha = 0.12f * fadeEdge * alphaScale),
            )
        }
    }
}

/**
 * Delicate horizontal iridescent wing-shimmer divider with a tiny central quill diamond.
 */
@Composable
fun FeatherDivider(
    modifier: Modifier = Modifier,
) {
    val pigeon = LocalSevenColors.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
    ) {
        val cy = size.height / 2f
        val cx = size.width / 2f
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    pigeon.iridescentTeal.copy(alpha = 0.55f),
                    pigeon.iridescentPlum.copy(alpha = 0.65f),
                    pigeon.roostGold.copy(alpha = 0.55f),
                    Color.Transparent,
                )
            ),
            start = Offset(0f, cy),
            end = Offset(size.width, cy),
            strokeWidth = 1.4f,
            cap = StrokeCap.Round,
        )
        // Central iridescent feather diamond
        val r = 3.2f
        val diamond = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r * 1.6f, cy)
            lineTo(cx, cy + r)
            lineTo(cx - r * 1.6f, cy)
            close()
        }
        drawPath(path = diamond, color = pigeon.iridescentTeal.copy(alpha = 0.85f))
    }
}

private fun DrawScope.drawDriftingFeather(
    center: Offset,
    length: Float,
    angleDeg: Float,
    color: Color,
) {
    rotate(degrees = angleDeg, pivot = center) {
        val half = length / 2f
        val width = length * 0.28f
        val vane = Path().apply {
            moveTo(center.x - half, center.y)
            quadraticTo(center.x, center.y - width, center.x + half, center.y)
            quadraticTo(center.x, center.y + width, center.x - half, center.y)
            close()
        }
        drawPath(path = vane, color = color)
        drawLine(
            color = color.copy(alpha = (color.alpha * 1.6f).coerceAtMost(0.30f)),
            start = Offset(center.x - half * 1.15f, center.y),
            end = Offset(center.x + half, center.y),
            strokeWidth = 1.1f,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawRestingPigeonSilhouette(
    perchPoint: Offset,
    scale: Float,
    facingLeft: Boolean,
    color: Color,
) {
    val dir = if (facingLeft) -1f else 1f
    val px = perchPoint.x
    val py = perchPoint.y
    val silhouette = Path().apply {
        moveTo(px - dir * scale * 0.62f, py + scale * 0.14f) // tail tip dipping below wire
        quadraticTo(px - dir * scale * 0.25f, py - scale * 0.42f, px + dir * scale * 0.14f, py - scale * 0.56f)
        // Head dome
        cubicTo(
            px + dir * scale * 0.34f, py - scale * 0.70f,
            px + dir * scale * 0.52f, py - scale * 0.58f,
            px + dir * scale * 0.46f, py - scale * 0.42f,
        )
        // Breast curve back to wire
        cubicTo(
            px + dir * scale * 0.48f, py - scale * 0.18f,
            px + dir * scale * 0.28f, py + scale * 0.02f,
            px - dir * scale * 0.15f, py + scale * 0.02f,
        )
        close()
    }
    drawPath(path = silhouette, color = color)
}
