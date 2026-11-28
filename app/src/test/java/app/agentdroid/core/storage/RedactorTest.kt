package app.agentdroid.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RedactorTest {

    @Test
    fun `exact secret is replaced`() {
        val secret = "sk-abc123456789xyz"
        val text = "request to https://api.example.com/v1 failed with key $secret"
        val out = Redactor.redact(text, listOf(secret))
        assertFalse(out.contains(secret))
        assertEquals(
            "request to https://api.example.com/v1 failed with key ${Redactor.MASK}",
            out,
        )
    }

    @Test
    fun `short strings are not treated as secrets`() {
        assertEquals("42", Redactor.redact("42", listOf("42")))
    }

    @Test
    fun `sk-shaped keys are masked`() {
        val text = "error near sk-abcdef1234567890 token"
        val out = Redactor.redactKeyShaped(text)
        assertFalse(out.contains("sk-abcdef1234567890"))
    }

    @Test
    fun `bearer headers are masked`() {
        val out = Redactor.redactKeyShaped("Authorization: Bearer supersecretvalue123")
        assertFalse(out.contains("supersecretvalue123"))
    }

    @Test
    fun `ordinary text survives redaction`() {
        val text = "provider error: model gpt-4o-mini not found (status 404)"
        assertEquals(text, Redactor.redact(text, listOf("sk-nonexistent123")))
        assertEquals(text, Redactor.redactKeyShaped(text))
    }
}
