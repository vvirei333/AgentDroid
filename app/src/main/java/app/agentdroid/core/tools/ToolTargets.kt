package app.agentdroid.core.tools

import android.net.Uri
import org.json.JSONObject

/**
 * Resolves the per-call target used for scoped grants and for the
 * confirmation dialog text.
 *
 * A target is what the grant is tied to: the host for open_url, the package
 * for open_app, the fixed bucket "alarm" for set_alarm. Tools without a
 * target keep the plain tool-level policy.
 */
object ToolTargets {

    fun of(toolName: String, argumentsJson: String): String? {
        val obj = runCatching { JSONObject(argumentsJson) }.getOrNull() ?: return null
        return when (toolName) {
            "open_url" -> DeviceActionValidation.normalizeUrl(obj.optString("url"))
                ?.let { runCatching { Uri.parse(it).host }.getOrNull() }
            "open_app" -> DeviceActionValidation.normalizePackage(obj.optString("package"))
            "set_alarm" -> "alarm"
            else -> null
        }
    }

    /** Human-readable target for the confirmation prompt. */
    fun detail(toolName: String, argumentsJson: String): String? {
        val obj = runCatching { JSONObject(argumentsJson) }.getOrNull() ?: return null
        return when (toolName) {
            "open_url" -> DeviceActionValidation.normalizeUrl(obj.optString("url"))
            "open_app" -> {
                val pkg = DeviceActionValidation.normalizePackage(obj.optString("package"))
                val label = obj.optString("label").trim().take(80)
                when {
                    pkg == null -> null
                    label.isEmpty() -> pkg
                    else -> "$label ($pkg)"
                }
            }
            "set_alarm" -> {
                val hour = obj.optInt("hour", -1)
                val minute = obj.optInt("minute", -1)
                if (hour in 0..23 && minute in 0..59) "%02d:%02d".format(hour, minute) else null
            }
            else -> null
        }
    }
}
