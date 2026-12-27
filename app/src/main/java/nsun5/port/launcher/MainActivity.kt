package nsun5.port.launcher

import android.app.Activity
import android.app.AlertDialog
import nsun5.port.R
import nsun5.port.data.GamePaths
import nsun5.port.data.IsoImage
import nsun5.port.data.LogExport
import nsun5.port.data.Mods
import nsun5.port.data.TexturePacks
import java.io.FileInputStream
import kotlinx.coroutines.runBlocking
import nsun5.port.data.SaveManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import nsun5.port.launcher.data.PreferencesStore
import nsun5.port.launcher.localization.AppLanguage
import nsun5.port.launcher.localization.strings
import nsun5.port.launcher.music.MusicService
import nsun5.port.launcher.ui.components.DynamicIslandView
import nsun5.port.launcher.ui.components.LauncherBackgroundView
import nsun5.port.launcher.ui.components.NoticeBannerView
import nsun5.port.launcher.ui.components.SocialGlyph
import nsun5.port.launcher.ui.screens.HomeMenuItem
import nsun5.port.launcher.ui.screens.HomeScreenView
import nsun5.port.launcher.ui.screens.ManagerScreenView
import nsun5.port.launcher.ui.screens.MusicScreenView
import nsun5.port.launcher.ui.screens.SettingsScreenView
import nsun5.port.launcher.ui.screens.SettingsTab
import nsun5.port.launcher.ui.theme.AppTheme
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF

enum class LauncherDestination {
    HOME,
    MANAGER,
    SETTINGS,
    MUSIC,
}

class MainActivity : Activity() {
    private lateinit var preferencesStore: PreferencesStore
    private lateinit var backgroundView: LauncherBackgroundView
    private lateinit var homeView: HomeScreenView
    private lateinit var managerView: ManagerScreenView
    private lateinit var settingsView: SettingsScreenView
    private lateinit var musicView: MusicScreenView
    private lateinit var islandBackdrop: View
    private lateinit var dynamicIsland: DynamicIslandView
    private lateinit var noticeBanner: NoticeBannerView

    private lateinit var engineRows: EngineRows
    private var ambientPlayer: MediaPlayer? = null
    private var ambientMuted: Boolean = false

    private var currentLanguage: AppLanguage = AppLanguage.INDONESIAN
    private var currentTheme: AppTheme = AppTheme.BLUE
    private var destination: LauncherDestination = LauncherDestination.HOME
    private var focusedHomeItem: HomeMenuItem = HomeMenuItem.PLAY
    private var activeSettingsTab: SettingsTab = SettingsTab.DISPLAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableHighRefreshRate()

        preferencesStore = PreferencesStore(applicationContext)
        currentLanguage = preferencesStore.loadLanguage()
        currentTheme = preferencesStore.loadTheme()
        ambientMuted = preferencesStore.loadAmbientMuted()
        Colors.applyTheme(currentTheme)

        val root = FrameLayout(this)

        backgroundView = LauncherBackgroundView(this)
        root.addView(backgroundView, fullMatch())

        homeView = HomeScreenView(
            context = this,
            onFocusItem = { item ->
                focusedHomeItem = item
                homeView.bind(currentLanguage.strings(), focusedHomeItem, animate = true)
            },
            onActivateItem = { item -> activateHomeItem(item) },
            onSocialClick = { glyph -> handleSocialClick(glyph) },
        )

        engineRows = EngineRows(this) { noticeBanner.show(it) }
        managerView = ManagerScreenView(
            context = this,
            onBack = { navigateTo(LauncherDestination.HOME) },
            onRefresh = {
                managerView.refresh()
                noticeBanner.show("Daftar dimuat ulang")
            },
            onSearch = {
                search("Cari mod / texture", managerActions().map { it.first }) { managerView.focus(it) }
            },
            actions = { managerActions() },
        )

        settingsView = SettingsScreenView(
            context = this,
            onSelectTab = { tab ->
                activeSettingsTab = tab
                bindSettings()
            },
            onResetDefaults = { confirmReset() },
            onSearch = { searchSettings() },
            onBack = { navigateTo(LauncherDestination.HOME) },
            rowsFor = { settingRows(it) },
        )

