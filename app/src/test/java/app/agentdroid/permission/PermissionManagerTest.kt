package app.agentdroid.permission

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Security tests for the Permission Manager (M3+M4 semantics).
 *
 * Threat model: the model (or injected content relayed by the model) tries
 * to obtain execution rights it was not granted. Deny by default, explicit
 * DENY always wins, Sensitive actions can never be pre-granted, persistent
 * grants survive restarts but stay scoped per tool.
 */
@RunWith(RobolectricTestRunner::class)
open class PermissionManagerTest {

    private lateinit var pm: PermissionManager
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        pm = PermissionManager(context)
    }

    // -- Defaults -----------------------------------------------------------

    @Test
    fun `unknown tool requires user confirmation by default`() {
        val decision = pm.evaluate("fs_create", Risk(), hasPlatformGrant = true)
        assertTrue(decision is Decision.NeedsUser)
    }

    @Test
    fun `no tree grant is available until the user grants one`() {
        assertNull(pm.grantedTree())
    }

    // -- DENY ----------------------------------------------------------------

    @Test
    fun `explicit DENY blocks execution even with platform grant`() {
        pm.setPolicy("fs_create", ToolPolicy(Grant.DENY))
        val decision = pm.evaluate("fs_create", Risk(), hasPlatformGrant = true)
        assertTrue(decision is Decision.Deny)
    }

    // -- Persistent grants (M4) ----------------------------------------------

    @Test
    fun `ALLOW_PERSISTENT survives a fresh instance (restart)`() {
        pm.setPolicy("fs_create", ToolPolicy(Grant.ALLOW_PERSISTENT))
        val fresh = PermissionManager(context)
        assertEquals(
            Decision.Allow(viaPersistentGrant = true),
            fresh.evaluate("fs_create", Risk(), hasPlatformGrant = true),
        )
    }

    @Test
    fun `persistent grant does not leak to other tools`() {
        pm.setPolicy("fs_create", ToolPolicy(Grant.ALLOW_PERSISTENT))
        val fresh = PermissionManager(context)
        // fs_read has no policy of its own → default ASK.
        assertTrue(
            fresh.evaluate("fs_read", Risk(), hasPlatformGrant = true) is Decision.NeedsUser
        )
    }

    @Test
    fun `revokeTrees removes the platform grant - persistent tool grant is not enough`() {
        pm.setPolicy("fs_create", ToolPolicy(Grant.ALLOW_PERSISTENT))
        // Without a tree the platform grant is false → NeedsUser, never Allow.
        assertTrue(
            pm.evaluate("fs_create", Risk(), hasPlatformGrant = false) is Decision.NeedsUser
        )
        pm.revokeTrees()
        assertNull(pm.grantedTree())
    }

    // -- Session grants --------------------------------------------------------

    @Test
    fun `session grants do not survive a fresh instance`() {
        pm.setPolicy("fs_read", ToolPolicy(Grant.ALLOW_SESSION))
        assertEquals(
            Decision.Allow(viaPersistentGrant = false),
            pm.evaluate("fs_read", Risk(), hasPlatformGrant = true),
        )
        val fresh = PermissionManager(context)
        assertTrue(
            fresh.evaluate("fs_read", Risk(), hasPlatformGrant = true) is Decision.NeedsUser
        )
    }

    // -- Sensitive invariant (M4) ----------------------------------------------

    @Test
    fun `SENSITIVE actions can never be pre-granted`() {
        pm.setPolicy("dangerous_tool", ToolPolicy(Grant.ALLOW_PERSISTENT))
        val decision = pm.evaluate("dangerous_tool", Sensitive(), hasPlatformGrant = true)
        assertTrue(decision is Decision.NeedsUser)
    }

    @Test
    fun `SENSITIVE actions still honor DENY`() {
        pm.setPolicy("dangerous_tool", ToolPolicy(Grant.DENY))
        val decision = pm.evaluate("dangerous_tool", Sensitive(), hasPlatformGrant = true)
        assertTrue(decision is Decision.Deny)
    }

    // -- Capability switches (M4) ----------------------------------------------

    @Test
    fun `MediaStore capability switch is off by default and toggles`() {
        assertFalse(pm.isCapabilityEnabled("downloads_mediastore"))
        pm.setCapabilityEnabled("downloads_mediastore", true)
        assertTrue(pm.isCapabilityEnabled("downloads_mediastore"))
    }

    @Test
    fun `capability switch persists across instances`() {
        pm.setCapabilityEnabled("downloads_mediastore", true)
        val fresh = PermissionManager(context)
        assertTrue(fresh.isCapabilityEnabled("downloads_mediastore"))
    }

    // -- platform grant + policy combinations ----------------------------------

    @Test
    fun `ALLOW_PERSISTENT without platform grant still needs user`() {
        pm.setPolicy("downloads_create", ToolPolicy(Grant.ALLOW_PERSISTENT))
        assertTrue(
            pm.evaluate("downloads_create", Risk(), hasPlatformGrant = false) is Decision.NeedsUser
        )
    }

    private fun Risk() = app.agentdroid.core.model.RiskLevel.Mutating
    private fun Sensitive() = app.agentdroid.core.model.RiskLevel.Sensitive
}
