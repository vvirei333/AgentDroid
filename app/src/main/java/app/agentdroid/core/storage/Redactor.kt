package app.agentdroid.core.storage

/**
 * Removes secrets from strings before they reach logs or error messages.
 * Pure Kotlin, unit-tested without Android dependencies.
 */
object Redactor {

    /** Returns a copy of [text] with every occurrence of [secret] replaced. */
    fun redact(text: String, secrets: Iterable<String>): String {
        var result = text
        for (secret in secrets) {
            if (secret.length >= MIN_SECRET_LENGTH && result.contains(secret)) {
                result = result.replace(secret, MASK)
            }
        }
        return result
    }

    /** Heuristic: masks standalone API-key-shaped tokens (sk-...,Bearer ...). */
    fun redactKeyShaped(text: String): String {
        // "sk-" prefixed keys (OpenAI-style)
        val skMasked = SK_PATTERN.replace(text) { m ->
            val v = m.value
            v.take(3) + MASK
        }
        return BEARER_PATTERN.replace(skMasked) { m ->
            val v = m.value
            v.substringBefore(' ') + " " + MASK
        }
    }

    const val MASK = "***"
    const val MIN_SECRET_LENGTH = 8

    private val SK_PATTERN = Regex("""sk-[A-Za-z0-9_-]{8,}""")
    private val BEARER_PATTERN = Regex("""(?i)Bearer\s+\S+""")
}
