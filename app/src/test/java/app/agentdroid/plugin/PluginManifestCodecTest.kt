package app.agentdroid.plugin

import app.agentdroid.core.model.PluginIdentity
import app.agentdroid.core.model.PluginManifest
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.TargetKind
import app.agentdroid.core.model.ToolSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PluginManifestCodecTest {

    private val valid = """
        {
          "manifest_version": 1,
          "api_version": 1,
          "plugin": {
            "id": "com.example.weather",
            "version": "1.0.0",
            "name": "Weather",
            "description": "Forecasts for the agent.",
            "min_agent_version": "0.1.9",
            "tool_prefix": "weather_"
          },
          "tools": [
            {
              "name": "weather_forecast",
              "version": "1.0.0",
              "description": "Forecast for a city.",
              "risk": "read_only",
              "target": "none",
              "capabilities": ["network"],
              "parameters": {
                "type": "object",
                "properties": { "city": { "type": "string" } },
                "required": ["city"]
              }
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesAValidManifest() {
        val manifest = PluginManifestCodec.parse(valid)
        assertEquals("com.example.weather", manifest.plugin.id)
        assertEquals("weather_", manifest.plugin.toolPrefix)
        assertEquals(1, manifest.tools.size)
        val tool = manifest.tools.single()
        assertEquals("weather_forecast", tool.name)
        assertEquals(RiskLevel.ReadOnly, tool.riskLevel)
        assertEquals(TargetKind.NONE, tool.targetKind)
        assertEquals(setOf("network"), tool.capabilities)
    }

    @Test
    fun encodeRoundTrips() {
        val parsed = PluginManifestCodec.parse(valid)
        val encoded = PluginManifestCodec.encode(parsed)
        assertEquals(parsed, PluginManifestCodec.parse(encoded))
    }

    @Test
    fun rejectsFutureApiVersion() {
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(valid.replace("\"api_version\": 1", "\"api_version\": 2"))
        }
        assertTrue(error.message!!.contains("unsupported api_version"))
    }

    @Test
    fun rejectsExtremelyNestedJsonBeforeParsing() {
        val deep = "{\"api_version\":1,\"x\":" + "[".repeat(100) + "]".repeat(100) + "}"
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(deep)
        }
        assertTrue(error.message!!.contains("nested too deeply"))
    }

    @Test
    fun rejectsFractionalApiVersion() {
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(valid.replace("\"api_version\": 1", "\"api_version\": 1.5"))
        }
        assertTrue(error.message!!.contains("must be an integer"))
    }

    @Test
    fun rejectsDuplicateToolNames() {
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(valid.replace("\"tools\": [", "\"tools\": [" + toolJson() + ","))
        }
        assertTrue(error.message!!.contains("duplicate tool name"))
    }

    @Test
    fun rejectsToolOutsideTheDeclaredPrefix() {
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(valid.replace("weather_forecast", "other_forecast"))
        }
        assertTrue(error.message!!.contains("does not start with prefix"))
    }

    @Test
    fun rejectsNonObjectParameters() {
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(valid.replace(parameters(), "\"parameters\": \"not-a-schema\""))
        }
        assertTrue(error.message!!.contains("parameters"))
    }

    @Test
    fun rejectsUnknownRisk() {
        val error = assertThrows(ManifestFormatException::class.java) {
            PluginManifestCodec.parse(valid.replace("\"read_only\"", "\"dangerous\""))
        }
        assertTrue(error.message!!.contains("unknown risk"))
    }

    @Test
    fun encodeRejectsInvalidManifest() {
        val manifest = PluginManifest(
            plugin = PluginIdentity("com.example.weather", "1.0.0", "Weather", toolPrefix = "weather_"),
            tools = listOf(
                ToolSpec(
                    name = "other_forecast",
                    description = "x",
                    parametersJson = """{"type":"object"}""",
                    riskLevel = RiskLevel.ReadOnly,
                ),
            ),
        )
        assertThrows(ManifestFormatException::class.java) { PluginManifestCodec.encode(manifest) }
    }

    private fun toolJson(): String = """
        {
          "name": "weather_forecast",
          "version": "1.0.0",
          "description": "Forecast for a city.",
          "risk": "read_only",
          "parameters": { "type": "object", "properties": {} }
        }
    """.trimIndent()

    private fun parameters(): String = """
        "parameters": {
                "type": "object",
                "properties": { "city": { "type": "string" } },
                "required": ["city"]
              }
    """.trimIndent()
}
