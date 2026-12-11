package com.seven.companion

import com.seven.companion.security.EndpointValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointValidatorTest {

    @Test
    fun acceptsHttpsAndLoopback127001() {
        assertTrue(EndpointValidator.validateEndpointUrl("https://openrouter.ai/api/v1/chat/completions").isValid)
        assertTrue(EndpointValidator.validateEndpointUrl("http://127.0.0.1:11434/v1/chat/completions").isValid)
        assertTrue(EndpointValidator.validateEndpointUrl("http://127.0.0.1/mcp").isValid)
    }

    @Test
    fun rejectsCleartextNonLoopbackAndMalformedUrls() {
        assertFalse(EndpointValidator.validateEndpointUrl("http://example.com/v1/chat").isValid)
        assertFalse(EndpointValidator.validateEndpointUrl("http://localhost:11434/v1/chat").isValid)
        assertFalse(EndpointValidator.validateEndpointUrl("http://192.168.1.50:8080/v1/chat").isValid)
        assertFalse(EndpointValidator.validateEndpointUrl("https://user:pass@example.com/v1").isValid)
        assertFalse(EndpointValidator.validateEndpointUrl("ftp://example.com/file").isValid)
        assertFalse(EndpointValidator.validateEndpointUrl("").isValid)
    }

    @Test
    fun validatesDiscordSnowflakesAndLists() {
        assertTrue(EndpointValidator.isValidSnowflake("123456789012345678"))
        assertTrue(EndpointValidator.isValidSnowflake("12345678901234567890"))
        assertFalse(EndpointValidator.isValidSnowflake("12345"))
        assertFalse(EndpointValidator.isValidSnowflake("abc123456789012345"))

        val parsed = EndpointValidator.parseSnowflakeList("111111111111111111, 222222222222222222")
        assertEquals(setOf("111111111111111111", "222222222222222222"), parsed)
        assertFalse(EndpointValidator.validateSnowflakeList("111111111111111111, invalid_id").isValid)
    }
}
