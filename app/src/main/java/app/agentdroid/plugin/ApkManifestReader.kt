package app.agentdroid.plugin

import app.agentdroid.core.model.ToolApi
import app.agentdroid.plugin.api.PluginProtocol
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

class PluginReadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Reads the manifest asset from an APK without loading any plugin code. */
object ApkManifestReader {

    const val ASSET_PATH = PluginProtocol.MANIFEST_ASSET
    const val MAX_BYTES = ToolApi.MAX_MANIFEST_LENGTH

    fun read(apkPath: String): String {
        val file = File(apkPath)
        if (!file.isFile) throw PluginReadException("APK not found")
        return try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry(ASSET_PATH)
                    ?: throw PluginReadException("missing $ASSET_PATH")
                if (entry.isDirectory) throw PluginReadException("$ASSET_PATH is a directory")
                if (entry.size > MAX_BYTES) {
                    throw PluginReadException("manifest is larger than $MAX_BYTES bytes")
                }
                val bytes = zip.getInputStream(entry).use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) {
                            throw PluginReadException("manifest is larger than $MAX_BYTES bytes")
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                try {
                    decoder.decode(ByteBuffer.wrap(bytes)).toString()
                } catch (e: CharacterCodingException) {
                    throw PluginReadException("manifest is not valid UTF-8", e)
                }
            }
        } catch (e: PluginReadException) {
            throw e
        } catch (e: Exception) {
            throw PluginReadException("cannot read APK: ${e.message}", e)
        }
    }
}
