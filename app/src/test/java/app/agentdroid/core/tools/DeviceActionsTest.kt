package app.agentdroid.core.tools

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.permission.Decision
import app.agentdroid.permission.Grant
import app.agentdroid.permission.PermissionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Device actions (open_url / open_app / set_alarm) and their per-target grants.
 *
 * Security intent: a target grant must unlock exactly one app/site for exactly
 * one tool, and a hard DENY must still win over it.
 */
@RunWith(RobolectricTestRunner::class)
class DeviceActionsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var pm: PermissionManager

    @Before
    fun setUp() {
        pm = PermissionManager(context)
    }

    // -- URL validation ------------------------------------------------------

    @Test
    fun `http and https urls are accepted`() {
        assertEquals("https://example.com/a", DeviceActionValidation.normalizeUrl("https://example.com/a"))
        assertEquals("http://example.com", DeviceActionValidation.normalizeUrl("  http://example.com  "))
    }

    @Test
    fun `non-web schemes are rejected`() {
        listOf(
            "file:///sdcard/secret.txt",
            "javascript:alert(1)",
            "intent://scan/#Intent;scheme=zxing;end",
            "tel:+1234567",
            "content://com.android.contacts/data/1",
        ).forEach { assertNull("must reject $it", DeviceActionValidation.normalizeUrl(it)) }
    }

    @Test
    fun `empty and hostless urls are rejected`() {
        assertNull(DeviceActionValidation.normalizeUrl(""))
        assertNull(DeviceActionValidation.normalizeUrl("https://"))
        assertNull(DeviceActionValidation.normalizeUrl("example.com"))
    }

    // -- Alarm validation ----------------------------------------------------

    @Test
    fun `alarm time is validated`() {
        assertNull(DeviceActionValidation.alarmTimeError(7, 45))
        assertNull(DeviceActionValidation.alarmTimeError(0, 0))
        assertNull(DeviceActionValidation.alarmTimeError(23, 59))
        assertTrue(DeviceActionValidation.alarmTimeError(24, 0)!!.contains("hour"))
        assertTrue(DeviceActionValidation.alarmTimeError(-1, 0)!!.contains("hour"))
        assertTrue(DeviceActionValidation.alarmTimeError(7, 60)!!.contains("minute"))
    }

    // -- Package validation --------------------------------------------------

    @Test
    fun `package names are validated`() {
        assertEquals("com.whatsapp", DeviceActionValidation.normalizePackage(" com.whatsapp "))
        assertNull(DeviceActionValidation.normalizePackage("whatsapp"))
        assertNull(DeviceActionValidation.normalizePackage(""))
        assertNull(DeviceActionValidation.normalizePackage("com.whatsapp; rm -rf /"))
    }

    // -- Target-scoped grants ------------------------------------------------

    @Test
    fun `sensitive device action needs confirmation without a target grant`() {
        val d = pm.evaluate("open_app", RiskLevel.Sensitive, hasPlatformGrant = true, target = "com.example")
        assertTrue(d is Decision.NeedsUser)
    }

    @Test
    fun `target grant allows exactly that target`() {
        pm.setTargetGrant("open_app", "com.whatsapp", Grant.ALLOW_PERSISTENT)
        val allowed = pm.evaluate("open_app", RiskLevel.Sensitive, true, target = "com.whatsapp")
        assertTrue(allowed is Decision.Allow)
        assertTrue((allowed as Decision.Allow).viaPersistentGrant)
        val other = pm.evaluate("open_app", RiskLevel.Sensitive, true, target = "com.other")
        assertTrue(other is Decision.NeedsUser)
    }

    @Test
    fun `target grant never leaks across tools`() {
        pm.setTargetGrant("open_app", "com.example", Grant.ALLOW_PERSISTENT)
        val d = pm.evaluate("open_url", RiskLevel.Sensitive, true, target = "com.example")
        assertTrue(d is Decision.NeedsUser)
    }

    @Test
    fun `hard deny wins over a target grant`() {
        pm.setTargetGrant("open_url", "example.com", Grant.ALLOW_PERSISTENT)
        pm.setPolicy("open_url", app.agentdroid.permission.ToolPolicy(Grant.DENY))
        val d = pm.evaluate("open_url", RiskLevel.Sensitive, true, target = "example.com")
        assertTrue(d is Decision.Deny)
    }

    @Test
    fun `session target grant dies with revokeAllTrust`() {
        pm.setTargetGrant("open_app", "com.example", Grant.ALLOW_SESSION)
        assertTrue(pm.evaluate("open_app", RiskLevel.Sensitive, true, "com.example") is Decision.Allow)
        pm.revokeAllTrust(listOf("open_app"), emptyList())
        assertTrue(pm.evaluate("open_app", RiskLevel.Sensitive, true, "com.example") is Decision.NeedsUser)
    }

    @Test
    fun `one target grant can be revoked without touching the others`() {
        pm.setTargetGrant("open_app", "com.example.one", Grant.ALLOW_PERSISTENT)
        pm.setTargetGrant("open_app", "com.example.two", Grant.ALLOW_PERSISTENT)
        pm.revokeTargetGrant("open_app", "com.example.one")
        assertEquals(listOf("open_app" to "com.example.two"), pm.listTargetGrants())
        assertTrue(pm.evaluate("open_app", RiskLevel.Sensitive, true, "com.example.one") is Decision.NeedsUser)
        assertTrue(pm.evaluate("open_app", RiskLevel.Sensitive, true, "com.example.two") is Decision.Allow)
    }

    @Test
    fun `revoking a session target grant works too`() {
        pm.setTargetGrant("open_url", "example.com", Grant.ALLOW_SESSION)
        pm.revokeTargetGrant("open_url", "example.com")
        assertTrue(pm.evaluate("open_url", RiskLevel.Sensitive, true, "example.com") is Decision.NeedsUser)
    }

    @Test
    fun `persistent target grants are listable and revocable`() {
        pm.setTargetGrant("open_app", "com.example", Grant.ALLOW_PERSISTENT)
        pm.setTargetGrant("open_url", "example.com", Grant.ALLOW_PERSISTENT)
        val grants = pm.listTargetGrants()
        assertEquals(2, grants.size)
        pm.revokeTargetGrants()
        assertTrue(pm.listTargetGrants().isEmpty())
        assertTrue(pm.evaluate("open_app", RiskLevel.Sensitive, true, "com.example") is Decision.NeedsUser)
    }

    // -- ToolTargets ---------------------------------------------------------

    @Test
    fun `targets are derived from validated arguments`() {
        assertEquals("example.com", ToolTargets.of("open_url", """{"url":"https://example.com/x"}"""))
        assertNull(ToolTargets.of("open_url", """{"url":"file:///etc/passwd"}"""))
        assertEquals("com.whatsapp", ToolTargets.of("open_app", """{"package":"com.whatsapp"}"""))
        assertEquals("alarm", ToolTargets.of("set_alarm", """{"hour":7,"minute":45}"""))
        assertNull(ToolTargets.of("fs_read", """{"path":"x"}"""))
    }

    @Test
    fun `screen action targets are scoped to one label or field`() {
        assertEquals("Send", ToolTargets.of("screen_tap", """{"text":"  Send  "}"""))
        assertEquals("Email", ToolTargets.of("screen_type", """{"field":"Email","value":"x"}"""))
        // No field label: nothing to scope a persistent grant to.
        assertNull(ToolTargets.of("screen_type", """{"value":"x"}"""))
        assertEquals("scroll down", ToolTargets.of("screen_scroll", """{"direction":"down"}"""))
        assertEquals("scroll up", ToolTargets.of("screen_scroll", """{"direction":"UP"}"""))
    }

    @Test
    fun `screen action labels are bounded and collapsed`() {
        val long = "a".repeat(200)
        val target = ToolTargets.of("screen_tap", """{"text":"$long"}""")
        assertEquals(60, target!!.length)
        assertEquals("Send now", ToolTargets.of("screen_tap", """{"text":"Send\n\nnow"}"""))
    }

    @Test
    fun `a screen target grant unlocks only that label`() {
        pm.setTargetGrant("screen_tap", "Send", Grant.ALLOW_PERSISTENT)
        assertTrue(pm.evaluate("screen_tap", RiskLevel.Sensitive, true, "Send") is Decision.Allow)
        assertTrue(pm.evaluate("screen_tap", RiskLevel.Sensitive, true, "Delete") is Decision.NeedsUser)
    }

    @Test
    fun `dialog detail is human readable`() {
        assertEquals("07:45", ToolTargets.detail("set_alarm", """{"hour":7,"minute":45}"""))
        assertEquals("WhatsApp (com.whatsapp)", ToolTargets.detail("open_app", """{"package":"com.whatsapp","label":"WhatsApp"}"""))
        assertEquals("https://example.com", ToolTargets.detail("open_url", """{"url":"https://example.com"}"""))
        assertFalse(ToolTargets.detail("open_app", """{"package":"bad pkg"}""") != null)
    }
}
