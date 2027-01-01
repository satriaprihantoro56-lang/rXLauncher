package nsun5.port.engine

import nsun5.port.engine.NativePlatformBridge
import nsun5.port.engine.TouchBridge

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import nsun5.port.MainActivity
import nsun5.port.R
import nsun5.port.data.EngineSettings
import nsun5.port.data.GamePaths
import nsun5.port.data.Renderer
import nsun5.port.data.GpuDrivers
import nsun5.port.touch.PadMap
import nsun5.port.touch.PadMapStore
import nsun5.port.touch.PadScene
import nsun5.port.touch.PadTranslator
import nsun5.port.touch.TouchConfig
import nsun5.port.touch.TouchMode
import nsun5.port.touch.TouchListener
import nsun5.port.touch.TouchSurface
import nsun5.port.touch.createTouchSurface
import nsun5.port.touch.view
import nsun5.port.touch.TouchStore
import java.io.File

class GameActivity : Activity() {
    
    private lateinit var contentRoot: FrameLayout
    private lateinit var gameSurface: GameSurfaceView
    private lateinit var paths: GamePaths
    private lateinit var store: TouchStore
    private lateinit var es: EngineSettings
    private lateinit var padStore: PadMapStore
    private var pad: TouchSurface? = null
    
    private var padMap = PadMap()
    private val translator = PadTranslator(PadMap())
    
    private var rendererInUse = "Vulkan"

    private fun readActiveRendererLabel(): String {
        val raw = runCatching {
            listOf(
                File(paths.sys, "active_renderer.txt"),
                File(paths.sys, "gsx/active_renderer.txt"),
            ).firstOrNull { it.isFile }?.readText()?.trim()
        }.getOrNull()
        return if (!raw.isNullOrEmpty()) raw else "Vulkan"
    }

    private fun refreshRendererLabel() {
        runCatching { rendererInUse = readActiveRendererLabel() }
    }
    
    private var online: OnlineGame? = null
    private val handler = Handler(Looper.getMainLooper())

    
    private var onlineChosen = -1
    private var lastMasteryFight = 0

    private val watchMenu = object : Runnable {
        override fun run() {
            pad?.suppressed = menu?.isOpen == true || onlineMenu != null
            if (online == null) {
                val n = runCatching { TouchBridge.nativeOnlineMenu() }.getOrDefault(-1)
                if (onlineChosen < 0) onlineChosen = n
                else if (n > onlineChosen) {
                    onlineChosen = n
                    openOnlineMenu()
                }
            }
            if (TouchBridge.scene() == 2) {
                val mr = TouchBridge.matchResult()
                val fight = mr["fight"] ?: 0
                if (fight > 0 && fight != lastMasteryFight) {
                    lastMasteryFight = fight
                    val activeChar = nsun5.port.data.OnlineAdvanced.savedFavChar(this@GameActivity)
                    nsun5.port.data.OnlineAdvanced.recordLocalCharFight(this@GameActivity, activeChar, xpGain = 60)
                }
            }
            handler.postDelayed(this, 50)
        }
    }

