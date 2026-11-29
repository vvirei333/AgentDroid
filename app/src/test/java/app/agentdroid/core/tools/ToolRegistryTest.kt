package app.agentdroid.core.tools

import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolApi
import app.agentdroid.core.model.ToolResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ToolRegistryTest {

    private class FakeTool(
        override val name: String = "weather_forecast",
        override val description: String = "Forecast.",
        override val parametersJson: String = """{"type":"object","properties":{}}""",
        override val riskLevel: RiskLevel = RiskLevel.ReadOnly,
        override val apiVersion: Int = ToolApi.VERSION,
    ) : Tool {
        override suspend fun execute(argumentsJson: String) = ToolResult("{}", false)
    }

    @Test
    fun registersAValidToolAndExposesItsSpec() {
        val registry = ToolRegistry(listOf(FakeTool()))
        assertEquals(1, registry.size)
        assertEquals("weather_forecast", registry.spec("weather_forecast")?.name)
        assertEquals("1.0.0", registry.spec("weather_forecast")?.version)
    }

    @Test
    fun rejectsDuplicateNames() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(), FakeTool()))
        }
    }

    @Test
    fun rejectsNamesOutsideApiV1() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(name = "Weather Forecast")))
        }
    }

    @Test
    fun rejectsFutureToolApi() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(apiVersion = ToolApi.VERSION + 1)))
        }
    }

    @Test
    fun rejectsSchemaThatIsNotAnObject() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(parametersJson = """{"type":"array"}""")))
        }
    }
}
