package app.agentdroid.core.model

/**
 * Frozen public tool/plugin API, version 1.
 *
 * Rules for a compatible addition: never change an existing field meaning,
 * never remove a field, only add optional fields. A breaking change requires
 * a new [VERSION] and a manifest that opts into it.
 */
object ToolApi {
    /** Tool API implemented by this app build. */
    const val VERSION = 1

    /** Version of the plugin manifest envelope. */
    const val MANIFEST_VERSION = 1

    const val MAX_TOOLS_PER_PLUGIN = 64
    const val MAX_NAME_LENGTH = 64
    const val MAX_DESCRIPTION_LENGTH = 4096
    const val MAX_PARAMETERS_LENGTH = 32_768
    const val MAX_MANIFEST_LENGTH = 262_144
    const val MAX_PLUGIN_ID_LENGTH = 128
    const val MAX_CAPABILITIES = 8

    private val TOOL_NAME = Regex("^[a-z][a-z0-9_]{1,63}$")
    private val SEMVER = Regex("^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)$")
    private val PLUGIN_ID = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val TOOL_PREFIX = Regex("^[a-z][a-z0-9_]{0,15}_$")
    private val CAPABILITY = Regex("^[a-z][a-z0-9_]{0,63}$")

    /** Tool names are stable public identifiers: lower_snake_case, 2..64 chars. */
    fun isValidToolName(name: String): Boolean = TOOL_NAME.matches(name)

    fun isValidVersion(version: String): Boolean = SEMVER.matches(version)

    /** Reverse-DNS package-like plugin id, e.g. `com.example.weather`. */
    fun isValidPluginId(id: String): Boolean =
        id.length <= MAX_PLUGIN_ID_LENGTH && PLUGIN_ID.matches(id)

    /** Plugin tools must share a short lower_snake prefix ending in `_`. */
    fun isValidToolPrefix(prefix: String): Boolean = TOOL_PREFIX.matches(prefix)

    fun isValidCapability(id: String): Boolean = CAPABILITY.matches(id)

    fun isCompatible(apiVersion: Int): Boolean = apiVersion == VERSION

