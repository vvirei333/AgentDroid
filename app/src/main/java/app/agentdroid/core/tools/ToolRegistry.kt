package app.agentdroid.core.tools

import android.os.Build
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolApi
import app.agentdroid.core.model.ToolSpec
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Validates and stores the tool set exposed to the model. */
class ToolRegistry(tools: List<Tool>) {

    private val ordered: List<Tool>
    private val byName: Map<String, Tool>
    private val specList: List<ToolSpec>
    private val specs: Map<String, ToolSpec>

    init {
        val seen = mutableSetOf<String>()
        val validated = ArrayList<ToolSpec>(tools.size)
        for (t in tools) {
            val spec = t.spec()
            val errors = spec.validate()
            require(errors.isEmpty()) {
                "tool '${t.name}' violates tool API ${ToolApi.VERSION}: ${errors.joinToString("; ")}"
            }
            require(spec.name == t.name) { "tool name mismatch: '${t.name}' vs '${spec.name}'" }
            require(seen.add(spec.name)) { "duplicate tool name: ${spec.name}" }
            // Schema must be a JSON object.
            val schema = try {
                JSONObject(spec.parametersJson)
            } catch (e: Exception) {
                throw IllegalArgumentException("tool '${spec.name}': parameters is not valid JSON", e)
            }
            require(schema.opt("type") == "object") {
                "tool '${spec.name}': schema must be an object type"
            }
            validated += spec
        }
        ordered = tools.toList()
        byName = tools.associateBy { it.name }
        specList = validated.toList()
        specs = validated.associateBy { it.name }
    }

    val size: Int get() = ordered.size

    fun all(): List<Tool> = ordered

    fun get(name: String): Tool? = byName[name]

    /** Frozen descriptors in registration order. */
    fun specs(): List<ToolSpec> = specList

    fun spec(name: String): ToolSpec? = specs[name]
}

/**
 * Read-only device info tool (kept from M2 as the mock baseline).
 */
class GetDeviceInfoTool : Tool {
    override val name = "get_device_info"
    override val description =
        "Returns information about the user's Android device: brand, model, " +
            "Android version, SDK level. Use it when the user asks about their device."
    override val parametersJson = """{"type":"object","properties":{}}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult =
        withContext(Dispatchers.Default) {
            try {
                val json = JSONObject().apply {
                    put("brand", Build.BRAND)
                    put("model", Build.MODEL)
                    put("device", Build.DEVICE)
                    put("android_version", Build.VERSION.RELEASE)
                    put("sdk_int", Build.VERSION.SDK_INT)
                }
                AppLog.i("GetDeviceInfoTool", "executed")
                ToolResult(json.toString(), isError = false)
            } catch (e: Exception) {
                AppLog.e("GetDeviceInfoTool", "execution failed", e)
                ToolResult(e.message ?: "unknown error", isError = true)
            }
        }
}
