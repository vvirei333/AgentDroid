package app.agentdroid.permission

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Negative security tests for the Permission Manager.
 *
 * Threat model: the model (or injected content relayed by the model) tries to
 * obtain execution rights it was not granted. The Permission Manager must
 * deny by default, honor explicit DENY, and never trust anything derived
 * from model output.
 */
@RunWith(RobolectricTestRunner::class)
class PermissionManagerTest {

    private lateinit var pm: PermissionManager
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        pm = PermissionManager(context)
    }

    @Test
    fun `unknown tool is denied by default - requires user confirmation`() {
        val decision = pm.evaluate("fs_create", app.agentdroid.core.model.RiskLevel.Mutating, hasPlatformGrant = true)
        assertTrue(decision is Decision.NeedsUser)
    }

    @Test
    fun `explicit DENY blocks execution even with platform grant`() {
        pm.setGrant("fs_create", Grant.DENY)
        val decision = pm.evaluate("fs_create", app.agentdroid.core.model.RiskLevel.Mutating, hasPlatformGrant = true)
        assertTrue(decision is Decision.Deny)
    }

    @Test
    fun `ALLOW without platform grant still needs user for fs tools`() {
        // The user allowed the tool, but never granted a directory via SAF:
        // execution must still not happen.
        pm.setGrant("fs_create", Grant.ALLOW)
        val decision = pm.evaluate("fs_create", app.agentdroid.core.model.RiskLevel.Mutating, hasPlatformGrant = false)
        assertTrue(decision is Decision.NeedsUser)
    }

    @Test
    fun `ALLOW with platform grant allows for granted tree`() {
        pm.setGrant("fs_create", Grant.ALLOW)
        val decision = pm.evaluate("fs_create", app.agentdroid.core.model.RiskLevel.Mutating, hasPlatformGrant = true)
        assertEquals(Decision.Allow, decision)
    }

    @Test
    fun `non-fs tools do not require a platform tree grant`() {
        pm.setGrant("get_device_info", Grant.ALLOW)
        val decision = pm.evaluate("get_device_info", app.agentdroid.core.model.RiskLevel.ReadOnly, hasPlatformGrant = false)
        assertEquals(Decision.Allow, decision)
    }

    @Test
    fun `no tree grant is available until the user grants one`() {
        assertNull(pm.grantedTree())
    }

    @Test
    fun `session grants do not survive a fresh instance`() {
        pm.setGrant("fs_read", Grant.ALLOW_SESSION)
        assertEquals(
            Decision.Allow,
            pm.evaluate("fs_read", app.agentdroid.core.model.RiskLevel.ReadOnly, hasPlatformGrant = true),
        )
        // New instance: session grant gone → back to ASK (NeedsUser).
        val fresh = PermissionManager(context)
        assertTrue(
            fresh.evaluate("fs_read", app.agentdroid.core.model.RiskLevel.ReadOnly, hasPlatformGrant = true)
                is Decision.NeedsUser
        )
    }

    @Test
    fun `revoking trees removes platform grant`() {
        pm.setGrant("fs_list", Grant.ALLOW)
        // Simulate a grant then revoke: evaluate flips to NeedsUser.
        pm.revokeTrees()
        assertTrue(
            pm.evaluate("fs_list", app.agentdroid.core.model.RiskLevel.ReadOnly, hasPlatformGrant = false)
                is Decision.NeedsUser
        )
    }
}
