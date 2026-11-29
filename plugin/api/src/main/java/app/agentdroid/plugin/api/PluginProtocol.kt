package app.agentdroid.plugin.api

/** Wire-level names shared by the host and plugin APKs. */
object PluginProtocol {
    /** Service intent action a v1 plugin must declare. */
    const val ACTION_BIND = "app.agentdroid.plugin.BIND_TOOL_SERVICE"

    /** Manifest asset read by the host before any plugin code runs. */
    const val MANIFEST_ASSET = "assets/agentdroid-plugin.json"

    /** Maximum raw characters accepted from a plugin result envelope. */
    const val MAX_RESULT_CHARS = 65_536

    /** Fixed argument key used by the sample and documented in PLUGIN_API.md. */
    const val MAX_ARGUMENTS_CHARS = 262_144
}
