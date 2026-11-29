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

    /** Reads "path" (relative, may contain subfolders) or the older "name". */
    protected fun pathArg(argumentsJson: String): String {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull() ?: return ""
        return args.optString("path").trim().ifEmpty { args.optString("name").trim() }
    }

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
        "Lists files in a user-granted folder (SAF). Returns names, mimes and sizes. " +
            "Optional 'path' lists a subfolder, e.g. \"notes\". " +
            "Optional 'directory' selects among the granted folders. " +
            "If none granted, the user will be asked to pick one."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"optional subfolder to list, relative to the granted folder"},$DIRECTORY_ARG_SCHEMA}}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.list(resolved.first, pathArg(argumentsJson))
    }
}

class FsReadTool : FsTool() {
    override val name = "fs_read"
    override val description =
        "Reads a text file from a user-granted folder (SAF) by relative path. " +
            "Limited to 256 KB. Only files inside granted folders are readable; " +
            "the path is relative to the granted folder, never include 'Download'."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"relative path, e.g. notes.txt or notes/todo.txt"},$DIRECTORY_ARG_SCHEMA},"required":["path"]}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        val path = pathArg(argumentsJson)
        validatePath(path)?.let { return@withContext it }
        access.read(resolved.first, path)
    }
}

class FsCreateTool : FsTool() {
    override val name = "fs_create"
    override val description =
        "Creates a new text file in a user-granted folder (SAF) by relative path; " +
            "parent folders must already exist, e.g. 'path': 'probe/notes.txt'; " +
            "paths are relative to the granted folder, never include 'Download' or the folder name itself. " +
            "Empty by default; pass 'content' to write text. Fails if the file already exists."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"relative path, e.g. agent_test.txt or probe/agent_test.txt"},"content":{"type":"string","description":"optional text content, default empty"},$DIRECTORY_ARG_SCHEMA},"required":["path"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val path = pathArg(argumentsJson)
        validatePath(path)?.let { return@withContext it }
        val content = args.optString("content").takeIf { it.isNotEmpty() } ?: ""
        access.createTextFile(resolved.first, path, content)
    }
}

/** Deletes one file by name. Sensitive: the user confirms each file name. */
class FsDeleteTool : FsTool() {
    override val name = "fs_delete"
    override val description =
        "Deletes a file by relative path from a user-granted folder (SAF). " +
            "The user confirms each file name before anything is deleted; there is no " +
            "undo, so read the file first if its content matters."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"relative path to delete, e.g. old_notes.txt or probe/old.txt"},$DIRECTORY_ARG_SCHEMA},"required":["path"]}"""
    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val path = pathArg(argumentsJson)
        validatePath(path)?.let { return@withContext it }
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.delete(resolved.first, path)
    }
}

/** Renames one file in place (same directory). */
class FsRenameTool : FsTool() {
    override val name = "fs_rename"
    override val description =
        "Renames a file inside a user-granted folder (SAF). Give the current " +
            "relative path and the new file name; it never moves the file to another " +
            "folder and never overwrites an existing document."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"current relative path, e.g. probe/old.txt"},"to":{"type":"string","description":"new file name (no folders)"},"directory":{"type":"string","description":"which granted folder to use; optional"}},"required":["path","to"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val path = pathArg(argumentsJson)
        val to = args.optString("to").trim()
        validatePath(path)?.let { return@withContext it }
        validateName(to)?.let { return@withContext it }
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.rename(resolved.first, path, to)
    }
}

/** Creates a subdirectory inside the granted tree. */
class FsMkdirTool : FsTool() {
    override val name = "fs_mkdir"
    override val description =
        "Creates a folder inside a user-granted folder (SAF); 'path' may itself " +
            "contain a parent, e.g. 'probe/logs'. Does not replace an existing folder."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"new folder path, relative to the granted folder"},"directory":{"type":"string","description":"which granted folder to use; optional"}},"required":["path"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val path = pathArg(argumentsJson)
        validatePath(path)?.let { return@withContext it }
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.createDir(resolved.first, path)
    }
}

/** Copies one file to another relative path. */
class FsCopyTool : FsTool() {
    override val name = "fs_copy"
    override val description =
        "Copies one file inside a user-granted folder (SAF). Give the source " +
            "relative path and the destination relative path; the destination must " +
            "not exist yet. Parent folders must already exist."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"source relative path, e.g. probe/notes.txt"},"to":{"type":"string","description":"destination relative path, e.g. backup/notes.txt"},"directory":{"type":"string","description":"which granted folder to use; optional"}},"required":["path","to"]}"""
    override val riskLevel = RiskLevel.Mutating

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val path = pathArg(argumentsJson)
        val to = args.optString("to").trim()
        validatePath(path)?.let { return@withContext it }
        validatePath(to)?.let { return@withContext it }
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.copy(resolved.first, path, to)
    }
}

