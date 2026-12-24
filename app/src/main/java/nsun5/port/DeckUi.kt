package nsun5.port

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nsun5.port.data.EngineSettings
import nsun5.port.data.FileMod
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDriver
import nsun5.port.data.GpuDrivers
import nsun5.port.data.ActivityLog
import nsun5.port.data.LogExport
import nsun5.port.data.Mods
import nsun5.port.data.SaveManager
import nsun5.port.data.Online
import nsun5.port.data.Renderer
import nsun5.port.data.TexturePack
import nsun5.port.data.TexturePacks
import nsun5.port.touch.MenuCombo
import nsun5.port.touch.PadMap
import nsun5.port.touch.PadMapStore
import nsun5.port.touch.PadSkin
import nsun5.port.touch.PadStyle
import nsun5.port.touch.TouchConfig
import nsun5.port.touch.TouchMode
import nsun5.port.touch.TouchStore

class DeckUi(private val act: MainActivity) {
    private val paths = GamePaths(act).also { it.ensure() }
    private val es = EngineSettings(paths.settings)
    private val touchStore = TouchStore(paths.root)
    private val padStore = PadMapStore(paths.root)
    private val gpuDrivers = GpuDrivers(act, act.contentResolver)
    private val texPacks = TexturePacks(act, paths, act.contentResolver)
    private val modMgr = Mods(act, paths, act.contentResolver)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var root: FrameLayout? = null
    private var contentBox: LinearLayout? = null
    private var activeTab = 0 // 0=Kontrol, 1=Grafis, 2=Online, 3=Texture
    private val tabViews = ArrayList<TextView>()

    fun isOpen(): Boolean = root != null

    fun close() {
        root?.let { v ->
            (v.parent as? android.view.ViewGroup)?.removeView(v)
        }
        root = null
        contentBox = null
        tabViews.clear()
    }

    fun open(initialTab: Int = 0) {
        if (root != null) close()
        activeTab = initialTab.coerceIn(0, 3)

        val overlay = FrameLayout(act).apply {
            setBackgroundColor(Color.argb(198, 5, 6, 10))
            isClickable = true
            isFocusable = true
        }

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.liquid(28, 0, Lq.T_SHEET)
            val pad = act.dp(16)
            setPadding(pad, act.dp(14), pad, pad)
        }

