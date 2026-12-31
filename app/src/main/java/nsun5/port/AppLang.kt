package nsun5.port

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** App language (not the game's). Same "lang" preference as Rxl.tr: 0 = Indonesia, 1 = English. */
object AppLang {
    private fun prefs(c: Context) = c.getSharedPreferences("nsun5_prefs", Context.MODE_PRIVATE)

    fun isEnglish(c: Context): Boolean = prefs(c).getInt("lang", 0) == 1

    fun set(c: Context, english: Boolean) {
        prefs(c).edit().putInt("lang", if (english) 1 else 0).commit()
    }

    /** For attachBaseContext, so strings from res/ follow the choice too. */
    fun wrap(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(if (isEnglish(base)) Locale("en") else Locale("in", "ID"))
        return base.createConfigurationContext(config)
    }
}
