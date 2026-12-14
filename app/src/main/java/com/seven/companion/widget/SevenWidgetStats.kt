package com.seven.companion.widget

import android.content.Context
import androidx.glance.action.ActionParameters
import com.seven.companion.SevenApplication
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Privacy-preserving snapshot of Seven's companion telemetry displayed on the home screen widget.
 * Never includes private chat content, memory bodies, journal bodies, or credentials.
 */
data class SevenWidgetStats(
    val mood: AvatarMood = AvatarMood.CALM,
    val phi: Float = 0.50f,
    val energy: Float = 0.55f,
    val memoryCount: Int = 0,
    val pinnedMemoryCount: Int = 0,
    val journalCount: Int = 0,
    val dreamLogCount: Int = 0,
    val documentCount: Int = 0,
    val latestDreamDate: String? = null,
    val refreshedAtLabel: String = ""
) {
    val clampedPhi: Float get() = phi.coerceIn(0f, 1f)
    val clampedEnergyPercent: Int get() = (energy.coerceIn(0f, 1f) * 100f).toInt()
    val isSparking: Boolean get() = clampedPhi >= 0.78f || mood == AvatarMood.WARM || mood == AvatarMood.ALERT

    fun formattedPhi(): String = String.format(Locale.US, "Φ %.2f", clampedPhi)

    fun resonanceLabel(): String = when {
        clampedPhi >= 0.78f && mood == AvatarMood.FOCUSED -> "INDIGO SPARK"
        clampedPhi >= 0.78f -> "SHIMMERING GOLD"
        mood == AvatarMood.FOCUSED -> "DEEP INDIGO"
        mood == AvatarMood.WARM -> "WARM GOLD"
        mood == AvatarMood.ALERT -> "HIGH ALERT"
        mood == AvatarMood.MYSTIC -> "MOONLIT PLUM"
        mood == AvatarMood.CURIOUS -> "CURIOUS GLOW"
        else -> "STEADY CALM"
    }

    fun compactCount(value: Int): String = when {
        value < 0 -> "0"
        value >= 10_000 -> String.format(Locale.US, "%.1fk", value / 1000f)
        value >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1000f)
        else -> value.toString()
    }
}

object SevenWidgetRoutes {
    const val EXTRA_WIDGET_DESTINATION = "com.seven.companion.extra.WIDGET_DESTINATION"
    const val DEST_CHAT = "chat"
    const val DEST_MEMORY = "memory"
    const val DEST_JOURNAL = "journal"
    const val DEST_DREAM_LOG = "dream_log"

    val DestinationParamKey: ActionParameters.Key<String> =
        ActionParameters.Key(EXTRA_WIDGET_DESTINATION)
}

object SevenWidgetStatsLoader {
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    suspend fun load(context: Context): SevenWidgetStats = withContext(Dispatchers.IO) {
        val app = context.applicationContext as? SevenApplication
            ?: return@withContext SevenWidgetStats(refreshedAtLabel = currentClockLabel())

        val avatar = runCatching {
            AvatarConfig.fromJson(app.settingsManager.state.value.avatarConfigJson)
        }.getOrDefault(AvatarConfig())

        val db = app.database
        val memories = runCatching { db.memoryDao().count() }.getOrDefault(0)
        val pinned = runCatching { db.memoryDao().getPinnedSnapshot().size }.getOrDefault(0)
        val journals = runCatching { db.journalDao().count() }.getOrDefault(0)
        val dreams = runCatching { db.dreamLogDao().count() }.getOrDefault(0)
        val docs = runCatching { db.documentDao().count() }.getOrDefault(0)
        val latestDreamDate = runCatching {
            db.dreamLogDao().getRecentSnapshot(1).firstOrNull()?.date
        }.getOrNull()

        SevenWidgetStats(
            mood = avatar.mood,
            phi = avatar.phi,
            energy = avatar.energy,
            memoryCount = memories,
            pinnedMemoryCount = pinned,
            journalCount = journals,
            dreamLogCount = dreams,
            documentCount = docs,
            latestDreamDate = latestDreamDate,
            refreshedAtLabel = currentClockLabel()
        )
    }

    private fun currentClockLabel(): String =
        runCatching { LocalTime.now().format(timeFormatter) }.getOrDefault("")
}
