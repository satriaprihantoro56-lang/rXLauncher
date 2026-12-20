package com.rxlabs.app

import android.app.Dialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Activation Center: pusat akses Root / Shizuku / ADB (gaya gamer rXL).
 * Quick = pilih otomatis (Root dulu, lalu Shizuku). Manual Pairing (ADB) belum tersedia.
 */
internal object ActivationCenter {
    private const val BG = 0xFF050507.toInt()
    private const val TEXT = 0xFFF5F8FF.toInt()
    private const val MUTED = 0xFF8D93A3.toInt()
    private const val OK = 0xFF35E08A.toInt()

    /** Waktu (ms) akses pertama kali terdeteksi aktif; 0 = tidak aktif. */
    @Volatile private var since = 0L

    fun show(act: MainActivity, onChange: () -> Unit) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).roundToInt()
        val pref = act.pref
        val fSemi: Typeface = act.font(1)
        val fBold: Typeface = act.font(2)

        val dlg = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dlg.window?.apply {
            attributes?.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setDecorFitsSystemWindows(false)
            setBackgroundDrawable(ColorDrawable(BG))
        }
        val root = FrameLayout(act).apply { setBackgroundColor(BG) }
        root.addView(GamerBackdrop(act, null), FrameLayout.LayoutParams(-1, -1))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val holder = FrameLayout(act)
        scroll.addView(holder, ViewGroup.LayoutParams(-1, -2))
        val sw = act.resources.displayMetrics.widthPixels
        val colW = min(sw - dp(32f), dp(620f))
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        holder.addView(col, FrameLayout.LayoutParams(colW, -2, Gravity.CENTER_HORIZONTAL))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            holder.setPadding(b.left, ins.safeTop(root) + dp(14f), b.right, b.bottom + dp(24f))
            ins
        }
        holder.setPadding(0, dp(14f), 0, dp(24f))

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(act).apply {
            text = s
            textSize = size
            setTextColor(color)
            typeface = if (bold) fBold else fSemi
        }

        fun panel(tint: Int = 0): android.graphics.drawable.Drawable =
            if (tint != 0) Gamer.panel(d, 12f, (tint and 0xFFFFFF) or 0x30000000, (tint and 0xFFFFFF) or 0xAA000000.toInt(), 1.4f, tint)
            else Gamer.panel(d, 12f, 0xE60E0F14.toInt(), 0x2EFFFFFF, 1f, 0)

        // ===== Judul + tutup =====
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(tv("RXL ACCESS", 10.5f, Gamer.RED, true).apply { letterSpacing = 0.28f })
        titles.addView(tv("Activation Center", 26f, TEXT, true))
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        val closeBtn = FrameLayout(act).apply {
            isClickable = true
            background = Gamer.panel(d, 8f, 0xCC0B0C10.toInt(), 0x30FFFFFF, 1f, 0)
            addView(ImageView(act).apply {
                setImageDrawable(Ic("close"))
                setColorFilter(TEXT)
            }, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
            setOnClickListener { Sfx.back(); dlg.dismiss() }
        }
        Fx.press(closeBtn)
        head.addView(closeBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        col.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18f) })

        // ===== Status akses =====
        val stRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val orb = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF08090D.toInt())
                setStroke(dp(2f), Gamer.RED)
            }
            elevation = dp(10f).toFloat()
            addView(ImageView(act).apply {
                setImageDrawable(Ic("phone"))
                setColorFilter(Gamer.RED)
            }, FrameLayout.LayoutParams(dp(34f), dp(34f), Gravity.CENTER))
        }
        stRow.addView(orb, LinearLayout.LayoutParams(dp(84f), dp(84f)).apply { rightMargin = dp(18f) })
        val stCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        stCol.addView(tv("ACCESS STATUS", 10.5f, MUTED, true).apply { letterSpacing = 0.22f })
        val tvStatus = tv("—", 30f, TEXT, true)
        stCol.addView(tvStatus)
        stRow.addView(stCol)
        col.addView(stRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18f) })

        // ===== Kartu sesi =====
        val sessCard = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = panel()
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        val sl = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val pill = tv("", 10.5f, TEXT, true).apply {
            letterSpacing = 0.14f
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        }
        sl.addView(pill)
        val tvSub = tv("", 12f, MUTED).apply { setPadding(0, dp(8f), 0, 0) }
        sl.addView(tvSub)
        sessCard.addView(sl, LinearLayout.LayoutParams(0, -2, 1f))
        val sr = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        sr.addView(tv(act.t("Sesi Akses", "Access Session"), 11.5f, MUTED))
        val tvTimer = tv("00:00:00", 22f, TEXT, true)
        sr.addView(tvTimer)
        sessCard.addView(sr)
        col.addView(sessCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })

        // ===== Kartu aksi =====
        fun iconBox(name: String, tint: Int): FrameLayout = FrameLayout(act).apply {
            background = Gamer.panel(d, 6f, 0xFF171821.toInt(), (tint and 0xFFFFFF) or 0x66000000, 1f, 0)
            addView(ImageView(act).apply {
                setImageDrawable(Ic(name))
                setColorFilter(tint)
            }, FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER))
        }

        fun card(): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
            background = panel()
        }

        fun btn(): TextView = tv("", 13.5f, TEXT, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
        }

        fun paintBtn(b: TextView, label: String, primary: Boolean, enabled: Boolean) {
            b.text = label
            b.isEnabled = enabled
            b.alpha = if (enabled || !primary) 1f else 0.55f
            b.setTextColor(if (primary && enabled) 0xFFFFFFFF.toInt() else MUTED)
            b.background = if (primary && enabled) Gamer.primary(d, 8f)
            else Gamer.panel(d, 8f, 0xFF171821.toInt(), 0x30FFFFFF, 1f, 0)
        }

        // Quick
        val cQuick = card().apply {
            addView(iconBox("bolt", Gamer.RED), LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { bottomMargin = dp(14f) })
            addView(tv("Quick", 17f, TEXT, true))
            addView(tv("Root · Shizuku", 12f, MUTED).apply { setPadding(0, dp(2f), 0, 0) })
        }
        // Manual pairing
        val cManual = card().apply {
            addView(iconBox("sliders", MUTED), LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { bottomMargin = dp(14f) })
            addView(tv("Manual Pairing", 17f, TEXT, true))
            addView(tv("TCP/IP · Wireless · OTG", 12f, MUTED).apply { setPadding(0, dp(2f), 0, 0) })
            addView(tv(act.t("Segera hadir", "Coming soon"), 10.5f, Gamer.AMBER, true).apply { setPadding(0, dp(8f), 0, 0) })
        }
        // Root
        val tvRootSt = tv("", 12f, MUTED).apply { setPadding(0, dp(2f), 0, dp(14f)) }
        val btnRoot = btn()
        val cRoot = card().apply {
            addView(iconBox("hash", Gamer.CYAN), LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { bottomMargin = dp(14f) })
            addView(tv("Root Access", 17f, TEXT, true))
            addView(tvRootSt)
            addView(btnRoot, LinearLayout.LayoutParams(-1, -2))
            isClickable = false
        }
        // Shizuku
        val tvShizSt = tv("", 12f, MUTED).apply { setPadding(0, dp(2f), 0, dp(14f)) }
        val btnShiz = btn()
        val cShiz = card().apply {
            addView(iconBox("plug", Gamer.CYAN), LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { bottomMargin = dp(14f) })
            addView(tv("Shizuku Access", 17f, TEXT, true))
            addView(tvShizSt)
            addView(btnShiz, LinearLayout.LayoutParams(-1, -2))
            isClickable = false
        }
        listOf(cQuick, cManual, cRoot, cShiz).forEach { if (it.isClickable) Fx.press(it) }

        fun row2(a: View, b: View): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(6f) })
            addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = dp(6f) })
        }
        col.addView(row2(cQuick, cManual), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
        col.addView(row2(cRoot, cShiz), LinearLayout.LayoutParams(-1, -2))

        // ===== Logika =====
        val handler = Handler(Looper.getMainLooper())
        val rootAvailA = java.util.concurrent.atomic.AtomicBoolean(false)
        val rootBusyA = java.util.concurrent.atomic.AtomicBoolean(false)

        fun checkRoot(after: () -> Unit = {}) {
            if (!rootBusyA.compareAndSet(false, true)) return
            Thread {
                val ok = GameCfg.rootOk()
                rootAvailA.set(ok)
                rootBusyA.set(false)
                act.runOnUiThread { if (dlg.isShowing) after() }
            }.start()
        }

        lateinit var refresh: () -> Unit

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
            val rootAvail = rootAvailA.get()
            val active = if (env == "root") rootAvail else shizSt == Shiz.READY
            val now = System.currentTimeMillis()
            if (active) { if (since == 0L) since = now } else since = 0L

            tvStatus.text = if (active) act.t("Penuh", "Full") else act.t("Nonaktif", "Off")
            tvStatus.setTextColor(if (active) TEXT else MUTED)
            val colr = if (active) OK else Gamer.RED
            orb.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF08090D.toInt())
                setStroke(dp(2f), colr)
            }
            val name = if (env == "root") "ROOT" else "SHIZUKU"
            pill.text = if (active) "●  ${act.t("AKTIF", "ACTIVE")} · $name" else "●  ${act.t("TIDAK AKTIF", "INACTIVE")} · $name"
            pill.setTextColor(colr)
            pill.background = GradientDrawable().apply {
                cornerRadius = dp(99f).toFloat()
                setColor((colr and 0xFFFFFF) or 0x22000000)
                setStroke(dp(1f), (colr and 0xFFFFFF) or 0x99000000.toInt())
            }
            tvSub.text = if (active) act.t("Terhubung · semua fitur siap", "Connected · all features ready")
            else act.t("Belum terhubung · pilih metode di bawah", "Not connected · pick a method below")
            val secs = if (since > 0L) (now - since) / 1000 else 0L
            tvTimer.text = String.format(Locale.US, "%02d:%02d:%02d", secs / 3600, (secs / 60) % 60, secs % 60)

            // Root
            tvRootSt.text = if (rootAvail) act.t("Tersedia", "Available") else act.t("Tidak tersedia", "Not available")
            when {
                !rootAvail -> paintBtn(btnRoot, act.t("Tidak tersedia", "Not available"), false, false)
                env == "root" -> paintBtn(btnRoot, act.t("Sedang dipakai", "In use"), false, false)
                else -> paintBtn(btnRoot, act.t("Gunakan Root", "Use Root"), true, true)
            }
            // Shizuku
            tvShizSt.text = when (shizSt) {
                Shiz.READY -> act.t("Aktif", "Active")
                Shiz.DENIED -> act.t("Perlu izin", "Permission needed")
                else -> act.t("Tidak aktif", "Not active")
            }
            when {
                shizSt == Shiz.READY && env == "shizuku" -> paintBtn(btnShiz, act.t("Sedang dipakai", "In use"), false, false)
                shizSt == Shiz.READY -> paintBtn(btnShiz, act.t("Gunakan Shizuku", "Use Shizuku"), true, true)
                shizSt == Shiz.DENIED -> paintBtn(btnShiz, act.t("Izinkan", "Allow"), true, true)
                else -> paintBtn(btnShiz, act.t("Aktifkan", "Activate"), true, true)
            }
            cRoot.background = panel(if (env == "root" && active) OK else 0)
            cShiz.background = panel(if (env == "shizuku" && active) OK else 0)
        }

        btnRoot.setOnClickListener { Sfx.click(); if (rootAvailA.get()) setEnv("root") }
        btnShiz.setOnClickListener { Sfx.click(); shizukuAction() }
        cManual.setOnClickListener { Sfx.click(); act.toast(act.t("ADB manual: segera hadir", "Manual ADB: coming soon")) }
        cQuick.setOnClickListener {
            Sfx.click()
            checkRoot {
                if (rootAvailA.get()) setEnv("root") else shizukuAction()
            }
        }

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
        dlg.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        dlg.show()
        Fx.boostRefreshRate(dlg.window)
        root.requestApplyInsets()
        checkRoot { refresh() }
        handler.post(loop)
    }
}
