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
import kotlin.math.roundToInt

/**
 * Pure Kotlin liquid-glass in-game Graphics overlay (zero Compose).
 */
class GraphicsMenuHost(
    context: Context,
    initial: Map<String, Int>,
    private val rendererInUse: String,
    private val onSetting: (String, Int) -> Unit,
    private val close: () -> Unit,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private val accent = 0xFFFFFFFF.toInt()
    private val onAccent = 0xFF0A0C12.toInt()
    private val values = LinkedHashMap(initial)
    private val content: LinearLayout

    init {
        setBackgroundColor(Color.argb(194, 5, 6, 10))
        isClickable = true
        isFocusable = true

        val card = LinearLayout(context).apply {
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
            text = "Grafis NSUN5"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(context).apply {
            text = "Selesai"
            setTextColor(onAccent)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(accent, 14)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            setOnClickListener { close() }
        })
        card.addView(header)

        card.addView(TextView(context).apply {
            text = "Renderer aktif: $rendererInUse"
            setTextColor(Color.argb(175, 255, 255, 255))
            textSize = 12f
            setPadding(0, dp(4), 0, dp(10))
        })

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER).apply {
            setMargins(dp(20), dp(22), dp(20), dp(22))
        })
        setOnClickListener { close() }
        card.setOnClickListener { /* consume */ }
        render()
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

    private fun setVal(key: String, v: Int) {
        values[key] = v
        onSetting(key, v)
        render()
    }

    private fun render() {
        content.removeAllViews()

        val resVals = listOf(2, 3, 4, 6, 8)
        val resLbls = listOf("0.5x", "0.75x", "1x", "1.5x", "2x")
        val curRes = values[EngineSettings.SCALE4] ?: 4
        content.addView(choiceRow("Resolusi Internal", resLbls, resVals.indexOf(curRes).coerceAtLeast(0)) { i ->
            setVal(EngineSettings.SCALE4, resVals[i])
        })

        val filters = listOf("Bilinear", "Sharp", "FXAA", "CAS")
        content.addView(choiceRow("Filter Layar", filters, (values[EngineSettings.FILTER] ?: 0).coerceIn(0, 3)) { i ->
            setVal(EngineSettings.FILTER, i)
        })

        val aspVals = listOf(0, 1333, 1778, 2389)
        val aspLbls = listOf("Penuh", "4:3", "16:9", "21:9")
        val curAsp = values[EngineSettings.ASPECT] ?: 0
        content.addView(choiceRow("Rasio Aspek", aspLbls, aspVals.indexOf(curAsp).coerceAtLeast(0)) { i ->
            setVal(EngineSettings.ASPECT, aspVals[i])
        })

        val fpsVals = listOf(30, 60, 90, 120)
        val fpsLbls = listOf("30", "60", "90", "120")
        val curFps = values[EngineSettings.FPS_MODE] ?: 60
        val fpsIdx = fpsVals.indexOf(curFps).let { if (it >= 0) it else 1 }
        content.addView(choiceRow("Batas FPS", fpsLbls, fpsIdx) { i ->
            setVal(EngineSettings.FPS_MODE, fpsVals[i])
        })

        val meterLbls = listOf("Mati", "FPS", "FPS+ms", "Detail")
        content.addView(choiceRow("FPS Meter", meterLbls, (values[EngineSettings.METER] ?: 0).coerceIn(0, 3)) { i ->
            setVal(EngineSettings.METER, i)
        })

        content.addView(toggleRow("Light Mode (HP Low-End)", (values[EngineSettings.LIGHT_MODE] ?: 1) == 1) { on ->
            setVal(EngineSettings.LIGHT_MODE, if (on) 1 else 0)
        })
        content.addView(toggleRow("Frame Skip Otomatis", (values[EngineSettings.FRAME_SKIP] ?: 1) == 1) { on ->
            setVal(EngineSettings.FRAME_SKIP, if (on) 1 else 0)
        })
        content.addView(toggleRow("Depth Presisi (Off = Cepat)", (values[EngineSettings.FRAG_DEPTH] ?: 0) == 1) { on ->
            setVal(EngineSettings.FRAG_DEPTH, if (on) 1 else 0)
        })
    }

    private fun choiceRow(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.argb(35, 255, 255, 255), 16)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        box.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(8))
        })
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEachIndexed { i, lbl ->
            val sel = i == selected
            bar.addView(TextView(context).apply {
                text = lbl
                setTextColor(if (sel) Color.BLACK else Color.WHITE)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillBg(if (sel) accent else Color.argb(24, 255, 255, 255), 11)
                setPadding(dp(4), dp(7), dp(4), dp(7))
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(5) })
        }
        box.addView(bar)
        return box
    }

    private fun toggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.argb(35, 255, 255, 255), 16)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            addView(TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = if (on) "ON" else "OFF"
                setTextColor(if (on) Color.BLACK else Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                background = pillBg(if (on) accent else Color.argb(32, 255, 255, 255), 10)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
            setOnClickListener { onChange(!on) }
        }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radDp).toFloat()
        setColor(color)
    }
}
