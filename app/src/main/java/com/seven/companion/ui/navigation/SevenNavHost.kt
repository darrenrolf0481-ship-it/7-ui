package com.seven.companion.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.seven.companion.SevenApplication
import com.seven.companion.ui.JournalSection
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.StudioViewModel
import com.seven.companion.ui.navigation.SevenNavigationTransitions.enter
import com.seven.companion.ui.navigation.SevenNavigationTransitions.exit
import com.seven.companion.ui.screens.CameraCaptureScreen
import com.seven.companion.ui.screens.ChatScreen
import com.seven.companion.ui.screens.JournalScreen
import com.seven.companion.ui.screens.MemoryVaultScreen
import com.seven.companion.ui.screens.MemoryVisualizationScreen
import com.seven.companion.ui.screens.SettingsScreen
import com.seven.companion.ui.screens.StudioScreen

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
    agentGatewayPanel: @Composable () -> Unit = {},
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
        enterTransition = { enter() },
        exitTransition = { exit() },
        popEnterTransition = { enter() },
        popExitTransition = { exit() },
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
        composable<StudioRoute> {
            val app = LocalContext.current.applicationContext as SevenApplication
            val studioVm: StudioViewModel = viewModel(factory = StudioViewModel.Factory(app))
            StudioScreen(
                sevenViewModel = viewModel,
                studioViewModel = studioVm
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                viewModel = viewModel,
                onOpenCamera = openCamera,
                agentGatewayPanel = agentGatewayPanel
            )
        }
        composable<CameraCaptureRoute>(
            enterTransition = { SevenNavigationTransitions.cameraModalEnter() },
            exitTransition = { SevenNavigationTransitions.cameraModalExit() },
            popEnterTransition = { SevenNavigationTransitions.cameraModalEnter() },
            popExitTransition = { SevenNavigationTransitions.cameraModalExit() }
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
            enterTransition = { SevenNavigationTransitions.visualizationDrillEnter() },
            exitTransition = { SevenNavigationTransitions.visualizationDrillExit() },
            popEnterTransition = { SevenNavigationTransitions.visualizationDrillEnter() },
            popExitTransition = { SevenNavigationTransitions.visualizationDrillExit() }
        ) {
            MemoryVisualizationScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.navigateUp() }
            )
        }
    }
}
