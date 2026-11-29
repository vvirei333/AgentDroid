package app.agentdroid.tools.accessibility

/** Observable-ish state of the screen reader service (UI reads it in Compose). */
object AccessibilityState {

    @Volatile
    var connected: Boolean = false
        private set

    /** Last accessibility event time — lets the UI say "the screen is live". */
    @Volatile
    var lastEventAt: Long = 0L
        private set

    fun onConnected() {
        connected = true
    }

    fun onDisconnected() {
        connected = false
    }

    fun onEvent() {
        lastEventAt = System.currentTimeMillis()
    }
}
