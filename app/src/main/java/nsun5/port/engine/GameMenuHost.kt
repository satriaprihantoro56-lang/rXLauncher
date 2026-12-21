package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import nsun5.port.Liquid
import nsun5.port.Lq
import nsun5.port.data.EngineSettings
import nsun5.port.touch.PadMap
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

/**
 * Pure Kotlin Android View in-game menu drawer styled with rX-Labs liquid glass (zero Compose).
 */
class GameMenuHost(
    context: Context,
    val state: GameMenuState,
    private val actions: GameMenuActions,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private val accent = 0xFFFFFFFF.toInt()
    private val onAccent = 0xFF0A0C12.toInt()
    private val panel: LinearLayout
    private val content: LinearLayout

    init {
        setBackgroundColor(Color.argb(190, 5, 6, 10))
        isClickable = true
        isFocusable = true
        visibility = GONE

        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Liquid(dp(28).toFloat(), density, 0, Lq.T_SHEET)
            val p = dp(18)
            setPadding(p, p, p, p)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "NSUN5"
            setTextColor(accent)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(context).apply {
            text = "Tutup"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = pillBg(Color.argb(28, 255, 255, 255), 14)
            setOnClickListener { actions.resume() }
        })
        panel.addView(header)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })

        addView(panel, LayoutParams(dp(340), LayoutParams.MATCH_PARENT, Gravity.START).apply {
            setMargins(dp(14), dp(14), dp(14), dp(14))
        })
        setOnClickListener { actions.resume() }
        panel.setOnClickListener { /* consume */ }
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {
        // No-op: pure Android View requires no Compose ViewTree owners.
    }

    val isOpen: Boolean get() = state.open
    val isShowing: Boolean get() = state.open && visibility == VISIBLE

    fun show(byPad: Boolean) {
        state.padNav = byPad
        state.open = true
        state.focusTick++
        render()
        visibility = VISIBLE
        requestFocus()
    }

    fun hide() {
        state.open = false
        state.capture = null
        state.overlay = null
        state.confirmQuit = false
        visibility = GONE
    }

    fun stepAside() {
        state.capture = null
        visibility = GONE
    }

    fun comeBack() {
        visibility = VISIBLE
        render()
        requestFocus()
    }

    fun ensureFocus() {
        if (!hasFocus()) requestFocus()
    }

    private fun render() {
        content.removeAllViews()

        content.addView(actionItem("Lanjutkan Game", accent, onAccent) {
            actions.resume()
        })

        content.addView(section("Tampilan & Grafis"))
        content.addView(actionItem("Pengaturan Grafis", Color.argb(40, 255, 255, 255), Color.WHITE) {
            actions.openGraphicsMenu()
        })
        val lightOn = state.get(EngineSettings.LIGHT_MODE, 1) == 1
        content.addView(toggleItem("Light Mode (HP Low-End)", lightOn) {
            actions.setting(EngineSettings.LIGHT_MODE, if (lightOn) 0 else 1)
            state.engine = state.engine + (EngineSettings.LIGHT_MODE to if (lightOn) 0 else 1)
            render()
        })
        val skipOn = state.get(EngineSettings.FRAME_SKIP, 1) == 1
        content.addView(toggleItem("Frame Skip Otomatis", skipOn) {
            actions.setting(EngineSettings.FRAME_SKIP, if (skipOn) 0 else 1)
            state.engine = state.engine + (EngineSettings.FRAME_SKIP to if (skipOn) 0 else 1)
            render()
        })

        content.addView(section("Kontrol"))
        val tc = state.touch
        content.addView(actionItem("Edit Posisi Tombol", Color.argb(40, 255, 255, 255), Color.WHITE) {
            actions.editLayout()
        })
        val touchOn = tc.mode != TouchMode.OFF
        content.addView(toggleItem("Tampilkan Kontrol Sentuh", touchOn) {
            val next = tc.copy(mode = if (touchOn) TouchMode.OFF else TouchMode.AUTO)
            state.touch = next
            actions.touch(next)
            render()
        })
        content.addView(actionItem("Reset Mapping Gamepad", Color.argb(40, 255, 255, 255), Color.WHITE) {
            val m = PadMap()
            state.padMap = m
            actions.padMap(m)
            render()
        })

        content.addView(section("Sistem"))
        content.addView(TextView(context).apply {
            text = "Renderer: ${state.rendererInUse}"
            setTextColor(Color.argb(170, 255, 255, 255))
            textSize = 11.5f
            setPadding(dp(4), dp(2), dp(4), dp(10))
        })
        content.addView(actionItem("Keluar ke Menu Utama", Color.argb(180, 220, 68, 68), Color.WHITE) {
            actions.quit()
        })
    }

    private fun section(title: String): TextView = TextView(context).apply {
        text = title
        setTextColor(accent)
        textSize = 11.5f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(4), dp(12), dp(4), dp(6))
    }

    private fun actionItem(label: String, bg: Int, fg: Int, onClick: () -> Unit): View =
        TextView(context).apply {
            text = label
            setTextColor(fg)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(bg, 16)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    private fun toggleItem(label: String, on: Boolean, onClick: () -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.argb(35, 255, 255, 255), 16)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            addView(TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = if (on) "ON" else "OFF"
                setTextColor(if (on) onAccent else Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                background = pillBg(if (on) accent else Color.argb(32, 255, 255, 255), 10)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
            setOnClickListener { onClick() }
        }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radDp).toFloat()
        setColor(color)
    }
}
