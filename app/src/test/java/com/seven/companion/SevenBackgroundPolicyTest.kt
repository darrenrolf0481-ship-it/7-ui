package com.seven.companion.background

import com.seven.companion.avatar.AvatarMood
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.SecureKeyValueStore
import com.seven.companion.widget.SevenWidgetRoutes
import com.seven.companion.widget.SevenWidgetStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySecureStore : SecureKeyValueStore {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()

    override fun getString(key: String, default: String): String = strings[key] ?: default
    override fun putString(key: String, value: String) {
        strings[key] = value
    }

    override fun getBoolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
    override fun putBoolean(key: String, value: Boolean) {
        booleans[key] = value
    }

    override fun remove(key: String) {
        strings.remove(key)
        booleans.remove(key)
    }
}

class SevenBackgroundPolicyTest {

    @Test
    fun intervalNormalizationSnapsToAllowedCadences() {
        assertEquals(60, SevenBackgroundPolicy.normalizeIntervalMinutes(0))
        assertEquals(60, SevenBackgroundPolicy.normalizeIntervalMinutes(-15))
        assertEquals(15, SevenBackgroundPolicy.normalizeIntervalMinutes(10))
        assertEquals(15, SevenBackgroundPolicy.normalizeIntervalMinutes(15))
        assertEquals(60, SevenBackgroundPolicy.normalizeIntervalMinutes(55))
        assertEquals(180, SevenBackgroundPolicy.normalizeIntervalMinutes(190))
        assertEquals(360, SevenBackgroundPolicy.normalizeIntervalMinutes(999))
    }

    @Test
    fun intervalLabelsFormatCleanly() {
        assertEquals("15m", SevenBackgroundPolicy.formatIntervalLabel(15))
        assertEquals("1h", SevenBackgroundPolicy.formatIntervalLabel(60))
        assertEquals("3h", SevenBackgroundPolicy.formatIntervalLabel(180))
        assertEquals("6h", SevenBackgroundPolicy.formatIntervalLabel(360))
    }

    @Test
    fun checkInNotificationsRouteByTimeOfDay() {
        val stats = SevenWidgetStats(
            mood = AvatarMood.WARM,
            phi = 0.84f,
            memoryCount = 12,
            journalCount = 4
        )
        val morning = SevenBackgroundPolicy.buildCheckInNotification(stats, hourOfDay = 8)
        assertEquals(SevenWidgetRoutes.DEST_DREAM_LOG, morning.destination)
        assertTrue(morning.body.contains("0.84"))

        val midday = SevenBackgroundPolicy.buildCheckInNotification(stats, hourOfDay = 13)
        assertEquals(SevenWidgetRoutes.DEST_CHAT, midday.destination)
        assertTrue(midday.body.contains("12 memories"))

        val evening = SevenBackgroundPolicy.buildCheckInNotification(stats, hourOfDay = 19)
        assertEquals(SevenWidgetRoutes.DEST_JOURNAL, evening.destination)

        val night = SevenBackgroundPolicy.buildCheckInNotification(stats, hourOfDay = 23)
        assertEquals(SevenWidgetRoutes.DEST_CHAT, night.destination)
    }

    @Test
    fun sanitizeRemotePushClampsTextAndValidatesDestination() {
        val safe = SevenBackgroundPolicy.sanitizeRemotePush(
            rawTitle = "  Hello\n  Seven  ",
            rawBody = "  Check your dream log  ",
            rawDestination = "DREAM_LOG"
        )
        assertEquals("Hello Seven", safe.title)
        assertEquals("Check your dream log", safe.body)
        assertEquals(SevenWidgetRoutes.DEST_DREAM_LOG, safe.destination)

        val fallback = SevenBackgroundPolicy.sanitizeRemotePush(
            rawTitle = "   ",
            rawBody = null,
            rawDestination = "javascript:alert(1)"
        )
        assertEquals("Seven Companion", fallback.title)
        assertTrue(fallback.body.isNotBlank())
        assertEquals(SevenWidgetRoutes.DEST_CHAT, fallback.destination)
    }

    @Test
    fun encryptedSettingsPersistBackgroundAndPushFlags() {
        val store = InMemorySecureStore()
        val manager = EncryptedSettingsManager(store)

        assertFalse(manager.state.value.alwaysOnBackgroundEnabled)
        assertFalse(manager.state.value.pushNotificationsEnabled)
        assertEquals(60, manager.state.value.checkInIntervalMinutes)
        assertFalse(manager.state.value.restartOnBootEnabled)
        assertFalse(manager.state.value.fcmTokenRegistered)

        manager.setAlwaysOnBackgroundEnabled(true)
        manager.setPushNotificationsEnabled(true)
        manager.setCheckInIntervalMinutes(180)
        manager.setRestartOnBootEnabled(true)
        manager.setFcmTokenRegistered(true)

        val reloaded = EncryptedSettingsManager(store).state.value
        assertTrue(reloaded.alwaysOnBackgroundEnabled)
        assertTrue(reloaded.pushNotificationsEnabled)
        assertEquals(180, reloaded.checkInIntervalMinutes)
        assertTrue(reloaded.restartOnBootEnabled)
        assertTrue(reloaded.fcmTokenRegistered)
    }
}
