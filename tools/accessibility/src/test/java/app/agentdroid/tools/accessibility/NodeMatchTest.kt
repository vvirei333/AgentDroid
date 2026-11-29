package app.agentdroid.tools.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NodeMatchTest {

    @Test
    fun `normalize collapses whitespace`() {
        assertEquals("Send now", NodeMatch.normalize("  Send\n\n  now "))
        assertEquals("", NodeMatch.normalize(null))
        assertEquals("", NodeMatch.normalize("   "))
    }

    @Test
    fun `exact match beats contains`() {
        assertEquals(2, NodeMatch.score("Send", "send"))
        assertEquals(1, NodeMatch.score("Send feedback", "send"))
        assertEquals(0, NodeMatch.score("Delete", "send"))
    }

    @Test
    fun `empty labels and queries never match`() {
        assertEquals(0, NodeMatch.score(null, "send"))
        assertEquals(0, NodeMatch.score("   ", "send"))
        assertEquals(0, NodeMatch.score("Send", ""))
    }

    @Test
    fun `label falls back to the description for icon buttons`() {
        assertEquals("Open settings", NodeMatch.labelOf(null, " Open settings "))
        assertEquals("Visible", NodeMatch.labelOf("Visible", "content description"))
        assertNull(NodeMatch.labelOf(null, null))
        assertNull(NodeMatch.labelOf(" ", ""))
    }

    @Test
    fun `label is bounded so a wall of text cannot flood the model`() {
        val label = NodeMatch.labelOf("a".repeat(500), null)!!
        assertEquals(NodeMatch.MAX_QUERY, label.length)
    }
}
