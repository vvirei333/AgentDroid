package app.agentdroid.core.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Validation for phone numbers and settings pages used by the phone tools. */
object PhoneValidation {

    /**
     * Canonical dialable number: optional leading +, then 3..20 digits.
     * Spaces, dashes, dots and parentheses are accepted on input and removed.
     */
    fun normalizeNumber(raw: String, maxDigits: Int = 20): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 40) return null
        if (!Regex("^[+0-9() .-]+$").matches(trimmed)) return null
        val plus = trimmed.startsWith("+")
        if (trimmed.count { it == '+' } > 1 || (trimmed.contains('+') && !plus)) return null
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length !in 3..maxDigits) return null
        return if (plus) "+$digits" else digits
    }

    fun normalizeSmsText(raw: String): String? {
        val text = raw.replace("\u0000", "").trim()
        return text.takeIf { it.isNotEmpty() && it.length <= 1000 }
    }
}

object SettingsValidation {

    private val pages = setOf(
        "settings", "wifi", "bluetooth", "mobile_data", "battery",
        "display", "sound", "notifications", "apps", "accessibility",
    )

    fun normalizePage(raw: String): String? =
        raw.trim().lowercase().takeIf { it in pages }

    fun intent(page: String, context: Context): Intent = when (page) {
        "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
        "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        "mobile_data" -> Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
        "battery" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
        "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        "apps" -> Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )
        "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        else -> Intent(Settings.ACTION_SETTINGS)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Opens the dialer with a number prefilled; the user still presses Call. */
class OpenDialerTool(private val context: Context) : Tool {

    override val name = "open_dialer"

    override val description =
        "Open the phone dialer with a number prefilled. Use this when the user " +
            "asks to call or dial someone. This never places the call: the user " +
            "must press the Call button. Never invent a number; use one the user " +
            "gave you."

    override val parametersJson =
        """{"type":"object","properties":{"phone_number":{"type":"string","description":"Number to prefill, digits with optional leading +"}},"required":["phone_number"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val raw = runCatching { JSONObject(argumentsJson).optString("phone_number") }.getOrDefault("")
        val number = PhoneValidation.normalizeNumber(raw)
            ?: return@withContext ToolResult(
                """{"error":"phone_number must contain 3-20 digits, with an optional leading +"}""",
                isError = true,
            )
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) {
            return@withContext ToolResult(
                """{"error":"no dialer app is installed"}""",
                isError = true,
            )
        }
        try {
            context.startActivity(intent)
            AppLog.i("OpenDialerTool", "opened dialer")
            ToolResult(
                JSONObject()
                    .put("dialer_opened", true)
                    .put("phone_number", number)
                    .put("note", "The user must press the Call button; no call was placed.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("OpenDialerTool", "failed to open dialer", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open the dialer")}}""", isError = true)
        }
    }
}

/** Opens the SMS composer prefilled; the user picks the SIM and presses Send. */
class ComposeSmsTool(private val context: Context) : Tool {

    override val name = "compose_sms"

    override val description =
        "Open the SMS app with a recipient and message prefilled. Use this when " +
            "the user asks to text or message someone. This never sends the SMS: " +
            "the user must choose the SIM and press Send. Use a number the user " +
            "gave you; this tool cannot read contacts."

    override val parametersJson =
        """{"type":"object","properties":{"phone_number":{"type":"string","description":"Recipient number"},"text":{"type":"string","description":"Message body, at most 1000 characters"}},"required":["phone_number","text"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrElse {
            return@withContext ToolResult("""{"error":"invalid arguments"}""", isError = true)
        }
        val number = PhoneValidation.normalizeNumber(args.optString("phone_number"))
            ?: return@withContext ToolResult(
                """{"error":"phone_number must contain 3-20 digits, with an optional leading +"}""",
                isError = true,
            )
        val text = PhoneValidation.normalizeSmsText(args.optString("text"))
            ?: return@withContext ToolResult(
                """{"error":"text is empty or longer than 1000 characters"}""",
                isError = true,
            )
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) {
            return@withContext ToolResult(
                """{"error":"no SMS app is installed"}""",
                isError = true,
            )
        }
        try {
            context.startActivity(intent)
            AppLog.i("ComposeSmsTool", "opened SMS composer")
            ToolResult(
                JSONObject()
                    .put("sms_composer_opened", true)
                    .put("phone_number", number)
                    .put("note", "The user must choose the SIM and press Send; no SMS was sent.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("ComposeSmsTool", "failed to open SMS composer", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open the SMS app")}}""", isError = true)
        }
    }
}

