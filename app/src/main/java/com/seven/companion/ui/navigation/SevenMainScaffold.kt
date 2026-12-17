package com.seven.companion.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.seven.companion.agent.rememberSevenAgentSession
import com.seven.companion.ui.JournalSection
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.theme.LocalSevenColors
import com.seven.companion.widget.SevenWidgetRoutes

@Composable
fun SevenMainScaffold(
    viewModel: SevenViewModel,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    pendingWidgetDestination: String? = null,
    onConsumeWidgetDestination: () -> Unit = {}
) {
    LaunchedEffect(pendingWidgetDestination) {
        when (pendingWidgetDestination) {
            SevenWidgetRoutes.DEST_CHAT -> {
                navController.navigateToTopLevel(SevenTopLevelDestination.CHAT)
                onConsumeWidgetDestination()
            }
            SevenWidgetRoutes.DEST_MEMORY -> {
                navController.navigateToTopLevel(SevenTopLevelDestination.MEMORY)
                onConsumeWidgetDestination()
            }
            SevenWidgetRoutes.DEST_JOURNAL -> {
                viewModel.requestJournalSection(JournalSection.DAILY_JOURNAL)
                navController.navigateToTopLevel(SevenTopLevelDestination.JOURNAL)
                onConsumeWidgetDestination()
            }
            SevenWidgetRoutes.DEST_DREAM_LOG -> {
                viewModel.requestJournalSection(JournalSection.DREAM_LOG)
                navController.navigateToTopLevel(SevenTopLevelDestination.JOURNAL)
                onConsumeWidgetDestination()
            }
            null -> Unit
            else -> onConsumeWidgetDestination()
        }
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val agentSession = rememberSevenAgentSession(viewModel)
    val currentDestination = navBackStackEntry?.destination
    val showBottomBar = currentDestination?.hierarchy?.any {
        it.hasRoute(CameraCaptureRoute::class) || it.hasRoute(MemoryVisualizationRoute::class)
    } != true
    val colors = MaterialTheme.colorScheme

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .testTag("main_scaffold"),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = expandVertically(
                    animationSpec = tween(220, easing = SevenNavigationTransitions.EmphasizedDecelerate),
                    expandFrom = Alignment.Top
                ) + slideInVertically(
                    animationSpec = tween(220, easing = SevenNavigationTransitions.EmphasizedDecelerate),
                    initialOffsetY = { it / 2 }
                ) + fadeIn(tween(180)),
                exit = shrinkVertically(
                    animationSpec = tween(180, easing = SevenNavigationTransitions.EmphasizedAccelerate),
                    shrinkTowards = Alignment.Top
                ) + slideOutVertically(
                    animationSpec = tween(180, easing = SevenNavigationTransitions.EmphasizedAccelerate),
                    targetOffsetY = { it / 2 }
                ) + fadeOut(tween(140))
            ) {
                SevenBottomNavigationBar(
                    currentDestination = currentDestination,
                    onNavigate = { destination -> navController.navigateToTopLevel(destination) }
                )
            }
        }
    ) { innerPadding ->
        SevenNavHost(
            navController = navController,
            viewModel = viewModel,
            agentGatewayPanel = { agentSession.Panel() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        )
    }
}

@Composable
private fun SevenBottomNavigationBar(
    currentDestination: NavDestination?,
    onNavigate: (SevenTopLevelDestination) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current

    Column {
        // Subtle iridescent pigeon neck-shimmer hairline above bottom navigation
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            pigeon.iridescentTeal.copy(alpha = 0.55f),
                            pigeon.iridescentPlum.copy(alpha = 0.70f),
                            pigeon.roostGold.copy(alpha = 0.45f),
                        )
                    )
                )
        )
        NavigationBar(
            containerColor = colors.surface,
            windowInsets = WindowInsets.navigationBars,
            modifier = Modifier.testTag("bottom_navigation_bar")
        ) {
            SevenTopLevelDestination.entries.forEach { destination ->
                val selected = currentDestination?.hierarchy?.any {
                    it.hasRoute(destination.route::class)
                } == true

                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.12f else 1.0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "nav_icon_scale_${destination.name}"
                )

                NavigationBarItem(
                    selected = selected,
                    onClick = { onNavigate(destination) },
                    icon = {
                        Crossfade(
                            targetState = selected,
                            animationSpec = tween(180),
                            label = "nav_icon_crossfade_${destination.name}"
                        ) { isSelected ->
                            Icon(
                                imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                                contentDescription = stringResource(destination.labelRes),
                                modifier = Modifier.scale(iconScale)
                            )
                        }
                    },
                    label = {
                        Text(
                            text = stringResource(destination.labelRes),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = pigeon.iridescentTeal,
                        selectedTextColor = pigeon.iridescentTeal,
                        indicatorColor = pigeon.iridescentPlum.copy(alpha = 0.18f),
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag(destination.testTag)
                )
            }
        }
    }
}
