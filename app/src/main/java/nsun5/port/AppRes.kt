package nsun5.port

import android.content.Context
import android.graphics.Typeface

/** Fonts live in res/font; the old "fonts/x.ttf" names pick them. */
object AppRes {
    fun font(c: Context, name: String): Typeface = c.resources.getFont(
        when (name.substringAfterLast('/').removeSuffix(".ttf")) {
            "kanit_bold" -> R.font.kanit_bold
            "kanit_medium" -> R.font.kanit_medium
            "kanit_regular" -> R.font.kanit_regular
            "kanit_semibold" -> R.font.kanit_semibold
            "opensans_cond_bold" -> R.font.opensans_cond_bold
            "opensans_regular" -> R.font.opensans_regular
            else -> R.font.kanit_regular
        },
    )
}
