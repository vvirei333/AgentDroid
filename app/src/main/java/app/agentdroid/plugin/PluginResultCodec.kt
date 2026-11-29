package app.agentdroid.plugin

import app.agentdroid.core.model.ToolResult
import app.agentdroid.plugin.api.PluginProtocol
import org.json.JSONObject

/**
 * Parses the JSON envelope a plugin returns from [IPluginToolService.execute].
 *
 * The envelope is deliberately strict: a plugin that returns a bare JSON value
 * or a non-boolean error flag is rejected instead of being guessed at. Raw
 * plugin output is never included in an error message.
 */
object PluginResultCodec {

    private const val KEY_RESULT = "result"
    private const val KEY_ERROR = "is_error"

    fun decode(raw: String): ToolResult {
        if (raw.length > PluginProtocol.MAX_RESULT_CHARS) {
            return error("plugin result is too large")
        }
        val obj = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return error("plugin returned malformed JSON")
        }
        if (!obj.has(KEY_RESULT) || obj.isNull(KEY_RESULT)) {
            return error("plugin response has no result")
        }
        val result = obj.opt(KEY_RESULT) as? String
            ?: return error("plugin result must be a string")
        val isError = obj.opt(KEY_ERROR) as? Boolean
            ?: return error("plugin response has no boolean is_error")
        if (result.length > PluginProtocol.MAX_RESULT_CHARS) {
            return error("plugin result is too large")
        }
        return ToolResult(result, isError)
    }

    private fun error(message: String) = ToolResult(message, isError = true)
}
