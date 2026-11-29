package app.agentdroid.plugin

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.agentdroid.BuildConfig
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.Tool
import app.agentdroid.plugin.api.PluginProtocol

/** Installed plugin + user grant state + validation result. */
data class InstalledPlugin(
    val packageName: String,
    val enabled: Boolean,
    val candidate: PluginCandidate?,
    val rejection: String?,
    /** The APK now has a signer different from the pinned set. */
    val signerChanged: Boolean = false,
)

/**
 * Discovery, trust persistence and tool construction for v1 plugins.
 *
 * No plugin process is started here. [tools] only builds [PluginTool]
 * descriptors for already-validated, user-enabled packages; binding happens
 * per call in [PluginClient].
 */
class PluginRuntime(private val context: Context) {

    private val appContext = context.applicationContext
    private val grants = PluginGrants(appContext)
    private val source = InstalledPluginPackageSource(appContext)
    private val client = PluginClient(appContext)

    fun installed(): List<InstalledPlugin> = discoverPackages().map { packageName ->
        val pinned = grants.signers(packageName)
        val enabled = pinned.isNotEmpty()
        when (val result = loader().inspect(packageName)) {
            is PluginInspectResult.Inspected -> {
                if (!hasBindableService(packageName)) {
                    InstalledPlugin(packageName, enabled, null, "no bindable tool service")
                } else {
                    val changed = enabled &&
                        !PluginTrustStore.of(pinned).isTrusted(result.candidate.signerDigests)
                    InstalledPlugin(
                        packageName = packageName,
                        enabled = enabled,
                        candidate = result.candidate,
                        rejection = if (changed) "signing certificate changed" else null,
                        signerChanged = changed,
                    )
                }
            }
            is PluginInspectResult.Rejected ->
                InstalledPlugin(packageName, enabled, null, result.reason)
        }
    }

    /** Pins the currently installed signer set and enables the plugin. */
    fun enable(packageName: String): Boolean {
        val candidate = when (val result = loader().inspect(packageName)) {
            is PluginInspectResult.Inspected -> result.candidate
            is PluginInspectResult.Rejected -> {
                AppLog.w("PluginRuntime", "cannot enable $packageName: ${result.reason}")
                return false
            }
        }
        if (!hasBindableService(packageName)) return false
        grants.enable(packageName, candidate.signerDigests)
        AppLog.i("PluginRuntime", "plugin enabled: $packageName")
        return true
    }

    fun disable(packageName: String) {
        grants.disable(packageName)
        AppLog.i("PluginRuntime", "plugin disabled: $packageName")
    }

    /** Tools from enabled plugins, revalidated against the pinned signer. */
    fun tools(): List<Tool> = buildList {
        grants.enabledPackages().forEach { packageName ->
            when (val result = loader().load(packageName)) {
                is PluginLoadResult.Loaded -> {
                    if (!hasBindableService(packageName)) {
                        AppLog.w("PluginRuntime", "enabled plugin has no service: $packageName")
                    } else {
                        result.plugin.manifest.tools.forEach { spec ->
                            add(PluginTool(result.plugin, spec, client) { currentPlugin(packageName) })
                        }
                    }
                }
                is PluginLoadResult.Rejected ->
                    AppLog.w("PluginRuntime", "plugin rejected: $packageName — ${result.reason}")
            }
        }
    }

    fun revokeAll() {
        grants.enabledPackages().forEach(grants::disable)
    }

    /** Current enabled + trusted package, or null after revoke/uninstall/update. */
    private fun currentPlugin(packageName: String): LoadedPlugin? {
        if (packageName !in grants.enabledPackages()) return null
        return when (val result = loader().load(packageName)) {
            is PluginLoadResult.Loaded -> result.plugin
            is PluginLoadResult.Rejected -> {
                AppLog.w("PluginRuntime", "plugin rejected at call time: $packageName — ${result.reason}")
                null
            }
        }
    }

    private fun loader() = PluginLoader(
        source = source,
        trustStore = PluginTrustStore.of(grants.allSigners()),
        currentAgentVersion = BuildConfig.VERSION_NAME,
    )

    private fun discoverPackages(): List<String> {
        @Suppress("DEPRECATION")
        val services = appContext.packageManager.queryIntentServices(
            Intent(PluginProtocol.ACTION_BIND),
            0,
        )
        return services.asSequence()
            .mapNotNull { it.serviceInfo?.packageName }
            .filter { it != appContext.packageName }
            .distinct()
            .sorted()
            .toList()
    }

    private fun hasBindableService(packageName: String): Boolean {
        @Suppress("DEPRECATION")
        val resolved = appContext.packageManager.resolveService(
            Intent(PluginProtocol.ACTION_BIND).setPackage(packageName),
            0,
        ) ?: return false
        return resolved.serviceInfo?.packageName == packageName
    }
}
