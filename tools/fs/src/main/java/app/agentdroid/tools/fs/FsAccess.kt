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

    /** Copies one file to another relative path inside the granted tree. */
    suspend fun copy(treeUri: Uri, fromPath: String, toPath: String): ToolResult = runCatching {
        val source = resolvePath(treeUri, fromPath)
            ?: return ToolResult(
                """{"error": "file ${jsonStr(fromPath)} not found in the granted folder"}""",
                isError = true,
            )
        if (splitSegments(toPath) == null) {
            return ToolResult("""{"error": "destination must be a relative path inside the granted folder"}""", isError = true)
        }
        if (resolvePath(treeUri, toPath) != null) {
            return ToolResult("""{"error": "a document named ${jsonStr(toPath)} already exists"}""", isError = true)
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            resolveDirDocId(treeUri, parentPath(toPath))
                ?: return ToolResult(
                    """{"error": "folder ${jsonStr(parentPath(toPath))} not found; paths are relative to the granted folder"}""",
                    isError = true,
                ),
        )
        val created = copyInto(source, parent, toPath)
        ToolResult(
            """{"copied": ${jsonStr(fromPath)}, "to": ${jsonStr(queryName(created))}, "size": ${querySize(created)}}""",
            isError = false,
        )
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "copy failed")}}""", isError = true)
    }

    /**
     * Moves one file: copy to the destination, then delete the source. If the
     * delete fails the copy is reported so the caller can see the duplicate.
     */
    suspend fun move(treeUri: Uri, fromPath: String, toPath: String): ToolResult = runCatching {
        val source = resolvePath(treeUri, fromPath)
            ?: return ToolResult(
                """{"error": "file ${jsonStr(fromPath)} not found in the granted folder"}""",
                isError = true,
            )
        if (splitSegments(toPath) == null) {
            return ToolResult("""{"error": "destination must be a relative path inside the granted folder"}""", isError = true)
        }
        if (resolvePath(treeUri, toPath) != null) {
            return ToolResult("""{"error": "a document named ${jsonStr(toPath)} already exists"}""", isError = true)
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            resolveDirDocId(treeUri, parentPath(toPath))
                ?: return ToolResult(
                    """{"error": "folder ${jsonStr(parentPath(toPath))} not found; paths are relative to the granted folder"}""",
                    isError = true,
                ),
        )
        val created = copyInto(source, parent, toPath)
        val deleted = DocumentsContract.deleteDocument(context.contentResolver, source)
        if (!deleted) {
            return ToolResult(
                """{"error": "copied ${jsonStr(fromPath)} to ${jsonStr(queryName(created))} but could not delete the original — remove it manually"}""",
                isError = true,
            )
        }
        ToolResult(
            """{"moved": ${jsonStr(fromPath)}, "to": ${jsonStr(queryName(created))}}""",
            isError = false,
        )
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "move failed")}}""", isError = true)
    }

    /**
     * Copies bytes through the ContentResolver instead of copyDocument():
     * the platform file providers reject that call, streaming always works.
     * The destination is created first and removed again if anything fails.
     */
    private fun copyInto(source: Uri, parent: Uri, toPath: String): Uri {
        val resolver = context.contentResolver
        val mime = queryMime(source)
        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            throw IllegalArgumentException("copying folders is not supported; copy the files one by one")
        }
        val created = DocumentsContract.createDocument(
            resolver,
            parent,
            mime.ifEmpty { "application/octet-stream" },
            leafName(toPath),
        ) ?: throw IllegalStateException("the provider refused to create the destination")
        try {
            val input = resolver.openInputStream(source)
                ?: throw IllegalStateException("cannot read the source file")
            input.use { ins ->
                val output = resolver.openOutputStream(created)
                    ?: throw IllegalStateException("cannot write the destination file")
                output.use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = ins.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_COPY_BYTES) {
                            throw IllegalArgumentException("file is larger than 32 MB; copy it manually")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw e
        }
        return created
    }

    private fun queryMime(uri: Uri): String = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else "" } ?: ""
    }.getOrDefault("")

    /**
     * Lists a folder tree up to [depth] levels deep, capped at [maxEntries].
     * Each entry carries its path relative to the granted root.
     */
    suspend fun tree(
        treeUri: Uri,
        relativePath: String = "",
        depth: Int = 2,
        maxEntries: Int = MAX_TREE_ENTRIES,
    ): ToolResult = runCatching {
        val rootId = resolveDirDocId(treeUri, relativePath)
            ?: return ToolResult(
                """{"error": "directory ${jsonStr(relativePath)} not found; paths are relative to the granted folder"}""",
                isError = true,
            )
        val out = StringBuilder("""{"root": ${jsonStr(relativePath.ifEmpty { "/" })}, "entries": [""")
        var count = 0
        var truncated = false
        data class Dir(val id: String, val path: String, val depth: Int)
        val queue = ArrayDeque(listOf(Dir(rootId, relativePath, 0)))
        while (queue.isNotEmpty() && !truncated) {
            val dir = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dir.id)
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
                    if (count >= maxEntries) {
                        truncated = true
                        break
                    }
                    val id = cursor.getString(0)
                    val name = cursor.getString(1) ?: "(unnamed)"
                    val mime = cursor.getString(2) ?: ""
                    val size = cursor.getLong(3)
                    val path = if (dir.path.isEmpty()) name else "${dir.path}/$name"
                    if (count > 0) out.append(",")
                    out.append("""{"path": ${jsonStr(path)}, "mime": ${jsonStr(mime)}, "size": $size}""")
                    count++
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR && dir.depth + 1 < depth) {
                        queue.add(Dir(id, path, dir.depth + 1))
                    }
                }
            }
        }
        out.append("], \"truncated\": $truncated}")
        ToolResult(out.toString(), isError = false)
    }.getOrElse {
        ToolResult("""{"error": ${jsonStr(it.message ?: "tree failed")}}""", isError = true)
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
        const val MAX_TREE_ENTRIES = 300
        const val MAX_COPY_BYTES = 32L * 1024 * 1024
    }
}
