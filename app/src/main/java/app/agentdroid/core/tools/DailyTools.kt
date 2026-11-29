package app.agentdroid.core.tools

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Validation for calendar input. Times are local wall-clock, no timezone suffix. */
object CalendarValidation {

    fun parseLocalDateTime(raw: String): LocalDateTime? {
        val value = raw.trim()
        if (value.length != 16 && value.length != 19) return null
        return try {
            LocalDateTime.parse(value)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun normalizeTitle(raw: String): String? {
        val title = raw.replace(Regex("[\\u0000-\\u001f\\u007f]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return title.takeIf { it.isNotEmpty() && it.length <= 200 }
    }
}

/** Opens the system calendar editor prefilled; the user still confirms the save. */
class CreateCalendarEventTool(private val context: Context) : Tool {

    override val name = "create_calendar_event"

    override val description =
        "Open the calendar app with a new event prefilled. Use this when the user " +
            "asks to add a meeting, appointment or reminder to the calendar. Pass " +
            "start as local date-time 'YYYY-MM-DDTHH:mm' and duration in minutes " +
            "(default 60). The calendar app opens for the user to confirm; this tool " +
            "does not save silently. Tell the user to tap Save."

    override val parametersJson =
        """{"type":"object","properties":{"title":{"type":"string"},"start":{"type":"string","description":"Local date-time YYYY-MM-DDTHH:mm"},"duration_minutes":{"type":"integer","minimum":5,"maximum":1440},"location":{"type":"string"},"description":{"type":"string"}},"required":["title","start"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrElse {
            return@withContext ToolResult("""{"error":"invalid arguments"}""", isError = true)
        }
        val title = CalendarValidation.normalizeTitle(args.optString("title"))
            ?: return@withContext ToolResult(
                """{"error":"title is empty or longer than 200 characters"}""",
                isError = true,
            )
        val start = CalendarValidation.parseLocalDateTime(args.optString("start"))
            ?: return@withContext ToolResult(
                """{"error":"start must be local date-time YYYY-MM-DDTHH:mm"}""",
                isError = true,
            )
        val duration = args.optInt("duration_minutes", 60)
        if (duration !in 5..1440) {
            return@withContext ToolResult(
                """{"error":"duration_minutes must be between 5 and 1440"}""",
                isError = true,
            )
        }
        val zone = ZoneId.systemDefault()
        val begin = start.atZone(zone).toInstant().toEpochMilli()
        val end = start.plusMinutes(duration.toLong()).atZone(zone).toInstant().toEpochMilli()
        val intent = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .putExtra(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        args.optString("location").trim().take(300).takeIf { it.isNotEmpty() }?.let {
            intent.putExtra(CalendarContract.Events.EVENT_LOCATION, it)
        }
        args.optString("description").trim().take(2000).takeIf { it.isNotEmpty() }?.let {
            intent.putExtra(CalendarContract.Events.DESCRIPTION, it)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return@withContext ToolResult(
                """{"error":"no calendar app is installed"}""",
                isError = true,
            )
        }
        try {
            context.startActivity(intent)
            ToolResult(
                JSONObject()
                    .put("calendar_opened", true)
                    .put("title", title)
                    .put("start", start.toString())
                    .put("end", start.plusMinutes(duration.toLong()).toString())
                    .put("note", "Confirm the event in the calendar app; it is not saved yet.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("CreateCalendarEventTool", "failed to open calendar", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open the calendar")}}""", isError = true)
        }
    }
}

/** Shares plain text through the system chooser. The user picks the target app. */
class ShareTextTool(private val context: Context) : Tool {

    override val name = "share_text"

    override val description =
        "Open the system share sheet with plain text. Use this when the user asks " +
            "to share, send or forward a message or note, or to send it to another " +
            "app. The user must pick the destination; this tool cannot send silently."

