package nsun5.port.engine

import nsun5.port.touch.TouchConfig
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
import nsun5.port.Rxl
import nsun5.port.Sfx
import nsun5.port.data.EngineSettings
import nsun5.port.data.SettingDefs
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

    private val dimLayer = View(context)
    private val glassCard = FrameLayout(context)
    private val stage = FrameLayout(context)
    private val subtitle = makeText("", 17f, 0xFF8F8883.toInt(), 700)
    private val tabIndicator = View(context)
    private val tabLabels = mutableListOf<TextView>()
    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    private val restartBar = LinearLayout(context)
    private val restartText = makeText("", 12f, COLOR_TEXT, 600)
    private val restartSub = makeText("", 10.5f, COLOR_DIM, 400)

    private var restartPromptOverlay: FrameLayout? = null
    private var activeTab = 0
    private var promptedThisOpen = false

    private val tabs = listOf("TAMPILAN", "GRAFIS", "DRIVER", "KONTROL", "ONLINE", "MANAGER")

    /** Stage width in design pixels. The height is always at least 756. */
    private var stageW = 1344
    private var stageH = 756
    private val rows = mutableListOf<View>()
    private var selectedRow = 0
    private var searchOverlay: View? = null

    init {
        isClickable = true
        isFocusable = true
        visibility = GONE

        dimLayer.setBackgroundColor(Color.BLACK)
        addView(dimLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        glassCard.isClickable = true
        glassCard.addView(stage, LayoutParams(1344, 756))
        addView(glassCard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        content.orientation = LinearLayout.VERTICAL
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        restartBar.orientation = LinearLayout.HORIZONTAL
        restartBar.gravity = Gravity.CENTER_VERTICAL
        restartBar.background = makeRestartBarDrawable(dp(16).toFloat())
        restartBar.setPadding(dp(14), dp(6), dp(10), dp(6))
        restartBar.visibility = GONE
        val rTextCol = vCol().apply { setPadding(0, 0, dp(10), 0) }
        restartText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
        restartSub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10.5f)
        rTextCol.addView(restartText)
        rTextCol.addView(restartSub)
        restartBar.addView(rTextCol)
        restartBar.addView(makePill("Nanti", primary = false) {
            state.restartBannerDismissed = true
            hideRestartBar(animate = true)
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)).apply { rightMargin = dp(6) })
        restartBar.addView(makePill("Restart", primary = true) { actions.restart() },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)))
        addView(restartBar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(8)
        })
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val k = minOf(h / 756f, w / 1344f)
        post {
            stageW = (w / k).roundToInt()
            stageH = (h / k).roundToInt()
            stage.layoutParams = LayoutParams(stageW, stageH)
            stage.pivotX = 0f
            stage.pivotY = 0f
            stage.scaleX = k
            stage.scaleY = k
            buildStage()
            if (state.open) renderContent(animate = false)
        }
    }

    private fun place(v: View, x: Int, y: Int, w: Int, h: Int) {
        (v.parent as? ViewGroup)?.removeView(v)
        stage.addView(v, LayoutParams(w, h).apply {
            leftMargin = x
            topMargin = y
        })
    }

    private fun picture(path: String, type: android.widget.ImageView.ScaleType): View =
        android.widget.ImageView(context).apply {
            scaleType = type
            runCatching { context.assets.open(path).use { setImageBitmap(android.graphics.BitmapFactory.decodeStream(it)) } }
        }

    private val background by lazy { picture("menu/bg.jpg", android.widget.ImageView.ScaleType.FIT_XY) }
    private val logo by lazy { picture("menu/logo.png", android.widget.ImageView.ScaleType.FIT_CENTER) }

    private fun iconButton(name: String, label: String, x: Int, onClick: () -> Unit) {
        val v = MenuSkin.Icon(context, name).apply {
            contentDescription = label
            isClickable = true
            isFocusable = true
            setOnClickListener { Sfx.click(); onClick() }
            setOnFocusChangeListener { view, on -> view.setBackgroundColor(if (on) 0x66F25C05 else 0) }
        }
        place(v, x - 25, 74, 50, 50)
    }

    private fun tabArrow(name: String, x: Int, step: Int) {
        val box = FrameLayout(context).apply {
            background = GradientDrawable().apply { cornerRadius = 4f; setColor(0xFFFAFAFA.toInt()) }
            addView(MenuSkin.Icon(context, name, Color.BLACK).apply { scaleX = 0.7f; scaleY = 0.7f },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            isClickable = true
            setOnClickListener { Sfx.click(); stepTab(step) }
        }
        place(box, x, 178, 35, 35)
    }

    /** Everything that does not change with the tab. Left side stays left, right side stays right. */
    private fun buildStage() {
        stage.removeAllViews()
        tabLabels.clear()
        val extra = stageW - 1344
        val mid = extra / 2

        // artwork hugs the right edge; anything left of it is black
        stage.setBackgroundColor(Color.BLACK)
        place(background, extra, 0, 1344, stageH)
        place(logo, 66, 43, 270, 119)

        iconButton("music", "Musik", extra + 1079) { actions.openMusic() }
        iconButton("reload", "Restart game", extra + 1136) { confirmRestart() }
        iconButton("search", "Cari pengaturan", extra + 1194) { showSearch() }
        iconButton("back", "Kembali ke game", extra + 1252) { handleResumeTapped() }

        tabArrow("left", mid + 234, -1)
        tabArrow("right", mid + 1074, 1)
        val centers = intArrayOf(362, 490, 602, 726, 853, 983)
        tabs.forEachIndexed { i, title ->
            val tv = makeText(title, 24.5f, COLOR_DIM, 700).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                isClickable = true
                setOnClickListener {
                    if (activeTab != i) {
                        Sfx.click()
                        selectTab(i)
                    }
                }
            }
            tabLabels.add(tv)
            place(tv, mid + centers[i] - 62, 172, 124, 48)
        }
        place(View(context).apply { setBackgroundColor(0x30FFFFFF) }, 67, 231, 1210 + extra, 1)
        tabIndicator.setBackgroundColor(MenuSkin.ORANGE)
        place(tabIndicator, mid + 307, 227, 110, 4)

        place(scroll, 67, 247, 1210 + extra, 404 + (stageH - 756))

        val down = stageH - 756
        place(View(context).apply { setBackgroundColor(0x24FFFFFF) }, 67, 652 + down, 1210 + extra, 1)
        subtitle.gravity = Gravity.CENTER_VERTICAL
        subtitle.typeface = android.graphics.Typeface.createFromAsset(context.assets, "fonts/opensans_regular.ttf")
        place(subtitle, 67, 685 + down, 600, 40)

        fun hint(icon: String, text: String, iconX: Int, textX: Int) {
            place(MenuSkin.Icon(context, icon), extra + iconX - 16, 690 + down, 32, 32)
            place(makeText(text, 19f, Color.WHITE, 700).apply { gravity = Gravity.CENTER_VERTICAL },
                extra + textX, 686 + down, 90, 40)
        }
        hint("pad", "UBAH", 980, 1003)
        hint("circle", "KEMBALI", 1084, 1107)
        hint("cross", "PILIH", 1213, 1236)
        updateTabBar(animate = false)
    }

    private fun selectTab(i: Int) {
        activeTab = i
        selectedRow = 0
        updateTabBar(animate = true)
        renderContent(animate = true)
        scroll.scrollTo(0, 0)
    }

    private fun confirmRestart() {
        val a = context as? Activity ?: return
        Rxl.confirm(a, "Restart game?", "Progres yang belum disimpan akan hilang.", "Restart") { actions.restart() }
    }

    private fun dismissSearch() {
        searchOverlay?.let { removeView(it) }
        searchOverlay = null
    }

    private fun showSearch() {
        dismissSearch()
        val index = SettingDefs.DISPLAY.map { it.label to 0 } +
            SettingDefs.GRAPHICS.map { it.label to 1 } +
            listOf("VSync" to 1, "Bayangan" to 1, "Akurasi Grafis" to 1, "Driver GPU" to 2, "Tombol Sentuh" to 3,
                "Edit Posisi HUD" to 3, "Gamepad" to 3, "Mode Online" to 4, "Texture Pack" to 5, "Mod ISO" to 5,
                "Lewati Intro" to 5, "Pasang Save 100%" to 5, "Rekam Bug" to 5, "Export Log" to 5)
        val results = vCol()
        fun fill(q: String) {
            results.removeAllViews()
            index.filter { it.first.contains(q.trim(), ignoreCase = true) }.take(5).forEach { (name, tab) ->
                results.addView(makeText("$name  ·  ${tabs[tab]}", 14f * density(), COLOR_TEXT, 700).apply {
                    setPadding(dp(8), dp(9), dp(8), dp(9))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { Sfx.click(); dismissSearch(); selectTab(tab) }
                })
            }
        }
        val input = android.widget.EditText(context).apply {
            hint = "Cari pengaturan"
            setSingleLine()
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_DIM)
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = fill(t?.toString().orEmpty())
                override fun afterTextChanged(t: android.text.Editable?) {}
            })
        }
        val box = vCol().apply {
            background = makeGlassCardDrawable(dp(14).toFloat())
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
            addView(input)
            addView(results)
        }
        val overlay = FrameLayout(context).apply {
            setBackgroundColor(0xB0000000.toInt())
            setOnClickListener { dismissSearch() }
            addView(box, LayoutParams(dp(360), LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12) })
        }
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        searchOverlay = overlay
        fill("")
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

        glassCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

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

        requestFocus()
    }

    fun hide() {
        state.open = false
        state.capture = null
        state.overlay = null
        state.confirmQuit = false
        dismissRestartPrompt()
        dismissSearch()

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
        box.addView(makeText("Restart Game?", 17f * density(), COLOR_TEXT, 700))
        box.addView(
            makeText(
                "Perubahan berikut aktif setelah game dibuka ulang: ${state.pendingRestart.joinToString(", ")}.",
                12.5f * density(), COLOR_DIM, 400,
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
            tv.setTextColor(if (i == activeTab) Color.WHITE else 0xFFC8C4C0.toInt())
        }
        updateTabIndicator(animate)
    }

    private fun updateTabIndicator(animate: Boolean) {
        val tv = tabLabels.getOrNull(activeTab) ?: return
        val lp = tv.layoutParams as LayoutParams
        val w = (tv.paint.measureText(tabs[activeTab]) + 5f).roundToInt()
        val x = lp.leftMargin + (lp.width - w) / 2
        val bar = tabIndicator.layoutParams as LayoutParams
        bar.width = w
        bar.leftMargin = x
        tabIndicator.layoutParams = bar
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
        rows.clear()
        val aspect = SettingDefs.DISPLAY.first { it.key == EngineSettings.ASPECT }
        val ratio = aspect.names.getOrElse(aspect.values.indexOf(state.get(aspect.key, aspect.default))) { "Penuh" }
        val drv = drivers.selected()?.name ?: "Sistem"
        subtitle.text = "$ratio  ·  ${state.get(EngineSettings.FPS_MODE, 60)} FPS  ·  ${state.rendererInUse}  ·  $drv".uppercase()

        when (activeTab) {
            0 -> buildDisplayTab()
            1 -> buildGraphicsTab()
            2 -> buildDriverTab()
            3 -> buildControlsTab()
            4 -> buildOnlineTab()
            else -> {
                buildModsTab()
                buildSystemTab()
            }
        }
        selectRow(selectedRow.coerceIn(0, (rows.size - 1).coerceAtLeast(0)))
        if (state.padNav) rows.getOrNull(selectedRow)?.let { row -> row.post { row.requestFocus() } }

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

    private fun choices(g: LinearLayout, list: List<SettingDefs.Choice>) {
        list.forEach { d ->
            val at = d.values.indexOf(state.get(d.key, d.default))
            addRow(g, null, d.label, null, trailing = listOf(makeSegments(d.names, at) { setEng(d.key, d.values[it]) }))
        }
    }

    private fun buildDisplayTab() {
        choices(glassGroup(), SettingDefs.DISPLAY)
    }

    private fun buildGraphicsTab() {
        val q = glassGroup()
        choices(q, SettingDefs.GRAPHICS)
        addRow(q, null, "VSync", null, trailing = listOf(makeSwitch(state.get(EngineSettings.VSYNC, 1) != 0) { on ->
            setEng(EngineSettings.VSYNC, if (on) 1 else 0)
        }))
        addRow(q, null, "Bayangan", null, trailing = listOf(makeSwitch(state.get(EngineSettings.FX_OFF, 0) and 1 == 0) { on ->
            setEng(EngineSettings.FX_OFF, if (on) 0 else 1)
        }))
        addRow(q, null, "Akurasi Grafis", null, trailing = listOf(
            makeSegments(listOf("Cepat", "Akurat"), state.get(EngineSettings.ACCURATE, 0).coerceIn(0, 1)) {
                setEng(EngineSettings.ACCURATE, it)
                setEng(EngineSettings.VU_NATIVE, 1 - it)
            },
        ))
    }

    private fun buildControlsTab() {
        val tc = state.touch
        sectionLabel("TOMBOL SENTUH")
        val g = glassGroup()
        addRow(
            g, null, "Getar Tombol", null,
            trailing = listOf(makeSwitch(tc.haptics) { on ->
                val next = state.touch.copy(haptics = on)
                state.touch = next
                actions.touch(next)
            }),
        )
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
        addSlider(g, "Ukuran Tombol", 60, 150, (tc.scale / TouchConfig.DEFAULT_SCALE * 100f).roundToInt().coerceIn(60, 150), 1, { "$it%" }) { v ->
            val next = state.touch.copy(scale = v / 100f * TouchConfig.DEFAULT_SCALE)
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
            blocked,
            onClick = if (blocked == null) ({ actions.openOnline() }) else null,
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
                delBtn.layoutParams = LinearLayout.LayoutParams(56, 56)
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
                delBtn.layoutParams = LinearLayout.LayoutParams(56, 56)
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
                    toast("Tersimpan di Download/$name$extra")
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
                setEng(EngineSettings.SKIP_INTRO, if (on) 1 else 0)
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

        buildAppSection()
    }

    private fun buildDriverTab() {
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
            remove.layoutParams = LinearLayout.LayoutParams(56, 56)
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

    }

    private fun buildAppSection() {
        sectionLabel("SISTEM")
        val sg = glassGroup()
        val rec = java.io.File(context.getExternalFilesDir(null), "rekam.flag")
        addRow(
            sg, null, "Rekam Bug", null,
            trailing = listOf(makeSwitch(rec.exists()) { on ->
                runCatching { if (on) rec.createNewFile() else rec.delete() }
                rerender()
            }),
        )
        addRow(sg, "plus", "Export Log", "Simpan ke Download/nsun5.log (timpa yang lama)") { exportLog() }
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
        content.addView(makeText(title, 17f, 0xFFC8C4C0.toInt(), 700).apply { setPadding(36, 14, 0, 8) })
    }

    private fun glassGroup(): LinearLayout {
        val g = vCol()
        g.background = MenuSkin.panel()
        content.addView(g, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return g
    }

    private fun addDivider(g: LinearLayout) {
        if (g.childCount == 0) return
        g.addView(View(context).apply { setBackgroundColor(0x20FFFFFF) }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1))
    }

    private fun selectRow(i: Int) {
        selectedRow = i
        rows.forEachIndexed { n, r -> r.background = if (n == i) MenuSkin.selection() else null }
    }

    private class Stepper(val step: (Int) -> Unit)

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
        r.setPadding(36, 0, 17, 0)
        r.addView(makeText(title.uppercase(), 25.8f, Color.WHITE, 700).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        for (t in trailing) {
            r.addView(t, (t.layoutParams as? LinearLayout.LayoutParams)
                ?: LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        val stepper = trailing.firstNotNullOfOrNull { it.tag as? Stepper }
        if (onClick != null && trailing.isEmpty()) r.addView(MenuSkin.Icon(context, "right"), LinearLayout.LayoutParams(50, 50))
        val index = rows.size
        rows.add(r)
        r.isFocusable = true
        r.isClickable = true
        r.setOnFocusChangeListener { _, on -> if (on) selectRow(index) }
        r.setOnClickListener {
            Sfx.click()
            selectRow(index)
            onClick?.invoke() ?: run { if (state.padNav) stepper?.step?.invoke(1) }
        }
        r.setOnKeyListener { _, code, ev ->
            val dir = when (code) {
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                else -> 0
            }
            if (dir == 0 || stepper == null) return@setOnKeyListener false
            if (ev.action == android.view.KeyEvent.ACTION_DOWN) {
                Sfx.click()
                selectRow(index)
                stepper.step(dir)
            }
            true
        }
        g.addView(r, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, if (g.childCount == 0) 94 else 92))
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
        box.setPadding(36, 16, 36, 14)
        val top = hLine()
        top.addView(makeText(title.uppercase(), 25.8f, COLOR_TEXT, 700), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val valueTv = makeText(label(current), 25.8f, COLOR_ORANGE, 700)
        top.addView(valueTv)
        box.addView(top)

        val seek = SeekBar(context).apply {
            this.max = (max - min) / step
            progress = ((current - min) / step).coerceIn(0, this.max)
            progressTintList = ColorStateList.valueOf(COLOR_ORANGE)
            progressBackgroundTintList = ColorStateList.valueOf(0x33FFFFFF)
            thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setSize(28, 28)
                setColor(Color.WHITE)
                setStroke(maxOf(1, (0.5f * density()).roundToInt()), 0x40000000)
            }
            splitTrack = false
            setPadding(14, 10, 14, 10)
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

    fun stepTab(step: Int) {
        selectTab((activeTab + step + tabs.size) % tabs.size)
    }

    private fun makeSwitch(checked: Boolean, onChange: (Boolean) -> Unit): View =
        makeSegments(listOf("Mati", "Nyala"), if (checked) 1 else 0) { onChange(it == 1) }

    /** "< value >": only the arrows and the value, as in the design. */
    private fun makeSegments(labels: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val n = labels.size
        val at = selected.coerceIn(0, (n - 1).coerceAtLeast(0))
        val step = { d: Int -> onPick((at + d + n) % n) }
        fun arrow(name: String, d: Int) = MenuSkin.Icon(context, name, Color.WHITE).apply {
            isClickable = true
            setOnClickListener { Sfx.click(); step(d) }
        }
        return hLine().apply {
            tag = Stepper(step)
            addView(arrow("left", -1), LinearLayout.LayoutParams(50, 70))
            addView(makeText(labels.getOrElse(at) { "" }, 25.8f, Color.WHITE, 700).apply {
                gravity = Gravity.CENTER
                maxLines = 1
            }, LinearLayout.LayoutParams(130, LayoutParams.WRAP_CONTENT).apply { leftMargin = 2; rightMargin = -2 })
            addView(arrow("right", 1), LinearLayout.LayoutParams(50, 70))
        }
    }

    private fun makePill(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        makeText(label, 12f * density(), if (primary) Color.WHITE else COLOR_TEXT, 700).apply {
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
            background = makeGlassSurfaceDrawable(28f, alphaFill = 0x22, alphaStroke = 0x34)
            addView(
                android.widget.ImageView(context).apply {
                    setImageDrawable(Ic(iconName))
                    setColorFilter(tint)
                },
                LayoutParams(28, 28, Gravity.CENTER),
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
            colors = intArrayOf(0xFA140F12.toInt(), 0xFA0E0A0C.toInt())
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(maxOf(1, density().roundToInt()), 0x55FF8A1E)
        }
        return LayerDrawable(arrayOf(base))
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

    private fun makeText(s: String, size: Float, color: Int, weight: Int) = TextView(context).apply {
        text = s
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
        setTextColor(color)
        typeface = MenuSkin.font(context)
        includeFontPadding = false
    }

    private fun toast(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val COLOR_BG = 0xFF0E0A0C.toInt()
        const val COLOR_TEXT = 0xFFF7F2EE.toInt()
        const val COLOR_DIM = 0xFFB8ABA2.toInt()
        const val COLOR_ORANGE = 0xFFFF8A1E.toInt()
        const val COLOR_RED = 0xFFFF6961.toInt()
    }
}
