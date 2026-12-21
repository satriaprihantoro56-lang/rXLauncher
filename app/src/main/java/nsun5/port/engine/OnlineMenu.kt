package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import nsun5.port.Liquid
import nsun5.port.Lq
import nsun5.port.data.OnlineLobby
import kotlin.math.roundToInt

/**
 * Pure Kotlin liquid-glass in-game Online overlay (zero Compose).
 */
enum class OnlinePage { MAIN, CODE, LAN, RANKED, LOBBY }

class OnlineMenuHost(
    context: Context,
    @Suppress("UNUSED_PARAMETER") private val lobby: OnlineLobby,
    @Suppress("UNUSED_PARAMETER") private val fp: String,
    private val close: () -> Unit,
    @Suppress("UNUSED_PARAMETER") private val start: () -> Unit,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()
    private val accent = 0xFFFF9426.toInt()

    init {
        setBackgroundColor(Color.argb(180, 6, 8, 12))
        isClickable = true
        isFocusable = true

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Liquid(dp(24).toFloat(), density, 0, Lq.T_CARD)
            val p = dp(22)
            setPadding(p, p, p, p)
        }

        card.addView(TextView(context).apply {
            text = "NSUN5 Online"
            setTextColor(accent)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(8))
        })

        card.addView(TextView(context).apply {
            text = "Atur nama pemain, server relay, dan tes ping dari Game Deck -> tab Online di menu utama."
            setTextColor(Color.argb(215, 255, 255, 255))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        })

        card.addView(TextView(context).apply {
            text = "Kembali ke Game"
            setTextColor(Color.BLACK)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(accent)
            }
            setPadding(dp(22), dp(10), dp(22), dp(10))
            setOnClickListener { close() }
        })

        addView(card, LayoutParams(dp(360), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setOnClickListener { close() }
        card.setOnClickListener { /* consume */ }
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {
        // No-op: pure Android View requires no Compose owners.
    }

    fun focus() {
        requestFocus()
    }

    fun back() {
        close()
    }
}
