package app.agentdroid.tools.fs

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Creates a text file in the public Downloads collection via MediaStore
 * (API 29+). This is the platform-supported way to write to Download/
 * — SAF tree grants on the Download ROOT are blocked by Android.
 *
 * Scope binding (M4): this tool can ONLY write to the Downloads collection.
 * It is gated by the downloads capability switch in the Permission Manager
 * plus its own tool grant; it never gains access to arbitrary paths.
 */
class DownloadsCreateTool(private val appContext: Context) : Tool {
    override val name = "downloads_create"
    override val description =
        "Creates a new text file in the public Downloads folder (MediaStore). " +
            "Empty by default; pass 'content' to write text. Returns the created name and size."
    override val parametersJson =
        """{"type":"object","properties":{"name":{"type":"string","description":"file name, e.g. report.txt"},"content":{"type":"string","description":"optional text content, default empty"}},"required":["name"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext ToolResult("""{"error": "requires Android 10+"}""", isError = true)
        }
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val name = args.optString("name").takeIf { it.isNotBlank() }
            ?: return@withContext ToolResult("""{"error": "missing required argument 'name'"}""", isError = true)
        val content = args.optString("content").takeIf { it.isNotEmpty() } ?: ""

        runCatching {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext ToolResult("""{"error": "MediaStore insert failed"}""", isError = true)

            // Always open+close the stream (even for empty content): MediaStore
            // needs a backing file before the row can be published.
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            // Publish the file (IS_PENDING=0) — otherwise it stays invisible.
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            // Verify: query back the written size.
            val size = resolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else -1L } ?: -1L
            ToolResult("""{"created": ${jsonStr(name)}, "size": $size}""", isError = false)
        }.getOrElse {
            ToolResult("""{"error": ${jsonStr(it.message ?: "create failed")}}""", isError = true)
        }
    }

    private fun jsonStr(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
}
