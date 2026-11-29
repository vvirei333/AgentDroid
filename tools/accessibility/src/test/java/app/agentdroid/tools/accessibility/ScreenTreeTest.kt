package app.agentdroid.tools.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTreeTest {

    private fun leaf(text: String, clickable: Boolean = false) =
        UiNode(cls = "android.widget.TextView", text = text, clickable = clickable)

    @Test
    fun `nested elements keep their indentation`() {
        // Only described containers ("interesting" nodes) open a level, so the
        // model sees structure where the screen actually has structure.
        val root = UiNode(
            cls = "android.widget.ScrollView",
            scrollable = true,
            children = listOf(
                leaf("Settings"),
                UiNode(
                    cls = "android.widget.LinearLayout",
                    viewId = "com.example:id/wifi_row",
                    children = listOf(leaf("Wi-Fi", clickable = true)),
                ),
            ),
        )
        val rendered = ScreenTree.render(root)
        assertEquals(
            listOf(
                "ScrollView scrollable",
                "  TextView \"Settings\"",
                "  LinearLayout com.example:id/wifi_row",
                "    TextView \"Wi-Fi\" tappable",
            ),
            rendered.lines(),
        )
    }

    @Test
    fun `containers without text do not add indentation`() {
        val root = UiNode(
            cls = "FrameLayout",
            children = listOf(
                UiNode(cls = "FrameLayout", children = listOf(leaf("Hello"))),
            ),
        )
        // A model reading nested junk would mis-handle depth; flatten it.
        assertEquals("TextView \"Hello\"", ScreenTree.render(root))
    }

    @Test
    fun `password fields never expose their content`() {
        val root = UiNode(
            cls = "android.widget.EditText",
            text = "hunter2",
            password = true,
            editable = true,
        )
        val rendered = ScreenTree.render(root)
        assertTrue(rendered.contains("<password field>"))
        assertFalse(rendered.contains("hunter2"))
    }

    @Test
    fun `long text is collapsed and truncated`() {
        val long = "a".repeat(400)
        val rendered = ScreenTree.render(leaf("line one\nline two   " + long))
        assertFalse(rendered.contains("\n"))
        assertTrue(rendered.endsWith("…\""))
        assertTrue(rendered.length < ScreenTree.MAX_TEXT + 40)
    }

    @Test
    fun `node count is capped and says so`() {
        val root = UiNode(
            cls = "FrameLayout",
            children = (1..50).map { leaf("item $it") },
        )
        val rendered = ScreenTree.render(root, maxNodes = 10)
        assertEquals(10, rendered.lines().count { it.startsWith("TextView") })
        assertTrue(rendered.contains("more elements not shown"))
    }

    @Test
    fun `quotes in untrusted text cannot break the format`() {
        val rendered = ScreenTree.render(leaf("say \"hi\" now"))
        assertEquals("TextView \"say 'hi' now\"", rendered)
    }

    @Test
    fun `view id and state flags are rendered`() {
        val node = UiNode(
            cls = "android.widget.Switch",
            viewId = "com.example:id/sync",
            checked = false,
            enabled = false,
            bounds = "[0,0][100,50]",
        )
        assertEquals(
            "Switch com.example:id/sync unchecked disabled [0,0][100,50]",
            ScreenTree.render(node),
        )
    }

    @Test
    fun `empty tree renders a placeholder`() {
        assertEquals("(no readable UI elements)", ScreenTree.render(UiNode(cls = "FrameLayout")))
    }
}
