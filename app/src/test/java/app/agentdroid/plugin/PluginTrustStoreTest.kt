package app.agentdroid.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginTrustStoreTest {

    private val first = "ab".repeat(32)
    private val second = "cd".repeat(32)

    @Test
    fun emptyStoreTrustsNothing() {
        assertFalse(PluginTrustStore.EMPTY.isTrusted(listOf(first)))
    }

    @Test
    fun acceptsThePinnedFingerprint() {
        val store = PluginTrustStore.of(listOf(first))
        assertTrue(store.isTrusted(listOf(first)))
    }

    @Test
    fun normalizesColonsPrefixAndCase() {
        val formatted = "SHA-256:" + first.uppercase().chunked(2).joinToString(":")
        val store = PluginTrustStore.of(listOf(formatted))
        assertTrue(store.isTrusted(listOf(first)))
        assertEquals(first, PluginTrustStore.normalize(formatted))
    }

    @Test
    fun everySignerMustBeTrusted() {
        val store = PluginTrustStore.of(listOf(first))
        assertFalse(store.isTrusted(listOf(first, second)))
        assertTrue(PluginTrustStore.of(listOf(first, second)).isTrusted(listOf(first, second)))
    }

    @Test
    fun missingOrMalformedSignersFailClosed() {
        val store = PluginTrustStore.of(listOf(first))
        assertFalse(store.isTrusted(emptyList()))
        assertFalse(store.isTrusted(listOf("not-a-fingerprint")))
        assertThrows(IllegalArgumentException::class.java) {
            PluginTrustStore.of(listOf("zz".repeat(32)))
        }
    }
}
