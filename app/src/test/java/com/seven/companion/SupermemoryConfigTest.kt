package com.seven.companion

import com.seven.companion.network.ExternalToolClients
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticRedactor
import com.seven.companion.security.EndpointValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupermemoryConfigTest {

    @Test
    fun defaultsUseIsolatedSevenNamespaceAndStartOff() {
        val defaults = AppSettingsSnapshot()
        assertFalse(defaults.supermemoryEnabled)
        assertFalse(defaults.hasSupermemoryKey)
        assertEquals("sage-7", defaults.supermemoryNamespace)
    }

    @Test
    fun validatesNamespaceAndV5EndpointUrlsStrictly() {
        assertTrue(EndpointValidator.validateSupermemoryNamespace("sage-7").isValid)
        assertTrue(EndpointValidator.validateSupermemoryNamespace("sage_7.v2").isValid)
        assertFalse(EndpointValidator.validateSupermemoryNamespace("").isValid)
        assertFalse(EndpointValidator.validateSupermemoryNamespace("..").isValid)
        assertFalse(EndpointValidator.validateSupermemoryNamespace("sage/7").isValid)
        assertFalse(EndpointValidator.validateSupermemoryNamespace("sage 7").isValid)

        val searchUrl = ExternalToolClients.buildSupermemorySearchUrl("sage-7")
        val docUrl = ExternalToolClients.buildSupermemoryDocumentUrl("sage-7")
        assertEquals("https://api.supermemory.ai/ns/sage-7/search", searchUrl)
        assertEquals("https://api.supermemory.ai/ns/sage-7/document", docUrl)

        assertTrue(EndpointValidator.isValidSupermemoryUrl(searchUrl))
        assertTrue(EndpointValidator.isValidSupermemoryUrl(docUrl))
        assertFalse(EndpointValidator.isValidSupermemoryUrl("http://api.supermemory.ai/ns/sage-7/search"))
        assertFalse(EndpointValidator.isValidSupermemoryUrl("https://evil.example.com/ns/sage-7/search"))
    }

    @Test
    fun parsesDirectAndDataWrappedV5SearchResults() {
        val wrapped = """
            {
              "data": {
                "results": [
                  { "memory": "Seven lives in the Moonlit Roost.", "similarity": 0.84 },
                  { "chunk": "Starcity Lounge memories stay in sage-7.", "score": 0.71 }
                ]
              }
            }
        """.trimIndent()
        val parsed = ExternalToolClients.parseSupermemoryResults(wrapped)
        assertEquals(2, parsed.size)
        assertEquals("Seven lives in the Moonlit Roost.", parsed[0].first)
        assertEquals(0.84, parsed[0].second ?: 0.0, 0.001)
        assertEquals("Starcity Lounge memories stay in sage-7.", parsed[1].first)
    }

    @Test
    fun redactsSupermemoryKeysInDiagnostics() {
        val safe = DiagnosticRedactor.redactSecrets("Auth error with sm_live_SEVEN1234567890")
        assertFalse(safe.contains("sm_live_SEVEN1234567890"))
        assertTrue(safe.contains("[REDACTED]"))
    }
}
