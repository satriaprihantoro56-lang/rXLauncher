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
import nsun5.port.AppLang
import nsun5.port.touch.MenuCombo
import nsun5.port.touch.Ps2
import nsun5.port.BuildInfo
import nsun5.port.Fx
import nsun5.port.Ic
import nsun5.port.Lq
import nsun5.port.Rxl
import nsun5.port.Sfx
import nsun5.port.data.EngineSettings
import nsun5.port.data.DiscLibrary
import nsun5.port.data.JapanAddon
import nsun5.port.data.GameDataInstaller
import nsun5.port.data.SettingDefs
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDrivers
import nsun5.port.data.DiscSaves
import nsun5.port.data.DriverCheck
import nsun5.port.data.KnownVersions
import nsun5.port.data.LogExport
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
    private var uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val dimLayer = View(context)
    private val glassCard = FrameLayout(context)
    private val stage = FrameLayout(context)
    private val subtitle = makeText("", 17f, 0xFF8F8883.toInt(), 700)
    private val tabIndicator = View(context)
    private val tabLabels = mutableListOf<TextView>()
    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)

    private var activeTab = 0
    private var promptedThisOpen = false

    private val tabs: List<String>
        get() = listOf(t("TAMPILAN", "DISPLAY"), t("GRAFIS", "GRAPHICS"), "DRIVER", t("KONTROL", "CONTROLS"), "ONLINE", "MANAGER")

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

    private fun picture(res: Int, type: android.widget.ImageView.ScaleType): View =
        android.widget.ImageView(context).apply {
            scaleType = type
            setImageResource(res)
        }

    private val background by lazy { picture(nsun5.port.R.drawable.menu_bg, android.widget.ImageView.ScaleType.FIT_XY) }
    private val logo by lazy { picture(nsun5.port.R.drawable.menu_logo, android.widget.ImageView.ScaleType.FIT_CENTER) }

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

        iconButton("music", t("Musik", "Music"), extra + 1136) { actions.openMusic() }
        iconButton("search", t("Cari pengaturan", "Search settings"), extra + 1194) { showSearch() }
        iconButton("back", t("Kembali ke game", "Back to game"), extra + 1252) { handleResumeTapped() }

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
        subtitle.typeface = nsun5.port.AppRes.font(context, "opensans_regular")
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

    private fun dismissSearch() {
        searchOverlay?.let { removeView(it) }
        searchOverlay = null
    }

    private fun showSearch() {
        dismissSearch()
        val index = SettingDefs.DISPLAY.map { tr(it.label) to 0 } +
            SettingDefs.GRAPHICS.map { (if (it.key == EngineSettings.FPS_MODE) "FPS Limit" else tr(it.label)) to 1 } +
            listOf(
                t("Bahasa Aplikasi", "App Language") to 0, "VSync" to 1,
                "Driver GPU" to 2, t("Cek Driver", "Check Driver") to 2, t("Ukuran Tombol", "Button Size") to 3,
                t("Mapping Gamepad", "Gamepad Mapping") to 3, "Online" to 4, "Texture Pack" to 5,
                "Disc Manager" to 5, "Save Data" to 5, t("Lewati Intro", "Skip Intro") to 5, "Export Log" to 5,
            )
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
            hint = t("Cari pengaturan", "Search settings")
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
            background = (context as? Activity)?.let { Rxl.liquid(it, 22, 0, Lq.T_SHEET) } ?: makeGlassCardDrawable(dp(14).toFloat())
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
        showRestartPrompt(closeOnLater = false)
    }

    private fun showRestartPrompt(closeOnLater: Boolean) {
        val a = context as? Activity ?: return
        Rxl.confirm(
            a, t("Restart game?", "Restart game?"),
            "${t("Aktif setelah game dibuka ulang", "Takes effect after a restart")}: ${state.pendingRestart.joinToString(", ")}. ${t("Progres yang belum disimpan akan hilang.", "Unsaved progress will be lost.")}",
            "Restart", cancel = t("Nanti", "Later"),
            onCancel = {
                state.restartBannerDismissed = true
                if (closeOnLater) actions.resume()
            },
        ) { actions.restart() }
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

    private fun t(id: String, en: String) = Rxl.tr(context, id, en)
    private val appPrefs get() = context.getSharedPreferences("nsun5_prefs", Context.MODE_PRIVATE)

    /** Redraws the current tab, e.g. after a gamepad button was captured. */
    fun refresh() {
        if (state.open) rerender()
    }

    private fun renderContent(animate: Boolean) {
        content.removeAllViews()
        rows.clear()
        val aspect = SettingDefs.DISPLAY.first { it.key == EngineSettings.ASPECT }
        val ratio = tr(aspect.names.getOrElse(aspect.values.indexOf(state.get(aspect.key, aspect.default))) { "Penuh" })
        val drv = drivers.selected()?.name ?: t("Sistem", "System")
        subtitle.text = "$ratio  ·  ${state.get(EngineSettings.FPS_MODE, 30)} FPS LIMIT  ·  ${state.rendererInUse}  ·  $drv".uppercase()

        when (activeTab) {
            0 -> buildDisplayTab()
            1 -> buildGraphicsTab()
            2 -> buildDriverTab()
            3 -> buildControlsTab()
            4 -> buildOnlineTab()
            else -> buildManagerTab()
        }
        selectRow(selectedRow.coerceIn(0, (rows.size - 1).coerceAtLeast(0)))
        if (state.padNav) rows.getOrNull(selectedRow)?.let { row -> row.post { row.requestFocus() } }

        if (animate) {
            content.alpha = 0f
            content.translationY = dp(10).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(Fx.IOS_SPRING).start()
        }
    }

    /** English for the words that come from SettingDefs and DiscLibrary. */
    private fun tr(id: String): String = t(
        id,
        when (id) {
            "Rasio Layar" -> "Aspect Ratio"
            "Penuh" -> "Full"
            "Tampilkan FPS" -> "Show FPS"
            "Mati" -> "Off"
            "Nyala" -> "On"
            "Detail" -> "Detailed"
            "Bahasa Game" -> "Game Language"
            "Inggris" -> "English"
            "Indonesia" -> "Indonesian"
            "Resolusi Render" -> "Render Resolution"
            "Filter Tekstur" -> "Texture Filter"
            "Asli" -> "Original"
            "Tajam" -> "Sharp"
            "Eropa (PAL)" -> "Europe (PAL)"
            "Jepang (NTSC-J)" -> "Japan (NTSC-J)"
            else -> id
        },
    )

    private fun choices(g: LinearLayout, list: List<SettingDefs.Choice>) {
        list.forEach { d ->
            val fps = d.key == EngineSettings.FPS_MODE
            val label = if (fps) "FPS Limit" else tr(d.label)
            val names = if (fps) listOf("30", "60 (Experimental)") else d.names.map { tr(it) }
            val at = d.values.indexOf(state.get(d.key, d.default))
            addRow(g, null, label, null, trailing = listOf(makeSegments(names, at) { setEng(d.key, d.values[it]) }))
        }
    }

    private fun toggleRow(g: LinearLayout, title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) =
        addRow(g, null, title, sub, trailing = listOf(makeSwitch(on, onChange)))

    private fun buildDisplayTab() {
        sectionLabel(t("APLIKASI", "APP"))
        val app = glassGroup()
        addRow(app, null, t("Bahasa Aplikasi", "App Language"),
            trailing = listOf(makeSegments(listOf("Indonesia", "English"), if (AppLang.isEnglish(context)) 1 else 0) {
                AppLang.set(context, it == 1)
                actions.displayChanged()
                buildStage()
                updateTabBar(animate = false)
                renderContent(animate = false)
            }))
        toggleRow(app, t("Suara Menu", "Menu Sounds"), null, appPrefs.getBoolean("sfx", true)) {
            appPrefs.edit().putBoolean("sfx", it).apply()
            rerender()
        }

        sectionLabel(t("LAYAR", "SCREEN"))
        val g = glassGroup()
        choices(g, SettingDefs.DISPLAY)
        toggleRow(g, t("Layar Tetap Menyala", "Keep Screen On"), null, appPrefs.getBoolean("keep_on", true)) {
            appPrefs.edit().putBoolean("keep_on", it).apply()
            actions.displayChanged()
            rerender()
        }
    }

    private fun buildGraphicsTab() {
        val q = glassGroup()
        choices(q, SettingDefs.GRAPHICS)
        toggleRow(q, "VSync", null, state.get(EngineSettings.VSYNC, 1) != 0) { setEng(EngineSettings.VSYNC, if (it) 1 else 0) }
        toggleRow(q, t("Bayangan", "Shadows"), null, state.get(EngineSettings.FX_OFF, 0) and 1 == 0) {
            setEng(EngineSettings.FX_OFF, if (it) 0 else 1)
        }
        addRow(q, null, t("Akurasi Grafis", "Graphics Accuracy"), null, trailing = listOf(
            makeSegments(listOf(t("Cepat", "Fast"), t("Akurat", "Accurate")), state.get(EngineSettings.ACCURATE, 0).coerceIn(0, 1)) {
                setEng(EngineSettings.ACCURATE, it)
                setEng(EngineSettings.VU_NATIVE, 1 - it)
            },
        ))
    }

    private fun applyTouch(next: TouchConfig) {
        state.touch = next
        actions.touch(next)
    }

    private fun buildControlsTab() {
        val tc = state.touch
        sectionLabel(t("TOMBOL SENTUH", "TOUCH BUTTONS"))
        val g = glassGroup()
        toggleRow(g, t("Getar Tombol", "Button Vibration"), null, tc.haptics) {
            applyTouch(state.touch.copy(haptics = it))
            rerender()
        }
        toggleRow(g, t("Kontrol Sentuh", "Touch Controls"), null, tc.mode != TouchMode.OFF) {
            applyTouch(state.touch.copy(mode = if (it) TouchMode.AUTO else TouchMode.OFF))
            rerender()
        }
        addSlider(g, t("Opasitas Tombol", "Button Opacity"), 0, 100, tc.opacity.coerceIn(0, 100), 1, { "$it%" }) {
            applyTouch(state.touch.copy(opacity = it))
        }
        val size = (tc.scale / TouchConfig.DEFAULT_SCALE * 100f).roundToInt().coerceIn(60, 100)
        addSlider(g, t("Ukuran Tombol", "Button Size"), 60, 100, size, 1, { "$it%" }) {
            applyTouch(state.touch.copy(scale = it / 100f * TouchConfig.DEFAULT_SCALE))
        }
        addRow(g, "target", t("Edit Posisi HUD", "Edit HUD Layout")) {
            actions.editLayout()
        }

        sectionLabel(t("MAPPING GAMEPAD", "GAMEPAD MAPPING"))
        val pads = glassGroup()
        val connected = if (state.controllers.isEmpty()) t("Tidak ada gamepad terhubung", "No gamepad connected") else state.controllers.joinToString()
        addRow(pads, null, "Gamepad", connected)
        for (bit in PadMap.BUTTONS) {
            val waiting = state.capture == bit
            val bound = state.padMap.keysFor(bit).joinToString(" / ") { PadMap.keyLabel(it) }.ifEmpty { "-" }
            val value = makeText(if (waiting) t("TEKAN TOMBOL...", "PRESS A BUTTON...") else bound, 25.8f, COLOR_ORANGE, 700)
            addRow(pads, null, "PS2 ${ps2Name(bit)}", null, trailing = listOf(value)) {
                if (state.controllers.isEmpty()) {
                    toast(t("Hubungkan gamepad dulu", "Connect a gamepad first"))
                } else {
                    state.capture = if (waiting) null else bit
                    rerender()
                }
            }
        }
        val combos = MenuCombo.values()
        addRow(pads, null, t("Buka Menu", "Open Menu"), null, trailing = listOf(
            makeSegments(listOf("SELECT+START", "L3+R3", t("Mati", "Off")), state.padMap.menuCombo.ordinal) {
                savePad(state.padMap.copy(menuCombo = combos[it]))
            },
        ))
        addRow(pads, "refresh", t("Reset Mapping", "Reset Mapping")) {
            savePad(PadMap())
            toast(t("Mapping gamepad di-reset", "Gamepad mapping reset"))
        }
    }

    private fun savePad(map: PadMap) {
        state.capture = null
        state.padMap = map
        actions.padMap(map)
        rerender()
    }

    private fun ps2Name(bit: Int): String = when (bit) {
        Ps2.CIRCLE -> "○"
        Ps2.CROSS -> "✕"
        Ps2.TRIANGLE -> "△"
        Ps2.SQUARE -> "□"
        Ps2.L1 -> "L1"
        Ps2.R1 -> "R1"
        Ps2.L2 -> "L2"
        Ps2.R2 -> "R2"
        Ps2.L3 -> "L3"
        Ps2.R3 -> "R3"
        Ps2.START -> "START"
        Ps2.SELECT -> "SELECT"
        Ps2.UP -> "↑"
        Ps2.DOWN -> "↓"
        Ps2.LEFT -> "←"
        else -> "→"
    }

    private fun buildOnlineTab() {
        sectionLabel("MULTIPLAYER")
        val blocked = actions.onlineBlocked()
        addRow(glassGroup(), "globe", t("Mode Online NSUN5", "NSUN5 Online Mode"), blocked,
            onClick = if (blocked == null) ({ actions.openOnline() }) else null)
    }

    private fun buildManagerTab() {
        sectionLabel("TEXTURE PACK")
        val tg = glassGroup()
        val packs = runCatching { texPacks.list() }.getOrDefault(emptyList())
        if (packs.isEmpty()) {
            addRow(tg, null, t("Belum ada Texture Pack", "No Texture Pack yet"))
        }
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
            addRow(tg, "layers", pack.name, "${pack.textures} ${t("tekstur", "textures")}", trailing = listOf(sw, delBtn))
        }
        addRow(tg, "plus", t("Import Texture Pack (.zip)", "Import Texture Pack (.zip)"), null) {
            actions.pickFile("Import Texture Pack", setOf("zip")) { uri ->
                toast(t("Mengimport texture pack...", "Importing texture pack..."))
                uiScope.launch {
                    runCatching { texPacks.import(uri) {} }
                        .onSuccess {
                            toast(t("Texture pack terpasang", "Texture pack installed"))
                            flagRestart("Texture Pack")
                            rerender()
                        }
                        .onFailure { toast("${t("Gagal import", "Import failed")}: ${it.message}") }
                }
            }
        }

        buildDiscSection()
        buildSaveSection()

        sectionLabel("GAMEPLAY")
        toggleRow(glassGroup(), t("Lewati Intro", "Skip Intro"), null,
            state.get(EngineSettings.SKIP_INTRO, 0) != 0) { setEng(EngineSettings.SKIP_INTRO, if (it) 1 else 0) }

        sectionLabel(t("SISTEM", "SYSTEM"))
        // the bug recorder is gone from the menu; a switch left on must not keep recording
        java.io.File(context.getExternalFilesDir(null), "rekam.flag").delete()
        addRow(glassGroup(), "plus", "Export Log") { exportLog() }
    }

    private fun buildDiscSection() {
        sectionLabel("DISC MANAGER")
        val group = glassGroup()
        val library = DiscLibrary(paths)
        val discs = library.list()
        val current = runCatching { Uri.parse(paths.isoUri.readText().trim()) }.getOrNull()
        if (current?.scheme == "content") {
            addRow(group, "plus", t("Salin disc ke aplikasi", "Copy disc into the app")) { importDisc(current) }
        }
        discs.forEachIndexed { i, disc ->
            val remove = makeGlassIconButton("trash", COLOR_RED) {
                val a = context as? Activity ?: return@makeGlassIconButton
                val last = disc.playable && discs.count { it.playable } == 1
                Rxl.confirm(a, "${t("Hapus", "Delete")} ${disc.title}?",
                    if (last) t("Ini satu-satunya disc yang bisa dimainkan. Setelah dihapus kamu harus import ISO lagi.", "This is the only playable disc. You will have to import an ISO again.")
                    else t("File disc di dalam aplikasi akan dihapus.", "The disc file inside the app will be deleted."),
                    t("Hapus", "Delete")) {
                    if (library.delete(disc)) rerender() else actions.restart()
                }
            }
            remove.layoutParams = LinearLayout.LayoutParams(56, 56)
            val note = when {
                !disc.playable -> " · " + t("butuh addon Jepang", "needs the Japanese addon")
                i == 0 -> " · " + t("DIMAINKAN", "PLAYING")
                else -> ""
            }
            addRow(group, "sliders", disc.title.removeSuffix(".iso"), "${tr(disc.region)}$note", trailing = listOf(remove)) {
                if (!disc.playable) askJapanAddon()
                else if (i > 0) {
                    library.makeTop(disc)
                    flagRestart("Disc")
                    rerender()
                }
            }
        }
        if (JapanAddon.available(context)) {
            if (JapanAddon.ready(context)) {
                addRow(group, "check", t("Addon Jepang", "Japanese addon"), t("Terpasang", "Installed"), onSwipe = { removeJapanAddon() })
            } else {
                addRow(group, "plus", t("Addon Jepang", "Japanese addon"), t("Belum dipasang", "Not installed")) { askJapanAddon() }
            }
        }
        addRow(group, "plus", "Import ISO") {
            actions.pickFile("Import ISO", setOf("iso")) { uri -> importDisc(uri) }
        }
    }

    private fun askJapanAddon() {
        val a = context as? Activity ?: return
        nsun5.port.JapanAddonSheet.show(a, { picked -> actions.pickFile("Addon", setOf("zip"), picked) }) {
            toast(t("Addon Jepang terpasang", "Japanese addon installed"))
            rerender()
        }
    }

    private fun removeJapanAddon() {
        val a = context as? Activity ?: return
        // The next start would have no engine for the disc it boots.
        if (DiscLibrary(paths).list().firstOrNull()?.serial == KnownVersions.JP_SERIAL) {
            toast(t("Pilih disc Eropa dulu", "Choose the European disc first"))
            return
        }
        Rxl.confirm(a, t("Hapus addon Jepang?", "Delete the Japanese addon?"),
            t("Disc Jepang tetap tersimpan.", "The Japanese disc stays."), t("Hapus", "Delete")) {
            JapanAddon.delete(context)
            DiscLibrary.jpEngine = false
            rerender()
        }
    }

    private fun buildSaveSection() {
        sectionLabel(t("SAVE DATA (PER ISO)", "SAVE DATA (PER ISO)"))
        val group = glassGroup()
        val discs = DiscLibrary(paths).list()
        if (discs.isEmpty()) addRow(group, null, t("Belum ada disc", "No disc yet"), null)
        for (disc in discs) {
            val found = runCatching { DiscSaves.saveFolders(paths, disc) }.getOrDefault(emptyList())
            val detail = "${tr(disc.region)} · " +
                if (found.isEmpty()) t("belum ada save", "no save yet") else found.joinToString()
            addRow(group, "plus", "Import: ${disc.title.removeSuffix(".iso")}", detail) { pickSave(disc) }
        }
        val active = discs.firstOrNull()
        if (active != null && active.serial == KnownVersions.BASE_SERIAL) {
            addRow(group, "starfill", t("Pasang Save 100%", "Install 100% Save")) {
                val a = context as? Activity ?: return@addRow
                Rxl.confirm(a, t("Pasang save 100%?", "Install the 100% save?"),
                    t("Save lama dicadangkan dulu. Restart game setelahnya.", "The old save is backed up first. Restart the game afterwards."),
                    t("Pasang", "Install")) {
                    runCatching { SaveManager(context, paths, DiscSaves.cardDir(paths, active)).install100PercentSave() }
                        .onSuccess {
                            flagRestart("Save 100%")
                            rerender()
                        }
                        .onFailure { toast("${t("Gagal", "Failed")}: ${it.message}") }
                }
            }
        }
    }

    private fun pickSave(disc: DiscLibrary.Disc) {
        actions.pickFile(t("Import Save (.ps2 / .zip)", "Import Save (.ps2 / .zip)"), setOf("ps2", "zip")) { uri ->
            uiScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        SaveManager(context, paths, DiscSaves.cardDir(paths, disc), DiscSaves.prefix(disc.serial)).importFile(uri)
                    }
                }.onSuccess {
                    toast(t("$it save terpasang (yang lama dicadangkan)", "$it save installed (old one backed up)"))
                    if (DiscLibrary(paths).list().firstOrNull()?.file == disc.file) flagRestart("Save data")
                    rerender()
                }.onFailure { toast("${t("Gagal import save", "Save import failed")}: ${it.message}") }
            }
        }
    }

    private fun importDisc(uri: Uri) {
        val a = context as? Activity ?: return
        val progress = Rxl.text(a, t("Memeriksa...", "Checking..."), 13f, Rxl.DIM)
        val dialog = Rxl.sheet(a, t("Import disc", "Import disc"), "", progress, null, Rxl.RED, null, {}, false) {}
        uiScope.launch {
            val result = runCatching {
                GameDataInstaller(context, paths, context.contentResolver).install(uri) { work ->
                    progress.post { progress.text = "${work.step}: ${work.detail}" }
                }
            }
            dialog.dismiss()
            result.onSuccess { disc ->
                // The disc that will be played changed (a modified one is chosen at once): restart to load it.
                val top = DiscLibrary(paths).list().firstOrNull()
                if (top?.file == disc.file) flagRestart("Disc")
                rerender()
                Rxl.sheet(a, t("Import selesai", "Import finished"),
                    t("Disc sudah disalin ke dalam aplikasi. Hapus file asal untuk menghemat memori, atau simpan?",
                        "The disc was copied into the app. Delete the original file to save space, or keep it?"),
                    null, t("Hapus", "Delete"), Rxl.RED, t("Simpan", "Keep"), {}, false) {
                    toast(if (DiscLibrary.deleteSource(context.contentResolver, uri)) t("File asal dihapus", "Original file deleted")
                          else t("Tidak bisa dihapus dari sini, hapus lewat File Manager", "Cannot delete from here, use a file manager"))
                }
            }.onFailure { toast("${t("Gagal import", "Import failed")}: ${it.message}") }
        }
    }

    private fun exportLog() {
        toast(t("Menyimpan log...", "Saving log..."))
        uiScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val export = LogExport(context, paths)
                    export.saveToDownloads() to export.saveProfiles()
                }
            }
                .onSuccess { (name, profiles) ->
                    val extra = if (profiles > 0) " + $profiles PGO" else ""
                    toast("${t("Tersimpan di", "Saved to")} Download/$name$extra")
                }
                .onFailure { toast("${t("Gagal menyimpan log", "Could not save the log")}: ${it.message}") }
        }
    }

    private fun fitText(fit: DriverCheck.Fit): String = when (fit) {
        DriverCheck.Fit.OK -> t("Cocok dengan GPU ini", "Matches this GPU")
        DriverCheck.Fit.WRONG_GPU -> t("TIDAK cocok: dibuat untuk GPU lain", "NOT compatible: made for another GPU")
        DriverCheck.Fit.NOT_ARM64 -> t("TIDAK cocok: bukan library arm64", "NOT compatible: not an arm64 library")
        DriverCheck.Fit.UNKNOWN -> t("Tidak bisa dipastikan, coba lalu cek hasilnya", "Cannot tell, try it and check the result")
    }

    private fun runText(run: DriverCheck.Run): String = when (run) {
        DriverCheck.Run.WORKING -> t("BEKERJA: sudah menampilkan gambar", "WORKING: it has drawn a frame")
        DriverCheck.Run.SYSTEM -> t("Memakai driver bawaan", "Using the system driver")
        DriverCheck.Run.FAILED -> t("GAGAL: game kembali ke driver bawaan", "FAILED: the game fell back to the system driver")
        DriverCheck.Run.PENDING -> t("Belum aktif, restart game dulu", "Not active yet, restart the game first")
        DriverCheck.Run.UNKNOWN -> t("Belum ada data di log sesi ini", "No data in this session's log yet")
    }

    private fun report(title: String, message: String) {
        val a = context as? Activity ?: return
        Rxl.sheet(a, title, message, null, "OK", Rxl.ORANGE, null, {}, true) {}
    }

    /** The full result of "Check Driver": verdict first, then what the engine reported this session. */
    private fun showDriverCheck() {
        val a = context as? Activity ?: return
        val now = drivers.selected()
        val run = DriverCheck.run(paths, now)
        val info = DriverCheck.info(paths)
        val color = when (run) {
            DriverCheck.Run.WORKING, DriverCheck.Run.SYSTEM -> 0xFF5BD67A.toInt()
            DriverCheck.Run.FAILED -> COLOR_RED
            else -> COLOR_ORANGE
        }
        val facts = listOfNotNull(
            "Driver" to listOfNotNull(now?.name ?: t("Bawaan HP", "System"), now?.version?.ifEmpty { null }).joinToString(" "),
            "GPU" to DriverCheck.gpuName(paths),
            info.api?.let { "Vulkan API" to it },
            info.driverVersion?.let { t("Versi driver GPU", "GPU driver version") to it },
            info.screen?.let { t("Resolusi layar", "Screen resolution") to it },
            now?.let { t("Kecocokan", "Compatibility") to fitText(DriverCheck.fit(paths, it)) },
            t("Perangkat", "Device") to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            "Android" to "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
        )
        val list = vCol()
        list.addView(Rxl.text(a, runText(run), 14f, color, 700).apply { setPadding(0, dp(8), 0, dp(8)) })
        for ((name, value) in facts) {
            val line = hLine()
            line.addView(Rxl.text(a, name, 12f, Rxl.DIM), LinearLayout.LayoutParams(dp(130), LayoutParams.WRAP_CONTENT))
            line.addView(Rxl.text(a, value, 12f, COLOR_TEXT, 700), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            list.addView(line, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(3) })
        }
        // Scrolls on short landscape screens so the buttons stay visible.
        val body = ScrollView(a).apply { addView(list) }
        body.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        val report = (listOf(runText(run)) + facts.map { "${it.first}: ${it.second}" }).joinToString("\n")
        Rxl.sheet(a, t("Hasil cek driver", "Driver check result"), "", body, t("Salin", "Copy"), Rxl.ORANGE, t("Tutup", "Close"), {}, true) {
            val clipboard = a.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NSUN5 driver", report))
            toast(t("Hasil disalin", "Result copied"))
        }
    }

    private fun buildDriverTab() {
        val selected = drivers.selected()
        sectionLabel(t("STATUS", "STATUS"))
        val st = glassGroup()
        addRow(st, "chip", "GPU", DriverCheck.gpuName(paths))
        addRow(st, "check", t("Cek Driver Bekerja", "Check Driver Works"), selected?.name ?: t("Driver bawaan HP", "System driver")) { showDriverCheck() }

        sectionLabel(t("DRIVER GPU", "GPU DRIVER"))
        val dg = glassGroup()
        toggleRow(dg, t("Driver Bawaan HP", "System Driver"), null, selected == null) { on ->
            if (on && selected != null) {
                drivers.select(null)
                flagRestart("Driver GPU")
                rerender()
            }
        }
        for (d in drivers.list()) {
            val sw = makeSwitch(selected?.id == d.id) { on ->
                drivers.select(if (on) d.id else null)
                flagRestart("Driver GPU")
                rerender()
            }
            // Only a driver that cannot work here gets a line under its name.
            val fit = DriverCheck.fit(paths, d)
            val warning = if (fit == DriverCheck.Fit.WRONG_GPU || fit == DriverCheck.Fit.NOT_ARM64) fitText(fit) else null
            addRow(dg, "bolt", d.name, warning, trailing = listOf(sw), onSwipe = {
                (context as? Activity)?.let { a ->
                    Rxl.confirm(a, "${t("Hapus", "Delete")} ${d.name}?", t("Driver ini akan dihapus dari NSUN5.", "This driver will be removed."), t("Hapus", "Delete")) {
                        val wasSelected = drivers.selected()?.id == d.id
                        drivers.delete(d)
                        if (wasSelected) flagRestart("Driver GPU")
                        rerender()
                    }
                }
            })
        }
        addRow(dg, "plus", "Import Driver (.zip / .adpkg)") {
            actions.pickFile("Import Driver", setOf("zip", "adpkg")) { uri ->
                runCatching { drivers.import(uri) }
                    .onSuccess { drv ->
                        if (drv == null) {
                            toast(t("Tidak ada library driver (.so) di file itu", "No driver library (.so) in that file"))
                        } else {
                            val fit = DriverCheck.fit(paths, drv)
                            // A driver that cannot work here is added but not switched on.
                            if (fit == DriverCheck.Fit.OK || fit == DriverCheck.Fit.UNKNOWN) {
                                drivers.select(drv.id)
                                flagRestart("Driver GPU")
                            }
                            rerender()
                            report(drv.name, fitText(fit))
                        }
                    }
                    .onFailure { toast("${t("Gagal import", "Import failed")}: ${it.message}") }
            }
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
        onSwipe: (() -> Unit)? = null,
        onClick: (() -> Unit)? = null, // last, so a trailing lambda stays the click
    ) {
        addDivider(g)
        val r = hLine()
        r.setPadding(36, 0, 17, 0)
        val names = vCol()
        names.addView(makeText(title.uppercase(), 25.8f, Color.WHITE, 700).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (!sub.isNullOrEmpty()) names.addView(makeText(sub, 19f, COLOR_DIM, 400).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 6, 0, 0)
        })
        r.addView(names, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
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
            // A gamepad cannot swipe: X on the focused row does the same.
            if (onSwipe != null && code == android.view.KeyEvent.KEYCODE_BUTTON_X) {
                if (ev.action == android.view.KeyEvent.ACTION_UP) onSwipe()
                return@setOnKeyListener true
            }
            if (dir == 0 || stepper == null) return@setOnKeyListener false
            if (ev.action == android.view.KeyEvent.ACTION_DOWN) {
                Sfx.click()
                selectRow(index)
                stepper.step(dir)
            }
            true
        }
        val row = if (onSwipe == null) r else swipeable(r, onSwipe)
        g.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, if (g.childCount == 0) 94 else 92))
    }

    /** Drag the row left or right past a quarter of its width to delete it. */
    private fun swipeable(r: View, onSwipe: () -> Unit): View {
        val trash = android.widget.ImageView(context).apply {
            setImageDrawable(Ic("trash"))
            setColorFilter(Color.WHITE)
        }
        val under = FrameLayout(context).apply {
            setBackgroundColor(0xCCC0392B.toInt())
            alpha = 0f
            addView(trash, LayoutParams(40, 40))
        }
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        r.setOnTouchListener { v, ev ->
            // The menu stage is scaled: finger pixels are not row units.
            var scale = 1f
            var p: View? = v
            while (p != null) {
                scale *= p.scaleX
                p = p.parent as? View
            }
            val dx = ev.rawX - downX
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(ev.rawY - downY)) {
                        dragging = true
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        // Drop the pending tap, or letting go would also click the row.
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        v.onTouchEvent(cancel)
                        cancel.recycle()
                    }
                    if (dragging) {
                        v.translationX = dx / scale
                        under.alpha = (kotlin.math.abs(v.translationX) / (v.width / 4f)).coerceAtMost(1f)
                        trash.layoutParams = LayoutParams(40, 40, Gravity.CENTER_VERTICAL or if (dx > 0) Gravity.LEFT else Gravity.RIGHT)
                            .apply { setMargins(36, 0, 36, 0) }
                    }
                    dragging
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val was = dragging
                    dragging = false
                    if (was) {
                        val far = ev.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(v.translationX) >= v.width / 4f
                        v.animate().translationX(0f).setDuration(180).start()
                        under.animate().alpha(0f).setDuration(180).start()
                        if (far) {
                            Sfx.click()
                            onSwipe()
                        }
                    }
                    was
                }
                else -> false
            }
        }
        return FrameLayout(context).apply {
            addView(under, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(r, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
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
        makeSegments(listOf(t("Mati", "Off"), t("Nyala", "On")), if (checked) 1 else 0) { onChange(it == 1) }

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
            }.also { it.minWidth = 130 }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = 2; rightMargin = -2 })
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
