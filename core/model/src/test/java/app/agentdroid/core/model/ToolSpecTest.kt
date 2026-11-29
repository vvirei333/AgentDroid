package app.agentdroid.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSpecTest {

    private fun spec(
        name: String = "weather_forecast",
        version: String = "1.0.0",
        apiVersion: Int = ToolApi.VERSION,
        description: String = "Forecast for a city.",
        parameters: String = """{"type":"object","properties":{}}""",
    ) = ToolSpec(
        apiVersion = apiVersion,
        name = name,
        version = version,
        description = description,
        parametersJson = parameters,
        riskLevel = RiskLevel.ReadOnly,
    )

    @Test
    fun validSpecHasNoErrors() {
        assertTrue(spec().validate().isEmpty())
    }

    @Test
    fun nameRulesFollowApiV1() {
        assertTrue(ToolApi.isValidToolName("open_url"))
        assertTrue(ToolApi.isValidToolName("fs_tree"))
        assertTrue(!ToolApi.isValidToolName("OpenUrl"))
        assertTrue(!ToolApi.isValidToolName("x"))
        assertTrue(!ToolApi.isValidToolName("open-url"))
    }

    @Test
    fun versionMustBeSemver() {
        assertTrue(ToolApi.isValidVersion("1.0.0"))
        assertTrue(!ToolApi.isValidVersion("1.0"))
        assertTrue(!ToolApi.isValidVersion("v1.0.0"))
    }

    @Test
    fun compareVersionsIsNumeric() {
        assertEquals(0, ToolApi.compareVersions("1.2.3", "1.2.3"))
        assertEquals(-1, ToolApi.compareVersions("0.1.9", "0.2.0"))
        assertEquals(1, ToolApi.compareVersions("1.10.0", "1.9.9"))
        assertEquals(-1, ToolApi.compareVersions("0.1.9", "10.0.0"))
        assertThrows(IllegalArgumentException::class.java) {
            ToolApi.compareVersions("1.0", "1.0.0")
        }
    }

    @Test
    fun incompatibleApiVersionIsRejected() {
        val errors = spec(apiVersion = ToolApi.VERSION + 1).validate()
        assertEquals(1, errors.size)
        assertTrue(errors.single().contains("unsupported tool api version"))
    }

    @Test
    fun badNameAndVersionAreReported() {
        val errors = spec(name = "Bad Name", version = "1.0").validate()
        assertTrue(errors.any { it.contains("invalid tool name") })
        assertTrue(errors.any { it.contains("invalid tool version") })
    }

    @Test
    fun pluginManifestRequiresPrefixAndUniqueNames() {
        val manifest = PluginManifest(
            plugin = PluginIdentity(
                id = "com.example.weather",
                version = "1.0.0",
                name = "Weather",
                toolPrefix = "weather_",
            ),
            tools = listOf(spec(), spec(name = "weather_forecast")),
        )
        val errors = manifest.validate()
        assertTrue(errors.any { it.contains("duplicate tool name") })
    }

    @Test
    fun pluginToolMustMatchPrefix() {
        val manifest = PluginManifest(
            plugin = PluginIdentity(
                id = "com.example.weather",
                version = "1.0.0",
                name = "Weather",
                toolPrefix = "weather_",
            ),
            tools = listOf(spec(name = "other_forecast")),
        )
        assertTrue(manifest.validate().any { it.contains("does not start with prefix") })
    }
}
