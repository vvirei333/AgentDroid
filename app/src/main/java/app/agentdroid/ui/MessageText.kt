package app.agentdroid.ui

/**
 * Assistant messages carry tool activity inline as "🔧 <tool>" lines (the FFI
 * loop streams tool requests and they are persisted with the answer so the
 * history stays honest). Rendering splits those lines back out into chips
 * instead of showing raw emoji + snake_case to the user.
 */
sealed interface MessageSegment {
    /** Normal prose, including blank lines used for spacing. */
    data class Prose(val text: String) : MessageSegment

    /** One tool invocation; [name] is the raw tool name. */
    data class Tool(val name: String) : MessageSegment
}

object MessageText {

    private const val TOOL_PREFIX = "🔧"

    fun segments(text: String): List<MessageSegment> {
        if (text.isEmpty()) return emptyList()
        val segments = mutableListOf<MessageSegment>()
        val prose = StringBuilder()

        fun flushProse() {
            if (prose.isNotEmpty()) {
                segments += MessageSegment.Prose(prose.toString().trimEnd('\n'))
                prose.clear()
            }
        }

        for (line in text.lines()) {
            val trimmed = line.trim()
            val name = trimmed.removePrefix(TOOL_PREFIX).trim()
            if (trimmed.startsWith(TOOL_PREFIX) && name.isNotEmpty()) {
                flushProse()
                segments += MessageSegment.Tool(name)
            } else {
                if (prose.isNotEmpty()) prose.append('\n')
                prose.append(line)
            }
        }
        flushProse()
        return segments
    }
}
