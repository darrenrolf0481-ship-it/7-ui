package com.seven.companion

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.seven.companion.ai.configureAppCheck
import com.seven.companion.background.SevenBackgroundScheduler
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.navigation.SevenMainScaffold
import com.seven.companion.ui.theme.SevenTheme
import com.seven.companion.ui.theme.isDarkThemeResolved
import com.seven.companion.widget.SevenWidgetRoutes

class MainActivity : ComponentActivity() {
    private val pendingWidgetDestination = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        captureWidgetDestination(intent)
        val app = application as SevenApplication
        SevenBackgroundScheduler.syncAllFromForeground(this, app.settingsManager.state.value)

        setContent {
            val vm: SevenViewModel = viewModel(factory = SevenViewModel.Factory(app))
            val settings by vm.settings.collectAsStateWithLifecycle()
            val darkTheme = isDarkThemeResolved(settings.themeMode)

            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            SevenTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColorEnabled
            ) {
                SevenMainScaffold(
                    viewModel = vm,
                    pendingWidgetDestination = pendingWidgetDestination.value,
                    onConsumeWidgetDestination = { pendingWidgetDestination.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureWidgetDestination(intent)
    }

    private fun captureWidgetDestination(intent: Intent?) {
        val raw = intent?.getStringExtra(SevenWidgetRoutes.EXTRA_WIDGET_DESTINATION)?.trim() ?: return
        // Security: strictly allowlist known widget/notification destinations on exported MainActivity.
        val allowed = setOf(
            SevenWidgetRoutes.DEST_CHAT,
            SevenWidgetRoutes.DEST_MEMORY,
            SevenWidgetRoutes.DEST_JOURNAL,
            SevenWidgetRoutes.DEST_DREAM_LOG
        )
        if (raw in allowed) {
            pendingWidgetDestination.value = raw
        }
    }
}
