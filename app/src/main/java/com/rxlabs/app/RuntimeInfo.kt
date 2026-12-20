package com.rxlabs.app

import android.app.Dialog
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.roundToInt

/**
 * Halaman info "Runtime" sebuah game: ukuran, versi, file, SDK, OpenGL ES, arsitektur,
 * OBB, mod AML dan daftar library native. Gaya liquid glass rXL.
 */
internal object RuntimeInfo {
    private const val BG_BASE = 0xFF07090E.toInt()
    private const val TEXT_PRIMARY = 0xFFF5F8FF.toInt()
    private const val TEXT_MUTED = 0xFF9AA6BC.toInt()

    private class Data {
        var size = 0L
        var arm7 = 0
        var arm64 = 0
        val libs = ArrayList<Pair<String, String>>()
    }

    private fun scan(act: MainActivity, f: File): Data {
        val d = Data()
        val seen = HashSet<String>()
        for (part in act.partsOf(f)) {
            d.size += part.length()
            try {
                ZipFile(part).use { z ->
                    for (e in Collections.list(z.entries())) {
                        val n = e.name
                        if (e.isDirectory || !n.startsWith("lib/") || !n.endsWith(".so")) continue
                        val seg = n.split('/')
                        if (seg.size < 3) continue
                        val abi = seg[1]
                        when {
                            abi == "arm64-v8a" -> d.arm64++
                            abi == "armeabi-v7a" -> d.arm7++
                        }
                        val name = seg.last()
                        if (seen.add("$abi/$name")) d.libs.add(name to abi)
                    }
                }
            } catch (_: Exception) {
            }
        }
        d.libs.sortWith(compareBy({ it.first.lowercase(Locale.ROOT) }, { it.second }))
        return d
    }

    private fun glEs(act: MainActivity, pkg: String): String {
        return try {
            val pi = act.packageManager.getPackageInfo(pkg, PackageManager.GET_CONFIGURATIONS)
            val v = pi.configPreferences?.firstOrNull()?.reqGlEsVersion ?: 0
            if (v == 0 || v == 0x10000) "unknown" else "${v ushr 16}.${v and 0xFFFF}"
        } catch (_: Throwable) {
            "unknown"
        }
    }

    private fun obbInfo(pkg: String): Pair<Int, Long> {
        return try {
            val dir = File(Environment.getExternalStorageDirectory(), "Android/obb/$pkg")
            val fs = dir.listFiles { x -> x.isFile } ?: return 0 to 0L
            fs.size to fs.sumOf { it.length() }
        } catch (_: Throwable) {
            0 to 0L
        }
    }

    private fun fmtSize(b: Long): String =
        if (b >= 1048576L) String.format(Locale.US, "%.1f MB", b / 1048576f)
        else String.format(Locale.US, "%d KB", Math.max(1L, b / 1024L))

