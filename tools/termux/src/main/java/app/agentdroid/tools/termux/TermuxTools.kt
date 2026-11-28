package app.agentdroid.tools.termux

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import app.agentdroid.tools.fs.FsAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * M6 Termux tools. Requires: Termux installed, the user-enabled capability
 * switch, and a granted SAF directory (used as the I/O exchange with the
 * wrapper script). Everything is gated by the Permission Manager upstream.
 */
abstract class TermuxTool : Tool {
    abstract override val name: String
    abstract override val description: String
    abstract override val parametersJson: String
    abstract override val riskLevel: RiskLevel
    lateinit var access: FsAccess
    lateinit var grantedTree: () -> Uri?
    lateinit var isTermuxEnabled: () -> Boolean
}

/** Read-only: reports Termux availability and connection state honestly. */
class TermuxStatusTool(private val appContext: Context) : TermuxTool() {
    override val name = "termux_status"
    override val description =
        "Reports whether the Termux app is installed, whether AgentDroid's " +
            "Termux capability is enabled, and whether a directory for command " +
            "I/O is granted. Does not execute anything."
    override val parametersJson = """{"type":"object","properties":{}}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val installed = runCatching {
            appContext.packageManager.getPackageInfo(TermuxOps.TERMUX_PACKAGE, 0)
            true
        }.getOrDefault(false)
        val version = runCatching {
            appContext.packageManager.getPackageInfo(TermuxOps.TERMUX_PACKAGE, 0).versionName ?: "?"
        }.getOrDefault("?")
        val json = JSONObject().apply {
            put("termux_installed", installed)
            put("termux_version", version)
            put("agentdroid_termux_enabled", isTermuxEnabled())
            put("io_directory_granted", grantedTree() != null)
            put("note", if (!installed) {
                "Install Termux (F-Droid/GitHub builds support external commands)."
            } else if (!isTermuxEnabled()) {
                "Enable the Termux capability in AgentDroid Settings."
            } else if (grantedTree() == null) {
                "Grant a directory — it is used as the command I/O exchange."
            } else {
                "Ready. Note: Termux must have allow-external-apps=true in ~/.termux/termux.properties."
            })
        }
        ToolResult(json.toString(), isError = false)
    }
}

/**
 * Executes an allowlisted operation inside Termux. The arguments are
 * validated against the allowlist (TermuxOps.validate) and passed as an
 * argv array — never concatenated into a shell string.
 */
class TermuxRunTool(private val appContext: Context) : TermuxTool() {
    override val name = "termux_run"
    override val description =
        "Runs an ALLOWLISTED operation inside Termux: uname, whoami, df, echo, ls. " +
            "Pass {\"op\":\"<name>\",\"args\":[...]} as structured data. " +
            "Free-form shell commands are not supported by design."
    override val parametersJson =
        """{"type":"object","properties":{"op":{"type":"string","description":"operation name from the allowlist: uname, whoami, df, echo, ls"},"args":{"type":"array","items":{"type":"string"},"description":"op-specific arguments, validated strictly"}},"required":["op"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        // 0) Allowlist validation FIRST — garbage never touches preconditions.
        val validation = TermuxOps.validate(argumentsJson)
        val (op, argv) = when (validation) {
            is TermuxOps.Validation.Ok -> validation.op to validation.argv
            is TermuxOps.Validation.Rejected ->
                return@withContext ToolResult("""{"error": ${jsonStr(validation.reason)}}""", isError = true)
        }

        // 1) Preconditions.
        val tree = grantedTree()
            ?: return@withContext ToolResult("""{"error": "no directory granted — it is used as the command I/O exchange"}""", isError = true)
        if (!isTermuxEnabled()) {
            return@withContext ToolResult("""{"error": "Termux capability is disabled in AgentDroid settings"}""", isError = true)
        }
        val installed = runCatching {
            appContext.packageManager.getPackageInfo(TermuxOps.TERMUX_PACKAGE, 0); true
        }.getOrDefault(false)
        if (!installed) {
            return@withContext ToolResult("""{"error": "Termux is not installed"}""", isError = true)
        }

        // 2) Deploy the fixed wrapper (no model data inside). Use the ACTUAL
        //    display name — providers may append extensions/deduplicate.
        val wrapperActualName = access.writeTextFile(tree, TermuxOps.WRAPPER_FILE_NAME, TermuxOps.WRAPPER_SCRIPT)
            ?: return@withContext ToolResult("""{"error": "could not deploy the wrapper script to the granted directory"}""", isError = true)

        // 3) Build RUN_COMMAND intent: executable = termux sh, arguments =
        //    [wrapper, binary, args...] — an argv array, NOT a shell string.
        val wrapperPath = termuxSidePath(tree, wrapperActualName)
            ?: return@withContext ToolResult("""{"error": "cannot resolve wrapper path for Termux"}""", isError = true)
        val intent = Intent(TermuxOps.RUN_COMMAND_ACTION).apply {
            setPackage(TermuxOps.TERMUX_PACKAGE)
            putExtra(TermuxOps.EXTRA_PATH, "${TermuxOps.TERMUX_PREFIX}/sh")
            putExtra(TermuxOps.EXTRA_ARGUMENTS, arrayOf(wrapperPath, *argv.toTypedArray()))
            putExtra(TermuxOps.EXTRA_BACKGROUND, true)
        }
        // RUN_COMMAND is a Service in Termux (com.termux.app.RunCommandService),
        // NOT a broadcast receiver — broadcasts never reach it. The component
        // is set by name (the class lives in the Termux app, not here).
        val serviceIntent = Intent(intent).setClassName(
            TermuxOps.TERMUX_PACKAGE, "com.termux.app.RunCommandService",
        )
        runCatching {
            appContext.startForegroundService(serviceIntent)
        }.onFailure {
            return@withContext ToolResult(
                """{"error": ${jsonStr("failed to start Termux RUN_COMMAND service: ${it.message}")}}""",
                isError = true,
            )
        }

        // 4) Poll for the exit-code file (timeout bounded app-side too).
        val result = withTimeoutOrNull<Triple<String, String, String>?>(POLL_TIMEOUT_MS) {
            while (true) {
                val code = access.readRaw(tree, "termux_code.txt")
                if (code != null) {
                    // Read outputs, then clean up for the next run.
                    val out = access.readRaw(tree, "termux_out.txt") ?: ""
                    val err = access.readRaw(tree, "termux_err.txt") ?: ""
                    access.deleteRaw(tree, "termux_code.txt")
                    return@withTimeoutOrNull Triple(code.trim(), out, err)
                }
                kotlinx.coroutines.delay(POLL_INTERVAL_MS)
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException("unreachable")
        }
        if (result == null) {
            return@withContext ToolResult(
                """{"error": "no result within ${POLL_TIMEOUT_MS / 1000}s — Termux may be busy, " +
                    "or allow-external-apps is not enabled in Termux (~/.termux/termux.properties)"}""",
                isError = true,
            )
        }
        val (code, out, err) = result
        ToolResult(
            """{"op": ${jsonStr(op.name)}, "exit_code": ${code.toIntOrNull() ?: -1}, """ +
                """"stdout": ${jsonStr(out.take(MAX_OUTPUT_CHARS))}, "stderr": ${jsonStr(err.take(MAX_OUTPUT_CHARS))}}""",
            isError = false,
        )
    }

    /**
     * SAF tree → the filesystem path Termux sees. SAF tree URIs for primary
     * storage decode to "primary:<path>" → "/storage/emulated/0/<path>".
     */
    private fun termuxSidePath(treeUri: Uri, fileName: String): String? {
        val docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        if (!docId.startsWith("primary:")) return null
        val dir = docId.removePrefix("primary:").trimEnd('/')
        return "/storage/emulated/0" + (if (dir.isEmpty()) "" else "/$dir") + "/" + fileName
    }

    private suspend fun FsAccess.deleteRaw(treeUri: Uri, fileName: String): Boolean = runCatching {
        val docUri: Uri? = findChild(treeUri, fileName)
        if (docUri == null) {
            return@runCatching false
        }
        appContext.contentResolver.delete(docUri, null, null) > 0
    }.getOrDefault(false)

    private fun jsonStr(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""

    companion object {
        const val POLL_TIMEOUT_MS = 70_000L
        const val POLL_INTERVAL_MS = 500L
        const val MAX_OUTPUT_CHARS = 8000
    }
}

/**
 * Reflection entry point: loaded by the app only when this module is in the
 * build. No module → no termux tools, and the app works exactly as before.
 */
object TermuxToolsProvider {
    fun provide(
        context: Context,
        grantedTree: () -> Uri?,
        isTermuxEnabled: () -> Boolean,
    ): List<Tool> {
        val access = FsAccess(context)
        val tools = listOf(TermuxStatusTool(context), TermuxRunTool(context))
        tools.forEach {
            (it as? TermuxTool)?.access = access
            (it as? TermuxTool)?.grantedTree = grantedTree
            (it as? TermuxTool)?.isTermuxEnabled = isTermuxEnabled
        }
        return tools
    }
}
