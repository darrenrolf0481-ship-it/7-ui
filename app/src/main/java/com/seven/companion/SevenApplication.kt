package com.seven.companion

import android.app.Application
import android.os.PowerManager
import com.seven.companion.background.SevenBackgroundScheduler
import com.seven.companion.background.SevenNotificationManager
import com.seven.companion.bio.SevenBrain
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.SafBackupManager
import com.seven.companion.data.SevenDatabase
import com.seven.companion.data.SevenRepository
import com.seven.companion.network.EistTtsClient
import com.seven.companion.network.ExternalToolClients
import com.seven.companion.network.HttpClientFactory
import com.seven.companion.network.OmniRouteClient
import com.seven.companion.network.OpenAiCompatibleLlmClient
import com.seven.companion.network.SevenToolExecutionBackend
import com.seven.companion.network.ToolCallingOrchestrator
import com.seven.companion.security.AndroidEncryptedKeyValueStore
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.sensors.HapticFeedbackManager
import com.seven.companion.sensors.PhoneSensorsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class SevenApplication : Application() {

    lateinit var diagnosticLog: DiagnosticLog
        private set
    lateinit var settingsManager: EncryptedSettingsManager
        private set
    lateinit var database: SevenDatabase
        private set
    lateinit var repository: SevenRepository
        private set
    lateinit var httpClient: OkHttpClient
        private set
    lateinit var wsHttpClient: OkHttpClient
        private set
    lateinit var eistTtsClient: EistTtsClient
        private set
    lateinit var sensorsManager: PhoneSensorsManager
        private set
    lateinit var hapticFeedbackManager: HapticFeedbackManager
        private set
    lateinit var externalToolClients: ExternalToolClients
        private set
    lateinit var llmClient: OpenAiCompatibleLlmClient
        private set
    lateinit var omniRouteClient: OmniRouteClient
        private set
    lateinit var orchestrator: ToolCallingOrchestrator
        private set
    lateinit var safBackupManager: SafBackupManager
        private set
    lateinit var documentStorageManager: DocumentStorageManager
        private set
    lateinit var brain: SevenBrain
        private set
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        diagnosticLog = DiagnosticLog(maxEntries = 100)
        settingsManager = EncryptedSettingsManager(
            store = AndroidEncryptedKeyValueStore(this),
            diagnosticLog = diagnosticLog
        )
        database = SevenDatabase.create(this)
        documentStorageManager = DocumentStorageManager(this)
        repository = SevenRepository(database)
        httpClient = HttpClientFactory.createStandardClient()
        wsHttpClient = HttpClientFactory.createWebSocketClient()
        eistTtsClient = EistTtsClient(httpClient)
        sensorsManager = PhoneSensorsManager(
            context = this,
            settings = settingsManager,
            diagnosticLog = diagnosticLog,
            eistTtsClient = eistTtsClient
        )
        hapticFeedbackManager = HapticFeedbackManager(this, settingsManager, diagnosticLog)
        externalToolClients = ExternalToolClients(httpClient, settingsManager, diagnosticLog)
        llmClient = OpenAiCompatibleLlmClient(httpClient, diagnosticLog)
        omniRouteClient = OmniRouteClient(httpClient)

        brain = SevenBrain(
            scope = appScope,
            powerManager = getSystemService(PowerManager::class.java)
        )
        appScope.launch { brain.runTicks() }

        val backend = SevenToolExecutionBackend(
            repository = repository,
            sensorsManager = sensorsManager,
            hapticFeedbackManager = hapticFeedbackManager,
            externalToolClients = externalToolClients,
            documentStorageManager = documentStorageManager,
            appContext = this.applicationContext,
            bioContextProvider = { brain.formatLiveBioContext() }
        )
        orchestrator = ToolCallingOrchestrator(llmClient, backend, diagnosticLog)
        safBackupManager = SafBackupManager(this, repository, diagnosticLog, documentStorageManager)

        SevenNotificationManager.ensureChannels(this)
        SevenBackgroundScheduler.syncWorkManagerFromSettings(this, settingsManager.state.value)

        diagnosticLog.record(DiagnosticAction.APP_INIT, true)
    }
}
