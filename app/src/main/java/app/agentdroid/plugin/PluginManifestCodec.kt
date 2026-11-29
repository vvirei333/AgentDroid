package app.agentdroid.plugin

import app.agentdroid.core.model.PluginIdentity
import app.agentdroid.core.model.PluginManifest
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.TargetKind
import app.agentdroid.core.model.ToolApi
import app.agentdroid.core.model.ToolSpec
import org.json.JSONArray
import org.json.JSONObject

/** Raised for malformed or unsupported plugin manifests. */
class ManifestFormatException(message: String) : IllegalArgumentException(message)

/**
 * JSON codec for the version 1 plugin manifest.
 *
 * The manifest only describes tools; code and its trust (APK signature) are
 * separate. Parsing validates every field through [PluginManifest.validate]
 * so a malformed manifest can never reach the registry.
 */
object PluginManifestCodec {

    private const val MAX_SCHEMA_DEPTH = 16
    private const val MAX_JSON_DEPTH = 64

    fun parse(raw: String): PluginManifest {
        if (raw.length > ToolApi.MAX_MANIFEST_LENGTH) {
            throw ManifestFormatException("manifest is larger than ${ToolApi.MAX_MANIFEST_LENGTH} chars")
        }
        checkNesting(raw)
        val root = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw ManifestFormatException("manifest is not a JSON object: ${e.message}")
        }
        val manifestVersion = root.requiredInt("manifest_version")
        val apiVersion = root.requiredInt("api_version")
        val pluginObj = root.requiredObject("plugin")
        val identity = PluginIdentity(
            id = pluginObj.requiredString("id"),
            version = pluginObj.requiredString("version"),
            name = pluginObj.requiredString("name"),
            description = pluginObj.optString("description", ""),
            minAgentVersion = pluginObj.optString("min_agent_version", "0.1.9"),
            toolPrefix = pluginObj.requiredString("tool_prefix"),
        )
        val toolsArray = root.requiredArray("tools")
        if (toolsArray.length() > ToolApi.MAX_TOOLS_PER_PLUGIN) {
            throw ManifestFormatException("more than ${ToolApi.MAX_TOOLS_PER_PLUGIN} tools")
        }
        val tools = (0 until toolsArray.length()).map { i ->
            parseTool(toolsArray.requiredObject(i, "tools[$i]"))
        }
        return validate(PluginManifest(manifestVersion, apiVersion, identity, tools))
    }

    fun encode(manifest: PluginManifest): String {
        validate(manifest)
        val root = JSONObject()
            .put("manifest_version", manifest.manifestVersion)
            .put("api_version", manifest.apiVersion)
            .put(
                "plugin",
                JSONObject()
                    .put("id", manifest.plugin.id)
                    .put("version", manifest.plugin.version)
                    .put("name", manifest.plugin.name)
                    .put("description", manifest.plugin.description)
                    .put("min_agent_version", manifest.plugin.minAgentVersion)
                    .put("tool_prefix", manifest.plugin.toolPrefix),
            )
        val tools = JSONArray()
        manifest.tools.forEach { tool ->
            tools.put(
                JSONObject()
                    .put("name", tool.name)
                    .put("version", tool.version)
                    .put("description", tool.description)
                    .put("risk", riskName(tool.riskLevel))
                    .put("target", tool.targetKind.name.lowercase())
                    .put("capabilities", JSONArray(tool.capabilities.sorted()))
                    .put("deprecated", tool.deprecated)
                    .put("parameters", JSONObject(tool.parametersJson)),
            )
        }
        root.put("tools", tools)
        return root.toString()
    }

    private fun parseTool(obj: JSONObject): ToolSpec {
        val parameters = obj.requiredObject("parameters")
        if (parameters.toString().length > ToolApi.MAX_PARAMETERS_LENGTH) {
            throw ManifestFormatException(
                "tool '${obj.optString("name")}': parameters schema is too large",
            )
        }
        if (schemaDepth(parameters) > MAX_SCHEMA_DEPTH) {
            throw ManifestFormatException(
                "tool '${obj.optString("name")}': parameters schema is nested too deeply",
            )
        }
        val capabilities = obj.optJSONArray("capabilities")?.let { array ->
            (0 until array.length()).map { i ->
                val value = array.opt(i)
                value as? String
                    ?: throw ManifestFormatException("tool capabilities[$i] must be a string")
            }.toSet()
        } ?: emptySet()
        return ToolSpec(
            apiVersion = ToolApi.VERSION,
            name = obj.requiredString("name"),
            version = obj.requiredString("version"),
            description = obj.requiredString("description"),
            parametersJson = parameters.toString(),
            riskLevel = parseRisk(obj.requiredString("risk"), obj.optString("name")),
            capabilities = capabilities,
            targetKind = parseTarget(obj.optString("target", "none"), obj.optString("name")),
            deprecated = obj.optBoolean("deprecated", false),
        )
    }

    private fun parseRisk(raw: String, tool: String): RiskLevel = when (raw) {
        "read_only" -> RiskLevel.ReadOnly
        "mutating" -> RiskLevel.Mutating
        "sensitive" -> RiskLevel.Sensitive
        else -> throw ManifestFormatException("tool '$tool': unknown risk '$raw'")
    }

    private fun riskName(risk: RiskLevel): String = when (risk) {
        RiskLevel.ReadOnly -> "read_only"
        RiskLevel.Mutating -> "mutating"
        RiskLevel.Sensitive -> "sensitive"
    }

    private fun parseTarget(raw: String, tool: String): TargetKind = when (raw) {
        "none" -> TargetKind.NONE
        "url_host" -> TargetKind.URL_HOST
        "package" -> TargetKind.PACKAGE
        "alarm" -> TargetKind.ALARM
        "screen_label" -> TargetKind.SCREEN_LABEL
        "path" -> TargetKind.PATH
        "clipboard" -> TargetKind.CLIPBOARD
        "custom" -> TargetKind.CUSTOM
        else -> throw ManifestFormatException("tool '$tool': unknown target '$raw'")
    }

    private fun validate(manifest: PluginManifest): PluginManifest {
        val errors = manifest.validate()
        if (errors.isNotEmpty()) throw ManifestFormatException(errors.joinToString("; "))
        return manifest
    }

    private fun checkNesting(raw: String) {
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in raw) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > MAX_JSON_DEPTH) {
                        throw ManifestFormatException("manifest is nested too deeply")
                    }
                }
                '}', ']' -> depth--
            }
        }
    }

    private fun schemaDepth(value: Any?): Int = when (value) {
        is JSONObject -> 1 + (value.keys().asSequence().maxOfOrNull { schemaDepth(value.opt(it)) } ?: 0)
        is JSONArray -> 1 + ((0 until value.length()).maxOfOrNull { schemaDepth(value.opt(it)) } ?: 0)
        else -> 0
    }

    private fun JSONObject.requiredInt(key: String): Int {
        if (!has(key) || isNull(key)) throw ManifestFormatException("missing '$key'")
        val number = opt(key) as? Number
            ?: throw ManifestFormatException("'$key' must be an integer")
        val asLong = number.toLong()
        if (asLong < Int.MIN_VALUE || asLong > Int.MAX_VALUE || number.toDouble() != asLong.toDouble()) {
            throw ManifestFormatException("'$key' must be an integer")
        }
        return asLong.toInt()
    }

    private fun JSONObject.requiredString(key: String): String {
        if (!has(key) || isNull(key)) throw ManifestFormatException("missing '$key'")
        val value = optString(key)
        if (value.isBlank()) throw ManifestFormatException("'$key' is empty")
        return value
    }

    private fun JSONObject.requiredObject(key: String): JSONObject {
        if (!has(key) || isNull(key)) throw ManifestFormatException("missing '$key'")
        return optJSONObject(key) ?: throw ManifestFormatException("'$key' must be an object")
    }

    private fun JSONArray.requiredObject(index: Int, where: String): JSONObject =
        optJSONObject(index) ?: throw ManifestFormatException("$where must be an object")

    private fun JSONObject.requiredArray(key: String): JSONArray {
        if (!has(key) || isNull(key)) throw ManifestFormatException("missing '$key'")
        return optJSONArray(key) ?: throw ManifestFormatException("'$key' must be an array")
    }
}
