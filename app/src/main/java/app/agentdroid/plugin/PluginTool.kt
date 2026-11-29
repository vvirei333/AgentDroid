package app.agentdroid.plugin

import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.TargetKind
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import app.agentdroid.core.model.ToolSpec

/** A validated plugin manifest entry, executed in the plugin process. */
class PluginTool(
    private val plugin: LoadedPlugin,
    private val spec: ToolSpec,
    private val client: PluginClient,
    /** Re-reads the current grant, package and manifest before every call. */
    private val revalidate: () -> LoadedPlugin?,
) : Tool {

    override val name: String get() = spec.name
    override val description: String get() = spec.description
    override val parametersJson: String get() = spec.parametersJson
    override val riskLevel: RiskLevel get() = spec.riskLevel
    override val apiVersion: Int get() = spec.apiVersion
    override val toolVersion: String get() = spec.version
    override val capabilities: Set<String> get() = spec.capabilities
    override val targetKind: TargetKind get() = spec.targetKind

    override fun spec(): ToolSpec = spec

    override suspend fun execute(argumentsJson: String): ToolResult {
        // The tool list can be older than the installed APK or the current
        // grant. Revalidate here so a disabled plugin, a changed signer or a
        // replaced manifest cannot run under a stale risk decision.
        val current = revalidate()
            ?: return ToolResult("plugin is no longer enabled or trusted", isError = true)
        val currentSpec = current.manifest.tools.firstOrNull { it.name == spec.name }
            ?: return ToolResult("plugin tool is no longer available", isError = true)
        if (currentSpec != spec) {
            return ToolResult("plugin tool changed; reopen or restart to reload it", isError = true)
        }
        return client.execute(current, spec.name, argumentsJson)
    }

    override fun toString(): String = "PluginTool(${plugin.packageName}/$name)"
}
