package app.agentdroid.plugin

import app.agentdroid.core.model.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PluginTargetExtractorTest {

    @Test
    fun urlTargetIsTheNormalizedHost() {
        assertEquals(
            "example.com",
            PluginTargetExtractor.target(TargetKind.URL_HOST, """{"url":" https://example.com/a?b=1 "}"""),
        )
    }

    @Test
    fun packageAndPathAreNormalized() {
        assertEquals(
            "com.example.app",
            PluginTargetExtractor.target(TargetKind.PACKAGE, """{"package":" com.example.app "}"""),
        )
    }

    @Test
    fun pathUsesTheDeclaredArgumentOnly() {
        val args = """{"path":"  Docs / notes.txt  ","other":"evil"}"""
        assertEquals("Docs / notes.txt", PluginTargetExtractor.target(TargetKind.PATH, args))
        assertNull(PluginTargetExtractor.target(TargetKind.PATH, """{"other":"evil"}"""))
    }

    @Test
    fun fixedBucketsIgnoreArguments() {
        assertEquals("alarm", PluginTargetExtractor.target(TargetKind.ALARM, "{}"))
        assertEquals("clipboard", PluginTargetExtractor.target(TargetKind.CLIPBOARD, "{}"))
        assertNull(PluginTargetExtractor.target(TargetKind.NONE, """{"url":"https://x.y"}"""))
    }

    @Test
    fun malformedArgumentsHaveNoTarget() {
        assertNull(PluginTargetExtractor.target(TargetKind.URL_HOST, "not json"))
    }
}
