package app.agentdroid

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.agentdroid.plugin.InstalledPluginPackageSource
import app.agentdroid.plugin.LoadedPlugin
import app.agentdroid.plugin.PluginClient
import app.agentdroid.plugin.PluginGrants
import app.agentdroid.plugin.PluginLoadResult
import app.agentdroid.plugin.PluginLoader
import app.agentdroid.plugin.PluginRuntime
import app.agentdroid.plugin.PluginTool
import app.agentdroid.plugin.PluginTrustStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real bind + IPC against the sample plugin APK (installed by CI/local script). */
@RunWith(AndroidJUnit4::class)
class PluginExecutionInstrumentedTest {

    @Test
    fun executesSamplePluginOverBoundService() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = InstalledPluginPackageSource(context)
        val pkg = source.load(SAMPLE_PACKAGE)
        assumeTrue("sample echo plugin is not installed", pkg != null)

        val loader = PluginLoader(
            source = source,
            trustStore = PluginTrustStore.of(pkg!!.signerDigests),
            currentAgentVersion = BuildConfig.VERSION_NAME,
        )
        val result = loader.load(SAMPLE_PACKAGE)
        assumeTrue("sample plugin rejected: $result", result is PluginLoadResult.Loaded)
        val plugin: LoadedPlugin = (result as PluginLoadResult.Loaded).plugin

        val toolResult = PluginClient(context).execute(
            plugin,
            "echo_say",
            """{"text":"device"}""",
        )
        assertFalse(toolResult.json, toolResult.isError)
        val payload = JSONObject(toolResult.json)
        assertEquals("device", payload.getString("echo"))
        assertEquals(6, payload.getInt("length"))
    }

    @Test
    fun grantsAndBuildsTheToolFromTheRuntime() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "sample echo plugin is not installed",
            InstalledPluginPackageSource(context).load(SAMPLE_PACKAGE) != null,
        )
        val runtime = PluginRuntime(context)
        try {
            assertTrue("runtime refused to enable the sample", runtime.enable(SAMPLE_PACKAGE))
            val tool = runtime.tools()
                .filterIsInstance<PluginTool>()
                .firstOrNull { it.name == "echo_say" }
            assertTrue("echo_say was not registered", tool != null)
            val result = tool!!.execute("""{"text":"granted"}""")
            assertFalse(result.json, result.isError)
            assertEquals("granted", JSONObject(result.json).getString("echo"))
        } finally {
            runtime.disable(SAMPLE_PACKAGE)
        }
    }

    @Test
    fun refusesAStaleToolAfterThePluginIsDisabled() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "sample echo plugin is not installed",
            InstalledPluginPackageSource(context).load(SAMPLE_PACKAGE) != null,
        )
        val runtime = PluginRuntime(context)
        try {
            assertTrue("runtime refused to enable the sample", runtime.enable(SAMPLE_PACKAGE))
            val tool = runtime.tools()
                .filterIsInstance<PluginTool>()
                .firstOrNull { it.name == "echo_say" }
            assertTrue("echo_say was not registered", tool != null)

            runtime.disable(SAMPLE_PACKAGE)
            val result = tool!!.execute("""{"text":"stale"}""")
            assertTrue("a disabled plugin must not execute through a stale tool", result.isError)
        } finally {
            runtime.disable(SAMPLE_PACKAGE)
        }
    }

    @Test
    fun reportsAChangedSignerWithoutHidingTheCandidate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "sample echo plugin is not installed",
            InstalledPluginPackageSource(context).load(SAMPLE_PACKAGE) != null,
        )
        val grants = PluginGrants(context)
        grants.enable(SAMPLE_PACKAGE, setOf("00".repeat(32)))
        try {
            val entry = PluginRuntime(context).installed()
                .firstOrNull { it.packageName == SAMPLE_PACKAGE }
            assertTrue("sample plugin was not discovered", entry != null)
            assertTrue("grant should still be listed", entry!!.enabled)
            assertTrue("signer change was not flagged", entry.signerChanged)
            assertTrue("candidate must stay visible for review", entry.candidate != null)
        } finally {
            grants.disable(SAMPLE_PACKAGE)
        }
    }

    private companion object {
        const val SAMPLE_PACKAGE = "app.agentdroid.sample.echo"
    }
}
