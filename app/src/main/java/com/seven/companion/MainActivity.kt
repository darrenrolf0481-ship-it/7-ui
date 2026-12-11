package com.seven.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.screens.ChatScreen
import com.seven.companion.ui.screens.JournalScreen
import com.seven.companion.ui.screens.MemoryVaultScreen
import com.seven.companion.ui.screens.SettingsScreen
import com.seven.companion.ui.theme.DeepSpacePanel
import com.seven.companion.ui.theme.NeonCyan
import com.seven.companion.ui.theme.ObsidianVoid
import com.seven.companion.ui.theme.SevenTheme

private enum class SevenTab(
    val labelRes: Int,
    val icon: ImageVector,
    val tag: String
) {
    CHAT(R.string.nav_chat, Icons.AutoMirrored.Filled.Chat, "nav_tab_chat"),
    MEMORY(R.string.nav_memory, Icons.Default.Memory, "nav_tab_memory"),
    JOURNAL(R.string.nav_journal, Icons.Default.Book, "nav_tab_journal"),
    SETTINGS(R.string.nav_settings, Icons.Default.Settings, "nav_tab_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SevenApplication

        setContent {
            SevenTheme {
                val vm: SevenViewModel = viewModel(factory = SevenViewModel.Factory(app))
                SevenAppShell(viewModel = vm)
            }
        }
    }
}

@Composable
private fun SevenAppShell(viewModel: SevenViewModel) {
    var activeTab by rememberSaveable { mutableStateOf(SevenTab.CHAT) }

    // Return to Chat tab on system Back press from secondary tabs
    BackHandler(enabled = activeTab != SevenTab.CHAT) {
        activeTab = SevenTab.CHAT
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ObsidianVoid,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(
                containerColor = DeepSpacePanel,
                windowInsets = WindowInsets.navigationBars
            ) {
                SevenTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { activeTab = tab },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = stringResource(tab.labelRes)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(tab.labelRes),
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NeonCyan,
                            selectedTextColor = NeonCyan,
                            indicatorColor = NeonCyan.copy(alpha = 0.14f)
                        ),
                        modifier = Modifier.testTag(tab.tag)
                    )
                }
            }
        }
    ) { innerPadding ->
        val screenModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)

        when (activeTab) {
            SevenTab.CHAT -> ChatScreen(viewModel = viewModel, modifier = screenModifier)
            SevenTab.MEMORY -> MemoryVaultScreen(viewModel = viewModel, modifier = screenModifier)
            SevenTab.JOURNAL -> JournalScreen(viewModel = viewModel, modifier = screenModifier)
            SevenTab.SETTINGS -> SettingsScreen(viewModel = viewModel, modifier = screenModifier)
        }
    }
}
