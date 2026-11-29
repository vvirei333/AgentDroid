package app.agentdroid.ui

import app.agentdroid.ui.i18n.En
import app.agentdroid.ui.i18n.Ru
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageTextTest {

    @Test
    fun `plain text stays one prose segment`() {
        val segments = MessageText.segments("Hello\nthere")
        assertEquals(listOf(MessageSegment.Prose("Hello\nthere")), segments)
    }

    @Test
    fun `empty text has no segments`() {
        assertTrue(MessageText.segments("").isEmpty())
    }

    @Test
    fun `tool line becomes a chip between prose blocks`() {
        val segments = MessageText.segments("Let me look.\n🔧 read_screen\nDone.")
        assertEquals(
            listOf(
                MessageSegment.Prose("Let me look."),
                MessageSegment.Tool("read_screen"),
                MessageSegment.Prose("Done."),
            ),
            segments,
        )
    }

    @Test
    fun `consecutive tool lines each get a chip`() {
        val segments = MessageText.segments("🔧 list_apps\n🔧 open_app\nХорошо")
        assertEquals(
            listOf(
                MessageSegment.Tool("list_apps"),
                MessageSegment.Tool("open_app"),
                MessageSegment.Prose("Хорошо"),
            ),
            segments,
        )
    }

    @Test
    fun `tool name is trimmed of stray spaces`() {
        assertEquals(
            listOf(MessageSegment.Tool("fs_read")),
            MessageText.segments("   🔧   fs_read   "),
        )
    }

    @Test
    fun `a bare wrench emoji is prose, not a tool`() {
        val segments = MessageText.segments("🔧")
        assertEquals(listOf(MessageSegment.Prose("🔧")), segments)
    }

    @Test
    fun `windows line endings still split`() {
        val segments = MessageText.segments("Hi\r\n🔧 read_screen\r\nBye")
        assertEquals(
            listOf(
                MessageSegment.Prose("Hi"),
                MessageSegment.Tool("read_screen"),
                MessageSegment.Prose("Bye"),
            ),
            segments,
        )
    }

    @Test
    fun `every registered tool has a label in both languages`() {
        val tools = listOf(
            "get_device_info", "list_apps", "open_url", "open_app", "set_alarm",
            "read_screen", "screen_tap", "screen_type", "screen_scroll",
            "fs_list", "fs_read", "fs_create", "fs_delete", "fs_rename", "fs_mkdir",
            "fs_copy", "fs_move", "fs_tree", "clipboard_read", "clipboard_write",
            "downloads_create",
            "termux_status", "termux_run",
        )
        assertEquals(23, En.toolLabels.size)
        assertEquals(En.toolLabels.keys, Ru.toolLabels.keys)
        tools.forEach { tool ->
            assertTrue("EN label missing for $tool", En.toolLabels.containsKey(tool))
            assertTrue("RU label missing for $tool", Ru.toolLabels.containsKey(tool))
        }
    }
}
