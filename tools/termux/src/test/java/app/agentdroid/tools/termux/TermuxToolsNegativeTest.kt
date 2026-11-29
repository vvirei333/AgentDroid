package app.agentdroid.tools.termux

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Negative tests: termux tools must refuse cleanly when the platform
 * preconditions (capability switch, granted tree, Termux installed) are
 * missing. These paths run before any intent is sent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TermuxToolsNegativeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val noTree: () -> android.net.Uri? = { null }

    @Test
    fun `termux_run without a granted tree refuses`() = runTest {
        val tool = TermuxRunTool(context).apply {
            access = app.agentdroid.tools.fs.FsAccess(context)
            grantedTree = noTree
            isTermuxEnabled = { true }
        }
        val result = tool.execute("""{"op":"uname","args":[]}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("no directory granted"))
    }

    @Test
    fun `termux_run with capability disabled refuses`() = runTest {
        val tool = TermuxRunTool(context).apply {
            access = app.agentdroid.tools.fs.FsAccess(context)
            grantedTree = { android.net.Uri.parse("content://x/tree/y") }
            isTermuxEnabled = { false }
        }
        val result = tool.execute("""{"op":"uname","args":[]}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("Termux capability is disabled"))
    }

    @Test
    fun `termux_run with Termux absent refuses`() = runTest {
        // Robolectric has no com.termux package installed.
        val tool = TermuxRunTool(context).apply {
            access = app.agentdroid.tools.fs.FsAccess(context)
            grantedTree = { android.net.Uri.parse("content://x/tree/y") }
            isTermuxEnabled = { true }
        }
        val result = tool.execute("""{"op":"uname","args":[]}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("Termux is not installed"))
    }

    @Test
    fun `allowlist rejection happens before any precondition side effects`() = runTest {
        val tool = TermuxRunTool(context).apply {
            access = app.agentdroid.tools.fs.FsAccess(context)
            grantedTree = { android.net.Uri.parse("content://x/tree/y") }
            isTermuxEnabled = { true }
        }
        val result = tool.execute("""{"op":"rm","args":["-rf","/"]}""")
        assertTrue(result.isError)
        assertTrue(result.json.contains("not in the allowlist"))
    }

    @Test
    fun `termux_status reports absent installation without error`() = runTest {
        val tool = TermuxStatusTool(context).apply {
            access = app.agentdroid.tools.fs.FsAccess(context)
            grantedTree = noTree
            isTermuxEnabled = { false }
        }
        val result = tool.execute("{}")
        // Status is informational: NOT an error even when absent.
        assertTrue(!result.isError)
        assertTrue(result.json.contains("\"termux_installed\":false"))
        assertTrue(result.json.contains("Install Termux"))
    }
}