/** Moves one file to another relative path (copy + delete the source). */
class FsMoveTool : FsTool() {
    override val name = "fs_move"
    override val description =
        "Moves one file to another relative path inside a user-granted folder " +
            "(SAF): copies it, then deletes the source. The user confirms each move. " +
            "The destination must not exist and its parent folder must already exist."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"source relative path"},"to":{"type":"string","description":"destination relative path"},"directory":{"type":"string","description":"which granted folder to use; optional"}},"required":["path","to"]}"""
    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val path = pathArg(argumentsJson)
        val to = args.optString("to").trim()
        validatePath(path)?.let { return@withContext it }
        validatePath(to)?.let { return@withContext it }
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.move(resolved.first, path, to)
    }
}

/** Lists a folder tree (bounded depth and entry count). */
class FsTreeTool : FsTool() {
    override val name = "fs_tree"
    override val description =
        "Shows the folder tree of a user-granted folder (SAF) as flat relative " +
            "paths with sizes. Optional 'path' starts inside a subfolder, optional " +
            "'depth' goes 1..4 levels deep (default 2). At most 300 entries; " +
            "'truncated' says whether more exist."
    override val parametersJson =
        """{"type":"object","properties":{"path":{"type":"string","description":"optional subfolder to start from"},"depth":{"type":"integer","description":"levels to descend, 1..4, default 2"},"directory":{"type":"string","description":"which granted folder to use; optional"}}}"""
    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return@withContext ToolResult("""{"error": "invalid JSON arguments"}""", isError = true)
        val path = args.optString("path").trim()
        if (path.isNotEmpty()) validatePath(path)?.let { return@withContext it }
        val depth = args.optInt("depth", 2).coerceIn(1, 4)
        val resolved = resolveTreeFor(argumentsJson)
            ?: return@withContext ToolResult(
                """{"error": "requested directory is not granted (or arguments invalid)"}""",
                isError = true,
            )
        access.tree(resolved.first, path, depth)
    }
}

/** A single file/folder name: no separators, no "..", bounded length. */
private fun validateName(name: String): ToolResult? {
    if (name.isEmpty()) return ToolResult("""{"error": "missing required argument 'to'"}""", isError = true)
    if (name.length > 120) return ToolResult("""{"error": "name is longer than 120 characters"}""", isError = true)
    if (name.contains("/") || name.contains("\\") || name == "." || name == "..") {
        return ToolResult(
            """{"error": "the new name must be a file name, not a path"}""",
            isError = true,
        )
    }
    return null
}

/**
 * A relative path: at most 8 segments, each a plain name. ".." and leading
 * separators are rejected so the tools can never escape the granted tree.
 */
private fun validatePath(path: String): ToolResult? {
    if (path.isEmpty()) return ToolResult("""{"error": "missing required argument 'path'"}""", isError = true)
    val segments = path.split("/")
    if (path.startsWith("/") || path.contains("\\") || segments.size > 8) {
        return ToolResult("""{"error": "path must be relative and inside the granted folder"}""", isError = true)
    }
    segments.forEach { segment ->
        if (segment.length > 120) {
            return ToolResult("""{"error": "name is longer than 120 characters"}""", isError = true)
        }
        if (segment.isEmpty() || segment == "." || segment == "..") {
            return ToolResult("""{"error": "path must be relative and inside the granted folder"}""", isError = true)
        }
    }
    return null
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
        val tools = listOf(
            FsListTool(), FsReadTool(), FsCreateTool(),
            FsDeleteTool(), FsRenameTool(), FsMkdirTool(),
            FsCopyTool(), FsMoveTool(), FsTreeTool(),
            DownloadsCreateTool(context),
        )
        tools.forEach {
            (it as? FsTool)?.access = access
            (it as? FsTool)?.grantedTree = grantedTree
            (it as? FsTool)?.findTree = findTree
        }
        return tools
    }
}
