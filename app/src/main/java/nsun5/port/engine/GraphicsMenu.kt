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
import android.widget.SeekBar
import android.widget.TextView
import nsun5.port.Liquid
import nsun5.port.Lq
import nsun5.port.data.EngineSettings
import kotlin.math.roundToInt

/**
 * Pure Kotlin liquid-glass in-game Graphics overlay (zero Compose).
 * Simple, properly ordered, 100% real-time controls (except Render API switch which needs restart).
 */
class GraphicsMenuHost(
    context: Context,
    initial: Map<String, Int>,
    private val rendererInUse: String,
    private val panelW: Int,
    private val panelH: Int,
    private val onSetting: (String, Int) -> Unit,
    private val close: () -> Unit,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private val accent = 0xFFFFFFFF.toInt()
    private val accentRed = 0xFFE53935.toInt()
    private val onAccent = 0xFF0A0C12.toInt()
    private val values = LinkedHashMap(initial)
    private val content: LinearLayout
    private val summaryView: TextView

    init {
        setBackgroundColor(Color.argb(198, 5, 6, 10))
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
            text = "Grafis"
            setTextColor(Color.WHITE)
            textSize = 19f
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

        summaryView = TextView(context).apply {
            setTextColor(Color.argb(190, 255, 255, 255))
            textSize = 11.5f
            setPadding(0, dp(3), 0, dp(10))
        }
        card.addView(summaryView)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER).apply {
            setMargins(dp(18), dp(18), dp(18), dp(18))
        })
        setOnClickListener { close() }
        card.setOnClickListener { /* consume */ }
        render()
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}
    fun focus() { requestFocus() }
    fun back() { close() }

    private fun resPct(): Int = (values[EngineSettings.RES_PCT] ?: defaultResPct()).coerceIn(35, 200)

    private fun defaultResPct(): Int {
        val s4 = values[EngineSettings.SCALE4] ?: 4
        return (s4 * 25).coerceIn(35, 200)
    }

    private fun scaledSize(pct: Int): Pair<Int, Int> {
        val baseW = if (panelW > 0) panelW else 1920
        val baseH = if (panelH > 0) panelH else 1080
        val w = ((baseW * pct / 100.0).roundToInt().coerceIn(320, 4096) / 2) * 2
        val h = ((baseH * pct / 100.0).roundToInt().coerceIn(240, 4096) / 2) * 2
        return w to h
    }

    private fun fxOff(): Int = values[EngineSettings.FX_OFF] ?: 0

    private fun setVal(key: String, v: Int, rerender: Boolean = true) {
        values[key] = v
        onSetting(key, v)
        if (rerender) render() else updateSummary()
    }

    private fun setFxBit(bit: Int, off: Boolean) {
        val next = if (off) (fxOff() or bit) else (fxOff() and bit.inv())
        setVal(EngineSettings.FX_OFF, next)
    }

    private fun applyPreset(res: Int, shadowOn: Boolean, particlesOn: Boolean, glowOn: Boolean) {
        var mask = fxOff()
        mask = if (shadowOn) mask and EngineSettings.FX_OFF_SHADOW.inv() else mask or EngineSettings.FX_OFF_SHADOW
        mask = if (particlesOn) mask and EngineSettings.FX_OFF_PARTICLES.inv() else mask or EngineSettings.FX_OFF_PARTICLES
        mask = if (glowOn) mask and EngineSettings.FX_OFF_GLOW.inv() else mask or EngineSettings.FX_OFF_GLOW
        values[EngineSettings.RES_PCT] = res
        values[EngineSettings.FX_OFF] = mask
        onSetting(EngineSettings.RES_PCT, res)
        onSetting(EngineSettings.FX_OFF, mask)
        render()
    }

    private fun activePresetIndex(): Int {
        val r = resPct()
        val m = fxOff()
        val sh = (m and EngineSettings.FX_OFF_SHADOW) == 0
        val pt = (m and EngineSettings.FX_OFF_PARTICLES) == 0
        val gl = (m and EngineSettings.FX_OFF_GLOW) == 0
        return when {
            r == 55 && !sh && !pt && !gl -> 0
            r == 80 && !sh && pt && !gl -> 1
            r == 100 && sh && pt && gl -> 2
            r == 150 && sh && pt && gl -> 3
            else -> -1
        }
    }

    private fun updateSummary() {
        val pct = resPct()
        val (w, h) = scaledSize(pct)
        val fps = values[EngineSettings.FPS_MODE] ?: 60
        val fpsLbl = if (fps == 0) "UNLOCK" else "$fps FPS"
        val aspLbl = when (values[EngineSettings.ASPECT] ?: 0) {
            1333 -> "4:3"
            1778 -> "16:9"
            2389 -> "WIDE"
            else -> "PENUH"
        }
        summaryView.text = "${w}×${h} ($pct%)  ·  $fpsLbl  ·  $aspLbl  ·  $rendererInUse"
    }

    private fun render() {
        updateSummary()
        content.removeAllViews()

        // 1. Kualitas Cepat (preset satu ketuk)
        content.addView(choiceRow(
            "Kualitas",
            listOf("Ringan", "Sedang", "Tinggi", "Ultra"),
            activePresetIndex(),
        ) { i ->
            when (i) {
                0 -> applyPreset(55, shadowOn = false, particlesOn = false, glowOn = false)
                1 -> applyPreset(80, shadowOn = false, particlesOn = true, glowOn = false)
                2 -> applyPreset(100, shadowOn = true, particlesOn = true, glowOn = true)
                3 -> applyPreset(150, shadowOn = true, particlesOn = true, glowOn = true)
            }
        })

        // 2. Resolusi (35% - 200%, step 5%, real-time)
        content.addView(resolutionSliderRow())

        // 3. Rasio Aspek
        val aspVals = listOf(0, 1333, 1778, 2389)
        val aspLbls = listOf("Penuh", "4:3", "16:9", "Wide")
        val curAsp = values[EngineSettings.ASPECT] ?: 0
        content.addView(choiceRow("Rasio Aspek", aspLbls, aspVals.indexOf(curAsp).coerceAtLeast(0)) { i ->
            setVal(EngineSettings.ASPECT, aspVals[i])
        })

        // 4. FPS Limit (30, 60, 90, 120, 240, Unlock)
        val fpsVals = listOf(30, 60, 90, 120, 240, 0)
        val fpsLbls = listOf("30", "60", "90", "120", "240", "Max")
        val curFps = values[EngineSettings.FPS_MODE] ?: 60
        val fpsIdx = fpsVals.indexOf(curFps).let { if (it >= 0) it else 1 }
        content.addView(choiceRow("FPS Limit", fpsLbls, fpsIdx) { i ->
            setVal(EngineSettings.FPS_MODE, fpsVals[i])
        })

        // 5. VSync (real-time swapchain recreate)
        val vsyncOn = (values[EngineSettings.VSYNC] ?: 0) == 1
        content.addView(toggleRow("VSync", vsyncOn) { on ->
            setVal(EngineSettings.VSYNC, if (on) 1 else 0)
        })

        // 6. Efek Visual (semua real-time)
        val m = fxOff()
        content.addView(toggleRow("Bayangan", (m and EngineSettings.FX_OFF_SHADOW) == 0) { on ->
            setFxBit(EngineSettings.FX_OFF_SHADOW, !on)
        })
        content.addView(toggleRow("Partikel", (m and EngineSettings.FX_OFF_PARTICLES) == 0) { on ->
            setFxBit(EngineSettings.FX_OFF_PARTICLES, !on)
        })
        content.addView(toggleRow("Efek Glow", (m and EngineSettings.FX_OFF_GLOW) == 0) { on ->
            setFxBit(EngineSettings.FX_OFF_GLOW, !on)
        })

        // 7. FPS Panel
        val meterLbls = listOf("Mati", "FPS", "ms", "Detail")
        content.addView(choiceRow("Panel FPS", meterLbls, (values[EngineSettings.METER] ?: 0).coerceIn(0, 3)) { i ->
            setVal(EngineSettings.METER, i)
        })

        // 8. Render API (butuh restart)
        val renLbls = listOf("Auto", "Vulkan", "GLES")
        val curRen = (values[EngineSettings.RENDERER] ?: 0).coerceIn(0, 2)
        content.addView(choiceRow("Render (butuh restart)", renLbls, curRen) { i ->
            setVal(EngineSettings.RENDERER, i)
        })
    }

    private fun resolutionSliderRow(): View {
        val pct = resPct()
        val (initW, initH) = scaledSize(pct)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.argb(35, 255, 255, 255), 16)
            setPadding(dp(12), dp(12), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(context).apply {
            text = "Resolusi"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val valueLbl = TextView(context).apply {
            text = "$pct% · ${initW}×${initH}"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        top.addView(valueLbl)
        box.addView(top)

        val seek = SeekBar(context).apply {
            max = (200 - 35) / 5 // 33 steps -> 35%..200% in 5% steps
            progress = ((pct - 35) / 5).coerceIn(0, max)
            setPadding(dp(4), dp(8), dp(4), dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    val p = (35 + prog * 5).coerceIn(35, 200)
                    val (w, h) = scaledSize(p)
                    valueLbl.text = "$p% · ${w}×${h}"
                    values[EngineSettings.RES_PCT] = p
                    updateSummary()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val p = (35 + (sb?.progress ?: 0) * 5).coerceIn(35, 200)
                    setVal(EngineSettings.RES_PCT, p, rerender = false)
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    private fun choiceRow(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.argb(35, 255, 255, 255), 16)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        box.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(7))
        })
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEachIndexed { i, lbl ->
            val sel = i == selected
            bar.addView(TextView(context).apply {
                text = lbl
                setTextColor(if (sel) Color.WHITE else Color.argb(220, 255, 255, 255))
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillBg(if (sel) accentRed else Color.argb(24, 255, 255, 255), 11)
                setPadding(dp(3), dp(7), dp(3), dp(7))
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(4) })
        }
        box.addView(bar)
        return box
    }

    private fun toggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.argb(35, 255, 255, 255), 16)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            addView(TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = if (on) "ON" else "OFF"
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                background = pillBg(if (on) accentRed else Color.argb(36, 255, 255, 255), 10)
                setPadding(dp(12), dp(4), dp(12), dp(4))
            })
            setOnClickListener { onChange(!on) }
        }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radDp).toFloat()
        setColor(color)
    }
}
