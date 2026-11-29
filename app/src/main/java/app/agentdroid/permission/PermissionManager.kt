package app.agentdroid.permission

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import org.json.JSONArray
import org.json.JSONObject

/**
 * Grant decision for one tool call.
 */
sealed interface Decision {
    /** Execute immediately (grant exists and covers the scope). */
    data class Allow(val viaPersistentGrant: Boolean) : Decision
    /** Hard deny — return an error result to the model. */
    data class Deny(val reason: String) : Decision
    /** Needs the user: show confirmation / launch the SAF picker. */
    data class NeedsUser(val reason: String) : Decision
}

/**
 * Grant states per tool.
 *
 * Scope rules (M4): a persistent grant is tied to the tool AND its declared
 * scope. File tools can only ever operate inside user-granted SAF trees
 * (enforced by construction in tools/fs); downloads_create is bound to the
 * MediaStore Downloads collection only. One grant never leaks into another
 * tool's domain.
 */
enum class Grant {
    /** Always ask the user before executing (default for new tools). */
    ASK,
    /** Deny outright — never executed. */
    DENY,
    /** Granted for this session only (in-memory, lost on process death). */
    ALLOW_SESSION,
    /** Persistently granted: survives restarts, still scoped per tool. */
    ALLOW_PERSISTENT,
}

/** Persisted policy for one tool. Scope lives in the grant itself: see [Grant]. */
data class ToolPolicy(val grant: Grant)

/**
 * Central Permission Manager.
 *
 * Guarantees (ARCHITECTURE.md §6, §10.2):
 * - The ONLY entry point between the agent loop and tool execution.
 *   The model cannot reach execution without passing evaluate() here.
 * - Grants are stored app-side (prefs), outside any model-visible context.
 *   Nothing in the model's request can create, extend, or bypass a grant —
 *   evaluate() takes no model-controlled input.
 * - Sensitive-risk tools can NEVER hold ALLOW_PERSISTENT or ALLOW_SESSION:
 *   they always require a live user confirmation.
 * - SAF tree URIs are persisted with the platform's own permission system.
 */
