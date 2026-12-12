package com.seven.companion.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
        enterTransition = { fadeIn(animationSpec = tween(180)) },
        exitTransition = { fadeOut(animationSpec = tween(140)) },
        popEnterTransition = { fadeIn(animationSpec = tween(180)) },
        popExitTransition = { fadeOut(animationSpec = tween(140)) },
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
                onOpenVisualization = openMemoryVisualization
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
        composable<CameraCaptureRoute> {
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
        composable<MemoryVisualizationRoute> {
            MemoryVisualizationScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.navigateUp() }
            )
        }
    }
}
