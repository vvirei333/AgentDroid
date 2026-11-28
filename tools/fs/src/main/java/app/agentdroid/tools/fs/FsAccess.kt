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
    suspend fun list(treeUri: Uri): ToolResult = runCatching {
        val dirDocId = DocumentsContract.getTreeDocumentId(treeUri)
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
            val docUri = findChild(treeUri, fileName)
                ?: return ToolResult("""{"error": "file ${jsonStr(fileName)} not found in the granted directory"}""", isError = true)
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
            // Fail if the file already exists: create, don't overwrite.
            if (findChild(treeUri, fileName) != null) {
                return ToolResult(
                    """{"error": "file ${jsonStr(fileName)} already exists"}""",
                    isError = true,
                )
            }
            val dirDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val target = DocumentsContract.buildDocumentUriUsingTree(treeUri, dirDocId)
            val docUri = DocumentsContract.createDocument(
                context.contentResolver, target, "text/plain", fileName,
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
    }
}
