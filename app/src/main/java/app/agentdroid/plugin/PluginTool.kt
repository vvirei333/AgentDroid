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

    override suspend fun execute(argumentsJson: String): ToolResult =
        client.execute(plugin, spec.name, argumentsJson)

    override fun toString(): String = "PluginTool(${plugin.packageName}/$name)"
}
