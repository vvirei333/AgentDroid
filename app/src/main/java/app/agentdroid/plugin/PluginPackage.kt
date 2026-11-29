package app.agentdroid.plugin

/** Installed APK metadata needed before its manifest is read. */
data class PluginPackage(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val apkPath: String,
    val signerDigests: Set<String>,
    val debuggable: Boolean = false,
)

/** Resolves an installed package; null means "not installed or not readable". */
interface PluginPackageSource {
    fun load(packageName: String): PluginPackage?
}
