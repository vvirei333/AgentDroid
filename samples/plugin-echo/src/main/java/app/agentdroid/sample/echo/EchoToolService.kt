package app.agentdroid.sample.echo

import android.app.Service
import android.content.Intent
import android.os.IBinder
import app.agentdroid.plugin.api.IPluginToolService
import org.json.JSONObject

/**
 * Minimal v1 plugin: one read-only tool that echoes a string. The sample shows
 * the exact response envelope and argument handling expected by the host.
 */
class EchoToolService : Service() {

    private val binder = object : IPluginToolService.Stub() {
        override fun execute(callId: String, toolName: String, argumentsJson: String): String {
            if (toolName != TOOL_NAME) return failure("unknown tool")
            val text = try {
                JSONObject(argumentsJson).optString("text")
            } catch (e: Exception) {
                return failure("arguments must be a JSON object")
            }
            if (text.isBlank()) return failure("text is required")
            val payload = JSONObject()
                .put("echo", text)
                .put("length", text.length)
                .put("call_id", callId)
            return JSONObject()
                .put("result", payload.toString())
                .put("is_error", false)
                .toString()
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun failure(message: String): String = JSONObject()
        .put("result", message)
        .put("is_error", true)
        .toString()

    private companion object {
        const val TOOL_NAME = "echo_say"
    }
}
