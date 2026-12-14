package com.seven.companion.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute

/**
 * Spring-physics + Material 3 emphasized transition definitions for [SevenNavHost].
 *
 * Motion choreography by transition relationship:
 * 1. Top-level tab switches (Chat <-> Memory <-> Journal <-> Settings):
 *    Direction-aware horizontal shared-axis glide backed by critically damped springs
 *    so rapid tab switches interrupt and reverse smoothly mid-flight.
 * 2. Spatial drill-in (`MemoryVisualizationRoute`):
 *    Horizontal slide-in from the end edge while the underlying screen recedes with
 *    parallax offset and subtle depth scale, mirrored cleanly on pop.
 * 3. Capture modal (`CameraCaptureRoute`):
 *    Vertical rise from the bottom edge with subtle scale-in while the underlying
 *    screen softly steps back, mirrored on dismiss.
 */
object SevenNavigationTransitions {

    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    private const val TAB_FADE_IN_MS = 220
    private const val TAB_FADE_OUT_MS = 170
    private const val DETAIL_FADE_IN_MS = 260
    private const val DETAIL_FADE_OUT_MS = 200
    private const val MODAL_FADE_IN_MS = 240
    private const val MODAL_FADE_OUT_MS = 190

    private val tabSlideSpring = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    private val detailSlideSpring = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 360f
    )

    private val modalSlideSpring = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 380f
    )

    private val depthScaleSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 360f
    )

    private fun NavDestination?.topLevelIndex(): Int? = when {
        this == null -> null
        hasRoute(ChatRoute::class) -> SevenTopLevelDestination.CHAT.ordinal
        hasRoute(MemoryVaultRoute::class) -> SevenTopLevelDestination.MEMORY.ordinal
        hasRoute(JournalRoute::class) -> SevenTopLevelDestination.JOURNAL.ordinal
        hasRoute(StudioRoute::class) -> SevenTopLevelDestination.STUDIO.ordinal
        hasRoute(SettingsRoute::class) -> SevenTopLevelDestination.SETTINGS.ordinal
        else -> null
    }

    fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(): EnterTransition {
        val fromIdx = initialState.destination.topLevelIndex()
        val toIdx = targetState.destination.topLevelIndex()
        return when {
            initialState.destination.hasRoute(CameraCaptureRoute::class) -> {
                fadeIn(tween(MODAL_FADE_OUT_MS, easing = EmphasizedDecelerate)) +
                    scaleIn(initialScale = 0.95f, animationSpec = depthScaleSpring)
            }
            initialState.destination.hasRoute(MemoryVisualizationRoute::class) -> {
                slideInHorizontally(
                    animationSpec = detailSlideSpring,
                    initialOffsetX = { -(it * 0.12f).toInt() }
                ) +
                    fadeIn(tween(DETAIL_FADE_IN_MS, easing = EmphasizedDecelerate)) +
                    scaleIn(initialScale = 0.95f, animationSpec = depthScaleSpring)
            }
            fromIdx != null && toIdx != null && fromIdx != toIdx -> {
                val direction = if (toIdx > fromIdx) 1 else -1
                slideInHorizontally(
                    animationSpec = tabSlideSpring,
                    initialOffsetX = { (it * 0.10f * direction).toInt() }
                ) +
                    fadeIn(tween(TAB_FADE_IN_MS, easing = EmphasizedDecelerate)) +
                    scaleIn(initialScale = 0.985f, animationSpec = depthScaleSpring)
            }
            else -> {
                fadeIn(tween(TAB_FADE_IN_MS, easing = EmphasizedDecelerate)) +
                    scaleIn(initialScale = 0.985f, animationSpec = depthScaleSpring)
            }
        }
    }

    fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(): ExitTransition {
        val fromIdx = initialState.destination.topLevelIndex()
        val toIdx = targetState.destination.topLevelIndex()
        return when {
            targetState.destination.hasRoute(CameraCaptureRoute::class) -> {
                fadeOut(tween(MODAL_FADE_IN_MS, easing = StandardEasing)) +
                    scaleOut(targetScale = 0.95f, animationSpec = depthScaleSpring)
            }
            targetState.destination.hasRoute(MemoryVisualizationRoute::class) -> {
                slideOutHorizontally(
                    animationSpec = detailSlideSpring,
                    targetOffsetX = { -(it * 0.12f).toInt() }
                ) +
                    fadeOut(tween(DETAIL_FADE_OUT_MS, easing = StandardEasing)) +
                    scaleOut(targetScale = 0.95f, animationSpec = depthScaleSpring)
            }
            fromIdx != null && toIdx != null && fromIdx != toIdx -> {
                val direction = if (toIdx > fromIdx) -1 else 1
                slideOutHorizontally(
                    animationSpec = tabSlideSpring,
                    targetOffsetX = { (it * 0.08f * direction).toInt() }
                ) +
                    fadeOut(tween(TAB_FADE_OUT_MS, easing = StandardEasing))
            }
            else -> fadeOut(tween(TAB_FADE_OUT_MS, easing = StandardEasing))
        }
    }

    fun cameraModalEnter(): EnterTransition =
        slideInVertically(
            animationSpec = modalSlideSpring,
            initialOffsetY = { (it * 0.18f).toInt() }
        ) +
            fadeIn(tween(MODAL_FADE_IN_MS, easing = EmphasizedDecelerate)) +
            scaleIn(initialScale = 0.97f, animationSpec = depthScaleSpring)

    fun cameraModalExit(): ExitTransition =
        slideOutVertically(
            animationSpec = modalSlideSpring,
            targetOffsetY = { (it * 0.18f).toInt() }
        ) +
            fadeOut(tween(MODAL_FADE_OUT_MS, easing = EmphasizedAccelerate)) +
            scaleOut(targetScale = 0.97f, animationSpec = depthScaleSpring)

    fun visualizationDrillEnter(): EnterTransition =
        slideInHorizontally(
            animationSpec = detailSlideSpring,
            initialOffsetX = { (it * 0.25f).toInt() }
        ) +
            fadeIn(tween(DETAIL_FADE_IN_MS, easing = EmphasizedDecelerate)) +
            scaleIn(initialScale = 0.96f, animationSpec = depthScaleSpring)

    fun visualizationDrillExit(): ExitTransition =
        slideOutHorizontally(
            animationSpec = detailSlideSpring,
            targetOffsetX = { (it * 0.25f).toInt() }
        ) +
            fadeOut(tween(DETAIL_FADE_OUT_MS, easing = EmphasizedAccelerate)) +
            scaleOut(targetScale = 0.96f, animationSpec = depthScaleSpring)
}
