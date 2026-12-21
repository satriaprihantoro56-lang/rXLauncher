package com.rxlabs.app

import android.app.Dialog
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

internal object EnvCenter {
    private const val OK = 0xFF30D158.toInt()
    private const val OFF = 0xFFFF453A.toInt()
    private const val MUTED = 0xFF8A90A2.toInt()

    @Volatile private var since = 0L

    fun show(act: MainActivity, onChange: () -> Unit) {
        val pref = act.pref
        val dlg = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dlg.window?.setBackgroundDrawable(ColorDrawable(act.themeBgColor()))
        val root = FrameLayout(act)
        root.setBackgroundColor(act.themeBgColor())
        root.addView(act.lqBackdrop(), FrameLayout.LayoutParams(-1, -1))

        val body = act.box(LinearLayout.VERTICAL)
        val ph = if (act.isPort()) 18 else 36
        body.setPadding(act.dp(ph), act.dp(16), act.dp(ph), 0)
        root.addView(body, FrameLayout.LayoutParams(-1, -1))
        fitBars(root, body)

        val top = act.box(LinearLayout.HORIZONTAL)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(0, act.dp(2), 0, act.dp(14))
        val back = ImageView(act)
        back.setImageDrawable(Ic("back"))
        back.setColorFilter(MainActivity.TEXT)
        back.setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
        back.background = act.liquid(21, 0, Lq.T_ROW)
        back.setOnClickListener { Sfx.back(); Fx.sheetOut(root) { dlg.dismiss() } }
        Fx.press(back)
        top.addView(back, LinearLayout.LayoutParams(act.dp(42), act.dp(42)))
        val titles = act.box(LinearLayout.VERTICAL)
        titles.setPadding(act.dp(14), 0, 0, 0)
        val over = act.text("rX-LABS  ·  SYSTEM", 10, act.tint())
        over.typeface = act.font(2)
        over.letterSpacing = 0.14f
        titles.addView(over)
        val h = act.text("Environment", 23, MainActivity.TEXT)
        h.typeface = act.font(2)
        titles.addView(h)
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(top)

        val sv = ScrollView(act)
        sv.isVerticalScrollBarEnabled = false
        val col = act.box(LinearLayout.VERTICAL)
        col.setPadding(0, act.dp(2), 0, act.dp(30))
        sv.addView(col)
        body.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))

        val status = act.box(LinearLayout.HORIZONTAL)
        status.gravity = Gravity.CENTER_VERTICAL
        status.background = act.liquid(18, 0, Lq.T_ROW)
        status.setPadding(act.dp(18), act.dp(18), act.dp(18), act.dp(18))
        val orb = FrameLayout(act)
        val orbIc = ImageView(act)
        orbIc.setImageDrawable(Ic("phone"))
        orb.addView(orbIc, FrameLayout.LayoutParams(act.dp(24), act.dp(24), Gravity.CENTER))
        status.addView(orb, LinearLayout.LayoutParams(act.dp(56), act.dp(56)).apply { rightMargin = act.dp(16) })
        val stCol = act.box(LinearLayout.VERTICAL)
        val tvState = act.text("", 20, MainActivity.TEXT)
        tvState.typeface = act.font(2)
        val tvSub = act.text("", 12, MUTED)
        stCol.addView(tvState)
        stCol.addView(tvSub)
        status.addView(stCol, LinearLayout.LayoutParams(0, -2, 1f))
        val timerCol = act.box(LinearLayout.VERTICAL)
        timerCol.gravity = Gravity.END
        timerCol.addView(act.text(act.t("Sesi", "Session"), 11, MUTED))
        val tvTimer = act.text("00:00:00", 17, MainActivity.TEXT)
        tvTimer.typeface = act.font(2)
        timerCol.addView(tvTimer)
        status.addView(timerCol)
        col.addView(status, LinearLayout.LayoutParams(-1, -2))

        val head = act.text(act.t("METODE AKSES", "ACCESS METHOD"), 12, MUTED)
        head.typeface = act.font(1)
        head.letterSpacing = 0.06f
        head.setPadding(act.dp(6), act.dp(20), 0, act.dp(8))
        col.addView(head)
        val grp = act.box(LinearLayout.VERTICAL)
        grp.background = act.liquid(18, 0, Lq.T_ROW)
        grp.clipToOutline = true
        grp.setPadding(0, act.dp(2), 0, act.dp(2))
        col.addView(grp, LinearLayout.LayoutParams(-1, -2))

        class Row(val sub: TextView, val btn: TextView)

        fun row(icon: String, title: String): Row {
            if (grp.childCount > 0) {
                val sep = View(act)
                sep.setBackgroundColor(Lq.DIV)
                grp.addView(sep, LinearLayout.LayoutParams(-1, 1).apply { leftMargin = act.dp(66) })
            }
            val r = act.box(LinearLayout.HORIZONTAL)
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(act.dp(16), act.dp(12), act.dp(14), act.dp(12))
            r.minimumHeight = act.dp(64)
            r.addView(act.iconSquare(icon, 0xFF3A3F4D.toInt()), LinearLayout.LayoutParams(act.dp(34), act.dp(34)).apply { rightMargin = act.dp(14) })
            val words = act.box(LinearLayout.VERTICAL)
            val n = act.text(title, 15, MainActivity.TEXT)
            n.typeface = act.font(1)
            val s = act.text("", 12, MUTED)
            words.addView(n)
            words.addView(s)
            r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            val b = act.text("", 12, MainActivity.TEXT)
            b.typeface = act.font(2)
            b.gravity = Gravity.CENTER
            b.setPadding(act.dp(14), act.dp(8), act.dp(14), act.dp(8))
            Fx.press(b)
            r.addView(b)
            grp.addView(r, LinearLayout.LayoutParams(-1, -2))
            return Row(s, b)
        }

        val rQuick = row("bolt", "Quick")
        val rRoot = row("hash", "Root")
        val rShiz = row("plug", "Shizuku")
        val rManual = row("sliders", "Manual Pairing")

        val handler = Handler(Looper.getMainLooper())
        var rootAvail = false
        var rootBusy = false

        fun paintBtn(r: Row, label: String, primary: Boolean) {
            r.btn.text = label
            r.btn.alpha = if (primary) 1f else 0.6f
            r.btn.isEnabled = primary
            r.btn.background = if (primary) act.liquid(16, 1, (act.tint() and 0xFFFFFF) or 0x66000000) else act.liquid(16, 2)
        }

        lateinit var refresh: () -> Unit

        fun checkRoot(after: () -> Unit = {}) {
            if (rootBusy) return
            rootBusy = true
            Thread {
                val ok = GameCfg.rootOk()
                act.runOnUiThread {
                    rootAvail = ok
                    rootBusy = false
                    if (dlg.isShowing) after()
                }
            }.start()
        }

        fun setEnv(e: String) {
            pref.edit().putString("env", e).apply()
            GameCfg.loadEnv(pref)
            onChange()
            refresh()
        }

        fun openShizuku() {
            val li = act.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (li != null) act.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else act.toast(act.t("Aplikasi Shizuku tidak terpasang", "Shizuku app is not installed"))
        }

        fun shizukuAction() {
            when (Shiz.state()) {
                Shiz.READY -> setEnv("shizuku")
                Shiz.DENIED -> try {
                    Shiz.request { act.runOnUiThread { if (Shiz.state() == Shiz.READY) setEnv("shizuku") else refresh() } }
                } catch (_: Throwable) {
                    openShizuku()
                }
                else -> openShizuku()
            }
        }

        refresh = {
            val env = pref.getString("env", "shizuku") ?: "shizuku"
            val shizSt = Shiz.state()
            val active = if (env == "root") rootAvail else shizSt == Shiz.READY
            val now = System.currentTimeMillis()
            if (active) { if (since == 0L) since = now } else since = 0L
            val c = if (active) OK else OFF
            orb.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor((c and 0xFFFFFF) or 0x26000000)
                setStroke(act.dp(2), c)
            }
            orbIc.setColorFilter(c)
            val name = if (env == "root") "Root" else "Shizuku"
            tvState.text = if (active) act.t("Aktif · $name", "Active · $name") else act.t("Nonaktif", "Inactive")
            tvSub.text = if (active) act.t("Terhubung · semua fitur siap", "Connected · all features ready")
            else act.t("Belum terhubung · pilih metode di bawah", "Not connected · pick a method below")
            val secs = if (since > 0L) (now - since) / 1000 else 0L
            tvTimer.text = String.format(Locale.US, "%02d:%02d:%02d", secs / 3600, (secs / 60) % 60, secs % 60)

            rQuick.sub.text = "Root · Shizuku"
            paintBtn(rQuick, act.t("Otomatis", "Auto"), true)
            rRoot.sub.text = if (rootAvail) act.t("Tersedia", "Available") else act.t("Tidak tersedia", "Not available")
            when {
                !rootAvail -> paintBtn(rRoot, act.t("Tidak ada", "N/A"), false)
                env == "root" -> paintBtn(rRoot, act.t("Dipakai", "In use"), false)
                else -> paintBtn(rRoot, act.t("Pakai", "Use"), true)
            }
            rShiz.sub.text = when (shizSt) {
                Shiz.READY -> act.t("Aktif", "Active")
                Shiz.DENIED -> act.t("Perlu izin", "Permission needed")
                else -> act.t("Tidak aktif", "Not active")
            }
            when {
                shizSt == Shiz.READY && env == "shizuku" -> paintBtn(rShiz, act.t("Dipakai", "In use"), false)
                shizSt == Shiz.READY -> paintBtn(rShiz, act.t("Pakai", "Use"), true)
                shizSt == Shiz.DENIED -> paintBtn(rShiz, act.t("Izinkan", "Allow"), true)
                else -> paintBtn(rShiz, act.t("Aktifkan", "Activate"), true)
            }
            rManual.sub.text = "TCP/IP · Wireless · OTG"
            paintBtn(rManual, act.t("Segera", "Soon"), false)
        }

        rQuick.btn.setOnClickListener { Sfx.click(); checkRoot { if (rootAvail) setEnv("root") else shizukuAction() } }
        rRoot.btn.setOnClickListener { Sfx.click(); if (rootAvail) setEnv("root") }
        rShiz.btn.setOnClickListener { Sfx.click(); shizukuAction() }

        var tick = 0
        val loop = object : Runnable {
            override fun run() {
                if (!dlg.isShowing) return
                refresh()
                tick++
                if (tick % 8 == 0) checkRoot { refresh() }
                handler.postDelayed(this, 1000L)
            }
        }
        dlg.setOnDismissListener { handler.removeCallbacks(loop); onChange() }
        dlg.setOnKeyListener { _, k, e ->
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                Fx.sheetOut(root) { dlg.dismiss() }
                return@setOnKeyListener true
            }
            false
        }
        dlg.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        dlg.show()
        act.immerse(dlg.window)
        Fx.sheetIn(root)
        checkRoot { refresh() }
        handler.post(loop)
    }
}
