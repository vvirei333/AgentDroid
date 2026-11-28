package app.agentdroid.core.model

/**
 * A tool the model may call. Execution happens on the Kotlin side (ToolHost);
 * the Rust runtime only sees the descriptor and relays the result.
 *
 * Security model (ARCHITECTURE.md §6):
 * - Execution is gated by the central Permission Manager, which lives on the
 *   platform side and is never reachable from model output.
 * - The model can only *request*; it cannot grant, extend, or bypass grants.
 */
interface Tool {
    val name: String
    val description: String
    /** JSON Schema object describing parameters. */
    val parametersJson: String
    /** Risk classification the Permission Manager enforces on. */
    val riskLevel: RiskLevel

    /** Executes the tool. Must return JSON (or an error message). */
    suspend fun execute(argumentsJson: String): ToolResult
}

data class ToolResult(val json: String, val isError: Boolean)

/** Risk classification used by the Permission Manager. */
enum class RiskLevel {
    /** Reading data: permission grant is enough. */
    ReadOnly,
    /** Changing data: logged, still automatic when granted. */
    Mutating,
    /** Sensitive: always requires explicit user confirmation. */
    Sensitive,
}
