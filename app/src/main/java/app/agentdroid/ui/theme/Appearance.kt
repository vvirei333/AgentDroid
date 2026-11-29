package app.agentdroid.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Light / dark / follow-the-system, persisted in SharedPreferences. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * UI appearance settings that must be readable from composition, so they are
 * backed by Compose state instead of plain SharedPreferences reads.
 */
object Appearance {

    private const val PREFS = "agentdroid_ui"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_DYNAMIC = "dynamic_color"

    var mode: ThemeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    /** Material You (wallpaper palette) on Android 12+; ignored below S. */
    var dynamicColor: Boolean by mutableStateOf(true)
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_MODE, null) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC, true)
    }

    fun setMode(context: Context, value: ThemeMode) {
        mode = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, value.name).apply()
    }

    fun setDynamicColor(context: Context, enabled: Boolean) {
        dynamicColor = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DYNAMIC, enabled).apply()
    }
}