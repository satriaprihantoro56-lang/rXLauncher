package nsun5.port.launcher.localization

enum class AppLanguage(val code: String, val displayName: String) {
    INDONESIAN("id", "Indonesia"),
    ENGLISH("en", "English");

    fun next(): AppLanguage = when (this) {
        INDONESIAN -> ENGLISH
        ENGLISH -> INDONESIAN
    }

    fun previous(): AppLanguage = next()

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: INDONESIAN
    }
}
