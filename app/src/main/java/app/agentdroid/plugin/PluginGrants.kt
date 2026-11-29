package app.agentdroid.plugin

import android.content.Context
import org.json.JSONArray

/**
 * User-granted plugin packages, each pinned to the signer set seen when the
 * user enabled it. A certificate change turns the grant into a hard rejection
 * until the user reviews and enables the plugin again.
 */
class PluginGrants(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("agentdroid_plugins", Context.MODE_PRIVATE)
    private val lock = Any()

    fun enabledPackages(): List<String> = synchronized(lock) {
        prefs.all.keys
            .filter { it.startsWith(KEY_PREFIX) && prefs.getString(it, null) != null }
            .map { it.removePrefix(KEY_PREFIX) }
            .sorted()
    }

    fun signers(packageName: String): Set<String> = synchronized(lock) { read(packageName) }

    fun allSigners(): Set<String> = synchronized(lock) {
        enabledPackages().flatMapTo(mutableSetOf()) { read(it) }
    }

    fun isEnabled(packageName: String): Boolean = signers(packageName).isNotEmpty()

    fun enable(packageName: String, signerDigests: Set<String>) {
        require(signerDigests.isNotEmpty()) { "refusing to pin an empty signer set" }
        val array = JSONArray()
        signerDigests.sorted().forEach { array.put(it) }
        synchronized(lock) {
            prefs.edit().putString(KEY_PREFIX + packageName, array.toString()).apply()
        }
    }

    fun disable(packageName: String) {
        synchronized(lock) {
            prefs.edit().remove(KEY_PREFIX + packageName).apply()
        }
    }

    private fun read(packageName: String): Set<String> {
        val raw = prefs.getString(KEY_PREFIX + packageName, null) ?: return emptySet()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private companion object {
        const val KEY_PREFIX = "grant_"
    }
}
