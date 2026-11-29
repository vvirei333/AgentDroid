package app.agentdroid.plugin

import app.agentdroid.core.model.PluginIdentity
import app.agentdroid.core.model.PluginManifest
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.ToolSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PluginLoaderTest {

    private val signer = "ab".repeat(32)
    private val packageName = "com.example.weather"

    private class FakeSource(var pkg: PluginPackage?) : PluginPackageSource {
        override fun load(packageName: String): PluginPackage? = pkg
    }

    private fun manifest(
        id: String = "com.example.weather",
        version: String = "1.0.0",
        minAgent: String = "0.1.9",
    ) = PluginManifest(
        plugin = PluginIdentity(
            id = id,
            version = version,
            name = "Weather",
            minAgentVersion = minAgent,
            toolPrefix = "weather_",
        ),
        tools = listOf(
            ToolSpec(
                name = "weather_forecast",
                description = "Forecast.",
                parametersJson = """{"type":"object","properties":{}}""",
                riskLevel = RiskLevel.ReadOnly,
            ),
        ),
    )

    private fun pkg(version: String = "1.0.0") = PluginPackage(
        packageName = packageName,
        versionName = version,
        versionCode = 1,
        apkPath = "/tmp/plugin.apk",
        signerDigests = setOf(signer),
    )

    private fun loader(
        source: PluginPackageSource,
        trust: PluginTrustStore = PluginTrustStore.of(listOf(signer)),
        current: String = "0.1.9",
        raw: String = PluginManifestCodec.encode(manifest()),
    ) = PluginLoader(source, trust, current) { raw }

    @Test
    fun loadsATrustedMatchingPlugin() {
        val result = loader(FakeSource(pkg())).load(packageName)
        assertTrue(result is PluginLoadResult.Loaded)
        val plugin = (result as PluginLoadResult.Loaded).plugin
        assertEquals(packageName, plugin.packageName)
        assertEquals("1.0.0", plugin.versionName)
        assertEquals("weather_forecast", plugin.manifest.tools.single().name)
    }

    @Test
    fun rejectsDebuggablePlugin() {
        val pkg = pkg().copy(debuggable = true)
        assertRejected(loader(FakeSource(pkg)).load(packageName), "debuggable")
    }

    @Test
    fun inspectShowsAnUntrustedCandidate() {
        val loaded = loader(FakeSource(pkg()), trust = PluginTrustStore.EMPTY)
        val inspected = loaded.inspect(packageName)
        assertTrue(inspected is PluginInspectResult.Inspected)
        assertEquals(
            signer,
            (inspected as PluginInspectResult.Inspected).candidate.signerDigests.single(),
        )
    }

    @Test
    fun rejectsUnknownSigner() {
        val result = loader(FakeSource(pkg()), trust = PluginTrustStore.EMPTY).load(packageName)
        assertRejected(result, "not trusted")
    }

    @Test
    fun rejectsManifestForAnotherPackage() {
        val raw = PluginManifestCodec.encode(manifest(id = "com.example.other"))
        val result = loader(FakeSource(pkg()), raw = raw).load(packageName)
        assertRejected(result, "does not match package")
    }

    @Test
    fun rejectsVersionDriftBetweenApkAndManifest() {
        val result = loader(FakeSource(pkg(version = "1.0.1"))).load(packageName)
        assertRejected(result, "does not match package version")
    }

    @Test
    fun rejectsPluginThatNeedsANewerAgent() {
        val result = loader(
            FakeSource(pkg()),
            current = "0.1.8",
            raw = PluginManifestCodec.encode(manifest(minAgent = "0.1.9")),
        ).load(packageName)
        assertRejected(result, "requires AgentDroid")
    }

    @Test
    fun rejectsBrokenManifest() {
        assertRejected(loader(FakeSource(pkg()), raw = "{}").load(packageName), "invalid manifest")
    }

    @Test
    fun rejectsMissingPackage() {
        assertRejected(loader(FakeSource(null)).load(packageName), "not installed")
    }

    private fun assertRejected(result: PluginLoadResult, expected: String) {
        assertTrue(result is PluginLoadResult.Rejected)
        val reason = (result as PluginLoadResult.Rejected).reason
        assertTrue("reason was: $reason", reason.contains(expected))
    }
}