    /**
     * Compares two valid semver triples numerically; returns <0, 0 or >0.
     * Numeric segments are compared by length first, so huge values cannot
     * overflow an Int parser.
     */
    fun compareVersions(a: String, b: String): Int {
        require(isValidVersion(a)) { "invalid version '$a'" }
        require(isValidVersion(b)) { "invalid version '$b'" }
        val left = a.split('.')
        val right = b.split('.')
        for (i in 0..2) {
            val cmp = compareNumeric(left[i], right[i])
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun compareNumeric(a: String, b: String): Int {
        val x = a.trimStart('0').ifEmpty { "0" }
        val y = b.trimStart('0').ifEmpty { "0" }
        return if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
    }
}

/** What a tool needs from the platform before it may run. */
enum class TargetKind {
    /** No scoped target: the tool-level grant is used. */
    NONE,
    /** Web host, e.g. open_url. */
    URL_HOST,
    /** Android package name, e.g. open_app. */
    PACKAGE,
    /** Alarm time bucket. */
    ALARM,
    /** Accessibility label/field on screen. */
    SCREEN_LABEL,
    /** File or directory path inside the granted tree. */
    PATH,
    /** Clipboard contents. */
    CLIPBOARD,
    /** Plugin-defined target; the manifest still names the kind for UI copy. */
    CUSTOM,
}

/**
 * Immutable description of one tool, validated by [ToolApi] rules.
 *
 * The same shape is serialized into a plugin manifest; execution is not part of
 * the descriptor, so manifests can be reviewed without loading code.
 */
data class ToolSpec(
    val apiVersion: Int = ToolApi.VERSION,
    val name: String,
    val version: String = "1.0.0",
    val description: String,
    /** JSON Schema object describing parameters (serialized). */
    val parametersJson: String,
    val riskLevel: RiskLevel,
    val capabilities: Set<String> = emptySet(),
    val targetKind: TargetKind = TargetKind.NONE,
    val deprecated: Boolean = false,
) {
    /** Empty when valid; deterministic error messages otherwise. */
    fun validate(): List<String> = buildList {
        if (!ToolApi.isCompatible(apiVersion)) {
            add("unsupported tool api version $apiVersion (app supports ${ToolApi.VERSION})")
        }
        if (!ToolApi.isValidToolName(name)) {
            add("invalid tool name '$name': use lower_snake_case, 2..${ToolApi.MAX_NAME_LENGTH} chars")
        }
        if (!ToolApi.isValidVersion(version)) {
            add("invalid tool version '$version': expected MAJOR.MINOR.PATCH")
        }
        if (description.isBlank()) add("description is empty")
        if (description.length > ToolApi.MAX_DESCRIPTION_LENGTH) {
            add("description is longer than ${ToolApi.MAX_DESCRIPTION_LENGTH} chars")
        }
        if (parametersJson.length > ToolApi.MAX_PARAMETERS_LENGTH) {
            add("parameters schema is longer than ${ToolApi.MAX_PARAMETERS_LENGTH} chars")
        }
        if (capabilities.size > ToolApi.MAX_CAPABILITIES) {
            add("more than ${ToolApi.MAX_CAPABILITIES} capabilities")
        }
        capabilities.forEach { capability ->
            if (!ToolApi.isValidCapability(capability)) add("invalid capability '$capability'")
        }
    }
}

/** Plugin identity embedded in a manifest. */
data class PluginIdentity(
    val id: String,
    val version: String,
    val name: String,
    val description: String = "",
    val minAgentVersion: String = "0.1.9",
    /** Every tool name in this manifest must start with this prefix. */
    val toolPrefix: String,
)

/** Version 1 plugin manifest: metadata plus tool descriptors, no code. */
data class PluginManifest(
    val manifestVersion: Int = ToolApi.MANIFEST_VERSION,
    val apiVersion: Int = ToolApi.VERSION,
    val plugin: PluginIdentity,
    val tools: List<ToolSpec>,
) {
    fun validate(): List<String> = buildList {
        if (manifestVersion != ToolApi.MANIFEST_VERSION) {
            add("unsupported manifest_version $manifestVersion")
        }
        if (!ToolApi.isCompatible(apiVersion)) {
            add("unsupported api_version $apiVersion (app supports ${ToolApi.VERSION})")
        }
        if (!ToolApi.isValidPluginId(plugin.id)) add("invalid plugin id '${plugin.id}'")
        if (!ToolApi.isValidVersion(plugin.version)) {
            add("invalid plugin version '${plugin.version}'")
        }
        if (plugin.name.isBlank() || plugin.name.length > 80) {
            add("plugin name must be 1..80 chars")
        }
        if (plugin.description.length > 512) add("plugin description is longer than 512 chars")
        if (!ToolApi.isValidVersion(plugin.minAgentVersion)) {
            add("invalid min_agent_version '${plugin.minAgentVersion}'")
        }
        if (!ToolApi.isValidToolPrefix(plugin.toolPrefix)) {
            add("invalid tool_prefix '${plugin.toolPrefix}'")
        }
        if (tools.isEmpty()) add("manifest declares no tools")
        if (tools.size > ToolApi.MAX_TOOLS_PER_PLUGIN) {
            add("manifest declares more than ${ToolApi.MAX_TOOLS_PER_PLUGIN} tools")
        }
        val seen = mutableSetOf<String>()
        tools.forEach { tool ->
            tool.validate().forEach { add("tool '${tool.name}': $it") }
            if (!seen.add(tool.name)) add("duplicate tool name '${tool.name}'")
            if (!tool.name.startsWith(plugin.toolPrefix)) {
                add("tool '${tool.name}' does not start with prefix '${plugin.toolPrefix}'")
            }
        }
    }
}
