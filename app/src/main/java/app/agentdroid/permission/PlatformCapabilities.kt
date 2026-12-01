package app.agentdroid.permission

/**
 * Maps a tool to the platform capability it needs (M4/M6/M7).
 *
 * FAIL-CLOSED: a tool that is not listed here gets NO platform grant. A new
 * tool therefore cannot be auto-allowed by a persistent policy until someone
 * adds it here deliberately (TECH_DEBT #24). Kept as a pure function so the
 * ordering bugs are unit-testable (TECH_DEBT #21: `termux_run` used to be
 * matched by the file-tool branch first, so its capability switch was never
 * consulted).
 */
object PlatformCapabilities {

    /** Tools with no platform capability: the confirmation dialog is the gate. */
    private val NO_CAPABILITY_NEEDED = setOf(
        "get_device_info",
        "list_apps",
        "open_url",
        "open_app",
        "set_alarm",
        "clipboard_read",
        "clipboard_write",
        "search_web",
        "web_fetch",
        "create_calendar_event",
        "share_text",
        "open_maps",
        "get_device_status",
        "set_timer",
        "open_dialer",
        "compose_sms",
        "open_settings",
    )

    /** The capability switch a tool depends on, or null when it needs none. */
    fun capabilityFor(toolName: String): String? = when (toolName) {
        "downloads_create" -> "downloads_mediastore"
        "termux_status", "termux_run" -> "termux_enabled"
        "read_screen" -> "accessibility_enabled"
        "screen_tap", "screen_type", "screen_scroll" -> "accessibility_actions_enabled"
        else -> null
    }

    fun hasGrant(
        toolName: String,
        hasTree: Boolean,
        isCapabilityEnabled: (String) -> Boolean,
    ): Boolean = when {
        toolName.startsWith("fs_") -> hasTree
        toolName == "downloads_create" -> isCapabilityEnabled("downloads_mediastore")
        // Status only reads state; running also needs the I/O exchange directory.
        toolName == "termux_status" -> isCapabilityEnabled("termux_enabled")
        toolName == "termux_run" -> isCapabilityEnabled("termux_enabled") && hasTree
        // Screen reading, in addition to the OS accessibility service itself.
        toolName == "read_screen" -> isCapabilityEnabled("accessibility_enabled")
        // Acting on the screen is a separate, opt-in switch: reading can stay
        // on while tapping/typing remains impossible.
        toolName == "screen_tap" || toolName == "screen_type" ||
            toolName == "screen_scroll" -> isCapabilityEnabled("accessibility_actions_enabled")
        toolName in NO_CAPABILITY_NEEDED -> true
        else -> false
    }
}
