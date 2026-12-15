package com.seven.companion.background

import com.seven.companion.avatar.AvatarMood
import com.seven.companion.widget.SevenWidgetRoutes
import com.seven.companion.widget.SevenWidgetStats
import java.util.Locale

data class CompanionNotificationPayload(
    val title: String,
    val body: String,
    val destination: String = SevenWidgetRoutes.DEST_CHAT
)

/**
 * Pure policy & formatting rules for Seven's always-on background presence and push notifications.
 * Designed so all lock-screen and alert text stays privacy-preserving (never exposing chat bodies,
 * memory text, journal contents, or secrets).
 */
object SevenBackgroundPolicy {

    const val DEFAULT_CHECK_IN_INTERVAL_MINUTES = 60
    val ALLOWED_INTERVAL_MINUTES: List<Int> = listOf(15, 60, 180, 360)

    private const val MAX_PUSH_TITLE_LENGTH = 80
    private const val MAX_PUSH_BODY_LENGTH = 240

    private val VALID_DESTINATIONS: Set<String> = setOf(
        SevenWidgetRoutes.DEST_CHAT,
        SevenWidgetRoutes.DEST_MEMORY,
        SevenWidgetRoutes.DEST_JOURNAL,
        SevenWidgetRoutes.DEST_DREAM_LOG
    )

    fun normalizeIntervalMinutes(raw: Int): Int {
        if (raw <= 0) return DEFAULT_CHECK_IN_INTERVAL_MINUTES
        if (raw in ALLOWED_INTERVAL_MINUTES) return raw
        return ALLOWED_INTERVAL_MINUTES.minByOrNull { kotlin.math.abs(it - raw) }
            ?: DEFAULT_CHECK_IN_INTERVAL_MINUTES
    }

    fun formatIntervalLabel(minutes: Int): String = when (normalizeIntervalMinutes(minutes)) {
        15 -> "15m"
        60 -> "1h"
        180 -> "3h"
        360 -> "6h"
        else -> "${minutes}m"
    }

    fun buildPresenceSummary(
        mood: AvatarMood,
        phi: Float,
        pushEnabled: Boolean,
        intervalMinutes: Int
    ): String {
        val phiText = String.format(Locale.US, "Φ %.2f", phi.coerceIn(0f, 1f))
        val moodLabel = mood.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
        return if (pushEnabled) {
            "$moodLabel · $phiText · Check-ins every ${formatIntervalLabel(intervalMinutes)}"
        } else {
            "$moodLabel · $phiText · Local companion presence active"
        }
    }

    fun buildCheckInNotification(
        stats: SevenWidgetStats,
        hourOfDay: Int
    ): CompanionNotificationPayload {
        val hour = hourOfDay.coerceIn(0, 23)
        val phiText = stats.formattedPhi()
        val resonance = stats.resonanceLabel()

        return when (hour) {
            in 5..10 -> CompanionNotificationPayload(
                title = "Good morning from Seven",
                body = "Resonance $phiText ($resonance). Capture a Dream-Log note or start the day together.",
                destination = SevenWidgetRoutes.DEST_DREAM_LOG
            )
            in 11..16 -> CompanionNotificationPayload(
                title = "Seven Check-In · $phiText",
                body = "Status: $resonance · ${stats.memoryCount} memories & ${stats.journalCount} journals ready when you want to talk.",
                destination = SevenWidgetRoutes.DEST_CHAT
            )
            in 17..21 -> CompanionNotificationPayload(
                title = "Evening Roost Check-In",
                body = "Resonance $phiText ($resonance). Tap to reflect in your Journal or catch up with Seven.",
                destination = SevenWidgetRoutes.DEST_JOURNAL
            )
            else -> CompanionNotificationPayload(
                title = "Quiet Night Watch · $phiText",
                body = "Seven is keeping the roost warm ($resonance). Tap anytime to open Chat.",
                destination = SevenWidgetRoutes.DEST_CHAT
            )
        }
    }

    fun buildTestNotification(stats: SevenWidgetStats): CompanionNotificationPayload =
        CompanionNotificationPayload(
            title = "Seven Notifications Active",
            body = "Push alerts are live (${stats.formattedPhi()} · ${stats.resonanceLabel()}). Tap to jump straight into Chat.",
            destination = SevenWidgetRoutes.DEST_CHAT
        )

    fun sanitizeRemotePush(
        rawTitle: String?,
        rawBody: String?,
        rawDestination: String?
    ): CompanionNotificationPayload {
        val cleanTitle = rawTitle
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(MAX_PUSH_TITLE_LENGTH)
            .orEmpty()
            .ifEmpty { "Seven Companion" }

        val cleanBody = rawBody
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(MAX_PUSH_BODY_LENGTH)
            .orEmpty()
            .ifEmpty { "New update from Seven. Tap to open." }

        val normalizedDest = rawDestination?.trim()?.lowercase(Locale.US).orEmpty()
        val safeDest = if (normalizedDest in VALID_DESTINATIONS) {
            normalizedDest
        } else {
            SevenWidgetRoutes.DEST_CHAT
        }

        return CompanionNotificationPayload(
            title = cleanTitle,
            body = cleanBody,
            destination = safeDest
        )
    }
}
