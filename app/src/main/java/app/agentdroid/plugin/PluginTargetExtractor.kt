package app.agentdroid.plugin

import android.net.Uri
import app.agentdroid.core.model.TargetKind
import app.agentdroid.core.tools.DeviceActionValidation
import org.json.JSONObject

/**
 * Host-side target derivation for plugin calls.
 *
 * A plugin declares a [TargetKind] and the host reads the argument from the
 * fixed key for that kind. Plugin code never chooses its own grant target, so a
 * malicious manifest cannot turn "open a page" into a grant for every host.
 */
object PluginTargetExtractor {

    /** Argument key the host reads for each kind (see PLUGIN_API.md). */
    const val URL_ARG = "url"
    const val PACKAGE_ARG = "package"
    const val PATH_ARG = "path"
    const val SCREEN_LABEL_ARG = "text"

    fun target(kind: TargetKind, argumentsJson: String): String? {
        val obj = parse(argumentsJson) ?: return null
        return when (kind) {
            TargetKind.NONE, TargetKind.CUSTOM -> null
            TargetKind.URL_HOST -> DeviceActionValidation.normalizeUrl(obj.optString(URL_ARG))
                ?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                ?.takeIf { it.isNotBlank() }
            TargetKind.PACKAGE -> DeviceActionValidation.normalizePackage(obj.optString(PACKAGE_ARG))
            TargetKind.ALARM -> "alarm"
            TargetKind.SCREEN_LABEL -> label(obj.optString(SCREEN_LABEL_ARG))
            TargetKind.PATH -> label(obj.optString(PATH_ARG))
            TargetKind.CLIPBOARD -> "clipboard"
        }
    }

    fun detail(kind: TargetKind, argumentsJson: String): String? {
        val obj = parse(argumentsJson) ?: return null
        return when (kind) {
            TargetKind.NONE, TargetKind.CUSTOM -> null
            TargetKind.URL_HOST -> DeviceActionValidation.normalizeUrl(obj.optString(URL_ARG))
            TargetKind.PACKAGE -> DeviceActionValidation.normalizePackage(obj.optString(PACKAGE_ARG))
            TargetKind.ALARM -> "alarm"
            TargetKind.SCREEN_LABEL -> label(obj.optString(SCREEN_LABEL_ARG))
            TargetKind.PATH -> label(obj.optString(PATH_ARG))
            TargetKind.CLIPBOARD -> label(obj.optString("text"))?.take(80) ?: "clipboard"
        }
    }

    private fun parse(argumentsJson: String): JSONObject? =
        runCatching { JSONObject(argumentsJson) }.getOrNull()

    private fun label(raw: String): String? =
        raw.replace(Regex("\\s+"), " ").trim().take(120).takeIf { it.isNotEmpty() }
}