    fun show(act: MainActivity, f: File, p: PackageInfo, art: Drawable?) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).roundToInt()
        val fBold: Typeface = act.font(2)
        val fSemi: Typeface = act.font(1)
        val pkg = p.packageName
        val tint = (act.tint() and 0xFFFFFF) or 0xFF000000.toInt()
        fun glass(r: Float, kind: Int = 0): Drawable = Lq.glass(dp(r).toFloat(), d, kind, 0)

        val data = scan(act, f)
        val ai = p.applicationInfo
        val minSdk = if (ai != null && android.os.Build.VERSION.SDK_INT >= 24) ai.minSdkVersion else 0
        val targetSdk = ai?.targetSdkVersion ?: 0
        val (obbN, obbSize) = obbInfo(pkg)
        val fileName = if (f.length() > 0L) f.name else "$pkg-${p.versionName}.apk"
        val added = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(f.lastModified()))

        val dlg = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dlg.window?.apply {
            attributes?.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setDecorFitsSystemWindows(false)
            setBackgroundDrawable(ColorDrawable(BG_BASE))
        }
        val rootV = FrameLayout(act).apply { setBackgroundColor(BG_BASE) }
        rootV.addView(LiquidBackdrop(act, tint), FrameLayout.LayoutParams(-1, -1))
        rootV.addView(Ambient(act), FrameLayout.LayoutParams(-1, -1))

        val shell = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        rootV.addView(shell, FrameLayout.LayoutParams(-1, -1))
        shell.setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        rootV.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            shell.setPadding(b.left + dp(20f), ins.safeTop(rootV) + dp(14f), b.right + dp(20f), b.bottom + dp(14f))
            ins
        }

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(act).apply {
            text = s
            textSize = size
            setTextColor(color)
            typeface = if (bold) fBold else fSemi
        }

        var closing = false
        fun close() {
            if (closing) return
            closing = true
            shell.animate().cancel()
            shell.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(190)
                .setInterpolator(Fx.IOS_EXIT).withLayer()
                .withEndAction { dlg.dismiss() }.start()
        }

        // ===== header =====
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = FrameLayout(act).apply {
            isClickable = true
            isFocusable = true
            background = glass(99f, 0)
            addView(ImageView(act).apply {
                setImageDrawable(Ic("back"))
                setColorFilter(TEXT_PRIMARY)
            }, FrameLayout.LayoutParams(dp(19f), dp(19f), Gravity.CENTER))
            setOnClickListener {
                Sfx.back()
                close()
            }
            Fx.press(this)
        }
        head.addView(back, LinearLayout.LayoutParams(dp(42f), dp(42f)))
        val ttl = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), 0, 0, 0)
        }
        ttl.addView(tv("RUNTIME", 10f, tint, true).apply { letterSpacing = 0.14f })
        ttl.addView(tv(act.label(p, f), 21f, TEXT_PRIMARY, true).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        })
        ttl.addView(tv(pkg, 11f, TEXT_MUTED).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        head.addView(ttl, LinearLayout.LayoutParams(0, -2, 1f))
        shell.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })

        // ===== isi =====
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

        fun card(): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(24f, 0)
            clipToOutline = true
            setPadding(dp(18f), dp(8f), dp(18f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) }
        }

        fun row(parent: LinearLayout, k: String, v: String, last: Boolean) {
            val r = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11f), 0, dp(11f))
            }
            r.addView(tv(k, 12.5f, TEXT_MUTED).apply { letterSpacing = 0.04f }, LinearLayout.LayoutParams(-2, -2))
            r.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            r.addView(tv(v, 13f, TEXT_PRIMARY, true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
                gravity = Gravity.END
                maxWidth = (act.resources.displayMetrics.widthPixels * 0.62f).toInt()
            })
            parent.addView(r)
            if (!last) parent.addView(View(act).apply { setBackgroundColor(Lq.DIV) }, LinearLayout.LayoutParams(-1, 1))
        }

        val info = card()
        val rows = arrayListOf(
            act.t("UKURAN", "SIZE") to fmtSize(data.size),
            act.t("VERSI", "VERSION") to (p.versionName ?: "-"),
            act.t("BERKAS", "FILE") to fileName,
            act.t("DITAMBAHKAN", "ADDED") to added,
            "SDK" to (if (minSdk > 0) "$minSdk / $targetSdk" else "- / $targetSdk"),
            "OpenGL ES" to glEs(act, pkg),
            "ARMv7 (32-bit)" to "${data.arm7}",
            "ARM64 (64-bit)" to "${data.arm64}",
            "OBB" to "$obbN (${fmtSize(obbSize)})"
        )
        for ((i, r) in rows.withIndex()) row(info, r.first, r.second, i == rows.lastIndex)
        list.addView(info)

        list.addView(tv(act.t("LIBRARY", "LIBRARIES"), 10.5f, TEXT_MUTED, true).apply {
            letterSpacing = 0.1f
            setPadding(dp(8f), dp(2f), 0, dp(7f))
        })
        val libCard = card()
        if (data.libs.isEmpty()) {
            libCard.addView(tv(act.t("Tidak ada library native (Java murni).", "No native libraries (pure Java)."), 12.5f, TEXT_MUTED).apply {
                setPadding(0, dp(10f), 0, dp(10f))
            })
        } else {
            val shown = data.libs.take(80)
            for ((i, l) in shown.withIndex()) {
                val r = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(7f), 0, dp(7f))
                }
                r.addView(tv(l.first, 13f, TEXT_PRIMARY).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10f) })
                r.addView(tv(l.second, 11f, TEXT_MUTED))
                libCard.addView(r)
                if (i == shown.lastIndex && data.libs.size > shown.size) {
                    libCard.addView(tv("+${data.libs.size - shown.size}", 11f, TEXT_MUTED).apply {
                        setPadding(0, dp(4f), 0, dp(6f))
                    })
                }
            }
        }
        list.addView(libCard)

        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(0, 0, 0, dp(8f))
            addView(list)
        }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        dlg.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                close()
                true
            } else code == KeyEvent.KEYCODE_BACK
        }
        dlg.setContentView(rootV, ViewGroup.LayoutParams(-1, -1))
        shell.alpha = 0f
        shell.scaleX = 0.97f
        shell.scaleY = 0.97f
        dlg.show()
        Fx.boostRefreshRate(dlg.window)
        rootV.requestApplyInsets()
        shell.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(480)
            .setInterpolator(Fx.IOS_SPRING).withLayer().start()
        Fx.`in`(info, 60)
        Fx.`in`(libCard, 120)
    }
}
