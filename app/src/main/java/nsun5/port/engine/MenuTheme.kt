package nsun5.port.engine

import android.content.Context

data class MenuLook(
    val dark: Boolean = true,
    val accent: Int = 0xFFFF9426.toInt(),
) {
    companion object {
        fun of(@Suppress("UNUSED_PARAMETER") context: Context): MenuLook = MenuLook()
    }
}
