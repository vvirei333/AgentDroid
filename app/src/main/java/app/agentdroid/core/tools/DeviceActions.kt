package app.agentdroid.core.tools

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Device actions: things the agent can do ON the phone, outside the app.
 *
 * Every tool here is [RiskLevel.Sensitive]: a live confirmation is required,
 * and the user may turn that confirmation into a persistent grant for THIS
 * target only ("always allow WhatsApp", "always allow example.com"). The grant
 * key is (tool, target) — see PermissionManager.targetGrant().
 *
 * Deliberate limits:
 * - open_url accepts http/https only (no file:, javascript:, intent:, tel:);
 * - open_app launches a launcher activity of an installed package — it never
 *   builds arbitrary intents from model text;
 * - set_alarm goes through AlarmClock.ACTION_SET_ALARM, so the system clock
 *   app creates the alarm (we never write provider rows ourselves).
 */
object DeviceActionValidation {

    /** Returns the canonical URL, or null when it is not a safe web link. */
    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return null
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return uri.toString()
    }

    /** Null when the alarm time is valid, else a model-readable error. */
    fun alarmTimeError(hour: Int, minute: Int): String? = when {
        hour !in 0..23 -> "hour must be 0..23, got $hour"
        minute !in 0..59 -> "minute must be 0..59, got $minute"
        else -> null
    }

    /** Android package names: dot-separated identifiers. */
    fun normalizePackage(raw: String): String? {
        val pkg = raw.trim()
        if (pkg.isEmpty() || pkg.length > 200) return null
        if (!Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$").matches(pkg)) return null
        return pkg
    }
}

/** Opens a web page in the user default browser. */
class OpenUrlTool(private val context: Context) : Tool {

    override val name = "open_url"

    override val description =
        "Open a web page in the user default browser. Use when the user asks to " +
            "open, show, visit or search something in a browser (for example " +
            "open youtube.com). Only absolute http:// or https:// URLs are accepted. " +
            "This tool does not fetch the page; it hands the link to the browser."

    override val parametersJson ="""{"type":"object","properties":{"url":{"type":"string","description":"Absolute http(s) URL"}},"required":["url"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val raw = runCatching { JSONObject(argumentsJson).optString("url") }.getOrDefault("")
        val url = DeviceActionValidation.normalizeUrl(raw)
            ?: return@withContext ToolResult(
                """{"error":"invalid url: only absolute http(s) links are allowed"}""",
                isError = true,
            )
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            AppLog.i("OpenUrlTool", "opened ${Uri.parse(url).host}")
            ToolResult("""{"opened":true,"url":${JSONObject.quote(url)}}""", isError = false)
        } catch (e: ActivityNotFoundException) {
            ToolResult("""{"error":"no browser installed to open this link"}""", isError = true)
        } catch (e: Exception) {
            AppLog.e("OpenUrlTool", "failed to open link", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "failed to open link")}}""", isError = true)
        }
    }
}

/** Launches an installed app by package name (label accepted as a hint). */
class OpenAppTool(private val context: Context) : Tool {

    override val name = "open_app"

    override val description =
        "Launch an installed app on the phone. Use list_apps first to find the " +
            "package name when the user names an app. Only launcher apps can be " +
            "started; this tool cannot send intents to system components."

