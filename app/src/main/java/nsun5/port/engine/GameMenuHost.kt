package nsun5.port.engine

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import nsun5.port.BuildInfo
import nsun5.port.Fx
import nsun5.port.Ic
import nsun5.port.LiquidSwitch
import nsun5.port.Rxl
import nsun5.port.Sfx
import nsun5.port.data.EngineSettings
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDrivers
import nsun5.port.data.IsoImage
import nsun5.port.data.LogExport
import nsun5.port.data.Mods
import nsun5.port.data.SaveManager
import nsun5.port.data.TexturePacks
import nsun5.port.touch.PadMap
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

/**
 * In-game Liquid Glass settings overlay (iOS style, NSUN5 theme, pure Kotlin).
 * Zero lobby dependency; smooth 120fps-ready GPU animations and restart notifications.
 */
class GameMenuHost(
    context: Context,
    val state: GameMenuState,
    private val actions: GameMenuActions,
) : FrameLayout(context) {

    private val drivers = GpuDrivers(context, context.contentResolver)
    private val paths = GamePaths(context).also { it.ensure() }
    private val texPacks = TexturePacks(context, paths, context.contentResolver)
    private val mods = Mods(context, paths, context.contentResolver)
    private var uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val blurLayer = View(context)
    private val dimLayer = View(context)
    private val glassCard = LinearLayout(context)
    private val subtitle = makeText("", 11f, COLOR_DIM, 400)
    private val tabContainer = FrameLayout(context)
    private val tabIndicator = View(context)
    private val tabRow = LinearLayout(context)
    private val tabLabels = mutableListOf<TextView>()
    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    private val restartBar = LinearLayout(context)
    private val restartText = makeText("", 12f, COLOR_TEXT, 600)
    private val restartSub = makeText("", 10.5f, COLOR_DIM, 400)

    private var restartPromptOverlay: FrameLayout? = null
    private var activeTab = 0
    private var promptedThisOpen = false

    private val tabs = listOf("Grafis", "Kontrol", "Online", "Mod", "Sistem")

    init {
        isClickable = true
        isFocusable = true
        visibility = GONE
        clipChildren = false
        clipToPadding = false

        // Backdrop blur / scrim
        blurLayer.setBackgroundColor(Color.TRANSPARENT)
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                blurLayer.setRenderEffect(RenderEffect.createBlurEffect(28f, 28f, Shader.TileMode.CLAMP))
            }
        }
        addView(blurLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        dimLayer.setBackgroundColor(Color.argb(176, 6, 8, 12))
        dimLayer.setOnClickListener { handleResumeTapped() }
        addView(dimLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Floating Liquid Glass card
        glassCard.orientation = LinearLayout.VERTICAL
        glassCard.background = makeGlassCardDrawable(dp(24).toFloat())
        glassCard.elevation = dp(18).toFloat()
        glassCard.setPadding(dp(22), dp(16), dp(22), dp(14))
        glassCard.isClickable = true
        glassCard.clipToOutline = true

        // Header
        val head = hLine()
        val backBtn = makeGlassIconButton("back") { handleResumeTapped() }
        head.addView(backBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        val titleCol = vCol().apply { setPadding(dp(12), 0, dp(10), 0) }
        val badgeText = if (state.online) "NSUN5  ·  ONLINE" else "NSUN5  ·  PENGATURAN"
        titleCol.addView(
            makeText(badgeText, 9.5f, COLOR_ORANGE, 700).apply { letterSpacing = 0.14f }
        )
        titleCol.addView(makeText("Menu Game", 19f, COLOR_TEXT, 700))
        titleCol.addView(subtitle)
        head.addView(titleCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val resumeBtn = makePill("Lanjutkan", primary = true) { handleResumeTapped() }
        head.addView(resumeBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)))
        glassCard.addView(head, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Sliding iOS Liquid Glass segmented tab bar
        tabContainer.background = makeGlassSurfaceDrawable(dp(16).toFloat(), alphaFill = 0x1A, alphaStroke = 0x26)
        tabContainer.setPadding(dp(3), dp(3), dp(3), dp(3))

        tabIndicator.background = GradientDrawable().apply {
            cornerRadius = dp(13).toFloat()
            colors = intArrayOf(0x3DFFFFFF, 0x1EFFFFFF)
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(maxOf(1, (0.8f * density()).roundToInt()), 0x45FFFFFF)
        }
        tabContainer.addView(tabIndicator, LayoutParams(0, dp(32)))

        tabRow.orientation = LinearLayout.HORIZONTAL
        tabRow.gravity = Gravity.CENTER_VERTICAL
        tabs.forEachIndexed { i, title ->
            val tv = makeText(title, 12.5f, if (i == 0) COLOR_TEXT else COLOR_DIM, 600).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (activeTab != i) {
                        Sfx.click()
                        activeTab = i
                        updateTabBar(animate = true)
                        renderContent(animate = true)
                        scroll.scrollTo(0, 0)
                    }
                }
            }
            applyPressScale(tv, 0.94f)
            tabLabels.add(tv)
            tabRow.addView(tv, LinearLayout.LayoutParams(0, dp(32), 1f))
        }
        tabContainer.addView(tabRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(32)))

        glassCard.addView(
            tabContainer,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
                bottomMargin = dp(10)
            },
        )

        // Scrollable content area
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, 0, 0, dp(12))
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        glassCard.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Floating Restart Notification Bar
        restartBar.orientation = LinearLayout.HORIZONTAL
        restartBar.gravity = Gravity.CENTER_VERTICAL
        restartBar.background = makeRestartBarDrawable(dp(16).toFloat())
        restartBar.setPadding(dp(14), dp(9), dp(10), dp(9))
        restartBar.visibility = GONE

        val rTextCol = vCol().apply { setPadding(0, 0, dp(10), 0) }
        rTextCol.addView(restartText)
        rTextCol.addView(restartSub)
        restartBar.addView(rTextCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val laterBtn = makePill("Nanti", primary = false) {
            state.restartBannerDismissed = true
            hideRestartBar(animate = true)
        }
        restartBar.addView(laterBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply {
            rightMargin = dp(6)
        })

        val restartNowBtn = makePill("Restart", primary = true) {
            actions.restart()
        }
        restartBar.addView(restartNowBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)))

        glassCard.addView(
            restartBar,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        val dm = resources.displayMetrics
        val cardW = (dm.widthPixels * 0.84f).roundToInt().coerceIn(dp(460), dp(820))
        val cardH = (dm.heightPixels * 0.94f).roundToInt().coerceIn(dp(280), dp(520))
        addView(glassCard, LayoutParams(cardW, cardH, Gravity.CENTER))
    }

    override fun onDetachedFromWindow() {
        uiScope.cancel()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }

    private fun density(): Float = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density()).roundToInt()

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}

    val isOpen: Boolean get() = state.open
    val isShowing: Boolean get() = state.open && visibility == VISIBLE

    fun show(byPad: Boolean) {
        state.padNav = byPad
        state.open = true
        state.focusTick++
        promptedThisOpen = false
        (context as? Activity)?.window?.let { Fx.boostRefreshRate(it) }

        val dm = resources.displayMetrics
        val cardW = (dm.widthPixels * 0.84f).roundToInt().coerceIn(dp(460), dp(820))
        val cardH = (dm.heightPixels * 0.94f).roundToInt().coerceIn(dp(280), dp(520))
        glassCard.layoutParams = LayoutParams(cardW, cardH, Gravity.CENTER)

        updateTabBar(animate = false)
        renderContent(animate = false)
        syncRestartBar(animate = false)

        visibility = VISIBLE
        dimLayer.alpha = 0f
        glassCard.alpha = 0f
        glassCard.scaleX = 0.94f
        glassCard.scaleY = 0.94f
        glassCard.translationY = dp(14).toFloat()

        dimLayer.animate().alpha(1f).setDuration(200).start()
        glassCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(300)
            .setInterpolator(Fx.IOS_SPRING)
            .start()

        tabContainer.post { updateTabIndicator(animate = false) }
        requestFocus()
    }

    fun hide() {
        state.open = false
        state.capture = null
        state.overlay = null
        state.confirmQuit = false
        dismissRestartPrompt()

        dimLayer.animate().alpha(0f).setDuration(150).start()
        glassCard.animate()
            .alpha(0f)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .translationY(dp(8).toFloat())
            .setDuration(160)
            .setInterpolator(Fx.IOS_EXIT)
            .withEndAction { visibility = GONE }
            .start()
    }

    fun stepAside() {
        state.capture = null
        visibility = GONE
    }

    fun comeBack() {
        visibility = VISIBLE
        renderContent(animate = false)
        syncRestartBar(animate = false)
        requestFocus()
    }

    fun ensureFocus() {
        if (!hasFocus()) requestFocus()
    }

    private fun handleResumeTapped() {
        if (state.hasPendingRestart() && !state.restartBannerDismissed && !promptedThisOpen) {
            promptedThisOpen = true
            showRestartPrompt(closeOnLater = true)
            return
        }
        actions.resume()
    }

    private fun flagRestart(reason: String) {
        state.markRestart(reason)
        syncRestartBar(animate = true)
        showRestartPrompt(closeOnLater = false)
    }

    private fun syncRestartBar(animate: Boolean) {
        if (state.hasPendingRestart() && !state.restartBannerDismissed) {
            restartText.text = "Perlu restart untuk menerapkan perubahan"
            restartSub.text = state.pendingRestart.joinToString(" · ")
            if (restartBar.visibility != VISIBLE) {
                restartBar.visibility = VISIBLE
                if (animate) {
                    restartBar.alpha = 0f
                    restartBar.translationY = dp(10).toFloat()
                    restartBar.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(240)
                        .setInterpolator(Fx.IOS_SPRING)
                        .start()
                } else {
                    restartBar.alpha = 1f
                    restartBar.translationY = 0f
                }
            }
        } else {
            hideRestartBar(animate)
        }
    }

    private fun hideRestartBar(animate: Boolean) {
        if (restartBar.visibility != VISIBLE) return
        if (!animate) {
            restartBar.visibility = GONE
            return
        }
        restartBar.animate()
            .alpha(0f)
            .translationY(dp(8).toFloat())
            .setDuration(150)
            .setInterpolator(Fx.IOS_EXIT)
            .withEndAction { restartBar.visibility = GONE }
            .start()
    }

    private fun showRestartPrompt(closeOnLater: Boolean) {
        dismissRestartPrompt()
        val overlay = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(140, 0, 0, 0))
            isClickable = true
            setOnClickListener { dismissRestartPrompt() }
        }
        val box = vCol().apply {
            background = makeGlassCardDrawable(dp(22).toFloat())
            setPadding(dp(22), dp(20), dp(22), dp(18))
            isClickable = true
            elevation = dp(24).toFloat()
        }
        box.addView(makeText("Restart Game?", 17f, COLOR_TEXT, 700))
        box.addView(
            makeText(
                "Perubahan berikut aktif setelah game dibuka ulang: ${state.pendingRestart.joinToString(", ")}.",
                12.5f, COLOR_DIM, 400,
            ).apply { setPadding(0, dp(6), 0, dp(16)) }
        )
        val btnRow = hLine().apply { gravity = Gravity.END }
        btnRow.addView(
            makePill("Nanti", primary = false) {
                state.restartBannerDismissed = true
                dismissRestartPrompt()
                if (closeOnLater) actions.resume()
            },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)).apply { rightMargin = dp(8) },
        )
        btnRow.addView(
            makePill("Restart Sekarang", primary = true) {
                dismissRestartPrompt()
                actions.restart()
            },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)),
        )
        box.addView(btnRow)
        overlay.addView(box, LayoutParams(dp(360), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        restartPromptOverlay = overlay

        overlay.alpha = 0f
        box.scaleX = 0.92f
        box.scaleY = 0.92f
        overlay.animate().alpha(1f).setDuration(180).start()
        box.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(Fx.IOS_SPRING).start()
    }

    private fun dismissRestartPrompt() {
        val ov = restartPromptOverlay ?: return
        restartPromptOverlay = null
        (ov.parent as? ViewGroup)?.removeView(ov)
    }

    private fun updateTabBar(animate: Boolean) {
        tabLabels.forEachIndexed { i, tv ->
            val selected = i == activeTab
            tv.setTextColor(if (selected) COLOR_TEXT else COLOR_DIM)
            tv.typeface = Rxl.font(context, if (selected) 700 else 500)
        }
        updateTabIndicator(animate)
    }

    private fun updateTabIndicator(animate: Boolean) {
        val totalW = tabRow.width
        if (totalW <= 0 || tabs.isEmpty()) return
        val itemW = totalW / tabs.size
        val lp = tabIndicator.layoutParams as LayoutParams
        if (lp.width != itemW) {
            lp.width = itemW
            tabIndicator.layoutParams = lp
        }
        val targetX = (activeTab * itemW).toFloat()
        if (animate) {
            tabIndicator.animate()
                .translationX(targetX)
                .setDuration(260)
                .setInterpolator(Fx.IOS_SPRING)
                .start()
        } else {
            tabIndicator.translationX = targetX
        }
    }

    private fun setEng(key: String, value: Int, restartReason: String? = null) {
        val old = state.engine[key]
        state.engine = state.engine + (key to value)
        actions.setting(key, value)
        if (restartReason != null && old != value) {
            flagRestart(restartReason)
        }
        rerender()
    }

    private fun rerender() {
        val y = scroll.scrollY
        renderContent(animate = false)
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun renderContent(animate: Boolean) {
        content.removeAllViews()
        val drvName = drivers.selected()?.name ?: "Driver Sistem"
        subtitle.text = "${state.rendererInUse} · $drvName · Engine ${BuildInfo.ENGINE_VERSION}"

        when (activeTab) {
            0 -> buildGraphicsTab()
            1 -> buildControlsTab()
            2 -> buildOnlineTab()
            3 -> buildModsTab()
            else -> buildSystemTab()
        }

        if (animate) {
            content.alpha = 0f
            content.translationY = dp(10).toFloat()
            content.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220)
                .setInterpolator(Fx.IOS_SPRING)
                .start()
        }
    }

    private fun buildGraphicsTab() {
        val pct = state.get(EngineSettings.RES_PCT, state.get(EngineSettings.SCALE4, 4) * 25).coerceIn(25, 200)
        val dm = context.resources.displayMetrics
        val baseW = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1280)
        val baseH = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
        fun resLabel(p: Int): String {
            val w = ((baseW * p / 100.0).roundToInt().coerceIn(160, 4096) / 2) * 2
            val h = ((baseH * p / 100.0).roundToInt().coerceIn(90, 4096) / 2) * 2
            return "$p% · ${w}x${h}"
        }

        sectionLabel("PRESET")
        val pg = glassGroup()
        val presets = listOf(Triple(50, 30, 11), Triple(75, 60, 8), Triple(100, 60, 0), Triple(150, 60, 0))
        val current = Triple(pct, state.get(EngineSettings.FPS_MODE, 60), state.get(EngineSettings.FX_OFF, 0))
        addRow(
            pg, null, "Kualitas", null,
            trailing = listOf(
                makeSegments(listOf("Hemat", "Seimbang", "HD", "Ultra"), presets.indexOf(current)) {
                    val (res, fps, off) = presets[it]
                    setEng(EngineSettings.RES_PCT, res)
                    setEng(EngineSettings.FPS_MODE, fps)
                    setEng(EngineSettings.FX_OFF, off)
                }
            ),
        )

        sectionLabel("EFEK")
        val fg = glassGroup()
        val fx = state.get(EngineSettings.FX_OFF, 0)
        for ((bit, title) in listOf(1 to "Bayangan", 8 to "Glow")) {
            addRow(
                fg, null, title, "Matikan biar lebih ringan",
                trailing = listOf(makeSwitch(fx and bit == 0) { on ->
                    val now = state.get(EngineSettings.FX_OFF, 0)
                    setEng(EngineSettings.FX_OFF, if (on) now and bit.inv() else now or bit)
                }),
            )
        }
        addRow(
            fg, null, "Tekstur Akurat", "Untuk bagian karakter hilang, lebih berat",
            trailing = listOf(makeSwitch(state.get(EngineSettings.ACCURATE, 0) != 0) { on ->
                setEng(EngineSettings.ACCURATE, if (on) 1 else 0, "Tekstur Akurat")
            }),
        )

        addRow(
            fg, null, "VU1 Native", "Matikan untuk cek tekstur hitam, lebih berat",
            trailing = listOf(makeSwitch(state.get(EngineSettings.VU_NATIVE, 1) != 0) { on ->
                setEng(EngineSettings.VU_NATIVE, if (on) 1 else 0, "VU1 Native")
            }),
        )

        addRow(
            fg, null, "Renderer di Core Besar", "Lebih kencang saat battle; matikan kalau HP cepat panas",
            trailing = listOf(makeSwitch(state.get(EngineSettings.PIN_RENDER, 1) != 0) { on ->
                setEng(EngineSettings.PIN_RENDER, if (on) 1 else 0, "Renderer di Core Besar")
            }),
        )

        sectionLabel("TAMPILAN")
        val g = glassGroup()
        addRow(
            g, null, "Teks Game Bahasa Indonesia", "Mati = Inggris. Terjemahan mesin, gambar tetap Inggris",
            trailing = listOf(makeSwitch(state.get(EngineSettings.TEXT_ID, 0) != 0) { on ->
                setEng(EngineSettings.TEXT_ID, if (on) 1 else 0, "Teks Game")
            }),
        )
        addRow(
            g, null, "Frame Tambahan", "FPS di atas frame asli game, hanya saat HP masih longgar",
            trailing = listOf(makeSwitch(state.get(EngineSettings.EXTRA_FRAMES, 0) != 0) { on ->
                setEng(EngineSettings.EXTRA_FRAMES, if (on) 1 else 0, "Frame Tambahan")
            }),
        )
        addRow(
            g, null, "VSync", "Kurangi gambar robek",
            trailing = listOf(makeSwitch(state.get(EngineSettings.VSYNC, 1) != 0) { on ->
                setEng(EngineSettings.VSYNC, if (on) 1 else 0)
            }),
        )
        addSlider(g, "Resolusi Internal", 25, 200, pct, 5, ::resLabel) { setEng(EngineSettings.RES_PCT, it) }

        val aspects = listOf(1333, 1778, 2333, 0)
        addRow(
            g, null, "Rasio Layar", "Penuh = ditarik selebar layar (bisa terlihat gepeng)",
            trailing = listOf(
                makeSegments(
                    listOf("4:3", "16:9", "21:9", "Penuh"),
                    aspects.indexOf(state.get(EngineSettings.ASPECT, 2333)).coerceAtLeast(0),
                ) { setEng(EngineSettings.ASPECT, aspects[it]) }
            ),
        )

        val meters = listOf(0, 1, 3)
        addRow(
            g, null, "Penampil FPS", null,
            trailing = listOf(
                makeSegments(
                    listOf("Mati", "FPS", "Lengkap"),
                    meters.indexOf(state.get(EngineSettings.METER, 0)).coerceAtLeast(0),
                ) { setEng(EngineSettings.METER, meters[it]) }
            ),
        )

        val rates = listOf(30, 60, 90, 120, 240, 0)
        addRow(
            g, null, "Limit FPS", null,
            trailing = listOf(
                makeSegments(
                    rates.map { if (it == 0) "Max" else it.toString() },
                    rates.indexOf(state.get(EngineSettings.FPS_MODE, 60)).let { if (it >= 0) it else 1 },
                ) { setEng(EngineSettings.FPS_MODE, rates[it]) }
            ),
        )

    }

    private fun buildControlsTab() {
        val tc = state.touch
        sectionLabel("TOMBOL SENTUH")
        val g = glassGroup()
        addRow(
            g, null, "Tampilkan Kontrol Sentuh", null,
            trailing = listOf(
                makeSwitch(tc.mode != TouchMode.OFF) { on ->
                    val next = state.touch.copy(mode = if (on) TouchMode.AUTO else TouchMode.OFF)
                    state.touch = next
                    actions.touch(next)
                    rerender()
                }
            ),
        )
        addSlider(g, "Opasitas Tombol", 0, 100, tc.opacity.coerceIn(0, 100), 1, { "$it%" }) { v ->
            val next = state.touch.copy(opacity = v)
            state.touch = next
            actions.touch(next)
        }
        addSlider(g, "Ukuran Tombol", 60, 150, (tc.scale * 100f).roundToInt().coerceIn(60, 150), 1, { "$it%" }) { v ->
            val next = state.touch.copy(scale = v / 100f)
            state.touch = next
            actions.touch(next)
        }

        sectionLabel("TATA LETAK & GAMEPAD")
        val more = glassGroup()
        addRow(more, "target", "Edit Posisi HUD", "Geser dan atur tiap tombol (icon asli tetap)") {
            actions.editLayout()
        }
        addRow(
            more, "sliders", "Reset Mapping Gamepad",
            if (state.controllers.isEmpty()) "Tidak ada gamepad terhubung" else state.controllers.joinToString(),
        ) {
            val map = PadMap()
            state.padMap = map
            actions.padMap(map)
            toast("Mapping gamepad di-reset")
        }
    }

    private fun buildOnlineTab() {
        val blocked = actions.onlineBlocked()
        sectionLabel("MULTIPLAYER")
        val g = glassGroup()
        addRow(
            g, "globe", "Mode Online NSUN5",
            blocked ?: "Bertarung melawan pemain lain lewat internet atau Wi-Fi",
            trailing = if (blocked == null) listOf(makePill("Buka", primary = true) { actions.openOnline() }) else emptyList(),
        )
    }

    private fun buildModsTab() {
        sectionLabel("TEXTURE PACK")
        val tg = glassGroup()
        val packs = runCatching { texPacks.list() }.getOrDefault(emptyList())
        if (packs.isEmpty()) {
            addRow(tg, null, "Belum ada Texture Pack", "Import file .zip untuk mengganti tekstur HD")
        } else {
            for (pack in packs) {
                val delBtn = makeGlassIconButton("trash", COLOR_RED) {
                    uiScope.launch {
                        runCatching { texPacks.delete(pack) }
                        flagRestart("Texture Pack")
                        rerender()
                    }
                }
                delBtn.layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                val sw = makeSwitch(pack.enabled) { on ->
                    uiScope.launch {
                        runCatching { texPacks.setEnabled(pack, on) }
                        flagRestart("Texture Pack")
                        rerender()
                    }
                }
                addRow(tg, "layers", pack.name, "${pack.textures} tekstur", trailing = listOf(sw, delBtn))
            }
        }
        addRow(tg, "plus", "Import Texture Pack (.zip)", "Pilih lewat pemilih file HP") {
            actions.pickFile { uri ->
                toast("Mengimport texture pack...")
                uiScope.launch {
                    runCatching { texPacks.import(uri) {} }
                        .onSuccess {
                            toast("Texture pack terpasang")
                            flagRestart("Texture Pack")
                            rerender()
                        }
                        .onFailure { toast("Gagal import: ${it.message}") }
                }
            }
        }

        sectionLabel("MOD ISO")
        val mg = glassGroup()
        val modList = runCatching { mods.listMods() }.getOrDefault(emptyList())
        if (modList.isEmpty()) {
            addRow(mg, null, "Belum ada Mod ISO aktif", "Sistem mod tetap tersimpan dan siap dipakai")
        } else {
            for (m in modList) {
                val delBtn = makeGlassIconButton("trash", COLOR_RED) {
                    uiScope.launch {
                        runCatching { mods.delete(m) }
                        flagRestart("Mod ISO")
                        rerender()
                    }
                }
                delBtn.layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                val sw = makeSwitch(m.enabled) { on ->
                    uiScope.launch {
                        runCatching { mods.setEnabled(m, on) }
                        flagRestart("Mod ISO")
                        rerender()
                    }
                }
                addRow(mg, "sliders", m.name, if (m.enabled) "Aktif" else "Nonaktif", trailing = listOf(sw, delBtn))
            }
        }
        addRow(mg, "plus", "Import Mod ISO", "Proses bisa beberapa menit, jangan tutup game") {
            actions.pickFile { uri -> importMod(uri) }
        }
    }

    private fun importMod(uri: Uri) {
        toast("Memeriksa mod ISO...")
        uiScope.launch {
            runCatching {
                val base = Uri.parse(paths.isoUri.readText().trim())
                val pfd = context.contentResolver.openFileDescriptor(base, "r")
                    ?: throw IllegalStateException("ISO asli tidak bisa dibuka")
                pfd.use {
                    IsoImage(FileInputStream(it.fileDescriptor).channel).use { iso ->
                        mods.importIso(uri, iso) {}
                    }
                }
            }.onSuccess {
                toast("Mod terpasang")
                flagRestart("Mod ISO")
                rerender()
            }.onFailure { toast("Gagal import mod: ${it.message}") }
        }
    }

    private fun exportLog() {
        toast("Menyimpan log...")
        uiScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val export = LogExport(context, paths)
                    export.saveToDownloads() to export.saveProfiles()
                }
            }
                .onSuccess { (name, profiles) ->
                    val extra = if (profiles > 0) " + $profiles profil PGO" else ""
                    toast("Tersimpan di Download/nsun5log: $name$extra")
                }
                .onFailure { toast("Gagal menyimpan log: ${it.message}") }
        }
    }

    private fun buildSystemTab() {
        sectionLabel("GAMEPLAY")
        val gg = glassGroup()
        addRow(
            gg, null, "Lewati Intro", "Logo dan video pembuka",
            trailing = listOf(makeSwitch(state.get(EngineSettings.SKIP_INTRO, 1) != 0) { on ->
                setEng(EngineSettings.SKIP_INTRO, if (on) 1 else 0, "Lewati Intro")
            }),
        )
        addRow(
            gg, null, "Buka Semua (Save 100%)", "Karakter, progres, dan Ryo penuh",
            trailing = listOf(makeSwitch(state.get(EngineSettings.UNLOCK_ALL, 0) != 0) { on ->
                val activity = context as? Activity
                if (!on) {
                    setEng(EngineSettings.UNLOCK_ALL, 0, "Buka Semua")
                } else if (activity != null) {
                    Rxl.confirm(activity, "Buka semua?", "Kalau game disimpan, hasilnya permanen di save. Backup save dulu.", "Buka") {
                        setEng(EngineSettings.UNLOCK_ALL, 1, "Buka Semua")
                    }
                    rerender()
                }
            }),
        )

        addRow(gg, "plus", "Pasang Save 100%", "Tulis save tamat ke memory card, lalu restart game") {
            val activity = context as? Activity ?: return@addRow
            Rxl.confirm(activity, "Pasang save 100%?", "Save lama dicadangkan dulu. Setelah terpasang, restart game dan jangan save sebelum restart.", "Pasang") {
                runCatching { SaveManager(context, paths).install100PercentSave() }
                    .onSuccess {
                        toast("Save 100% terpasang (save sebelumnya dicadangkan).")
                        flagRestart("Save 100%")
                        rerender()
                    }
                    .onFailure { toast("Gagal pasang save 100%: ${it.message}") }
            }
        }

        sectionLabel("DRIVER GPU (MALI & ADRENO)")
        val dg = glassGroup()
        val selected = drivers.selected()
        addRow(
            dg, "bolt", "Driver Bawaan HP", "Driver Vulkan default dari sistem",
            trailing = listOf(makeSwitch(selected == null) { on ->
                if (on && selected != null) {
                    drivers.select(null)
                    flagRestart("Driver GPU")
                    rerender()
                }
            }),
        )
        for (d in drivers.list()) {
            val remove = makeGlassIconButton("trash", COLOR_RED) {
                (context as? Activity)?.let { a ->
                    Rxl.confirm(a, "Hapus ${d.name}?", "Driver ini akan dihapus dari NSUN5.", "Hapus") {
                        drivers.delete(d)
                        flagRestart("Driver GPU")
                        rerender()
                    }
                }
            }
            remove.layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            val isSel = selected?.id == d.id
            addRow(
                dg, "bolt", d.name, "${d.version} ${d.library}".trim(),
                trailing = listOf(
                    makeSwitch(isSel) { on ->
                        drivers.select(if (on) d.id else null)
                        flagRestart("Driver GPU")
                        rerender()
                    },
                    remove,
                ),
            )
        }
        addRow(dg, "plus", "Import Driver (.zip / .adpkg)", "Mali PanVK atau Adreno Turnip") {
            actions.pickFile { uri ->
                runCatching { drivers.import(uri) }
                    .onSuccess { drv ->
                        if (drv == null) {
                            toast("Tidak ada library driver (.so) di file itu")
                        } else {
                            drivers.select(drv.id)
                            toast("Driver '${drv.name}' dipilih")
                            flagRestart("Driver GPU")
                            rerender()
                        }
                    }
                    .onFailure { toast("Gagal import: ${it.message}") }
            }
        }

        sectionLabel("SISTEM")
        val sg = glassGroup()
        addRow(sg, "playfill", "Musik", "Buka pemutar musik") { actions.openMusic() }
        addRow(sg, "plus", "Export Log", "Simpan ke Download/nsun5log") { exportLog() }
        addRow(sg, null, "Versi", "APK ${BuildInfo.VERSION_NAME} · Engine ${BuildInfo.ENGINE_VERSION}")
        addRow(sg, "playfill", "Restart Game", "Muat ulang game untuk menerapkan perubahan") {
            actions.restart()
        }
        addRow(sg, "close", "Keluar Aplikasi", "Progres belum disimpan akan hilang") {
            actions.quit()
        }
    }

    // ---- Liquid Glass UI Builders ----

    private fun sectionLabel(title: String) {
        content.addView(
            makeText(title, 10.5f, COLOR_DIM, 600).apply {
                letterSpacing = 0.08f
                setPadding(dp(8), dp(10), 0, dp(5))
            }
        )
    }

    private fun glassGroup(): LinearLayout {
        val g = vCol()
        g.background = makeGlassSurfaceDrawable(dp(16).toFloat(), alphaFill = 0x16, alphaStroke = 0x24)
        g.clipToOutline = true
        content.addView(g, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return g
    }

    private fun addDivider(g: LinearLayout) {
        if (g.childCount == 0) return
        g.addView(
            View(context).apply { setBackgroundColor(0x18FFFFFF) },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
                leftMargin = dp(14)
                rightMargin = dp(14)
            },
        )
    }

    private fun addRow(
        g: LinearLayout,
        iconName: String?,
        title: String,
        sub: String? = null,
        trailing: List<View> = emptyList(),
        onClick: (() -> Unit)? = null,
    ) {
        addDivider(g)
        val r = hLine()
        r.setPadding(dp(14), dp(7), dp(14), dp(7))
        if (iconName != null) {
            val badge = FrameLayout(context).apply {
                background = makeGlassSurfaceDrawable(dp(9).toFloat(), alphaFill = 0x22, alphaStroke = 0x2E)
                addView(
                    android.widget.ImageView(context).apply {
                        setImageDrawable(Ic(iconName))
                        setColorFilter(COLOR_TEXT)
                    },
                    LayoutParams(dp(15), dp(15), Gravity.CENTER),
                )
            }
            r.addView(badge, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(11) })
        }
        val col = vCol()
        col.addView(
            makeText(title, 13.5f, COLOR_TEXT, 600).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        if (!sub.isNullOrEmpty()) {
            col.addView(makeText(sub, 11f, COLOR_DIM, 400).apply { maxLines = 2 })
        }
        r.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        for (t in trailing) {
            val lp = (t.layoutParams as? LinearLayout.LayoutParams)
                ?: LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            lp.leftMargin = dp(8)
            r.addView(t, lp)
        }
        if (onClick != null) {
            r.isClickable = true
            r.setOnClickListener {
                Sfx.click()
                onClick()
            }
            applyPressScale(r, 0.985f)
        }
        g.addView(r, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun addSlider(
        group: LinearLayout,
        title: String,
        min: Int,
        max: Int,
        current: Int,
        step: Int,
        label: (Int) -> String,
        onCommit: (Int) -> Unit,
    ) {
        addDivider(group)
        val box = vCol()
        box.setPadding(dp(14), dp(10), dp(14), dp(8))
        val top = hLine()
        top.addView(makeText(title, 13.5f, COLOR_TEXT, 600), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val valueTv = makeText(label(current), 11.5f, COLOR_ORANGE, 700)
        top.addView(valueTv)
        box.addView(top)

        val seek = SeekBar(context).apply {
            this.max = (max - min) / step
            progress = ((current - min) / step).coerceIn(0, this.max)
            progressTintList = ColorStateList.valueOf(COLOR_ORANGE)
            progressBackgroundTintList = ColorStateList.valueOf(0x33FFFFFF)
            thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setSize(dp(18), dp(18))
                setColor(Color.WHITE)
                setStroke(maxOf(1, (0.5f * density()).roundToInt()), 0x40000000)
            }
            splitTrack = false
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    valueTv.text = label(min + p * step)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {
                    onCommit(min + progress * step)
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        group.addView(box, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun makeSwitch(checked: Boolean, onChange: (Boolean) -> Unit): View {
        val sw = LiquidSwitch(context, checked, COLOR_ORANGE)
        val wrap = FrameLayout(context).apply {
            isClickable = true
            addView(sw, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> sw.press(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> sw.press(false)
                }
                false
            }
            setOnClickListener {
                Sfx.click()
                val next = !sw.isOn()
                sw.set(next, animate = true)
                postDelayed({ onChange(next) }, 140)
            }
        }
        return wrap
    }

    private fun makeSegments(labels: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val wrap = hLine().apply {
            background = makeGlassSurfaceDrawable(dp(11).toFloat(), alphaFill = 0x1F, alphaStroke = 0x22)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        labels.forEachIndexed { idx, txt ->
            val act = idx == selected
            val tv = makeText(txt, 11f, if (act) COLOR_BG else COLOR_DIM, 700).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(5), dp(10), dp(5))
                if (act) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(9).toFloat()
                        setColor(Color.WHITE)
                    }
                }
                isClickable = true
                setOnClickListener {
                    if (idx != selected) {
                        Sfx.click()
                        onPick(idx)
                    }
                }
            }
            applyPressScale(tv, 0.94f)
            wrap.addView(tv)
        }
        return wrap
    }

    private fun makePill(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        makeText(label, 12f, if (primary) Color.WHITE else COLOR_TEXT, 700).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            background = if (primary) {
                GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    colors = intArrayOf(0xFFFF9B3A.toInt(), COLOR_ORANGE)
                    orientation = GradientDrawable.Orientation.TOP_BOTTOM
                }
            } else {
                makeGlassSurfaceDrawable(dp(18).toFloat(), alphaFill = 0x26, alphaStroke = 0x38)
            }
            isClickable = true
            setOnClickListener {
                Sfx.click()
                onClick()
            }
            applyPressScale(this, 0.95f)
        }

    private fun makeGlassIconButton(iconName: String, tint: Int = COLOR_TEXT, onClick: () -> Unit): View =
        FrameLayout(context).apply {
            background = makeGlassSurfaceDrawable(dp(19).toFloat(), alphaFill = 0x22, alphaStroke = 0x34)
            addView(
                android.widget.ImageView(context).apply {
                    setImageDrawable(Ic(iconName))
                    setColorFilter(tint)
                },
                LayoutParams(dp(16), dp(16), Gravity.CENTER),
            )
            isClickable = true
            setOnClickListener {
                Sfx.click()
                onClick()
            }
            applyPressScale(this, 0.92f)
        }

    private fun makeGlassCardDrawable(radius: Float): LayerDrawable {
        val base = GradientDrawable().apply {
            cornerRadius = radius
            colors = intArrayOf(0xDC11141C.toInt(), 0xE60B0D12.toInt())
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(maxOf(1, density().roundToInt()), 0x38FFFFFF)
        }
        val sheen = GradientDrawable().apply {
            cornerRadius = radius
            colors = intArrayOf(0x1EFFFFFF, 0x00FFFFFF)
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
        }
        return LayerDrawable(arrayOf(base, sheen))
    }

    private fun makeGlassSurfaceDrawable(radius: Float, alphaFill: Int, alphaStroke: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radius
            setColor((alphaFill shl 24) or 0xFFFFFF)
            setStroke(maxOf(1, (0.8f * density()).roundToInt()), (alphaStroke shl 24) or 0xFFFFFF)
        }

    private fun makeRestartBarDrawable(radius: Float): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radius
            colors = intArrayOf(0x30FF8A1E, 0x1A181B24)
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
            setStroke(maxOf(1, (1f * density()).roundToInt()), 0x66FF8A1E)
        }

    private fun applyPressScale(v: View, scale: Float) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(Fx.IOS_SPRING).start()
            }
            false
        }
    }

    private fun vCol() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun hLine() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun makeText(s: String, sizeSp: Float, color: Int, weight: Int) = TextView(context).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        typeface = Rxl.font(context, weight)
    }

    private fun toast(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val COLOR_BG = 0xFF0A0C12.toInt()
        const val COLOR_TEXT = 0xFFF5F7FA.toInt()
        const val COLOR_DIM = 0xFF969DB0.toInt()
        const val COLOR_ORANGE = 0xFFFF8A1E.toInt()
        const val COLOR_RED = 0xFFFF6961.toInt()
    }
}
