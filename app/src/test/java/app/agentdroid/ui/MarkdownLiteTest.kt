package app.agentdroid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownLiteTest {

    @Test
    fun `bold becomes a bold run`() {
        val blocks = MarkdownLite.blocks("**AgentDroid** is here")
        assertEquals(
            listOf(
                MdBlock.Paragraph(
                    listOf(
                        MdRun("AgentDroid", bold = true),
                        MdRun(" is here"),
                    ),
                ),
            ),
            blocks,
        )
    }

    @Test
    fun `inline code becomes a code run`() {
        assertEquals(
            listOf(MdRun("use "), MdRun("read_screen", code = true), MdRun(" now")),
            MarkdownLite.inline("use `read_screen` now"),
        )
    }

    @Test
    fun `unmatched markers stay literal`() {
        assertEquals(listOf(MdRun("a ** b")), MarkdownLite.inline("a ** b"))
        assertEquals(listOf(MdRun("a ` b")), MarkdownLite.inline("a ` b"))
        assertEquals(listOf(MdRun("**")), MarkdownLite.inline("**"))
    }

    @Test
    fun `fenced block is verbatim and does not parse bold`() {
        val blocks = MarkdownLite.blocks("before\n```kotlin\nval x = **2**\n```\nafter")
        assertEquals(
            listOf(
                MdBlock.Paragraph(listOf(MdRun("before"))),
                MdBlock.Code("val x = **2**"),
                MdBlock.Paragraph(listOf(MdRun("after"))),
            ),
            blocks,
        )
    }

    @Test
    fun `unclosed fence keeps its content`() {
        val blocks = MarkdownLite.blocks("```\nline one\nline two")
        assertEquals(listOf(MdBlock.Code("line one\nline two")), blocks)
    }

    @Test
    fun `blank lines inside a paragraph are preserved`() {
        val blocks = MarkdownLite.blocks("a\n\nb")
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdRun("a"), MdRun("\n"), MdRun("\n"), MdRun("b")))),
            blocks,
        )
    }

    @Test
    fun `empty input has no blocks`() {
        assertEquals(emptyList<MdBlock>(), MarkdownLite.blocks(""))
    }
}
