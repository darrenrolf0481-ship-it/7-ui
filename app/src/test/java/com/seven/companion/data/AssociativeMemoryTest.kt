package com.seven.companion.data

import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.SecureKeyValueStore
import org.junit.Assert.assertFalse
import org.junit.Test

private class InMemorySecureStore2 : SecureKeyValueStore {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()
    override fun getString(key: String, default: String): String = strings[key] ?: default
    override fun putString(key: String, value: String) { strings[key] = value }
    override fun getBoolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
    override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
    override fun remove(key: String) { strings.remove(key); booleans.remove(key) }
}

class AssociativeMemoryTest {
    @Test
    fun associativeContextWarmingDefaultsDisabled() {
        val manager = EncryptedSettingsManager(InMemorySecureStore2())
        assertFalse(manager.state.value.associativeContextWarmingEnabled)
    }

    @Test
    fun memoryAssociationRelationTypesAreConstrained() {
        // Compile-time smoke test for new entity shape.
        val entity = MemoryAssociationEntity(
            fromMemoryId = "a",
            toMemoryId = "b",
            relationType = "CONTRADICTS",
            createdAtMs = 1L,
            updatedAtMs = 1L
        )
        org.junit.Assert.assertEquals("CONTRADICTS", entity.relationType)
        org.junit.Assert.assertFalse(entity.isInvalidated)
    }
}
