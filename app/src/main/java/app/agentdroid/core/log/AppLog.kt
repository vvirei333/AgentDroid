package app.agentdroid.core.log

import android.content.Context
import app.agentdroid.core.storage.Redactor
import java.io.File
import java.time.Instant
import java.util.concurrent.BlockingQueue
import java.util.concurrent.LinkedBlockingQueue

/**
 * File logger: append-only, rotates when a file exceeds [MAX_FILE_BYTES],
 * keeps at most [MAX_FILES] files.
 *
 * Rules (ARCHITECTURE.md §6):
 * - Never logs API keys: every line passes through [Redactor.redactKeyShaped]
 *   plus a caller-supplied secret list via [redactSecret].
 * - Writes happen on a background thread; never on the UI thread.
 * - Logs live in app-private storage (files/logs), not world-readable.
 *
 * Usage: AppLog.init(context) once (Application/first ViewModel), then
 * AppLog.i("ChatViewModel", "message").
 */
object AppLog {

    private val queue: BlockingQueue<String> = LinkedBlockingQueue(1024)
    @Volatile private var logDir: File? = null
    @Volatile private var started = false

    fun init(context: Context) {
        if (started) return
        started = true
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        logDir = dir
        Thread({
            while (true) {
                val line = queue.take()
                appendLine(dir, line)
            }
        }, "agentdroid-file-logger").apply {
            isDaemon = true
            start()
        }
        i("AppLog", "logger initialized")
    }

    fun d(tag: String, message: String) = enqueue("D", tag, message)
    fun i(tag: String, message: String) = enqueue("I", tag, message)
    fun w(tag: String, message: String) = enqueue("W", tag, message)

    /** Errors are always logged: failures must be diagnosable offline. */
    fun e(tag: String, message: String, error: Throwable? = null) {
        val t = error?.let { " :: ${it::class.simpleName}: ${it.message}" } ?: ""
        enqueue("E", tag, message + t)
    }

    /**
     * Call before logging anything that may have touched a secret.
     * Registers the secret so every future line is scrubbed of it.
     */
    fun registerSecret(secret: String) {
        if (secret.length >= Redactor.MIN_SECRET_LENGTH) {
            synchronized(secrets) { secrets.add(secret) }
        }
    }

    fun redactSecret(secret: String) = registerSecret(secret)

    private val secrets = mutableSetOf<String>()

    private fun enqueue(level: String, tag: String, message: String) {
        val safe = Redactor.redact(Redactor.redactKeyShaped(message), synchronized(secrets) { secrets.toList() })
        val ts = Instant.now().toString()
        queue.offer("$ts $level/$tag: $safe")
        // Mirror to logcat so adb debugging works without root/run-as.
        android.util.Log.println(levelToPriority(level), "AgentDroid.$tag", safe)
    }

    private fun levelToPriority(level: String): Int = when (level) {
        "E" -> android.util.Log.ERROR
        "W" -> android.util.Log.WARN
        "I" -> android.util.Log.INFO
        else -> android.util.Log.DEBUG
    }

    private fun appendLine(dir: File, line: String) {
        try {
            val file = currentFile(dir)
            if (file.length() > MAX_FILE_BYTES) {
                rotate(dir)
            }
            File(dir, "app.log").appendText(line + "\n")
        } catch (_: Exception) {
            // Logging must never crash the app.
        }
    }

    private fun currentFile(dir: File): File = File(dir, "app.log")

    private fun rotate(dir: File) {
        val current = currentFile(dir)
        if (current.exists()) {
            current.renameTo(File(dir, "app.log.1"))
            // Keep at most MAX_FILES log files.
            dir.listFiles { f -> f.name.startsWith("app.log.") }
                ?.sortedByDescending { it.name }
                ?.drop(MAX_FILES - 1)
                ?.forEach { it.delete() }
        }
    }

    const val MAX_FILE_BYTES = 512 * 1024L
    const val MAX_FILES = 5
}
