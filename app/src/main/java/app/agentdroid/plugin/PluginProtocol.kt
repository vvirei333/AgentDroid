package app.agentdroid.plugin

/** Wire-level names shared by the host and plugin APKs. */
object PluginProtocol {
    /** Service intent action a v1 plugin must declare. */
    const val ACTION_BIND = "app.agentdroid.plugin.BIND_TOOL_SERVICE"

    /** Manifest asset read by [ApkManifestReader]. */
    const val MANIFEST_ASSET = "assets/agentdroid-plugin.json"
}
