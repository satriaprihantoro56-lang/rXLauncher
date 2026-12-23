package nsun5.port.engine

import android.content.Context

/**
 * Pure Kotlin UI look helper for the in-game liquid glass overlays (zero Compose).
 */
data class MenuLook(
    val dark: Boolean = true,
    val accent: Int = 0xFFFF9426.toInt(),
) {
    companion object {
        fun of(@Suppress("UNUSED_PARAMETER") context: Context): MenuLook = MenuLook()
    }
}
