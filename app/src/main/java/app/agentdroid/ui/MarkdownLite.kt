package app.agentdroid.ui

/**
 * Just enough Markdown for chat answers: fenced code blocks, inline code and
 * bold. Models emit these constantly, and showing literal "**text**" looks
 * broken. Anything not understood is kept verbatim — never dropped — so a
 * half-streamed answer still reads correctly.
 */
sealed interface MdBlock {
    /** One paragraph: [runs] carry the styling, newlines included. */
    data class Paragraph(val runs: List<MdRun>) : MdBlock

    /** Fenced code block, rendered monospace and verbatim. */
    data class Code(val text: String) : MdBlock
}

data class MdRun(
    val text: String,
    val bold: Boolean = false,
    val code: Boolean = false,
)

object MarkdownLite {

    private const val FENCE = "```"

    fun blocks(text: String): List<MdBlock> {
        if (text.isEmpty()) return emptyList()
        val blocks = mutableListOf<MdBlock>()
        val paragraph = mutableListOf<MdRun>()
        val code = StringBuilder()
        var inCode = false

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MdBlock.Paragraph(paragraph.toList())
                paragraph.clear()
            }
        }

        for (line in text.lines()) {
            if (line.trimStart().startsWith(FENCE)) {
                if (inCode) {
                    blocks += MdBlock.Code(code.toString().trimEnd('\n'))
                    code.clear()
                } else {
                    flushParagraph()
                }
                inCode = !inCode
                continue
            }
            if (inCode) {
                if (code.isNotEmpty()) code.append('\n')
                code.append(line)
                continue
            }
            if (paragraph.isNotEmpty()) paragraph += MdRun("\n")
            paragraph += inline(line)
        }
        if (inCode) {
            // Unclosed fence while streaming: show what arrived rather than
            // swallowing the tail of the answer.
            if (code.isNotEmpty()) blocks += MdBlock.Code(code.toString().trimEnd('\n'))
        }
        flushParagraph()
        return blocks
    }

    /** Bold and inline code inside one line; unmatched markers stay literal. */
    fun inline(line: String): List<MdRun> {
        val runs = mutableListOf<MdRun>()
        val buffer = StringBuilder()
        var index = 0

        fun flush() {
            if (buffer.isNotEmpty()) {
                runs += MdRun(buffer.toString())
                buffer.clear()
            }
        }

        while (index < line.length) {
            val rest = line.substring(index)
            when {
                rest.startsWith("**") -> {
                    val end = line.indexOf("**", index + 2)
                    if (end > index + 2) {
                        flush()
                        runs += MdRun(line.substring(index + 2, end), bold = true)
                        index = end + 2
                    } else {
                        buffer.append("**")
                        index += 2
                    }
                }
                rest.startsWith("`") -> {
                    val end = line.indexOf('`', index + 1)
                    if (end > index + 1) {
                        flush()
                        runs += MdRun(line.substring(index + 1, end), code = true)
                        index = end + 1
                    } else {
                        buffer.append("`")
                        index += 1
                    }
                }
                else -> {
                    buffer.append(line[index])
                    index += 1
                }
            }
        }
        flush()
        return runs
    }
}
