package app.agentdroid.plugin

import app.agentdroid.core.model.PluginManifest
import app.agentdroid.core.model.ToolApi

/** A plugin that passed signature, package and manifest validation. */
data class LoadedPlugin(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val signerDigests: Set<String>,
    val manifest: PluginManifest,
    val apkPath: String,
)

/** Package + manifest metadata shown before the user grants trust. */
data class PluginCandidate(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val signerDigests: Set<String>,
    val manifest: PluginManifest,
    val apkPath: String,
)

sealed interface PluginInspectResult {
    data class Inspected(val candidate: PluginCandidate) : PluginInspectResult
    data class Rejected(val packageName: String, val reason: String) : PluginInspectResult
}

sealed interface PluginLoadResult {
    data class Loaded(val plugin: LoadedPlugin) : PluginLoadResult
    data class Rejected(val packageName: String, val reason: String) : PluginLoadResult
}

/**
 * Validates an installed plugin APK before any of its code can run.
 *
 * [inspect] is the untrusted-candidate path used by the plugin settings UI.
 * [load] additionally requires a pinned signer and is the only path that can
 * produce a [LoadedPlugin] for execution. Neither method binds a service,
 * registers tools or prompts the user.
 */
class PluginLoader(
    private val source: PluginPackageSource,
    private val trustStore: PluginTrustStore,
    private val currentAgentVersion: String,
    private val manifestReader: (String) -> String = ApkManifestReader::read,
) {

    init {
        require(ToolApi.isValidVersion(currentAgentVersion)) {
            "currentAgentVersion is not semver: $currentAgentVersion"
        }
    }

    fun inspect(packageName: String): PluginInspectResult {
        val pkg = source.load(packageName)
            ?: return inspectReject(packageName, "package is not installed or readable")
        if (pkg.packageName != packageName) {
            return inspectReject(packageName, "package metadata mismatch")
        }
        if (pkg.debuggable) {
            return inspectReject(packageName, "debuggable plugins are not allowed")
        }
        val raw = try {
            manifestReader(pkg.apkPath)
        } catch (e: Exception) {
            return inspectReject(packageName, "cannot read manifest: ${e.message}")
        }
        val manifest = try {
            PluginManifestCodec.parse(raw)
        } catch (e: ManifestFormatException) {
            return inspectReject(packageName, "invalid manifest: ${e.message}")
        }
        if (manifest.plugin.id != pkg.packageName) {
            return inspectReject(
                packageName,
                "manifest id '${manifest.plugin.id}' does not match package name",
            )
        }
        val versionName = pkg.versionName
            ?: return inspectReject(packageName, "package has no versionName")
        if (manifest.plugin.version != versionName) {
            return inspectReject(
                packageName,
                "manifest version ${manifest.plugin.version} does not match package version $versionName",
            )
        }
        if (ToolApi.compareVersions(currentAgentVersion, manifest.plugin.minAgentVersion) < 0) {
            return inspectReject(
                packageName,
                "requires AgentDroid ${manifest.plugin.minAgentVersion} or newer",
            )
        }
        return PluginInspectResult.Inspected(
            PluginCandidate(
                packageName = pkg.packageName,
                versionName = versionName,
                versionCode = pkg.versionCode,
                signerDigests = pkg.signerDigests,
                manifest = manifest,
                apkPath = pkg.apkPath,
            ),
        )
    }

    fun load(packageName: String): PluginLoadResult {
        val candidate = when (val result = inspect(packageName)) {
            is PluginInspectResult.Rejected ->
                return loadReject(result.packageName, result.reason)
            is PluginInspectResult.Inspected -> result.candidate
        }
        if (!trustStore.isTrusted(candidate.signerDigests)) {
            return loadReject(packageName, "signing certificate is not trusted")
        }
        return PluginLoadResult.Loaded(
            LoadedPlugin(
                packageName = candidate.packageName,
                versionName = candidate.versionName,
                versionCode = candidate.versionCode,
                signerDigests = candidate.signerDigests,
                manifest = candidate.manifest,
                apkPath = candidate.apkPath,
            ),
        )
    }

    private fun inspectReject(packageName: String, reason: String) =
        PluginInspectResult.Rejected(packageName, reason)

    private fun loadReject(packageName: String, reason: String) =
        PluginLoadResult.Rejected(packageName, reason)
}