    private fun bootLog(msg: String) {
        runCatching {
            val f = File(paths.sys, "nsun5_boot.txt")
            f.appendText("[kt] ${java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date())} $msg\n")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (processStarted) {
            super.onCreate(savedInstanceState)
        applyFullscreen()
            android.util.Log.w("nsun5", "GameActivity: stale :game process detected, restarting cleanly")
            restartIntoMatch()
            finish()
            return
        }
        processStarted = true
        paths = GamePaths(this).also { it.ensure() }
        runCatching { File(paths.sys, "nsun5_boot.txt").writeText("=== NSUN5 boot ===\n") }
        bootLog("onCreate start")
        es = EngineSettings(paths.settings)
        es.set(EngineSettings.FPS60, 0) // v2.14: one FPS setting only; the old pacer stays off
        // Undo what v2.03 forced, only for phones that ran it.
        if (es.get("mig_203", 0) == 1) {
            es.set(EngineSettings.ASPECT, 2333)
            es.set(EngineSettings.FRAMEGEN, 2)
            es.set("mig_203", 2)
        }
        // v2.45: once, back to the stable settings (30 FPS, no frame generation)
        if (es.get("mig_245", 0) == 0) {
            es.set(EngineSettings.FPS_MODE, 30)
            es.set(EngineSettings.FRAMEGEN, 1)
            es.set("mig_245", 1)
        }
        // v2.73: once, the v1.96 recipe (the game at its own rate + Frame Generation 2x). mig_245 had turned
        // frame generation off, and 60 FPS mode drops to 30 in fights on this class of phone.
        if (es.get("mig_273", 0) == 0) {
            es.set(EngineSettings.FPS_MODE, 30)
            es.set(EngineSettings.FRAMEGEN, 2)
            es.set("mig_273", 1)
        }
        runCatching {
            val am = getSystemService(android.app.ActivityManager::class.java)
            val memInfo = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalRamGb = memInfo.totalMem / (1024L * 1024L * 1024L)
            val isMali = runCatching { File(paths.sys, "gpu_name.txt").takeIf { it.isFile }?.readText()?.contains("mali", ignoreCase = true) == true }.getOrDefault(false)
            val ui = getSharedPreferences("nsun5_migrate", MODE_PRIVATE)
            if (!ui.getBoolean("full_v1", false)) {
                ui.edit().putBoolean("full_v1", true).apply()
                es.set(EngineSettings.ASPECT, 2333)
            }
            // v2.09: fill the screen once. "Penuh" has no per-draw 21:9 rules (the source of the boxes).
            if (!ui.getBoolean("fill_v209", false)) {
                ui.edit().putBoolean("fill_v209", true).apply()
                es.set(EngineSettings.ASPECT, 0)
            }
            // start from the screen's own resolution (100%) once
            if (!ui.getBoolean("res_native", false)) {
                ui.edit().putBoolean("res_native", true).apply()
                es.set(EngineSettings.RES_PCT, 100)
                es.set(EngineSettings.SCALE4, 4)
                es.set(EngineSettings.SCALE, 1)
            }
            if ((totalRamGb in 1..4 || isMali) && es.get(EngineSettings.SCALE4, -1) == -1) {
                es.set(EngineSettings.SCALE4, 2)
                es.set(EngineSettings.SCALE, 1)
                es.set(EngineSettings.PRESENT, 3)
                android.util.Log.i("nsun5", "Low-end device detected (${totalRamGb}GB RAM): applied playable defaults")
            }
        }
        padStore = PadMapStore(paths.sys)
        padMap = padStore.load()
        translator.map = padMap
        runCatching {
            Renderer.apply(es, paths)
            refreshRendererLabel()
            val lang = 0
            if (es.get(EngineSettings.LANG, -1) != lang) es.set(EngineSettings.LANG, lang)
        }
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        store = TouchStore(paths.sys)
        installDataList()
        runCatching { copyGsxResources() }
        runCatching { nsun5.port.data.ModSaves.prepare(paths) }
        online = runCatching { OnlineGame.from(this, paths) }.getOrNull()
        super.onCreate(savedInstanceState)
        NativePlatformBridge.attach(this)
        nsun5.port.data.DiscLibrary.jpEngine = EngineBridge.has(this, EngineBridge.JP_LIBRARY)
        runCatching {
            kotlinx.coroutines.runBlocking {
                nsun5.port.data.GameDataInstaller(this@GameActivity, paths, contentResolver).ensureBoot()
            }
        }.onFailure { bootLog("boot files of the disc: ${it.message}") }
        val libName = engineLibrary()
        bootLog("loading library: $libName")
        NativePlatformBridge.load(libName)
        bootLog("library loaded: $libName")
        applyDisplayPrefs()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        contentRoot = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        gameSurface = GameSurfaceView(this) {
            val args = engineArguments()
            bootLog("surface ready, starting engine (isoArg=${args.getOrNull(4).orEmpty().ifEmpty { "EMPTY" }})")
            val ok = NativePlatformBridge.start(args)
            bootLog("NativePlatformBridge.start returned $ok")
        }
        contentRoot.addView(gameSurface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.CENTER))
        contentRoot.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) updateSurfaceAspect()
        }
        setContentView(contentRoot)
        updateSurfaceAspect()
        val savedResPct = es.get(EngineSettings.RES_PCT, (es.get(EngineSettings.SCALE4, 4) * 25).coerceIn(25, 200)).coerceIn(25, 200)
        TouchBridge.setResPct(savedResPct)
        TouchBridge.setAppIndo(!nsun5.port.AppLang.isEnglish(this))
        gameSurface.requestFocus()
        if (online == null && !nsun5.port.data.Online.modsOn(paths)) runCatching { TouchBridge.nativeSetMenuOnline(true) }
        preferRefresh()
        addTouchPad()
        nsun5.port.DynamicIsland.attach(this, contentRoot, ::openMusic)
        contentRoot.let { layout ->
            online?.attach(layout)
            if (online == null) {
                TrainingQueue.consume(paths)?.let { req ->
                    trainingQueue = TrainingQueueOverlay(this, paths, req).also { it.attach(layout) }
                }
            }
        }
    }

    
    private fun preferRefresh() {
        runCatching {
            val esNow = EngineSettings(paths.settings)
            val fpsMode = esNow.get(EngineSettings.FPS_MODE, 30).let {
                if (it == 30 || it == 60 || it == 90 || it == 120 || it == 144) it else if (it == 0 || it > 144) 144 else 60
            }
            val display = windowManager.defaultDisplay
            val now = display.mode
            val sameRes = display.supportedModes
                .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            // Frame Generation multiplies the limit, the screen has to keep up with the result
            val multiplier = esNow.get(EngineSettings.FRAMEGEN, 1).let { if (it > 10) it - 10 else it }.coerceIn(1, 4)
            val target = (fpsMode * multiplier).toFloat().coerceAtMost(144f)
            val best = sameRes.filter { Math.round(it.refreshRate).toFloat() >= target }
                .minByOrNull { Math.abs(Math.round(it.refreshRate) - target) }
                ?: sameRes.filter { it.refreshRate <= 144.5f }.maxByOrNull { it.refreshRate }
                ?: sameRes.maxByOrNull { it.refreshRate }
                ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
            android.util.Log.i("nsun5", "render-v1.0 display: fps_mode=$fpsMode -> mode ${best.modeId} at ${best.refreshRate} Hz")
        }
    }

    


    
    private var meterLevel = 0

    private fun addPerfOverlay(layout: ViewGroup) {
        val density = resources.displayMetrics.density
        fun d(v: Int): Int = (v * density).toInt()

        val prefs = getSharedPreferences("nsun5_perf_overlay", MODE_PRIVATE)
        val barRoot = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(d(9), d(4), d(9), d(4))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = d(12).toFloat()
                setColor(android.graphics.Color.argb(176, 12, 14, 20))
                setStroke(1, android.graphics.Color.argb(42, 255, 255, 255))
            }
            elevation = d(4).toFloat()
            isClickable = true
        }

        val fpsVal = TextView(this).apply {
            text = "0 FPS"
            setTextColor(android.graphics.Color.parseColor("#F5F7FA"))
            textSize = 11.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }
        val extraTv = TextView(this).apply {
            text = ""
            setTextColor(android.graphics.Color.argb(200, 210, 218, 232))
            textSize = 10.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setPadding(d(6), 0, 0, 0)
            visibility = android.view.View.GONE
        }
        barRoot.addView(fpsVal)
        barRoot.addView(extraTv)

        val lp = android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.TOP or android.view.Gravity.END,
        ).apply {
            topMargin = d(10)
            rightMargin = d(36)
        }
        layout.addView(barRoot, lp)

        // Restore saved manual drag offset if available
        if (prefs.contains("tx") && prefs.contains("ty")) {
            barRoot.translationX = prefs.getFloat("tx", 0f)
            barRoot.translationY = prefs.getFloat("ty", 0f)
        }

        // Manual drag + 1-tap toggle between FPS only (1) and compact Full (3)
        val touchSlop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startTx = 0f
        var startTy = 0f
        var dragging = false
        barRoot.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startTx = v.translationX
                    startTy = v.translationY
                    dragging = false
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (!dragging && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        v.translationX = startTx + dx
                        v.translationY = startTy + dy
                    }
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        prefs.edit().putFloat("tx", v.translationX).putFloat("ty", v.translationY).apply()
                    } else {
                        // 1 tap cycles: FPS (1) <-> Full compact (3)
                        meterLevel = if (meterLevel == 1) 3 else 1
                        es.set(EngineSettings.METER, meterLevel)
                        extraTv.visibility = if (meterLevel == 1) android.view.View.GONE else android.view.View.VISIBLE
                    }
                    true
                }
                else -> false
            }
        }

        val am = getSystemService(android.app.ActivityManager::class.java)

        fun readRamMb(): Int {
            val pssMb = runCatching {
                val mi = am?.getProcessMemoryInfo(intArrayOf(Process.myPid()))?.firstOrNull()
                if (mi != null) mi.totalPss / 1024 else 0
            }.getOrDefault(0)
            if (pssMb > 0) return pssMb
            val rt = Runtime.getRuntime()
            return maxOf(1, ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).toInt())
        }

        fun readTempC(): Int {
            val bat = runCatching {
                registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            return bat?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0)?.let { if (it > 0) it / 10 else 0 } ?: 0
        }

        barRoot.post(object : Runnable {
            override fun run() {
                if (meterLevel <= 0) {
                    barRoot.visibility = android.view.View.GONE
                } else {
                    val raw = TouchBridge.perfLine()
                    val vsyncs = raw.substringBefore(' ').toFloatOrNull() ?: 0f
                    val picture = if (vsyncs > 0f) vsyncs / TouchBridge.divider().coerceAtLeast(1) else 0f
                    val rate = TouchBridge.presentRate()
                    val shownFps = if (rate > 0) rate else picture.toInt()
                    fpsVal.text = "$shownFps FPS"
                    fpsVal.setTextColor(
                        when {
                            shownFps >= 45 -> android.graphics.Color.parseColor("#34D399")
                            shownFps >= 28 -> android.graphics.Color.parseColor("#FFC857")
                            else -> android.graphics.Color.parseColor("#FF6961")
                        }
                    )

                    if (meterLevel == 1) {
                        extraTv.visibility = android.view.View.GONE
                    } else {
                        val ram = readRamMb()
                        val temp = readTempC()
                        extraTv.text = if (temp > 0) "· ${ram}M · ${temp}°C" else "· ${ram}M"
                        extraTv.visibility = android.view.View.VISIBLE
                    }
                    barRoot.visibility = android.view.View.VISIBLE
                }
                barRoot.postDelayed(this, 600)
            }
        })
    }

    private var onlineMenu: OnlineMenuHost? = null
    private var onlineLobby: nsun5.port.data.OnlineLobby? = null

    private fun openOnlineMenu() {
        if (onlineMenu != null) return
        val layout = contentRoot
        releaseInputs()
        TouchBridge.setPadHeld(true)
        val lobby = onlineLobby ?: nsun5.port.data.OnlineLobby(application).also { onlineLobby = it }
        val fp = nsun5.port.data.Online.fingerprint(this, paths)
        val host = OnlineMenuHost(this, lobby, fp, close = ::closeOnlineMenu, start = ::restartIntoMatch)
        host.installOwners(window.decorView, layout)
        layout.addView(host, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        onlineMenu = host
        pad?.suppressed = true
        host.post { host.focus() }
    }

    private fun closeOnlineMenu() {
        val host = onlineMenu ?: return
        onlineLobby?.cancel()
        (host.parent as? ViewGroup)?.removeView(host)
        onlineMenu = null
        TouchBridge.setPadHeld(false)
        focusGame()
    }

    
    private fun restartIntoMatch() {
        runOnUiThread {
            TouchBridge.releaseAll()
            startActivity(Intent(this, nsun5.port.OnlineRestartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 200)
        }
    }

    
    private fun onlineMenuKey(host: OnlineMenuHost, event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount))
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (!down) host.back()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                host.focus()
                return super.dispatchKeyEvent(event)
            }
        }
        return true
    }

    private var onlineHat = 0

    
    private fun onlineMenuMotion(ev: MotionEvent): Boolean {
        val x = ev.getAxisValue(MotionEvent.AXIS_HAT_X).let { if (kotlin.math.abs(it) > 0.5f) it else ev.getAxisValue(MotionEvent.AXIS_X) }
        val y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y).let { if (kotlin.math.abs(it) > 0.5f) it else ev.getAxisValue(MotionEvent.AXIS_Y) }
        val dir = when {
            y < -0.5f -> KeyEvent.KEYCODE_DPAD_UP
            y > 0.5f -> KeyEvent.KEYCODE_DPAD_DOWN
            x < -0.5f -> KeyEvent.KEYCODE_DPAD_LEFT
            x > 0.5f -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> 0
        }
        if (dir != onlineHat) {
            onlineHat = dir
            if (dir != 0) {
                onlineMenu?.focus()
                super.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, dir))
                super.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, dir))
            }
        }
        return true
    }

    private var trainingQueue: TrainingQueueOverlay? = null

    fun restartForOnlineMatch() {
        runCatching {
            startActivity(Intent(this, nsun5.port.OnlineRestartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private var menu: GameMenuHost? = null

    private val menuActions = object : GameMenuActions {
        override fun setting(key: String, value: Int) = applySetting(key, value)
        override fun touch(c: TouchConfig) = setTouch(c)
        override fun padMap(m: PadMap) = setPadMap(m)
        override fun editLayout() = startLayoutEdit()
        override fun openMusic() = this@GameActivity.openMusic()
        override fun pickFile(title: String, extensions: Set<String>, onPick: (android.net.Uri) -> Unit) =
            this@GameActivity.pickFile(title, extensions, onPick)
        override fun displayChanged() {
            applyDisplayPrefs()
            TouchBridge.setAppIndo(!nsun5.port.AppLang.isEnglish(this@GameActivity))
        }
        override fun openOnline() {
            closeMenu()
            openOnlineMenu()
        }
        override fun onlineBlocked(): String? = when {
            online != null -> nsun5.port.Rxl.tr(this@GameActivity, "Kamu sedang dalam pertandingan online.", "You are in an online match.")
            nsun5.port.data.Online.modsOn(paths) -> "Matikan semua mod di Mods Manager dulu. Online butuh game asli."
            else -> null
        }
        override fun resume() = closeMenu()
        override fun restart() = restartIntoMatch()
        override fun quit() {
            runOnUiThread {
                runCatching { TouchBridge.releaseAll() }
                runCatching { finishAndRemoveTask() }
                Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 120)
            }
        }
    }

    private var onFilePicked: ((android.net.Uri) -> Unit)? = null

    private fun pickFile(title: String, extensions: Set<String>, onPick: (android.net.Uri) -> Unit) {
        nsun5.port.FileBrowser(this, title, extensions, { systemPick(onPick) }, onPick).show()
    }

    private fun systemPick(onPick: (android.net.Uri) -> Unit) {
        onFilePicked = onPick
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        runCatching { startActivityForResult(intent, REQUEST_PICK) }
            .onFailure {
                android.widget.Toast.makeText(this, "Pemilih file tidak tersedia", android.widget.Toast.LENGTH_SHORT).show()
            }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK) return
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null) onFilePicked?.invoke(uri)
        onFilePicked = null
    }

    private fun openMusic() {
        nsun5.port.MusicUi.show(this, getSharedPreferences("nsun5_prefs", MODE_PRIVATE), 0)
    }

    private fun menuHost(): GameMenuHost? {
        menu?.let { return it }
        val layout = contentRoot
        refreshRendererLabel()
        val state = GameMenuState(
            es.snapshot(), pad?.config ?: store.load(), padMap, online = online != null,
            maxRefresh = DisplayCaps.maxRefresh(this), rendererInUse = rendererInUse,
        )
        return GameMenuHost(this, state, menuActions).also {
            it.installOwners(window.decorView, layout)
            layout.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            menu = it
        }
    }

    private fun openMenu(byPad: Boolean) {
        val m = menuHost() ?: return
        if (m.isOpen) return
        releaseInputs()
        if (online == null) TouchBridge.setPaused(true)
        m.state.engine = es.snapshot()
        m.state.touch = pad?.config ?: store.load()
        m.state.padMap = padMap
        m.state.controllers = connectedControllers()
        m.state.helpScene = PadScene.FIGHT
        m.state.look = MenuLook.of(this)
        menuDowns.clear()
        captureSwallow.clear()
        m.show(byPad)
    }

    private fun closeMenu() {
        val m = menu ?: return
        if (!m.isOpen) return
        if (pad?.editing == true) pad?.editing = false
        stopNav()
        m.hide()
        if (online == null) TouchBridge.setPaused(false)
        focusGame()
    }

    
    private fun focusGame() {
        gameSurface.requestFocus()
    }

    
    private fun startLayoutEdit() {
        val p = pad ?: return
        menu?.stepAside()
        p.editing = true
    }

    private fun endLayoutEdit() {
        val p = pad ?: return
        p.editing = false
        menu?.let {
            it.state.touch = p.config
            if (it.isOpen) it.comeBack()
        }
    }

    
    private fun applySetting(key: String, value: Int) {
        es.set(key, value)
        when (key) {
            EngineSettings.RES_PCT -> {
                val pct = value.coerceIn(25, 200)
                es.set(EngineSettings.SCALE4, (pct / 25).coerceIn(1, 8))
                es.set(EngineSettings.SCALE, maxOf(1, (pct + 50) / 100))
                TouchBridge.setResPct(pct)
                applyVideo()
            }
            EngineSettings.SCALE4 -> {
                val pct = (value * 25).coerceIn(25, 200)
                es.set(EngineSettings.RES_PCT, pct)
                es.set(EngineSettings.SCALE, EngineSettings.wholeScale(value))
                TouchBridge.setResPct(pct)
                applyVideo()
            }
            EngineSettings.ASPECT -> applyVideo()
            EngineSettings.FPS_MODE -> {
                applyVideo()
                preferRefresh()
            }
            EngineSettings.VSYNC -> TouchBridge.setVsync(value != 0)
            EngineSettings.METER -> meterLevel = value
            EngineSettings.FX_OFF -> TouchBridge.setFxOff(value)
            EngineSettings.FILTER -> applyVideo()
            EngineSettings.FRAMEGEN -> {
                TouchBridge.setFrameGen(value)
                preferRefresh()
            }
            EngineSettings.ACCURATE -> TouchBridge.setAccurate(value != 0)
            EngineSettings.TEXT_ID -> TouchBridge.setTextId(value != 0)
            EngineSettings.SPECIAL_ONE, EngineSettings.SPECIAL_BUTTON, EngineSettings.MASH_PERCENT ->
                TouchBridge.setAssist(
                    0,
                    es.get(EngineSettings.SPECIAL_BUTTON, 0x20),
                    es.get(EngineSettings.MASH_PERCENT, 100),
                )
            EngineSettings.RENDERER -> runCatching { Renderer.apply(es, paths) }
        }
        menu?.state?.engine = es.snapshot()
    }

    private fun updateSurfaceAspect() {
        if (!::contentRoot.isInitialized || !::gameSurface.isInitialized) return
        contentRoot.post {
            val cur = gameSurface.layoutParams as? FrameLayout.LayoutParams
            if (cur == null || cur.width != ViewGroup.LayoutParams.MATCH_PARENT || cur.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                gameSurface.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.Gravity.CENTER,
                )
                android.util.Log.i("nsun5", "surface kept full-screen MATCH_PARENT for aspect_milli=${es.get(EngineSettings.ASPECT, 0)}")
            }
        }
    }

    private fun applyVideo() {
        updateSurfaceAspect()
        val pct = es.get(EngineSettings.RES_PCT, (es.get(EngineSettings.SCALE4, 4) * 25).coerceIn(25, 200)).coerceIn(25, 200)
        val autoFilter = if (pct >= 100) 1 else 0
        es.set(EngineSettings.FILTER, autoFilter)
        TouchBridge.setResPct(pct)
        TouchBridge.setVideo(
            es.get(EngineSettings.SCALE4, 4), autoFilter,
            es.get(EngineSettings.ASPECT, 2333), es.get(EngineSettings.FPS_MODE, 30),
        )
        TouchBridge.setVsync(es.get(EngineSettings.VSYNC, 1) != 0)
        TouchBridge.setFxOff(0)
        TouchBridge.setZeroFg(0)
    }

    
    private fun setTouch(c: TouchConfig) {
        val old = pad
        if (old != null && old.config.layout != c.layout) {
            val parent = old.view.parent as? ViewGroup
            if (parent != null) {
                val at = parent.indexOfChild(old.view)
                parent.removeView(old.view)
                val v = createTouchSurface(this, c)
                v.listener = padListener
                v.suppressed = old.suppressed
                parent.addView(v.view, at, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                pad = v
            }
        } else {
            old?.config = c
        }
        store.save(c)
        menu?.state?.touch = c
    }

    private fun setPadMap(m: PadMap) {
        padMap = m
        padStore.save(m)
        translator.reset()
        translator.map = m
        TouchBridge.setPhysical(0, 128, 128, 128, 128)
        menu?.state?.padMap = m
    }

    private fun connectedControllers(): List<String> = runCatching {
        InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
            .filter { !it.isVirtual && fromController(it.sources) }.map { it.name }.distinct()
    }.getOrDefault(emptyList())

    private val padListener = object : TouchListener {
        override fun onPad(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) = TouchBridge.setPad(buttons, lx, ly, rx, ry)

        override fun onMenu() = openMenu(byPad = false)

        override fun onOptions() = openMenu(byPad = false)

        override fun onConfigChanged(config: TouchConfig) {
            store.save(config)
            menu?.state?.touch = config
        }

        override fun onEditDone() = endLayoutEdit()
    }

    private fun addTouchPad() {
        val layout = contentRoot
        val view = createTouchSurface(this, store.load())
        view.listener = padListener
        layout.addView(view.view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pad = view
        meterLevel = es.get(EngineSettings.METER, 0)
        addPerfOverlay(layout)
    }

    override fun onResume() {
        super.onResume()
        applyFullscreen()
        NativePlatformBridge.lifecycle(NativePlatformBridge.LIFE_FOREGROUND)
        pad?.let { it.config = store.load() }
        handler.post(watchMenu)
        runCatching { getSystemService(InputManager::class.java)?.registerInputDeviceListener(deviceListener, handler) }
        controllerGone()
    }

    override fun onPause() {
        runCatching { getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(deviceListener) }
        handler.removeCallbacks(watchMenu)
        stopNav()
        releaseInputs()
        NativePlatformBridge.lifecycle(NativePlatformBridge.LIFE_BACKGROUND)
        super.onPause()
    }

    
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        applyFullscreen()
    }

    /** Brightness and keep-awake, from the Display tab. */
    private fun applyDisplayPrefs() {
        val p = getSharedPreferences("nsun5_prefs", MODE_PRIVATE)
        if (p.getBoolean("keep_on", true)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val percent = p.getInt("brightness", 0)
        window.attributes = window.attributes.apply {
            screenBrightness = if (percent <= 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else percent / 100f
        }
    }

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(nsun5.port.AppLang.wrap(base))

    private fun applyFullscreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R)
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        }
    }

    
    private val held = HashSet<Int>()
    
    private val comboSwallow = HashSet<Int>()
    
    private val menuDowns = HashSet<Int>()
    
    private val captureSwallow = HashSet<Int>()
    
    private val dpadKeyDevices = HashSet<Int>()

    
    private fun releaseInputs() {
        TouchBridge.releaseAll()
        translator.reset()
    }

    private fun pushPhysical() = TouchBridge.setPhysical(translator.buttons(), translator.lx, translator.ly, translator.rx, translator.ry)

    
    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit

        override fun onInputDeviceRemoved(deviceId: Int) {
            dpadKeyDevices.remove(deviceId)
            controllerGone()
        }

        override fun onInputDeviceChanged(deviceId: Int) = controllerGone()
    }

    
    private fun controllerGone() {
        if (connectedControllers().isNotEmpty()) return
        translator.reset()
        pushPhysical()
        held.clear()
        val v = pad ?: return
        if (v.hiddenForPad) {
            v.hiddenForPad = false
            v.view.invalidate()
        }
    }

    
    private fun padUsed() {
        val v = pad ?: return
        if (v.config.mode == TouchMode.AUTO && !v.editing) v.hiddenForPad = true
    }

    private fun fromController(source: Int): Boolean =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    private fun isPadKey(ev: KeyEvent): Boolean =
        KeyEvent.isGamepadButton(ev.keyCode) || fromController(ev.source) ||
            ev.keyCode in DPAD_KEYS && ev.device?.let { fromController(it.sources) } == true

    
    private fun axisPushed(ev: MotionEvent): Boolean = PAD_AXES.any { kotlin.math.abs(ev.getAxisValue(it)) > 0.5f }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (fromController(ev.source) && ev.actionMasked == MotionEvent.ACTION_MOVE) {
            if (onlineMenu != null) return onlineMenuMotion(ev)
            val m = menu
            if (m != null && m.isShowing) return menuMotion(m, ev)
            if (pad?.editing == true) return true
            if (axisPushed(ev)) padUsed()
            run {
                val twoSticks = ev.device?.getMotionRange(MotionEvent.AXIS_Z, ev.source) != null
                translator.axes(
                    ev.getAxisValue(MotionEvent.AXIS_HAT_X), ev.getAxisValue(MotionEvent.AXIS_HAT_Y),
                    maxOf(ev.getAxisValue(MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(MotionEvent.AXIS_BRAKE)),
                    maxOf(ev.getAxisValue(MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(MotionEvent.AXIS_GAS)),
                    ev.getAxisValue(MotionEvent.AXIS_X), ev.getAxisValue(MotionEvent.AXIS_Y),
                    ev.getAxisValue(if (twoSticks) MotionEvent.AXIS_Z else MotionEvent.AXIS_RX),
                    ev.getAxisValue(if (twoSticks) MotionEvent.AXIS_RZ else MotionEvent.AXIS_RY),
                )
                pushPhysical()
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private var navDir = 0
    private val navRepeat = object : Runnable {
        override fun run() {
            if (navDir == 0) return
            navStep(navDir)
            handler.postDelayed(this, 110)
        }
    }

    private fun stopNav() {
        navDir = 0
        handler.removeCallbacks(navRepeat)
    }

    private fun navStep(code: Int) {
        menu?.ensureFocus()
        val t = SystemClock.uptimeMillis()
        deliver(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        deliver(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun menuMotion(m: GameMenuHost, ev: MotionEvent): Boolean {
        val st = m.state
        st.padNav = true
        val useHat = ev.deviceId !in dpadKeyDevices
        val hx = if (useHat) ev.getAxisValue(MotionEvent.AXIS_HAT_X) else 0f
        val hy = if (useHat) ev.getAxisValue(MotionEvent.AXIS_HAT_Y) else 0f
        val bit = st.capture
        if (bit != null) {
            val code = when {
                maxOf(ev.getAxisValue(MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.6f -> KeyEvent.KEYCODE_BUTTON_L2
                maxOf(ev.getAxisValue(MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(MotionEvent.AXIS_GAS)) > 0.6f -> KeyEvent.KEYCODE_BUTTON_R2
                hy < -0.5f -> KeyEvent.KEYCODE_DPAD_UP
                hy > 0.5f -> KeyEvent.KEYCODE_DPAD_DOWN
                hx < -0.5f -> KeyEvent.KEYCODE_DPAD_LEFT
                hx > 0.5f -> KeyEvent.KEYCODE_DPAD_RIGHT
                else -> 0
            }
            if (code != 0) {
                setPadMap(st.padMap.bind(bit, code))
                st.capture = null
                m.refresh()
            }
            return true
        }
        val x = ev.getAxisValue(MotionEvent.AXIS_X)
        val y = ev.getAxisValue(MotionEvent.AXIS_Y)
        val dir = when {
            hy < -0.5f || y < -0.6f -> KeyEvent.KEYCODE_DPAD_UP
            hy > 0.5f || y > 0.6f -> KeyEvent.KEYCODE_DPAD_DOWN
            hx < -0.5f || x < -0.6f -> KeyEvent.KEYCODE_DPAD_LEFT
            hx > 0.5f || x > 0.6f -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> 0
        }
        if (dir != navDir) {
            stopNav()
            navDir = dir
            if (dir != 0) {
                navStep(dir)
                handler.postDelayed(navRepeat, 380)
            }
        }
        return true
    }

    
    private fun deliver(ev: KeyEvent): Boolean = super.dispatchKeyEvent(ev)

    
    private fun menuKey(m: GameMenuHost, ev: KeyEvent, fromPad: Boolean): Boolean {
        val st = m.state
        val code = ev.keyCode
        val down = ev.action == KeyEvent.ACTION_DOWN
        if (fromPad || code in DPAD_KEYS) st.padNav = true
        val bit = st.capture
        if (bit != null) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) {
                    st.capture = null
                    m.refresh()
                }
                return true
            }
            if (down && ev.repeatCount == 0 && PadMap.bindable(code)) {
                setPadMap(st.padMap.bind(bit, code))
                st.capture = null
                captureSwallow += code
                m.refresh()
            }
            return true
        }
        if (code in captureSwallow) {
            if (!down) captureSwallow -= code
            return true
        }
        if (down && ev.repeatCount == 0) menuDowns += code
        val pressed = !down && menuDowns.remove(code)
        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> {
                if (pressed && !st.back()) closeMenu()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_MODE -> {
                if (pressed && st.overlay == null) closeMenu()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L1 -> {
                if (down && ev.repeatCount == 0) m.stepTab(-1)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_R1 -> {
                if (down && ev.repeatCount == 0) m.stepTab(1)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A -> {
                m.ensureFocus()
                deliver(
                    KeyEvent(
                        ev.downTime, ev.eventTime, ev.action, KeyEvent.KEYCODE_DPAD_CENTER, ev.repeatCount, ev.metaState,
                        ev.deviceId, ev.scanCode, ev.flags, ev.source,
                    ),
                )
                return true
            }
        }
        if (KeyEvent.isGamepadButton(code)) return true
        if (code in DPAD_KEYS) {
            m.ensureFocus()
            deliver(ev)
            return true
        }
        return deliver(ev)
    }

    
    @Suppress("unused")
    fun netPost(url: String, body: String): String = netRequest(url, body, "")

    
    @Suppress("unused")
    fun netRequest(url: String, body: String?, headers: String?): String = runCatching {
        val c = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = if (body != null) "POST" else "GET"
            doOutput = body != null
            connectTimeout = 8_000
            readTimeout = 12_000
            if (body != null) setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "NSUN5-Android")
            headers.orEmpty().lineSequence().forEach { line ->
                val k = line.substringBefore(':', "").trim()
                if (k.isNotEmpty()) setRequestProperty(k, line.substringAfter(':').trim())
            }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) android.util.Log.w("nsun5", "net: HTTP $code from ${url.substringAfterLast('/')}: ${text.take(200)}")
            text
        } finally {
            c.disconnect()
        }
    }.getOrElse {
        android.util.Log.w("nsun5", "net: ${url.substringAfterLast('/')} failed: $it")
        ""
    }

    @Volatile private var quitting = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_FRESH, false)) {
            android.util.Log.i("nsun5", "GameActivity: fresh start requested via onNewIntent, restarting :game")
            trainingQueue?.stop()
            online?.leave()
            restartIntoMatch()
        }
    }

    override fun onDestroy() {
        trainingQueue?.stop()
        if (isFinishing) NativePlatformBridge.lifecycle(NativePlatformBridge.LIFE_QUIT)
        super.onDestroy()
        if (isFinishing) {
            handler.postDelayed({ Process.killProcess(Process.myPid()) }, 250)
        }
    }

    
    @Suppress("unused")
    fun quitToApp(page: String? = null) {
        if (quitting) return
        quitting = true
        trainingQueue?.stop()
        val og = online
        if (og != null) {
            og.forfeitAndLeave { finishQuitToApp(page) }
        } else {
            finishQuitToApp(page)
        }
    }

    private fun finishQuitToApp(page: String? = null) {
        runOnUiThread {
            TouchBridge.releaseAll()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .apply { if (page != null) putExtra(MainActivity.EXTRA_PAGE, page) },
            )
        }
        handler.postDelayed({ Process.killProcess(Process.myPid()) }, 450)
    }

    
    private fun installDataList() {
        for (name in listOf("libbt3.so.dat", "libbt3.so.rel", "libbt3.so.mem")) {
            val out = File(paths.sys, name)
            runCatching {
                assets.open(name).use { input ->
                    val bytes = input.readBytes()
                    if (!out.exists() || out.length() != bytes.size.toLong() || !out.readBytes().contentEquals(bytes)) {
                        out.writeBytes(bytes)
                    }
                }
            }
        }
        val stamp = File(paths.sys, ".engine-files")
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).lastUpdateTime.toString() }.getOrDefault("0")
        if (!stamp.exists() || stamp.readText() != version) {
            runCatching {
                copyAssetTree("engine", paths.sys)
                stamp.writeText(version)
            }.onFailure { android.util.Log.w("nsun5", "engine files: $it") }
        }
    }

    private fun copyAssetTree(path: String, into: File) {
        val names = assets.list(path).orEmpty()
        if (names.isEmpty()) {
            val rel = path.substringAfter('/', "")
            if (rel.isEmpty()) return
            val out = File(into, rel)
            out.parentFile?.mkdirs()
            assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
            return
        }
        names.forEach { copyAssetTree("$path/$it", into) }
    }

    
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val fromPad = isPadKey(event)
        if (fromPad) {
            if (down) held += code else held -= code
            if (code in DPAD_KEYS) dpadKeyDevices += event.deviceId
        }
        if (!down && comboSwallow.remove(code)) return true
        if (pad?.editing == true) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) endLayoutEdit()
                return true
            }
            return if (fromPad) true else super.dispatchKeyEvent(event)
        }
        onlineMenu?.let { return onlineMenuKey(it, event) }
        val m = menu
        if (m != null && m.isShowing) return menuKey(m, event, fromPad)
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (!down) openMenu(byPad = fromPad || code == KeyEvent.KEYCODE_BUTTON_MODE)
            return true
        }
        if (fromPad) {
            if (online?.touchOnly == true) return true
            padUsed()
            val combo = padMap.menuCombo.keys
            if (down && event.repeatCount == 0 && code in combo && held.containsAll(combo)) {
                comboSwallow += code
                openMenu(byPad = true)
                return true
            }
            if (PadMap.bindable(code)) {
                translator.key(code, down)
                pushPhysical()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    
    private fun copyGsxResources() {
        val names = assets.list("gsx") ?: return
        if ("version.txt" !in names) return
        val want = assets.open("gsx/version.txt").use { it.readBytes().decodeToString().trim() }
        val dst = File(paths.sys, "gsx")
        val cache = File(dst, "ARMSX2/cache")
        val files = assets.list("gsx/cache").orEmpty()
        files.filter { it.endsWith(".bin") && it.removeSuffix(".bin") + ".idx" in files }.forEach { bin ->
            val idx = bin.removeSuffix(".bin") + ".idx"
            if (File(cache, bin).exists() || File(cache, idx).exists()) return@forEach
            cache.mkdirs()
            for (name in listOf(bin, idx)) {
                val tmp = File(cache, "$name.part")
                assets.open("gsx/cache/$name").use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                tmp.renameTo(File(cache, name))
            }
        }
        val mark = File(dst, "version.txt")
        if (mark.exists() && mark.readText().trim() == want) return
        File(dst, "resources").deleteRecursively()
        fun copy(from: String, to: File) {
            val kids = assets.list(from).orEmpty()
            if (kids.isEmpty()) {
                to.parentFile?.mkdirs()
                assets.open(from).use { i -> to.outputStream().use { o -> i.copyTo(o) } }
            } else {
                to.mkdirs()
                kids.forEach { copy("$from/$it", File(to, it)) }
            }
        }
        copy("gsx/resources", File(dst, "resources"))
        mark.writeText(want + "\n")
    }

    private fun engineLibrary(): String {
        val game = nsun5.port.data.GamePaths(this)
        val japan = nsun5.port.data.GameDataInstaller.installedSerial(game) == nsun5.port.data.KnownVersions.JP_SERIAL
        return if (japan) EngineBridge.JP_LIBRARY else EngineBridge.libraryFor(this, game.activeMods)
    }

    
    private var iso: android.os.ParcelFileDescriptor? = null

    
    private fun engineArguments(): Array<String> {
        java.io.File(paths.sys, "gs_failed.txt").delete() // a result of the last run only
        runCatching { nsun5.port.data.DiscSaves.activate(paths) }
            .onFailure { android.util.Log.e("nsun5", "memory card: $it") }
        val driver = runCatching { GpuDrivers(this, contentResolver).selected() }.getOrNull()
        val isoArg = runCatching {
            val uri = android.net.Uri.parse(paths.isoUri.readText().trim())
            iso = contentResolver.openFileDescriptor(uri, "r")
            "/proc/self/fd/${iso!!.fd}"
        }.getOrDefault("")
        runCatching {
            assets.open("TEXTIND.BIN").use { src -> java.io.File(paths.sys, "TEXTIND.BIN").outputStream().use { src.copyTo(it) } }
        }.onFailure { android.util.Log.e("nsun5", "TEXTIND.BIN: $it") }
        return arrayOf(paths.root.path, applicationInfo.nativeLibraryDir, driver?.dir?.path ?: "", driver?.library ?: "", isoArg)
    }

    companion object {
        const val EXTRA_FRESH = "fresh_start"
        private const val REQUEST_PICK = 4101
        @Volatile private var processStarted = false
    }
}

private val DPAD_KEYS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)

private val PAD_AXES = intArrayOf(
    MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
    MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
)
