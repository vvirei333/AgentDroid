package app.agentdroid.tools.fs

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.agentdroid.core.model.ToolResult

/**
 * SAF (Storage Access Framework) access layer.
 *
 * Rule: every operation works ONLY inside tree URIs explicitly granted by
 * the user and persisted by the Permission Manager. There is no path-based
 * access; /storage/emulated/0/... is never touched directly.
 */
class FsAccess(private val context: Context) {

    /** Returns the display names + sizes of documents in the granted tree. */
    suspend fun list(treeUri: Uri, relativePath: String = ""): ToolResult = runCatching {
        val dirDocId = resolveDirDocId(treeUri, relativePath)
            ?: return ToolResult(
                """{"error": "directory ${jsonStr(relativePath)} not found; paths are relative to the granted folder"}""",
                isError = true,
            )
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
        val items = mutableListOf<JSONObject2>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            ),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                items.add(
                    JSONObject2(
                        name = cursor.getString(1) ?: "(unnamed)",
                        mime = cursor.getString(2) ?: "",
                        size = cursor.getLong(3),
                    )
                )
            }
        } ?: return ToolResult("""{"error": "could not query the directory"}""", isError = true)

        val json = buildString {
            append("[")
            items.forEachIndexed { i, it ->
                if (i > 0) append(",")
                append("""{"name": ${jsonStr(it.name)}, "mime": ${jsonStr(it.mime)}, "size": ${it.size}}""")
            }
            append("]")
        }
        ToolResult(json, isError = false)
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "list failed")}}""", isError = true)
    }

    /** Reads a text file by display name inside the granted tree. */
    suspend fun read(treeUri: Uri, fileName: String, maxBytes: Int = MAX_READ_BYTES): ToolResult =
        runCatching {
            val docUri = resolvePath(treeUri, fileName)
                ?: return ToolResult("""{"error": "file ${jsonStr(fileName)} not found in the granted folder"}""", isError = true)
            val size = querySize(docUri)
            if (size > maxBytes) {
                return ToolResult(
                    """{"error": "file is $size bytes, read limit is $maxBytes"}""",
                    isError = true,
                )
            }
            val text = context.contentResolver.openInputStream(docUri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return ToolResult("""{"error": "cannot open file"}""", isError = true)
            ToolResult("""{"name": ${jsonStr(fileName)}, "size": $size, "content": ${jsonStr(text)}}""", isError = false)
        }.getOrElse {
            ToolResult("""{"error": ${jsonStr(it.message ?: "read failed")}}""", isError = true)
        }

    /** Reads a raw text file without JSON wrapping (internal helper for termux I/O). */
    suspend fun readRaw(treeUri: Uri, fileName: String): String? = runCatching {
        val docUri = findChild(treeUri, fileName) ?: return@runCatching null
        context.contentResolver.openInputStream(docUri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    /**
     * Creates or overwrites a text file in the granted tree (internal helper).
     * Returns the ACTUAL display name — providers may append extensions
     * (e.g. ".txt") or deduplicate names; callers must use it, not [fileName].
     */
    suspend fun writeTextFile(treeUri: Uri, fileName: String, content: String): String? = runCatching {
        val existing: Uri? = findChild(treeUri, fileName)
        val docUri: Uri = existing ?: run {
            val dirDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val target = DocumentsContract.buildDocumentUriUsingTree(treeUri, dirDocId)
            DocumentsContract.createDocument(context.contentResolver, target, "text/plain", fileName)
        } ?: return@runCatching null
        val stream = context.contentResolver.openOutputStream(docUri, "wt") ?: return@runCatching null
        stream.use {
            it.write(content.toByteArray(Charsets.UTF_8))
            it.flush()
        }
        queryName(docUri)
    }.getOrNull()

    /**
     * Creates an empty (or content-bearing) text file in the granted tree.
     * Returns the created document's metadata so the caller can verify.
     */
    suspend fun createTextFile(treeUri: Uri, fileName: String, content: String): ToolResult =
        runCatching {
            if (splitSegments(fileName) == null) {
                return ToolResult("""{"error": "path must be relative and inside the granted folder"}""", isError = true)
            }
            // Fail if the file already exists: create, don't overwrite.
            if (resolvePath(treeUri, fileName) != null) {
                return ToolResult(
                    """{"error": "file ${jsonStr(fileName)} already exists"}""",
                    isError = true,
                )
            }
            val parent = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                resolveDirDocId(treeUri, parentPath(fileName))
                    ?: return ToolResult(
                        """{"error": "folder ${jsonStr(parentPath(fileName))} not found; paths are relative to the granted folder"}""",
                        isError = true,
                    ),
            )
            val docUri = DocumentsContract.createDocument(
                context.contentResolver, parent, "text/plain", leafName(fileName),
            ) ?: return ToolResult("""{"error": "createDocument returned null"}""", isError = true)

            if (content.isNotEmpty()) {
                context.contentResolver.openOutputStream(docUri, "w")?.use {
                    it.write(content.toByteArray(Charsets.UTF_8))
                }
            }
            val size = querySize(docUri)
            val createdName = queryName(docUri)
            ToolResult(
                """{"created": ${jsonStr(createdName)}, "size": $size}""",
                isError = false,
            )
        }.getOrElse {
            ToolResult("""{"error": ${jsonStr(it.message ?: "create failed")}}""", isError = true)
        }

    /** Deletes a document by display name inside the granted tree. */
    suspend fun delete(treeUri: Uri, fileName: String): ToolResult = runCatching {
        val docUri = resolvePath(treeUri, fileName)
            ?: return ToolResult(
                """{"error": "file ${jsonStr(fileName)} not found in the granted folder"}""",
                isError = true,
            )
        val ok = DocumentsContract.deleteDocument(context.contentResolver, docUri)
        if (ok) {
            ToolResult("""{"deleted": ${jsonStr(fileName)}}""", isError = false)
        } else {
            ToolResult("""{"error": "the provider refused to delete ${jsonStr(fileName)}"}""", isError = true)
        }
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "delete failed")}}""", isError = true)
    }

    /** Renames a document in place; the new name is what the provider returns. */
    suspend fun rename(treeUri: Uri, fileName: String, newName: String): ToolResult = runCatching {
        val docUri = resolvePath(treeUri, fileName)
            ?: return ToolResult(
                """{"error": "file ${jsonStr(fileName)} not found in the granted folder"}""",
                isError = true,
            )
        if (splitSegments(newName) == null) {
            return ToolResult(
                """{"error": "the new name must be a file name, not a path"}""",
                isError = true,
            )
        }
        val sibling = parentPath(fileName).let { if (it.isEmpty()) newName else "$it/$newName" }
        if (resolvePath(treeUri, sibling) != null) {
            return ToolResult(
                """{"error": "a document named ${jsonStr(newName)} already exists"}""",
                isError = true,
            )
        }
        val renamed = DocumentsContract.renameDocument(context.contentResolver, docUri, newName)
            ?: return ToolResult(
                """{"error": "the provider refused to rename ${jsonStr(fileName)}"}""",
                isError = true,
            )
        ToolResult(
            """{"from": ${jsonStr(fileName)}, "to": ${jsonStr(queryName(renamed))}}""",
            isError = false,
        )
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "rename failed")}}""", isError = true)
    }

    /** Creates a subdirectory inside the granted tree. */
    suspend fun createDir(treeUri: Uri, dirName: String): ToolResult = runCatching {
        if (splitSegments(dirName) == null) {
            return ToolResult("""{"error": "path must be relative and inside the granted folder"}""", isError = true)
        }
        if (resolvePath(treeUri, dirName) != null) {
            return ToolResult(
                """{"error": "a document named ${jsonStr(dirName)} already exists"}""",
                isError = true,
            )
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            resolveDirDocId(treeUri, parentPath(dirName))
                ?: return ToolResult(
                    """{"error": "folder ${jsonStr(parentPath(dirName))} not found in the granted folder"}""",
                    isError = true,
                ),
        )
        val uri = DocumentsContract.createDocument(
            context.contentResolver,
            parent,
            DocumentsContract.Document.MIME_TYPE_DIR,
            leafName(dirName),
        ) ?: return ToolResult("""{"error": "createDocument returned null"}""", isError = true)
        ToolResult("""{"created": ${jsonStr(queryName(uri))}}""", isError = false)
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "mkdir failed")}}""", isError = true)
    }

    fun findChild(treeUri: Uri, fileName: String): Uri? {
        val dirDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
        context.contentResolver.query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == fileName) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                }
            }
        }
        return null
    }

    /**
     * Resolves a relative path such as "probe/notes.txt" inside the granted
     * tree, one display-name segment at a time. Never accepts "..", absolute
     * paths or more than [MAX_SEGMENTS] nested levels.
     */
    fun resolvePath(treeUri: Uri, relativePath: String): Uri? {
        val segments = splitSegments(relativePath) ?: return null
        var docId = DocumentsContract.getTreeDocumentId(treeUri)
        for ((index, segment) in segments.withIndex()) {
            val child = childByName(treeUri, docId, segment) ?: return null
            if (index == segments.lastIndex) {
                return DocumentsContract.buildDocumentUriUsingTree(treeUri, child.first)
            }
            if (child.second != DocumentsContract.Document.MIME_TYPE_DIR) return null
            docId = child.first
        }
        return null
    }

    /** Resolves a directory path, or the tree root when [relativePath] is blank. */
    fun resolveDirDocId(treeUri: Uri, relativePath: String): String? {
        if (relativePath.isBlank()) return DocumentsContract.getTreeDocumentId(treeUri)
        val segments = splitSegments(relativePath) ?: return null
        var docId = DocumentsContract.getTreeDocumentId(treeUri)
        for (segment in segments) {
            val child = childByName(treeUri, docId, segment) ?: return null
            if (child.second != DocumentsContract.Document.MIME_TYPE_DIR) return null
            docId = child.first
        }
        return docId
    }

    private fun childByName(treeUri: Uri, parentDocId: String, name: String): Pair<String, String>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        context.contentResolver.query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == name) {
                    return cursor.getString(0) to (cursor.getString(2) ?: "")
                }
            }
        }
        return null
    }

    /** Splits and validates a relative path; null means "not a safe path". */
    fun splitSegments(relativePath: String): List<String>? {
        val raw = relativePath.trim()
        if (raw.isEmpty() || raw.startsWith("/") || raw.contains("\\")) return null
        val segments = raw.split("/")
        if (segments.size > MAX_SEGMENTS) return null
        if (segments.any { it.isEmpty() || it == "." || it == ".." || it.length > 120 }) return null
        return segments
    }

    private fun parentPath(path: String): String = path.substringBeforeLast('/', "")
    private fun leafName(path: String): String = path.substringAfterLast('/')

    private fun querySize(docUri: Uri): Long =
        context.contentResolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else -1L } ?: -1L

    private fun queryName(docUri: Uri): String =
        context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) ?: "" else "" } ?: ""

    private fun jsonStr(s: String): String {
        val escaped = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")
        return "\"$escaped\""
    }

    private data class JSONObject2(val name: String, val mime: String, val size: Long)

    companion object {
        const val MAX_READ_BYTES = 256 * 1024
        const val MAX_SEGMENTS = 8
    }
}
