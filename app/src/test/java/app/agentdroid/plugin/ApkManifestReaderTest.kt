package app.agentdroid.plugin

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkManifestReaderTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun readsTheManifestAsset() {
        val path = apk(ApkManifestReader.ASSET_PATH, """{"ok":true}""".toByteArray())
        assertEquals("""{"ok":true}""", ApkManifestReader.read(path))
    }

    @Test
    fun rejectsApkWithoutTheAsset() {
        val path = apk("classes.dex", byteArrayOf(1, 2, 3))
        val error = assertThrows(PluginReadException::class.java) { ApkManifestReader.read(path) }
        assertEquals(true, error.message!!.contains("missing"))
    }

    @Test
    fun rejectsInvalidUtf8() {
        val path = apk(ApkManifestReader.ASSET_PATH, byteArrayOf(0xC3.toByte(), 0x28))
        val error = assertThrows(PluginReadException::class.java) { ApkManifestReader.read(path) }
        assertEquals(true, error.message!!.contains("UTF-8"))
    }

    @Test
    fun rejectsOversizedManifest() {
        val bytes = ByteArray(ApkManifestReader.MAX_BYTES + 1) { 'a'.code.toByte() }
        val path = apk(ApkManifestReader.ASSET_PATH, bytes)
        val error = assertThrows(PluginReadException::class.java) { ApkManifestReader.read(path) }
        assertEquals(true, error.message!!.contains("larger than"))
    }

    private fun apk(entryName: String, bytes: ByteArray): String {
        val file: File = folder.newFile("plugin.apk")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(entryName))
            zip.write(bytes)
            zip.closeEntry()
        }
        return file.absolutePath
    }
}
