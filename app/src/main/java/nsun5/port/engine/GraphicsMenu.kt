package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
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
 * Full-screen PS GameDeck × Liquid Glass iOS 27.3 Graphics overlay (zero Compose).
 * Contains the exact 7 NSUN5 graphics settings, 100% synced with Lobby & In-Game menu.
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

    private val accentBlue = Color.parseColor("#3B82F6")
    private val accentAmber = Color.parseColor("#F59E0B")
    private val onAccent = Color.parseColor("#0A0C12")
    private val glassRowBg = Color.argb(26, 255, 255, 255)
    private val glassStroke = Color.argb(38, 255, 255, 255)
    private val values = LinkedHashMap(initial)
    private val card: LinearLayout
    private val content: LinearLayout
    private val summaryView: TextView

    init {
        setBackgroundColor(Color.argb(215, 6, 8, 14))
        isClickable = true
        isFocusable = true

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Liquid(dp(28).toFloat(), density, 0, Lq.T_SHEET)
            val p = dp(22)
            setPadding(p, p, p, p)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(context).apply {
            text = "Grafis"
            setTextColor(Color.WHITE)
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
        })
        summaryView = TextView(context).apply {
            setTextColor(Color.argb(185, 210, 224, 245))
            textSize = 11.5f
            setPadding(0, dp(2), 0, 0)
        }
        titleCol.addView(summaryView)
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))

        header.addView(TextView(context).apply {
            text = "Selesai"
            setTextColor(onAccent)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(Color.WHITE, 16)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setOnClickListener { animateOutAndClose() }
        })
        card.addView(header)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(14) })

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(16), dp(16), dp(16), dp(16))
        })
        setOnClickListener { animateOutAndClose() }
        card.setOnClickListener { /* consume */ }
        render()

        alpha = 0f
        card.scaleX = 0.96f
        card.scaleY = 0.96f
        card.translationY = dp(16).toFloat()
        animate().alpha(1f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        card.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.4f)).start()
    }

    private fun animateOutAndClose() {
        animate().alpha(0f).setDuration(150).withEndAction { close() }.start()
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}
    fun focus() { requestFocus() }
    fun back() { animateOutAndClose() }

    private fun resPct(): Int = (values[EngineSettings.RES_PCT] ?: defaultResPct()).coerceIn(20, 200)

    private fun defaultResPct(): Int {
        val s4 = values[EngineSettings.SCALE4] ?: 4
        return (s4 * 25).coerceIn(20, 200)
    }

    private fun scaledSize(pct: Int): Pair<Int, Int> {
        val baseW = if (panelW > 0) panelW else 1920
        val baseH = if (panelH > 0) panelH else 1080
        val w = ((baseW * pct / 100.0).roundToInt().coerceIn(160, 4096) / 2) * 2
        val h = ((baseH * pct / 100.0).roundToInt().coerceIn(90, 4096) / 2) * 2
        return w to h
    }

    private fun setVal(key: String, v: Int, rerender: Boolean = true) {
        values[key] = v
        onSetting(key, v)
        if (rerender) render() else updateSummary()
    }

    private fun updateSummary() {
        val pct = resPct()
        val (w, h) = scaledSize(pct)
        val texLbl = if (pct >= 100) "HD" else "Smooth"
        val fps = values[EngineSettings.FPS_MODE] ?: 60
        val aspLbl = when (values[EngineSettings.ASPECT] ?: 0) {
            1333 -> "4:3"
            1778 -> "16:9"
            2389 -> "Wide"
            else -> "Full"
        }
        summaryView.text = "${w}×${h} ($pct% · $texLbl)  ·  $aspLbl  ·  $fps FPS  ·  $rendererInUse"
    }

    private fun render() {
        updateSummary()
        content.removeAllViews()

        // 1. Resolusi (20% - 200%, auto HD texture >= 100%, smooth < 100%)
        content.addView(resolutionSliderRow())

        // 2. Rasio Aspek (Full, 4:3, 16:9, Wide)
        val aspVals = listOf(0, 1333, 1778, 2389)
        val aspLbls = listOf("Full", "4:3", "16:9", "Wide")
        val curAsp = values[EngineSettings.ASPECT] ?: 0
        content.addView(choiceRow("Rasio Aspek", aspLbls, aspVals.indexOf(curAsp).coerceAtLeast(0), null) { i ->
            setVal(EngineSettings.ASPECT, aspVals[i])
        })

        // 3. Frame (30, 60, 90, 120)
        val fpsVals = listOf(30, 60, 90, 120)
        val fpsLbls = listOf("30", "60", "90", "120")
        val curFps = values[EngineSettings.FPS_MODE] ?: 60
        val fpsIdx = fpsVals.indexOf(curFps).let { if (it >= 0) it else 1 }
        content.addView(choiceRow("Frame", fpsLbls, fpsIdx, null) { i ->
            setVal(EngineSettings.FPS_MODE, fpsVals[i])
        })

        // 4. Partikel Efek (Full, Off)
        val fxOff = values[EngineSettings.FX_OFF] ?: 0
        val fxIsOff = (fxOff and (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW)) != 0
        content.addView(choiceRow("Partikel Efek", listOf("Full", "Off"), if (fxIsOff) 1 else 0, null) { i ->
            setVal(EngineSettings.FX_OFF, if (i == 0) 0 else (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW))
        })

        // 5. VSync (On, Off)
        val vsyncOn = (values[EngineSettings.VSYNC] ?: 0) == 1
        content.addView(choiceRow("VSync", listOf("On", "Off"), if (vsyncOn) 0 else 1, null) { i ->
            setVal(EngineSettings.VSYNC, if (i == 0) 1 else 0)
        })

        // 6. Perf Overlay (Off, FPS, Full)
        val meterVal = values[EngineSettings.METER] ?: 0
        val meterIdx = when {
            meterVal <= 0 -> 0
            meterVal == 1 -> 1
            else -> 2
        }
        val meterTargets = listOf(0, 1, 3)
        content.addView(choiceRow("Perf Overlay", listOf("Off", "FPS", "Full"), meterIdx, null) { i ->
            setVal(EngineSettings.METER, meterTargets[i])
        })

        // 7. Renderer (Auto, Vulkan, GLES) — Restart badge
        val renLbls = listOf("Auto", "Vulkan", "GLES")
        val curRen = (values[EngineSettings.RENDERER] ?: 0).coerceIn(0, 2)
        content.addView(choiceRow("Renderer", renLbls, curRen, "Restart") { i ->
            setVal(EngineSettings.RENDERER, i)
        })
    }

    private fun resolutionSliderRow(): View {
        val pct = resPct()
        val (initW, initH) = scaledSize(pct)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardRowBg()
            setPadding(dp(16), dp(14), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(context).apply {
            text = "Resolusi"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))

        val badge = TextView(context).apply {
            text = if (pct >= 100) "AUTO HD" else "SMOOTH"
            setTextColor(if (pct >= 100) Color.parseColor("#60A5FA") else Color.argb(200, 220, 228, 240))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(if (pct >= 100) Color.argb(46, 59, 130, 246) else Color.argb(26, 255, 255, 255), 8)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        top.addView(badge, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })

        val valueLbl = TextView(context).apply {
            text = "$pct% · ${initW}×${initH}"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        top.addView(valueLbl)
        box.addView(top)

        val seek = SeekBar(context).apply {
            max = (200 - 20) / 5 // 36 steps -> 20%..200% in 5% steps
            progress = ((pct - 20) / 5).coerceIn(0, max)
            setPadding(dp(2), dp(10), dp(2), dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    val p = (20 + prog * 5).coerceIn(20, 200)
                    val (w, h) = scaledSize(p)
                    valueLbl.text = "$p% · ${w}×${h}"
                    badge.text = if (p >= 100) "AUTO HD" else "SMOOTH"
                    badge.setTextColor(if (p >= 100) Color.parseColor("#60A5FA") else Color.argb(200, 220, 228, 240))
                    badge.background = pillBg(if (p >= 100) Color.argb(46, 59, 130, 246) else Color.argb(26, 255, 255, 255), 8)
                    values[EngineSettings.RES_PCT] = p
                    updateSummary()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val p = (20 + (sb?.progress ?: 0) * 5).coerceIn(20, 200)
                    setVal(EngineSettings.RES_PCT, p, rerender = false)
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    private fun choiceRow(
        title: String,
        options: List<String>,
        selected: Int,
        tag: String?,
        onPick: (Int) -> Unit,
    ): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardRowBg()
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        hdr.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (!tag.isNullOrEmpty()) {
            hdr.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pillBg(Color.argb(42, 245, 158, 11), 8)
                setPadding(dp(7), dp(3), dp(8), dp(3))
                addView(android.widget.ImageView(context).apply {
                    setImageDrawable(nsun5.port.Ic("refresh"))
                    setColorFilter(accentAmber)
                }, LinearLayout.LayoutParams(dp(11), dp(11)).apply { rightMargin = dp(4) })
                addView(TextView(context).apply {
                    text = tag
                    setTextColor(accentAmber)
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                })
            })
        }
        box.addView(hdr)

        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEachIndexed { i, lbl ->
            val sel = i == selected
            bar.addView(TextView(context).apply {
                text = lbl
                setTextColor(if (sel) onAccent else Color.argb(220, 235, 242, 255))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillBg(if (sel) Color.WHITE else Color.argb(22, 255, 255, 255), 12)
                setPadding(dp(6), dp(9), dp(6), dp(9))
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(6) })
        }
        box.addView(bar)
        return box
    }

    private fun cardRowBg(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(18).toFloat()
        setColor(glassRowBg)
        setStroke(dp(1), glassStroke)
    }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radDp).toFloat()
        setColor(color)
    }
}
