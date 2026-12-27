package nsun5.port.launcher.ui.theme

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

enum class AppTheme(val code: String) {
    BLUE("blue"),
    ORANGE("orange");

    fun next(): AppTheme = when (this) {
        BLUE -> ORANGE
        ORANGE -> BLUE
    }

    fun previous(): AppTheme = next()

    companion object {
        fun fromCode(code: String?): AppTheme =
            entries.firstOrNull { it.code == code } ?: BLUE
    }
}

/**
 * Color tokens supporting dynamic switching between:
 * - BLUE: default midnight-blue and glowing cyan launcher theme
 * - ORANGE: classic PS2 Naruto Shippuden: Ultimate Ninja 5 orange theme
 */
object Colors {
    var currentTheme: AppTheme = AppTheme.BLUE
        private set

    val MidnightDeep: Int = Color.parseColor("#030816")
    val MidnightPanel: Int = Color.parseColor("#52040D24")
    val MidnightScrimLeft: Int = Color.parseColor("#EB020612")
    val MidnightScrimCenter: Int = Color.parseColor("#99040C24")
    val MidnightScrimRight: Int = Color.parseColor("#28040C24")
    val MidnightScrimFarRight: Int = Color.parseColor("#18020612")
    val TopVignette: Int = Color.parseColor("#66020714")
    val BottomVignette: Int = Color.parseColor("#99020714")
    val SubScreenDim: Int = Color.parseColor("#66020716")

    var AccentCyanEdge: Int = Color.parseColor("#4BEFFF")
        private set
    var AccentCyanGlow: Int = Color.parseColor("#00C8FF")
        private set
    var AccentBlueStart: Int = Color.parseColor("#EB0E87E6")
        private set
    var AccentBlueMid: Int = Color.parseColor("#A60B64B5")
        private set
    var AccentBlueEnd: Int = Color.parseColor("#00093E7A")
        private set
    var AccentTabUnderline: Int = Color.parseColor("#1A9CFF")
        private set
    var AccentValueCyan: Int = Color.parseColor("#63DCFF")
        private set

    val TextPrimary: Int = Color.parseColor("#FFFFFF")
    val TextSecondary: Int = Color.parseColor("#D2DAE6")
    val TextMuted: Int = Color.parseColor("#9BA8BE")
    val TextSubtle: Int = Color.parseColor("#7D8DA6")

    val PanelBorder: Int = Color.parseColor("#2BFFFFFF")
    val RowDivider: Int = Color.parseColor("#1EFFFFFF")
    val BumperBg: Int = Color.parseColor("#F2F5FA")
    val BumperIcon: Int = Color.parseColor("#0C1833")

    val HintRingBg: Int = Color.parseColor("#99060E22")
    val HintRingStroke: Int = Color.parseColor("#66FFFFFF")
    val HintCrossBlue: Int = Color.parseColor("#66B9F2")
    val HintCirclePink: Int = Color.parseColor("#D96E8F")
    val HintTriangleMint: Int = Color.parseColor("#4EDBA5")
    val HintSquareLavender: Int = Color.parseColor("#A086EE")
    val HintDpadFill: Int = Color.parseColor("#93A1B8")
    val IconCutoutDark: Int = Color.parseColor("#0A142D")

    var NoticeBg: Int = Color.parseColor("#E6071A3A")
        private set
    var NoticeBorder: Int = Color.parseColor("#8C4BEFFF")
        private set

    fun applyTheme(theme: AppTheme) {
        currentTheme = theme
        when (theme) {
            AppTheme.BLUE -> {
                AccentCyanEdge = Color.parseColor("#4BEFFF")
                AccentCyanGlow = Color.parseColor("#00C8FF")
                AccentBlueStart = Color.parseColor("#EB0E87E6")
                AccentBlueMid = Color.parseColor("#A60B64B5")
                AccentBlueEnd = Color.parseColor("#00093E7A")
                AccentTabUnderline = Color.parseColor("#1A9CFF")
                AccentValueCyan = Color.parseColor("#63DCFF")
                NoticeBg = Color.parseColor("#E6071A3A")
                NoticeBorder = Color.parseColor("#8C4BEFFF")
            }

            AppTheme.ORANGE -> {
                AccentCyanEdge = Color.parseColor("#FFD166")
                AccentCyanGlow = Color.parseColor("#FF8C1A")
                AccentBlueStart = Color.parseColor("#EBE66B0E")
                AccentBlueMid = Color.parseColor("#A6B54E09")
                AccentBlueEnd = Color.parseColor("#007A2E05")
                AccentTabUnderline = Color.parseColor("#FF8C1A")
                AccentValueCyan = Color.parseColor("#FFB347")
                NoticeBg = Color.parseColor("#E62D1606")
                NoticeBorder = Color.parseColor("#8CFFA63B")
            }
        }
    }

    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val baseAlpha = Color.alpha(color)
        val outAlpha = (baseAlpha * alphaFraction.coerceIn(0f, 1f)).toInt()
        return Color.argb(outAlpha, Color.red(color), Color.green(color), Color.blue(color))
    }
}

fun Context.dp(value: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

fun Context.dpF(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

fun Context.dp(value: Int): Int = dp(value.toFloat())

fun TextView.styleText(
    sizeSp: Float,
    color: Int,
    bold: Boolean = false,
    letterSpacingEm: Float = 0f,
) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.SANS_SERIF
    letterSpacing = letterSpacingEm
}
