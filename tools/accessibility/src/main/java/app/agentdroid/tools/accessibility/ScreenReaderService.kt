package app.agentdroid.tools.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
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
 * configured for `canRetrieveWindowContent` only: no gesture injection, no
 * key events. Password fields are masked before they reach the model.
 *
 * Screen ACTIONS (tap / type / scroll) are node actions, not gestures, and
 * require a second, separate capability switch in the app. Each call still
 * passes the Permission Manager: taps and typing are Sensitive (a live dialog
 * per target), scrolling is Mutating.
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

    // ---- Screen actions (opt-in: needs canRetrieveWindowContent only) ----

    /** Taps the element whose visible text/description matches [query]. */
    suspend fun tapAsync(query: String, index: Int, timeoutMs: Long = 3_000L): ActionResult =
        runAction(timeoutMs) { tap(query, index) }

    /** Replaces the text of the editable field matching [field] (or the only one). */
    suspend fun typeAsync(field: String, value: String, timeoutMs: Long = 3_000L): ActionResult =
        runAction(timeoutMs) { type(field, value) }

    /** Scrolls the first scrollable container; direction is "up" or "down". */
    suspend fun scrollAsync(direction: String, timeoutMs: Long = 3_000L): ActionResult =
        runAction(timeoutMs) { scroll(direction) }

    private suspend fun runAction(timeoutMs: Long, block: () -> ActionResult): ActionResult {
        val deferred = CompletableDeferred<ActionResult>()
        Handler(Looper.getMainLooper()).post {
            deferred.complete(
                runCatching(block).getOrElse {
                    ActionResult(false, null, "the screen action failed unexpectedly")
                },
            )
        }
        return withTimeoutOrNull(timeoutMs) { deferred.await() }
            ?: ActionResult(false, null, "the screen did not respond in time")
    }

    private data class Hit(val label: String, val node: AccessibilityNodeInfo)

    private fun tap(query: String, index: Int): ActionResult {
        val root = rootInActiveWindow
            ?: return ActionResult(false, null, NO_WINDOW)
        val hits = matches(root, query)
        if (hits.isEmpty()) {
            return ActionResult(
                false,
                null,
                "nothing on screen matches \"$query\"; call read_screen to see the current elements",
            )
        }
        val hit = hits.getOrNull(index)
            ?: return ActionResult(
                false,
                null,
                "only ${hits.size} element(s) match \"$query\"; index $index is out of range",
            )
        val target = clickableSelfOrAncestor(hit.node)
            ?: return ActionResult(false, hit.label, "\"${hit.label}\" is not tappable")
        return if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            ActionResult(true, hit.label, "tapped \"${hit.label}\"")
        } else {
            ActionResult(false, hit.label, "the app refused the tap on \"${hit.label}\"")
        }
    }

    private fun type(field: String, value: String): ActionResult {
        val root = rootInActiveWindow
            ?: return ActionResult(false, null, NO_WINDOW)
        val fields = editableNodes(root)
        if (fields.isEmpty()) {
            return ActionResult(
                false,
                null,
                "the screen has no editable field; call read_screen first",
            )
        }
        val chosen = when {
            field.isBlank() && fields.size == 1 -> fields.first()
            field.isBlank() -> return ActionResult(
                false,
                null,
                "several editable fields are on screen; pass the field label",
            )
            else -> fields.firstOrNull { NodeMatch.score(it.label, field) > 0 }
                ?: return ActionResult(
                    false,
                    null,
                    "no editable field matches \"$field\"; call read_screen",
                )
        }
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                value,
            )
        }
        val ok = chosen.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            ActionResult(true, chosen.label, "typed into \"${chosen.label}\"")
        } else {
            ActionResult(false, chosen.label, "the app refused text input in \"${chosen.label}\"")
        }
    }

    private fun scroll(direction: String): ActionResult {
        val root = rootInActiveWindow
            ?: return ActionResult(false, null, NO_WINDOW)
        val scrollable = firstScrollable(root)
            ?: return ActionResult(false, null, "nothing on this screen can scroll")
        val backwards = direction.equals("up", ignoreCase = true)
        val action = if (backwards) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        val label = NodeMatch.labelOf(scrollable.text?.toString(), scrollable.contentDescription?.toString())
        return if (scrollable.performAction(action)) {
            ActionResult(true, label, "scrolled ${if (backwards) "up" else "down"}")
        } else {
            ActionResult(false, label, "the screen is already at its edge")
        }
    }

    /** All nodes whose text/description matches, best score first, no dupes. */
    private fun matches(root: AccessibilityNodeInfo, query: String): List<Hit> {
        val found = mutableListOf<Pair<Int, Hit>>()
        val seen = mutableSetOf<String>()

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || found.size >= MAX_HITS) return
            val label = NodeMatch.labelOf(node.text?.toString(), node.contentDescription?.toString())
            if (label != null) {
                val score = NodeMatch.score(label, query)
                if (score > 0) {
                    val key = label.lowercase() + "@" + boundsOf(node)
                    if (seen.add(key)) found += score to Hit(label, node)
                }
            }
            for (i in 0 until node.childCount) {
                runCatching { node.getChild(i) }.getOrNull()?.let { visit(it, depth + 1) }
            }
        }

        visit(root, 0)
        return found.sortedByDescending { it.first }.map { it.second }
    }

    /** Editable fields, matched by visible text, hint, description or view id. */
    private fun editableNodes(root: AccessibilityNodeInfo): List<Hit> {
        val out = mutableListOf<Hit>()

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_HITS) return
            if (node.isEditable) {
                val hint = runCatching { node.hintText?.toString() }.getOrNull()
                val label = NodeMatch.labelOf(node.text?.toString(), hint ?: node.contentDescription?.toString())
                val id = node.viewIdResourceName?.substringAfterLast('/')
                val finalLabel = label ?: id ?: "field"
                out += Hit(finalLabel, node)
            }
            for (i in 0 until node.childCount) {
                runCatching { node.getChild(i) }.getOrNull()?.let { visit(it, depth + 1) }
            }
        }

        visit(root, 0)
        return out
    }

    private fun clickableSelfOrAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 8) {
            if (current.isClickable && current.isEnabled) return current
            current = runCatching { current.parent }.getOrNull()
            depth++
        }
        return null
    }

    private fun firstScrollable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (found != null || depth > MAX_DEPTH) return
            if (node.isScrollable && node.isEnabled) {
                found = node
                return
            }
            for (i in 0 until node.childCount) {
                runCatching { node.getChild(i) }.getOrNull()?.let { visit(it, depth + 1) }
            }
        }

        visit(root, 0)
        return found
    }

    private fun boundsOf(node: AccessibilityNodeInfo): String =
        runCatching {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            "${rect.left},${rect.top},${rect.right},${rect.bottom}"
        }.getOrDefault("")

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
        private const val MAX_HITS = 20
        private const val NO_WINDOW = "no active window to act on — the screen may be locked"

        @Volatile
        private var instance: ScreenReaderService? = null

        fun current(): ScreenReaderService? = instance
    }
}
