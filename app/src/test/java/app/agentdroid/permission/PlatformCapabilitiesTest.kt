package app.agentdroid.permission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformCapabilitiesTest {

    private fun caps(vararg enabled: String): (String) -> Boolean =
        { id -> id in enabled }

    @Test
    fun `file tools need a granted tree`() {
        assertTrue(PlatformCapabilities.hasGrant("fs_read", true, caps()))
        assertFalse(PlatformCapabilities.hasGrant("fs_read", false, caps()))
        assertFalse(PlatformCapabilities.hasGrant("fs_create", false, caps()))
    }

    @Test
    fun `termux_run requires BOTH the capability and a tree`() {
        // TECH_DEBT #21: the tree check used to shadow the capability check,
        // so termux_run was allowed whenever any directory was granted.
        assertFalse(PlatformCapabilities.hasGrant("termux_run", true, caps()))
        assertFalse(PlatformCapabilities.hasGrant("termux_run", false, caps("termux_enabled")))
        assertTrue(PlatformCapabilities.hasGrant("termux_run", true, caps("termux_enabled")))
        // ... and enabling the capability alone is not enough either.
        assertFalse(
            PlatformCapabilities.hasGrant("termux_run", true, caps("downloads_mediastore")),
        )
    }

    @Test
    fun `termux_status does not need a directory`() {
        assertTrue(PlatformCapabilities.hasGrant("termux_status", false, caps("termux_enabled")))
        assertFalse(PlatformCapabilities.hasGrant("termux_status", false, caps()))
    }

    @Test
    fun `downloads_create is bound to its own switch`() {
        assertTrue(
            PlatformCapabilities.hasGrant("downloads_create", false, caps("downloads_mediastore")),
        )
        assertFalse(PlatformCapabilities.hasGrant("downloads_create", true, caps("termux_enabled")))
    }

    @Test
    fun `screen reading needs the accessibility capability`() {
        assertTrue(PlatformCapabilities.hasGrant("read_screen", false, caps("accessibility_enabled")))
        assertFalse(PlatformCapabilities.hasGrant("read_screen", false, caps("termux_enabled")))
    }

    @Test
    fun `screen actions need their own switch, not the reading one`() {
        listOf("screen_tap", "screen_type", "screen_scroll").forEach { tool ->
            assertTrue(tool, PlatformCapabilities.hasGrant(tool, false, caps("accessibility_actions_enabled")))
            // Reading being on must never enable acting on the screen.
            assertFalse(tool, PlatformCapabilities.hasGrant(tool, false, caps("accessibility_enabled")))
        }
    }

    @Test
    fun `unknown tools are denied by default`() {
        // TECH_DEBT #24: the old implementation returned true for anything it
        // did not know, silently auto-allowing new tools under a persistent grant.
        assertFalse(PlatformCapabilities.hasGrant("future_tool", true, caps("termux_enabled")))
        assertFalse(PlatformCapabilities.hasGrant("", true, caps("downloads_mediastore")))
    }

    @Test
    fun `capability mapping matches the gated tools`() {
        // The Trust screen shows a warning from this mapping; it must agree
        // with hasGrant or the UI would promise a tool that cannot run.
        assertEquals("downloads_mediastore", PlatformCapabilities.capabilityFor("downloads_create"))
        assertEquals("termux_enabled", PlatformCapabilities.capabilityFor("termux_status"))
        assertEquals("termux_enabled", PlatformCapabilities.capabilityFor("termux_run"))
        assertEquals("accessibility_enabled", PlatformCapabilities.capabilityFor("read_screen"))
        assertEquals(
            "accessibility_actions_enabled",
            PlatformCapabilities.capabilityFor("screen_tap"),
        )
        assertEquals(
            "accessibility_actions_enabled",
            PlatformCapabilities.capabilityFor("screen_type"),
        )
        assertEquals(
            "accessibility_actions_enabled",
            PlatformCapabilities.capabilityFor("screen_scroll"),
        )
        assertNull(PlatformCapabilities.capabilityFor("fs_read"))
        assertNull(PlatformCapabilities.capabilityFor("open_url"))
        assertNull(PlatformCapabilities.capabilityFor("future_tool"))
    }

    @Test
    fun `device actions need no platform capability`() {
        listOf(
            "get_device_info", "list_apps", "open_url", "open_app", "set_alarm",
            "search_web", "web_fetch", "create_calendar_event", "share_text",
            "open_maps", "get_device_status", "set_timer", "open_dialer",
            "compose_sms", "open_settings",
        ).forEach {
            assertTrue(it, PlatformCapabilities.hasGrant(it, false, caps()))
        }
    }
}