    override val parametersJson ="""{"type":"object","properties":{"package":{"type":"string","description":"Android package name, e.g. com.whatsapp"},"label":{"type":"string","description":"Optional human label, for the confirmation prompt only"}},"required":["package"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val obj = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error":"arguments must be a JSON object"}""", isError = true)
        val pkg = DeviceActionValidation.normalizePackage(obj.optString("package"))
            ?: return@withContext ToolResult(
                """{"error":"invalid package name"}""",
                isError = true,
            )
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return@withContext ToolResult(
                """{"error":${JSONObject.quote("app '$pkg' is not installed or has no launcher activity")}}""",
                isError = true,
            )
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            AppLog.i("OpenAppTool", "launched $pkg")
            ToolResult("""{"opened":true,"package":${JSONObject.quote(pkg)}}""", isError = false)
        } catch (e: ActivityNotFoundException) {
            ToolResult("""{"error":"app failed to start"}""", isError = true)
        } catch (e: Exception) {
            AppLog.e("OpenAppTool", "failed to launch $pkg", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "failed to launch app")}}""", isError = true)
        }
    }
}

/** Creates an alarm through the system clock app. */
class SetAlarmTool(private val context: Context) : Tool {

    override val name = "set_alarm"

    override val description =
        "Create an alarm on the phone. Use when the user asks to be woken up or " +
            "reminded at a clock time (for example 7:45). hour is 0-23, " +
            "minute is 0-59 (24-hour input, converted to the device 12/24h setting by " +
            "the clock app). The system clock app creates the alarm; this app does not " +
            "read or modify existing alarms."

    override val parametersJson ="""{"type":"object","properties":{"hour":{"type":"integer","description":"Hour 0-23"},"minute":{"type":"integer","description":"Minute 0-59"},"label":{"type":"string","description":"Optional alarm message"}},"required":["hour","minute"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val obj = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error":"arguments must be a JSON object"}""", isError = true)
        val hour = obj.optInt("hour", -1)
        val minute = obj.optInt("minute", -1)
        DeviceActionValidation.alarmTimeError(hour, minute)?.let {
            return@withContext ToolResult("""{"error":${JSONObject.quote(it)}}""", isError = true)
        }
        val label = obj.optString("label").take(120)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (label.isNotBlank()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        if (intent.resolveActivity(context.packageManager) == null) {
            return@withContext ToolResult(
                """{"error":"no alarm clock app available on this device"}""",
                isError = true,
            )
        }
        try {
            context.startActivity(intent)
            val time = "%02d:%02d".format(hour, minute)
            AppLog.i("SetAlarmTool", "alarm set for $time")
            ToolResult("""{"alarm_set":true,"time":${JSONObject.quote(time)}}""", isError = false)
        } catch (e: SecurityException) {
            // Some clock apps (e.g. Google Clock) require the SET_ALARM normal
            // permission or refuse silent creation. Fall back to opening the
            // clock app with the alarm prefilled, so the user confirms there.
            AppLog.w("SetAlarmTool", "silent set refused, opening clock app: ${e.message}")
            openClockAppForManualConfirm(intent, hour, minute)
        } catch (e: Exception) {
            AppLog.e("SetAlarmTool", "failed to set alarm", e)
            openClockAppForManualConfirm(intent, hour, minute)
        }
    }

    private fun openClockAppForManualConfirm(base: Intent, hour: Int, minute: Int): ToolResult {
        val time = "%02d:%02d".format(hour, minute)
        return try {
            val manual = Intent(base).putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            context.startActivity(manual)
            ToolResult(
                """{"alarm_set":false,"clock_app_opened":true,"time":${JSONObject.quote(time)},""" +
                    """"note":"The clock app was opened with $time prefilled; the user must confirm there."}""",
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("SetAlarmTool", "clock app refused the request", e)
            ToolResult(
                """{"error":${JSONObject.quote("could not open the clock app: ${e.message ?: "unknown error"}")}}""",
                isError = true,
            )
        }
    }
}

/** Lists launchable apps so the model can resolve a name to a package. */
class ListAppsTool(private val context: Context) : Tool {

    override val name = "list_apps"

    override val description =
        "List installed apps that have a launcher icon: label and package name. " +
            "Use it to find the package for open_app. Read-only; no app is started."

    override val parametersJson ="""{"type":"object","properties":{}}"""

    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        try {
            val pm = context.packageManager
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(main, 0)
                .asSequence()
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .filter { (pkg, _) -> pkg != context.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
                .take(150)
                .toList()
            val json = apps.joinToString(",") { (pkg, label) ->
                """{"package":${JSONObject.quote(pkg)},"label":${JSONObject.quote(label)}}"""
            }
            ToolResult("""{"apps":[$json],"count":${apps.size}}""", isError = false)
        } catch (e: Exception) {
            AppLog.e("ListAppsTool", "failed to list apps", e)
            ToolResult("""{"error":"failed to list apps"}""", isError = true)
        }
    }
}

/** Puts text on the system clipboard (user confirms every write). */
class ClipboardWriteTool(private val context: Context) : Tool {

    override val name = "clipboard_write"

    override val description =
        "Copy short text to the system clipboard so the user can paste it into " +
            "another app. Ask before copying anything private; the user sees the " +
            "text in the confirmation prompt. At most 4000 characters."

    override val parametersJson ="""{"type":"object","properties":{"text":{"type":"string","description":"Text to copy, at most 4000 characters"}},"required":["text"]}"""

    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val text = runCatching { JSONObject(argumentsJson).optString("text") }.getOrDefault("")
        when {
            text.isEmpty() -> ToolResult("""{"error":"text is empty"}""", isError = true)
            text.length > 4000 -> ToolResult("""{"error":"text is longer than 4000 characters"}""", isError = true)
            else -> try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AgentDroid", text))
                AppLog.i("ClipboardWriteTool", "copied ${text.length} chars")
                ToolResult("""{"copied":true,"chars":${text.length}}""", isError = false)
            } catch (e: Exception) {
                AppLog.e("ClipboardWriteTool", "failed to copy", e)
                ToolResult("""{"error":${JSONObject.quote(e.message ?: "clipboard write failed")}}""", isError = true)
            }
        }
    }
}

/** Reads the clipboard. Sensitive: it may hold passwords or messages. */
class ClipboardReadTool(private val context: Context) : Tool {

    override val name = "clipboard_read"

    override val description =
        "Read the current system clipboard text. Use only when the user asks what " +
            "they copied. Android only allows this while AgentDroid is in the " +
            "foreground; otherwise the tool returns an error. At most 4000 characters."

    override val parametersJson ="""{"type":"object","properties":{}}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (!cm.hasPrimaryClip()) return@withContext ToolResult("""{"text":"","empty":true}""", isError = false)
            val clip = cm.primaryClip ?: return@withContext ToolResult("""{"text":"","empty":true}""", isError = false)
            val raw = clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            val text = if (raw.length > 4000) raw.take(4000) else raw
            AppLog.i("ClipboardReadTool", "read ${text.length} chars")
            ToolResult(
                """{"text":${JSONObject.quote(text)},"truncated":${raw.length > 4000}}""",
                isError = false,
            )
        } catch (e: SecurityException) {
            ToolResult(
                """{"error":"the clipboard is only readable while AgentDroid is in the foreground"}""",
                isError = true,
            )
        } catch (e: Exception) {
            AppLog.e("ClipboardReadTool", "failed to read", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "clipboard read failed")}}""", isError = true)
        }
    }
}