        musicView = MusicScreenView(
            context = this,
            onBack = { navigateTo(LauncherDestination.HOME) },
            onMusicStateChanged = {
                syncAmbientWithMusic()
                dynamicIsland.syncState()
            },
        )

        root.addView(homeView, fullMatch())
        root.addView(managerView, fullMatch())
        root.addView(settingsView, fullMatch())
        root.addView(musicView, fullMatch())

        // Full-screen translucent scrim behind the Dynamic Island so tapping ANYWHERE outside collapses it
        islandBackdrop = View(this).apply {
            setBackgroundColor(Color.argb(64, 0, 0, 0))
            alpha = 0f
            visibility = View.GONE
            isClickable = true
            isFocusable = false
            setOnClickListener {
                dynamicIsland.collapse()
            }
        }
        root.addView(islandBackdrop, fullMatch())

        // In-app Dynamic Island (zero overlay permission needed!)
        dynamicIsland = DynamicIslandView(
            context = this,
            backdrop = islandBackdrop,
            onOpenMusic = { navigateTo(LauncherDestination.MUSIC) },
            onMusicAction = {
                syncAmbientWithMusic()
                dynamicIsland.syncState()
            },
        )
        root.addView(
            dynamicIsland,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                topMargin = dp(10)
            },
        )

        MusicService.onIslandUpdate = Runnable {
            dynamicIsland.syncState()
            syncAmbientWithMusic()
        }

        noticeBanner = NoticeBannerView(this)
        root.addView(
            noticeBanner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                bottomMargin = dp(58)
            },
        )

        setContentView(root)
        hideSystemBars()

        bindAll(animate = false)
        navigateTo(LauncherDestination.HOME, animate = false)
        dynamicIsland.syncState()
        initAmbientPlayer()
    }

    private fun enableHighRefreshRate() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val modes = display?.supportedModes ?: return
                val current = display?.mode
                val best = modes
                    .filter { current == null || (it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight) }
                    .maxByOrNull { it.refreshRate }
                    ?: modes.maxByOrNull { it.refreshRate }
                if (best != null) {
                    val attrs = window.attributes
                    attrs.preferredDisplayModeId = best.modeId
                    attrs.preferredRefreshRate = best.refreshRate
                    window.attributes = attrs
                }
            }
        } catch (_: Exception) {
            // Gracefully ignore on devices that don't expose display modes
        }
    }

    override fun onResume() {
        super.onResume()
        backgroundView.startMotion()
        dynamicIsland.syncState()
        syncAmbientWithMusic()
    }

    override fun onPause() {
        backgroundView.stopMotion()
        pauseAmbientPlayback()
        super.onPause()
    }

    override fun onDestroy() {
        releaseAmbientPlayer()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (dynamicIsland.isExpanded()) {
            dynamicIsland.collapse()
            return
        }
        if (destination != LauncherDestination.HOME) {
            navigateTo(LauncherDestination.HOME)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (handleKeyDown(event.keyCode)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleKeyDown(keyCode: Int): Boolean {
        return when (destination) {
            LauncherDestination.HOME -> {
                val items = HomeMenuItem.entries
                val idx = items.indexOf(focusedHomeItem)
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        focusedHomeItem = items[(idx - 1 + items.size) % items.size]
                        homeView.bind(currentLanguage.strings(), focusedHomeItem, animate = true)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        focusedHomeItem = items[(idx + 1) % items.size]
                        homeView.bind(currentLanguage.strings(), focusedHomeItem, animate = true)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_BUTTON_A -> {
                        activateHomeItem(focusedHomeItem)
                        true
                    }
                    else -> false
                }
            }

            LauncherDestination.MANAGER,
            LauncherDestination.MUSIC -> {
                when (keyCode) {
                    KeyEvent.KEYCODE_BUTTON_B,
                    KeyEvent.KEYCODE_ESCAPE -> {
                        navigateTo(LauncherDestination.HOME)
                        true
                    }
                    else -> false
                }
            }

            LauncherDestination.SETTINGS -> {
                val tabs = SettingsTab.entries
                val idx = tabs.indexOf(activeSettingsTab)
                when (keyCode) {
                    KeyEvent.KEYCODE_BUTTON_L1 -> {
                        activeSettingsTab = tabs[(idx - 1 + tabs.size) % tabs.size]
                        bindSettings()
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_R1 -> {
                        activeSettingsTab = tabs[(idx + 1) % tabs.size]
                        bindSettings()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        settingsView.moveFocus(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        settingsView.moveFocus(1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        settingsView.stepFocused(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_BUTTON_A -> {
                        settingsView.stepFocused(1)
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_B,
                    KeyEvent.KEYCODE_ESCAPE -> {
                        navigateTo(LauncherDestination.HOME)
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun handleSocialClick(glyph: SocialGlyph) {
        when (glyph) {
            SocialGlyph.MUSIC -> navigateTo(LauncherDestination.MUSIC)
            SocialGlyph.YOUTUBE -> openExternalUrl(YOUTUBE_URL)
            SocialGlyph.TELEGRAM -> openExternalUrl(TELEGRAM_URL)
            SocialGlyph.GITHUB -> openExternalUrl(GITHUB_URL)
            SocialGlyph.COFFEE -> noticeBanner.show(currentLanguage.strings().noticeUiOnlyFeature)
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: Exception) {
            noticeBanner.show(currentLanguage.strings().noticeLinkUnavailable)
        }
    }

    private fun initAmbientPlayer() {
        releaseAmbientPlayer()
        try {
            ambientPlayer = MediaPlayer.create(this, R.raw.ambient_calm)?.apply {
                isLooping = true
                setVolume(AMBIENT_VOLUME, AMBIENT_VOLUME)
            }
            syncAmbientWithMusic()
        } catch (_: Exception) {
            ambientPlayer = null
        }
    }

    private fun syncAmbientWithMusic() {
        val musicActive = MusicService.isPlaying || MusicService.isLoading
        if (ambientMuted || musicActive) {
            pauseAmbientPlayback()
        } else {
            if (ambientPlayer == null) {
                initAmbientPlayer()
            } else {
                startAmbientPlayback()
            }
        }
    }

    private fun startAmbientPlayback() {
        try {
            ambientPlayer?.let { player ->
                if (!player.isPlaying) {
                    player.start()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun pauseAmbientPlayback() {
        try {
            ambientPlayer?.let { player ->
                if (player.isPlaying) {
                    player.pause()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseAmbientPlayer() {
        try {
            ambientPlayer?.release()
        } catch (_: Exception) {
        }
        ambientPlayer = null
    }

    private fun toggleAmbientSound() {
        ambientMuted = !ambientMuted
        preferencesStore.saveAmbientMuted(ambientMuted)
        bindSettings()
        syncAmbientWithMusic()
        noticeBanner.show(
            if (ambientMuted) currentLanguage.strings().noticeAmbientOff
            else currentLanguage.strings().noticeAmbientOn,
        )
    }

    private fun resetSettingsToDefault() {
        currentLanguage = AppLanguage.INDONESIAN
        currentTheme = AppTheme.BLUE
        ambientMuted = false
        preferencesStore.saveLanguage(currentLanguage)
        preferencesStore.saveTheme(currentTheme)
        preferencesStore.saveAmbientMuted(false)
        Colors.applyTheme(currentTheme)
        backgroundView.refreshTheme()
        homeView.refreshTheme()
        musicView.refreshTheme()
        dynamicIsland.refreshTheme()
        noticeBanner.refreshTheme()
        applyLauncherIcon(currentTheme)
        bindAll(animate = false)
        syncAmbientWithMusic()
        noticeBanner.show(currentLanguage.strings().noticeSettingsReset)
    }

    private fun activateHomeItem(item: HomeMenuItem) {
        when (item) {
            HomeMenuItem.PLAY -> openGame()
            HomeMenuItem.MANAGER -> navigateTo(LauncherDestination.MANAGER)
            HomeMenuItem.SETTINGS -> navigateTo(LauncherDestination.SETTINGS)
        }
    }

    // The installer screen of the engine: asks for the ISO the first time, afterwards starts the game directly.
    private fun openGame() {
        startActivity(Intent(this, nsun5.port.MainActivity::class.java))
    }

    private fun managerActions(): List<Pair<String, () -> Unit>> = packRows()

    // The rows of a settings tab. "Sistem" also has the app's own choices, the saves and the log.
    private fun settingRows(tab: SettingsTab): List<SettingRow> {
        if (tab != SettingsTab.ADVANCED) return engineRows.rows(tab)
        val strings = currentLanguage.strings()
        val app = listOf(
            SettingRow(strings.settingLanguage, { currentLanguage.displayName }, { by ->
                switchLanguage(if (by < 0) currentLanguage.previous() else currentLanguage.next())
            }),
            SettingRow(
                strings.settingTheme,
                { if (currentTheme == AppTheme.BLUE) strings.themeBlue else strings.themeOrange },
                { by -> switchTheme(if (by < 0) currentTheme.previous() else currentTheme.next()) },
            ),
            SettingRow(strings.settingAmbient, { if (!ambientMuted) strings.valueOn else strings.valueOff }, { toggleAmbientSound() }),
        )
        val data = listOf(
            SettingRow("CADANGKAN SAVE", { "PILIH" }, {
                background(null) {
                    val zip = SaveManager(applicationContext, GamePaths(applicationContext)).backup()
                    runOnUiThread { noticeBanner.show(if (zip == null) "Belum ada save" else "Cadangan: ${zip.name}") }
                }
            }, action = true),
            SettingRow("PASANG SAVE 100%", { "PILIH" }, {
                AlertDialog.Builder(this)
                    .setTitle("Pasang save 100%?")
                    .setMessage("Save lama dicadangkan dulu. Tutup game sebelum memasang.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Pasang") { _, _ ->
                        background("Save 100% terpasang") {
                            SaveManager(applicationContext, GamePaths(applicationContext)).install100PercentSave()
                        }
                    }
                    .show()
            }, action = true),
            SettingRow("EXPORT LOG KE DOWNLOAD", { "PILIH" }, {
                background("Log tersimpan di Download/nsun5log") {
                    val export = LogExport(applicationContext, GamePaths(applicationContext))
                    export.saveToDownloads()
                    export.saveProfiles()
                }
            }, action = true),
        )
        return app + engineRows.rows(tab) + data
    }

    private fun searchSettings() {
        val all = SettingsTab.entries.flatMap { tab -> settingRows(tab).map { tab to it.label } }
        search("Cari pengaturan", all.map { it.second }) { picked ->
            val tab = all.first { it.second == picked }.first
            activeSettingsTab = tab
            bindSettings()
            settingsView.focusRow(picked)
        }
    }

    // A text box over a list of names; the list narrows while typing.
    private fun search(title: String, names: List<String>, onPick: (String) -> Unit) {
        val box = EditText(this).apply {
            hint = "Ketik nama..."
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        val shown = ArrayList(names)
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown)
        val found = ListView(this).apply { this.adapter = adapter }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(-1, -2))
            addView(found, LinearLayout.LayoutParams(-1, dp(180)))
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(body).setNegativeButton("Tutup", null).create()
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                adapter.clear()
                adapter.addAll(names.filter { it.contains(s.toString().trim(), ignoreCase = true) })
            }
        })
        found.setOnItemClickListener { _, _, position, _ ->
            val name = adapter.getItem(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            onPick(name)
        }
        dialog.setOnDismissListener { hideSystemBars() }
        dialog.show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Kembalikan semua pengaturan ke bawaan?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Kembalikan") { _, _ ->
                engineRows.reset()
                resetSettingsToDefault()
            }
            .show()
    }

    private fun packRows(): List<Pair<String, () -> Unit>> {
        val paths = GamePaths(applicationContext).also { it.ensure() }
        val packs = TexturePacks(applicationContext, paths, contentResolver)
        val mods = Mods(applicationContext, paths, contentResolver)
        val textureRows = runCatching { packs.list() }.getOrDefault(emptyList()).map { p ->
            "TEKSTUR: ${p.name} (${if (p.enabled) "AKTIF" else "MATI"})" to {
                manage(p.name, p.enabled, { runBlocking { packs.setEnabled(p, !p.enabled) } }, { runBlocking { packs.delete(p) } })
            }
        }
        val modRows = runCatching { mods.listMods() }.getOrDefault(emptyList()).map { m ->
            "MOD: ${m.name} (${if (m.enabled) "AKTIF" else "MATI"})" to {
                manage(m.name, m.enabled, { runBlocking { mods.setEnabled(m, !m.enabled) } }, { runBlocking { mods.delete(m) } })
            }
        }
        return textureRows + ("IMPORT TEXTURE PACK (.ZIP)" to { pickFile(REQUEST_TEXTURE) }) +
            modRows + ("IMPORT MOD (ISO)" to { pickFile(REQUEST_MOD) })
    }

    private fun manage(name: String, enabled: Boolean, toggle: () -> Unit, delete: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(name)
            .setMessage("Perubahan berlaku saat game dimulai ulang.")
            .setPositiveButton(if (enabled) "Matikan" else "Aktifkan") { _, _ -> background("Tersimpan", toggle) }
            .setNegativeButton("Hapus") { _, _ -> background("Dihapus", delete) }
            .setNeutralButton("Batal", null)
            .show()
    }

    private fun pickFile(request: Int) {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        runCatching { startActivityForResult(pick, request) }
            .onFailure { noticeBanner.show("Pemilih file tidak tersedia") }
    }

    private fun importTexture(uri: Uri) {
        noticeBanner.show("Mengimport texture pack...")
        background("Texture pack terpasang") {
            val paths = GamePaths(applicationContext).also { it.ensure() }
            runBlocking { TexturePacks(applicationContext, paths, contentResolver).import(uri) {} }
        }
    }

    private fun importMod(uri: Uri) {
        noticeBanner.show("Memeriksa mod ISO, bisa beberapa menit...")
        background("Mod terpasang") {
            val paths = GamePaths(applicationContext).also { it.ensure() }
            val base = Uri.parse(paths.isoUri.readText().trim())
            val pfd = contentResolver.openFileDescriptor(base, "r") ?: throw IllegalStateException("ISO asli tidak bisa dibuka")
            pfd.use {
                IsoImage(FileInputStream(it.fileDescriptor).channel).use { iso ->
                    runBlocking { Mods(applicationContext, paths, contentResolver).importIso(uri, iso) {} }
                }
            }
        }
    }

    private fun background(done: String?, work: () -> Unit) {
        Thread {
            val result = runCatching(work)
            runOnUiThread {
                managerView.refresh()
                if (destination == LauncherDestination.SETTINGS) settingsView.renderRows()
                val error = result.exceptionOrNull()
                if (error != null) noticeBanner.show("Gagal: ${error.message}") else if (done != null) noticeBanner.show(done)
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            EngineRows.REQUEST_DRIVER -> {
                engineRows.importDriver(uri)
                settingsView.renderRows()
            }
            REQUEST_TEXTURE -> importTexture(uri)
            REQUEST_MOD -> importMod(uri)
        }
    }

    private fun switchLanguage(language: AppLanguage) {
        if (language != currentLanguage) {
            currentLanguage = language
            preferencesStore.saveLanguage(language)
            bindAll(animate = false)
            noticeBanner.show(language.strings().noticeLanguageChanged)
        }
    }

    private fun switchTheme(theme: AppTheme) {
        if (theme != currentTheme) {
            currentTheme = theme
            preferencesStore.saveTheme(theme)
            Colors.applyTheme(theme)
            backgroundView.refreshTheme()
            homeView.refreshTheme()
            musicView.refreshTheme()
            dynamicIsland.refreshTheme()
            noticeBanner.refreshTheme()
            bindAll(animate = false)
            applyLauncherIcon(theme)

            val strings = currentLanguage.strings()
            noticeBanner.show(
                when (theme) {
                    AppTheme.BLUE -> strings.noticeThemeChangedBlue
                    AppTheme.ORANGE -> strings.noticeThemeChangedOrange
                },
            )
        }
    }

    private fun applyLauncherIcon(theme: AppTheme) {
        val pm = packageManager
        val blueAlias = ComponentName(this, "$packageName.MainActivityBlue")
        val orangeAlias = ComponentName(this, "$packageName.MainActivityOrange")

        val blueState = if (theme == AppTheme.BLUE) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val orangeState = if (theme == AppTheme.ORANGE) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        if (pm.getComponentEnabledSetting(blueAlias) != blueState) {
            pm.setComponentEnabledSetting(blueAlias, blueState, PackageManager.DONT_KILL_APP)
        }
        if (pm.getComponentEnabledSetting(orangeAlias) != orangeState) {
            pm.setComponentEnabledSetting(orangeAlias, orangeState, PackageManager.DONT_KILL_APP)
        }
    }

    private fun bindSettings() {
        settingsView.bind(currentLanguage.strings(), activeSettingsTab)
    }

    private fun bindAll(animate: Boolean) {
        val strings = currentLanguage.strings()
        homeView.bind(strings, focusedHomeItem, animate = animate)
        managerView.bind(strings)
        bindSettings()
        musicView.bind(strings)
    }

    private fun navigateTo(target: LauncherDestination, animate: Boolean = true) {
        val prev = destination
        val goingForward = target != LauncherDestination.HOME && prev == LauncherDestination.HOME
        destination = target
        backgroundView.setDimmed(target != LauncherDestination.HOME, animate = animate)

        setScreenVisibility(homeView, target == LauncherDestination.HOME, animate, goingForward)
        setScreenVisibility(managerView, target == LauncherDestination.MANAGER, animate, goingForward)
        setScreenVisibility(settingsView, target == LauncherDestination.SETTINGS, animate, goingForward)
        setScreenVisibility(musicView, target == LauncherDestination.MUSIC, animate, goingForward)

        if (target == LauncherDestination.MUSIC) {
            musicView.onScreenShown()
        } else {
            musicView.onScreenHidden()
        }
        dynamicIsland.syncState()
    }

    private fun setScreenVisibility(view: View, visible: Boolean, animate: Boolean, goingForward: Boolean) {
        view.animate().cancel()
        if (!animate) {
            view.alpha = if (visible) 1f else 0f
            view.scaleX = 1f
            view.scaleY = 1f
            view.translationX = 0f
            view.translationY = 0f
            view.visibility = if (visible) View.VISIBLE else View.GONE
            return
        }
        val slide = dpF(42f)
        if (visible) {
            view.alpha = 0f
            view.scaleX = 0.96f
            view.scaleY = 0.96f
            view.translationX = if (goingForward) slide else -slide
            view.translationY = 0f
            view.visibility = View.VISIBLE
            // Wait one frame after VISIBLE so measure/layout finishes before starting the 120fps slide!
            view.postOnAnimation {
                view.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationX(0f)
                    .setDuration(Motion.DURATION_SCREEN_IN)
                    .setInterpolator(Motion.FluidEaseOut)
                    .withLayer()
                    .start()
            }
        } else if (view.visibility == View.VISIBLE) {
            view.animate()
                .alpha(0f)
                .scaleX(0.97f)
                .scaleY(0.97f)
                .translationX(if (goingForward) -slide * 0.65f else slide * 0.65f)
                .setDuration(Motion.DURATION_SCREEN_OUT)
                .setInterpolator(Motion.FluidEaseInOut)
                .withLayer()
                .withEndAction {
                    if (view.alpha == 0f) view.visibility = View.GONE
                }
                .start()
        }
    }

    private fun fullMatch() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT,
    )

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }

    private companion object {
        const val AMBIENT_VOLUME = 0.42f
        const val REQUEST_TEXTURE = 2002
        const val REQUEST_MOD = 2003
        const val YOUTUBE_URL = "https://youtube.com/@strprhntr?si=tK-2OHOAROQszLfA"
        const val TELEGRAM_URL = "https://t.me/strlav2"
        const val GITHUB_URL = "https://github.com/satriaprihantoro56-lang"
    }
}
