package app.agentdroid.tools.fs

import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * File tools. All of them operate ONLY inside directory trees granted
 * through SAF by the user (see PermissionManager). There is no path access.
 *
 * Args carry a display name, not a path — the model cannot point the tools
 * outside the granted trees even if it tries (injection or otherwise).
 *
 * M5 per-directory scopes: the user may grant several directories; the
 * optional "directory" argument selects one by name (matched against the
 * granted trees only). Unknown labels always fail — never fall back to
 * another directory.
 */
abstract class FsTool : Tool {
    abstract override val name: String
    abstract override val description: String
    abstract override val parametersJson: String
    abstract override val riskLevel: RiskLevel
    lateinit var access: FsAccess
    lateinit var grantedTree: () -> android.net.Uri?
    lateinit var findTree: (labelSuffix: String) -> android.net.Uri?

    /** Default tree = the most recently granted one. */
    protected fun resolveTree(): android.net.Uri? = grantedTree()

    /**
     * Resolves the target tree from optional "directory" argument.
     * Unknown label → explicit error, no fallback.
     */
    protected fun resolveTreeFor(argumentsJson: String): Pair<android.net.Uri, String?>? {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull() ?: return null
        val label = args.optString("directory").takeIf { it.isNotBlank() }
        val tree = if (label != null) findTree(label) else grantedTree()
        if (tree == null && label != null) return null
        return tree?.let { it to label }
    }
}

private val DIRECTORY_ARG_SCHEMA =
    """"directory":{"type":"string","description":"which granted directory to use; optional, defaults to the most recently granted one"}"""

class FsListTool : FsTool() {
    override val name = "fs_list"
    override val description =
        "Lists files in a user-granted directory (SAF). Returns names, mimes and sizes. " +
            "Optional 'directory' selects among the granted directories. " +
            "If none granted, the user will be asked to pick one."
    override val parametersJson = """{"type":"object","properties":{$DIRECTORY_ARG_SCHEMA}}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.list(resolved.first)
    }
}

class FsReadTool : FsTool() {
    override val name = "fs_read"
    override val description =
        "Reads a text file by name from a user-granted directory (SAF). " +
            "Limited to 256 KB. Only files inside granted directories are readable."
    override val parametersJson =
        """{"type":"object","properties":{"name":{"type":"string","description":"file name, e.g. notes.txt"},$DIRECTORY_ARG_SCHEMA},"required":["name"]}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        val name = runCatching { JSONObject(argumentsJson).getString("name") }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "missing required argument 'name'"}""", isError = true)
        access.read(resolved.first, name)
    }
}

class FsCreateTool : FsTool() {
    override val name = "fs_create"
    override val description =
        "Creates a new text file in a user-granted directory (SAF). " +
            "Empty by default; pass 'content' to write text. Fails if the file already exists."
    override val parametersJson =
        """{"type":"object","properties":{"name":{"type":"string","description":"file name, e.g. agent_test.txt"},"content":{"type":"string","description":"optional text content, default empty"},$DIRECTORY_ARG_SCHEMA},"required":["name"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val name = args.optString("name").takeIf { it.isNotBlank() }
            ?: return@withContext ToolResult("""{"error": "missing required argument 'name'"}""", isError = true)
        val content = args.optString("content").takeIf { it.isNotEmpty() } ?: ""
        access.createTextFile(resolved.first, name, content)
    }
}

/**
 * Reflection entry point: the app loads this when the fs module is present.
 * If the module is excluded from the build, this class does not exist and
 * file tools are not registered at all — a real exclusion, not a flag.
 */
object FsToolsProvider {
    fun provide(
        context: android.content.Context,
        grantedTree: () -> android.net.Uri?,
        findTree: (labelSuffix: String) -> android.net.Uri?,
    ): List<Tool> {
        val access = FsAccess(context)
        val tools = listOf(FsListTool(), FsReadTool(), FsCreateTool(), DownloadsCreateTool(context))
        tools.forEach {
            (it as? FsTool)?.access = access
            (it as? FsTool)?.grantedTree = grantedTree
            (it as? FsTool)?.findTree = findTree
        }
        return tools
    }
}
