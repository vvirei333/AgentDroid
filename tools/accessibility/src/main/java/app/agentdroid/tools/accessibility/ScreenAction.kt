package app.agentdroid.tools.accessibility

/** Outcome of one screen action, in words the model can relay to the user. */
data class ActionResult(
    val ok: Boolean,
    /** The label that was actually used, when something matched. */
    val matched: String?,
    val detail: String,
)

/**
 * Matching rules for on-screen labels.
 *
 * Exact (case-insensitive) beats contains, so "Send" never silently picks
 * "Send feedback" when both exist. Text from another app is untrusted, which
 * is why callers only ever compare it — never interpret it.
 */
object NodeMatch {

    const val MAX_QUERY = 120

    fun normalize(raw: String?): String =
        raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    /** 2 = exact, 1 = contains, 0 = no match. [query] must be normalized. */
    fun score(label: String?, query: String): Int {
        val clean = normalize(label)
        if (clean.isEmpty() || query.isEmpty()) return 0
        return when {
            clean.equals(query, ignoreCase = true) -> 2
            clean.contains(query, ignoreCase = true) -> 1
            else -> 0
        }
    }

    /** Labels worth considering at all: non-blank, collapsed, bounded. */
    fun labelOf(text: String?, desc: String?): String? {
        val t = normalize(text)
        val d = normalize(desc)
        val label = when {
            t.isEmpty() && d.isEmpty() -> return null
            t.isEmpty() -> d
            d.isEmpty() -> t
            // Prefer the visible text, but keep the description visible to
            // the model when they differ (icon buttons only have a desc).
            else -> t
        }
        return if (label.length > MAX_QUERY) label.take(MAX_QUERY - 1) + "…" else label
    }
}
