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

sealed interface PluginLoadResult {
    data class Loaded(val plugin: LoadedPlugin) : PluginLoadResult
    data class Rejected(val packageName: String, val reason: String) : PluginLoadResult
}

/**
 * Validates an installed plugin APK before any of its code can run.
 *
 * The loader is deliberately side-effect free: it reads package metadata and
 * the manifest asset, checks trust and versions, and returns a descriptor. It
 * does not bind services, register tools or prompt the user.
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

    fun load(packageName: String): PluginLoadResult {
        val pkg = source.load(packageName)
            ?: return reject(packageName, "package is not installed or readable")
        if (pkg.packageName != packageName) {
            return reject(packageName, "package metadata mismatch")
        }
        if (pkg.debuggable) {
            return reject(packageName, "debuggable plugins are not allowed")
        }
        if (!trustStore.isTrusted(pkg.signerDigests)) {
            return reject(packageName, "signing certificate is not trusted")
        }
        val raw = try {
            manifestReader(pkg.apkPath)
        } catch (e: Exception) {
            return reject(packageName, "cannot read manifest: ${e.message}")
        }
        val manifest = try {
            PluginManifestCodec.parse(raw)
        } catch (e: ManifestFormatException) {
            return reject(packageName, "invalid manifest: ${e.message}")
        }
        if (manifest.plugin.id != pkg.packageName) {
            return reject(
                packageName,
                "manifest id '${manifest.plugin.id}' does not match package name",
            )
        }
        val versionName = pkg.versionName
            ?: return reject(packageName, "package has no versionName")
        if (manifest.plugin.version != versionName) {
            return reject(
                packageName,
                "manifest version ${manifest.plugin.version} does not match package version $versionName",
            )
        }
        if (ToolApi.compareVersions(currentAgentVersion, manifest.plugin.minAgentVersion) < 0) {
            return reject(
                packageName,
                "requires AgentDroid ${manifest.plugin.minAgentVersion} or newer",
            )
        }
        return PluginLoadResult.Loaded(
            LoadedPlugin(
                packageName = pkg.packageName,
                versionName = versionName,
                versionCode = pkg.versionCode,
                signerDigests = pkg.signerDigests,
                manifest = manifest,
                apkPath = pkg.apkPath,
            ),
        )
    }

    private fun reject(packageName: String, reason: String) =
        PluginLoadResult.Rejected(packageName, reason)
}
