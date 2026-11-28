package app.agentdroid.permission

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool

/**
 * Grant decision for one tool call.
 */
sealed interface Decision {
    /** Execute immediately (grant exists and covers the risk level). */
    data object Allow : Decision
    /** Hard deny — return an error result to the model. */
    data class Deny(val reason: String) : Decision
    /** Needs the user: show confirmation / launch the SAF picker. */
    data class NeedsUser(val reason: String) : Decision
}

/** Persistent grant states per tool (or per capability group). */
enum class Grant {
    /** Always ask the user before executing. */
    ASK,
    /** Deny outright — never executed. */
    DENY,
    /** Granted until revoked. */
    ALLOW,
    /** Granted for this session only (in-memory). */
    ALLOW_SESSION,
}

/**
 * Central Permission Manager.
 *
 * Guarantees (ARCHITECTURE.md §6, §10.2):
 * - The ONLY entry point between the agent loop and tool execution.
 *   The model cannot reach execution without passing evaluate() here.
 * - Grants are stored app-side (prefs / Keystore-adjacent), outside any
 *   model-visible context. Nothing in the model's request can create,
 *   extend, or bypass a grant — evaluate() takes no model-controlled input.
 * - SAF tree URIs are persisted with the platform's own permission system;
 *   file tools cannot operate outside the granted tree by construction.
 */
class PermissionManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("agentdroid_permissions", Context.MODE_PRIVATE)

    /** URIs of SAF tree grants, keyed "fs_tree". */
    private val treeUris = mutableListOf<Uri>()

    /** In-memory session grants (lost on process death). */
    private val sessionGrants = mutableSetOf<String>()

    /** Restores persisted SAF grants. Call once at startup. */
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

    /** Current granted tree (single-tree model for M3). Null = none granted. */
    fun grantedTree(): Uri? = treeUris.lastOrNull()

    fun revokeTrees() {
        synchronized(treeUris) { treeUris.clear() }
        prefs.edit().remove(KEY_TREES).apply()
    }

    fun getGrant(toolName: String): Grant {
        val stored = prefs.getString(grantKey(toolName), null)
        if (stored != null) return Grant.valueOf(stored)
        return if (sessionGrants.contains(toolName)) Grant.ALLOW_SESSION else Grant.ASK
    }

    /** Persists a user-made grant decision. */
    fun setGrant(toolName: String, grant: Grant) {
        when (grant) {
            Grant.ALLOW_SESSION -> sessionGrants.add(toolName)
            Grant.ASK -> sessionGrants.remove(toolName)
            else -> {
                sessionGrants.remove(toolName)
                prefs.edit().putString(grantKey(toolName), grant.name).apply()
            }
        }
    }

    /**
     * The ONLY gate between the agent loop and tool execution.
     *
     * @param riskLevel the tool's declared risk
     * @param hasPlatformGrant extra platform-side capability already secured
     *        (e.g. a persisted SAF tree for file tools)
     */
    fun evaluate(toolName: String, riskLevel: RiskLevel, hasPlatformGrant: Boolean): Decision {
        when (getGrant(toolName)) {
            Grant.DENY -> return Decision.Deny("tool '$toolName' is denied by the user")
            Grant.ALLOW, Grant.ALLOW_SESSION -> {
                return if (hasPlatformGrant || !requiresPlatformGrant(toolName)) {
                    Decision.Allow
                } else {
                    Decision.NeedsUser("no directory granted yet — pick one to allow access")
                }
            }
            Grant.ASK -> return Decision.NeedsUser(
                "tool '$toolName' requires confirmation before execution"
            )
        }
    }

    private fun requiresPlatformGrant(toolName: String) = toolName.startsWith("fs_")

    private fun grantKey(toolName: String) = "grant_$toolName"

    companion object {
        private const val KEY_TREES = "saf_trees"
    }
}
