package app.agentdroid.permission

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * M5 tests: batch presets, per-directory scopes, revoke-all, restart.
 *
 * Security invariants:
 * - Presets are explicit lists; unknown/absent tools stay ASK.
 * - Sensitive tools never get persistent execution from a preset.
 * - Revoke-all returns the system to confirm-by-default.
 * - Directory access is per-tree; revoking one tree never revokes another.
 */
@RunWith(RobolectricTestRunner::class)
open class TrustPresetsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val allTools = listOf(
        "get_device_info", "fs_list", "fs_read", "fs_create", "downloads_create",
    )

    // -- Presets --------------------------------------------------------------

    @Test
    fun `conservative preset grants only read-only tools`() {
        val policies = TrustPresets.policies(Preset.CONSERVATIVE, allTools).toMap()
        assertEquals(Grant.ALLOW_PERSISTENT, policies["get_device_info"])
        assertEquals(Grant.ALLOW_PERSISTENT, policies["fs_list"])
        assertEquals(Grant.ALLOW_PERSISTENT, policies["fs_read"])
        assertFalse(policies.containsKey("fs_create"))
        assertFalse(policies.containsKey("downloads_create"))
    }

    @Test
    fun `balanced preset covers writes but asks for new capabilities`() {
        val policies = TrustPresets.policies(Preset.BALANCED, allTools).toMap()
        assertEquals(Grant.ALLOW_PERSISTENT, policies["fs_create"])
        assertFalse(policies.containsKey("downloads_create"))
    }

    @Test
    fun `preset application through the manager is effective and persistent`() {
        val pm = PermissionManager(context)
        TrustPresets.policies(Preset.BALANCED, allTools).forEach { (tool, grant) ->
            pm.setPolicy(tool, ToolPolicy(grant))
        }
        val fresh = PermissionManager(context) // restart simulation
        assertEquals(
            Decision.Allow(viaPersistentGrant = true),
            fresh.evaluate("fs_create", app.agentdroid.core.model.RiskLevel.Mutating, hasPlatformGrant = true),
        )
    }

    @Test
    fun `preset never bypasses Sensitive enforcement`() {
        val pm = PermissionManager(context)
        TrustPresets.policies(Preset.ADVANCED, allTools).forEach { (tool, grant) ->
            pm.setPolicy(tool, ToolPolicy(grant))
        }
        // A hypothetical sensitive tool with a preset grant still needs the user.
        pm.setPolicy("sms_send", ToolPolicy(Grant.ALLOW_PERSISTENT))
        assertTrue(
            pm.evaluate("sms_send", app.agentdroid.core.model.RiskLevel.Sensitive, hasPlatformGrant = true)
                is Decision.NeedsUser
        )
    }

    // -- Revoke all --------------------------------------------------------------

    @Test
    fun `revokeAllTrust resets everything to confirm-by-default`() {
        val pm = PermissionManager(context)
        pm.setPolicy("fs_create", ToolPolicy(Grant.ALLOW_PERSISTENT))
        pm.setCapabilityEnabled("downloads_mediastore", true)
        pm.revokeAllTrust(allTools, listOf("downloads_mediastore"))

        val fresh = PermissionManager(context)
        assertTrue(
            fresh.evaluate("fs_create", app.agentdroid.core.model.RiskLevel.Mutating, hasPlatformGrant = true)
                is Decision.NeedsUser
        )
        assertFalse(fresh.isCapabilityEnabled("downloads_mediastore"))
        assertNull(fresh.grantedTree())
    }

    // -- Per-directory scopes (M5) ----------------------------------------------

    private fun fakeTree(suffix: String) =
        Uri.parse("content://com.android.externalstorage.documents/tree/primary%3A${suffix.replace("/", "%2F")}")

    @Test
    fun `two directories can be granted independently`() {
        val pm = PermissionManager(context)
        pm.addTreeGrant(context, fakeTree("Download/AgentDroid"))
        pm.addTreeGrant(context, fakeTree("Documents/AgentDroid"))
        assertEquals(2, pm.listTreeGrants().size)
    }

    @Test
    fun `revoking one directory keeps the other`() {
        val pm = PermissionManager(context)
        val treeA = fakeTree("Download/AgentDroid")
        val treeB = fakeTree("Documents/AgentDroid")
        pm.addTreeGrant(context, treeA)
        pm.addTreeGrant(context, treeB)

        pm.revokeTree(treeA)
        assertEquals(listOf(treeB), pm.listTreeGrants())
        assertEquals(treeB, pm.grantedTree())
    }

    @Test
    fun `findTreeByLabel matches the full path exactly`() {
        val pm = PermissionManager(context)
        pm.addTreeGrant(context, fakeTree("Download/AgentDroid"))
        assertEquals(
            fakeTree("Download/AgentDroid"),
            pm.findTreeByLabel("Download/AgentDroid"),
        )
        assertNull(pm.findTreeByLabel("Pictures/Nope"))
    }

    @Test
    fun `findTreeByLabel never matches a longer path by suffix`() {
        // TECH_DEBT #25: "AgentDroid" used to match "Download/NotAgentDroid".
        val pm = PermissionManager(context)
        pm.addTreeGrant(context, fakeTree("Download/NotAgentDroid"))
        assertNull(pm.findTreeByLabel("AgentDroid"))
        assertNull(pm.findTreeByLabel("NotAgentDroid"))
        assertNull(pm.findTreeByLabel("xDownload/NotAgentDroid"))
        assertEquals(
            fakeTree("Download/NotAgentDroid"),
            pm.findTreeByLabel("Download/NotAgentDroid"),
        )
    }

    @Test
    fun `revokeTrees clears every directory`() {
        val pm = PermissionManager(context)
        pm.addTreeGrant(context, fakeTree("Download/AgentDroid"))
        pm.addTreeGrant(context, fakeTree("Documents/AgentDroid"))
        pm.revokeTrees()
        assertTrue(pm.listTreeGrants().isEmpty())
        assertNull(PermissionManager(context).grantedTree()) // persisted state too
    }

    @Test
    fun `unknown directory label never resolves`() {
        val pm = PermissionManager(context)
        pm.addTreeGrant(context, fakeTree("Download/AgentDroid"))
        assertNull(pm.findTreeByLabel("../../etc"))
        assertNull(pm.findTreeByLabel("C:/Windows"))
    }
}
