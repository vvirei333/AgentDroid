package app.agentdroid.core.storage

import android.content.Context
import android.content.SharedPreferences

/**
 * Non-secret chat settings (endpoint, model, generation params).
 * The api key lives ONLY in [ApiSecretStore].
 */
class ChatSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("agentdroid_settings", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim().trimEnd('/')).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

    var systemPrompt: String
        get() = prefs.getString(KEY_SYSTEM_PROMPT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SYSTEM_PROMPT, value).apply()

    var temperature: Double
        get() = prefs.getFloat(KEY_TEMPERATURE, 0.7f).toDouble()
        set(value) = prefs.edit().putFloat(KEY_TEMPERATURE, value.toFloat()).apply()

    /** Returns true when a chat request can be composed. */
    fun isConfigured(): Boolean = baseUrl.startsWith("http") && model.isNotBlank()

    companion object {
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_TEMPERATURE = "temperature"
    }
}
