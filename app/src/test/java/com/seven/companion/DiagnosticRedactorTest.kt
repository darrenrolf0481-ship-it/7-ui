package com.seven.companion

import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.DiagnosticRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticRedactorTest {

    @Test
    fun verifiesClosedActionCodesAndRingBufferCap() {
        assertTrue(DiagnosticRedactor.isClosedActionCode(DiagnosticAction.LLM_REQUEST.code))
        assertFalse(DiagnosticRedactor.isClosedActionCode("FREEFORM_USER_MESSAGE"))

        val log = DiagnosticLog(maxEntries = 100)
        repeat(120) { idx ->
            log.record(DiagnosticAction.LLM_REQUEST, ok = idx % 2 == 0, timestampMs = idx.toLong())
        }
        assertEquals(100, log.entries.value.size)
        assertEquals(119L, log.entries.value.first().timestampMs)
        assertTrue(log.entries.value.first().formatLine().endsWith("| LLM_REQUEST | FAIL"))
    }

    @Test
    fun masksAndRedactsSecrets() {
        assertEquals("", DiagnosticRedactor.maskSecret(""))
        assertEquals("••••••••", DiagnosticRedactor.maskSecret("short"))
        assertEquals("sk-••••••••xyz", DiagnosticRedactor.maskSecret("sk-1234567890abcdefxyz"))

        val leaked = "Authorization: Bearer superSecretToken123456 and ghp_abcdefghijklmnopqrstuvwxyz1234 and sk-abc1234567890def"
        val clean = DiagnosticRedactor.redactSecrets(leaked)
        assertFalse(clean.contains("superSecretToken123456"))
        assertFalse(clean.contains("ghp_"))
        assertFalse(clean.contains("sk-abc"))
        assertTrue(clean.contains("[REDACTED]"))
    }
}
