package app.agentdroid.tools.fs

import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * File tools. All of them operate ONLY inside the directory tree granted
 * through SAF by the user (see PermissionManager). There is no path access.
 *
 * Args carry a display name, not a path — the model cannot point the tools
 * outside the granted tree even if it tries (injection or otherwise).
 */
abstract class FsTool : Tool {
    abstract override val name: String
    abstract override val description: String
    abstract override val parametersJson: String
    abstract override val riskLevel: RiskLevel
    lateinit var access: FsAccess
    lateinit var grantedTree: () -> android.net.Uri?

    protected fun resolveTree(): android.net.Uri? = grantedTree()
}

class FsListTool : FsTool() {
    override val name = "fs_list"
    override val description =
        "Lists files in the user-granted directory (SAF). Returns names, mimes and sizes. " +
            "If no directory is granted, the user will be asked to pick one."
    override val parametersJson = """{"type":"object","properties":{}}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val tree = resolveTree()
            ?: return@withContext ToolResult("""{"error": "no directory granted"}""", isError = true)
        access.list(tree)
    }
}

class FsReadTool : FsTool() {
    override val name = "fs_read"
    override val description =
        "Reads a text file by name from the user-granted directory (SAF). " +
            "Limited to 256 KB. Only files inside the granted directory are readable."
    override val parametersJson =
        """{"type":"object","properties":{"name":{"type":"string","description":"file name, e.g. notes.txt"}},"required":["name"]}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val tree = resolveTree()
            ?: return@withContext ToolResult("""{"error": "no directory granted"}""", isError = true)
        val name = runCatching { JSONObject(argumentsJson).getString("name") }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "missing required argument 'name'"}""", isError = true)
        access.read(tree, name)
    }
}

class FsCreateTool : FsTool() {
    override val name = "fs_create"
    override val description =
        "Creates a new text file in the user-granted directory (SAF). " +
            "Empty by default; pass 'content' to write text. Fails if the file already exists."
    override val parametersJson =
        """{"type":"object","properties":{"name":{"type":"string","description":"file name, e.g. agent_test.txt"},"content":{"type":"string","description":"optional text content, default empty"}},"required":["name"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val tree = resolveTree()
            ?: return@withContext ToolResult("""{"error": "no directory granted"}""", isError = true)
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val name = args.optString("name").takeIf { it.isNotBlank() }
            ?: return@withContext ToolResult("""{"error": "missing required argument 'name'"}""", isError = true)
        val content = args.optString("content").takeIf { it.isNotEmpty() } ?: ""
        access.createTextFile(tree, name, content)
    }
}

/**
 * Reflection entry point: the app loads this when the fs module is present.
 * If the module is excluded from the build, this class does not exist and
 * file tools are not registered at all — a real exclusion, not a flag.
 */
object FsToolsProvider {
    fun provide(context: android.content.Context, grantedTree: () -> android.net.Uri?): List<Tool> {
        val access = FsAccess(context)
        val tools = listOf(FsListTool(), FsReadTool(), FsCreateTool(), DownloadsCreateTool(context))
        tools.forEach {
            (it as? FsTool)?.access = access
            (it as? FsTool)?.grantedTree = grantedTree
        }
        return tools
    }
}
