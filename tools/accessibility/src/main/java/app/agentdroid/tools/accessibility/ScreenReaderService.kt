package app.agentdroid.tools.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** One captured screen: which app/window it is, and the rendered tree. */
data class ScreenSnapshot(
    val packageName: String,
    val title: String,
    val nodeCount: Int,
    val tree: UiNode,
)

/**
 * M7 screen reader.
 *
 * The user enables it in Android Settings > Accessibility — the OS binds the
 * service, and nothing can do that on the agent's behalf. The service is
 * READ-ONLY by configuration: `canRetrieveWindowContent` only, no gestures,
 * no key events, and password fields are masked before they reach the model.
 */
class ScreenReaderService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        AccessibilityState.onConnected()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        AccessibilityState.onDisconnected()
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        AccessibilityState.onEvent()
    }

    /** Captures the active window. Call on the main thread. */
    fun capture(): ScreenSnapshot? {
        val root: AccessibilityNodeInfo = rootInActiveWindow ?: return null
        val builder = TreeBuilder()
        val tree = builder.build(root, 0) ?: return null
        val pkg = root.packageName?.toString() ?: "unknown"
        return ScreenSnapshot(
            packageName = pkg,
            title = builder.firstText ?: pkg,
            nodeCount = builder.count,
            tree = tree,
        )
    }

    /** Captures the active window from any thread, bounded by [timeoutMs]. */
    suspend fun captureAsync(timeoutMs: Long = 2_000L): ScreenSnapshot? {
        val deferred = CompletableDeferred<ScreenSnapshot?>()
        Handler(Looper.getMainLooper()).post {
            deferred.complete(runCatching { capture() }.getOrNull())
        }
        return withTimeoutOrNull(timeoutMs) { deferred.await() }
    }

    private class TreeBuilder {
        var count = 0
            private set
        var firstText: String? = null
            private set

        fun build(node: AccessibilityNodeInfo, depth: Int): UiNode? {
            if (depth > MAX_DEPTH || count >= MAX_RAW_NODES) return null
            count++
            val cls = node.className?.toString() ?: ""
            val text = node.text?.toString()
            val desc = node.contentDescription?.toString()
            if (firstText == null && !text.isNullOrBlank()) firstText = text
            val bounds = runCatching {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                "[${rect.left},${rect.top}][${rect.right},${rect.bottom}]"
            }.getOrNull()
            val children = (0 until node.childCount).mapNotNull { index ->
                runCatching { node.getChild(index) }.getOrNull()?.let { child ->
                    build(child, depth + 1)
                }
            }
            return UiNode(
                cls = cls,
                text = text,
                desc = desc,
                viewId = node.viewIdResourceName,
                clickable = node.isClickable,
                editable = node.isEditable,
                password = node.isPassword,
                scrollable = node.isScrollable,
                checked = if (node.isCheckable) node.isChecked else null,
                enabled = node.isEnabled,
                bounds = bounds,
                children = children,
            )
        }
    }

    companion object {
        private const val MAX_RAW_NODES = 600
        private const val MAX_DEPTH = 30

        @Volatile
        private var instance: ScreenReaderService? = null

        fun current(): ScreenReaderService? = instance
    }
}
