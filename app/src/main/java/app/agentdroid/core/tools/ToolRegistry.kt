package app.agentdroid.core.tools

import android.os.Build
import app.agentdroid.core.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A tool the model may call. Execution happens on the Kotlin side (ToolHost);
 * the Rust runtime only sees the descriptor and relays the result.
 *
 * M2 policy: every tool executes immediately (mock stage). Real tools arrive
 * in M3 behind the Permission Manager — the interception point is the
 * ToolRequested event handling in FfiChatClient.
 */
interface Tool {
    val name: String
    val description: String
    /** JSON Schema object describing parameters. */
    val parametersJson: String

    /** Executes the tool. Must return JSON (or an error message). */
    suspend fun execute(argumentsJson: String): ToolResult
}

data class ToolResult(val json: String, val isError: Boolean)

/** Validates and stores the tool set exposed to the model. */
class ToolRegistry(tools: List<Tool>) {

    private val ordered: List<Tool>
    private val byName: Map<String, Tool>

    init {
        val seen = mutableSetOf<String>()
        for (t in tools) {
            require(t.name.isNotBlank()) { "tool name is empty" }
            require(seen.add(t.name)) { "duplicate tool name: ${t.name}" }
            // Schema must be a JSON object.
            val schema = JSONObject(t.parametersJson)
            require(schema.opt("type") == "object") { "tool '${t.name}': schema must be an object type" }
        }
        ordered = tools.toList()
        byName = tools.associateBy { it.name }
    }

    val size: Int get() = ordered.size

    fun all(): List<Tool> = ordered

    fun get(name: String): Tool? = byName[name]

    companion object {
        /** The M2 mock toolset: a single read-only device info tool. */
        fun defaultMock(): ToolRegistry = ToolRegistry(listOf(GetDeviceInfoTool()))
    }
}

/**
 * Mock tool for the M2 acceptance test: model calls get_device_info,
 * Kotlin answers, model composes a user-facing reply.
 */
class GetDeviceInfoTool : Tool {
    override val name = "get_device_info"
    override val description =
        "Returns information about the user's Android device: brand, model, " +
            "Android version, SDK level. Use it when the user asks about their device."
    override val parametersJson = """{"type":"object","properties":{}}"""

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
