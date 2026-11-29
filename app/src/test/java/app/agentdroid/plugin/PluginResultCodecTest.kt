package app.agentdroid.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PluginResultCodecTest {

    @Test
    fun decodesSuccess() {
        val result = PluginResultCodec.decode("""{"result":"{\"ok\":true}","is_error":false}""")
        assertFalse(result.isError)
        assertEquals("""{"ok":true}""", result.json)
    }

    @Test
    fun preservesPluginErrorFlag() {
        val result = PluginResultCodec.decode("""{"result":"nope","is_error":true}""")
        assertTrue(result.isError)
        assertEquals("nope", result.json)
    }

    @Test
    fun rejectsBareJsonAndWrongTypes() {
        assertTrue(PluginResultCodec.decode("""{"ok":true}""").isError)
        assertTrue(PluginResultCodec.decode("""{"result":"x","is_error":"false"}""").isError)
        assertTrue(PluginResultCodec.decode("not json").isError)
    }

    @Test
    fun rejectsOversizedResult() {
        val huge = "x".repeat(app.agentdroid.plugin.api.PluginProtocol.MAX_RESULT_CHARS + 1)
        val result = PluginResultCodec.decode(huge)
        assertTrue(result.isError)
    }
}