class PermissionManager(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        context.getSharedPreferences("agentdroid_permissions", Context.MODE_PRIVATE)

    /** URIs of SAF tree grants, keyed "fs_tree". */
    private val treeUris = mutableListOf<Uri>()

    /** In-memory session grants (lost on process death). */
    private val sessionGrants = mutableSetOf<String>()

    /** In-memory session grants for specific targets (device actions). */
    private val sessionTargetGrants = mutableSetOf<String>()

    /** Restores persisted SAF grants and policies. Call once at startup. */
    fun restore(context: Context) {
        prefs.getStringSet(KEY_TREES, emptySet())?.forEach { encoded ->
            runCatching { treeUris.add(Uri.parse(encoded)) }
        }
        treeUris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
    }

    /** Adds (and persists) a SAF tree grant picked by the user. */
    fun addTreeGrant(context: Context, treeUri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        synchronized(treeUris) {
            treeUris.removeAll { it.toString() == treeUri.toString() }
            treeUris.add(treeUri)
            prefs.edit()
                .putStringSet(KEY_TREES, treeUris.map { it.toString() }.toSet())
                .apply()
        }
    }

    /** Current default granted tree (the most recently granted). Null = none. */
    fun grantedTree(): Uri? = treeUris.lastOrNull()

    /** All granted trees. Each grant is one directory — per-directory scopes. */
    fun listTreeGrants(): List<Uri> = synchronized(treeUris) { treeUris.toList() }

    /**
     * Finds a granted tree by its FULL decoded path, e.g. "Download/AgentDroid".
     *
     * Matching is exact, never a suffix: "Download/AgentDroid" must not resolve
     * to "Download/NotAgentDroid", and traversal-looking labels never resolve.
     */
    fun findTreeByLabel(labelPath: String): Uri? {
        val wanted = labelPath.trim().trim('/')
        if (wanted.isEmpty()) return null
        if (wanted.contains('\\') || wanted.contains(':')) return null
        if (wanted.split('/').any { it == ".." || it == "." || it.isEmpty() }) return null
        return listTreeGrants().lastOrNull { uri ->
            treeRelativePath(uri).equals(wanted, ignoreCase = true)
        }
    }

    /** Decoded path inside the volume, e.g. "Download/AgentDroid". */
    private fun treeRelativePath(uri: Uri): String {
        val decoded = treePath(uri)
        val colon = decoded.indexOf(':')
        val path = if (colon >= 0) decoded.substring(colon + 1) else decoded
        return path.trim('/')
    }

    /** Human-readable path of a tree URI, e.g. "Download/AgentDroid". */
    fun treePath(uri: Uri): String =
        java.net.URLDecoder.decode(
            uri.toString().substringAfter("tree/", ""), Charsets.UTF_8.name(),
        ).trimEnd('/')

    /** Revokes ONE granted directory (per-directory scope revocation). */
    fun revokeTree(uri: Uri) {
        synchronized(treeUris) {
            treeUris.removeAll { it.toString() == uri.toString() }
            prefs.edit().putStringSet(KEY_TREES, treeUris.map { it.toString() }.toSet()).apply()
        }
        runCatching {
            appContext.contentResolver.releasePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    /**
     * Revokes every granted directory AND drops the platform-side persistable
     * URI permissions. Without the release the OS keeps our access even though
     * the app forgot the grant — a revoked directory would still be readable by
     * a SAF URI if one leaked (TECH_DEBT #22).
     */
    fun revokeTrees() {
        val granted = synchronized(treeUris) {
            val copy = treeUris.toList()
            treeUris.clear()
            copy
        }
        prefs.edit().remove(KEY_TREES).apply()
        granted.forEach { uri ->
            runCatching {
                appContext.contentResolver.releasePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
    }

    /** Resets every tool policy to ASK and disables all capabilities. */
    fun revokeAllTrust(knownTools: List<String>, capabilities: List<String>) {
        knownTools.forEach { setPolicy(it, ToolPolicy(Grant.ASK)) }
        sessionGrants.clear()
        revokeTargetGrants()
        capabilities.forEach { setCapabilityEnabled(it, false) }
        revokeTrees()
    }

    // -- Capability switches (platform-side, e.g. MediaStore Downloads) ----

    /** True when the user enabled a platform capability (e.g. Downloads). */
    fun isCapabilityEnabled(capability: String): Boolean =
        prefs.getBoolean(capabilityKey(capability), false)

    fun setCapabilityEnabled(capability: String, enabled: Boolean) {
        prefs.edit().putBoolean(capabilityKey(capability), enabled).apply()
    }

    // -- Tool policies ------------------------------------------------------

    fun getPolicy(toolName: String): ToolPolicy {
        val raw = prefs.getString(policyKey(toolName), null) ?: run {
            return if (sessionGrants.contains(toolName)) ToolPolicy(Grant.ALLOW_SESSION)
            else ToolPolicy(Grant.ASK)
        }
        return runCatching {
            val obj = JSONObject(raw)
            // Old builds persisted an unused "scopes" array; it is ignored
            // (and dropped on the next write) instead of being trusted.
            ToolPolicy(grant = Grant.valueOf(obj.getString("grant")))
        }.getOrDefault(ToolPolicy(Grant.ASK))
    }

    /** Persists a user-made grant decision for one tool. */
    fun setPolicy(toolName: String, policy: ToolPolicy) {
        when (policy.grant) {
            Grant.ALLOW_SESSION -> {
                sessionGrants.add(toolName)
                prefs.edit().remove(policyKey(toolName)).apply()
            }
            Grant.ASK -> {
                sessionGrants.remove(toolName)
                prefs.edit().remove(policyKey(toolName)).apply()
            }
            else -> {
                sessionGrants.remove(toolName)
                val obj = JSONObject().put("grant", policy.grant.name)
                prefs.edit().putString(policyKey(toolName), obj.toString()).apply()
            }
        }
    }

    /** The ONLY gate between the agent loop and tool execution. */
    fun evaluate(
        toolName: String,
        riskLevel: RiskLevel,
        hasPlatformGrant: Boolean,
        target: String? = null,
    ): Decision {
        // Hard DENY always wins, even for Sensitive actions.
        if (getPolicy(toolName).grant == Grant.DENY) {
            return Decision.Deny("tool '$toolName' is denied by the user")
        }
        // A user-made grant for THIS target only (e.g. "always allow WhatsApp").
        if (target != null) {
            when (targetGrant(toolName, target)) {
                Grant.ALLOW_PERSISTENT -> return Decision.Allow(viaPersistentGrant = true)
                Grant.ALLOW_SESSION -> return Decision.Allow(viaPersistentGrant = false)
                else -> Unit
            }
        }
        // Sensitive actions can never be pre-granted — live confirmation only.
        if (riskLevel == RiskLevel.Sensitive) {
            return Decision.NeedsUser(
                "sensitive action '$toolName' always requires confirmation"
            )
        }
        return when (getPolicy(toolName).grant) {
            Grant.ALLOW_SESSION, Grant.ALLOW_PERSISTENT ->
                if (hasPlatformGrant) Decision.Allow(viaPersistentGrant = getPolicy(toolName).grant == Grant.ALLOW_PERSISTENT)
                else Decision.NeedsUser("no platform access granted yet for '$toolName'")
            Grant.ASK -> Decision.NeedsUser("tool '$toolName' requires confirmation before execution")
            Grant.DENY -> Decision.Deny("tool '$toolName' is denied by the user")
        }
    }

    // -- Target-scoped grants (device actions: per app / per site) ---------

    /**
     * Device actions (open_url / open_app / set_alarm) are Sensitive, but the
     * user may allow ONE target forever ("always allow WhatsApp"). The grant
     * key is (tool, target), so granting one app never unlocks another and
     * never unlocks anything outside that tool.
     *
     * Persistent target grants are an explicit user choice made in the
     * confirmation dialog — the model cannot create one, and evaluate() only
     * consults them when the caller supplies a target it parsed itself from
     * validated arguments.
     */
    fun targetGrant(toolName: String, target: String): Grant? {
        val key = targetKey(toolName, target)
        if (sessionTargetGrants.contains(key)) return Grant.ALLOW_SESSION
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { Grant.valueOf(raw) }.getOrNull()
    }

    fun setTargetGrant(toolName: String, target: String, grant: Grant) {
        val key = targetKey(toolName, target)
        when (grant) {
            Grant.ALLOW_SESSION -> {
                sessionTargetGrants.add(key)
                prefs.edit().remove(key).apply()
            }
            Grant.ALLOW_PERSISTENT -> {
                sessionTargetGrants.remove(key)
                prefs.edit().putString(key, grant.name).apply()
            }
            else -> {
                sessionTargetGrants.remove(key)
                prefs.edit().remove(key).apply()
            }
        }
    }

    /** All persistent target grants as (tool, target) pairs. */
    fun listTargetGrants(): List<Pair<String, String>> =
        prefs.all.keys.filter { it.startsWith(KEY_TARGET_PREFIX) }.mapNotNull { key ->
            val rest = key.removePrefix(KEY_TARGET_PREFIX)
            val sep = rest.indexOf(KEY_TARGET_SEP)
            if (sep <= 0) null else rest.substring(0, sep) to rest.substring(sep + 1)
        }.sortedBy { it.first }

    /** Revokes exactly one (tool, target) grant. */
    fun revokeTargetGrant(toolName: String, target: String) {
        val key = targetKey(toolName, target)
        sessionTargetGrants.remove(key)
        prefs.edit().remove(key).apply()
    }

    fun revokeTargetGrants() {
        sessionTargetGrants.clear()
        val keys = prefs.all.keys.filter { it.startsWith(KEY_TARGET_PREFIX) }
        prefs.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    private fun targetKey(toolName: String, target: String) =
        KEY_TARGET_PREFIX + toolName + KEY_TARGET_SEP + target

    private fun policyKey(toolName: String) = "policy_$toolName"
    private fun capabilityKey(capability: String) = "capability_$capability"

    companion object {
        private const val KEY_TREES = "saf_trees"
        private const val KEY_TARGET_PREFIX = "target_"
        private const val KEY_TARGET_SEP = "\u0000"

        /**
         * Single shared instance: in-memory state (tree list, session grants)
         * must be identical for the ToolHost and the Trust screen, otherwise
         * a revoke in Settings wouldn't affect the running host.
         */
        @Volatile
        private var shared: PermissionManager? = null

        fun get(context: Context): PermissionManager =
            shared ?: synchronized(this) {
                shared ?: PermissionManager(context.applicationContext).also {
                    it.restore(context.applicationContext)
                    shared = it
                }
            }
    }
}