        // Header
        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(act).apply {
            text = act.t("Naruto Shippuden · Deck", "Naruto Shippuden · Deck")
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = act.font(700)
        }, LinearLayout.LayoutParams(0, -2, 1f))

        header.addView(TextView(act).apply {
            text = act.t("Main", "Play")
            setTextColor(0xFF0A0C12.toInt())
            textSize = 13f
            typeface = act.font(700)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = act.dp(16).toFloat()
                setColor(act.accent())
            }
            setPadding(act.dp(16), act.dp(7), act.dp(16), act.dp(7))
            setOnClickListener {
                close()
                act.launchNSUN5()
            }
        })

        header.addView(ImageView(act).apply {
            setImageDrawable(Ic("close"))
            setColorFilter(Color.WHITE)
            background = act.liquid(18, 2, Lq.T_ROW)
            setPadding(act.dp(8), act.dp(8), act.dp(8), act.dp(8))
            setOnClickListener {
                Sfx.back()
                close()
            }
        }, LinearLayout.LayoutParams(act.dp(34), act.dp(34)).apply { leftMargin = act.dp(8) })
        card.addView(header)

        // 4 Tabs: Kontrol, Grafis, Online, Texture
        val tabBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = act.liquid(18, 2, Lq.T_ROW)
            setPadding(act.dp(4), act.dp(4), act.dp(4), act.dp(4))
        }
        val tabLabels = listOf(
            act.t("Kontrol", "Controls"),
            act.t("Grafis", "Graphics"),
            act.t("Online", "Online"),
            act.t("Texture", "Texture")
        )
        tabViews.clear()
        tabLabels.forEachIndexed { idx, lbl ->
            val tv = TextView(act).apply {
                text = lbl
                textSize = 12.5f
                typeface = act.font(600)
                gravity = Gravity.CENTER
                setPadding(act.dp(6), act.dp(8), act.dp(6), act.dp(8))
                setOnClickListener {
                    activeTab = idx
                    updateTabBar()
                    renderTab()
                }
            }
            tabViews.add(tv)
            tabBar.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        }
        card.addView(tabBar, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = act.dp(12)
            bottomMargin = act.dp(10)
        })

        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false }
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        contentBox = box
        scroll.addView(box, FrameLayout.LayoutParams(-1, -2))
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        overlay.addView(
            card,
            FrameLayout.LayoutParams(
                -1,
                -1,
                Gravity.CENTER
            ).apply {
                val m = act.dp(16)
                setMargins(m, m, m, m)
            }
        )
        overlay.setOnClickListener { close() }
        card.setOnClickListener { /* consume */ }

        (act.window.decorView as FrameLayout).addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root = overlay

        updateTabBar()
        renderTab()
    }

    private fun updateTabBar() {
        tabViews.forEachIndexed { idx, tv ->
            val sel = idx == activeTab
            tv.setTextColor(if (sel) 0xFF0A0C12.toInt() else Color.argb(200, 255, 255, 255))
            tv.background = if (sel) {
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = act.dp(14).toFloat()
                    setColor(act.accent())
                }
            } else null
        }
    }

    private fun renderTab() {
        val box = contentBox ?: return
        box.removeAllViews()
        es.load()
        when (activeTab) {
            0 -> renderControls(box)
            1 -> renderGraphics(box)
            2 -> renderOnline(box)
            3 -> renderTextures(box)
        }
    }

    private fun saveTouch(transform: (TouchConfig) -> TouchConfig) {
        val next = transform(touchStore.load())
        touchStore.save(next)
    }

    // ─── Tab 1: Kontrol & Gamepad ────────────────────────────────────
    private fun renderControls(box: LinearLayout) {
        val tc = touchStore.load()
        val pm = padStore.load()

        box.addView(sectionHeader(act.t("Kontrol Sentuh", "Touch Controls")))

        box.addView(choiceRow(
            act.t("Mode Kontrol Sentuh", "Touch Mode"),
            listOf(act.t("Mati", "Off"), act.t("Otomatis", "Auto"), act.t("Selalu", "Always")),
            tc.mode.ordinal.coerceIn(0, 2)
        ) { idx ->
            es.set(EngineSettings.TOUCH, idx)
            saveTouch { it.copy(mode = TouchMode.entries[idx]) }
        })

        box.addView(choiceRow(
            act.t("Skin Tombol", "Button Skin"),
            listOf("PS", "Xbox", "Nintendo"),
            tc.skin.ordinal.coerceIn(0, 2)
        ) { idx ->
            saveTouch { it.copy(skin = PadSkin.entries[idx]) }
        })

        box.addView(choiceRow(
            act.t("Gaya Tombol", "Button Style"),
            listOf("Ink", "Glass"),
            if (tc.style == PadStyle.GLASS) 1 else 0
        ) { idx ->
            saveTouch { it.copy(style = if (idx == 1) PadStyle.GLASS else PadStyle.INK) }
        })

        val alpha = tc.opacity.coerceIn(10, 100)
        box.addView(sliderRow(
            act.t("Transparansi Tombol", "Button Opacity"),
            "$alpha%",
            10, 100, alpha, "%"
        ) { v ->
            es.set(EngineSettings.TOUCH_OPACITY, v)
            saveTouch { it.copy(opacity = v) }
        })

        val scalePct = (tc.scale * 100f).toInt().coerceIn(70, 160)
        box.addView(sliderRow(
            act.t("Ukuran Tombol", "Button Scale"),
            "$scalePct%",
            70, 160, scalePct, "%"
        ) { v ->
            saveTouch { it.copy(scale = v / 100f) }
        })

        box.addView(switchRow(
            act.t("Getar Tombol (Haptics)", "Button Haptics"),
            act.t("Efek getar saat tombol ditekan", "Vibrate when pressing touch buttons"),
            tc.haptics
        ) { on ->
            saveTouch { it.copy(haptics = on) }
        })

        box.addView(switchRow(
            act.t("Analog Mengambang", "Floating Stick"),
            act.t("Stick muncul di titik jari menyentuh", "Stick starts where thumb lands"),
            tc.sticksFloat
        ) { on ->
            saveTouch { it.copy(sticksFloat = on) }
        })

        box.addView(switchRow(
            act.t("Tampilkan Nama Aksi", "Show Action Names"),
            act.t("Label Attack/Jump/Jutsu di bawah tombol", "Show Attack/Jump/Jutsu labels"),
            tc.showNames
        ) { on ->
            saveTouch { it.copy(showNames = on) }
        })

        box.addView(sectionHeader(act.t("Bantuan & Orientasi", "Gameplay & Orientation")))

        box.addView(switchRow(
            act.t("Satu Sentuh Jutsu / Ougi", "One-Tap Jutsu / Ougi"),
            act.t("Tekan 1 tombol untuk jurus spesial", "Single tap triggers Jutsu or Ougi"),
            es.get(EngineSettings.SPECIAL_ONE, 1) == 1
        ) { on ->
            es.set(EngineSettings.SPECIAL_ONE, if (on) 1 else 0)
        })

        box.addView(switchRow(
            act.t("Clash Tombol Kotak", "Square Button Clash"),
            act.t("Tap Kotak dihitung arah saat adu jurus", "Square taps count as direction in clashes"),
            es.get(EngineSettings.CLASH_SQUARE, 1) == 1
        ) { on ->
            es.set(EngineSettings.CLASH_SQUARE, if (on) 1 else 0)
        })

        box.addView(switchRow(
            act.t("Lewati Logo Awal", "Skip Opening Logos"),
            act.t("Langsung ke menu utama saat start", "Jump straight to menu on launch"),
            es.get(EngineSettings.SKIP_INTRO, 1) == 1
        ) { on ->
            es.set(EngineSettings.SKIP_INTRO, if (on) 1 else 0)
        })

        box.addView(choiceRow(
            act.t("Orientasi Layar Game", "Game Orientation"),
            listOf(act.t("Lanskap", "Landscape"), act.t("Potret", "Portrait"), act.t("Otomatis", "Auto")),
            es.get(EngineSettings.ORIENTATION, 0).coerceIn(0, 2)
        ) { idx ->
            es.set(EngineSettings.ORIENTATION, idx)
        })

        box.addView(sectionHeader("Gamepad"))

        val combos = MenuCombo.entries
        val comboIdx = combos.indexOf(pm.menuCombo).let { if (it >= 0) it else 0 }
        box.addView(choiceRow(
            act.t("Kombinasi Buka Menu", "Menu Shortcut Combo"),
            combos.map { it.name.replace('_', '+') },
            comboIdx
        ) { idx ->
            padStore.save(pm.copy(menuCombo = combos[idx]))
        })

        box.addView(actionRow(
            act.t("Reset Mapping Gamepad", "Reset Gamepad Mapping"),
            if (pm.custom) act.t("Saat ini memakai mapping kustom", "Currently using custom bindings")
            else act.t("Mapping standar PS2 aktif", "Default PS2 bindings active"),
            act.t("Reset", "Reset")
        ) {
            padStore.save(PadMap(menuCombo = pm.menuCombo))
            Toast.makeText(act, act.t("Mapping gamepad di-reset", "Gamepad mapping reset"), Toast.LENGTH_SHORT).show()
            renderTab()
        })
    }

    // ─── Tab 2: Grafis, Driver GPU & Audio ───────────────────────────
    private fun renderGraphics(box: LinearLayout) {
        box.addView(sectionHeader(act.t("Grafis", "Graphics")))

        val curRes = es.get(
            EngineSettings.RES_PCT,
            (es.get(EngineSettings.SCALE4, 4) * 25).coerceIn(20, 200)
        ).coerceIn(20, 200)
        val dm = act.resources.displayMetrics
        val baseW = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1280)
        val baseH = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
        fun resLabel(p: Int): String {
            val w = ((baseW * p / 100.0).toInt().coerceIn(160, 4096) / 2) * 2
            val h = ((baseH * p / 100.0).toInt().coerceIn(90, 4096) / 2) * 2
            val tex = if (p >= 100) "HD" else "Smooth"
            return "$p% · ${w}×${h} · $tex"
        }

        // 1. Resolusi (20% - 200%, auto HD texture >= 100%, smooth < 100%)
        box.addView(sliderRow(
            act.t("Resolusi", "Resolution"),
            resLabel(curRes),
            20,
            200,
            curRes,
            "%"
        ) { raw ->
            val p = (((raw + 2) / 5) * 5).coerceIn(20, 200)
            es.set(EngineSettings.RES_PCT, p)
            es.set(EngineSettings.SCALE4, (p / 25).coerceIn(1, 8))
            es.set(EngineSettings.SCALE, maxOf(1, (p + 50) / 100))
            es.set(EngineSettings.FILTER, if (p >= 100) 1 else 0)
        })

        // 2. Rasio Aspek (Full, 4:3, 16:9, Wide)
        val aspectVals = listOf(0, 1333, 1778, 2389)
        val aspIdx = aspectVals.indexOfFirst { it == es.get(EngineSettings.ASPECT, 0) }.let { if (it >= 0) it else 0 }
        box.addView(choiceRow(
            act.t("Rasio Aspek", "Aspect Ratio"),
            listOf("Full", "4:3", "16:9", "Wide"),
            aspIdx
        ) { idx ->
            es.set(EngineSettings.ASPECT, aspectVals[idx])
        })

        // 3. Frame (30, 60, 90, 120)
        val fpsVals = listOf(30, 60, 90, 120)
        val fpsIdx = fpsVals.indexOfFirst { it == es.get(EngineSettings.FPS_MODE, 60) }.let { if (it >= 0) it else 1 }
        box.addView(choiceRow(
            act.t("Frame", "Frame Rate"),
            listOf("30", "60", "90", "120"),
            fpsIdx
        ) { idx ->
            es.set(EngineSettings.FPS_MODE, fpsVals[idx])
        })

        // 4. Partikel Efek (Full, Off)
        val fxOff = es.get(EngineSettings.FX_OFF, 0)
        val fxIsOff = (fxOff and (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW)) != 0
        box.addView(choiceRow(
            act.t("Partikel Efek", "Effects"),
            listOf("Full", "Off"),
            if (fxIsOff) 1 else 0
        ) { idx ->
            es.set(EngineSettings.FX_OFF, if (idx == 0) 0 else (EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW))
        })

        // 5. VSync (On, Off)
        val vsyncOn = es.get(EngineSettings.VSYNC, 0) == 1
        box.addView(choiceRow(
            "VSync",
            listOf("On", "Off"),
            if (vsyncOn) 0 else 1
        ) { idx ->
            es.set(EngineSettings.VSYNC, if (idx == 0) 1 else 0)
        })

        // 6. Perf Overlay (Off, FPS, Full)
        val meterVal = es.get(EngineSettings.METER, 0)
        val meterIdx = when {
            meterVal <= 0 -> 0
            meterVal == 1 -> 1
            else -> 2
        }
        val meterTargets = listOf(0, 1, 3)
        box.addView(choiceRow(
            "Perf Overlay",
            listOf("Off", "FPS", "Full"),
            meterIdx
        ) { idx ->
            es.set(EngineSettings.METER, meterTargets[idx])
        })

        // 7. Renderer (Auto, Vulkan, GLES)
        box.addView(choiceRow(
            act.t("Renderer  Restart", "Renderer  Restart"),
            listOf("Auto", "Vulkan", "GLES"),
            es.get(EngineSettings.RENDERER, 0).coerceIn(0, 2)
        ) { idx ->
            es.set(EngineSettings.RENDERER, idx)
            runCatching { Renderer.apply(es, paths) }
        })

        // GPU Drivers (Turnip / custom Adreno drivers)
        box.addView(sectionHeader(act.t("Driver GPU Kustom", "Custom GPU Drivers")))

        val selectedDrv = runCatching { gpuDrivers.selected() }.getOrNull()
        box.addView(actionRow(
            act.t("Import Driver GPU (.zip)", "Import GPU Driver (.zip)"),
            selectedDrv?.let { "${it.name} (${it.version})" } ?: act.t("Saat ini: Driver Bawaan HP", "Active: System Default Driver"),
            act.t("Import", "Import")
        ) {
            close()
            act.pickGpuDriver()
        })

        val drivers: List<GpuDriver> = runCatching { gpuDrivers.list() }.getOrDefault(emptyList())
        if (drivers.isNotEmpty()) {
            box.addView(actionRow(
                act.t("Driver Bawaan HP", "System Default Driver"),
                act.t("Gunakan driver bawaan sistem Android", "Use built-in system GPU driver"),
                if (selectedDrv == null) act.t("Aktif", "Active") else act.t("Pakai", "Use")
            ) {
                gpuDrivers.select(null)
                renderTab()
            })
            drivers.forEach { d ->
                box.addView(driverRow(d, selectedDrv?.id == d.id))
            }
        }

        // Audio & Extra
        box.addView(sectionHeader(act.t("Audio & Ekstra", "Audio & Extras")))

        val musicVol = es.get(EngineSettings.MUSIC, 100).coerceIn(0, 200)
        box.addView(sliderRow(
            act.t("Volume Musik Game", "Game Music Volume"),
            "$musicVol%",
            0, 200, musicVol, "%"
        ) { v ->
            es.set(EngineSettings.MUSIC, v)
        })

        val sfxVol = es.get(EngineSettings.EFFECTS, 100).coerceIn(0, 200)
        box.addView(sliderRow(
            act.t("Volume Efek & Suara", "SFX & Voice Volume"),
            "$sfxVol%",
            0, 200, sfxVol, "%"
        ) { v ->
            es.set(EngineSettings.EFFECTS, v)
        })

        box.addView(sectionHeader(act.t("Save Data & Debug", "Save Data & Debug")))

        box.addView(actionRow(
            act.t("Pasang Save 100%", "Install 100% Save"),
            act.t("Backup save lama otomatis lalu pasang save 100%", "Backs up current save then installs 100% save"),
            act.t("Pasang", "Install")
        ) {
            AlertDialog.Builder(act)
                .setTitle(act.t("Pasang Save 100%?", "Install 100% Save?"))
                .setMessage(
                    act.t(
                        "Save kamu yang sekarang akan dibackup otomatis, lalu diganti dengan save 100% NSUN5.",
                        "Your current save will be backed up automatically and replaced with the 100% NSUN5 save."
                    )
                )
                .setPositiveButton(act.t("Pasang", "Install")) { _, _ ->
                    scope.launch {
                        try {
                            val n = withContext(Dispatchers.IO) {
                                val sm = SaveManager(act, paths)
                                sm.backup()
                                sm.install100PercentSave()
                            }
                            ActivityLog.info("save", "Installed 100% save ($n entries)")
                            Toast.makeText(
                                act,
                                act.t("Save 100% berhasil dipasang!", "100% save installed!"),
                                Toast.LENGTH_SHORT
                            ).show()
                        } catch (e: Throwable) {
                            ActivityLog.fail("save", "Failed to install 100% save", e)
                            Toast.makeText(
                                act,
                                act.t("Gagal memasang save: ${e.message}", "Failed to install save: ${e.message}"),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
                .setNegativeButton(act.t("Batal", "Cancel"), null)
                .show()
        })

        box.addView(actionRow(
            act.t("Export Logs (nsun5.log)", "Export Logs (nsun5.log)"),
            act.t("Simpan log aplikasi & logcat ke folder Download/nsun5.log", "Save app & logcat logs to Download/nsun5.log"),
            act.t("Export", "Export")
        ) {
            scope.launch {
                try {
                    ActivityLog.info("log", "Exporting logs to Download/nsun5.log")
                    val (_, fname, _) = withContext(Dispatchers.IO) {
                        LogExport(act, paths).saveToDownloads()
                    }
                    Toast.makeText(
                        act,
                        act.t("Log disimpan ke Download/$fname", "Log saved to Download/$fname"),
                        Toast.LENGTH_LONG
                    ).show()
                } catch (e: Throwable) {
                    Toast.makeText(
                        act,
                        act.t("Gagal export log: ${e.message}", "Log export failed: ${e.message}"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        })
    }

    // ─── Tab 3: Online ───────────────────────────────────────────────
    private fun renderOnline(box: LinearLayout) {
        val onlineMods = runCatching { Online.modsOn(paths) }.getOrDefault(false)
        box.addView(infoCard(
            act.t("Status Online NSUN5", "NSUN5 Online Status"),
            if (onlineMods) {
                act.t(
                    "Mod aktif terdeteksi. Mode online hanya berjalan pada ISO base tanpa mod.",
                    "Active mods detected. Online mode requires the clean base ISO without mods."
                )
            } else {
                act.t(
                    "Mode online tersedia di menu utama game (\"Naruto Online\"). Pastikan jaringan Wi-Fi stabil.",
                    "Online mode is available in the game's Mode Select (\"Naruto Online\"). Use a stable Wi-Fi connection."
                )
            }
        ))

        val curName = act.pref.getString("online_name", "Ninja")?.takeIf { it.isNotBlank() } ?: "Ninja"
        box.addView(actionRow(
            act.t("Nama Pemain", "Player Name"),
            curName,
            act.t("Ubah", "Edit")
        ) {
            val et = EditText(act).apply { setText(curName) }
            AlertDialog.Builder(act)
                .setTitle(act.t("Nama Pemain Online", "Online Player Name"))
                .setView(et)
                .setPositiveButton(act.t("Simpan", "Save")) { _, _ ->
                    val cleaned = Online.cleanName(et.text.toString()).ifEmpty { "Ninja" }
                    act.pref.edit().putString("online_name", cleaned).apply()
                    renderTab()
                }
                .setNegativeButton(act.t("Batal", "Cancel"), null)
                .show()
        })

        val curServer = act.pref.getString("online_server", Online.DEFAULT_SERVER) ?: Online.DEFAULT_SERVER
        box.addView(actionRow(
            act.t("Server Relay Online", "Online Relay Server"),
            curServer,
            act.t("Ubah", "Edit")
        ) {
            val et = EditText(act).apply { setText(curServer) }
            AlertDialog.Builder(act)
                .setTitle(act.t("URL Server Online", "Online Server URL"))
                .setView(et)
                .setPositiveButton(act.t("Simpan", "Save")) { _, _ ->
                    val cleaned = Online.cleanServer(et.text.toString()).ifEmpty { Online.DEFAULT_SERVER }
                    act.pref.edit().putString("online_server", cleaned).apply()
                    renderTab()
                }
                .setNeutralButton(act.t("Default", "Default")) { _, _ ->
                    act.pref.edit().putString("online_server", Online.DEFAULT_SERVER).apply()
                    renderTab()
                }
                .setNegativeButton(act.t("Batal", "Cancel"), null)
                .show()
        })

        box.addView(actionRow(
            act.t("Tes Koneksi & Ping Server", "Test Server Ping"),
            act.t("Cek latensi ke server relay online", "Check latency to online relay server"),
            act.t("Tes", "Ping")
        ) {
            Toast.makeText(act, act.t("Mengecek ping...", "Checking ping..."), Toast.LENGTH_SHORT).show()
            scope.launch {
                val res = runCatching { Online.hello(curServer) }.getOrNull()
                val msg = if (res != null && res.ok) {
                    "OK · ${res.ms} ms (${res.colo.ifEmpty { res.country }})"
                } else {
                    act.t("Server tidak merespons", "Server did not respond")
                }
                Toast.makeText(act, msg, Toast.LENGTH_LONG).show()
            }
        })

        box.addView(infoCard(
            act.t("Main Lokal (LAN)", "Local Play (LAN)"),
            act.t(
                "Hubungkan dua HP ke Wi-Fi yang sama untuk bertanding tanpa internet.",
                "Connect two phones to the same Wi-Fi network for local matches without internet."
            )
        ))

        box.addView(actionRow(
            act.t("Folder Data NSUN5", "NSUN5 Data Folder"),
            paths.root.absolutePath,
            act.t("Info", "Info")
        ) {
            AlertDialog.Builder(act)
                .setTitle("NSUN5 Data Path")
                .setMessage(paths.root.absolutePath)
                .setPositiveButton("OK", null)
                .show()
        })
    }

    // ─── Tab 4: Texture & Mods ───────────────────────────────────────
    private fun renderTextures(box: LinearLayout) {
        box.addView(switchRow(
            act.t("Aktifkan Texture Pack", "Enable Texture Packs"),
            act.t("Muat tekstur HD / custom", "Load HD / custom texture packs"),
            es.get(EngineSettings.TEXTURE_PACK, 1) == 1
        ) { on ->
            es.set(EngineSettings.TEXTURE_PACK, if (on) 1 else 0)
        })

        box.addView(switchRow(
            act.t("Kompresi ASTC (Hemat RAM)", "ASTC Compression (Low RAM)"),
            act.t("Menghemat memori GPU di HP low-end", "Saves GPU memory on low-end phones"),
            es.get(EngineSettings.ASTC, 0) == 1
        ) { on ->
            es.set(EngineSettings.ASTC, if (on) 1 else 0)
        })

        box.addView(actionRow(
            act.t("Import Texture Pack (.zip)", "Import Texture Pack (.zip)"),
            act.t("Format texture pack PCSX2", "PCSX2 texture pack format"),
            act.t("Import", "Import")
        ) {
            close()
            act.pickTexturePack()
        })

        box.addView(actionRow(
            act.t("Import Mod ISO (.iso)", "Import Mod ISO (.iso)"),
            act.t("Sistem mod disc (modlib)", "Disc mod system (modlib)"),
            act.t("Import", "Import")
        ) {
            close()
            act.pickModIso()
        })

        val packs: List<TexturePack> = runCatching { texPacks.list() }.getOrDefault(emptyList())
        if (packs.isNotEmpty()) {
            box.addView(sectionHeader(act.t("Texture Pack Terpasang", "Installed Texture Packs")))
            packs.forEach { pack -> box.addView(packRow(pack)) }
        } else {
            box.addView(infoCard(
                act.t("Belum Ada Texture Pack", "No Texture Packs"),
                act.t("Ketuk Import di atas untuk menambahkan texture pack .zip.", "Tap Import above to add a .zip texture pack.")
            ))
        }

        val mods: List<FileMod> = runCatching { modMgr.listMods() }.getOrDefault(emptyList())
        if (mods.isNotEmpty()) {
            box.addView(sectionHeader(act.t("Mod Terpasang", "Installed Mods")))
            mods.forEach { mod -> box.addView(modRow(mod)) }
        }
    }

    private fun driverRow(d: GpuDriver, active: Boolean): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        info.addView(TextView(act).apply {
            text = d.name
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        })
        info.addView(TextView(act).apply {
            text = d.version
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 11.5f
        })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(act).apply {
            text = if (active) act.t("Aktif", "Active") else act.t("Pakai", "Use")
            setTextColor(if (active) 0xFF0A0C12.toInt() else Color.WHITE)
            textSize = 12f
            typeface = act.font(700)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = act.dp(14).toFloat()
                setColor(if (active) act.accent() else Color.argb(28, 255, 255, 255))
            }
            setPadding(act.dp(12), act.dp(6), act.dp(12), act.dp(6))
            setOnClickListener {
                gpuDrivers.select(d.id)
                renderTab()
            }
        })
        row.addView(ImageView(act).apply {
            setImageDrawable(Ic("close"))
            setColorFilter(Color.argb(210, 255, 110, 110))
            setPadding(act.dp(8), act.dp(8), act.dp(4), act.dp(8))
            setOnClickListener {
                gpuDrivers.delete(d)
                renderTab()
            }
        }, LinearLayout.LayoutParams(act.dp(32), act.dp(32)).apply { leftMargin = act.dp(4) })
        return FrameLayout(act).apply {
            addView(row, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    private fun packRow(pack: TexturePack): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        info.addView(TextView(act).apply {
            text = pack.name
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        })
        info.addView(TextView(act).apply {
            text = "${pack.textures} files"
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 11.5f
        })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = LiquidSwitch(act, pack.enabled, act.accent())
        sw.isClickable = true
        sw.setOnClickListener {
            val next = !sw.isOn()
            sw.set(next, true)
            scope.launch {
                withContext(Dispatchers.IO) { texPacks.setEnabled(pack, next) }
                renderTab()
            }
        }
        row.addView(sw, LinearLayout.LayoutParams(act.dp(58), act.dp(34)))
        row.addView(ImageView(act).apply {
            setImageDrawable(Ic("close"))
            setColorFilter(Color.argb(210, 255, 110, 110))
            setPadding(act.dp(8), act.dp(8), act.dp(4), act.dp(8))
            setOnClickListener {
                scope.launch {
                    withContext(Dispatchers.IO) { texPacks.delete(pack) }
                    renderTab()
                }
            }
        }, LinearLayout.LayoutParams(act.dp(32), act.dp(32)))
        return FrameLayout(act).apply {
            addView(row, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    private fun modRow(mod: FileMod): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        info.addView(TextView(act).apply {
            text = mod.name
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        })
        info.addView(TextView(act).apply {
            text = "${mod.files} files"
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 11.5f
        })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = LiquidSwitch(act, mod.enabled, act.accent())
        sw.isClickable = true
        sw.setOnClickListener {
            val next = !sw.isOn()
            sw.set(next, true)
            scope.launch {
                withContext(Dispatchers.IO) { modMgr.setEnabled(mod, next) }
                renderTab()
            }
        }
        row.addView(sw, LinearLayout.LayoutParams(act.dp(58), act.dp(34)))
        row.addView(ImageView(act).apply {
            setImageDrawable(Ic("close"))
            setColorFilter(Color.argb(210, 255, 110, 110))
            setPadding(act.dp(8), act.dp(8), act.dp(4), act.dp(8))
            setOnClickListener {
                scope.launch {
                    withContext(Dispatchers.IO) { modMgr.delete(mod) }
                    renderTab()
                }
            }
        }, LinearLayout.LayoutParams(act.dp(32), act.dp(32)))
        return FrameLayout(act).apply {
            addView(row, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    // ─── Reusable Liquid Glass Row Builders ──────────────────────────
    private fun sectionHeader(title: String): TextView = TextView(act).apply {
        text = title
        setTextColor(act.accent())
        textSize = 11.5f
        typeface = act.font(700)
        setPadding(act.dp(4), act.dp(10), act.dp(4), act.dp(6))
    }

    private fun infoCard(title: String, body: String): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        card.addView(TextView(act).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        })
        card.addView(TextView(act).apply {
            text = body
            setTextColor(Color.argb(180, 255, 255, 255))
            textSize = 12f
            setPadding(0, act.dp(4), 0, 0)
        })
        return FrameLayout(act).apply {
            addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    private fun actionRow(title: String, sub: String, btnText: String, onClick: () -> Unit): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(act).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        })
        col.addView(TextView(act).apply {
            text = sub
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 11.5f
            maxLines = 2
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(act).apply {
            text = btnText
            setTextColor(0xFF0A0C12.toInt())
            textSize = 12f
            typeface = act.font(700)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = act.dp(14).toFloat()
                setColor(act.accent())
            }
            setPadding(act.dp(12), act.dp(7), act.dp(12), act.dp(7))
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = act.dp(10) })
        return FrameLayout(act).apply {
            addView(row, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    private fun switchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(act).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        })
        col.addView(TextView(act).apply {
            text = sub
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 11.5f
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = LiquidSwitch(act, checked, act.accent())
        row.isClickable = true
        row.setOnClickListener {
            val next = !sw.isOn()
            sw.set(next, true)
            onChange(next)
        }
        row.addView(sw, LinearLayout.LayoutParams(act.dp(58), act.dp(34)).apply { leftMargin = act.dp(10) })
        return FrameLayout(act).apply {
            addView(row, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    private fun choiceRow(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        card.addView(TextView(act).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
            setPadding(0, 0, 0, act.dp(8))
        })
        val bar = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val pills = ArrayList<TextView>()
        options.forEachIndexed { idx, label ->
            val tv = TextView(act).apply {
                text = label
                textSize = 11.5f
                typeface = act.font(600)
                gravity = Gravity.CENTER
                setPadding(act.dp(4), act.dp(7), act.dp(4), act.dp(7))
                setOnClickListener {
                    pills.forEachIndexed { j, pv ->
                        val s = j == idx
                        pv.setTextColor(if (s) 0xFF0A0C12.toInt() else Color.argb(205, 255, 255, 255))
                        pv.background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = act.dp(12).toFloat()
                            setColor(if (s) act.accent() else Color.argb(24, 255, 255, 255))
                        }
                    }
                    onPick(idx)
                }
            }
            val s = idx == selected
            tv.setTextColor(if (s) 0xFF0A0C12.toInt() else Color.argb(205, 255, 255, 255))
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = act.dp(12).toFloat()
                setColor(if (s) act.accent() else Color.argb(24, 255, 255, 255))
            }
            pills.add(tv)
            bar.addView(tv, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (idx > 0) leftMargin = act.dp(5)
            })
        }
        card.addView(bar)
        return FrameLayout(act).apply {
            addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }

    private fun sliderRow(
        title: String,
        valueText: String,
        min: Int,
        max: Int,
        current: Int,
        suffix: String,
        onChange: (Int) -> Unit
    ): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.liquid(16, 2, Lq.T_ROW)
            val p = act.dp(12)
            setPadding(p, p, p, p)
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(act).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = act.font(600)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val valTv = TextView(act).apply {
            text = valueText
            setTextColor(act.accent())
            textSize = 12.5f
            typeface = act.font(700)
        }
        top.addView(valTv)
        card.addView(top)

        val seek = SeekBar(act).apply {
            this.max = max - min
            progress = (current - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    valTv.text = "$v$suffix"
                    if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        card.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(4) })
        return FrameLayout(act).apply {
            addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(8) })
        }
    }
}