/** Sets a countdown timer through the system clock app. */
class SetTimerTool(private val context: Context) : Tool {

    override val name = "set_timer"

    override val description =
        "Set a countdown timer. Use this when the user says 'set a timer for 10 " +
            "minutes' or 'remind me in 5 minutes' (not for a clock time; use " +
            "set_alarm for that). Pass seconds (60-86400). The system clock app " +
            "creates the timer; if it refuses, this tool opens it prefilled so " +
            "the user can press Start."

    override val parametersJson =
        """{"type":"object","properties":{"seconds":{"type":"integer","minimum":60,"maximum":86400,"description":"Timer length in seconds"},"label":{"type":"string","description":"Optional timer label"}},"required":["seconds"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrElse {
            return@withContext ToolResult("""{"error":"invalid arguments"}""", isError = true)
        }
        val seconds = args.optInt("seconds", -1)
        if (seconds !in 60..86400) {
            return@withContext ToolResult(
                """{"error":"seconds must be between 60 and 86400"}""",
                isError = true,
            )
        }
        val label = args.optString("label")
            .replace(Regex("[\\u0000-\\u001f\\u007f]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(100)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (label.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        if (intent.resolveActivity(context.packageManager) == null) {
            return@withContext ToolResult(
                """{"error":"no clock app is installed"}""",
                isError = true,
            )
        }
        try {
            context.startActivity(intent)
            AppLog.i("SetTimerTool", "timer set for $seconds seconds")
            ToolResult(
                JSONObject()
                    .put("timer_set", true)
                    .put("seconds", seconds)
                    .put("note", "The clock app created the timer.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.w("SetTimerTool", "silent timer refused, opening clock app: ${e.message}")
            openTimerForManualConfirm(intent, seconds)
        }
    }

    private fun openTimerForManualConfirm(base: Intent, seconds: Int): ToolResult {
        val fallback = Intent(base).putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        return try {
            context.startActivity(fallback)
            val pretty = if (seconds % 60 == 0) "${seconds / 60} min" else "$seconds s"
            ToolResult(
                JSONObject()
                    .put("timer_opened", true)
                    .put("seconds", seconds)
                    .put("note", "The clock app opened with a $pretty timer; the user must press Start.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("SetTimerTool", "failed to open timer", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open the clock app")}}""", isError = true)
        }
    }
}

/** Opens a whitelisted system settings page; the user changes the setting. */
class OpenSettingsTool(private val context: Context) : Tool {

    override val name = "open_settings"

    override val description =
        "Open a system settings page for the user. Allowed pages: settings, " +
            "wifi, bluetooth, mobile_data, battery, display, sound, notifications, " +
            "apps (this app's info) and accessibility. Use this to guide the user " +
            "to a switch; this tool never flips it."

    override val parametersJson =
        """{"type":"object","properties":{"page":{"type":"string","enum":["settings","wifi","bluetooth","mobile_data","battery","display","sound","notifications","apps","accessibility"]}},"required":["page"]}"""

    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val raw = runCatching { JSONObject(argumentsJson).optString("page") }.getOrDefault("")
        val page = SettingsValidation.normalizePage(raw)
            ?: return@withContext ToolResult(
                """{"error":"unknown settings page"}""",
                isError = true,
            )
        val intent = SettingsValidation.intent(page, context)
        try {
            context.startActivity(intent)
            AppLog.i("OpenSettingsTool", "opened settings page $page")
            ToolResult(
                JSONObject()
                    .put("settings_opened", true)
                    .put("page", page)
                    .put("note", "The user must change the setting; nothing was changed automatically.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("OpenSettingsTool", "failed to open settings", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open settings")}}""", isError = true)
        }
    }
}