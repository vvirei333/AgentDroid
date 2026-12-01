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
            "search_web" -> WebQueryValidation.normalizeQuery(obj.optString("query"))
            "open_maps" -> WebQueryValidation.normalizeQuery(obj.optString("query"))
            "create_calendar_event" -> "calendar"
            "set_timer" -> "timer"
            "open_dialer" -> PhoneValidation.normalizeNumber(obj.optString("phone_number"))
            "compose_sms" -> PhoneValidation.normalizeNumber(obj.optString("phone_number"))
            "open_settings" -> SettingsValidation.normalizePage(obj.optString("page"))
            // Screen actions: the grant is tied to THE label/field the user
            // approved, never to the whole screen.
            "screen_tap" -> labelTarget(obj.optString("text"))
            "screen_type" -> labelTarget(obj.optString("field"))
            "screen_scroll" -> scrollTarget(obj.optString("direction"))
            // Deleting is scoped to one file name, never to a whole directory.
            "fs_delete" -> labelTarget(obj.optString("path").ifBlank { obj.optString("name") })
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
            "search_web" -> WebQueryValidation.normalizeQuery(obj.optString("query"))
            "open_maps" -> WebQueryValidation.normalizeQuery(obj.optString("query"))
            "web_fetch" -> DeviceActionValidation.normalizeUrl(obj.optString("url"))
            "create_calendar_event" -> {
                val title = CalendarValidation.normalizeTitle(obj.optString("title"))
                val start = obj.optString("start").trim().take(19)
                if (title == null) null else "$title · $start"
            }
            "share_text" -> obj.optString("text").trim()
                .replace(Regex("\\s+"), " ").take(80).takeIf { it.isNotEmpty() }
            "set_timer" -> {
                val seconds = obj.optInt("seconds", -1)
                if (seconds in 60..86400) {
                    val pretty = if (seconds % 60 == 0) "${seconds / 60} min" else "$seconds s"
                    val label = obj.optString("label").trim().take(60)
                    if (label.isEmpty()) "timer · $pretty" else "timer · $pretty · $label"
                } else null
            }
            "open_dialer" -> PhoneValidation.normalizeNumber(obj.optString("phone_number"))
            "compose_sms" -> {
                val number = PhoneValidation.normalizeNumber(obj.optString("phone_number"))
                val preview = obj.optString("text").trim()
                    .replace(Regex("\\s+"), " ").take(80)
                if (number == null) null else "$number · $preview"
            }
            "open_settings" -> SettingsValidation.normalizePage(obj.optString("page"))
            "screen_tap" -> labelTarget(obj.optString("text"))
            "screen_type" -> labelTarget(obj.optString("field")) ?: "any editable field"
            "screen_scroll" -> scrollTarget(obj.optString("direction"))
            "fs_delete" -> labelTarget(obj.optString("path").ifBlank { obj.optString("name") })
            "fs_rename" -> {
                val from = labelTarget(obj.optString("path").ifBlank { obj.optString("name") })
                val to = labelTarget(obj.optString("to"))
                if (from == null) null else if (to == null) from else "$from → $to"
            }
            "fs_mkdir" -> labelTarget(obj.optString("path").ifBlank { obj.optString("name") })
            "fs_copy", "fs_move" -> pairDetail(obj)
            "clipboard_write" -> labelTarget(obj.optString("text"))?.take(80)
            else -> null
        }
    }

    /** "from → to" for copy/move prompts. */
    private fun pairDetail(obj: JSONObject): String? {
        val from = labelTarget(obj.optString("path").ifBlank { obj.optString("name") })
        val to = labelTarget(obj.optString("to"))
        return when {
            from == null -> null
            to == null -> from
            else -> "$from → $to"
        }
    }

    /** A screen label as a grant target: trimmed, collapsed, bounded. */
    private fun labelTarget(raw: String): String? =
        raw.replace(Regex("\\s+"), " ").trim()
            .take(60)
            .takeIf { it.isNotEmpty() }

    private fun scrollTarget(raw: String): String {
        val dir = raw.trim().lowercase()
        return if (dir == "up") "scroll up" else "scroll down"
    }
}