    override val parametersJson =
        """{"type":"object","properties":{"text":{"type":"string"},"subject":{"type":"string"}},"required":["text"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrElse {
            return@withContext ToolResult("""{"error":"invalid arguments"}""", isError = true)
        }
        val text = args.optString("text").trim()
        if (text.isEmpty() || text.length > 4000) {
            return@withContext ToolResult(
                """{"error":"text is empty or longer than 4000 characters"}""",
                isError = true,
            )
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
        args.optString("subject").trim().take(120).takeIf { it.isNotEmpty() }?.let {
            send.putExtra(Intent.EXTRA_SUBJECT, it)
        }
        val chooser = Intent.createChooser(send, null)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
            ToolResult(
                """{"share_sheet_opened":true,"note":"The user still chooses the app and confirms the send."}""",
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("ShareTextTool", "failed to open share sheet", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open the share sheet")}}""", isError = true)
        }
    }
}

/** Opens a map search, falling back to the browser when no maps app is installed. */
class OpenMapsTool(private val context: Context) : Tool {

    override val name = "open_maps"

    override val description =
        "Open a place or address in the maps app. Use this for 'where is', " +
            "'show me on the map', 'navigate to' or finding a nearby place. Pass the " +
            "place/address as query. This opens a map search, not turn-by-turn " +
            "navigation; the user can start navigation there."

    override val parametersJson =
        """{"type":"object","properties":{"query":{"type":"string","description":"Place name or address"}},"required":["query"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val raw = runCatching { JSONObject(argumentsJson).optString("query") }.getOrDefault("")
        val query = WebQueryValidation.normalizeQuery(raw)
            ?: return@withContext ToolResult(
                """{"error":"query is empty or longer than 300 characters"}""",
                isError = true,
            )
        val geo = Uri.parse("geo:0,0?q=" + Uri.encode(query))
        val maps = Intent(Intent.ACTION_VIEW, geo)
        val target = if (maps.resolveActivity(context.packageManager) != null) {
            maps
        } else {
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(query)),
            )
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(target)
            ToolResult(
                JSONObject()
                    .put("maps_opened", true)
                    .put("query", query)
                    .put("fallback_browser", target.data?.scheme == "https")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("OpenMapsTool", "failed to open maps", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open a map")}}""", isError = true)
        }
    }
}

/** Read-only snapshot of battery, connectivity and sound state. */
class GetDeviceStatusTool(private val context: Context) : Tool {

    override val name = "get_device_status"

    override val description =
        "Read the current battery, charging, network, screen and sound status. " +
            "Use this before answering questions about battery, Wi-Fi/mobile data, " +
            "being online, volume or silent mode instead of guessing. This is " +
            "read-only and never changes device settings."

    override val parametersJson = """{"type":"object","properties":{}}"""

    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Default) {
        val root = JSONObject()
        root.put("battery", battery())
        root.put("network", network())
        root.put("sound", sound())
        val power = context.getSystemService(PowerManager::class.java)
        root.put("screen_on", power?.isInteractive == true)
        ToolResult(root.toString(), isError = false)
    }

    private fun battery(): JSONObject {
        val out = JSONObject()
        val status = ContextCompat.registerReceiver(
            context,
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
            ?: return out
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) out.put("percent", level * 100 / scale)
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        out.put("charging", plugged != 0)
        out.put("power_source", when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            else -> "battery"
        })
        out.put("status", when (status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not_charging"
            else -> "unknown"
        })
        val temp = status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        if (temp != Int.MIN_VALUE) out.put("temperature_c", temp / 10.0)
        val health = status.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
        out.put("health", when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over_voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            else -> "unknown"
        })
        return out
    }

    private fun network(): JSONObject {
        val out = JSONObject()
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        out.put("connected", caps != null)
        if (caps == null) return out
        out.put("wifi", caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        out.put("mobile", caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
        out.put("ethernet", caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        out.put("vpn", caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
        out.put("validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        out.put("metered", !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        return out
    }

    private fun sound(): JSONObject {
        val out = JSONObject()
        val am = context.getSystemService(AudioManager::class.java) ?: return out
        val media = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        out.put("media_volume", media)
        out.put("media_volume_max", max)
        out.put("media_percent", if (max > 0) media * 100 / max else 0)
        out.put("ringer_mode", when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_NORMAL -> "normal"
            else -> "unknown"
        })
        return out
    }
}