package app.agentdroid.core.storage

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores API keys encrypted with an AES-256-GCM key held in Android Keystore.
 *
 * Guarantees (ARCHITECTURE.md §6, §10.4):
 * - The plaintext key exists only in memory while composing a request.
 * - Encrypted values live in app-private SharedPreferences, outside the
 *   chat database and chat history.
 * - Nothing about the key is logged: callers must run log/error strings
 *   through [Redactor].
 */
class ApiSecretStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Encrypts and stores the key for [alias]. */
    fun saveKey(alias: String, plaintextKey: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey()) }
        val cipherText = cipher.doFinal(plaintextKey.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs.edit()
            .putString(prefCipher(alias), Base64.encodeToString(cipherText, Base64.NO_WRAP))
            .putString(prefIv(alias), Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
    }

    /** Returns the decrypted key, or null if not stored. */
    fun loadKey(alias: String): String? {
        val cipherTextB64 = prefs.getString(prefCipher(alias), null) ?: return null
        val ivB64 = prefs.getString(prefIv(alias), null) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivB64, Base64.NO_WRAP)))
        }
        val plain = cipher.doFinal(Base64.decode(cipherTextB64, Base64.NO_WRAP))
        return String(plain, Charsets.UTF_8)
    }

    fun deleteKey(alias: String) {
        prefs.edit().remove(prefCipher(alias)).remove(prefIv(alias)).apply()
    }

    private fun prefCipher(alias: String) = "secret_cipher_$alias"
    private fun prefIv(alias: String) = "secret_iv_$alias"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "agentdroid_secrets"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "agentdroid_api_secrets"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
