package app.agentdroid.tools.accessibility

/**
 * One UI element as the accessibility API exposes it.
 *
 * Platform-free on purpose: the renderer below is a pure function, so it can
 * be unit-tested without an emulator or Robolectric.
 */
data class UiNode(
    val cls: String,
    val text: String? = null,
    val desc: String? = null,
    val viewId: String? = null,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val password: Boolean = false,
    val scrollable: Boolean = false,
    val checked: Boolean? = null,
    val enabled: Boolean = true,
    val bounds: String? = null,
    val children: List<UiNode> = emptyList(),
)

/**
 * Turns a UI tree into the compact text the model sees.
 *
 * Rules that protect the user:
 * - password fields never contribute their content (masked),
 * - every string is truncated and whitespace-collapsed (prompt-injection
 *   surface and token cost),
 * - the number of printed nodes is capped, so a pathological hierarchy
 *   cannot blow up the request.
 */
object ScreenTree {

    const val MAX_NODES = 200
    const val MAX_TEXT = 120
    private const val MAX_DEPTH = 24

    fun render(root: UiNode, maxNodes: Int = MAX_NODES): String {
        val out = StringBuilder()
        var printed = 0
        var truncated = false

        fun visit(node: UiNode, depth: Int) {
            if (depth > MAX_DEPTH) {
                truncated = true
                return
            }
            val interesting = isInteresting(node)
            if (interesting) {
                if (printed >= maxNodes) {
                    truncated = true
                } else {
                    out.append("  ".repeat(depth))
                    out.append(describe(node))
                    out.append('\n')
                    printed++
                }
            }
            node.children.forEach { child ->
                visit(child, if (interesting) depth + 1 else depth)
            }
        }

        visit(root, 0)
        if (out.isEmpty()) return "(no readable UI elements)"
        if (truncated) {
            out.append("… more elements not shown (limit ")
            out.append(maxNodes)
            out.append(" nodes)\n")
        }
        return out.toString().trimEnd('\n')
    }

    /** Nodes without any readable or actionable property are containers only. */
    private fun isInteresting(node: UiNode): Boolean =
        !node.text.isNullOrBlank() ||
            !node.desc.isNullOrBlank() ||
            node.viewId != null ||
            node.clickable ||
            node.editable ||
            node.scrollable

    private fun describe(node: UiNode): String {
        val parts = mutableListOf(simpleClass(node.cls))
        val body = when {
            node.password -> "<password field>"
            else -> clean(node.text)
        }
        body?.let { parts.add("\"" + it + "\"") }
        clean(node.desc)?.let { if (it != body) parts.add("desc=\"" + it + "\"") }
        node.viewId?.let { parts.add(it) }
        node.checked?.let { parts.add(if (it) "checked" else "unchecked") }
        if (!node.enabled) parts.add("disabled")
        if (node.clickable) parts.add("tappable")
        if (node.editable) parts.add("editable")
        if (node.scrollable) parts.add("scrollable")
        node.bounds?.let { parts.add(it) }
        return parts.joinToString(" ")
    }

    private fun simpleClass(cls: String): String {
        val short = cls.substringAfterLast('.')
        return if (short.isEmpty()) cls else short
    }

    /** Whitespace-collapsed, quote-normalized, length-capped text. */
    fun clean(raw: String?): String? {
        if (raw == null) return null
        val flat = raw.replace('\n', ' ').replace('\r', ' ')
            .replace("\"", "'")
            .replace(Regex("[ ]{2,}"), " ")
            .trim()
        if (flat.isEmpty()) return null
        return if (flat.length > MAX_TEXT) flat.take(MAX_TEXT - 1) + "…" else flat
    }
}
