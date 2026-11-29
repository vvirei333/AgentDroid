package app.agentdroid.plugin

/**
 * Signer allowlist for plugin APKs.
 *
 * Trust is fail-closed: an empty store trusts nothing, every signer of a
 * multi-signed APK must be listed, and malformed fingerprints are untrusted.
 * Fingerprints are the SHA-256 of the signing certificate (the same value
 * `apksigner verify --print-certs` prints), not of the APK file.
 */
class PluginTrustStore private constructor(private val allowed: Set<String>) {

    val size: Int get() = allowed.size

    fun isTrusted(signerDigests: Collection<String>): Boolean {
        if (signerDigests.isEmpty()) return false
        return signerDigests.all { digest ->
            runCatching { normalize(digest) in allowed }.getOrDefault(false)
        }
    }

    companion object {
        private val HEX_256 = Regex("^[0-9a-f]{64}$")

        val EMPTY = PluginTrustStore(emptySet())

        fun of(digests: Iterable<String>): PluginTrustStore {
            val normalized = digests.map { normalize(it) }.toSet()
            return PluginTrustStore(normalized)
        }

        fun normalize(digest: String): String {
            val cleaned = digest.trim()
                .lowercase()
                .removePrefix("sha-256:")
                .removePrefix("sha256:")
                .replace(":", "")
                .replace(" ", "")
            require(HEX_256.matches(cleaned)) { "not a SHA-256 certificate fingerprint" }
            return cleaned
        }
    }
}
