package com.rxlabs.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextClock
import android.widget.TextView
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.LinkedHashSet
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.IntConsumer
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class MainActivity : Activity() {

    companion object {
        const val BG = 0xFF08080B.toInt()
        const val ACCENT = 0xFFFFFFFF.toInt()
        const val TEXT = 0xFFEEF1F8.toInt()
        const val DIM = 0xFF98A2BC.toInt()

        const val BLUE = 0xFF0A84FF.toInt()
        const val GREEN = 0xFF30D158.toInt()
        const val RED = 0xFFFF453A.toInt()
        const val YELLOW = 0xFFFFD60A.toInt()

        private val THUMB_EXEC: ExecutorService = Executors.newFixedThreadPool(2)

        @JvmStatic
        @Throws(IOException::class)
        fun extract(z: ZipFile, e: ZipEntry, to: File) {
            z.getInputStream(e).use { inp ->
                FileOutputStream(to).use { out ->
                    copy(inp, out)
                }
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun copy(inp: InputStream, out: OutputStream) {
            val buf = ByteArray(65536)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
    }

    lateinit var root: File
    lateinit var dump: File // internal (getFilesDir/.dump): daftar game ikut hilang saat launcher di-uninstall
    lateinit var apkDir: File
    fun bgFile(): File = File(dump, "background.img")

    var row: ViewGroup? = null
    var panel: Dialog? = null
    lateinit var title: TextView
    lateinit var info: TextView
    var selected: File? = null

    lateinit var pref: SharedPreferences
    lateinit var bdA: ImageView
    lateinit var bdB: ImageView
    lateinit var backdrop: ImageView
    var lastIndX = -1f
    var lastIndW = 0f
    lateinit var secBox: LinearLayout
    lateinit var panelRoot: FrameLayout
    var dirty = false
    val artCache: MutableMap<String, Drawable> = ConcurrentHashMap()
    private val abiCache: MutableMap<String, String> = ConcurrentHashMap()
    private var lastPauseMs = 0L

    fun themeBgColor(): Int {
        val m = num("theme_bg")
        if (m == 1) return 0xFF0E1B36.toInt() // Midnight Blue (deep navy)
        if (m == 2) return 0xFF20242C.toInt() // Graphite (elevated slate gray)
        return 0xFF07080B.toInt() // Obsidian (deep OLED black)
    }

    var page: LinearLayout? = null
    var library = false
    fun on(k: String, def: Boolean): Boolean = pref.getBoolean(k, def)
    fun num(k: String): Int = pref.getInt(k, 0)
    fun filterIdx(): Int {
        val f = num("filter")
        return if (f > 3) 0 else f
    }

    fun accent(): Int = intArrayOf(ACCENT, 0xFF5AA9FF.toInt(), 0xFF6EE7A0.toInt())[num("color")]

    private val fonts = arrayOfNulls<Typeface>(3)
    fun font(w: Int): Typeface {
        var f = fonts[w]
        if (f == null) {
            val name = arrayOf("Regular", "SemiBold", "Bold")[w]
            f = Typeface.createFromAsset(assets, "fonts/InterDisplay-$name.otf")
            fonts[w] = f
        }
        return f!!
    }

    // cache supaya pindah fokus tidak membaca ulang APK (penyebab patah-patah)
    val pkgs: MutableMap<String, PackageInfo> = HashMap()
    val icons: MutableMap<String, Drawable> = HashMap()
    var chips: LinearLayout? = null
    var card: LinearLayout? = null
    var query = ""
    var searchIn: EditText? = null
    var searchBox: LinearLayout? = null
    var searchMag: ImageView? = null
    var searchClear: ImageView? = null
    var searchAnim: ValueAnimator? = null
    var searching = false
    var searchOpen = false
    var searchOpenedAt = 0L
    val searchPeers: MutableList<View> = ArrayList()
    var favBtn: ImageButton? = null
    var lastOri = 0
    fun isOriginal(): Boolean = num("theme") == 1

    /** Ikon asli resolusi tertinggi, utuh tanpa diperbesar. */
    fun appIcon(p: PackageInfo): Drawable {
        val ai = p.applicationInfo
        val srcDir = ai?.sourceDir ?: ""
        icons[srcDir]?.let { return it }
        var d: Drawable? = try {
            if (ai != null) {
                packageManager.getResourcesForApplication(ai)
                    .getDrawableForDensity(ai.icon, 640, null)
            } else null
        } catch (_: Exception) {
            null
        }
        if (d == null && ai != null) {
            d = ai.loadIcon(packageManager)
        }
        if (d is AdaptiveIconDrawable) { // gambar dua lapisan sendiri, tanpa mask sistem
            val n = 432
            val o = n / 4
            val bm = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val c = Canvas(bm)
            c.drawColor(0xFF000000.toInt())
            for (l in arrayOf(d.background, d.foreground)) {
                if (l != null) {
                    l.setBounds(-o, -o, n + o, n + o)
                    l.draw(c)
                }
            }
            d = BitmapDrawable(resources, bm)
        }
        val out = d ?: ColorDrawable(0xFF14161D.toInt())
        if (srcDir.isNotEmpty()) icons[srcDir] = out
        return out
    }

    fun t(id: String, en: String): String = if (pref.getInt("lang", 1) == 1) en else id

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        root = getExternalFilesDir(null) ?: filesDir
        dump = File(filesDir, ".dump")
        apkDir = File(dump, "apk")
        VBox.init(applicationContext)
        pref = getSharedPreferences("rx", 0)
        GameCfg.loadEnv(pref)
        applyOrientation()
        lastOri = resources.configuration.orientation
        Notice.bind(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        Sfx.init(this, pref)
        Fx.boostRefreshRate(window)
        val wp = window.attributes
        wp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        window.attributes = wp
        window.setDecorFitsSystemWindows(false)
        // Alur masuk app: loading simpel tanpa tulisan (hanya background & efek natural halus)
        showIntroSplash {
            if (on("onboardDone", false) && on("loggedIn", false) && Onboarding.allGranted(this, pref)) {
                enter()
            } else {
                startOnboarding()
            }
        }
    }

    var inApp = false
    var shizukuBlocked = false
    var startupPlayed = false
    var backdropAnim: android.animation.ValueAnimator? = null
    var onboarding: Onboarding? = null
    var mainFrame: FrameLayout? = null
    var tutorialTarget: View? = null
    var tutSearchBtn: View? = null
    var tutOrientBtn: View? = null
    var tutMusicBtn: View? = null
    var tutGearBtn: View? = null

    fun isPort(): Boolean = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    fun applyOrientation() {
        val o = num("orient") // 0 = Portrait (default awal), 1 = Landscape (Desktop PC), 2 = Auto
        requestedOrientation = when (o) {
            0 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (c.orientation == lastOri) return
        lastOri = c.orientation
        onboarding?.let {
            it.onResume()
            return
        }
        if (!inApp) return
        lastIndX = -1f
        lastIndW = 0f
        window.decorView.post {
            build()
            if (Environment.isExternalStorageManager()) refresh()
        }
    }

    fun tabPad(): Int = if (isPort()) 12 else 24

    private fun showIntroSplash(after: () -> Unit) {
        val splash = FrameLayout(this).apply {
            setBackgroundColor(themeBgColor())
            addView(Ambient(this@MainActivity), FrameLayout.LayoutParams(-1, -1))
            alpha = 0f
        }
        setContentView(splash)
        splash.animate().alpha(1f).setDuration(420).setInterpolator(Fx.IOS_SPRING).start()
        splash.postDelayed({
            splash.animate().alpha(0f).setDuration(380).setInterpolator(Fx.IOS_EXIT)
                .withEndAction { after() }.start()
        }, 1500L)
    }

    private fun autoRequestShizukuSilently() {
        if (Shiz.state() == Shiz.DENIED) {
            try {
                Shiz.request { /* otomatis tanpa pop-up tema */ }
            } catch (_: Throwable) {
            }
        }
    }

    fun enter() {
        shizukuBlocked = false
        inApp = true
        autoRequestShizukuSilently()
        if (!startupPlayed) {
            startupPlayed = true
            Sfx.startup()
        }
        build()
        onResume()
        onNewIntent(intent)
        welcome()
    }

    private fun showShizukuGate() {
        val st = Shiz.state()
        val rootGate = FrameLayout(this).apply {
            setBackgroundColor(themeBgColor())
            addView(lqBackdrop(), FrameLayout.LayoutParams(-1, -1))
            addView(Ambient(this@MainActivity), FrameLayout.LayoutParams(-1, -1))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(30), dp(28), dp(26))
            background = liquid(28, 0, Lq.T_CARD)
            alpha = 0f
            scaleX = 0.94f
            scaleY = 0.94f
        }
        val iconWrap = FrameLayout(this).apply {
            background = liquid(28, 1)
        }
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_round)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        iconWrap.addView(logo, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER))
        card.addView(iconWrap, LinearLayout.LayoutParams(dp(56), dp(56)).apply { bottomMargin = dp(18) })

        val h = text(t("Shizuku Diperlukan", "Shizuku Required"), 20, TEXT).apply {
            typeface = font(2)
            gravity = Gravity.CENTER
        }
        card.addView(h, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        val statusMsg = if (st == Shiz.DENIED) {
            t("Izinkan rXL di Shizuku untuk melanjutkan.", "Allow rXL in Shizuku to continue.")
        } else {
            t("Jalankan layanan Shizuku untuk membuka Game Space.", "Start Shizuku service to open Game Space.")
        }
        val desc = text(statusMsg, 12.5f.toInt(), 0xFFA6B2C8.toInt()).apply {
            gravity = Gravity.CENTER
        }
        card.addView(desc, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(22) })

        val pillText = if (st == Shiz.DENIED) t("Izinkan", "Grant Access") else t("Cek Ulang", "Check Again")
        val primary = text(pillText, 14, 0xFF0A0D14.toInt()).apply {
            typeface = font(2)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
            background = Lq.primary(dp(99).toFloat())
            setOnClickListener {
                Sfx.click()
                val cur = Shiz.state()
                if (cur == Shiz.READY) {
                    enter()
                } else if (cur == Shiz.DENIED) {
                    Shiz.request { runOnUiThread { if (Shiz.state() == Shiz.READY) enter() else showShizukuGate() } }
                } else {
                    toast(t("Shizuku belum berjalan", "Shizuku is not running yet"))
                }
            }
        }
        Fx.press(primary)
        card.addView(primary, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val openBtn = text(t("Buka Shizuku", "Open Shizuku"), 13, TEXT).apply {
            typeface = font(1)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(11), dp(24), dp(11))
            background = liquid(22, 2)
            setOnClickListener {
                Sfx.click()
                val launchShiz = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (launchShiz != null) startActivity(launchShiz)
                else toast(t("Aplikasi Shizuku tidak terpasang", "Shizuku app is not installed"))
            }
        }
        Fx.press(openBtn)
        card.addView(openBtn, LinearLayout.LayoutParams(-1, -2))

        rootGate.addView(card, FrameLayout.LayoutParams(Math.min(dp(330), resources.displayMetrics.widthPixels - dp(44)), -2, Gravity.CENTER))
        setContentView(rootGate)
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(280).setInterpolator(Fx.IOS_SPRING).withLayer().start()
    }

    /** Layar loading. icon == null: masuk launcher, hanya latar. Selain itu: ikon dan nama game di atas latar blur, dengan bilah progres. */
    fun loadingView(icon: Drawable?, name: String, steps: Array<String>?, ms: Long): FrameLayout {
        val rx = 0xFFDCE6F7.toInt()
        val rx2 = 0xFFFFFFFF.toInt()
        val r = FrameLayout(this)
        r.setBackgroundColor(themeBgColor())
        r.isClickable = true // tahan sentuhan ke layar di belakang
        if (icon == null) {
            r.addView(Ambient(this), FrameLayout.LayoutParams(-1, -1))
            return r
        }

        val back = ImageView(this)
        back.setImageDrawable(icon)
        back.scaleType = ImageView.ScaleType.CENTER_CROP
        back.scaleX = 2.2f
        back.scaleY = 2.2f
        back.alpha = 0.22f
        back.setRenderEffect(RenderEffect.createBlurEffect(100f, 100f, Shader.TileMode.CLAMP))
        r.addView(back, FrameLayout.LayoutParams(-1, -1))
        val scrim = View(this)
        scrim.setBackgroundColor(0xCC07090F.toInt())
        r.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        r.addView(Ambient(this), FrameLayout.LayoutParams(-1, -1))

        val col = box(LinearLayout.VERTICAL)
        col.gravity = Gravity.CENTER_HORIZONTAL

        val tile = FrameLayout(this)
        tile.background = liquid(26, 1, Lq.T_CARD)
        tile.setPadding(dp(5), dp(5), dp(5), dp(5))
        tile.clipToOutline = true
        tile.elevation = dp(20).toFloat()
        tile.outlineSpotShadowColor = rx
        val iv = ImageView(this)
        iv.setImageDrawable(icon)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        tile.addView(iv, FrameLayout.LayoutParams(-1, -1))
        col.addView(tile, LinearLayout.LayoutParams(dp(96), dp(96)))

        val h = text(name, 18, TEXT)
        h.typeface = font(2)
        h.gravity = Gravity.CENTER
        h.isSingleLine = true
        h.ellipsize = TextUtils.TruncateAt.END
        h.setPadding(0, dp(20), 0, dp(16))
        col.addView(h, LinearLayout.LayoutParams(dp(320), -2))

        val track = FrameLayout(this)
        track.background = Lq.hilite(dp(2).toFloat())
        val fill = View(this)
        val fb = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(rx, rx2))
        fb.cornerRadius = dp(2).toFloat()
        fill.background = fb
        fill.pivotX = 0f
        fill.scaleX = 0f
        track.addView(fill, FrameLayout.LayoutParams(-1, -1))
        col.addView(track, LinearLayout.LayoutParams(dp(240), dp(3)))

        val st = text(if (steps != null && steps.isNotEmpty()) steps[0] else "", 12, DIM)
        st.gravity = Gravity.CENTER
        st.isSingleLine = true
        st.ellipsize = TextUtils.TruncateAt.END
        st.setPadding(0, dp(12), 0, 0)
        col.addView(st, LinearLayout.LayoutParams(dp(300), -2))

        val run = ValueAnimator.ofFloat(0f, 1f)
        run.duration = ms
        run.interpolator = DecelerateInterpolator(1.3f)
        run.addUpdateListener { a -> fill.scaleX = a.animatedValue as Float }
        run.start()
        r.tag = arrayOf<Any>(st, fill, run)
        r.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                run.cancel()
            }
        })

        r.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        col.alpha = 0f
        col.scaleX = 0.94f
        col.scaleY = 0.94f
        col.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(650)
            .setInterpolator(PathInterpolator(0.16f, 1f, 0.3f, 1f)).start()
        return r
    }

    var loading: View? = null

    fun setLoadingStatus(l: View?, msg: String?, pct: Float) {
        val tag = l?.tag as? Array<*> ?: return
        if (tag[0] is TextView && msg != null) (tag[0] as TextView).text = msg
        if (pct >= 0f && tag[1] is View) {
            val anim = tag[2] as? ValueAnimator
            if (anim != null && anim.isRunning) {
                anim.cancel()
            }
            (tag[1] as View).scaleX = Math.max(0f, Math.min(1f, pct))
        }
    }

    /** Layar loading sebelum game dibuka, termasuk auto-copy Split APK/OBB/Data saat Mode Virtual. Tombol kembali membatalkan. */
    fun launch(i: Intent, p: PackageInfo) {
        if (loading != null) return
        Sfx.game()
        val l = loadingView(
            appIcon(p),
            label(p, selected),
            arrayOf(
                t("Menyiapkan...", "Preparing..."),
                t("Memuat game...", "Loading game..."),
                t("Membuka...", "Opening...")
            ),
            1900
        )
        loading = l
        val decor = window.decorView as ViewGroup
        decor.addView(l, ViewGroup.LayoutParams(-1, -1))
        val t0 = System.currentTimeMillis()
        Thread {
            pref.edit()
                .putString("playtime:pkg", p.packageName)
                .putLong("playtime:start", System.currentTimeMillis())
                .putInt("plays:${p.packageName}", pref.getInt("plays:${p.packageName}", 0) + 1)
                .apply()
            val useVirtual = VBox.shouldUseVirtual(pref, root, p.packageName)
            val err = GameCfg.apply(pref, p.packageName)
            if (!useVirtual) {
                Libs.apply(root, pref, p.packageName)
            } else {
                VBox.prepare(this, p.packageName) { msg, pct ->
                    runOnUiThread { setLoadingStatus(l, msg, pct) }
                }
            }
            runMods(p.packageName, "service.sh")
            val wait = 1600L - (System.currentTimeMillis() - t0)
            if (wait > 0) {
                try {
                    Thread.sleep(wait)
                } catch (_: InterruptedException) {
                }
            }
            runOnUiThread {
                if (loading !== l) {
                    Thread {
                        GameCfg.restore(pref)
                        Libs.restore(pref)
                        runMods(p.packageName, "restore.sh")
                    }.start()
                    return@runOnUiThread
                }
                if (err != null) {
                    toast(
                        if (err == "env" || err == "shizuku") t(
                            "Booster dilewati: lingkungan (Shizuku/Root) belum aktif",
                            "Booster skipped: environment (Shizuku/Root) is not active"
                        ) else err
                    )
                }
                pref.edit().putString("mods:pkg", p.packageName).apply() // restore.sh dijalankan saat kembali ke launcher
                try {
                    if (MusicService.currentTrack() != null && !Settings.canDrawOverlays(this)) {
                        toast(
                            t(
                                "Aktifkan izin 'Tampil di atas aplikasi lain' untuk Dynamic Island saat main game",
                                "Enable 'Display over other apps' for in-game Dynamic Island"
                            )
                        )
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } else {
                        DynamicIsland.setGameOverlay(this, true)
                    }
                    if (useVirtual && VBox.lastMissingAssets) {
                        toast(
                            t(
                                "Data/OBB tidak ditemukan. Import manual di pengaturan game",
                                "Data/OBB not found. Import manually in game settings"
                            )
                        )
                    }
                    val launched = useVirtual && VBox.launch(p.packageName)
                    if (!launched) {
                        if (useVirtual) {
                            toast(
                                t(
                                    "Mode virtual gagal dibuka, membuka mode normal",
                                    "Virtual mode failed, opening normally"
                                )
                            )
                            Libs.apply(root, pref, p.packageName)
                        }
                        startActivity(i)
                    }
                } catch (_: Exception) {
                    toast(t("Gagal membuka game", "Could not launch the game"))
                    pref.edit().remove("mods:pkg").apply()
                    Thread {
                        GameCfg.restore(pref)
                        Libs.restore(pref)
                        runMods(p.packageName, "restore.sh")
                    }.start()
                }
                l.postDelayed({ closeLoading(l) }, 700)
            }
        }.start()
    }

    fun closeLoading(l: View) {
        (window.decorView as ViewGroup).removeView(l)
        if (loading === l) loading = null
    }

    fun startOnboarding() {
        inApp = false
        onboarding = Onboarding(this, pref, font(0), font(1), font(2)) {
            onboarding = null
            enter()
        }
        onboarding?.start()
    }

    fun welcome() {
        if (pref.getBoolean("tutDone", false)) return
        val mf = mainFrame ?: return
        mf.postDelayed({
            if (isFinishing || isDestroyed || pref.getBoolean("tutDone", false)) return@postDelayed
            val steps = ArrayList<TutorialOverlay.Step>()
            tutorialTarget?.let {
                steps.add(
                    TutorialOverlay.Step(
                        it,
                        t("Import Game", "Import Game"),
                        t("Ketuk kotak Import Game untuk menambahkan APK atau game ke Game Space.", "Tap the Import Game tile to add an APK or game to Game Space.")
                    )
                )
            }
            tutSearchBtn?.let {
                steps.add(
                    TutorialOverlay.Step(
                        it,
                        t("Pencarian", "Search"),
                        t("Ketuk ikon kaca pembesar untuk mencari game di daftar dengan cepat.", "Tap the magnifying glass to quickly search your games.")
                    )
                )
            }
            tutMusicBtn?.let {
                steps.add(
                    TutorialOverlay.Step(
                        it,
                        t("Music", "Music"),
                        t("Ketuk ikon musik untuk memutar lagu sambil bermain lewat Dynamic Island.", "Tap the music icon to play music while gaming via Dynamic Island.")
                    )
                )
            }
            tutOrientBtn?.let {
                steps.add(
                    TutorialOverlay.Step(
                        it,
                        t("Orientasi", "Orientation"),
                        t("Ketuk tombol ini untuk beralih bebas antara Portrait dan Landscape.", "Tap here to switch freely between Portrait and Landscape.")
                    )
                )
            }
            tutGearBtn?.let {
                steps.add(
                    TutorialOverlay.Step(
                        it,
                        t("Pengaturan", "Settings"),
                        t("Ketuk tombol rXL untuk mengubah bahasa (English/Indonesia) dan melihat info rXL.", "Tap the rXL pill to change language (English/Indonesia) and view rXL info.")
                    )
                )
            }
            if (steps.isEmpty()) return@postDelayed
            TutorialOverlay.showSteps(
                this,
                mf,
                steps,
                t("Lewati", "Skip"),
                t("Mengerti", "Got it"),
                font(1),
                font(2),
                t("Lanjut", "Next"),
                t("LANGKAH %d DARI %d", "STEP %d OF %d")
            ) { pref.edit().putBoolean("tutDone", true).apply() }
        }, 420)
    }

    fun circle(icon: String, label: String, click: View.OnClickListener): View {
        val col = box(LinearLayout.VERTICAL)
        col.gravity = Gravity.CENTER
        col.setPadding(dp(28), dp(10), dp(28), dp(10))
        val c = FrameLayout(this)
        val g = Lq.glass(dp(48).toFloat(), resources.displayMetrics.density, 1, Lq.T_ROW)
        g.alpha = 205
        c.background = g
        if (icon == "G") {
            val gt = text("G", 34, TEXT)
            gt.gravity = Gravity.CENTER
            c.addView(gt, FrameLayout.LayoutParams(-1, -1))
        } else {
            val iv = ImageView(this)
            iv.setImageDrawable(Ic(icon))
            c.addView(iv, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
        }
        col.addView(c, LinearLayout.LayoutParams(dp(96), dp(96)))
        val name = text(label, 16, TEXT)
        name.gravity = Gravity.CENTER
        name.setPadding(0, dp(12), 0, 0)
        col.addView(name)
        col.isFocusable = true
        col.setOnClickListener(click)
        Fx.press(col)
        col.setOnFocusChangeListener { v, has ->
            Fx.focus(v, has, 1.12f)
            Fx.glow(g, has, 205)
        }
        return col
    }

    private fun backdropView(): ImageView {
        val v = ImageView(this)
        v.scaleType = ImageView.ScaleType.CENTER_CROP
        v.alpha = 0f
        return v
    }

    fun build() {
        LqSrc.dens = resources.displayMetrics.density
        val wb = windowManager.currentWindowMetrics.bounds
        LqSrc.winW = wb.width()
        LqSrc.winH = wb.height()
        val frame = FrameLayout(this)
        frame.setBackgroundColor(BG)
        bdA = backdropView()
        bdB = backdropView()
        backdrop = bdA
        frame.addView(bdA)
        frame.addView(bdB)
        val scrim = View(this)
        scrim.background = LayerDrawable(
            arrayOf<Drawable>(
                GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0xCC08080B.toInt(), 0x6608080B.toInt(), 0x0D08080B.toInt())
                ),
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x7308080B.toInt(), 0x0008080B, 0x0008080B, 0xB808080B.toInt())
                )
            )
        )
        frame.addView(scrim)
        if (on("fx", true)) frame.addView(Ambient(this))
        chips = null
        favBtn = null
        searchPeers.clear()
        val pt = isPort()
        val padH = if (pt) 16 else 40
        val padT = if (pt) 26 else 14
        val p = box(LinearLayout.VERTICAL)
        page = p
        p.setPadding(dp(padH), dp(padT), dp(padH), dp(20))
        p.clipChildren = false
        p.clipToPadding = false
        frame.addView(p)
        frame.setOnApplyWindowInsetsListener { _, ins ->
            val bars: Insets = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            p.setPadding(
                Math.max(dp(padH), bars.left),
                if (pt) Math.max(dp(26), ins.safeTop(frame) + dp(14)) else Math.max(dp(padT), bars.top),
                Math.max(dp(padH), bars.right),
                Math.max(dp(20), bars.bottom)
            )
            ins
        }

        val clock = TextClock(this)
        clock.setTextColor(TEXT)
        clock.textSize = 16f
        clock.typeface = font(1)
        clock.setPadding(dp(8), 0, 0, 0)
        val top = box(LinearLayout.HORIZONTAL)
        top.gravity = Gravity.CENTER_VERTICAL
        top.clipChildren = false
        top.addView(tabPill())
        top.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        val sView = searchField()
        tutSearchBtn = sView
        top.addView(sView)
        addTools(top)
        if (!pt && on("clock", true)) top.addView(clock)
        p.addView(top)

        title = text("", if (pt) 26 else 34, TEXT)
        title.typeface = font(2)
        title.isSingleLine = true
        title.setShadowLayer(dp(10).toFloat(), 0f, dp(2).toFloat(), 0x99000000.toInt())
        info = text("", 13, DIM)
        if (library) {
            val filters = box(LinearLayout.HORIZONTAL)
            filters.setPadding(0, dp(10), 0, dp(4))
            val names = arrayOf(t("Semua", "All"), "64-bit", "32-bit", t("Favorit", "Favorites"))
            for (k in names.indices) {
                val n = k
                filters.addView(chipButton(names[k], filterIdx() == k) {
                    pref.edit().putInt("filter", n).apply()
                    build()
                    refresh()
                })
            }
            val fs = HorizontalScrollView(this)
            fs.isHorizontalScrollBarEnabled = false
            fs.clipChildren = false
            fs.clipToPadding = false
            fs.addView(filters)
            p.addView(fs)
            val grid = GridLayout(this)
            grid.columnCount = Math.max(1, (LqSrc.winW - dp(2 * padH + 28)) / (tile() + dp(18)))
            grid.setPadding(dp(14), dp(18), dp(14), dp(24))
            grid.clipToPadding = false
            grid.clipChildren = false
            row = grid
            val down = ScrollView(this)
            down.clipToPadding = false
            down.isVerticalScrollBarEnabled = false
            down.addView(grid)
            p.addView(down, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            val r = box(LinearLayout.HORIZONTAL)
            row = r
            r.setPadding(dp(if (pt) 8 else 24), dp(if (pt) 16 else 26), dp(if (pt) 8 else 24), dp(if (pt) 12 else 22))
            r.clipToPadding = false
            r.clipChildren = false
            val scroll = HorizontalScrollView(this)
            scroll.isHorizontalScrollBarEnabled = false
            scroll.isSmoothScrollingEnabled = true
            scroll.overScrollMode = View.OVER_SCROLL_ALWAYS
            scroll.isFillViewport = false
            scroll.clipChildren = false
            scroll.clipToPadding = false
            scroll.addView(r, FrameLayout.LayoutParams(-2, -2))
            p.addView(scroll, LinearLayout.LayoutParams(-1, -2))
            p.addView(Space(this), LinearLayout.LayoutParams(1, 0, 1f))
            val bottom = box(if (pt) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL)
            bottom.gravity = Gravity.BOTTOM
            bottom.clipChildren = false
            bottom.clipToPadding = false
            val left = box(LinearLayout.VERTICAL)
            left.clipChildren = false
            left.clipToPadding = false
            left.setPadding(dp(8), 0, 0, 0)
            val ch = box(LinearLayout.HORIZONTAL)
            chips = ch
            left.addView(ch)
            left.addView(title)
            left.addView(info)
            val actions = box(LinearLayout.HORIZONTAL)
            actions.gravity = Gravity.CENTER_VERTICAL
            actions.setPadding(0, dp(12), 0, dp(10))
            actions.clipChildren = false
            actions.clipToPadding = false
            actions.addView(playButton(), margin(dp(170), dp(52)))
            val fb = circleButton("star") { toggleFav() } as ImageButton
            favBtn = fb
            fb.contentDescription = t("Favorit", "Favorite")
            actions.addView(fb)
            tintFav()
            actions.addView(circleButton("more") { gameMenu() })
            left.addView(actions)
            bottom.addView(left, if (pt) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
            val c = box(LinearLayout.VERTICAL)
            card = c
            c.setPadding(dp(18), dp(14), dp(18), dp(14))
            c.background = surface(c, dp(22), 255)
            val cp = if (pt) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(dp(300), -2)
            if (pt) cp.topMargin = dp(10)
            bottom.addView(c, cp)
            p.addView(bottom)
            Fx.`in`(bottom, 120)
        }
        frame.setBackgroundColor(themeBgColor())
        mainFrame = frame
        DynamicIsland.attach(this, frame)
        setContentView(frame)
        Fx.`in`(top, 0)
        Fx.`in`(row?.parent as? View, 60)
        if (on("awake", false)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Fx.boostRefreshRate(window)
    }

    /** Kapsul kaca Game / Perpustakaan: thumb kaca meluncur dengan pegas dan melar saat berpindah. */
    fun tabPill(): View {
        val thumb = View(this)
        val tabsRef = ArrayList<TextView>()
        val f = object : DragPill(this) {
            private var hover = -1
            private fun cur(): Int = if (library) 1 else 0
            private fun hoverAt(x: Float): Int {
                for ((i, tb) in tabsRef.withIndex()) if (x < leftOf(tb) + tb.width) return i
                return tabsRef.lastIndex
            }
            private fun follow(x: Float) {
                if (tabsRef.isEmpty()) return
                val h = hoverAt(x)
                val tb = tabsRef[h]
                val w = tb.width.toFloat()
                val base = thumb.layoutParams.width.toFloat().coerceAtLeast(1f)
                val first = leftOf(tabsRef[0]).toFloat()
                val last = (leftOf(tabsRef.last()) + tabsRef.last().width).toFloat()
                thumb.scaleX = w / base * 1.06f
                thumb.translationX = (x - w / 2f).coerceIn(first, last - w)
                if (h != hover) {
                    hover = h
                    for ((i, t2) in tabsRef.withIndex()) {
                        t2.setTextColor(if (i == h) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt())
                        t2.typeface = font(if (i == h) 2 else 1)
                    }
                    Sfx.click()
                }
            }
            override fun dragStart(x: Float) {
                hover = cur()
                thumb.animate().cancel()
                thumb.scaleY = 1.1f
                follow(x)
            }
            override fun dragMove(x: Float) = follow(x)
            override fun dragEnd(x: Float, cancel: Boolean) {
                thumb.scaleY = 1f
                val target = if (cancel) cur() else hoverAt(x)
                if (target != cur()) {
                    lastIndX = thumb.translationX
                    lastIndW = thumb.layoutParams.width * thumb.scaleX
                    tabsRef[target].performClick()
                } else {
                    val tb = tabsRef[target]
                    thumb.animate().translationX(leftOf(tb).toFloat())
                        .scaleX(tb.width.toFloat() / thumb.layoutParams.width.toFloat().coerceAtLeast(1f))
                        .setDuration(380).setInterpolator(Fx.IOS_SPRING).start()
                    for ((i, t2) in tabsRef.withIndex()) {
                        t2.setTextColor(if (i == target) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt())
                        t2.typeface = font(if (i == target) 2 else 1)
                    }
                }
                hover = -1
            }
        }
        f.setPadding(dp(4), dp(4), dp(4), dp(4))
        f.background = liquid(26, 2, Lq.T_ROW)
        thumb.background = liquid(22, 1, 0x28FFFFFF)
        thumb.pivotX = 0f
        f.addView(thumb, FrameLayout.LayoutParams(dp(20), dp(44), Gravity.CENTER_VERTICAL or Gravity.START))
        val l = box(LinearLayout.HORIZONTAL)
        val a = tabText(t("Game", "Games"), !library) { if (library) open(false) }
        val b = tabText(t("Perpustakaan", "Library"), library) { if (!library) open(true) }
        tabsRef.add(a)
        tabsRef.add(b)
        l.addView(a)
        l.addView(b)
        f.addView(l)
        val target = if (library) b else a
        f.post {
            val toL = target.left.toFloat()
            val toW = target.width.toFloat()
            val lp = thumb.layoutParams as FrameLayout.LayoutParams
            lp.width = Math.max(1, target.width)
            lp.height = Math.max(dp(44), target.height)
            thumb.layoutParams = lp
            if (lastIndX >= 0f && (lastIndX != toL || lastIndW != toW)) {
                val fl = lastIndX
                val fw = lastIndW
                thumb.translationX = fl
                thumb.scaleX = fw / toW
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 520
                    interpolator = Fx.IOS_BOUNCE
                    addUpdateListener {
                        val t = it.animatedValue as Float
                        val ft = it.animatedFraction
                        val stretch = Math.sin(Math.PI * ft.coerceIn(0f, 1f)).toFloat() * dp(16)
                        val curL = fl + (toL - fl) * t
                        val curW = fw + (toW - fw) * t + stretch
                        thumb.translationX = curL - stretch / 2f
                        thumb.scaleX = curW / toW
                    }
                    start()
                }
            } else {
                thumb.translationX = toL
                thumb.scaleX = 1f
            }
            lastIndX = toL
            lastIndW = toW
        }
        return f
    }

    fun tabText(s: String, active: Boolean, c: View.OnClickListener): TextView {
        val v = text(s, 16, if (active) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt())
        v.typeface = font(if (active) 2 else 1)
        v.gravity = Gravity.CENTER
        v.setPadding(dp(tabPad()), 0, dp(tabPad()), 0)
        v.minHeight = dp(44)
        v.isFocusable = true
        v.setOnClickListener(c)
        Fx.press(v)
        v.setOnFocusChangeListener { x, has -> Fx.focus(x, has, 1.06f) }
        return v
    }

    fun chipButton(s: String, sel: Boolean, c: View.OnClickListener): View {
        val v = text(s, 15, if (sel) 0xFF111318.toInt() else TEXT)
        v.typeface = font(1)
        v.gravity = Gravity.CENTER
        v.setPadding(dp(20), 0, dp(20), 0)
        v.minHeight = dp(40)
        if (sel) {
            v.background = Lq.primary(dp(20).toFloat())
        } else v.background = surface(v, dp(20), 255)
        v.isFocusable = true
        v.setOnClickListener(c)
        Fx.press(v)
        v.setOnFocusChangeListener { x, has -> Fx.focus(x, has, 1.08f) }
        val p = LinearLayout.LayoutParams(-2, -2)
        p.rightMargin = dp(10)
        v.layoutParams = p
        return v
    }

    fun playButton(): View {
        val b = box(LinearLayout.HORIZONTAL)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(26), 0, dp(30), 0)
        b.background = Lq.primary(dp(26).toFloat())
        b.elevation = dp(6).toFloat()
        b.outlineSpotShadowColor = 0xFFFFFFFF.toInt()
        b.outlineAmbientShadowColor = 0x66FFFFFF
        val play = Ic("play")
        play.colorFilter = PorterDuffColorFilter(0xFF111318.toInt(), PorterDuff.Mode.SRC_IN)
        val i = ImageView(this)
        i.setImageDrawable(play)
        b.addView(i, LinearLayout.LayoutParams(dp(20), dp(20)))
        val nudge = ObjectAnimator.ofFloat(i, View.TRANSLATION_X, 0f, dp(4).toFloat())
        nudge.duration = 850
        nudge.repeatCount = ValueAnimator.INFINITE
        nudge.repeatMode = ValueAnimator.REVERSE
        nudge.start()
        val n = text(t("Mainkan", "Play"), 17, 0xFF111318.toInt())
        n.typeface = font(2)
        n.setPadding(dp(10), 0, 0, 0)
        b.addView(n)
        b.isFocusable = true
        b.setOnClickListener { play() }
        Fx.press(b)
        b.setOnFocusChangeListener { v, has ->
            Fx.focus(v, has, 1.08f)
            v.animate().translationZ(if (has) dp(18).toFloat() else 0f).setDuration(260).start()
        }
        return b
    }

    fun surface(host: View?, radPx: Int, alpha: Int): Drawable {
        if (isOriginal()) return solidCard(0xFF14161D.toInt(), 0xFF282C38.toInt(), radPx)
        val g = Lq.glass(radPx.toFloat(), resources.displayMetrics.density, 0, Lq.T_CARD)
        if (alpha < 255) g.alpha = alpha
        return g
    }

    fun circleButton(kind: String, c: View.OnClickListener): View {
        val b = icon(kind, c) as ImageButton
        b.setPadding(dp(12), dp(12), dp(12), dp(12))
        val g = surface(b, dp(23), 215)
        b.background = g
        b.layoutParams = margin(dp(46), dp(46))
        b.setOnFocusChangeListener { v, has ->
            Fx.focus(v, has, 1.14f)
            if (g is Liquid) Fx.glow(g, has, 215)
        }
        Fx.press(b)
        return b
    }

    fun actionTile(kind: String, label: String, c: View.OnClickListener): View {
        val a = box(LinearLayout.VERTICAL)
        a.gravity = Gravity.CENTER
        val g = surface(a, dp(if (isPort()) 20 else 22), 215)
        a.background = g
        a.clipToOutline = true
        val i = ImageView(this)
        i.setImageDrawable(Ic(kind))
        val icSz = dp(if (isPort()) 24 else 28)
        a.addView(i, LinearLayout.LayoutParams(icSz, icSz))
        val n = text(label, if (isPort()) 11 else 12, TEXT)
        n.setPadding(dp(4), dp(6), dp(4), 0)
        n.gravity = Gravity.CENTER
        n.maxLines = 2
        a.addView(n)
        a.isFocusable = true
        a.setOnClickListener(c)
        a.setOnFocusChangeListener { v, has ->
            Fx.focus(v, has, if (isPort()) 1.07f else 1.1f)
            if (g is Liquid) Fx.glow(g, has, 215)
        }
        Fx.press(a)
        val sz = if (isPort()) tile() else tile() * 3 / 4
        val p = margin(sz, sz)
        p.rightMargin = dp(if (isPort()) 12 else 16)
        p.gravity = Gravity.CENTER_VERTICAL
        a.layoutParams = p
        return a
    }

    /** Tombol kanan atas yang diperkecil: tambah, musik, pengaturan. */
    fun toggleOrient() {
        val next = if (isPort()) 1 else 0 // 0 = Portrait, 1 = Landscape (PC)
        pref.edit().putInt("orient", next).apply()
        val swap = Runnable {
            applyOrientation()
            build()
            if (Environment.isExternalStorageManager()) refresh()
            mainFrame?.let { mf ->
                mf.alpha = 0f
                mf.scaleX = 0.985f
                mf.scaleY = 0.985f
                mf.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(260).setInterpolator(Fx.IOS_SPRING).withLayer().start()
            }
        }
        val mf = mainFrame
        if (mf != null) {
            mf.animate().cancel()
            mf.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f)
                .setDuration(140).setInterpolator(Fx.IOS_EXIT).withLayer()
                .withEndAction(swap).start()
        } else {
            swap.run()
        }
    }

    fun addTools(p: LinearLayout) {
        val musicBtn = topButton("music") { music() }
        val orientBtn = topButton(if (isPort()) "landscape" else "portrait") { toggleOrient() }
        val gearBtn = rxlProfilePill { openSettings() }
        tutMusicBtn = musicBtn
        tutOrientBtn = orientBtn
        tutGearBtn = gearBtn
        val v = arrayOf(
            musicBtn,
            orientBtn,
            gearBtn
        )
        for (w in v) {
            p.addView(w)
            searchPeers.add(w)
        }
    }

    private fun rxlProfilePill(onClick: () -> Unit): View {
        val pill = box(LinearLayout.HORIZONTAL)
        pill.gravity = Gravity.CENTER_VERTICAL
        pill.setPadding(dp(8), dp(6), dp(12), dp(6))
        pill.background = liquid(19, 0, Lq.T_ROW)
        val ic = ImageView(this)
        ic.setImageResource(R.mipmap.ic_launcher_round)
        ic.scaleType = ImageView.ScaleType.CENTER_CROP
        pill.addView(ic, LinearLayout.LayoutParams(dp(24), dp(24)))
        val lbl = text("rXL", 12, TEXT)
        lbl.typeface = font(2)
        lbl.setPadding(dp(7), 0, 0, 0)
        pill.addView(lbl)
        pill.setOnClickListener {
            Sfx.click()
            onClick()
        }
        Fx.press(pill)
        val lp = LinearLayout.LayoutParams(-2, dp(38))
        lp.leftMargin = dp(8)
        pill.layoutParams = lp
        return pill
    }

    fun topButton(kind: String, c: View.OnClickListener): View {
        val b = icon(kind, c) as ImageButton
        b.setPadding(dp(10), dp(10), dp(10), dp(10))
        val g = surface(b, dp(20), 215)
        b.background = g
        val lp = LinearLayout.LayoutParams(dp(40), dp(40))
        lp.setMargins(0, 0, dp(6), 0)
        b.layoutParams = lp
        b.setOnFocusChangeListener { v, has ->
            Fx.focus(v, has, 1.14f)
            if (g is Liquid) Fx.glow(g, has, 215)
        }
        Fx.press(b)
        return b
    }

    fun fav(f: File): Boolean = pref.getBoolean("fav:${f.name}", false)

    fun tintFav() {
        val fb = favBtn ?: return
        val f = selected != null && fav(selected!!)
        fb.setImageDrawable(Ic(if (f) "starfill" else "star"))
        if (f) fb.setColorFilter(YELLOW) else fb.clearColorFilter()
    }

    fun toggleFav() {
        val sel = selected ?: return
        val now = !fav(sel)
        val ed = pref.edit()
        if (now) ed.putBoolean("fav:${sel.name}", true) else ed.remove("fav:${sel.name}")
        ed.apply()
        toast(if (now) t("Ditambahkan ke favorit", "Added to favorites") else t("Dihapus dari favorit", "Removed from favorites"))
        refresh()
        tintFav()
    }

    fun open(s: Boolean) {
        library = s
        val swap = Runnable {
            build()
            if (Environment.isExternalStorageManager()) refresh()
            mainFrame?.let { mf ->
                mf.alpha = 0f
                mf.translationY = dp(12).toFloat()
                mf.animate().alpha(1f).translationY(0f)
                    .setDuration(260).setInterpolator(Fx.IOS_SPRING).withLayer().start()
            }
        }
        val mf = mainFrame
        if (mf != null) {
            mf.animate().cancel()
            mf.animate().alpha(0f).translationY(-dp(8).toFloat())
                .setDuration(120).setInterpolator(Fx.IOS_EXIT).withLayer()
                .withEndAction(swap).start()
        } else {
            swap.run()
        }
    }

    fun tint(): Int = if (num("color") == 0) 0xFF34C759.toInt() else accent()

    fun mix(a: Int, b: Int, t: Float): Int {
        val r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t)
        val g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t)
        val bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t)
        return Color.rgb(r, g, bl)
    }

    fun iconSquare(ico: String, color: Int): View {
        val f = FrameLayout(this)
        val g = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(mix(color, 0xFFFFFFFF.toInt(), 0.28f), color)
        )
        g.cornerRadius = dp(10).toFloat()
        g.setStroke(dp(1), 0x33FFFFFF)
        f.background = g
        val iv = ImageView(this)
        iv.setImageDrawable(Ic(ico))
        f.addView(iv, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        return f
    }

    fun solidCard(bg: Int, stroke: Int, rad: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(bg)
        d.cornerRadius = rad.toFloat()
        d.setStroke(Math.max(1, dp(1)), stroke)
        return d
    }

    /** Kaca cair untuk kartu/tombol. Tema Original tetap datar. */
    fun liquid(radDp: Int, kind: Int = 0, tintCol: Int = 0): Drawable =
        if (isOriginal()) solidCard(0xFF14161D.toInt(), 0xFF282C38.toInt(), dp(radDp))
        else Lq.glass(dp(radDp).toFloat(), resources.displayMetrics.density, kind, tintCol)

    /** Latar layar penuh: aurora + sampul diburamkan. Tema Original: warna datar. */
    fun lqBackdrop(): View =
        if (isOriginal()) View(this).apply { setBackgroundColor(themeBgColor()) }
        else LiquidBackdrop(this, tint())

    fun openSettings() {
        val dlg = Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        panel = dlg
        dirty = false
        panelRoot = FrameLayout(this)
        panelRoot.setBackgroundColor(themeBgColor())
        panelRoot.addView(lqBackdrop(), FrameLayout.LayoutParams(-1, -1))
        panelRoot.isClickable = true
        val body = box(LinearLayout.VERTICAL)
        val ph = if (isPort()) 18 else 36
        body.setPadding(dp(ph), dp(16), dp(ph), 0)
        body.clipChildren = false

        // Desktop Game Launcher header: Back button inline beside Settings title
        val topBar = box(LinearLayout.HORIZONTAL)
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(0, dp(2), 0, dp(14))
        val back = ImageView(this)
        back.setImageDrawable(Ic("back"))
        back.setColorFilter(TEXT)
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.background = liquid(21, 0, Lq.T_ROW)
        back.setOnClickListener {
            Sfx.back()
            closeSettings()
        }
        Fx.press(back)
        topBar.addView(back, LinearLayout.LayoutParams(dp(42), dp(42)))

        val titleWrap = box(LinearLayout.VERTICAL)
        titleWrap.setPadding(dp(14), 0, 0, 0)
        val over = text("rX-LABS  ·  SYSTEM", 10, tint())
        over.typeface = font(2)
        over.letterSpacing = 0.14f
        titleWrap.addView(over)
        val h = text(t("Pengaturan", "Settings"), 23, TEXT)
        h.typeface = font(2)
        titleWrap.addView(h)
        topBar.addView(titleWrap, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(topBar)

        // Search pill bar (style Foto 1)
        val searchPill = box(LinearLayout.HORIZONTAL)
        searchPill.gravity = Gravity.CENTER_VERTICAL
        searchPill.background = liquid(21, 2, Lq.T_ROW)
        searchPill.setPadding(dp(12), dp(8), dp(12), dp(8))
        val sIc = ImageView(this)
        sIc.setImageDrawable(Ic("search"))
        sIc.setColorFilter(0xFF8A90A2.toInt())
        searchPill.addView(sIc, LinearLayout.LayoutParams(dp(18), dp(18)))
        val sEt = EditText(this)
        sEt.hint = t("Cari pengaturan", "Find a setting")
        sEt.setHintTextColor(0xFF7D8394.toInt())
        sEt.setTextColor(TEXT)
        sEt.textSize = 14f
        sEt.background = null
        sEt.isSingleLine = true
        sEt.setPadding(dp(10), 0, 0, 0)
        searchPill.addView(sEt, LinearLayout.LayoutParams(0, -2, 1f))
        val spl = LinearLayout.LayoutParams(-1, dp(42))
        spl.bottomMargin = dp(10)
        body.addView(searchPill, spl)

        val sv = ScrollView(this)
        sv.isVerticalScrollBarEnabled = false
        sv.clipToPadding = false
        secBox = box(LinearLayout.VERTICAL)
        secBox.setPadding(0, dp(2), 0, dp(30))
        Fx.smoothLayout(secBox)
        sv.addView(secBox)
        body.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        panelRoot.addView(body)

        val qHolder = arrayOf("")
        buildSettingsFiltered(true, "")
        sEt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(c: CharSequence?, st: Int, co: Int, af: Int) {}
            override fun onTextChanged(c: CharSequence?, st: Int, be: Int, co: Int) {
                qHolder[0] = c?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                buildSettingsFiltered(false, qHolder[0])
            }
            override fun afterTextChanged(e: Editable?) {}
        })

        dlg.setContentView(panelRoot)
        dlg.window?.setLayout(-1, -1)
        dlg.setOnDismissListener {
            if (dirty) {
                dirty = false
                reload()
            }
        }
        dlg.setOnKeyListener { _, k, e ->
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                closeSettings()
                return@setOnKeyListener true
            }
            false
        }
        dlg.show()
        immerse(dlg.window)
        Fx.sheetIn(panelRoot)
    }

    fun closeSettings() {
        val dlg = panel ?: return
        if (!dlg.isShowing) return
        Fx.sheetOut(panelRoot) { dlg.dismiss() }
    }


    private fun settingsIconBadge(iconName: String, bgColor: Int, fgColor: Int): View {
        val b = FrameLayout(this)
        b.background = liquid(9, 1, (bgColor and 0xFFFFFF) or 0x99000000.toInt())
        val iv = ImageView(this)
        iv.setImageDrawable(Ic(iconName))
        iv.setColorFilter(fgColor)
        b.addView(iv, FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
        return b
    }

    private fun settingsBadgeRow(
        grp: LinearLayout,
        iconName: String,
        titleStr: String,
        subStr: String?,
        rightStr: String?,
        dividerTop: Boolean,
        onClick: View.OnClickListener?
    ) {
        if (dividerTop) {
            val div = View(this)
            div.setBackgroundColor(Lq.DIV)
            val dvp = LinearLayout.LayoutParams(-1, 1)
            dvp.leftMargin = dp(58)
            grp.addView(div, dvp)
        }
        val r = box(LinearLayout.HORIZONTAL)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(14), dp(12), dp(14), dp(12))
        val badge = settingsIconBadge(iconName, 0xFF282C36.toInt(), 0xFFE6EAF2.toInt())
        r.addView(badge, LinearLayout.LayoutParams(dp(32), dp(32)))

        val txt = box(LinearLayout.VERTICAL)
        txt.setPadding(dp(12), 0, dp(8), 0)
        val tv = text(titleStr, 15, TEXT)
        tv.typeface = font(1)
        txt.addView(tv)
        if (!subStr.isNullOrEmpty()) {
            val sv = text(subStr, 12, 0xFF8A90A2.toInt())
            sv.isSingleLine = true
            sv.ellipsize = TextUtils.TruncateAt.END
            txt.addView(sv)
        }
        r.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))

        if (!rightStr.isNullOrEmpty()) {
            val rv = text(rightStr, 12, 0xFF8A90A2.toInt())
            rv.setPadding(0, 0, dp(6), 0)
            r.addView(rv)
        }
        val chev = text("›", 20, 0xFF6B7180.toInt())
        r.addView(chev)

        r.setOnClickListener { v ->
            Sfx.click()
            onClick?.onClick(v)
        }
        Fx.pressFlat(r)
        grp.addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    private fun settingsGroupCard(headerTitle: String?): LinearLayout {
        if (!headerTitle.isNullOrEmpty()) {
            val sh = text(headerTitle, 12, 0xFF8A90A2.toInt())
            sh.typeface = font(1)
            sh.setPadding(dp(6), if (secBox.childCount == 0) dp(4) else dp(16), 0, dp(7))
            secBox.addView(sh)
        }
        val grp = box(LinearLayout.VERTICAL)
        grp.background = liquid(18, 0, Lq.T_ROW)
        grp.clipToOutline = true
        grp.setPadding(0, dp(2), 0, dp(2))
        val lp = LinearLayout.LayoutParams(-1, -2)
        if (headerTitle.isNullOrEmpty()) lp.topMargin = dp(14)
        secBox.addView(grp, lp)
        return grp
    }

    private fun matchSetting(q: String?, a: String?, b: String?): Boolean {
        if (q.isNullOrEmpty()) return true
        return (a != null && a.lowercase(Locale.ROOT).contains(q)) ||
            (b != null && b.lowercase(Locale.ROOT).contains(q))
    }


    fun buildSettingsFiltered(animate: Boolean, q: String) {
        secBox.removeAllViews()
        val langName = if (pref.getInt("lang", 1) == 1) "English" else "Indonesia"
        val showLang = matchSetting(q, t("Bahasa", "Language"), "language indonesia english bahasa")
        val showInfo = matchSetting(q, "rXL info", "version versi about tentang rxlabs")

        fun glassCard(iconKind: String, titleTxt: String, subTxt: String, onClick: () -> Unit): LinearLayout {
            val card = box(LinearLayout.HORIZONTAL)
            card.gravity = Gravity.CENTER_VERTICAL
            card.setPadding(dp(18), dp(18), dp(18), dp(18))
            card.background = liquid(18, 0, Lq.T_ROW)
            card.clipToOutline = true
            val icWrap = FrameLayout(this)
            icWrap.background = liquid(12, 1)
            val iv = ImageView(this)
            iv.setImageDrawable(Ic(iconKind))
            iv.setColorFilter(TEXT)
            icWrap.addView(iv, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            card.addView(icWrap, LinearLayout.LayoutParams(dp(44), dp(44)))

            val col = box(LinearLayout.VERTICAL)
            col.setPadding(dp(14), 0, 0, 0)
            val tTv = text(titleTxt, 15, TEXT)
            tTv.typeface = font(2)
            col.addView(tTv)
            val sTv = text(subTxt, 12, 0xFF9AA7BD.toInt())
            sTv.typeface = font(1)
            col.addView(sTv)
            card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

            card.setOnClickListener {
                Sfx.click()
                onClick()
            }
            Fx.press(card)
            return card
        }

        val grid = box(if (isPort()) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL)
        if (showLang) {
            val cLang = glassCard(
                "globe",
                t("Bahasa", "Language"),
                t("Bahasa tampilan: $langName", "Interface language: $langName")
            ) {
                ios(t("Bahasa", "Language"), null, arrayOf("Indonesia", "English")) { idx ->
                    pref.edit().putInt("lang", idx).apply()
                    dirty = true
                    buildSettingsFiltered(false, q)
                }
            }
            val lp = LinearLayout.LayoutParams(if (isPort()) -1 else 0, -2, if (isPort()) 0f else 1f)
            if (isPort()) lp.bottomMargin = dp(10) else if (showInfo) lp.rightMargin = dp(12)
            grid.addView(cLang, lp)
        }
        if (showInfo) {
            val cInfo = glassCard(
                "info",
                "rXL info",
                t("Game Space & Virtual Engine", "Game Space & Virtual Engine")
            ) {
                message("rXL", t("Versi 1.0\nGame Space & Virtual Engine\nFolder: ", "Version 1.0\nGame Space & Virtual Engine\nFolder: ") + root.path)
            }
            val lp = LinearLayout.LayoutParams(if (isPort()) -1 else 0, -2, if (isPort()) 0f else 1f)
            grid.addView(cInfo, lp)
        }
        secBox.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val showMulti = matchSetting(q, "Multi App", "multi app clone parallel virtual dual space akun ganda")
        if (showMulti) {
            val mulGrp = settingsGroupCard("MULTI APP")
            settingsBadgeRow(
                mulGrp,
                "grid",
                "Multi App",
                t("Clone app & jalankan banyak app virtual", "Clone apps & run many virtual apps"),
                if (VBox.isAvailable()) "ON" else "OFF",
                false
            ) {
                MultiApp.show(this)
            }
        }

        val showEnv = matchSetting(q, t("Lingkungan", "Environment"), "environment lingkungan shizuku root adb shell")
        if (showEnv) {
            val envGrp = settingsGroupCard(t("LINGKUNGAN", "ENVIRONMENT"))
            val curEnv = pref.getString("env", "shizuku") ?: "shizuku"
            val envName = if (curEnv == "root") "Root" else "Shizuku"
            val envOk = GameCfg.envReady(pref)
            settingsBadgeRow(
                envGrp,
                "bolt",
                "Activation Center",
                if (envOk) t("Aktif · dipakai untuk pengaturan game & Pixel Labs", "Active · used for game settings & Pixel Labs")
                else t("Belum aktif · jalankan $envName lalu coba lagi", "Not active · start $envName and try again"),
                envName,
                false
            ) {
                ActivationCenter.show(this) { runOnUiThread { buildSettingsFiltered(false, q) } }
            }
        }

        val showSound = matchSetting(q, t("Suara & Ambient", "Sound & Ambient"), "sound ambient musik audio sfx")
        if (showSound) {
            val sndGrp = settingsGroupCard(t("SUARA & AMBIENT", "SOUND & AMBIENT"))
            val sfxOn = pref.getBoolean("sfx", true)
            settingsBadgeRow(
                sndGrp,
                "music",
                t("Efek Suara & Ambient", "Sound Effects & Ambient"),
                if (sfxOn) t("Aktif", "Enabled") else t("Nonaktif", "Muted"),
                if (sfxOn) "ON" else "OFF",
                false
            ) {
                val next = !pref.getBoolean("sfx", true)
                pref.edit().putBoolean("sfx", next).apply()
                if (next) Sfx.startAmbient() else Sfx.stopAmbient()
                buildSettingsFiltered(false, q)
            }
        }

        if (animate) {
            for (k in 0 until secBox.childCount) Fx.`in`(secBox.getChildAt(k), 25 * Math.min(k, 8))
        }
    }







    @Throws(IOException::class)
    fun copyDirCount(src: File, dst: File): Int {
        var n = 0
        if (src.isDirectory) {
            dst.mkdirs()
            val children = src.listFiles()
            if (children != null) {
                for (c in children) n += copyDirCount(c, File(dst, c.name))
            }
            return n
        }
        dst.parentFile?.mkdirs()
        FileInputStream(src).use { inp ->
            FileOutputStream(dst).use { out ->
                copy(inp, out)
            }
        }
        return 1
    }

    fun dirSizeBytes(f: File?): Long {
        if (f == null || !f.exists()) return 0L
        if (f.isFile) return f.length()
        var s = 0L
        val ch = f.listFiles()
        if (ch != null) for (c in ch) s += dirSizeBytes(c)
        return s
    }




    fun applyAmbientGlow(art: Drawable?) {
        if (card == null || art == null) return
        THUMB_EXEC.execute {
            try {
                val s = 12
                val bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                val c = Canvas(bm)
                val old = art.copyBounds()
                art.setBounds(0, 0, s, s)
                art.draw(c)
                art.bounds = old
                var r = 0L
                var g = 0L
                var b = 0L
                var n = 0L
                for (y in 0 until s) {
                    for (x in 0 until s) {
                        val px = bm.getPixel(x, y)
                        if (Color.alpha(px) < 128) continue
                        r += Color.red(px)
                        g += Color.green(px)
                        b += Color.blue(px)
                        n++
                    }
                }
                bm.recycle()
                if (n == 0L) return@execute
                val hsv = FloatArray(3)
                Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (b / n).toInt(), hsv)
                hsv[1] = Math.min(hsv[1], 0.55f)
                hsv[2] = Math.min(hsv[2], 0.42f)
                val glow = Color.HSVToColor(hsv)
                runOnUiThread {
                    card?.background = liquid(22, 0, (glow and 0x00FFFFFF) or 0x44000000)
                }
            } catch (_: Throwable) {
            }
        }
    }



    fun deleteTreeSimple(f: File?) {
        if (f == null || !f.exists()) return
        if (f.isDirectory) {
            val ch = f.listFiles()
            if (ch != null) for (c in ch) deleteTreeSimple(c)
        }
        f.delete()
    }


    fun group(name: String): LinearLayout {
        val h = text(name, 12, 0xFF8A90A2.toInt())
        h.typeface = font(1)
        h.letterSpacing = 0.06f
        h.setPadding(dp(4), if (secBox.childCount == 0) dp(6) else dp(20), 0, dp(8))
        secBox.addView(h)
        val g = box(LinearLayout.VERTICAL)
        g.background = liquid(18, 0, Lq.T_ROW)
        g.clipToOutline = true
        g.setPadding(0, dp(2), 0, dp(2))
        secBox.addView(g, LinearLayout.LayoutParams(-1, -2))
        return g
    }

    fun rowBase(g: LinearLayout, ico: String?, color: Int, name: String, sub: String?): LinearLayout {
        if (g.childCount > 0) {
            val sep = View(this)
            sep.setBackgroundColor(Lq.DIV)
            val sp = LinearLayout.LayoutParams(-1, 1)
            sp.leftMargin = dp(if (ico != null) 66 else 16)
            sp.rightMargin = if (ico != null) 0 else dp(16)
            g.addView(sep, sp)
        }
        val r = box(LinearLayout.HORIZONTAL)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(16), dp(12), dp(16), dp(12))
        r.minimumHeight = dp(if (ico != null) 62 else 52)
        if (ico != null) {
            val ip = LinearLayout.LayoutParams(dp(34), dp(34))
            ip.rightMargin = dp(16)
            r.addView(iconSquare(ico, color), ip)
        }
        val words = box(LinearLayout.VERTICAL)
        val n = text(name, 15, TEXT)
        n.typeface = font(1)
        words.addView(n)
        if (sub != null) {
            val sb = text(sub, 12, DIM)
            sb.setPadding(0, dp(2), 0, 0)
            words.addView(sb)
        }
        r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        g.addView(r, LinearLayout.LayoutParams(-1, -2))
        return r
    }

    fun rowFocus(r: View) {
        val hl = Lq.hilite(dp(20).toFloat())
        val ins = InsetDrawable(hl, dp(6), dp(2), dp(6), dp(2))
        r.isFocusable = true
        r.setOnFocusChangeListener { v, has ->
            if (has) Sfx.tick()
            v.background = if (has) ins else null
        }
    }

    fun linkRow(g: LinearLayout, ico: String?, color: Int, name: String, sub: String?, c: View.OnClickListener) {
        val r = rowBase(g, ico, color, name, sub)
        val chev = ImageView(this)
        chev.setImageDrawable(Ic("chev"))
        chev.alpha = 0.55f
        r.addView(chev, LinearLayout.LayoutParams(dp(18), dp(18)))
        rowFocus(r)
        r.setOnClickListener(c)
        Fx.pressFlat(r)
    }

    fun reload() {
        applyOrientation()
        build()
        if (Environment.isExternalStorageManager()) refresh()
    }

    override fun onDestroy() {
        if (!MusicService.isPlaying && !MusicService.isLoading) {
            stopService(Intent(this, MusicService::class.java))
            DynamicIsland.setGameOverlay(this, false)
        }
        super.onDestroy()
    }

    override fun onPause() {
        Sfx.stopAmbient()
        if (MusicService.currentTrack() != null) {
            DynamicIsland.setGameOverlay(this, true)
        }
        lastPauseMs = System.currentTimeMillis()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        DynamicIsland.setGameOverlay(this, false)
        Sfx.startAmbient()
        if (!inApp) return
        autoRequestShizukuSilently()
        val ptPkg = pref.getString("playtime:pkg", null)
        val ptStart = pref.getLong("playtime:start", 0L)
        if (ptPkg != null && ptStart > 0L) {
            val deltaSec = Math.max(0L, (System.currentTimeMillis() - ptStart) / 1000L)
            if (deltaSec in 5L until 86400L) {
                pref.edit().putLong("pt:$ptPkg", pref.getLong("pt:$ptPkg", 0L) + deltaSec).apply()
            }
            pref.edit().remove("playtime:pkg").remove("playtime:start").apply()
        }
        GameCfg.restoreIfNeeded(this)
        Thread { Libs.restore(pref) }.start()
        val back = pref.getString("mods:pkg", null)
        if (back != null) {
            pref.edit().remove("mods:pkg").apply()
            Thread { runMods(back, "restore.sh") }.start()
        }
        if (!Environment.isExternalStorageManager()) {
            title.text = t("Izinkan akses file dulu", "Allow file access first")
            info.text = t("Tekan Import Game untuk memberi izin.", "Tap Import Game to grant it.")
            row?.removeAllViews()
            actionTiles()
            return
        }
        val fresh = VBox.isFreshInstall(this)
        VBox.resetIfFresh(this, dump, root)
        if (!fresh) migrate()
        apkDir.mkdirs()
        refresh()
    }

    /** Pindahkan isi folder lama (rXLauncher/apk, covers, background.img) ke rXLauncher/.dump. */
    fun migrate() {
        try {
            dump.mkdirs()
            File(dump, ".nomedia").createNewFile()
            val oldDump = File(root, ".dump")
            if (oldDump.isDirectory) moveInto(oldDump, dump)
            moveInto(File(root, "apk"), apkDir)
            moveInto(File(root, "covers"), File(dump, "covers"))
            val old = File(root, "background.img")
            if (old.isFile && !bgFile().exists()) moveFileCross(old, bgFile())
        } catch (_: Exception) {
        }
    }

    fun moveFileCross(src: File, dst: File) {
        if (src.renameTo(dst)) return
        try {
            FileInputStream(src).use { inp ->
                FileOutputStream(dst).use { out ->
                    copy(inp, out)
                }
            }
            src.delete()
        } catch (_: Exception) {
        }
    }

    fun moveInto(from: File, to: File) {
        if (!from.isDirectory) return
        to.mkdirs()
        val fs = from.listFiles()
        if (fs != null) for (f in fs) {
            val dest = File(to, f.name)
            if (f.isDirectory) moveInto(f, dest)
            else if (!dest.exists()) moveFileCross(f, dest)
            else f.delete()
        }
        from.delete()
    }

    fun refresh() {
        val r = row ?: return
        r.removeAllViews()
        chips?.let {
            it.removeAllViews()
            card?.visibility = View.INVISIBLE
            info.text = ""
        }
        Sfx.mute(400) // fokus otomatis setelah memuat ulang daftar tidak berbunyi
        val last = selected?.name ?: ""
        if (background() == null) setBackdrop(null, false)
        selected = null
        title.text = if (query.isEmpty()) t("Belum ada game", "No games yet") else t("Tidak ditemukan", "Not found")
        info.text = t("Tekan Import Game, atau kosongkan pencarian.", "Tap Import Game, or clear the search.")
        val rawFiles = apkDir.listFiles { _, n -> n.endsWith(".apk") }
        if (rawFiles == null) {
            actionTiles()
            return
        }
        // game terpasang (file penanda 0 byte) yang sudah dihapus dari HP ikut dihapus dari daftar
        val alive = ArrayList<File>()
        for (f in rawFiles) {
            if (f.length() == 0L && parse(f) == null) dropFiles(f)
            else alive.add(f)
        }
        val files = alive.toTypedArray()
        Arrays.sort(files)
        val sm = num("sort")
        when (sm) {
            0 -> Arrays.sort(files) { x, y -> java.lang.Long.compare(pref.getLong(y.name, 0), pref.getLong(x.name, 0)) }
            1 -> Arrays.sort(files) { x, y ->
                val py = parse(y)?.packageName ?: ""
                val px = parse(x)?.packageName ?: ""
                Integer.compare(pref.getInt("plays:$py", 0), pref.getInt("plays:$px", 0))
            }
            3 -> Arrays.sort(files) { x, y -> java.lang.Long.compare(apkOf(y).length(), apkOf(x).length()) }
        }
        Arrays.sort(files) { x, y -> java.lang.Boolean.compare(fav(y), fav(x)) } // favorit di depan, urutan lain tetap
        var first: File? = null
        shown.clear()
        var idx = 0
        for (f in files) {
            val p = parse(f)
            val name = label(p, f)
            if (!name.lowercase(Locale.ROOT).contains(query.lowercase(Locale.ROOT))) continue
            val flt = if (library) filterIdx() else 0
            if (flt == 1 && !abi(f).contains("64")) continue
            if (flt == 2 && !abi(f).contains("32")) continue
            if (flt == 3 && !fav(f)) continue
            val qf = num("qfilter")
            if (qf == 1 && !fav(f)) continue
            if (qf == 2 && (p == null || !VBox.shouldUseVirtual(pref, root, p.packageName))) continue
            if (qf == 3 && p != null && VBox.shouldUseVirtual(pref, root, p.packageName)) continue
            if (first == null) first = f
            shown.add(f.name)
            val tile = FrameLayout(this)
            val base = GradientDrawable()
            base.setColor(0xFF141418.toInt())
            val crad = dp(if (isPort()) 20 else 24)
            base.cornerRadius = crad.toFloat()
            tile.background = base
            tile.clipToOutline = true
            tile.elevation = dp(5).toFloat()
            tile.outlineSpotShadowColor = 0xFFFFFFFF.toInt()
            tile.outlineAmbientShadowColor = 0x55FFFFFF
            val rimG = Lq.glass(crad.toFloat(), resources.displayMetrics.density, 0).rimOnly()
            rimG.alpha = 120
            tile.foreground = rimG

            tile.alpha = 0.86f
            tile.isFocusable = true
            tile.isFocusableInTouchMode = true
            val art = ImageView(this)
            art.scaleType = ImageView.ScaleType.CENTER_CROP
            val aKey = f.name
            art.tag = aKey
            val cachedArt = artCache[aKey]
            if (cachedArt != null) {
                art.setImageDrawable(cachedArt)
            } else {
                THUMB_EXEC.execute {
                    var loaded = cover(f)
                    if (loaded == null && p != null) loaded = appIcon(p)
                    if (loaded != null) {
                        artCache[aKey] = loaded
                        val finalArt = loaded
                        runOnUiThread {
                            if (aKey == art.tag) art.setImageDrawable(finalArt)
                        }
                    }
                }
            }
            tile.addView(art, FrameLayout.LayoutParams(-1, -1))
            if (fav(f)) {
                val star = ImageView(this)
                star.setImageDrawable(Ic("starfill"))
                star.setColorFilter(YELLOW)
                val sl = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.END)
                sl.setMargins(0, dp(8), dp(8), 0)
                tile.addView(star, sl)
            }
            val ring = GradientDrawable() // cincin putih penanda fokus
            ring.cornerRadius = crad.toFloat()
            ring.setStroke(dp(3), 0xFFFFFFFF.toInt())
            ring.alpha = 0
            val fsc = if (isPort()) 1.07f else 1.14f
            tile.setOnClickListener { v ->
                if (selected != null && selected == f) {
                    play()
                } else {
                    v.requestFocus()
                    select(f)
                }
            }
            tile.setOnLongClickListener { v ->
                v.requestFocus()
                select(f)
                gameMenu()
                true
            }
            tile.setOnFocusChangeListener { v, has ->
                if (has) select(f)
                Fx.focus(v, has, fsc)
                tile.foreground = if (has) ring else rimG
                if (has) Fx.glow(ring, true, 0)
                else ring.alpha = 0
                v.animate().alpha(if (has) 1f else 0.86f).translationZ(if (has) dp(20).toFloat() else 0f).start()
            }
            Fx.press(tile, fsc)
            val tp = margin(tile(), tile())
            tp.rightMargin = dp(if (isPort()) 12 else 18)
            r.addView(tile, tp)
            Fx.pop(tile, 60 + 45 * Math.min(idx++, 8), 0.86f)
            if (f.name == last) first = f
        }
        actionTiles()
        if (first != null) {
            select(first)
            if (!searching) {
                for (i in shown.indices) {
                    if (shown[i] == first.name) r.getChildAt(i)?.requestFocus()
                }
            }
        }
    }

    fun actionTiles() {
        if (library) return
        val r = row ?: return
        val addTile = actionTile("plus", t("Import Game", "Import Game")) {
            pref.edit().putBoolean("tutDone", true).apply()
            addMenu()
        }
        tutorialTarget = addTile
        r.addView(addTile)
        r.addView(actionTile("grid", t("Perpustakaan", "Library")) { if (storageOk()) open(true) })
    }

    fun tile(): Int {
        if (isPort()) return dp(intArrayOf(86, 74, 98)[num("size")])
        return dp(intArrayOf(128, 104, 148)[num("size")])
    }

    fun coverFile(apk: String): File = File(dump, "covers/$apk.img")

    fun cover(apk: File): Drawable? {
        val f = coverFile(apk.name)
        if (!f.isFile || f.length() <= 0L) return null
        val path = f.path
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0) return null
        o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 500)
        o.inJustDecodeBounds = false
        val bm = BitmapFactory.decodeFile(path, o)
        return if (bm == null) null else BitmapDrawable(resources, bm)
    }

    /** Galeri: pemilih foto sistem (Android 13+), atau galeri HP di versi lama. */
    fun pickImage(req: Int) {
        val i = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES)
        } else {
            Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        }
        try {
            startActivityForResult(i, req)
        } catch (_: ActivityNotFoundException) {
            startActivityForResult(
                Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),
                req
            )
        }
    }

    /** Satu tombol: ubah atau kembalikan cover game terpilih, ubah atau kembalikan background semua game. */
    fun imageMenu() {
        val sel = selected ?: return
        val names = ArrayList<String>()
        val acts = ArrayList<Runnable>()
        names.add(t("Ubah cover game", "Change game cover")); acts.add(Runnable { pickCover() })
        names.add(t("Ubah background", "Change background")); acts.add(Runnable { pickBackground() })
        if (coverFile(sel.name).isFile) {
            names.add(t("Kembalikan cover bawaan", "Reset cover")); acts.add(Runnable { resetCover() })
        }
        if (bgFile().isFile) {
            names.add(t("Kembalikan background bawaan", "Reset background")); acts.add(Runnable { resetBackground() })
        }
        ios(t("Cover & background", "Cover & background"), title.text.toString(), names.toTypedArray()) { n ->
            acts[n].run()
        }
    }

    fun resetCover() {
        val sel = selected ?: return
        coverFile(sel.name).delete()
        artCache.remove(sel.name)
        refresh()
        toast(t("Cover dikembalikan ke bawaan", "Cover reset to default"))
    }

    fun pickCover() {
        val sel = selected ?: return
        pref.edit().putString("coverFor", sel.name).apply()
        pickImage(2)
    }

    fun pickBackground() {
        pickImage(5)
    }

    fun resetBackground() {
        bgFile().delete()
        bgBmp = null
        bgMod = -1
        refresh()
        toast(t("Background dikembalikan ke bawaan", "Background reset to default"))
    }

    var bgBmp: Bitmap? = null
    var bgMod = -1L

    /** Background pilihan pengguna (rXLauncher/.dump/background.img) untuk semua game, atau null. */
    fun background(): Drawable? {
        val f = bgFile()
        if (!f.isFile) {
            bgBmp = null
            bgMod = -1
            return null
        }
        if (bgBmp == null || bgMod != f.lastModified()) {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0) return null
            o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 1600)
            o.inJustDecodeBounds = false
            bgBmp = BitmapFactory.decodeFile(f.path, o)
            bgMod = f.lastModified()
        }
        val bmp = bgBmp ?: return null
        return BitmapDrawable(resources, bmp)
    }

    val shown: MutableList<String> = ArrayList()

    fun round(d: AlertDialog) {
        d.window?.let {
            it.setBackgroundDrawable(liquid(22, 0, Lq.T_SHEET))
            blurBehind(it)
            it.setDimAmount(0.75f)
        }
    }

    fun icon(kind: String, c: View.OnClickListener): View {
        val b = ImageButton(this)
        b.setImageDrawable(Ic(kind))
        b.scaleType = ImageView.ScaleType.FIT_CENTER
        b.setPadding(dp(11), dp(11), dp(11), dp(11))
        b.background = null
        b.contentDescription = kind
        b.setOnClickListener(c)
        b.setOnFocusChangeListener { v, has -> v.background = if (has) Lq.hilite(dp(18).toFloat()) else null }
        b.layoutParams = margin(dp(44), dp(44))
        return b
    }

    fun addMenu() {
        addInstalled()
    }

    /** Pemilih layar penuh: centang banyak aplikasi terpasang lalu Lanjut. */
    fun addInstalled() {
        if (!Environment.isExternalStorageManager()) {
            pick()
            return
        }
        val apps = ArrayList<ApplicationInfo>()
        val names = ArrayList<String>()
        val art = ArrayList<Drawable>()
        val picked = LinkedHashSet<Int>()

        val d = Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        d.window?.attributes?.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        val r = box(LinearLayout.VERTICAL)
        r.setPadding(dp(if (isPort()) 16 else 40), dp(14), dp(if (isPort()) 16 else 40), 0)

        val head = box(LinearLayout.HORIZONTAL)
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(circleButton("back") { Fx.sheetOut(r) { d.dismiss() } })
        val h = text(t("Tambah game", "Add games"), 22, TEXT)
        h.typeface = font(2)
        h.setPadding(dp(8), 0, 0, 0)
        head.addView(h, LinearLayout.LayoutParams(0, -2, 1f))
        val next = text(t("Lanjut", "Next"), 16, 0xFF111318.toInt())
        next.typeface = font(2)
        next.gravity = Gravity.CENTER
        next.background = Lq.primary(dp(23).toFloat())
        next.isFocusable = true
        next.isEnabled = false
        next.alpha = 0.35f
        Fx.press(next)
        head.addView(next, LinearLayout.LayoutParams(dp(150), dp(46)))
        r.addView(head)

        val grid = GridView(this)
        grid.numColumns = GridView.AUTO_FIT
        grid.columnWidth = dp(112)
        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.verticalSpacing = dp(10)
        grid.horizontalSpacing = dp(10)
        grid.setPadding(0, dp(16), 0, dp(20))
        grid.clipToPadding = false
        grid.isVerticalScrollBarEnabled = false
        grid.selector = ColorDrawable(0x22FFFFFF)
        val ad = object : BaseAdapter() {
            override fun getCount(): Int = apps.size
            override fun getItem(i: Int): Any = apps[i]
            override fun getItemId(i: Int): Long = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
                val isOn = picked.contains(i)
                val cell: FrameLayout
                val iv: ImageView
                val n: TextView
                val mark: FrameLayout
                val bg: GradientDrawable
                if (old is FrameLayout && old.tag is Array<*>) {
                    cell = old
                    val vh = cell.tag as Array<*>
                    bg = vh[0] as GradientDrawable
                    iv = vh[1] as ImageView
                    n = vh[2] as TextView
                    mark = vh[3] as FrameLayout
                } else {
                    cell = FrameLayout(this@MainActivity)
                    bg = GradientDrawable()
                    bg.cornerRadius = dp(18).toFloat()
                    cell.background = bg
                    val col = box(LinearLayout.VERTICAL)
                    col.gravity = Gravity.CENTER_HORIZONTAL
                    col.setPadding(dp(8), dp(14), dp(8), dp(10))
                    iv = ImageView(this@MainActivity)
                    col.addView(iv, LinearLayout.LayoutParams(dp(54), dp(54)))
                    n = text("", 12, TEXT)
                    n.gravity = Gravity.CENTER
                    n.maxLines = 1
                    n.ellipsize = TextUtils.TruncateAt.END
                    n.setPadding(0, dp(8), 0, 0)
                    col.addView(n, LinearLayout.LayoutParams(-1, -2))
                    cell.addView(col)
                    mark = FrameLayout(this@MainActivity)
                    val md = GradientDrawable()
                    md.shape = GradientDrawable.OVAL
                    md.setColor(BLUE)
                    mark.background = md
                    val c = ImageView(this@MainActivity)
                    c.setImageDrawable(Ic("check"))
                    mark.addView(c, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                    val mp = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.END)
                    mp.setMargins(0, dp(8), dp(8), 0)
                    cell.addView(mark, mp)
                    cell.tag = arrayOf<Any>(bg, iv, n, mark)
                }
                cell.background = if (isOn) liquid(18, 1, Lq.T_ON) else liquid(18, 2, Lq.T_ROW)
                iv.setImageDrawable(art[i])
                n.text = names[i]
                mark.visibility = if (isOn) View.VISIBLE else View.GONE
                return cell
            }
        }
        grid.adapter = ad
        grid.setOnItemClickListener { _, _, i, _ ->
            if (!picked.remove(i)) picked.add(i)
            next.isEnabled = picked.isNotEmpty()
            next.alpha = if (picked.isEmpty()) 0.35f else 1f
            next.text = t("Lanjut", "Next") + if (picked.isEmpty()) "" else " (${picked.size})"
            ad.notifyDataSetChanged()
        }
        r.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))

        next.setOnClickListener {
            Fx.sheetOut(r) { d.dismiss() }
            toast(t("Menambahkan game...", "Adding games..."))
            val chosen = ArrayList<ApplicationInfo>()
            for (i in picked) chosen.add(apps[i])
            Thread {
                var failed = 0
                apkDir.mkdirs()
                for (a in chosen) {
                    try {
                        // game terpasang: cukup penanda kosong <package>.apk, tanpa salin
                        FileOutputStream(File(apkDir, "${a.packageName}.apk")).close()
                        wipe(splits(a.packageName))
                    } catch (_: IOException) {
                        failed++
                    }
                }
                val bad = failed
                runOnUiThread {
                    if (bad > 0) toast(bad.toString() + t(" game gagal ditambahkan", " games could not be added"))
                    refresh()
                }
            }.start()
        }
        val pickHolder = FrameLayout(this)
        pickHolder.setBackgroundColor(themeBgColor())
        pickHolder.addView(lqBackdrop(), FrameLayout.LayoutParams(-1, -1))
        pickHolder.addView(r, FrameLayout.LayoutParams(-1, -1))
        pickHolder.setOnApplyWindowInsetsListener { v, ins ->
            r.setPadding(r.paddingLeft, ins.safeTop(v) + dp(14), r.paddingRight, r.paddingBottom)
            ins
        }
        d.setContentView(pickHolder)
        d.setOnKeyListener { _, k, e ->
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                Fx.sheetOut(r) { d.dismiss() }
                return@setOnKeyListener true
            }
            false
        }
        d.show()
        immerse(d.window)
        Fx.sheetIn(r)
        Fx.`in`(grid, 80)
        Thread {
            val pm = packageManager
            val tmpApps = ArrayList<ApplicationInfo>()
            val seen = HashSet<String>()
            seen.add(packageName)
            val have = apkDir.list { _, nm -> nm.endsWith(".apk") }
            if (have != null) for (nm in have) seen.add(nm.substring(0, nm.length - 4))
            val found = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            Collections.sort(found, ResolveInfo.DisplayNameComparator(pm))
            for (ri in found) {
                if (seen.add(ri.activityInfo.packageName)) tmpApps.add(ri.activityInfo.applicationInfo)
            }
            val tmpNames = ArrayList<String>(tmpApps.size)
            val tmpArt = ArrayList<Drawable>(tmpApps.size)
            for (ai in tmpApps) {
                tmpNames.add(ai.loadLabel(pm).toString())
                tmpArt.add(ai.loadIcon(pm))
            }
            runOnUiThread {
                if (!d.isShowing) return@runOnUiThread
                apps.addAll(tmpApps)
                names.addAll(tmpNames)
                art.addAll(tmpArt)
                ad.notifyDataSetChanged()
            }
        }.start()
    }

    /** Pop-up game: baris ikon (favorit, cover & background, konfigurasi, hapus). */
    fun gameMenu() {
        val target = selected ?: return
        val p = parse(target)
        val fv = fav(target)
        val d = arrayOfNulls<Dialog>(1)

        // True iOS frosted glass card (dead-center)
        val c = box(LinearLayout.VERTICAL)
        c.background = liquid(28, 0, Lq.T_SHEET)
        c.elevation = dp(24).toFloat()
        c.setPadding(dp(22), dp(18), dp(22), dp(20))

        // Header: ikon game bulat + nama game bold
        val head = box(LinearLayout.HORIZONTAL)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(0, 0, 0, dp(18))

        val gIcon = ImageView(this)
        gIcon.scaleType = ImageView.ScaleType.CENTER_CROP
        gIcon.clipToOutline = true
        gIcon.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, dp(11).toFloat())
            }
        }
        val icArt = if (p != null) appIcon(p) else null
        if (icArt != null) gIcon.setImageDrawable(icArt)
        val gicLp = LinearLayout.LayoutParams(dp(38), dp(38))
        gicLp.rightMargin = dp(12)
        head.addView(gIcon, gicLp)

        val gt = text(title.text.toString(), 18, TEXT)
        gt.typeface = font(2)
        gt.isSingleLine = true
        gt.ellipsize = TextUtils.TruncateAt.END
        head.addView(gt, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(head)

        // Baris 4 tombol ikon bulat gaya iOS glass
        val acts = arrayOf(
            Runnable { toggleFav() },
            Runnable { imageMenu() },
            Runnable { gameConfig() },
            Runnable { remove() }
        )
        val kinds = arrayOf(if (fv) "starfill" else "star", "image", "sliders", "trash")
        val descs = arrayOf(
            if (fv) t("Hapus dari Favorit", "Remove from Favorites") else t("Tambah ke Favorit", "Add to Favorites"),
            t("Cover & Background", "Cover & Background"),
            t("Pengaturan Game", "Game Settings"),
            t("Hapus dari Daftar", "Remove from Library")
        )
        val tints = intArrayOf(if (fv) YELLOW else TEXT, TEXT, TEXT, 0xFFFF5A5F.toInt())

        val iconRow = box(LinearLayout.HORIZONTAL)
        iconRow.gravity = Gravity.CENTER
        val animBtns = arrayOfNulls<View>(kinds.size)
        for (k in kinds.indices) {
            val act = acts[k]
            val icBtn = FrameLayout(this)
            icBtn.contentDescription = descs[k]
            icBtn.background = liquid(24, 1, when (k) { 0 -> if (fv) 0x38FFD60A else 0; 3 -> 0x38FF453A; else -> 0 })
            val iv = ImageView(this)
            iv.setImageDrawable(Ic(kinds[k]))
            iv.setColorFilter(tints[k])
            icBtn.addView(iv, FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
            icBtn.setOnClickListener {
                Sfx.click()
                d[0]?.dismiss()
                act.run()
            }
            Fx.press(icBtn)
            animBtns[k] = icBtn
            val lp = LinearLayout.LayoutParams(dp(48), dp(48))
            if (k < kinds.size - 1) lp.rightMargin = dp(16)
            iconRow.addView(icBtn, lp)
        }
        c.addView(iconRow)

        val wrap = FrameLayout(this)
        wrap.clipChildren = false
        wrap.clipToPadding = false
        wrap.addView(c, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // Tombol inject telah dihapus sesuai permintaan

        // Staggered iOS spring entrance 120fps
        for (k in animBtns.indices) {
            val bv = animBtns[k] ?: continue
            bv.scaleX = 0.65f
            bv.scaleY = 0.65f
            bv.alpha = 0f
            bv.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(55L + k * 32L)
                .setDuration(300)
                .setInterpolator(OvershootInterpolator(1.35f))
                .withLayer()
                .start()
        }


        d[0] = showSheet(wrap, 460, false)
    }


    // ---------- konfigurasi game: modul ZIP bergaya AXManager ----------

    fun shizukuReady(): Boolean {
        val st = Shiz.state()
        if (st == Shiz.READY) return true
        if (st == Shiz.DENIED) {
            Shiz.request {
                runOnUiThread {
                    toast(
                        if (Shiz.state() == Shiz.READY) t("Shizuku diizinkan, coba lagi", "Shizuku allowed, try again")
                        else t("Izin Shizuku ditolak", "Shizuku permission denied")
                    )
                }
            }
        } else {
            toast(t("Shizuku belum aktif", "Shizuku is not running"))
        }
        return false
    }

    /** Jalankan script (service.sh / restore.sh) semua modul yang aktif untuk game ini. Panggil dari thread latar. */
    fun runMods(pkg: String, script: String) {
        val active = ArrayList<Mods.Mod>()
        for (m in Mods.list(dump, pkg)) {
            if (Mods.enabled(pref, m, pkg) && m.has(script)) active.add(m)
        }
        if (active.isEmpty()) return
        if (Shiz.state() != Shiz.READY) {
            toast(t("Mod dilewati: Shizuku belum aktif", "Mods skipped: Shizuku is not running"))
            return
        }
        for (m in active) {
            try {
                Mods.run(m, script, pkg, 30, Mods.allVals(pref, m, pkg))
            } catch (e: Exception) {
                toast("${m.name}: ${e.message}")
            }
        }
    }

    fun gameConfig() {
        val sel = selected ?: return
        val p = parse(sel) ?: return
        val pkg = p.packageName
        val dlg = Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val rootF = FrameLayout(this)
        rootF.setBackgroundColor(themeBgColor())
        rootF.addView(lqBackdrop(), FrameLayout.LayoutParams(-1, -1))
        rootF.isClickable = true
        val body = box(LinearLayout.VERTICAL)
        body.setPadding(dp(if (isPort()) 16 else 40), dp(18), dp(if (isPort()) 16 else 40), dp(18))
        val head = box(LinearLayout.HORIZONTAL)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(0, 0, 0, dp(10))
        head.addView(circleButton("back") { Fx.sheetOut(rootF) { dlg.dismiss() } })
        val names = box(LinearLayout.VERTICAL)
        names.setPadding(dp(8), 0, 0, 0)
        val h = text(t("Konfigurasi game", "Game settings"), 22, TEXT)
        h.typeface = font(2)
        names.addView(h)
        names.addView(text(label(p, sel), 12, DIM))
        head.addView(names)
        body.addView(head)
        val sv = ScrollView(this)
        sv.isVerticalScrollBarEnabled = false
        sv.clipToPadding = false
        secBox = box(LinearLayout.VERTICAL)
        secBox.setPadding(dp(4), dp(2), dp(4), dp(28))
        Fx.smoothLayout(secBox)
        sv.addView(secBox)
        body.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        rootF.addView(body)
        val draw = arrayOfNulls<Runnable>(1)
        draw[0] = Runnable { buildConfig(pkg, draw[0]!!) }
        draw[0]?.run()

        dlg.setContentView(rootF)
        dlg.window?.setLayout(-1, -1)
        dlg.setOnKeyListener { _, key, e ->
            if ((key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                Fx.sheetOut(rootF) { dlg.dismiss() }
                return@setOnKeyListener true
            }
            false
        }
        dlg.show()
        immerse(dlg.window)
        Fx.sheetIn(rootF)
        dlg.setOnDismissListener {
            val s = selected
            val q = if (s == null) null else parse(s)
            if (s != null && q != null) details(s, q)
        }
    }

    fun buildConfig(pkg: String, redraw: Runnable) {
        secBox.removeAllViews()
        val vg = group("VIRTUAL")
        val vbSub = ""
        val vr = rowBase(vg, null, 0, t("Mode Virtual", "Virtual Mode"), vbSub)
        val vsw = LiquidSwitch(this, VBox.shouldUseVirtual(pref, root, pkg), tint())
        val vcell = FrameLayout(this)
        vcell.setPadding(dp(10), dp(6), 0, dp(6))
        vcell.addView(vsw)
        vcell.setOnClickListener { v ->
            if (!VBox.isAvailable()) {
                toast(t("Bcore-release.aar belum terpasang saat build APK", "Bcore-release.aar was not linked in this APK"))
                return@setOnClickListener
            }
            val n = !vsw.isOn()
            pref.edit().putBoolean("vbox:force:$pkg", n).putBoolean("vbox:disable:$pkg", !n).apply()
            vsw.set(n, true)
            Sfx.click()
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        vr.addView(vcell)
        rowFocus(vr)
        Fx.pressFlat(vr)

        var g = group("MODS")
        val mods = Mods.list(dump, pkg)
        val libs = Libs.list(root, pkg)
        if (mods.isEmpty() && libs.isEmpty()) {
            val none = text(t("Belum ada mods. Import lewat tombol di bawah.", "No mods yet. Import using the button below."), 13, DIM)
            none.setPadding(dp(16), dp(14), dp(16), dp(14))
            g.addView(none)
        }
        for (m in mods) moduleRow(g, m, pkg, redraw)
        for (l in libs) libRow(g, l, pkg, redraw)

        g = group("IMPORT")
        linkRow(
            g, null, 0, t("Import Mods", "Import Mods"),
            t("Pindahkan modul zip atau library so ke folder mods", "Move zip module or so library to mods folder")
        ) {
            if (!storageOk()) return@linkRow
            Browser.files(this, t("Import Mods", "Import Mods"), arrayOf("zip", "so"), true) { files ->
                importAnyMods(pkg, files, redraw)
            }
        }
        for (i in 0 until secBox.childCount) Fx.`in`(secBox.getChildAt(i), 30 * i)
    }

    fun moduleRow(g: LinearLayout, m: Mods.Mod, pkg: String, redraw: Runnable) {
        var sub = if (m.desc.isNotEmpty()) m.desc else if (m.author.isNotEmpty()) m.author else m.id
        if (m.hasWebUi()) sub += "  ·  WebUI"
        val r = rowBase(g, null, 0, if (m.version.isEmpty()) m.name else "${m.name}  ${m.version}", sub)
        if (m.has("service.sh") || m.has("restore.sh")) {
            val sw = LiquidSwitch(this, Mods.enabled(pref, m, pkg), tint())
            val cell = FrameLayout(this)
            cell.setPadding(dp(10), dp(6), 0, dp(6))
            cell.addView(sw)
            cell.setOnClickListener { v ->
                val n = !sw.isOn()
                pref.edit().putBoolean("mod:${m.id}:$pkg", n).apply()
                sw.set(n, true)
                Sfx.click()
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            r.addView(cell)
        }
        rowFocus(r)
        r.setOnClickListener { if (m.hasWebUi()) ModWebUi.open(this, m, pkg) else openModule(m, pkg) }
        r.setOnLongClickListener {
            removeModule(m, redraw)
            true
        }
        Fx.pressFlat(r)
    }

    fun libRow(g: LinearLayout, l: Libs.Lib, pkg: String, redraw: Runnable) {
        val sub = "${l.abi ?: "ELF"} · ${String.format(Locale.US, "%.1f KB", l.size / 1024f)}"
        val r = rowBase(g, null, 0, l.name, sub)
        val sw = LiquidSwitch(this, Libs.enabled(pref, l, pkg), tint())
        val cell = FrameLayout(this)
        cell.setPadding(dp(10), dp(6), 0, dp(6))
        cell.addView(sw)
        cell.setOnClickListener { v ->
            val n = !sw.isOn()
            Libs.setEnabled(pref, l, pkg, n)
            sw.set(n, true)
            Sfx.click()
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        r.addView(cell)
        rowFocus(r)
        r.setOnClickListener { loadLibNow(l) }
        r.setOnLongClickListener {
            removeLib(l, pkg, redraw)
            true
        }
        Fx.pressFlat(r)
    }

    fun loadLibNow(l: Libs.Lib) {
        toast(t("Memuat library...", "Loading library..."))
        Thread {
            val err = Libs.loadNow(this, l)
            runOnUiThread {
                if (err == null) toast(l.name + t(" berhasil dimuat", " loaded"))
                else message(l.name, t("Gagal memuat library:\n", "Failed to load library:\n") + err)
            }
        }.start()
    }

    fun removeLib(l: Libs.Lib, pkg: String, redraw: Runnable) {
        ios(l.name, null, arrayOf(t("Hapus library", "Remove library"))) {
            Libs.remove(pref, l, pkg)
            redraw.run()
            toast(t("Library dihapus", "Library removed"))
        }
    }



    fun importAnyMods(pkg: String, files: List<File>?, done: Runnable?) {
        if (files.isNullOrEmpty()) return
        toast(t("Memindahkan mods...", "Moving mods..."))
        Thread {
            var ok = 0
            var last = ""
            var lastErr: String? = null
            for (f in files) {
                try {
                    val nm = f.name.lowercase(Locale.US)
                    if (nm.endsWith(".zip")) {
                        val m = Mods.install(dump, f, pkg)
                        f.delete()
                        ok++
                        last = m.name
                        if (m.has("customize.sh")) {
                            if (GameCfg.envReady(pref)) {
                                try {
                                    Mods.run(m, "customize.sh", pkg, 60)
                                } catch (e: Exception) {
                                    lastErr = "${m.name}: customize.sh " + (e.message ?: "")
                                }
                            } else {
                                lastErr = t("customize.sh dilewati: Shizuku/Root belum aktif", "customize.sh skipped: Shizuku/Root is not active")
                            }
                        }
                    } else if (nm.endsWith(".so")) {
                        val l = Libs.install(root, pkg, f)
                        ok++
                        last = l.name
                    } else {
                        lastErr = f.name + t(": format tidak didukung", ": unsupported format")
                    }
                } catch (e: Exception) {
                    lastErr = "${f.name}: ${e.message}"
                }
            }
            val fOk = ok
            val fLast = last
            val fErr = lastErr
            runOnUiThread {
                if (fOk > 0) {
                    val msg = if (fOk == 1) fLast + t(" dipindahkan", " moved") else fOk.toString() + t(" mods dipindahkan", " mods moved")
                    toast(if (fErr != null) msg + "\n" + fErr else msg)
                } else if (fErr != null) toast(fErr)
                done?.run()
            }
        }.start()
    }


    fun openModule(m: Mods.Mod, pkg: String) {
        if (!m.has("action.sh")) {
            val sb = StringBuilder("ID: ${m.id}")
            if (m.version.isNotEmpty()) sb.append("\n").append(t("Versi: ", "Version: ")).append(m.version)
            if (m.author.isNotEmpty()) sb.append("\n").append(t("Pembuat: ", "Author: ")).append(m.author)
            if (m.desc.isNotEmpty()) sb.append("\n").append(m.desc)
            sb.append("\n").append(t("Tidak ada action.sh untuk dijalankan.", "No action.sh to run."))
            message(m.name, sb.toString())
            return
        }
        if (!shizukuReady()) return
        toast(t("Menjalankan...", "Running..."))
        Thread {
            val out = try {
                Mods.run(m, "action.sh", pkg, 60, Mods.allVals(pref, m, pkg))
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            val o = if (out.length > 800) "..." + out.substring(out.length - 800) else out
            runOnUiThread { message(m.name, if (o.isEmpty()) t("Selesai", "Done") else o) }
        }.start()
    }

    fun removeModule(m: Mods.Mod, redraw: Runnable) {
        ios(m.name, null, arrayOf(t("Hapus mod", "Remove mod"))) {
            Thread {
                Mods.remove(dump, pref, m, Shiz.state() == Shiz.READY)
                runOnUiThread {
                    redraw.run()
                    toast(t("Mod dihapus", "Mod removed"))
                }
            }.start()
        }
    }


    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has) immerse(window)
    }

    fun immerse(w: Window?) {
        if (w == null) return
        Fx.boostRefreshRate(w)
        val lp = w.attributes
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        w.attributes = lp
        w.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION")
        w.statusBarColor = 0
        @Suppress("DEPRECATION")
        w.navigationBarColor = 0
        val c = w.insetsController ?: return
        c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsets.Type.systemBars())
    }

    fun blurBehind(w: Window) {
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        w.setDimAmount(0.45f)
        val lp = w.attributes
        lp.blurBehindRadius = dp(24)
        w.attributes = lp
        immerse(w)
    }

    /** Dialog kaca di tengah layar. scroll = false untuk isi yang sudah punya daftar sendiri. */
    fun showSheet(content: View, widthDp: Int, scroll: Boolean): Dialog {
        val d = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val all = FrameLayout(this)
        all.setBackgroundColor(Lq.DIM)
        val body: View = if (scroll) {
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            }
        } else {
            content
        }
        val wPx = if (LqSrc.winW > 0) Math.min(dp(widthDp), LqSrc.winW - dp(24)) else dp(widthDp)
        all.addView(body, FrameLayout.LayoutParams(wPx, -2, Gravity.CENTER))
        all.setOnClickListener {
            Sfx.back()
            Fx.dialogOut(all, body) { d.dismiss() }
        }
        d.setOnCancelListener { Sfx.back() }
        d.setOnKeyListener { _, k, e ->
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                Fx.dialogOut(all, body) { d.dismiss() }
                return@setOnKeyListener true
            }
            false
        }
        Sfx.mute(300)
        d.setContentView(all)
        d.window?.let { win ->
            win.setLayout(-1, -1)
            d.show()
            Fx.boostRefreshRate(win)
            blurBehind(win)
            win.setDimAmount(0.45f)
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    win.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    win.attributes.blurBehindRadius = 48
                    win.attributes = win.attributes
                }
            } catch (_: Throwable) {
            }
        } ?: d.show()
        Fx.dialogIn(all, body)
        return d
    }

    fun glassCard(): LinearLayout {
        val c = box(LinearLayout.VERTICAL)
        c.setPadding(dp(10), dp(14), dp(10), dp(10))
        c.background = liquid(28, 0, Lq.T_SHEET)
        c.isClickable = true
        return c
    }

    fun cardHead(head: String?, msg: String?, card: LinearLayout): TextView {
        val h = text(head ?: "", 20, TEXT)
        h.typeface = font(2)
        h.setPadding(dp(14), dp(2), dp(14), dp(if (msg == null) 10 else 4))
        card.addView(h)
        if (msg != null) {
            val m = text(msg, 14, DIM)
            m.setPadding(dp(14), 0, dp(14), dp(12))
            card.addView(m)
        }
        return h
    }

    fun pillButton(s: String, primary: Boolean, c: View.OnClickListener): View {
        val v = text(s, 16, if (primary) 0xFF111318.toInt() else TEXT)
        v.typeface = font(2)
        v.gravity = Gravity.CENTER
        v.minHeight = dp(48)
        if (primary) {
            v.background = Lq.primary(dp(24).toFloat())
        } else {
            v.background = liquid(24, 1, Lq.T_ROW)
        }
        v.isFocusable = true
        v.setOnClickListener(c)
        Fx.press(v)
        v.setOnFocusChangeListener { x, has -> Fx.focus(x, has, 1.05f) }
        return v
    }

    fun sheetRow(s: String, danger: Boolean, c: View.OnClickListener): View {
        val v = text(s, 17, if (danger) 0xFFFF6961.toInt() else TEXT)
        v.typeface = font(1)
        v.gravity = Gravity.CENTER_VERTICAL
        v.setPadding(dp(18), 0, dp(18), 0)
        v.minHeight = dp(54)
        val hl = Lq.hilite(dp(22).toFloat())
        val ins = InsetDrawable(hl, dp(2), dp(2), dp(2), dp(2))
        v.isFocusable = true
        v.setOnFocusChangeListener { x, has ->
            if (has) Sfx.tick()
            x.background = if (has) ins else null
        }
        v.setOnClickListener { x ->
            Sfx.click()
            c.onClick(x)
        }
        v.setOnTouchListener { x, e ->
            val a = e.actionMasked
            if (a == MotionEvent.ACTION_DOWN) x.background = ins
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) x.background = if (x.isFocused) ins else null
            false
        }
        return v
    }

    /** Pop-up kaca: judul, daftar pilihan, tombol Batal terpisah. */
    fun ios(head: String?, msg: String?, items: Array<String>, act: IntConsumer) {
        val col = box(LinearLayout.VERTICAL)
        val c = glassCard()
        cardHead(head, msg, c)
        val d = arrayOfNulls<Dialog>(1)
        if (items.isEmpty()) {
            val bp = LinearLayout.LayoutParams(-1, -2)
            bp.setMargins(dp(4), dp(4), dp(4), dp(4))
            c.addView(pillButton("OK", true) { d[0]?.dismiss() }, bp)
        } else {
            for (k in items.indices) {
                val n = k
                if (k > 0) {
                    val sep = View(this)
                    sep.setBackgroundColor(Lq.DIV)
                    val sp = LinearLayout.LayoutParams(-1, 1)
                    sp.setMargins(dp(18), 0, dp(18), 0)
                    c.addView(sep, sp)
                }
                val danger = items[k].startsWith("Hapus") || items[k].startsWith("Remove")
                c.addView(sheetRow(items[k], danger) {
                    d[0]?.dismiss()
                    act.accept(n)
                }, LinearLayout.LayoutParams(-1, -2))
            }
        }
        col.addView(c, LinearLayout.LayoutParams(-1, -2))
        if (items.isNotEmpty()) {
            val cp = LinearLayout.LayoutParams(-1, -2)
            cp.topMargin = dp(10)
            col.addView(pillButton(t("Batal", "Cancel"), false) { d[0]?.dismiss() }, cp)
        }
        d[0] = showSheet(col, 360, true)
    }

    /** Menu Musik streaming online bergaya Auvalys/Spotify (tanpa iklan). */
    fun music() {
        MusicUi.show(this, pref, tint())
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, result: IntArray) {
        super.onRequestPermissionsResult(code, names, result)
        onboarding?.let {
            it.onRequestPermissionsResult(code)
            return
        }
        if (code == 3 && result.isNotEmpty() && result[0] == PackageManager.PERMISSION_GRANTED) music()
    }

    /** Kolom cari: awalnya bulat kecil (hanya kaca pembesar), melebar saat diketuk, mengecil lagi saat selesai atau fokus hilang. */
    fun searchField(): View {
        searchAnim?.cancel()
        searchOpen = false
        val f = box(LinearLayout.HORIZONTAL)
        searchBox = f
        f.gravity = Gravity.CENTER_VERTICAL
        f.setPadding(dp(11), 0, dp(11), 0)
        val g = surface(f, dp(20), 215)
        f.background = g
        val mag = ImageView(this)
        searchMag = mag
        mag.setImageDrawable(Ic("search"))
        if (query.isNotEmpty()) mag.setColorFilter(BLUE)
        f.addView(mag, LinearLayout.LayoutParams(dp(18), dp(18)))
        val inp = EditText(this)
        searchIn = inp
        inp.background = null
        inp.isSingleLine = true
        inp.setTextColor(TEXT)
        inp.setHintTextColor(DIM)
        inp.hint = t("Cari", "Search")
        inp.textSize = 15f
        inp.typeface = font(0)
        inp.setPadding(dp(10), 0, dp(4), 0)
        inp.setText(query)
        inp.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        inp.visibility = View.GONE
        f.addView(inp, LinearLayout.LayoutParams(0, -1, 1f))
        val clear = ImageView(this)
        searchClear = clear
        clear.setImageDrawable(Ic("close"))
        clear.setPadding(dp(8), dp(8), dp(8), dp(8))
        clear.visibility = View.GONE
        clear.setOnClickListener {
            inp.setText("")
            closeSearch()
        }
        f.addView(clear, LinearLayout.LayoutParams(dp(34), dp(34)))
        val apply = Runnable {
            if (row == null) return@Runnable
            searching = true
            try {
                refresh()
            } finally {
                searching = false
            }
        }
        inp.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim() ?: ""
                if (searchOpen) clear.visibility = View.VISIBLE
                if (q == query) return
                query = q
                if (q.isEmpty()) mag.clearColorFilter() else mag.setColorFilter(BLUE)
                inp.removeCallbacks(apply)
                inp.postDelayed(apply, 120)
            }
        })
        inp.setOnEditorActionListener { _, _, _ ->
            closeSearch()
            row?.let { if (it.childCount > 0) it.getChildAt(0).requestFocus() }
            true
        }
        inp.setOnFocusChangeListener { v, has ->
            if (g is Liquid) Fx.glow(g, has, 215)
            if (has || !searchOpen) return@setOnFocusChangeListener
            if (System.currentTimeMillis() - searchOpenedAt > 700) closeSearch()
            else v.post { if (searchOpen) inp.requestFocus() }
        }
        f.isFocusable = true
        f.setOnClickListener { openSearch() }
        f.setOnFocusChangeListener { _, has -> if (!searchOpen && g is Liquid) Fx.glow(g, has, 215) }
        val flp = LinearLayout.LayoutParams(dp(40), dp(40))
        flp.setMargins(0, 0, dp(6), 0)
        f.layoutParams = flp
        return f
    }

    fun openSearch() {
        val sb = searchBox ?: return
        val inp = searchIn ?: return
        val clr = searchClear ?: return
        if (searchOpen) return
        searchOpen = true
        searchOpenedAt = System.currentTimeMillis()
        inp.visibility = View.VISIBLE
        clr.visibility = View.VISIBLE
        sb.setPadding(dp(11), 0, dp(4), 0)
        if (isPort()) for (v in searchPeers) v.visibility = View.GONE
        resizeSearch(searchWidth(), null)
        inp.isFocusable = true
        inp.isFocusableInTouchMode = true
        sb.post {
            if (!searchOpen) return@post
            inp.requestFocus()
            inp.setSelection(inp.text.length)
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(inp, 0)
        }
    }

    fun searchWidth(): Int {
        val sb = searchBox ?: return dp(220)
        val par = sb.parent as? View ?: return dp(220)
        var avail = par.width - par.paddingLeft - par.paddingRight - dp(6)
        if (avail <= 0) avail = dp(280)
        return if (isPort()) Math.min(dp(220), avail) else Math.min(dp(280), avail)
    }

    fun closeSearch() {
        val sb = searchBox ?: return
        val inp = searchIn ?: return
        val clr = searchClear ?: return
        val mag = searchMag ?: return
        if (!searchOpen) return
        searchOpen = false
        hideKeyboard(inp)
        inp.isFocusable = false
        inp.clearFocus()
        sb.setPadding(dp(11), 0, dp(11), 0)
        clr.visibility = View.GONE
        if (query.isEmpty()) mag.clearColorFilter() else mag.setColorFilter(BLUE)
        resizeSearch(dp(40)) {
            if (searchOpen) return@resizeSearch
            inp.visibility = View.GONE
            for (v in searchPeers) v.visibility = View.VISIBLE
        }
    }

    fun resizeSearch(to: Int, end: Runnable?) {
        val f = searchBox ?: return
        val lp = f.layoutParams
        searchAnim?.cancel()
        val from = if (f.width > 0) f.width else lp.width
        val a = ValueAnimator.ofInt(from, to)
        a.duration = 280
        a.interpolator = DecelerateInterpolator(2f)
        a.addUpdateListener { x ->
            lp.width = x.animatedValue as Int
            f.layoutParams = lp
        }
        a.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(an: Animator) {
                cancelled = true
            }
            override fun onAnimationEnd(an: Animator) {
                if (cancelled) return
                lp.width = to
                f.layoutParams = lp
                end?.run()
            }
        })
        searchAnim = a
        a.start()
    }

    fun hideKeyboard(v: View) {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /** Tombol Y pada gamepad: buka kolom cari dan keyboard. */
    fun search() {
        openSearch()
    }

    fun details() {
        val sel = selected ?: return
        val p = parse(sel) ?: return
        val minSdk = p.applicationInfo?.minSdkVersion ?: 0
        message(
            label(p, sel),
            "${p.packageName}${t("\nVersi: ", "\nVersion: ")}${p.versionName}\nABI: ${abi(sel)}\nMin SDK: $minSdk\n${apkOf(sel).path}"
        )
    }

    override fun onKeyDown(key: Int, e: KeyEvent): Boolean {
        val l = loading
        if (l != null) {
            if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) {
                Sfx.back()
                closeLoading(l)
            }
            return true
        }
        if (!inApp) return super.onKeyDown(key, e)
        if (searchOpen && (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B)) {
            closeSearch()
            return true
        }
        when (key) {
            KeyEvent.KEYCODE_BUTTON_L1 -> open(false)
            KeyEvent.KEYCODE_BUTTON_R1 -> open(true)
            KeyEvent.KEYCODE_BUTTON_Y -> search()
            KeyEvent.KEYCODE_BUTTON_X -> details()
            KeyEvent.KEYCODE_BUTTON_SELECT -> toggleFav()
            KeyEvent.KEYCODE_BUTTON_START -> gameMenu()
            else -> return super.onKeyDown(key, e)
        }
        return true
    }

    /** File 0 byte = tautan ke game terpasang. */
    fun linked(f: File): ApplicationInfo? {
        if (f.length() != 0L) return null
        return try {
            packageManager.getApplicationInfo(f.name.replace(Regex("\\.apk$"), ""), 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    fun apkOf(f: File): File {
        val a = linked(f)
        return if (a == null) f else File(a.sourceDir)
    }

    fun partsOf(f: File): List<File> {
        val parts = ArrayList<File>()
        parts.add(apkOf(f))
        val a = linked(f)
        if (a != null) {
            a.splitSourceDirs?.let { for (s in it) parts.add(File(s)) }
        } else {
            val more = splits(f.name.replace(Regex("\\.apk$"), "")).listFiles()
            if (more != null) parts.addAll(more)
        }
        return parts
    }

    fun parse(f: File): PackageInfo? {
        if (f.length() == 0L) {
            return try {
                packageManager.getPackageInfo(f.name.replace(Regex("\\.apk$"), ""), 0)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
        val key = f.path + f.lastModified()
        var p = pkgs[key]
        if (p == null) {
            p = packageManager.getPackageArchiveInfo(f.path, 0) ?: return null
            p.applicationInfo?.let {
                it.sourceDir = f.path
                it.publicSourceDir = f.path
            }
            pkgs[key] = p
        }
        return p
    }

    fun label(p: PackageInfo?, f: File?): String {
        val ai = p?.applicationInfo
        return if (ai == null) f?.name ?: "" else ai.loadLabel(packageManager).toString()
    }

    fun abi(f: File): String {
        val key = "${f.absolutePath}:${f.length()}:${f.lastModified()}"
        abiCache[key]?.let { return it }
        var a32 = false
        var a64 = false
        var lib = false
        for (part in partsOf(f)) {
            try {
                ZipFile(part).use { z ->
                    for (e in Collections.list(z.entries())) {
                        val n = e.name
                        if (!n.startsWith("lib/")) continue
                        lib = true
                        if (n.startsWith("lib/armeabi")) a32 = true
                        if (n.startsWith("lib/arm64-v8a/")) a64 = true
                    }
                }
            } catch (_: IOException) {
                return "rusak"
            }
        }
        val res = when {
            a64 && a32 -> "32 + 64-bit"
            a64 -> "64-bit"
            a32 -> "32-bit"
            lib -> "arsitektur lain"
            else -> "Java (semua HP)"
        }
        abiCache[key] = res
        return res
    }

    /** Ikon dengan tepi memudar, supaya latar tidak tampak seperti kotak. */
    fun fade(art: Drawable): Drawable {
        val n = 512
        val bm = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        val old = art.copyBounds()
        art.setBounds(0, 0, n, n)
        art.draw(c)
        art.bounds = old
        val mask = Paint(Paint.ANTI_ALIAS_FLAG)
        mask.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        mask.shader = RadialGradient(
            n / 2f, n / 2f, n / 2f,
            intArrayOf(0xFF000000.toInt(), 0xB0000000.toInt(), 0x00000000),
            floatArrayOf(0.2f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, n.toFloat(), n.toFloat(), mask)
        return BitmapDrawable(resources, bm)
    }

    fun setBackdrop(art: Drawable?, cover: Boolean) {
        LqSrc.setSource(if (cover) art else null)
        val nxt = if (backdrop === bdA) bdB else bdA
        val old = backdrop
        nxt.animate().cancel()
        old.animate().cancel()
        old.animate().alpha(0f).setDuration(520).start()
        backdrop = nxt
        if (art == null) {
            nxt.setImageDrawable(null)
            return
        }
        nxt.setImageDrawable(if (cover) art else fade(art))
        val lp: FrameLayout.LayoutParams
        if (cover) {
            lp = FrameLayout.LayoutParams(-1, -1)
            nxt.scaleType = ImageView.ScaleType.CENTER_CROP
            nxt.setRenderEffect(null)
        } else {
            val side = Math.min(LqSrc.winW, LqSrc.winH) * 4 / 5
            if (isPort()) {
                lp = FrameLayout.LayoutParams(side, side, Gravity.CENTER)
            } else {
                lp = FrameLayout.LayoutParams(side, side, Gravity.END or Gravity.CENTER_VERTICAL)
                lp.rightMargin = dp(70)
            }
            nxt.scaleType = ImageView.ScaleType.FIT_CENTER
            nxt.setRenderEffect(RenderEffect.createBlurEffect(dp(6).toFloat(), dp(6).toFloat(), Shader.TileMode.DECAL))
        }
        nxt.layoutParams = lp
        nxt.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        nxt.cameraDistance = 12000f * resources.displayMetrics.density
        nxt.alpha = 0f
        nxt.translationX = dp(60).toFloat()
        nxt.scaleX = 1.10f
        nxt.scaleY = 1.10f
        nxt.animate().alpha(if (cover) 0.62f else 0.22f).translationX(0f).scaleX(1.06f).scaleY(1.06f).setDuration(850)
            .setInterpolator(DecelerateInterpolator(2.4f))
            .withEndAction { startBackdropMotion(nxt, cover) }
            .start()
    }

    private fun startBackdropMotion(v: ImageView, cover: Boolean) {
        backdropAnim?.cancel()
        val ampX = dp(if (cover) 14 else 10).toFloat()
        val ampY = dp(if (cover) 8 else 6).toFloat()
        backdropAnim = android.animation.ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 16000L
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val ph = it.animatedValue as Float
                val s = kotlin.math.sin(ph)
                val c = kotlin.math.cos(ph)
                v.translationX = c * ampX
                v.translationY = s * ampY
                v.scaleX = (if (cover) 1.07f else 1.04f) + s * 0.035f
                v.scaleY = (if (cover) 1.07f else 1.04f) + s * 0.035f
                v.rotationY = c * 3.2f
                v.rotationX = s * 2.0f
            }
            start()
        }
    }

    fun select(f: File) {
        val changed = f != selected || backdrop.drawable == null
        selected = f
        tintFav()
        val p = parse(f)
        title.text = label(p, f)
        if (!changed) return
        details(f, p)
        val bg = background()
        if (bg != null && backdrop.drawable != null) {
            Fx.slide(title, 0)
            return
        }
        val c = cover(f)
        val art = bg ?: if (!on("backdrop", true)) null else c ?: p?.let { appIcon(it) }
        setBackdrop(art, bg != null || c != null)
        applyAmbientGlow(art)
        Fx.slide(title, 0)
    }

    /** Chip versi, baris paket, dan kartu penyimpanan untuk game terpilih. */
    fun details(f: File, p: PackageInfo?) {
        val ch = chips ?: return
        val cd = card ?: return
        if (p == null) return
        val abiStr = abi(f)
        ch.removeAllViews()
        val useVirt = VBox.shouldUseVirtual(pref, root, p.packageName)
        for (c in arrayOf(abiStr.uppercase(Locale.ROOT), "v${p.versionName}", if (useVirt) "VIRTUAL" else "NORMAL")) {
            val v = text(c, 11, TEXT)
            v.typeface = font(1)
            v.setPadding(dp(10), dp(3), dp(10), dp(3))
            v.background = liquid(12, 2)
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.rightMargin = dp(8)
            ch.addView(v, lp)
        }
        info.text = "${p.packageName}  ·  ${String.format(Locale.US, "%.1f MB", apkOf(f).length() / 1048576f)}"
        cd.removeAllViews()
        cd.visibility = View.VISIBLE
        val headRow = box(LinearLayout.HORIZONTAL)
        headRow.gravity = Gravity.CENTER_VERTICAL
        val head = text("RUNTIME", 12, TEXT)
        head.typeface = font(2)
        head.letterSpacing = 0.10f
        headRow.addView(head, LinearLayout.LayoutParams(0, -2, 1f))
        headRow.addView(text("›", 20, DIM))
        cd.addView(headRow)
        val pluginCount = try { Mods.list(dump, p.packageName).size } catch (_: Exception) { 0 }
        val rows = arrayOf(
            arrayOf("ABI", abiStr),
            arrayOf("PLUGIN", "$pluginCount")
        )
        for (r in rows) {
            val l = box(LinearLayout.HORIZONTAL)
            l.setPadding(0, dp(6), 0, 0)
            l.addView(text(r[0], 11, DIM), LinearLayout.LayoutParams(0, -2, 1f))
            val rv = text(r[1], 12, TEXT)
            rv.typeface = font(1)
            l.addView(rv)
            cd.addView(l)
        }
        cd.isClickable = true
        cd.setOnClickListener {
            Sfx.click()
            RuntimeInfo.show(this, f, p, null)
        }
        Fx.press(cd)
        Fx.slide(ch, 40)
        Fx.slide(info, 80)
        Fx.`in`(cd, 100)
    }

    fun play() {
        val sel = selected ?: return
        pref.edit().putLong(sel.name, System.currentTimeMillis()).apply()
        val p = parse(sel)
        if (p == null) {
            message(t("Gagal", "Failed"), t("APK tidak terbaca atau game sudah di-uninstall.", "Cannot read APK, or the game was uninstalled."))
            return
        }
        val i = packageManager.getLaunchIntentForPackage(p.packageName)
        if (i != null) {
            val useVirtual = VBox.shouldUseVirtual(pref, root, p.packageName)
            if (useVirtual) {
                launch(i, p)
            } else {
                val art = cover(sel) ?: background() ?: appIcon(p)
                GameHubDialog.show(
                    this,
                    p,
                    label(p, sel),
                    art,
                    tint(),
                    themeBgColor(),
                    font(1),
                    font(2),
                    onPlay = { launch(i, p) }
                )
            }
            return
        }
        if (abi(sel) == "32-bit" && Build.SUPPORTED_32_BIT_ABIS.isEmpty()) {
            message(
                t("Belum bisa dijalankan", "Cannot run yet"),
                t("HP ini hanya 64-bit dan rXL belum punya engine penerjemah 32-bit.", "This phone is 64-bit only and rXL has no 32-bit engine yet.")
            )
            return
        }
        message(
            t("Game belum terpasang", "Game not installed"),
            t("Pasang game dulu lewat Play Store atau installer lain, lalu tambahkan ke rXL.", "Install the game first (Play Store or another installer), then add it to rXL.")
        )
    }

    fun storageOk(): Boolean {
        if (Environment.isExternalStorageManager()) return true
        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        return false
    }

    /** Impor APK: pemilih file di dalam launcher (apk, xapk, apks, zip). */
    fun pick() {
        if (!storageOk()) return
        Browser.files(this, t("Impor APK", "Import APK"), arrayOf("apk", "xapk", "apks", "zip"), true) { files ->
            importApks(files)
        }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        onboarding?.let {
            it.onActivityResult(req, res, data)
            return
        }
        val uri = data?.data
        if ((req == 2 || req == 5) && res == RESULT_OK && uri != null) { // gambar dari galeri
            val out = if (req == 2) coverFile(pref.getString("coverFor", "") ?: "") else bgFile()
            out.parentFile?.mkdirs()
            try {
                contentResolver.openInputStream(uri)?.use { inp ->
                    Files.copy(inp, out.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } ?: run {
                    toast(t("Gambar gagal disimpan", "Could not save image"))
                    return
                }
            } catch (_: Exception) {
                toast(t("Gambar gagal disimpan", "Could not save image"))
                return
            }
            if (req == 2) artCache.remove(pref.getString("coverFor", "") ?: "")
            if (req == 5) {
                bgBmp = null
                setBackdrop(null, false)
            }
            refresh()
            return
        }
        if (req == 8) { // hasil uninstall dari "Hapus dari perangkat"
            val f = pendingDelete
            val pkg = pendingDeletePkg
            pendingDelete = null
            pendingDeletePkg = null
            if (f != null && pkg != null && !installed(pkg)) {
                dropFiles(f)
                refresh()
                toast(t("Game dihapus dari perangkat", "Game removed from device"))
            }
            return
        }
    }

    fun importApks(files: List<File>) {
        toast(t("Mengimpor...", "Importing..."))
        Thread {
            apkDir.mkdirs()
            for (src in files) {
                val tmp = File(apkDir, "import.tmp")
                try {
                    FileInputStream(src).use { inp ->
                        FileOutputStream(tmp).use { out ->
                            copy(inp, out)
                        }
                    }
                } catch (e: Exception) {
                    tmp.delete()
                    toast(t("Gagal: ", "Failed: ") + e.message)
                    continue
                }
                try {
                    if (isBundle(tmp)) {
                        unpack(tmp)
                        continue
                    }
                } catch (e: IOException) {
                    tmp.delete()
                    toast(t("Gagal: ", "Failed: ") + e.message)
                    continue
                }
                val p = parse(tmp)
                if (p == null) {
                    tmp.delete()
                    toast(src.name + t(": bukan APK tunggal yang valid", ": not a valid single APK"))
                    continue
                }
                wipe(splits(p.packageName))
                tmp.renameTo(File(apkDir, "${p.packageName}.apk"))
            }
            runOnUiThread { refresh() }
        }.start()
    }

    fun splits(pkg: String): File = File(apkDir, "$pkg.splits")

    fun wipe(dir: File) {
        val list = dir.listFiles()
        if (list != null) for (f in list) f.delete()
        dir.delete()
    }

    fun isBundle(f: File): Boolean {
        return try {
            ZipFile(f).use { z ->
                z.getEntry("AndroidManifest.xml") == null &&
                    Collections.list(z.entries()).any { e -> e.name.endsWith(".apk") }
            }
        } catch (_: IOException) {
            false
        }
    }

    @Throws(IOException::class)
    fun unpack(bundle: File) {
        val work = File(apkDir, "unpack")
        wipe(work)
        work.mkdirs()
        try {
            ZipFile(bundle).use { z ->
                val apks = ArrayList<File>()
                var base: PackageInfo? = null
                var baseFile: File? = null
                for (e in Collections.list(z.entries())) {
                    if (!e.name.endsWith(".apk")) continue
                    val out = File(work, File(e.name).name)
                    extract(z, e, out)
                    val p = parse(out)
                    if (p != null && base == null && (out.name == "base.apk" || out.name == "${p.packageName}.apk")) {
                        base = p
                        baseFile = out
                    } else {
                        apks.add(out)
                    }
                }
                if (base == null || baseFile == null) throw IOException(t("base APK tidak ditemukan", "base APK not found"))
                val dir = splits(base.packageName)
                wipe(dir)
                dir.mkdirs()
                for (a in apks) a.renameTo(File(dir, a.name))
                baseFile.renameTo(File(apkDir, "${base.packageName}.apk"))
            }
        } finally {
            wipe(work)
            bundle.delete()
        }
    }

    /** Hapus: pilih hapus dari daftar saja, atau hapus juga dari perangkat (uninstall). */
    fun remove() {
        val f = selected ?: return
        ios(
            t("Hapus game", "Delete game"),
            title.text.toString(),
            arrayOf(t("Hapus dari daftar", "Remove from list"), t("Hapus dari perangkat", "Remove from device"))
        ) { n ->
            if (n == 0) {
                dropFiles(f)
                refresh()
            } else {
                uninstallGame(f)
            }
        }
    }

    /** Buang entri dari daftar launcher: penanda/APK salinan, split, cover, pengaturan. Game di perangkat tidak disentuh. */
    fun dropFiles(f: File) {
        val base = f.name.replace(Regex("\\.apk$"), "")
        wipe(splits(base))
        coverFile(f.name).delete()
        f.delete()
    }

    var pendingDelete: File? = null
    var pendingDeletePkg: String? = null

    fun installed(pkg: String): Boolean {
        return try {
            packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Hapus dari perangkat: uninstall lewat sistem, lalu entri launcher ikut dibuang. */
    fun uninstallGame(f: File) {
        val p = parse(f)
        val pkg = p?.packageName ?: f.name.replace(Regex("\\.apk$"), "")
        if (!installed(pkg)) {
            dropFiles(f)
            refresh()
            toast(t("Game dihapus", "Game removed"))
            return
        }
        pendingDelete = f
        pendingDeletePkg = pkg
        startActivityForResult(
            Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).putExtra(Intent.EXTRA_RETURN_RESULT, true),
            8
        )
    }

    fun toast(s: String?) {
        runOnUiThread { Notice.show(this, s ?: "") }
    }

    fun message(head: String, m: String) {
        ios(head, m, emptyArray()) {}
    }

    fun dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)

    fun box(o: Int): LinearLayout = LinearLayout(this).apply { orientation = o }

    fun text(s: String?, size: Int, color: Int): TextView = TextView(this).apply {
        text = s ?: ""
        textSize = size.toFloat()
        setTextColor(color)
        typeface = font(0)
    }

    fun margin(w: Int, h: Int): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h).apply {
        setMargins(0, dp(6), dp(10), 0)
    }

    fun button(s: String, c: View.OnClickListener): Button {
        val b = Button(this)
        b.text = s
        b.isAllCaps = false
        b.setTextColor(TEXT)
        val g = Lq.glass(dp(20).toFloat(), resources.displayMetrics.density, 0, Lq.T_CARD)
        g.alpha = 215
        b.background = g
        b.setPadding(dp(18), dp(8), dp(18), dp(8))
        Fx.press(b)
        b.stateListAnimator = null
        b.isSoundEffectsEnabled = pref.getBoolean("sfx", true)
        b.setOnClickListener(c)
        b.setOnFocusChangeListener { v, has ->
            Fx.focus(v, has, 1.06f)
            Fx.glow(g, has, 215)
        }
        b.layoutParams = margin(-2, dp(44))
        return b
    }
}
