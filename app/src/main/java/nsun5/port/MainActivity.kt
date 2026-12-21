package nsun5.port

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nsun5.port.data.GameDataInstaller
import nsun5.port.data.ActivityLog
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDrivers
import nsun5.port.data.InstallState
import nsun5.port.data.IsoImage
import nsun5.port.data.Mods
import nsun5.port.data.TexturePacks
import nsun5.port.engine.GameActivity
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt

class MainActivity : Activity() {
    companion object {
        const val EXTRA_PAGE = "page"
        const val REQ_IMPORT_ISO = 1001
        const val REQ_IMPORT_TEX = 1002
        const val REQ_IMPORT_MOD_ISO = 1003
        const val REQ_IMPORT_DRIVER = 1004
        const val ACCENT_ORANGE = 0xFFFF9426.toInt()
    }

    lateinit var pref: SharedPreferences
    lateinit var paths: GamePaths
    lateinit var installer: GameDataInstaller
    lateinit var texPacks: TexturePacks
    lateinit var modMgr: Mods
    lateinit var deck: DeckUi
    internal var music: MusicUi? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootFrame: FrameLayout? = null
    private var settingsOverlay: FrameLayout? = null
    private var progressOverlay: FrameLayout? = null
    private var statusText: TextView? = null
    private var playBtnText: TextView? = null

    private val fontCache = HashMap<Int, Typeface>()

    fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
    fun t(id: String, en: String): String = if (pref.getInt("lang", 0) == 1) en else id
    fun accent(): Int = ACCENT_ORANGE
    fun isOriginal(): Boolean = false
    fun isPort(): Boolean = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    fun ios(): Boolean = true

