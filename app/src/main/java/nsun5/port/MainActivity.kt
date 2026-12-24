package nsun5.port

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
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
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nsun5.port.data.ActivityLog
import nsun5.port.data.GameDataInstaller
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDrivers
import nsun5.port.data.InstallState
import nsun5.port.data.IsoImage
import nsun5.port.data.LogExport
import nsun5.port.data.Mods
import nsun5.port.data.TexturePacks
import nsun5.port.engine.GameActivity
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : Activity() {
    companion object {
        const val EXTRA_PAGE = "page"
        const val REQ_IMPORT_ISO = 1001
        const val REQ_IMPORT_TEX = 1002
        const val REQ_IMPORT_MOD_ISO = 1003
        const val REQ_IMPORT_DRIVER = 1004
        const val ACCENT_WHITE = 0xFFFFFFFF.toInt()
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
    private var playBtn: View? = null
    private var playBtnText: TextView? = null
    private var clockText: TextView? = null

    private var gameTileRef: View? = null
    private var musicBtnRef: View? = null
    private var orientBtnRef: View? = null
    private var settingsPillRef: View? = null
    private var isoBtnRef: View? = null
    private var modBtnRef: View? = null
    private var modsManagerBtnRef: View? = null

    private val fontCache = HashMap<Int, Typeface>()
    private val clockFormat = SimpleDateFormat("h:mm a", Locale.US)
    private val clockTick = object : Runnable {
        override fun run() {
            clockText?.text = clockFormat.format(Date())
            mainHandler.postDelayed(this, 15_000L)
        }
    }

    fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
    fun t(id: String, en: String): String = if (pref.getInt("lang", 0) == 1) en else id
    fun accent(): Int = ACCENT_WHITE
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

    fun isIsoInstalled(): Boolean =
        runCatching { installer.currentState() is InstallState.Installed }.getOrDefault(false)

    @JvmOverloads
    fun immerse(target: Window? = window) {
        val w = target ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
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

    private fun applySavedOrientation() {
        val land = pref.getBoolean("ui_landscape", true)
        requestedOrientation = if (land) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun toggleOrientation() {
        Sfx.click()
        val nextLand = isPort()
        pref.edit().putBoolean("ui_landscape", nextLand).apply()
        requestedOrientation = if (nextLand) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pref = getSharedPreferences("nsun5_prefs", Context.MODE_PRIVATE)
        applySavedOrientation()
        paths = GamePaths(this).also { it.ensure() }
        ActivityLog.init(paths)
        ActivityLog.info("launcher", "NSUN5 v${BuildInfo.VERSION_NAME} started")
        installer = GameDataInstaller(this, paths, contentResolver)
        texPacks = TexturePacks(this, paths, contentResolver)
        modMgr = Mods(this, paths, contentResolver)
        deck = DeckUi(this)
        music = MusicUi(this, pref, accent())
        runCatching { Sfx.init(applicationContext, pref) }
        runCatching { if (pref.getBoolean("sfx", true)) Sfx.startAmbient() else Sfx.stopAmbient() }

        buildUi()
        immerse()
        updateGameStatus()
        mainHandler.post(clockTick)

        if (intent?.getStringExtra(EXTRA_PAGE) == "settings") {
            openSettings()
        } else if (!pref.getBoolean("tut_done", false)) {
            rootFrame?.postDelayed({ maybeStartTutorial(force = false) }, 450L)
        }
    }

    override fun onResume() {
        super.onResume()
        immerse()
        updateGameStatus()
        Sfx.startAmbient()
    }

    override fun onStop() {
        Sfx.stopAmbient()
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(clockTick)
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

    private fun buildUi() {
        val port = isPort()
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#05060A"))
        }
        rootFrame = root

        val heroBg = ImageView(this).apply {
            setImageResource(R.drawable.game_cover_naruto)
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = if (port) 0.20f else 0.28f
        }
        val heroLp = if (port) {
            FrameLayout.LayoutParams(-1, -1)
        } else {
            FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.56f).roundToInt(), -1, Gravity.END)
        }
        root.addView(heroBg, heroLp)

        root.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#FF05060A"),
                    Color.parseColor("#E805060A"),
                    Color.parseColor("#6605060A")
                )
            )
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#9905060A"),
                    Color.parseColor("#1805060A"),
                    Color.parseColor("#E605060A")
                )
            )
        }, FrameLayout.LayoutParams(-1, -1))

        root.addView(RxlBackdropView(this), FrameLayout.LayoutParams(-1, -1))

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val px = dp(if (port) 18 else 32)
            val py = dp(if (port) 18 else 20)
            setPadding(px, py, px, py)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val gamesPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(24, 1, Lq.T_ROW)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(TextView(this@MainActivity).apply {
                text = t("Games", "Games")
                setTextColor(Color.WHITE)
                textSize = 12.5f
                typeface = font(600)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(Color.argb(65, 255, 255, 255))
                }
                setPadding(dp(18), dp(7), dp(18), dp(7))
            })
        }
        topBar.addView(gamesPill)

        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val musicBtn = circleIconButton("music") {
            Sfx.click()
            openMusic()
        }
        musicBtnRef = musicBtn
        topBar.addView(musicBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        val orientBtn = circleIconButton(if (port) "landscape" else "portrait") {
            toggleOrientation()
        }
        orientBtnRef = orientBtn
        topBar.addView(orientBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            leftMargin = dp(8)
        })

        val settingsPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(22, 1, Lq.T_ROW)
            setPadding(dp(6), dp(5), dp(12), dp(5))
            val appIv = ImageView(this@MainActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                    }
                }
                clipToOutline = true
            }
            addView(appIv, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(7) })
            addView(TextView(this@MainActivity).apply {
                text = "NSUN5"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = font(700)
                letterSpacing = 0.04f
            })
            setOnClickListener {
                Sfx.click()
                openSettings()
            }
            Fx.press(this, 0.94f)
        }
        settingsPillRef = settingsPill
        topBar.addView(settingsPill, LinearLayout.LayoutParams(-2, dp(40)).apply {
            leftMargin = dp(10)
        })

        val clock = TextView(this).apply {
            text = clockFormat.format(Date())
            setTextColor(Color.argb(230, 255, 255, 255))
            textSize = 13f
            typeface = font(600)
        }
        clockText = clock
        if (!port) {
            topBar.addView(clock, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
        }
        container.addView(topBar)

        val stripRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(if (port) 28 else 22), 0, dp(16))
        }

        val tileSize = dp(if (port) 136 else 148)
        val gameTileWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.argb(28, 255, 255, 255))
                setStroke(dp(3), Color.WHITE)
            }
            elevation = dp(12).toFloat()
            val pad = dp(3)
            setPadding(pad, pad, pad, pad)

            val cover = ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.game_cover_naruto)
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(21).toFloat())
                    }
                }
                clipToOutline = true
            }
            addView(cover, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener {
                Sfx.click()
                onMainPlayClicked()
            }
            Fx.press(this, 0.96f)
        }
        gameTileRef = gameTileWrap
        stripRow.addView(gameTileWrap, LinearLayout.LayoutParams(tileSize, tileSize))

        val isoTile = stripActionTile("folder", t("Import ISO", "Import ISO")) {
            Sfx.click()
            pickIso()
        }
        isoBtnRef = isoTile
        isoTile.visibility = if (isIsoInstalled()) View.GONE else View.VISIBLE
        stripRow.addView(isoTile, LinearLayout.LayoutParams(tileSize, tileSize).apply {
            leftMargin = dp(if (port) 10 else 12)
        })

        val hasModsNow = runCatching { modMgr.listMods().isNotEmpty() || texPacks.list().isNotEmpty() }.getOrDefault(false)
        val modsManagerTile = stripActionTile("folder", t("Mods Manager", "Mods Manager")) {
            Sfx.click()
            showModsManagerModal()
        }
        modsManagerBtnRef = modsManagerTile
        modsManagerTile.visibility = if (hasModsNow) View.VISIBLE else View.GONE
        stripRow.addView(modsManagerTile, LinearLayout.LayoutParams(tileSize, tileSize).apply {
            leftMargin = dp(if (port) 10 else 12)
        })

        val modTile = stripActionTile("plus", t("Import Mods", "Import Mods")) {
            Sfx.click()
            showImportModsChooser()
        }
        modBtnRef = modTile
        stripRow.addView(modTile, LinearLayout.LayoutParams(tileSize, tileSize).apply {
            leftMargin = dp(if (port) 10 else 12)
        })

        container.addView(stripRow)

        container.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))

        val bottomRow = LinearLayout(this).apply {
            orientation = if (port) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (port) Gravity.START else Gravity.BOTTOM
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }

        val badges = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        badges.addView(metaBadge("64-BIT"))
        badges.addView(metaBadge("SLES-55605"), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        infoCol.addView(badges)

        infoCol.addView(TextView(this).apply {
            text = "Naruto Shippuden"
            setTextColor(Color.WHITE)
            textSize = if (port) 28f else 31f
            typeface = font(700)
            letterSpacing = -0.02f
            setPadding(0, dp(8), 0, dp(2))
        })

        val st = TextView(this).apply {
            text = ""
            setTextColor(Color.argb(175, 210, 218, 232))
            textSize = 12.5f
            typeface = font(400)
            setPadding(0, 0, 0, dp(16))
        }
        statusText = st
        infoCol.addView(st)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val mainBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(26).toFloat()
                setColor(Color.WHITE)
            }
            setPadding(dp(26), dp(13), dp(28), dp(13))
            val ic = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic("playfill"))
                setColorFilter(Color.parseColor("#0A0C12"))
            }
            addView(ic, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(8) })
            val tv = TextView(this@MainActivity).apply {
                text = t("Main", "Play")
                setTextColor(Color.parseColor("#0A0C12"))
                textSize = 15f
                typeface = font(700)
            }
            playBtnText = tv
            addView(tv)
            setOnClickListener {
                Sfx.click()
                onMainPlayClicked()
            }
            Fx.press(this, 0.95f)
        }
        playBtn = mainBtn
        actions.addView(mainBtn)



        infoCol.addView(actions)

        if (port) {
            bottomRow.addView(infoCol, LinearLayout.LayoutParams(-1, -2))
        } else {
            bottomRow.addView(infoCol, LinearLayout.LayoutParams(0, -2, 1f))
        }

        val runtimeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = liquid(20, 0, Lq.T_CARD)
            setPadding(dp(18), dp(14), dp(18), dp(14))

            addView(TextView(this@MainActivity).apply {
                text = "RUNTIME"
                setTextColor(Color.argb(175, 220, 228, 240))
                textSize = 10.5f
                typeface = font(700)
                letterSpacing = 0.08f
                setPadding(0, 0, 0, dp(10))
            })

            val abiRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            abiRow.addView(TextView(this@MainActivity).apply {
                text = "ABI"
                setTextColor(Color.argb(150, 200, 210, 225))
                textSize = 12f
                typeface = font(600)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            abiRow.addView(TextView(this@MainActivity).apply {
                text = "64-bit"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                typeface = font(700)
            })
            addView(abiRow)
        }
        val rtLp = if (port) {
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) }
        } else {
            LinearLayout.LayoutParams(dp(230), -2).apply { leftMargin = dp(20) }
        }
        bottomRow.addView(runtimeCard, rtLp)

        container.addView(bottomRow, LinearLayout.LayoutParams(-1, -2))
        root.addView(container, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    private fun circleIconButton(icon: String, onClick: () -> Unit): View =
        FrameLayout(this).apply {
            background = liquid(20, 1, Lq.T_ROW)
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(Color.WHITE)
            }
            addView(iv, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
            setOnClickListener { onClick() }
            Fx.press(this, 0.92f)
        }

    private fun metaBadge(label: String): View =
        TextView(this).apply {
            text = label
            setTextColor(Color.argb(235, 240, 244, 252))
            textSize = 10f
            typeface = font(700)
            letterSpacing = 0.05f
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.argb(38, 255, 255, 255))
                setStroke(dp(1), Color.argb(55, 255, 255, 255))
            }
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }

    private fun stripActionTile(icon: String, label: String, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = liquid(24, 0, Lq.T_CARD)
            setPadding(dp(8), dp(12), dp(8), dp(10))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(Color.WHITE)
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(Color.argb(235, 240, 244, 252))
                textSize = 11.5f
                typeface = font(600)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(8), 0, 0)
            })
            setOnClickListener { onClick() }
            Fx.press(this, 0.94f)
        }

    private fun glassActionPill(icon: String, label: String, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(24, 1, Lq.T_ROW)
            setPadding(dp(15), dp(13), dp(17), dp(13))
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(Color.WHITE)
            }
            addView(iv, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(7) })
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = font(600)
            })
            setOnClickListener { onClick() }
            Fx.press(this, 0.95f)
        }

    private fun onMainPlayClicked() {
        launchNSUN5()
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
                "nsun5.port · ${mb} MB · $modCount mod · $texCount texture",
                "nsun5.port · ${mb} MB · $modCount mods · $texCount textures"
            )
        } else {
            t(
                "nsun5.port · ISO belum terpasang",
                "nsun5.port · ISO not installed"
            )
        }
        playBtnText?.text = t("Main", "Play")
        playBtn?.alpha = if (installed) 1f else 0.48f
        isoBtnRef?.visibility = if (installed) View.GONE else View.VISIBLE
        val hasAnyMods = runCatching { modMgr.listMods().isNotEmpty() || texPacks.list().isNotEmpty() }.getOrDefault(false)
        modsManagerBtnRef?.visibility = if (hasAnyMods) View.VISIBLE else View.GONE
    }

    private fun maybeStartTutorial(force: Boolean) {
        val host = rootFrame ?: return
        if (!force && pref.getBoolean("tut_done", false)) return
        val steps = ArrayList<TutorialOverlay.Step>()
        gameTileRef?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Naruto Shippuden", "Naruto Shippuden"),
                t(
                    "Ini game utama yang terkunci di launcher NSUN5. Ketuk kartu game atau tombol Main untuk langsung bermain.",
                    "This is the built-in game locked in the NSUN5 launcher. Tap the tile or Play to start immediately."
                )
            ))
        }
        playBtn?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Tombol Main", "Play Button"),
                t(
                    "Ketuk Main untuk langsung mulai bermain. Pengaturan grafis dan mod tersedia lewat tombol Pengaturan.",
                    "Tap Play to start playing immediately. Graphics and mods are inside the Settings button."
                )
            ))
        }
        isoBtnRef?.takeIf { it.visibility == View.VISIBLE }?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Import ISO", "Import ISO"),
                t(
                    "Pilih file ISO Naruto Shippuden: Ultimate Ninja 5 (SLES-55605) dari penyimpanan HP kamu.",
                    "Pick your Naruto Shippuden: Ultimate Ninja 5 (SLES-55605) ISO file from device storage."
                )
            ))
        }
        modBtnRef?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Import Mod & Texture", "Import Mods & Textures"),
                t(
                    "Tambahkan Texture Pack (.zip) atau Mod Disc (.iso) kapan saja lewat tombol ini.",
                    "Add Texture Packs (.zip) or Mod Discs (.iso) anytime from this button."
                )
            ))
        }
        musicBtnRef?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Musik Latar", "Background Music"),
                t(
                    "Putar musik favorit sambil mengatur NSUN5 di launcher.",
                    "Play background music while browsing NSUN5."
                )
            ))
        }
        orientBtnRef?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Orientasi Layar", "Screen Orientation"),
                t(
                    "Ganti tampilan launcher antara mode landscape dan portrait dengan satu ketukan.",
                    "Switch the launcher between landscape and portrait with one tap."
                )
            ))
        }
        settingsPillRef?.let {
            steps.add(TutorialOverlay.Step(
                it,
                t("Pengaturan NSUN5", "NSUN5 Settings"),
                t(
                    "Ubah bahasa, efek suara, cek pembaruan aplikasi, ekspor log, atau ulangi tutorial dari sini.",
                    "Change language, sound effects, check updates, export logs, or replay this tutorial here."
                )
            ))
        }

        if (steps.isEmpty()) return
        TutorialOverlay.showSteps(
            act = this,
            host = host,
            steps = steps,
            skipTxt = t("Lewati", "Skip"),
            doneTxt = t("Selesai", "Done"),
            fSemi = font(600),
            fBold = font(700),
            nextTxt = t("Lanjut", "Next"),
            stepFmt = t("LANGKAH %d DARI %d", "STEP %d OF %d"),
            onFinish = Runnable {
                pref.edit().putBoolean("tut_done", true).apply()
            }
        )
    }

    fun launchNSUN5() {
        if (!isIsoInstalled()) {
            toast(t("Import ISO NSUN5 terlebih dahulu.", "Please import the NSUN5 ISO first."))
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
        if (!isIsoInstalled()) {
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

    private fun showGlassModal(title: String, subtitle: String?, populate: (LinearLayout, () -> Unit) -> Unit) {
        val root = rootFrame ?: return
        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(145, 4, 6, 10))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(Color.argb(238, 18, 20, 27))
                setStroke(1, Color.argb(32, 255, 255, 255))
            }
            elevation = dp(16).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }
        val closeModal: () -> Unit = {
            backdrop.animate().alpha(0f).setDuration(140).withEndAction {
                root.removeView(backdrop)
            }.start()
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(12))
        }
        val tCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tCol.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#F5F7FA"))
            textSize = 17f
            typeface = font(700)
        })
        if (!subtitle.isNullOrBlank()) {
            tCol.addView(TextView(this).apply {
                text = subtitle
                setTextColor(Color.argb(165, 226, 232, 240))
                textSize = 11f
                setPadding(0, dp(2), 0, 0)
            })
        }
        hdr.addView(tCol, LinearLayout.LayoutParams(0, -2, 1f))
        hdr.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(24, 255, 255, 255))
            }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(Ic("close"))
                setColorFilter(Color.parseColor("#F5F7FA"))
            }, FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER))
            setOnClickListener { closeModal() }
        }, LinearLayout.LayoutParams(dp(28), dp(28)))
        card.addView(hdr)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        populate(body, closeModal)
        card.addView(body)

        val cardW = dp(if (isPort()) 320 else 360)
        backdrop.addView(card, FrameLayout.LayoutParams(cardW, -2, Gravity.CENTER))
        backdrop.setOnClickListener { closeModal() }
        card.setOnClickListener { }

        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        backdrop.alpha = 0f
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        backdrop.animate().alpha(1f).setDuration(180).start()
        card.animate().scaleX(1f).scaleY(1f).setDuration(220)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.3f)).start()
    }

    private fun glassModalRow(iconName: String, title: String, subtitle: String, accentHex: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            val ac = Color.parseColor(accentHex)
            addView(FrameLayout(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(9).toFloat()
                    setColor(Color.argb(32, Color.red(ac), Color.green(ac), Color.blue(ac)))
                }
                addView(ImageView(this@MainActivity).apply {
                    setImageDrawable(Ic(iconName))
                    setColorFilter(ac)
                }, FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(Color.parseColor("#F5F7FA"))
                textSize = 13.5f
                typeface = font(600)
            })
            col.addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextColor(Color.argb(160, 226, 232, 240))
                textSize = 10.5f
            })
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(Ic("chev"))
                setColorFilter(Color.argb(115, 255, 255, 255))
            }, LinearLayout.LayoutParams(dp(12), dp(12)))
            setOnClickListener {
                Sfx.click()
                onClick()
            }
        }

    private fun showImportModsChooser() {
        showGlassModal(
            t("Import Mod", "Import Mods"),
            t("Pilih jenis file yang akan dipasang", "Choose a package type to install")
        ) { body, closeModal ->
            val grp = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.argb(150, 28, 32, 42))
                    setStroke(1, Color.argb(24, 255, 255, 255))
                }
            }
            grp.addView(glassModalRow(
                "image",
                t("Texture Pack (.zip)", "Texture Pack (.zip)"),
                t("Ganti tekstur HD / UI karakter", "Replace HD textures & UI"),
                "#60A5FA"
            ) {
                closeModal()
                pickTexturePack()
            })
            grp.addView(View(this).apply { setBackgroundColor(Color.argb(20, 255, 255, 255)) },
                LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dp(54); rightMargin = dp(12) })
            grp.addView(glassModalRow(
                "folder",
                t("Mod Disc (.iso)", "Mod Disc (.iso)"),
                t("Pasang mod ISO NSUN5 tambahan", "Install NSUN5 mod ISO"),
                "#FF8A1E"
            ) {
                closeModal()
                pickModIso()
            })
            body.addView(grp)

            body.addView(TextView(this).apply {
                text = t("Batal", "Cancel")
                setTextColor(Color.parseColor("#F5F7FA"))
                textSize = 12.5f
                typeface = font(600)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(11).toFloat()
                    setColor(Color.argb(24, 255, 255, 255))
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener { closeModal() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
    }

    private fun showModsManagerModal() {
        val mods = runCatching { modMgr.listMods() }.getOrDefault(emptyList())
        val packs = runCatching { texPacks.list() }.getOrDefault(emptyList())
        showGlassModal(
            "Mods Manager",
            t("${mods.size} mod · ${packs.size} texture pack", "${mods.size} mods · ${packs.size} texture packs")
        ) { body, closeModal ->
            val grp = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.argb(150, 28, 32, 42))
                    setStroke(1, Color.argb(24, 255, 255, 255))
                }
            }
            if (mods.isEmpty() && packs.isEmpty()) {
                grp.addView(TextView(this).apply {
                    text = t("Belum ada mod atau texture terpasang.", "No mods or texture packs installed.")
                    setTextColor(Color.argb(165, 226, 232, 240))
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                })
            } else {
                var first = true
                for (p in packs) {
                    if (!first) grp.addView(View(this).apply { setBackgroundColor(Color.argb(20, 255, 255, 255)) },
                        LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dp(54); rightMargin = dp(12) })
                    first = false
                    grp.addView(glassModalRow("image", p.name, t("${p.textures} tekstur", "${p.textures} textures"), "#60A5FA") {
                        toast(p.name)
                    })
                }
                for (m in mods) {
                    if (!first) grp.addView(View(this).apply { setBackgroundColor(Color.argb(20, 255, 255, 255)) },
                        LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dp(54); rightMargin = dp(12) })
                    first = false
                    grp.addView(glassModalRow("folder", m.name, t("Mod ISO", "Mod ISO"), "#FF8A1E") {
                        toast(m.name)
                    })
                }
            }
            body.addView(grp)
            body.addView(TextView(this).apply {
                text = t("Tutup", "Close")
                setTextColor(Color.parseColor("#F5F7FA"))
                textSize = 12.5f
                typeface = font(600)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(11).toFloat()
                    setColor(Color.argb(24, 255, 255, 255))
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener { closeModal() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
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
        val label = showProgress(t("Memasang ISO Naruto Shippuden...", "Installing Naruto Shippuden ISO..."))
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
            setBackgroundColor(Color.argb(195, 5, 6, 10))
            isClickable = true
            isFocusable = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = liquid(24, 0, Lq.T_SHEET)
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

    private fun openSettings() {
        closeSettings()
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(190, 4, 6, 10))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = liquid(28, 0, Lq.T_SHEET)
            val p = dp(20)
            setPadding(p, dp(18), p, p)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val appIcon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(11).toFloat())
                }
            }
            clipToOutline = true
        }
        header.addView(appIcon, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(10) })
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply {
            text = t("Pengaturan NSUN5", "NSUN5 Settings")
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = font(700)
        })
        titleCol.addView(TextView(this).apply {
            text = "v${Updater.currentVersion(this@MainActivity)} · arm64-v8a"
            setTextColor(Color.argb(150, 210, 218, 232))
            textSize = 11.5f
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        val closeBtn = FrameLayout(this).apply {
            background = liquid(16, 1, Lq.T_ROW)
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic("close"))
                setColorFilter(Color.WHITE)
            }
            addView(iv, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            setOnClickListener {
                Sfx.back()
                closeSettings()
            }
            Fx.press(this, 0.92f)
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        card.addView(header)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        body.addView(settingsSection(t("UMUM", "GENERAL")))
        body.addView(settingsRow(
            "globe",
            t("Bahasa", "Language"),
            if (pref.getInt("lang", 0) == 1) "English" else "Bahasa Indonesia",
            t("Ganti", "Switch")
        ) {
            val next = if (pref.getInt("lang", 0) == 0) 1 else 0
            pref.edit().putInt("lang", next).apply()
            closeSettings()
            buildUi()
            updateGameStatus()
            openSettings()
        })

        body.addView(settingsRow(
            if (isPort()) "portrait" else "landscape",
            t("Orientasi Layar", "Screen Orientation"),
            if (isPort()) "Portrait" else "Landscape",
            t("Ubah", "Toggle")
        ) {
            closeSettings()
            toggleOrientation()
        })

        val sfxOn = pref.getBoolean("sfx", true)
        body.addView(settingsRow(
            "volume",
            t("Efek Suara UI", "UI Sound Effects"),
            if (sfxOn) t("Aktif", "Enabled") else t("Nonaktif", "Muted"),
            if (sfxOn) "ON" else "OFF"
        ) {
            val next = !sfxOn
            pref.edit().putBoolean("sfx", next).apply()
            runCatching { if (next) Sfx.startAmbient() else Sfx.stopAmbient() }
            openSettings()
        })

        body.addView(settingsSection(t("PEMBARUAN & BANTUAN", "UPDATES & HELP")))
        body.addView(settingsRow(
            "refresh",
            t("Update Aplikasi", "App Update"),
            t(
                "Versi saat ini: v${Updater.currentVersion(this@MainActivity)}",
                "Current version: v${Updater.currentVersion(this@MainActivity)}"
            ),
            t("Cek", "Check")
        ) {
            Updater.check(this@MainActivity, manual = true)
        })

        body.addView(settingsRow(
            "info",
            t("Tutorial NSUN5", "NSUN5 Tutorial"),
            t("Tampilkan ulang panduan tombol launcher", "Replay the launcher button guide"),
            t("Mulai", "Start")
        ) {
            closeSettings()
            maybeStartTutorial(force = true)
        })

        body.addView(settingsRow(
            "folder",
            t("Ekspor Log", "Export Logs"),
            t("Simpan nsun5.log ke folder Download", "Save nsun5.log to Download folder"),
            t("Ekspor", "Export")
        ) {
            Thread {
                runCatching {
                    val (_, fname, size) = LogExport(this@MainActivity, paths).saveToDownloads()
                    val kb = (size + 1023) / 1024
                    runOnUiThread {
                        toast(t("Log disimpan: Download/$fname (${kb} KB)", "Log saved: Download/$fname (${kb} KB)"))
                    }
                }.onFailure {
                    runOnUiThread {
                        toast(t("Gagal ekspor log: ${it.message}", "Failed to export log: ${it.message}"))
                    }
                }
            }.start()
        })

        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        overlay.addView(
            card,
            FrameLayout.LayoutParams(
                -1,
                -1,
                Gravity.CENTER
            ).apply {
                val m = dp(20)
                setMargins(m, m, m, m)
            }
        )
        overlay.setOnClickListener {
            Sfx.back()
            closeSettings()
        }
        card.setOnClickListener {  }

        (window.decorView as FrameLayout).addView(overlay, FrameLayout.LayoutParams(-1, -1))
        settingsOverlay = overlay
        Fx.pop(card, 0)
    }

    private fun settingsSection(title: String): TextView = TextView(this).apply {
        text = title
        setTextColor(Color.argb(145, 200, 212, 232))
        textSize = 10.5f
        typeface = font(700)
        letterSpacing = 0.08f
        setPadding(dp(4), dp(10), dp(4), dp(6))
    }

    private fun settingsRow(icon: String, title: String, sub: String, badge: String, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = liquid(18, 2, Lq.T_ROW)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(Color.WHITE)
            }
            addView(iv, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = font(600)
            })
            col.addView(TextView(this@MainActivity).apply {
                text = sub
                setTextColor(Color.argb(165, 210, 218, 232))
                textSize = 11.5f
            })
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@MainActivity).apply {
                text = badge
                setTextColor(Color.parseColor("#0A0C12"))
                textSize = 11f
                typeface = font(700)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.WHITE)
                }
                setPadding(dp(11), dp(5), dp(11), dp(5))
            })
            setOnClickListener {
                Sfx.click()
                onClick()
            }
            Fx.press(this, 0.97f)
        }

    private fun closeSettings() {
        settingsOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        settingsOverlay = null
    }

    private class RxlBackdropView(ctx: Context) : View(ctx) {
        private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ctx.resources.displayMetrics.density * 1f
            color = Color.argb(26, 255, 255, 255)
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(110, 255, 255, 255)
        }
        private val path = Path()
        private val dots = floatArrayOf(
            0.12f, 0.18f, 0.31f, 0.24f, 0.45f, 0.14f, 0.62f, 0.22f,
            0.78f, 0.31f, 0.21f, 0.56f, 0.39f, 0.61f, 0.54f, 0.48f,
            0.69f, 0.64f, 0.86f, 0.52f, 0.15f, 0.78f, 0.48f, 0.82f
        )

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            for (k in 0..1) {
                path.reset()
                val baseY = h * (0.48f + k * 0.08f)
                val amp = h * (0.045f - k * 0.01f)
                val phase = k * 1.4f
                var x = 0f
                path.moveTo(0f, baseY)
                while (x <= w) {
                    val y = baseY + sin(x / w * Math.PI * 2.2 + phase).toFloat() * amp
                    path.lineTo(x, y)
                    x += w / 28f
                }
                canvas.drawPath(path, wavePaint)
            }
            val d = resources.displayMetrics.density
            var i = 0
            while (i + 1 < dots.size) {
                dotPaint.alpha = if ((i / 2) % 3 == 0) 130 else 65
                canvas.drawCircle(dots[i] * w, dots[i + 1] * h, (if ((i / 2) % 2 == 0) 1.8f else 1.2f) * d, dotPaint)
                i += 2
            }
        }
    }
}
