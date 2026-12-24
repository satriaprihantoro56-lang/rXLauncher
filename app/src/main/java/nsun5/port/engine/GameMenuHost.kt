package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import nsun5.port.Ic
import nsun5.port.data.EngineSettings
import nsun5.port.touch.PadMap
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

class GameMenuHost(
    context: Context,
    val state: GameMenuState,
    private val actions: GameMenuActions,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()
    private fun dpf(v: Float): Float = v * density

    private val accentOrange = Color.parseColor("#FF8A1E")
    private val accentBlue = Color.parseColor("#60A5FA")
    private val dangerRed = Color.parseColor("#FF453A")
    private val textPrimary = Color.parseColor("#F5F7FA")
    private val textSecondary = Color.argb(165, 226, 232, 240)
    private val surfaceShell = Color.argb(232, 16, 18, 24)
    private val surfaceSidebar = Color.argb(190, 22, 25, 33)
    private val surfaceGroup = Color.argb(168, 28, 32, 42)
    private val borderSubtle = Color.argb(28, 255, 255, 255)
    private val dividerColor = Color.argb(20, 255, 255, 255)
    private val segTrackColor = Color.argb(24, 255, 255, 255)
    private val segActiveColor = Color.argb(58, 255, 255, 255)

    private val shell: LinearLayout
    private val navCol: LinearLayout
    private val paneTitle: TextView
    private val paneSub: TextView
    private val content: LinearLayout
    private var activeTab = 0

    private val tabs = listOf(
        "Grafis" to "sliders",
        "Kontrol" to "target",
        "Umum" to "gear",
        "Sistem" to "info",
    )

    init {
        setBackgroundColor(Color.argb(206, 6, 8, 12))
        isClickable = true
        isFocusable = true
        visibility = GONE

        shell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(24f)
                setColor(surfaceShell)
                setStroke(1, borderSubtle)
            }
            elevation = dpf(14f)
        }

        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dpf(24f), dpf(24f), 0f, 0f,
                    0f, 0f, dpf(24f), dpf(24f),
                )
                setColor(surfaceSidebar)
            }
            setPadding(dp(12), dp(18), dp(12), dp(14))
        }

        val brandRow = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(8), dp(14))
        }
        brandRow.addView(TextView(context).apply {
            text = "NSUN5"
            setTextColor(textPrimary)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        })
        brandRow.addView(TextView(context).apply {
            text = if (state.online) "ONLINE" else "PAUSED"
            setTextColor(if (state.online) Color.parseColor("#34D399") else accentOrange)
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f
            setPadding(0, dp(2), 0, 0)
        })
        sidebar.addView(brandRow)

        navCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        sidebar.addView(navCol, LinearLayout.LayoutParams(-1, 0, 1f))

        sidebar.addView(TextView(context).apply {
            text = "Lanjutkan"
            setTextColor(Color.parseColor("#0B0D12"))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(Color.parseColor("#F5F7FA"), 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { actions.resume() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        shell.addView(sidebar, LinearLayout.LayoutParams(dp(152), -1))

        shell.addView(View(context).apply {
            setBackgroundColor(dividerColor)
        }, LinearLayout.LayoutParams(1, -1))

        val rightPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val titleStack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        paneTitle = TextView(context).apply {
            setTextColor(textPrimary)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = -0.01f
        }
        paneSub = TextView(context).apply {
            setTextColor(textSecondary)
            textSize = 11.5f
            setPadding(0, dp(2), 0, 0)
        }
        titleStack.addView(paneTitle)
        titleStack.addView(paneSub)
        topBar.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))

        topBar.addView(FrameLayout(context).apply {
            background = pillBg(Color.argb(24, 255, 255, 255), 16)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            addView(ImageView(context).apply {
                setImageDrawable(Ic("close"))
                setColorFilter(textPrimary)
            }, LayoutParams(dp(14), dp(14), Gravity.CENTER))
            setOnClickListener { actions.resume() }
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        rightPane.addView(topBar)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, LayoutParams(-1, -2))
        rightPane.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        shell.addView(rightPane, LinearLayout.LayoutParams(0, -1, 1f))

        addView(shell, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(16), dp(14), dp(16), dp(14))
        })
        setOnClickListener { }
        shell.setOnClickListener { }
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
        shell.translationY = dpf(10f)
        animate().alpha(1f).setDuration(190).setInterpolator(DecelerateInterpolator()).start()
        shell.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(230)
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
        tabs.forEachIndexed { idx, (lbl, iconName) ->
            val sel = idx == activeTab
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (sel) pillBg(segActiveColor, 11) else null
                setPadding(dp(11), dp(9), dp(11), dp(9))
                addView(ImageView(context).apply {
                    setImageDrawable(Ic(iconName))
                    setColorFilter(if (sel) accentOrange else textSecondary)
                }, LinearLayout.LayoutParams(dp(15), dp(15)).apply { rightMargin = dp(10) })
                addView(TextView(context).apply {
                    text = lbl
                    setTextColor(if (sel) textPrimary else textSecondary)
                    textSize = 13f
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                })
                setOnClickListener {
                    if (activeTab != idx) {
                        activeTab = idx
                        render()
                        content.alpha = 0f
                        content.translationY = dpf(8f)
                        content.animate().alpha(1f).translationY(0f).setDuration(170)
                            .setInterpolator(DecelerateInterpolator()).start()
                    }
                }
            }
            navCol.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) })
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

        val group1 = insetGroup()

        val resRow = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(12))
        }
        val rTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rTop.addView(TextView(context).apply {
            text = "Resolusi"
            setTextColor(textPrimary)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val texBadge = TextView(context).apply {
            text = if (pct >= 100) "HD" else "Smooth"
            setTextColor(if (pct >= 100) accentBlue else textSecondary)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(if (pct >= 100) Color.argb(40, 59, 130, 246) else Color.argb(22, 255, 255, 255), 7)
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }
        rTop.addView(texBadge, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        val resVal = TextView(context).apply {
            text = "$pct% · ${sizeStr(pct)}"
            setTextColor(textPrimary)
            textSize = 12f
        }
        rTop.addView(resVal)
        resRow.addView(rTop)

        val seek = iosSeekBar(max = (200 - 20) / 5, progress = ((pct - 20) / 5).coerceIn(0, 36)).apply {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    val p = (20 + prog * 5).coerceIn(20, 200)
                    resVal.text = "$p% · ${sizeStr(p)}"
                    val hd = p >= 100
                    texBadge.text = if (hd) "HD" else "Smooth"
                    texBadge.setTextColor(if (hd) accentBlue else textSecondary)
                    texBadge.background = pillBg(if (hd) Color.argb(40, 59, 130, 246) else Color.argb(22, 255, 255, 255), 7)
                    paneSub.text = "${sizeStr(p)} ($p% · ${if (hd) "HD" else "Smooth"})  ·  ${state.rendererInUse}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val p = (20 + (sb?.progress ?: 0) * 5).coerceIn(20, 200)
                    setEng(EngineSettings.RES_PCT, p, rerender = false)
                }
            })
        }
        resRow.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        group1.addView(resRow)

        val aspVals = listOf(0, 1333, 1778, 2389)
        addDivider(group1)
        group1.addView(segmentedRow(
            "Rasio Aspek",
            listOf("Full", "4:3", "16:9", "Wide"),
            aspVals.indexOf(state.get(EngineSettings.ASPECT, 0)).coerceAtLeast(0),
            null
        ) { i -> setEng(EngineSettings.ASPECT, aspVals[i]) })

        val fpsVals = listOf(30, 60, 90, 120)
        val fpsIdx = fpsVals.indexOf(state.get(EngineSettings.FPS_MODE, 60)).let { if (it >= 0) it else 1 }
        addDivider(group1)
        group1.addView(segmentedRow("Frame", listOf("30", "60", "90", "120"), fpsIdx, null) { i ->
            setEng(EngineSettings.FPS_MODE, fpsVals[i])
        })
        content.addView(group1)

        val group2 = insetGroup()
        val fxOff = state.get(EngineSettings.FX_OFF, 0)
        val fxIsOff = (fxOff and (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW)) != 0
        group2.addView(segmentedRow("Partikel Efek", listOf("Full", "Off"), if (fxIsOff) 1 else 0, null) { i ->
            setEng(EngineSettings.FX_OFF, if (i == 0) 0 else (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW))
        })

        addDivider(group2)
        val vsyncOn = state.get(EngineSettings.VSYNC, 0) == 1
        group2.addView(segmentedRow("VSync", listOf("On", "Off"), if (vsyncOn) 0 else 1, null) { i ->
            setEng(EngineSettings.VSYNC, if (i == 0) 1 else 0)
        })

        addDivider(group2)
        val mVal = state.get(EngineSettings.METER, 0)
        val mIdx = when {
            mVal <= 0 -> 0
            mVal == 1 -> 1
            else -> 2
        }
        val mTargets = listOf(0, 1, 3)
        group2.addView(segmentedRow("Perf Overlay", listOf("Off", "FPS", "Full"), mIdx, null) { i ->
            setEng(EngineSettings.METER, mTargets[i])
        })

        addDivider(group2)
        group2.addView(segmentedRow(
            "Renderer",
            listOf("Auto", "Vulkan", "GLES"),
            state.get(EngineSettings.RENDERER, 0).coerceIn(0, 2),
            "Restart"
        ) { i -> setEng(EngineSettings.RENDERER, i) })
        content.addView(group2)
    }

    private fun renderControls() {
        paneTitle.text = "Kontrol"
        paneSub.text = "Tata letak tombol sentuh & gamepad"
        val tc = state.touch

        val group = insetGroup()
        val touchOn = tc.mode != TouchMode.OFF
        group.addView(segmentedRow("Kontrol Sentuh", listOf("On", "Off"), if (touchOn) 0 else 1, null) { i ->
            val next = tc.copy(mode = if (i == 0) TouchMode.AUTO else TouchMode.OFF)
            state.touch = next
            actions.touch(next)
            render()
        })

        addDivider(group)
        val opPct = tc.opacity.coerceIn(0, 100)
        group.addView(sliderRow("Opasitas Tombol", "$opPct%", 0, 100, opPct, "%") { v ->
            val next = state.touch.copy(opacity = v.coerceIn(0, 100))
            state.touch = next
            actions.touch(next)
        })

        addDivider(group)
        val scPct = (tc.scale * 100f).roundToInt().coerceIn(60, 150)
        group.addView(sliderRow("Ukuran Tombol", "$scPct%", 60, 150, scPct, "%") { v ->
            val next = state.touch.copy(scale = v / 100f)
            state.touch = next
            actions.touch(next)
        })
        content.addView(group)

        content.addView(actionButton("Edit Posisi Tombol", Color.parseColor("#F5F7FA"), Color.parseColor("#0B0D12")) {
            actions.editLayout()
        })

        if (state.controllers.isNotEmpty()) {
            content.addView(infoCard("Gamepad Terhubung", state.controllers.joinToString("\n")))
        }
        content.addView(actionButton("Reset Mapping Gamepad", Color.argb(30, 255, 255, 255), textPrimary) {
            val m = PadMap()
            state.padMap = m
            actions.padMap(m)
            render()
        })
    }

    private fun renderGeneral() {
        paneTitle.text = "Umum"
        paneSub.text = "Orientasi layar & preferensi gameplay"

        val group = insetGroup()
        group.addView(segmentedRow(
            "Orientasi Layar",
            listOf("Lanskap", "Potret", "Auto"),
            state.get(EngineSettings.ORIENTATION, 0).coerceIn(0, 2),
            null
        ) { i -> setEng(EngineSettings.ORIENTATION, i) })

        addDivider(group)
        val mash = state.get(EngineSettings.MASH_PERCENT, 100).coerceIn(100, 200)
        group.addView(sliderRow("Bantuan Mash Tombol", "$mash%", 100, 200, mash, "%") { v ->
            setEng(EngineSettings.MASH_PERCENT, v, rerender = false)
        })
        content.addView(group)

        content.addView(infoCard(
            "Status Engine",
            "Renderer aktif: ${state.rendererInUse}\nRefresh maksimal: ${state.maxRefresh.roundToInt()} Hz"
        ))
    }

    private fun renderSystem() {
        paneTitle.text = "Sistem"
        paneSub.text = "Kontrol sesi permainan"

        content.addView(actionButton("Lanjutkan Game", Color.parseColor("#F5F7FA"), Color.parseColor("#0B0D12")) {
            actions.resume()
        })
        content.addView(infoCard(
            "Info",
            if (state.online)
                "Mode online sedang berjalan. Game tetap aktif agar tidak putus dari lawan."
            else
                "Game otomatis dijeda saat menu ini terbuka. Pengaturan grafis langsung aktif kecuali Renderer."
        ))
        content.addView(actionButton("Keluar ke Lobby", Color.argb(46, 255, 69, 58), dangerRed) {
            actions.quit()
        })
    }

    private fun insetGroup(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(16f)
            setColor(surfaceGroup)
            setStroke(1, borderSubtle)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }

    private fun addDivider(group: LinearLayout) {
        group.addView(View(context).apply {
            setBackgroundColor(dividerColor)
        }, LinearLayout.LayoutParams(-1, 1).apply {
            leftMargin = dp(16)
            rightMargin = dp(16)
        })
    }

    private fun segmentedRow(
        title: String,
        options: List<String>,
        selected: Int,
        tag: String?,
        onPick: (Int) -> Unit,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(14), dp(11))
        }

        val left = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        left.addView(TextView(context).apply {
            text = title
            setTextColor(textPrimary)
            textSize = 13.5f
            typeface = Typeface.DEFAULT
        })
        if (!tag.isNullOrEmpty()) {
            left.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pillBg(Color.argb(34, 255, 138, 30), 7)
                setPadding(dp(6), dp(2), dp(7), dp(2))
                addView(ImageView(context).apply {
                    setImageDrawable(Ic("refresh"))
                    setColorFilter(accentOrange)
                }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(3) })
                addView(TextView(context).apply {
                    text = tag
                    setTextColor(accentOrange)
                    textSize = 9.5f
                    typeface = Typeface.DEFAULT_BOLD
                })
            }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        }
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))

        val segTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(segTrackColor, 10)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val optMinW = if (options.size >= 4) dp(48) else dp(58)
        options.forEachIndexed { i, lbl ->
            val sel = i == selected
            segTrack.addView(TextView(context).apply {
                text = lbl
                setTextColor(if (sel) textPrimary else textSecondary)
                textSize = 11.5f
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                minWidth = optMinW
                background = if (sel) GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpf(8f)
                    setColor(segActiveColor)
                    setStroke(1, Color.argb(40, 255, 255, 255))
                } else null
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { onPick(i) }
            })
        }
        row.addView(segTrack, LinearLayout.LayoutParams(-2, -2))
        return row
    }

    private fun sliderRow(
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
            setPadding(dp(16), dp(12), dp(16), dp(10))
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(context).apply {
            text = title
            setTextColor(textPrimary)
            textSize = 13.5f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val valTv = TextView(context).apply {
            text = valueText
            setTextColor(accentOrange)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        top.addView(valTv)
        box.addView(top)

        val seek = iosSeekBar(max = max - min, progress = (current - min).coerceIn(0, max - min)).apply {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    valTv.text = "${min + p}$suffix"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    onCommit(min + (sb?.progress ?: 0))
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        return box
    }

    private fun iosSeekBar(max: Int, progress: Int): SeekBar = SeekBar(context).apply {
        this.max = max
        this.progress = progress
        splitTrack = false
        setPadding(dp(10), dp(6), dp(10), dp(6))
        val bgTrack = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(4f)
            setColor(Color.argb(46, 255, 255, 255))
            setSize(1, dp(5))
        }
        val fillTrack = ClipDrawable(
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(4f)
                setColor(accentOrange)
                setSize(1, dp(5))
            },
            Gravity.START,
            ClipDrawable.HORIZONTAL,
        )
        progressDrawable = LayerDrawable(arrayOf(bgTrack, fillTrack)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
            setLayerHeight(0, dp(5))
            setLayerHeight(1, dp(5))
            setLayerGravity(0, Gravity.CENTER_VERTICAL)
            setLayerGravity(1, Gravity.CENTER_VERTICAL)
        }
        thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(19), dp(19))
            setColor(Color.WHITE)
            setStroke(1, Color.argb(42, 0, 0, 0))
        }
    }

    private fun infoCard(title: String, body: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(14f)
            setColor(surfaceGroup)
            setStroke(1, borderSubtle)
        }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        addView(TextView(context).apply {
            text = title
            setTextColor(textPrimary)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
        addView(TextView(context).apply {
            text = body
            setTextColor(textSecondary)
            textSize = 11.5f
            setPadding(0, dp(4), 0, 0)
        })
    }

    private fun actionButton(label: String, bg: Int, fg: Int, onClick: () -> Unit): View =
        TextView(context).apply {
            text = label
            setTextColor(fg)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(bg, 12)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            setOnClickListener { onClick() }
        }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(radDp.toFloat())
        setColor(color)
    }
}