    fun font(w: Int): Typeface = fontCache.getOrPut(w) {
        val asset = when {
            w >= 700 -> "fonts/InterDisplay-Bold.otf"
            w >= 600 -> "fonts/InterDisplay-SemiBold.otf"
            else -> "fonts/InterDisplay-Regular.otf"
        }
        runCatching { Typeface.createFromAsset(assets, asset) }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    fun liquid(radDp: Int, kind: Int = 0, tintCol: Int = 0): Drawable =
        Liquid(dp(radDp).toFloat(), resources.displayMetrics.density, kind, tintCol)

    fun toast(msg: String) {
        mainHandler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    fun openMusic() {
        music?.open() ?: MusicUi.show(this, pref, accent())
    }

    fun ios(title: String, sub: String?, labels: Array<String>, onPick: (Int) -> Unit) {
        val builder = AlertDialog.Builder(this)
            .setTitle(if (sub.isNullOrBlank()) title else "$title\n$sub")
            .setItems(labels) { _, which -> onPick(which) }
            .setNegativeButton(t("Batal", "Cancel"), null)
        builder.show()
    }

    @JvmOverloads
    fun immerse(target: Window? = window) {
        val w = target ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                // Touch decorView first so insetsController is safe across Android 11-15
                w.decorView
                w.insetsController?.let { c ->
                    c.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                w.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pref = getSharedPreferences("nsun5_prefs", Context.MODE_PRIVATE)
        paths = GamePaths(this).also { it.ensure() }
        ActivityLog.init(paths)
        ActivityLog.info("launcher", "NSUN5 v${BuildInfo.VERSION_NAME} started")
        installer = GameDataInstaller(this, paths, contentResolver)
        texPacks = TexturePacks(this, paths, contentResolver)
        modMgr = Mods(this, paths, contentResolver)
        deck = DeckUi(this)
        music = MusicUi(this, pref, accent())

        buildUi()
        immerse()
        updateGameStatus()

        if (intent?.getStringExtra(EXTRA_PAGE) == "settings") {
            openSettings()
        }
    }

    override fun onResume() {
        super.onResume()
        immerse()
        updateGameStatus()
    }

    override fun onDestroy() {
        scope.cancel()
        deck.close()
        closeSettings()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        buildUi()
        updateGameStatus()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            deck.isOpen() -> deck.close()
            settingsOverlay != null -> closeSettings()
            music?.isOpen() == true -> music?.close()
            else -> super.onBackPressed()
        }
    }

    // ─── Main Screen UI (Clean rX-Labs Liquid Glass) ─────────────────
    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B0D14"))
        }
        rootFrame = root

        // Subtle atmospheric gradient backdrop
        val bg = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#11131E"),
                    Color.parseColor("#0C0E16"),
                    Color.parseColor("#241410")
                )
            )
        }
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val px = dp(if (isPort()) 20 else 28)
            setPadding(px, dp(22), px, dp(22))
        }

        // Top Bar: Brand + Music + Game Deck + Settings (NO Search, NO Library, NO Login, NO Runtime)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val brand = TextView(this).apply {
            text = "NSUN5"
            setTextColor(accent())
            textSize = 20f
            typeface = font(700)
            letterSpacing = 0.06f
        }
        topBar.addView(brand)

        val spacer = View(this)
        topBar.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

        // Music pill (search inside Music is kept untouched!)
        topBar.addView(topPillButton("music", t("Musik", "Music")) {
            music?.open()
        })

        // Game Deck button (NSUN5 settings: Kontrol, Grafis, Online, Texture)
        val deckLp = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
        topBar.addView(topPillButton("gauge", "Deck") {
            deck.open(0)
        }, deckLp)

        // Settings gear (ONLY Language & Update)
        val gearLp = LinearLayout.LayoutParams(dp(40), dp(40)).apply { leftMargin = dp(8) }
        val gear = FrameLayout(this).apply {
            background = liquid(20, 1, Lq.T_ROW)
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic("gear"))
                setColorFilter(Color.WHITE)
            }
            addView(iv, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener { openSettings() }
        }
        topBar.addView(gear, gearLp)
        container.addView(topBar)

        // Center Showcase Card: SINGLE Built-in Game (NSUN5)
        // NO "Normal" indicator above game! NO long-press popup config!
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = liquid(30, 0, Lq.T_CARD)
            val p = dp(if (isPort()) 26 else 22)
            setPadding(p, p, p, p)
        }

        // Emblem icon with NSUN5 monogram
        val emblem = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#FF9426"), Color.parseColor("#CC4B10"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
            }
            val tv = TextView(this@MainActivity).apply {
                text = "NSUN5"
                setTextColor(Color.WHITE)
                textSize = 22f
                typeface = font(700)
                gravity = Gravity.CENTER
            }
            addView(tv, FrameLayout.LayoutParams(-1, -1))
        }
        card.addView(emblem, LinearLayout.LayoutParams(dp(110), dp(110)))

        val gameTitle = TextView(this).apply {
            text = "Naruto Shippuden: Ultimate Ninja 5"
            setTextColor(Color.WHITE)
            textSize = if (isPort()) 19f else 21f
            typeface = font(700)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(4))
        }
        card.addView(gameTitle)

        val st = TextView(this).apply {
            text = ""
            setTextColor(Color.argb(180, 255, 255, 255))
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(18))
        }
        statusText = st
        card.addView(st)

        // Action Row: Play + Import ISO + Import Mods
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val playBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(accent())
            }
            setPadding(dp(22), dp(12), dp(22), dp(12))
            val ic = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic("playfill"))
                setColorFilter(Color.BLACK)
            }
            addView(ic, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
            val tv = TextView(this@MainActivity).apply {
                text = t("Main", "Play")
                setTextColor(Color.BLACK)
                textSize = 15f
                typeface = font(700)
            }
            playBtnText = tv
            addView(tv)
            setOnClickListener { launchNSUN5() }
        }
        actions.addView(playBtn)

        val isoBtn = actionPill("folder", t("Import ISO", "Import ISO")) {
            pickIso()
        }
        actions.addView(isoBtn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })

        val modBtn = actionPill("plus", t("Import Mods", "Import Mods")) {
            showImportModsChooser()
        }
        actions.addView(modBtn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })

        card.addView(actions)

        val cardLp = LinearLayout.LayoutParams(
            if (isPort()) -1 else dp(600),
            -2
        )
        center.addView(card, cardLp)

        container.addView(center, LinearLayout.LayoutParams(-1, 0, 1f))

        // Footer version tag
        val ver = TextView(this).apply {
            text = "NSUN5 v${BuildInfo.VERSION_NAME} · Native Android Port"
            setTextColor(Color.argb(115, 255, 255, 255))
            textSize = 11.5f
            gravity = Gravity.CENTER
        }
        container.addView(ver)

        root.addView(container, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    private fun topPillButton(icon: String, label: String, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(20, 1, Lq.T_ROW)
            setPadding(dp(12), dp(8), dp(14), dp(8))
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(Color.WHITE)
            }
            addView(iv, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(6) })
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 12.5f
                typeface = font(600)
            })
            setOnClickListener { onClick() }
        }

    private fun actionPill(icon: String, label: String, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(22, 1, Lq.T_ROW)
            setPadding(dp(14), dp(11), dp(16), dp(11))
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(Color.WHITE)
            }
            addView(iv, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = font(600)
            })
            setOnClickListener { onClick() }
        }

    private fun updateGameStatus() {
        val state = runCatching { installer.currentState() }.getOrDefault(InstallState.NotInstalled)
        val installed = state is InstallState.Installed
        val texCount = runCatching { texPacks.list().count { it.enabled } }.getOrDefault(0)
        val modCount = runCatching { modMgr.listMods().count { it.enabled } }.getOrDefault(0)

        statusText?.text = if (installed) {
            val s = state as InstallState.Installed
            val mb = s.bytes / (1024 * 1024)
            t(
                "ISO siap (${s.files} file, ${mb} MB) · $modCount mod · $texCount texture",
                "ISO ready (${s.files} files, ${mb} MB) · $modCount mods · $texCount textures"
            )
        } else {
            t(
                "Belum ada ISO. Ketuk Import ISO untuk memasang game.",
                "No ISO yet. Tap Import ISO to install the game."
            )
        }
        playBtnText?.text = if (installed) t("Main", "Play") else t("Import ISO", "Import ISO")
    }

    // ─── Game Launch (Native Engine) ─────────────────────────────────
    fun launchNSUN5() {
        val state = runCatching { installer.currentState() }.getOrDefault(InstallState.NotInstalled)
        if (state !is InstallState.Installed) {
            toast(t("Import ISO NSUN5 terlebih dahulu.", "Please import the NSUN5 ISO first."))
            pickIso()
            return
        }
        val libDir = File(applicationInfo.nativeLibraryDir)
        val hasEngine = File(libDir, "libnsun5port.so").exists()
        if (!hasEngine) {
            AlertDialog.Builder(this)
                .setTitle("Native Library Missing")
                .setMessage(
                    t(
                        "File libnsun5port.so belum tersedia di APK ini. Build APK lewat GitHub Actions atau sertakan library ARM64.",
                        "libnsun5port.so is missing in this APK. Build via GitHub Actions or bundle the ARM64 engine library."
                    )
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        ActivityLog.info("launcher", "Launching GameActivity")
        startActivity(Intent(this, GameActivity::class.java))
    }

    // ─── ISO / Mods / Texture Importers ──────────────────────────────
    fun pickIso() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_IMPORT_ISO)
    }

    fun pickTexturePack() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_IMPORT_TEX)
    }

    fun pickGpuDriver() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_IMPORT_DRIVER)
    }

    fun pickModIso() {
        val state = runCatching { installer.currentState() }.getOrDefault(InstallState.NotInstalled)
        if (state !is InstallState.Installed) {
            toast(t("Import ISO base dulu sebelum menambah Mod ISO.", "Import the base ISO first before adding a Mod ISO."))
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_IMPORT_MOD_ISO)
    }

    private fun showImportModsChooser() {
        val items = arrayOf(
            t("Import Texture Pack (.zip)", "Import Texture Pack (.zip)"),
            t("Import Mod Disc (.iso)", "Import Mod Disc (.iso)"),
            t("Kelola Mod & Texture di Game Deck", "Manage Mods & Textures in Game Deck")
        )
        AlertDialog.Builder(this)
            .setTitle(t("Import Mods NSUN5", "Import NSUN5 Mods"))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickTexturePack()
                    1 -> pickModIso()
                    2 -> deck.open(3)
                }
            }
            .setNegativeButton(t("Batal", "Cancel"), null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        when (requestCode) {
            REQ_IMPORT_ISO -> importIso(uri)
            REQ_IMPORT_TEX -> importTexture(uri)
            REQ_IMPORT_MOD_ISO -> importModIso(uri)
            REQ_IMPORT_DRIVER -> importGpuDriver(uri)
        }
    }

    private fun importIso(uri: Uri) {
        val label = showProgress(t("Memasang ISO NSUN5...", "Installing NSUN5 ISO..."))
        scope.launch {
            try {
                installer.install(uri) { work ->
                    mainHandler.post { label.text = "${work.step}\n${work.detail}" }
                }
                hideProgress()
                toast(t("ISO NSUN5 berhasil dipasang!", "NSUN5 ISO installed!"))
                updateGameStatus()
            } catch (e: Throwable) {
                hideProgress()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(t("Gagal Import ISO", "ISO Import Failed"))
                    .setMessage(e.message ?: e.toString())
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun importTexture(uri: Uri) {
        val label = showProgress(t("Memasang Texture Pack...", "Installing Texture Pack..."))
        scope.launch {
            try {
                val pack = texPacks.import(uri) { msg ->
                    mainHandler.post { label.text = msg }
                }
                hideProgress()
                toast(t("Texture pack '${pack.name}' terpasang!", "Texture pack '${pack.name}' installed!"))
                updateGameStatus()
            } catch (e: Throwable) {
                hideProgress()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(t("Gagal Import Texture", "Texture Import Failed"))
                    .setMessage(e.message ?: e.toString())
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun importModIso(uri: Uri) {
        val label = showProgress(t("Memasang Mod ISO...", "Installing Mod ISO..."))
        scope.launch {
            try {
                val basePfd = installer.openBase()
                    ?: error(t("ISO base tidak dapat dibuka.", "Cannot open base ISO."))
                val mod = basePfd.use { pfd ->
                    withContext(Dispatchers.IO) {
                        FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                            IsoImage(ch).use { baseIso ->
                                kotlinx.coroutines.runBlocking {
                                    modMgr.importIso(uri, baseIso) { msg ->
                                        mainHandler.post { label.text = msg }
                                    }
                                }
                            }
                        }
                    }
                }
                hideProgress()
                toast(t("Mod '${mod.name}' terpasang!", "Mod '${mod.name}' installed!"))
                updateGameStatus()
            } catch (e: Throwable) {
                hideProgress()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(t("Gagal Import Mod", "Mod Import Failed"))
                    .setMessage(e.message ?: e.toString())
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun importGpuDriver(uri: Uri) {
        val label = showProgress(t("Memasang Driver GPU...", "Installing GPU Driver..."))
        scope.launch {
            try {
                val drv = withContext(Dispatchers.IO) {
                    GpuDrivers(this@MainActivity, contentResolver).import(uri)
                }
                hideProgress()
                if (drv != null) {
                    GpuDrivers(this@MainActivity, contentResolver).select(drv.id)
                    toast(t("Driver '${drv.name}' aktif!", "Driver '${drv.name}' activated!"))
                } else {
                    toast(t("File driver tidak valid (.zip)", "Invalid driver archive (.zip)"))
                }
            } catch (e: Throwable) {
                hideProgress()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(t("Gagal Import Driver", "Driver Import Failed"))
                    .setMessage(e.message ?: e.toString())
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun showProgress(initial: String): TextView {
        hideProgress()
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(195, 6, 8, 12))
            isClickable = true
            isFocusable = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = liquid(24, 0, Lq.T_CARD)
            val p = dp(24)
            setPadding(p, p, p, p)
        }
        box.addView(ProgressBar(this), LinearLayout.LayoutParams(dp(42), dp(42)).apply { bottomMargin = dp(14) })
        val tv = TextView(this).apply {
            text = initial
            setTextColor(Color.WHITE)
            textSize = 13.5f
            gravity = Gravity.CENTER
        }
        box.addView(tv)
        overlay.addView(box, FrameLayout.LayoutParams(dp(300), -2, Gravity.CENTER))
        (window.decorView as FrameLayout).addView(overlay, FrameLayout.LayoutParams(-1, -1))
        progressOverlay = overlay
        return tv
    }

    private fun hideProgress() {
        progressOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        progressOverlay = null
    }

    // ─── Settings Modal (ONLY Language & Update per Requirement #2) ──
    private fun openSettings() {
        closeSettings()
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(185, 6, 8, 12))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = liquid(26, 0, Lq.T_CARD)
            val p = dp(18)
            setPadding(p, p, p, p)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = t("Pengaturan", "Settings")
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = font(700)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val closeBtn = ImageView(this).apply {
            setImageDrawable(Ic("close"))
            setColorFilter(Color.WHITE)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { closeSettings() }
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        card.addView(header)

        // 1. Bahasa (Language)
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(16, 2, Lq.T_ROW)
            val p = dp(14)
            setPadding(p, p, p, p)
            setOnClickListener {
                val cur = pref.getInt("lang", 0)
                val next = if (cur == 0) 1 else 0
                pref.edit().putInt("lang", next).apply()
                closeSettings()
                buildUi()
                updateGameStatus()
                openSettings()
            }
        }
        val langCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        langCol.addView(TextView(this).apply {
            text = t("Bahasa", "Language")
            setTextColor(Color.WHITE)
            textSize = 14.5f
            typeface = font(600)
        })
        langCol.addView(TextView(this).apply {
            text = if (pref.getInt("lang", 0) == 1) "English" else "Bahasa Indonesia"
            setTextColor(Color.argb(175, 255, 255, 255))
            textSize = 12f
        })
        langRow.addView(langCol, LinearLayout.LayoutParams(0, -2, 1f))
        langRow.addView(TextView(this).apply {
            text = t("Ganti", "Switch")
            setTextColor(accent())
            textSize = 13f
            typeface = font(700)
        })
        card.addView(langRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(14)
            bottomMargin = dp(10)
        })

        // 2. Update (Check version)
        val updRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(16, 2, Lq.T_ROW)
            val p = dp(14)
            setPadding(p, p, p, p)
            setOnClickListener {
                Updater.check(this@MainActivity, manual = true)
            }
        }
        val updCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        updCol.addView(TextView(this).apply {
            text = t("Update Aplikasi", "App Update")
            setTextColor(Color.WHITE)
            textSize = 14.5f
            typeface = font(600)
        })
        updCol.addView(TextView(this).apply {
            text = t(
                "Versi saat ini: v${Updater.currentVersion(this@MainActivity)}",
                "Current version: v${Updater.currentVersion(this@MainActivity)}"
            )
            setTextColor(Color.argb(175, 255, 255, 255))
            textSize = 12f
        })
        updRow.addView(updCol, LinearLayout.LayoutParams(0, -2, 1f))
        updRow.addView(TextView(this).apply {
            text = t("Cek", "Check")
            setTextColor(accent())
            textSize = 13f
            typeface = font(700)
        })
        card.addView(updRow, LinearLayout.LayoutParams(-1, -2))

        overlay.addView(
            card,
            FrameLayout.LayoutParams(
                if (isPort()) -1 else dp(440),
                -2,
                Gravity.CENTER
            ).apply {
                val m = dp(24)
                setMargins(m, m, m, m)
            }
        )
        overlay.setOnClickListener { closeSettings() }
        card.setOnClickListener { /* consume */ }

        (window.decorView as FrameLayout).addView(overlay, FrameLayout.LayoutParams(-1, -1))
        settingsOverlay = overlay
    }

    private fun closeSettings() {
        settingsOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        settingsOverlay = null
    }
}
