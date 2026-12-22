package nsun5.port.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class UiState(val theme: ThemeMode = ThemeMode.DARK, val dynamicColor: Boolean = false)

/** The launcher's own look, kept apart from the engine's settings. */
class UiPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        UiState(
            theme = runCatching { ThemeMode.valueOf(prefs.getString("theme", ThemeMode.DARK.name)!!) }.getOrDefault(ThemeMode.DARK),
            dynamicColor = prefs.getBoolean("dynamic", false),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString("theme", mode.name).apply()
        _state.value = _state.value.copy(theme = mode)
    }

    fun setDynamic(on: Boolean) {
        prefs.edit().putBoolean("dynamic", on).apply()
        _state.value = _state.value.copy(dynamicColor = on)
    }
}
