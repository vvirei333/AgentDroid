package app.agentdroid.tools.fs

import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Negative security tests for the fs tools: without a granted SAF tree,
 * every operation must fail with an explicit error and never touch storage.
 */
@RunWith(RobolectricTestRunner::class)
class FsToolsNegativeTest {

    private val noTreeProvider: () -> android.net.Uri? = { null }

    private fun provider() = FsToolsProvider.provide(
        androidx.test.core.app.ApplicationProvider.getApplicationContext(),
        noTreeProvider,
    )

    @Test
    fun `fs_list without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_list" }
        val result = tool.execute("{}")
        assertTrue(result.isError)
        assertTrue(result.json.contains("no directory granted"))
    }

    @Test
    fun `fs_read without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_read" }
        val result = tool.execute("""{"name": "secret.txt"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("no directory granted"))
    }

    @Test
    fun `fs_create without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_create" }
        val result = tool.execute("""{"name": "agent_test.txt"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("no directory granted"))
    }

    @Test
    fun `fs_read with missing arguments fails cleanly`() = runTest {
        val tool = provider().first { it.name == "fs_read" }
        val result = tool.execute("{}")
        assertTrue(result.isError)
    }
}
