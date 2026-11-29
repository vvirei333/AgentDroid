package app.agentdroid.tools.fs

import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Negative security tests for the fs tools: without a granted SAF tree,
 * every operation must fail with an explicit error and never touch storage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FsToolsNegativeTest {

    private val noTreeProvider: () -> android.net.Uri? = { null }

    private fun provider() = FsToolsProvider.provide(
        androidx.test.core.app.ApplicationProvider.getApplicationContext(),
        noTreeProvider,
        { null },
    )

    @Test
    fun `fs_list without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_list" }
        val result = tool.execute("{}")
        assertTrue(result.isError)
        assertTrue(result.json.contains("not granted"))
    }

    @Test
    fun `fs_read without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_read" }
        val result = tool.execute("""{"name": "secret.txt"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("not granted"))
    }

    @Test
    fun `fs_create without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_create" }
        val result = tool.execute("""{"name": "agent_test.txt"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("not granted"))
    }

    @Test
    fun `fs_delete without a granted tree returns an error`() = runTest {
        val tool = provider().first { it.name == "fs_delete" }
        val result = tool.execute("""{"name": "old.txt"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("not granted"))
    }

    @Test
    fun `fs_rename and fs_mkdir without a tree return errors`() = runTest {
        val rename = provider().first { it.name == "fs_rename" }
        val moved = rename.execute("""{"name": "a.txt", "to": "b.txt"}""")
        assertTrue(moved.isError)
        assertTrue(moved.json.contains("not granted"))
        val mkdir = provider().first { it.name == "fs_mkdir" }
        val dir = mkdir.execute("""{"name": "notes"}""")
        assertTrue(dir.isError)
        assertTrue(dir.json.contains("not granted"))
    }

    @Test
    fun `fs_delete rejects traversal but accepts a relative subpath`() = runTest {
        val tool = provider().first { it.name == "fs_delete" }
        listOf("../secret.txt", "..", ".", "").forEach { path ->
            val result = tool.execute("""{"path": "$path"}""")
            assertTrue("must reject '$path'", result.isError)
            assertTrue(result.json.contains("path") || result.json.contains("missing"))
        }
        // A subpath is a legitimate file name now; without a granted tree it
        // fails on the missing grant, not on the name.
        val subpath = tool.execute("""{"path": "probe/old.txt"}""")
        assertTrue(subpath.isError)
        assertTrue(subpath.json.contains("not granted"))
    }

    @Test
    fun `fs_delete rejects an overlong name`() = runTest {
        val tool = provider().first { it.name == "fs_delete" }
        val result = tool.execute("""{"name": "${"a".repeat(121)}"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("longer than"))
    }

    @Test
    fun `fs tools reject paths that try to leave the granted folder`() = runTest {
        listOf("../secret.txt", "/sdcard/secret.txt", "a/../../b", "a//b", "a\\b").forEach { path ->
            val create = provider().first { it.name == "fs_create" }
            val result = create.execute("""{"path": "$path", "content": "x"}""")
            assertTrue("must reject '$path'", result.isError)
        }
    }

    @Test
    fun `fs list still accepts the older name argument`() = runTest {
        val tool = provider().first { it.name == "fs_list" }
        val result = tool.execute("""{"name": "../x"}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("not granted"))
    }

    @Test
    fun `fs_copy_fs_move_and_fs_tree without a tree return errors`() = runTest {
        val tools = provider()
        val copy = tools.first { it.name == "fs_copy" }
        val copied = copy.execute("""{"path": "a.txt", "to": "backup/a.txt"}""")
        assertTrue(copied.isError)
        assertTrue(copied.json.contains("not granted"))
        val move = tools.first { it.name == "fs_move" }
        val moved = move.execute("""{"path": "a.txt", "to": "backup/a.txt"}""")
        assertTrue(moved.isError)
        assertTrue(moved.json.contains("not granted"))
        val tree = tools.first { it.name == "fs_tree" }
        val listed = tree.execute("""{"depth": 3}""")
        assertTrue(listed.isError)
        assertTrue(listed.json.contains("not granted"))
    }

    @Test
    fun `copy and move validate both paths`() = runTest {
        val tools = provider()
        listOf("fs_copy", "fs_move").forEach { name ->
            val tool = tools.first { it.name == name }
            val traversal = tool.execute("""{"path": "../a.txt", "to": "b.txt"}""")
            assertTrue("$name must reject .. in path", traversal.isError)
            val absolute = tool.execute("""{"path": "a.txt", "to": "/sdcard/b.txt"}""")
            assertTrue("$name must reject an absolute destination", absolute.isError)
            val missing = tool.execute("""{"path": "a.txt"}""")
            assertTrue("$name must require to", missing.isError)
        }
    }

    @Test
    fun `fs_tree rejects a traversing start path`() = runTest {
        val tool = provider().first { it.name == "fs_tree" }
        val result = tool.execute("""{"path": "../"}""")
        assertTrue(result.isError)
    }

    @Test
    fun `fs_read with missing arguments fails cleanly`() = runTest {
        val tool = provider().first { it.name == "fs_read" }
        val result = tool.execute("{}")
        assertTrue(result.isError)
    }
}
