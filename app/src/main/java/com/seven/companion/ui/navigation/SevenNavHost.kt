package com.seven.companion.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.seven.companion.ui.JournalSection
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.screens.CameraCaptureScreen
import com.seven.companion.ui.screens.ChatScreen
import com.seven.companion.ui.screens.JournalScreen
import com.seven.companion.ui.screens.MemoryVaultScreen
import com.seven.companion.ui.screens.MemoryVisualizationScreen
import com.seven.companion.ui.screens.SettingsScreen

// Material 3 motion easing curves and durations (<300ms for snappy, fluid responsiveness)
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
private val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

private const val TAB_ENTER_MS = 240
private const val TAB_EXIT_MS = 180
private const val DETAIL_ENTER_MS = 280
private const val DETAIL_EXIT_MS = 220
private const val MODAL_ENTER_MS = 260
private const val MODAL_EXIT_MS = 210

private fun NavDestination?.topLevelIndex(): Int? = when {
    this == null -> null
    hasRoute(ChatRoute::class) -> SevenTopLevelDestination.CHAT.ordinal
    hasRoute(MemoryVaultRoute::class) -> SevenTopLevelDestination.MEMORY.ordinal
    hasRoute(JournalRoute::class) -> SevenTopLevelDestination.JOURNAL.ordinal
    hasRoute(SettingsRoute::class) -> SevenTopLevelDestination.SETTINGS.ordinal
    else -> null
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sharedAxisEnter(): EnterTransition {
    val fromIdx = initialState.destination.topLevelIndex()
    val toIdx = targetState.destination.topLevelIndex()
    return when {
        initialState.destination.hasRoute(CameraCaptureRoute::class) -> {
            fadeIn(tween(MODAL_EXIT_MS, easing = EmphasizedDecelerate)) +
                scaleIn(
                    initialScale = 0.96f,
                    animationSpec = tween(MODAL_EXIT_MS, easing = EmphasizedDecelerate)
                )
        }
        initialState.destination.hasRoute(MemoryVisualizationRoute::class) -> {
            slideInHorizontally(
                animationSpec = tween(DETAIL_ENTER_MS, easing = EmphasizedDecelerate),
                initialOffsetX = { -(it * 0.08f).toInt() }
            ) +
                fadeIn(tween(DETAIL_ENTER_MS, easing = EmphasizedDecelerate)) +
                scaleIn(
                    initialScale = 0.96f,
                    animationSpec = tween(DETAIL_ENTER_MS, easing = EmphasizedDecelerate)
                )
        }
        fromIdx != null && toIdx != null && fromIdx != toIdx -> {
            val direction = if (toIdx > fromIdx) 1 else -1
            slideInHorizontally(
                animationSpec = tween(TAB_ENTER_MS, easing = EmphasizedDecelerate),
                initialOffsetX = { (it * 0.08f * direction).toInt() }
            ) +
                fadeIn(tween(TAB_ENTER_MS, easing = EmphasizedDecelerate)) +
                scaleIn(
                    initialScale = 0.985f,
                    animationSpec = tween(TAB_ENTER_MS, easing = EmphasizedDecelerate)
                )
        }
        else -> {
            fadeIn(tween(TAB_ENTER_MS, easing = EmphasizedDecelerate)) +
                scaleIn(
                    initialScale = 0.985f,
                    animationSpec = tween(TAB_ENTER_MS, easing = EmphasizedDecelerate)
                )
        }
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sharedAxisExit(): ExitTransition {
    val fromIdx = initialState.destination.topLevelIndex()
    val toIdx = targetState.destination.topLevelIndex()
    return when {
        targetState.destination.hasRoute(CameraCaptureRoute::class) -> {
            fadeOut(tween(MODAL_ENTER_MS, easing = StandardEasing)) +
                scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(MODAL_ENTER_MS, easing = StandardEasing)
                )
        }
        targetState.destination.hasRoute(MemoryVisualizationRoute::class) -> {
            slideOutHorizontally(
                animationSpec = tween(DETAIL_ENTER_MS, easing = StandardEasing),
                targetOffsetX = { -(it * 0.08f).toInt() }
            ) +
                fadeOut(tween(DETAIL_EXIT_MS, easing = StandardEasing)) +
                scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(DETAIL_ENTER_MS, easing = StandardEasing)
                )
        }
        fromIdx != null && toIdx != null && fromIdx != toIdx -> {
            val direction = if (toIdx > fromIdx) -1 else 1
            slideOutHorizontally(
                animationSpec = tween(TAB_EXIT_MS, easing = StandardEasing),
                targetOffsetX = { (it * 0.06f * direction).toInt() }
            ) +
                fadeOut(tween(TAB_EXIT_MS, easing = StandardEasing))
        }
        else -> fadeOut(tween(TAB_EXIT_MS, easing = StandardEasing))
    }
}

private fun cameraModalEnter(): EnterTransition =
    slideInVertically(
        animationSpec = tween(MODAL_ENTER_MS, easing = EmphasizedDecelerate),
        initialOffsetY = { (it * 0.16f).toInt() }
    ) +
        fadeIn(tween(MODAL_ENTER_MS, easing = EmphasizedDecelerate)) +
        scaleIn(
            initialScale = 0.97f,
            animationSpec = tween(MODAL_ENTER_MS, easing = EmphasizedDecelerate)
        )

private fun cameraModalExit(): ExitTransition =
    slideOutVertically(
        animationSpec = tween(MODAL_EXIT_MS, easing = EmphasizedAccelerate),
        targetOffsetY = { (it * 0.16f).toInt() }
    ) +
        fadeOut(tween(MODAL_EXIT_MS, easing = EmphasizedAccelerate)) +
        scaleOut(
            targetScale = 0.97f,
            animationSpec = tween(MODAL_EXIT_MS, easing = EmphasizedAccelerate)
        )

private fun visualizationDrillEnter(): EnterTransition =
    slideInHorizontally(
        animationSpec = tween(DETAIL_ENTER_MS, easing = EmphasizedDecelerate),
        initialOffsetX = { (it * 0.22f).toInt() }
    ) +
        fadeIn(tween(DETAIL_ENTER_MS, easing = EmphasizedDecelerate)) +
        scaleIn(
            initialScale = 0.96f,
            animationSpec = tween(DETAIL_ENTER_MS, easing = EmphasizedDecelerate)
        )

private fun visualizationDrillExit(): ExitTransition =
    slideOutHorizontally(
        animationSpec = tween(DETAIL_EXIT_MS, easing = EmphasizedAccelerate),
        targetOffsetX = { (it * 0.22f).toInt() }
    ) +
        fadeOut(tween(DETAIL_EXIT_MS, easing = EmphasizedAccelerate)) +
        scaleOut(
            targetScale = 0.96f,
            animationSpec = tween(DETAIL_EXIT_MS, easing = EmphasizedAccelerate)
        )

fun NavHostController.navigateToTopLevel(destination: SevenTopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun SevenNavHost(
    navController: NavHostController,
    viewModel: SevenViewModel,
    modifier: Modifier = Modifier
) {
    val openCamera: () -> Unit = {
        navController.navigate(CameraCaptureRoute) {
            launchSingleTop = true
        }
    }
    val openMemoryVisualization: () -> Unit = {
        navController.navigate(MemoryVisualizationRoute) {
            launchSingleTop = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = ChatRoute,
        enterTransition = { sharedAxisEnter() },
        exitTransition = { sharedAxisExit() },
        popEnterTransition = { sharedAxisEnter() },
        popExitTransition = { sharedAxisExit() },
        modifier = modifier
    ) {
        composable<ChatRoute> {
            ChatScreen(
                viewModel = viewModel,
                onOpenCamera = openCamera,
                onOpenVaultFiltered = { query ->
                    viewModel.setPendingVaultQuery(query)
                    navController.navigateToTopLevel(SevenTopLevelDestination.MEMORY)
                },
                onOpenDreamLog = {
                    viewModel.requestJournalSection(JournalSection.DREAM_LOG)
                    navController.navigateToTopLevel(SevenTopLevelDestination.JOURNAL)
                },
                onOpenSettings = {
                    navController.navigateToTopLevel(SevenTopLevelDestination.SETTINGS)
                }
            )
        }
        composable<MemoryVaultRoute> {
            MemoryVaultScreen(
                viewModel = viewModel,
                onOpenVisualization = openMemoryVisualization,
                onOpenChat = { navController.navigateToTopLevel(SevenTopLevelDestination.CHAT) }
            )
        }
        composable<JournalRoute> {
            JournalScreen(
                viewModel = viewModel,
                onReflectInChat = { draft ->
                    viewModel.setChatDraft(draft)
                    navController.navigateToTopLevel(SevenTopLevelDestination.CHAT)
                }
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                viewModel = viewModel,
                onOpenCamera = openCamera
            )
        }
        composable<CameraCaptureRoute>(
            enterTransition = { cameraModalEnter() },
            exitTransition = { cameraModalExit() },
            popEnterTransition = { cameraModalEnter() },
            popExitTransition = { cameraModalExit() }
        ) {
            CameraCaptureScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.navigateUp() },
                onSnapshotAttached = {
                    val poppedToChat = navController.popBackStack(ChatRoute, inclusive = false)
                    if (!poppedToChat) {
                        navController.navigateToTopLevel(SevenTopLevelDestination.CHAT)
                    }
                }
            )
        }
        composable<MemoryVisualizationRoute>(
            enterTransition = { visualizationDrillEnter() },
            exitTransition = { visualizationDrillExit() },
            popEnterTransition = { visualizationDrillEnter() },
            popExitTransition = { visualizationDrillExit() }
        ) {
            MemoryVisualizationScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.navigateUp() }
            )
        }
    }
}
