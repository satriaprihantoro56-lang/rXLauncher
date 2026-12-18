package com.rxlabs.app

import android.Manifest
import android.accounts.AccountManager
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast

/**
 * Alur onboarding rXLauncher v4.1 — minimalis, clean, elegan (ala iOS Liquid Glass terbaru):
 * 1. Login: layout persis referensi foto 4 ("Welcome to rX-Labs") dengan 2 tombol bundar: Guest & Google.
 * 2. Wizard izin 1-per-1 dengan animasi halus monokrom (tanpa warna mencolok).
 */
class Onboarding(
    private val act: Activity,
    private val pref: SharedPreferences,
    private val fReg: Typeface?,
    private val fSemi: Typeface?,
    private val fBold: Typeface?,
    private val done: Done
) {
    fun interface Done {
        fun onComplete()
    }

    private lateinit var root: FrameLayout
    private var stage = 0 // 0=login, 1=perms, 2=done
    private var permStep = 0
    private var waitingReturn = false
    private var activeAnim: MinimalPermIcon? = null
    private var statusTxt: TextView? = null

    private fun dp(v: Float): Int = Math.round(v * act.resources.displayMetrics.density)

    private fun t(id: String, en: String): String = if (pref.getInt("lang", 1) == 1) en else id

    fun start() {
        root = FrameLayout(act).apply {
            setBackgroundColor(0xFF08080B.toInt())
            addView(LiquidBackdrop(act, 0xFF34C759.toInt()), FrameLayout.LayoutParams(-1, -1))
            addView(Ambient(act))
        }
        act.setContentView(root)

        if (!pref.getBoolean("loggedIn", false)) {
            showLogin()
        } else {
            beginPerms()
        }
    }

    fun onResume() {
        if (stage != 1 || !waitingReturn) return
        waitingReturn = false
        if (isGranted(permStep)) {
            markGrantedAndNext()
        } else {
            updateStatus(false)
        }
    }

    fun onRequestPermissionsResult(requestCode: Int) {
        if (requestCode != REQ_PERM || stage != 1) return
        if (isGranted(permStep)) {
            markGrantedAndNext()
        } else {
            updateStatus(false)
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQ_GOOGLE) return
        if (resultCode == Activity.RESULT_OK && data != null) {
            val email = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            if (!email.isNullOrEmpty()) {
                pref.edit()
                    .putString("userName", email)
                    .putString("loginType", "google")
                    .putBoolean("loggedIn", true)
                    .putBoolean("skipLogin", true)
                    .apply()
                continueAfterLogin()
                return
            }
        }
        Toast.makeText(act, t("Login Google dibatalkan", "Google sign-in canceled"), Toast.LENGTH_SHORT).show()
    }

    private fun continueAfterLogin() {
        beginPerms()
    }

    /** Semua izin wajib: wizard tampil sampai semuanya aktif. */
    private fun beginPerms() {
        val s = firstIncompleteStep()
        if (s >= TOTAL_STEPS) finish() else showPermStep(s, true)
    }

    private fun finish() {
        stage = 2
        activeAnim?.stop()
        pref.edit().putBoolean("onboardDone", true).apply()
        done.onComplete()
    }

    private fun swapContent(next: View, forward: Boolean) {
        activeAnim?.stop()
        activeAnim = null
        while (root.childCount > 1) {
            root.removeViewAt(root.childCount - 1)
        }
        next.alpha = 0f
        next.translationX = if (forward) dp(28f).toFloat() else (-dp(28f)).toFloat()
        root.addView(next, FrameLayout.LayoutParams(-1, -1))
        next.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(360)
            .setInterpolator(Fx.IOS_SPRING)
            .start()
    }

    private fun applyInsets(content: View, padH: Int, padV: Int) {
        root.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            content.setPadding(
                Math.max(dp(padH.toFloat()), bars.left + dp(12f)),
                Math.max(dp(padV.toFloat()), bars.top + dp(12f)),
                Math.max(dp(padH.toFloat()), bars.right + dp(12f)),
                Math.max(dp(padV.toFloat()), bars.bottom + dp(12f))
            )
            ins
        }
    }

    // ---------- TAHAP 1: LOGIN (PERSIS REFERENSI FOTO 4: Guest & Google) ----------
    private fun showLogin() {
        stage = 0
        val wrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28f), dp(28f), dp(28f), dp(24f))
        }

        wrap.addView(Space(act), LinearLayout.LayoutParams(1, 0, 1.0f))

        val head = makeText("Welcome to rX-Labs", 28f, 0xFFFFFFFF.toInt(), fBold).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.015f
        }
        wrap.addView(head)

        val choices = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(42f), 0, dp(24f))
        }

        val guestBtn = circleChoice("person", "Guest", true) {
            pref.edit()
                .putString("userName", "Guest")
                .putString("loginType", "guest")
                .putBoolean("loggedIn", true)
                .putBoolean("skipLogin", true)
                .apply()
            continueAfterLogin()
        }

        val googleBtn = circleChoice("G", "Google", false) { startGoogleAccountPicker() }

        val lp1 = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(24f) }
        choices.addView(guestBtn, lp1)
        choices.addView(googleBtn, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(choices)
        wrap.addView(Space(act), LinearLayout.LayoutParams(1, 0, 1.15f))

        val footer = makeText(
            t(
                "Profil disimpan lokal di perangkat ini.\nDengan masuk, kamu menyetujui Kebijakan Penggunaan rX-Labs.",
                "Your profile is stored locally on this device.\nBy continuing, you agree to rX-Labs's Terms of Use."
            ),
            11f,
            0x80B0BACF.toInt(),
            fReg
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2f).toFloat(), 1.15f)
        }
        wrap.addView(footer, LinearLayout.LayoutParams(-1, -2))

        applyInsets(wrap, 24, 24)
        swapContent(wrap, true)
        Fx.`in`(head, 40)
        Fx.pop(guestBtn, 110)
        Fx.pop(googleBtn, 160)
        Fx.`in`(footer, 220)
    }

    private fun circleChoice(icon: String, label: String, highlighted: Boolean, click: View.OnClickListener): View {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        }

        val ringBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x00000000)
            setStroke(dp(1f), if (highlighted) 0x66FFFFFF else 0x00FFFFFF)
        }
        val ring = FrameLayout(act).apply {
            background = ringBg
            setPadding(dp(5f), dp(5f), dp(5f), dp(5f))
        }

        val circle = FrameLayout(act).apply {
            background = Lq.glass(dp(999f).toFloat(), act.resources.displayMetrics.density, 2)
        }

        if (icon == "G") {
            val g = makeText("G", 30f, 0xFFFFFFFF.toInt(), fBold).apply { gravity = Gravity.CENTER }
            circle.addView(g, FrameLayout.LayoutParams(-1, -1))
        } else {
            val iv = ImageView(act).apply { setImageDrawable(Ic(icon)) }
            circle.addView(iv, FrameLayout.LayoutParams(dp(30f), dp(30f), Gravity.CENTER))
        }

        ring.addView(circle, FrameLayout.LayoutParams(dp(74f), dp(74f)))
        col.addView(ring)

        val tv = makeText(label, 14f, 0xFFE8ECF4.toInt(), fSemi).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, 0)
        }
        col.addView(tv)

        col.isFocusable = true
        col.setOnClickListener(click)
        Fx.press(col, 0.94f)
        col.setOnFocusChangeListener { v, has ->
            ringBg.setStroke(dp(1f), if (has) 0xAAFFFFFF.toInt() else 0x00FFFFFF)
            Fx.focus(v, has, 1.06f)
        }
        return col
    }

    private fun startGoogleAccountPicker() {
        Sfx.click()
        Notice.post(act, t("Login Google: Coming Soon", "Google Sign-In: Coming Soon"))
    }




    private fun firstIncompleteStep(): Int {
        for (i in 0 until TOTAL_STEPS) {
            if (!isGranted(i)) return i
        }
        return TOTAL_STEPS
    }

    private fun isGranted(step: Int): Boolean = granted(act, pref, step)

    private fun isOnline(): Boolean = onlineNow(act)

    private fun stepTitle(step: Int): String = when (step) {
        STEP_STORAGE -> t("Penyimpanan", "Storage")
        STEP_AUDIO -> t("Musik & Audio", "Music & Audio")
        STEP_MIC -> t("Mikrofon", "Microphone")
        STEP_NOTIF -> t("Notifikasi", "Notifications")
        STEP_OVERLAY -> t("Tampil di Atas Aplikasi", "Display Over Apps")
        STEP_NETWORK -> t("Internet", "Internet")
        STEP_SHIZUKU -> t("Shizuku", "Shizuku")
        else -> ""
    }

    private fun stepDesc(step: Int): String = when (step) {
        STEP_STORAGE -> t(
            "Untuk membaca dan mengimpor APK, OBB, serta data game.",
            "Read and import APK, OBB, and game data files."
        )
        STEP_AUDIO -> t(
            "Untuk memindai dan memutar lagu di pemutar musik bawaan.",
            "Scan and play audio files in the built-in player."
        )
        STEP_MIC -> t(
            "Untuk visualisasi suara dan fitur audio saat bermain.",
            "Audio visualization and voice features while playing."
        )
        STEP_NOTIF -> t(
            "Menampilkan kontrol musik dan status proses impor.",
            "Show playback controls and import progress."
        )
        STEP_OVERLAY -> t(
            "Mengaktifkan kontrol ringkas Dynamic Island di atas game.",
            "Enable floating Dynamic Island controls over games."
        )
        STEP_NETWORK -> t(
            "Memastikan akses jaringan aktif untuk game dan musik online.",
            "Ensure network access for online games and music."
        )
        STEP_SHIZUKU -> t(
            "Menjalankan pengaturan game, Pixel Labs, dan booster. Jalankan Shizuku lalu izinkan rX-Labs (atau pilih Root).",
            "Runs game settings, Pixel Labs and boosters. Start Shizuku and allow rX-Labs (or use Root)."
        )
        else -> ""
    }

    private fun showPermStep(step: Int, forward: Boolean) {
        stage = 1
        permStep = step
        val granted = isGranted(step)

        // Stage fullscreen menyatu dengan tema obsidian + Ambient rXLauncher (tanpa kotak kartu kaku)
        val outer = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28f), dp(28f), dp(28f), dp(28f))
        }

        // Indikator progres tipis & tombol Skip di atas
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dots = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (i in 0 until TOTAL_STEPS) {
            val d = View(act).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(3f).toFloat()
                    setColor(if (i == step) 0xFFFFFFFF.toInt() else if (i < step) 0x77FFFFFF else 0x24FFFFFF)
                }
            }
            val lp = LinearLayout.LayoutParams(dp(if (i == step) 20f else 6f), dp(3f)).apply {
                if (i > 0) leftMargin = dp(6f)
            }
            dots.addView(d, lp)
        }
        top.addView(dots)
        top.addView(Space(act), LinearLayout.LayoutParams(0, 1, 1f))

        outer.addView(top, LinearLayout.LayoutParams(-1, -2))

        outer.addView(Space(act), LinearLayout.LayoutParams(1, 0, 1f))

        val anim = MinimalPermIcon(act, step, granted)
        activeAnim = anim
        val ap = LinearLayout.LayoutParams(dp(96f), dp(96f)).apply { bottomMargin = dp(24f) }
        outer.addView(anim, ap)

        val counter = makeText("${step + 1} / $TOTAL_STEPS", 11f, 0xFF98A2BC.toInt(), fBold).apply {
            letterSpacing = 0.10f
            setPadding(0, 0, 0, dp(8f))
        }
        outer.addView(counter)

        val ttl = makeText(stepTitle(step), 28f, 0xFFEEF1F8.toInt(), fBold).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.02f
        }
        outer.addView(ttl)

        val desc = makeText(stepDesc(step), 14f, 0xFF98A2BC.toInt(), fReg).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2f).toFloat(), 1.25f)
        }
        val maxDescW = Math.min(act.resources.displayMetrics.widthPixels - dp(56f), dp(340f))
        val dlp = LinearLayout.LayoutParams(maxDescW, -2).apply {
            topMargin = dp(10f)
            bottomMargin = dp(18f)
        }
        outer.addView(desc, dlp)

        val st = makeText(
            if (granted) t("Aktif", "Allowed") else t("Belum diizinkan", "Not allowed yet"),
            12f,
            if (granted) 0xFF6EF094.toInt() else 0x7A98A2BC,
            fSemi
        )
        statusTxt = st
        outer.addView(st)

        outer.addView(Space(act), LinearLayout.LayoutParams(1, 0, 1f))

        // Tombol kapsul putih serasi dengan tombol Play utama rXLauncher
        val cta = if (granted) {
            if (step + 1 < TOTAL_STEPS) t("Lanjut", "Continue") else t("Masuk", "Enter")
        } else {
            if (step == STEP_NETWORK) t("Cek & Lanjut", "Check & Continue") else t("Izinkan Akses", "Allow Access")
        }
        val btn = makeText(cta, 15f, 0xFF08080B.toInt(), fBold).apply {
            gravity = Gravity.CENTER
            background = Lq.primary(dp(999f).toFloat())
            setOnClickListener {
                if (isGranted(step)) markGrantedAndNext()
                else requestPermission(step)
            }
        }
        Fx.press(btn, 0.96f)
        val btnW = Math.min(act.resources.displayMetrics.widthPixels - dp(56f), dp(260f))
        val blp = LinearLayout.LayoutParams(btnW, dp(52f)).apply { bottomMargin = dp(18f) }
        outer.addView(btn, blp)

        if (step == STEP_SHIZUKU && !granted) {
            val rootBtn = makeText(t("Pakai Root", "Use Root"), 13f, 0xFF98A2BC.toInt(), fSemi).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
                setOnClickListener {
                    Thread {
                        val ok = try {
                            val pr = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
                            val o = pr.inputStream.bufferedReader().readText()
                            pr.waitFor() == 0 && o.contains("uid=0")
                        } catch (_: Throwable) {
                            false
                        }
                        act.runOnUiThread {
                            if (ok) {
                                pref.edit().putString("env", "root").putBoolean("rootVerified", true).apply()
                                GameCfg.loadEnv(pref)
                                markGrantedAndNext()
                            } else {
                                Toast.makeText(act, t("Root tidak tersedia", "Root not available"), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }.start()
                }
            }
            outer.addView(rootBtn, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(10f) })
        }

        applyInsets(outer, 24, 20)
        swapContent(outer, forward)
    }

    private fun updateStatus(granted: Boolean) {
        activeAnim?.setGranted(granted)
        statusTxt?.let {
            it.text = if (granted) t("Aktif", "Allowed") else t("Belum diizinkan", "Not allowed yet")
            it.setTextColor(if (granted) 0xFF6EF094.toInt() else 0x80B0BACF.toInt())
        }
    }

    private fun markGrantedAndNext() {
        updateStatus(true)
        root.postDelayed({ advanceStep() }, 360)
    }

    private fun advanceStep() {
        val s = firstIncompleteStep()
        if (s >= TOTAL_STEPS) finish() else showPermStep(s, true)
    }

    private fun requestPermission(step: Int) {
        try {
            when (step) {
                STEP_STORAGE -> {
                    waitingReturn = true
                    act.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${act.packageName}")
                        )
                    )
                }
                STEP_AUDIO -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        act.requestPermissions(arrayOf(Manifest.permission.READ_MEDIA_AUDIO), REQ_PERM)
                    } else {
                        act.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_PERM)
                    }
                }
                STEP_MIC -> act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERM)
                STEP_NOTIF -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_PERM)
                    } else {
                        markGrantedAndNext()
                    }
                }
                STEP_OVERLAY -> {
                    waitingReturn = true
                    act.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${act.packageName}")
                        )
                    )
                }
                STEP_SHIZUKU -> {
                    val st = Shiz.state()
                    if (st == Shiz.DENIED) {
                        Shiz.request {
                            act.runOnUiThread {
                                if (isGranted(STEP_SHIZUKU)) markGrantedAndNext() else updateStatus(false)
                            }
                        }
                    } else if (st == Shiz.READY) {
                        pref.edit().putString("env", "shizuku").apply()
                        markGrantedAndNext()
                    } else {
                        waitingReturn = true
                        Toast.makeText(act, t("Jalankan Shizuku dulu, lalu kembali ke sini", "Start Shizuku first, then come back"), Toast.LENGTH_LONG).show()
                        val li = act.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                        if (li != null) act.startActivity(li)
                    }
                }
                STEP_NETWORK -> {
                    if (isOnline()) {
                        markGrantedAndNext()
                    } else {
                        waitingReturn = true
                        act.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    }
                }
            }
        } catch (_: Exception) {
            waitingReturn = false
        }
    }

    private fun makeText(s: String, sp: Float, color: Int, tf: Typeface?): TextView = TextView(act).apply {
        text = s
        textSize = sp
        setTextColor(color)
        typeface = tf
    }


    // ---------- Ikon Animasi Monokrom Minimalis per Izin ----------
    private class MinimalPermIcon(ctx: Context, private val step: Int, private var granted: Boolean) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rf = RectF()
        private val va: ValueAnimator
        private var t = 0f

        init {
            va = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
                duration = 2800
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { a ->
                    t = a.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun setGranted(g: Boolean) {
            granted = g
            invalidate()
        }

        fun stop() {
            va.cancel()
        }

        override fun onDetachedFromWindow() {
            va.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = Math.min(w, h) * 0.44f
            val fg = if (granted) 0xFF6EF094.toInt() else 0xEEFFFFFF.toInt()

            p.style = Paint.Style.FILL
            p.color = if (granted) 0x1A30D158 else 0x14FFFFFF
            c.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = r * 0.03f
            p.color = if (granted) 0x5530D158 else 0x2EFFFFFF
            c.drawCircle(cx, cy, r, p)

            p.color = fg
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.strokeWidth = r * 0.075f

            val bob = Math.sin(t.toDouble()).toFloat() * r * 0.06f

            when (step) {
                STEP_STORAGE -> {
                    rf.set(cx - r * 0.38f, cy - r * 0.22f + bob, cx + r * 0.38f, cy + r * 0.28f + bob)
                    c.drawRoundRect(rf, r * 0.10f, r * 0.10f, p)
                    c.drawLine(cx - r * 0.32f, cy - r * 0.22f + bob, cx - r * 0.08f, cy - r * 0.34f + bob, p)
                }
                STEP_AUDIO -> {
                    for (i in -1..1) {
                        val hh = r * (0.18f + 0.16f * Math.abs(Math.sin((t + i * 0.9f).toDouble()).toFloat()))
                        c.drawLine(cx + i * r * 0.22f, cy - hh, cx + i * r * 0.22f, cy + hh, p)
                    }
                }
                STEP_MIC -> {
                    rf.set(cx - r * 0.14f, cy - r * 0.34f, cx + r * 0.14f, cy + r * 0.06f)
                    c.drawRoundRect(rf, r * 0.14f, r * 0.14f, p)
                    c.drawArc(cx - r * 0.26f, cy - r * 0.16f, cx + r * 0.26f, cy + r * 0.20f, 0f, 180f, false, p)
                    c.drawLine(cx, cy + r * 0.20f, cx, cy + r * 0.34f, p)
                }
                STEP_NOTIF -> {
                    c.save()
                    c.rotate(Math.sin((t * 2f).toDouble()).toFloat() * 8f, cx, cy - r * 0.30f)
                    path.reset()
                    path.moveTo(cx, cy - r * 0.30f)
                    path.cubicTo(cx + r * 0.30f, cy - r * 0.30f, cx + r * 0.28f, cy + r * 0.10f, cx + r * 0.36f, cy + r * 0.20f)
                    path.lineTo(cx - r * 0.36f, cy + r * 0.20f)
                    path.cubicTo(cx - r * 0.28f, cy + r * 0.10f, cx - r * 0.30f, cy - r * 0.30f, cx, cy - r * 0.30f)
                    c.drawPath(path, p)
                    c.drawLine(cx - r * 0.08f, cy + r * 0.30f, cx + r * 0.08f, cy + r * 0.30f, p)
                    c.restore()
                }
                STEP_OVERLAY -> {
                    rf.set(cx - r * 0.32f, cy - r * 0.36f, cx + r * 0.32f, cy + r * 0.36f)
                    c.drawRoundRect(rf, r * 0.12f, r * 0.12f, p)
                    p.style = Paint.Style.FILL
                    rf.set(cx - r * 0.20f, cy - r * 0.14f + bob, cx + r * 0.20f, cy + r * 0.04f + bob)
                    c.drawRoundRect(rf, r * 0.09f, r * 0.09f, p)
                }
                STEP_SHIZUKU -> {
                    rf.set(cx - r * 0.36f, cy - r * 0.28f, cx + r * 0.36f, cy + r * 0.28f)
                    c.drawRoundRect(rf, r * 0.10f, r * 0.10f, p)
                    c.drawLine(cx - r * 0.20f, cy - r * 0.10f + bob, cx - r * 0.06f, cy + bob, p)
                    c.drawLine(cx - r * 0.06f, cy + bob, cx - r * 0.20f, cy + r * 0.10f + bob, p)
                    c.drawLine(cx + r * 0.02f, cy + r * 0.12f, cx + r * 0.20f, cy + r * 0.12f, p)
                }
                STEP_NETWORK -> {
                    val cy2 = cy + r * 0.22f
                    for (i in 1..2) {
                        val rr = r * (0.24f * i)
                        val a = Math.round((0.45f + 0.55f * Math.max(0f, Math.sin((t + i).toDouble()).toFloat())) * 255)
                        p.color = (fg and 0x00FFFFFF) or (a shl 24)
                        c.drawArc(cx - rr, cy2 - rr, cx + rr, cy2 + rr, 225f, 90f, false, p)
                    }
                    p.style = Paint.Style.FILL
                    p.color = fg
                    c.drawCircle(cx, cy2, r * 0.08f, p)
                }
            }
        }
    }

    companion object {
        const val REQ_PERM = 9401
        const val REQ_GOOGLE = 9402

        const val STEP_STORAGE = 0
        const val STEP_AUDIO = 1
        const val STEP_MIC = 2
        const val STEP_NOTIF = 3
        const val STEP_OVERLAY = 4
        const val STEP_NETWORK = 5
        const val STEP_SHIZUKU = 6
        const val TOTAL_STEPS = 7

        @JvmStatic
        fun granted(act: Activity, pref: SharedPreferences, step: Int): Boolean = when (step) {
            STEP_STORAGE -> Environment.isExternalStorageManager()
            STEP_AUDIO -> if (Build.VERSION.SDK_INT >= 33) {
                act.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            } else {
                act.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
            STEP_MIC -> act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            STEP_NOTIF -> if (Build.VERSION.SDK_INT >= 33) {
                act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            STEP_OVERLAY -> Settings.canDrawOverlays(act)
            STEP_NETWORK -> onlineNow(act)
            STEP_SHIZUKU -> Shiz.state() == Shiz.READY ||
                (pref.getString("env", "shizuku") == "root" && pref.getBoolean("rootVerified", false))
            else -> true
        }

        @JvmStatic
        fun allGranted(act: Activity, pref: SharedPreferences): Boolean {
            for (i in 0 until TOTAL_STEPS) if (!granted(act, pref, i)) return false
            return true
        }

        private fun onlineNow(act: Activity): Boolean = try {
            val cm = act.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val n = cm?.activeNetwork
            val nc = if (n != null) cm.getNetworkCapabilities(n) else null
            nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }
}
