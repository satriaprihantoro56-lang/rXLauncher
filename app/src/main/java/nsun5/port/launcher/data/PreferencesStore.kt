package nsun5.port.launcher.data

import android.content.Context
import nsun5.port.launcher.localization.AppLanguage
import nsun5.port.launcher.ui.theme.AppTheme

/**
 * Local preference store for UI language, color/icon theme, and ambient audio mute state.
 */
class PreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadLanguage(): AppLanguage =
        AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, AppLanguage.INDONESIAN.code))

    fun saveLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    fun loadTheme(): AppTheme =
        AppTheme.fromCode(prefs.getString(KEY_THEME, AppTheme.BLUE.code))

    fun saveTheme(theme: AppTheme) {
        prefs.edit().putString(KEY_THEME, theme.code).apply()
    }

    fun loadAmbientMuted(): Boolean =
        prefs.getBoolean(KEY_AMBIENT_MUTED, false)

    fun saveAmbientMuted(muted: Boolean) {
        prefs.edit().putBoolean(KEY_AMBIENT_MUTED, muted).apply()
    }

    private companion object {
        const val PREFS_NAME = "nsun5_launcher_prefs"
        const val KEY_LANGUAGE = "ui_language"
        const val KEY_THEME = "ui_theme"
        const val KEY_AMBIENT_MUTED = "ambient_muted"
    }
}
