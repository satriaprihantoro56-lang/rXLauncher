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
import nsun5.port.touch.PadMap
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

/**
 * Full-screen PS GameDeck × Liquid Glass iOS 27.3 in-game menu (auto-pauses game).
 * Complete settings inside one sleek GameHub-style sidebar shell:
 * Grafis (all 7 NSUN5 settings) · Kontrol · Umum · Sistem.
 */
class GameMenuHost(
    context: Context,
    val state: GameMenuState,
    private val actions: GameMenuActions,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private val onAccent = Color.parseColor("#0A0C12")
    private val accentAmber = Color.parseColor("#F59E0B")
    private val dangerRed = Color.parseColor("#EF4444")
    private val glassRowBg = Color.argb(26, 255, 255, 255)
    private val glassStroke = Color.argb(38, 255, 255, 255)

    private val shell: LinearLayout
    private val navCol: LinearLayout
    private val paneTitle: TextView
    private val paneSub: TextView
    private val content: LinearLayout
    private var activeTab = 0 // 0=Grafis, 1=Kontrol, 2=Umum, 3=Sistem

    private val tabs = listOf("Grafis", "Kontrol", "Umum", "Sistem")

    init {
        setBackgroundColor(Color.argb(218, 6, 8, 14))
        isClickable = true
        isFocusable = true
        visibility = GONE

        // Full-screen Liquid Glass GameDeck shell
        shell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Liquid(dp(28).toFloat(), density, 0, Lq.T_SHEET)
            val p = dp(16)
            setPadding(p, p, p, p)
        }

        // Left PS / GameHub Sidebar Rail
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(Color.argb(22, 255, 255, 255))
                setStroke(dp(1), Color.argb(28, 255, 255, 255))
            }
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }

        sidebar.addView(TextView(context).apply {
            text = "NSUN5"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
            setPadding(dp(6), 0, dp(6), 0)
        })
        sidebar.addView(TextView(context).apply {
            text = "GAME DECK"
            setTextColor(Color.parseColor("#60A5FA"))
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f
            setPadding(dp(6), dp(1), dp(6), dp(12))
        })

        navCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        sidebar.addView(navCol, LinearLayout.LayoutParams(-1, 0, 1f))

        sidebar.addView(TextView(context).apply {
            text = "Lanjutkan"
            setTextColor(onAccent)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(Color.WHITE, 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { actions.resume() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val sideW = dp(164)
        shell.addView(sidebar, LinearLayout.LayoutParams(sideW, -1).apply { rightMargin = dp(16) })

        // Right Main Content Pane
        val rightPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), 0)
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val titleStack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        paneTitle = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        }
        paneSub = TextView(context).apply {
            setTextColor(Color.argb(175, 210, 224, 245))
            textSize = 11.5f
            setPadding(0, dp(2), 0, 0)
        }
        titleStack.addView(paneTitle)
        titleStack.addView(paneSub)
        topBar.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))

        topBar.addView(TextView(context).apply {
            text = if (state.online) "ONLINE" else "PAUSED"
            setTextColor(if (state.online) Color.parseColor("#34D399") else Color.parseColor("#60A5FA"))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            background = pillBg(Color.argb(34, 255, 255, 255), 10)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        })
        rightPane.addView(topBar)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        rightPane.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        shell.addView(rightPane, LinearLayout.LayoutParams(0, -1, 1f))

        addView(shell, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(14), dp(14), dp(14), dp(14))
        })
        setOnClickListener { /* keep full-screen paused until user taps Lanjutkan or Back */ }
        shell.setOnClickListener { /* consume */ }
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}

    val isOpen: Boolean get() = state.open
    val isShowing: Boolean get() = state.open && visibility == VISIBLE

    fun show(byPad: Boolean) {
        state.padNav = byPad
        state.open = true
        state.focusTick++
        render()
        visibility = VISIBLE
        alpha = 0f
        shell.scaleX = 0.96f
        shell.scaleY = 0.96f
        shell.translationY = dp(12).toFloat()
        animate().alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        shell.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(240)
            .setInterpolator(DecelerateInterpolator(1.3f)).start()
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

    private fun setEng(key: String, value: Int, rerender: Boolean = true) {
        state.engine = state.engine + (key to value)
        actions.setting(key, value)
        if (rerender) render()
    }

    private fun renderNav() {
        navCol.removeAllViews()
        tabs.forEachIndexed { idx, lbl ->
            val sel = idx == activeTab
            val item = TextView(context).apply {
                text = lbl
                setTextColor(if (sel) onAccent else Color.argb(215, 225, 232, 245))
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                background = pillBg(if (sel) Color.WHITE else Color.TRANSPARENT, 14)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener {
                    if (activeTab != idx) {
                        activeTab = idx
                        render()
                        content.alpha = 0f
                        content.translationX = dp(12).toFloat()
                        content.animate().alpha(1f).translationX(0f).setDuration(180)
                            .setInterpolator(DecelerateInterpolator()).start()
                    }
                }
            }
            navCol.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

    private fun render() {
        renderNav()
        content.removeAllViews()
        when (activeTab) {
            0 -> renderGraphics()
            1 -> renderControls()
            2 -> renderGeneral()
            else -> renderSystem()
        }
    }

    private fun renderGraphics() {
        val pct = state.get(
            EngineSettings.RES_PCT,
            (state.get(EngineSettings.SCALE4, 4) * 25).coerceIn(20, 200),
        ).coerceIn(20, 200)
        val dm = context.resources.displayMetrics
        val baseW = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1280)
        val baseH = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
        fun sizeStr(p: Int): String {
            val w = ((baseW * p / 100.0).roundToInt().coerceIn(160, 4096) / 2) * 2
            val h = ((baseH * p / 100.0).roundToInt().coerceIn(90, 4096) / 2) * 2
            return "${w}×${h}"
        }
        val texLbl = if (pct >= 100) "HD" else "Smooth"
        paneTitle.text = "Grafis"
        paneSub.text = "${sizeStr(pct)} ($pct% · $texLbl)  ·  ${state.rendererInUse}"

        // 1. Resolusi (20% - 200%, auto HD texture >= 100%, smooth < 100%)
        val resBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardRowBg()
            setPadding(dp(16), dp(14), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        }
        val rTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rTop.addView(TextView(context).apply {
            text = "Resolusi"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val texBadge = TextView(context).apply {
            text = if (pct >= 100) "AUTO HD" else "SMOOTH"
            setTextColor(if (pct >= 100) Color.parseColor("#60A5FA") else Color.argb(200, 220, 228, 240))
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(if (pct >= 100) Color.argb(46, 59, 130, 246) else Color.argb(26, 255, 255, 255), 8)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        rTop.addView(texBadge, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        val resVal = TextView(context).apply {
            text = "$pct% · ${sizeStr(pct)}"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        rTop.addView(resVal)
        resBox.addView(rTop)
        val seek = SeekBar(context).apply {
            max = (200 - 20) / 5
            progress = ((pct - 20) / 5).coerceIn(0, max)
            setPadding(dp(2), dp(8), dp(2), dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    val p = (20 + prog * 5).coerceIn(20, 200)
                    resVal.text = "$p% · ${sizeStr(p)}"
                    val hd = p >= 100
                    texBadge.text = if (hd) "AUTO HD" else "SMOOTH"
                    texBadge.setTextColor(if (hd) Color.parseColor("#60A5FA") else Color.argb(200, 220, 228, 240))
                    texBadge.background = pillBg(if (hd) Color.argb(46, 59, 130, 246) else Color.argb(26, 255, 255, 255), 8)
                    paneSub.text = "${sizeStr(p)} ($p% · ${if (hd) "HD" else "Smooth"})  ·  ${state.rendererInUse}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val p = (20 + (sb?.progress ?: 0) * 5).coerceIn(20, 200)
                    setEng(EngineSettings.RES_PCT, p, rerender = false)
                }
            })
        }
        resBox.addView(seek, LinearLayout.LayoutParams(-1, -2))
        content.addView(resBox)

        // 2. Rasio Aspek (Full, 4:3, 16:9, Wide)
        val aspVals = listOf(0, 1333, 1778, 2389)
        content.addView(choiceItem(
            "Rasio Aspek",
            listOf("Full", "4:3", "16:9", "Wide"),
            aspVals.indexOf(state.get(EngineSettings.ASPECT, 0)).coerceAtLeast(0),
            null
        ) { i -> setEng(EngineSettings.ASPECT, aspVals[i]) })

        // 3. Frame (30, 60, 90, 120)
        val fpsVals = listOf(30, 60, 90, 120)
        val fpsIdx = fpsVals.indexOf(state.get(EngineSettings.FPS_MODE, 60)).let { if (it >= 0) it else 1 }
        content.addView(choiceItem("Frame", listOf("30", "60", "90", "120"), fpsIdx, null) { i ->
            setEng(EngineSettings.FPS_MODE, fpsVals[i])
        })

        // 4. Partikel Efek (Full, Off)
        val fxOff = state.get(EngineSettings.FX_OFF, 0)
        val fxIsOff = (fxOff and (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW)) != 0
        content.addView(choiceItem("Partikel Efek", listOf("Full", "Off"), if (fxIsOff) 1 else 0, null) { i ->
            setEng(EngineSettings.FX_OFF, if (i == 0) 0 else (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW))
        })

        // 5. VSync (On, Off)
        val vsyncOn = state.get(EngineSettings.VSYNC, 0) == 1
        content.addView(choiceItem("VSync", listOf("On", "Off"), if (vsyncOn) 0 else 1, null) { i ->
            setEng(EngineSettings.VSYNC, if (i == 0) 1 else 0)
        })

        // 6. Perf Overlay (Off, FPS, Full)
        val mVal = state.get(EngineSettings.METER, 0)
        val mIdx = when {
            mVal <= 0 -> 0
            mVal == 1 -> 1
            else -> 2
        }
        val mTargets = listOf(0, 1, 3)
        content.addView(choiceItem("Perf Overlay", listOf("Off", "FPS", "Full"), mIdx, null) { i ->
            setEng(EngineSettings.METER, mTargets[i])
        })

        // 7. Renderer (Auto, Vulkan, GLES) — Restart badge
        content.addView(choiceItem(
            "Renderer",
            listOf("Auto", "Vulkan", "GLES"),
            state.get(EngineSettings.RENDERER, 0).coerceIn(0, 2),
            "Restart"
        ) { i -> setEng(EngineSettings.RENDERER, i) })
    }

    private fun renderControls() {
        paneTitle.text = "Kontrol"
        paneSub.text = "Kontrol sentuh, ukuran tombol & gamepad"
        val tc = state.touch

        content.addView(actionItem("Edit Posisi Tombol", Color.WHITE, onAccent) {
            actions.editLayout()
        })

        val touchOn = tc.mode != TouchMode.OFF
        content.addView(choiceItem("Kontrol Sentuh", listOf("On", "Off"), if (touchOn) 0 else 1, null) { i ->
            val next = tc.copy(mode = if (i == 0) TouchMode.AUTO else TouchMode.OFF)
            state.touch = next
            actions.touch(next)
            render()
        })

        // Opasitas tombol sentuh
        val opPct = tc.opacity.coerceIn(0, 100)
        content.addView(sliderCard("Opasitas Tombol", "$opPct%", 0, 100, opPct, "%") { v ->
            val next = state.touch.copy(opacity = v.coerceIn(0, 100))
            state.touch = next
            actions.touch(next)
        })

        // Skala tombol sentuh
        val scPct = (tc.scale * 100f).roundToInt().coerceIn(60, 150)
        content.addView(sliderCard("Ukuran Tombol", "$scPct%", 60, 150, scPct, "%") { v ->
            val next = state.touch.copy(scale = v / 100f)
            state.touch = next
            actions.touch(next)
        })

        if (state.controllers.isNotEmpty()) {
            content.addView(infoCard("Gamepad Terhubung", state.controllers.joinToString("\n")))
        }
        content.addView(actionItem("Reset Mapping Gamepad", Color.argb(38, 255, 255, 255), Color.WHITE) {
            val m = PadMap()
            state.padMap = m
            actions.padMap(m)
            render()
        })
    }

    private fun renderGeneral() {
        paneTitle.text = "Umum"
        paneSub.text = "Orientasi layar & preferensi gameplay"

        content.addView(choiceItem(
            "Orientasi Layar",
            listOf("Lanskap", "Potret", "Auto"),
            state.get(EngineSettings.ORIENTATION, 0).coerceIn(0, 2),
            null
        ) { i -> setEng(EngineSettings.ORIENTATION, i) })

        val mash = state.get(EngineSettings.MASH_PERCENT, 100).coerceIn(100, 200)
        content.addView(sliderCard("Bantuan Mash Tombol", "$mash%", 100, 200, mash, "%") { v ->
            setEng(EngineSettings.MASH_PERCENT, v, rerender = false)
        })

        content.addView(infoCard(
            "Status Engine",
            "Renderer aktif: ${state.rendererInUse}\nRefresh maksimal: ${state.maxRefresh.roundToInt()} Hz"
        ))
    }

    private fun renderSystem() {
        paneTitle.text = "Sistem"
        paneSub.text = "Kontrol sesi permainan"

        content.addView(actionItem("Lanjutkan Game", Color.WHITE, onAccent) {
            actions.resume()
        })
        content.addView(infoCard(
            "Info",
            if (state.online)
                "Mode online sedang berjalan. Game tetap aktif di latar belakang agar tidak putus dari lawan."
            else
                "Game otomatis dijeda saat menu ini terbuka. Semua pengaturan grafis langsung aktif tanpa restart kecuali Renderer."
        ))
        content.addView(actionItem("Keluar ke Lobby", dangerRed, Color.WHITE) {
            actions.quit()
        })
    }

    private fun infoCard(title: String, body: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = cardRowBg()
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
        addView(TextView(context).apply {
            text = body
            setTextColor(Color.argb(185, 215, 224, 240))
            textSize = 11.5f
            setPadding(0, dp(4), 0, 0)
        })
    }

    private fun actionItem(label: String, bg: Int, fg: Int, onClick: () -> Unit): View =
        TextView(context).apply {
            text = label
            setTextColor(fg)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(bg, 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
            setOnClickListener { onClick() }
        }

    private fun choiceItem(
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
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        }
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        hdr.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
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
                    textSize = 9.5f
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
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillBg(if (sel) Color.WHITE else Color.argb(22, 255, 255, 255), 11)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(6) })
        }
        box.addView(bar)
        return box
    }

    private fun sliderCard(
        title: String,
        valueText: String,
        min: Int,
        max: Int,
        current: Int,
        suffix: String,
        onCommit: (Int) -> Unit,
    ): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardRowBg()
            setPadding(dp(16), dp(12), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val valTv = TextView(context).apply {
            text = valueText
            setTextColor(Color.parseColor("#60A5FA"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        top.addView(valTv)
        box.addView(top)
        val seek = SeekBar(context).apply {
            this.max = max - min
            progress = (current - min).coerceIn(0, max - min)
            setPadding(dp(2), dp(6), dp(2), dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    valTv.text = "$v$suffix"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    onCommit(min + (sb?.progress ?: 0))
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))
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
