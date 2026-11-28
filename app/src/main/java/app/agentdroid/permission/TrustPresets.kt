package app.agentdroid.permission

/**
 * Batch trust presets (M5).
 *
 * RULES:
 * - A preset is an EXPLICIT list of (tool → grant) mappings — never a
 *   wildcard "allow everything".
 * - Sensitive-risk tools can never receive ALLOW_PERSISTENT from a preset;
 *   the Permission Manager's evaluate() enforces that regardless of policy.
 * - The UI must render the full preview (tool → grant lines) before apply.
 */
enum class Preset { CONSERVATIVE, BALANCED, ADVANCED }

object TrustPresets {

    /** All tools a preset covers, with the grant each preset assigns. */
    fun policies(preset: Preset, tools: List<String>): List<Pair<String, Grant>> =
        tools.map { tool -> tool to grantFor(preset, tool) }.filter { it.second != Grant.ASK }

    private fun grantFor(preset: Preset, tool: String): Grant = when (preset) {
        Preset.CONSERVATIVE -> when {
            // Read-only tools get persistent grants; everything else stays ASK.
            tool == "get_device_info" || tool == "fs_list" || tool == "fs_read" -> Grant.ALLOW_PERSISTENT
            else -> Grant.ASK
        }
        Preset.BALANCED -> when {
            tool == "downloads_create" -> Grant.ASK // new-ish capability: ask first
            else -> Grant.ALLOW_PERSISTENT
        }
        Preset.ADVANCED -> Grant.ALLOW_PERSISTENT
    }

    fun describe(preset: Preset): String = when (preset) {
        Preset.CONSERVATIVE ->
            "Read-only tools run autonomously; anything that writes requires confirmation."
        Preset.BALANCED ->
            "Read and write tools run autonomously inside granted scopes; " +
                "new capabilities ask first. Sensitive actions always confirm."
        Preset.ADVANCED ->
            "All non-sensitive tools run autonomously inside granted scopes. " +
                "Sensitive actions always confirm."
    }
}
