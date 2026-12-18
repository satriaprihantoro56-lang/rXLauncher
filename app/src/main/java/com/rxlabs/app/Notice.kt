package com.rxlabs.app

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.min

/** Notifikasi singkat gaya iOS/desktop: kapsul gelap solid di tengah atas. */
internal object Notice {
    private var cur: View? = null
    private var hide: Runnable? = null
    private var host: WeakReference<MainActivity>? = null

    @JvmStatic
    fun bind(a: MainActivity) {
        host = WeakReference(a)
    }

    @JvmStatic
    fun post(c: Context, msg: String) {
        val a = host?.get()
        if (a != null && !a.isFinishing && !a.isDestroyed) {
            a.runOnUiThread { show(a, msg) }
        } else {
            Toast.makeText(c, msg, Toast.LENGTH_SHORT).show()
        }
    }

    @JvmStatic
    fun show(a: MainActivity, msg: String) {
        if (a.isFinishing || a.isDestroyed) return
        val decor = a.window.decorView as ViewGroup
        dismissNow()

        val low = msg.lowercase(Locale.ROOT)
        val bad = low.contains("gagal") || low.contains("failed") || low.contains("could not")
            || low.contains("denied") || low.contains("ditolak") || low.contains("bukan apk")
            || low.contains("not a valid") || low.contains("dilewati") || low.contains("skipped")
        val good = !bad && (
            low.contains("terpasang") || low.contains("ditambah") || low.contains("diterapkan")
                || low.contains("dipulihkan") || low.contains("dikembalikan") || low.contains("diizinkan")
                || low.contains("installed") || low.contains("applied") || low.contains("restored")
                || low.contains("reset") || low.contains("allowed") || low.contains("dihapus") || low.contains("removed")
        )

        val pill = a.box(LinearLayout.HORIZONTAL).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(14), a.dp(9), a.dp(18), a.dp(9))
            background = a.liquid(22, 0, Lq.T_SHEET)
            elevation = a.dp(10).toFloat()
        }

        val ic = ImageView(a).apply {
            setImageDrawable(Ic(if (bad) "close" else if (good) "check" else "info"))
            setColorFilter(if (bad) MainActivity.RED else if (good) MainActivity.GREEN else 0xFFAEAEB2.toInt())
        }
        val ip = LinearLayout.LayoutParams(a.dp(16), a.dp(16)).apply {
            rightMargin = a.dp(10)
        }
        pill.addView(ic, ip)

        val tv = a.text(msg, 13, 0xFFF2F2F7.toInt()).apply {
            typeface = a.font(1)
            maxLines = 2
            maxWidth = a.dp(380)
            ellipsize = TextUtils.TruncateAt.END
        }
        pill.addView(tv)

        val lp = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = a.dp(16)
        }
        decor.addView(pill, lp)
        cur = pill

        val ease = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
        pill.alpha = 0f
        pill.translationY = -a.dp(26).toFloat()
        pill.scaleX = 0.94f
        pill.scaleY = 0.94f
        pill.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(340).setInterpolator(ease).start()

        val mine: View = pill
        hide = Runnable {
            if (cur !== mine) return@Runnable
            mine.animate().alpha(0f).translationY(-a.dp(18).toFloat()).scaleX(0.96f).scaleY(0.96f)
                .setDuration(220)
                .withEndAction {
                    (mine.parent as? ViewGroup)?.removeView(mine)
                    if (cur === mine) cur = null
                }.start()
        }
        pill.postDelayed(hide, min(4200L, 1700L + 40L * msg.length))
    }

    private fun dismissNow() {
        val v = cur ?: return
        v.animate().cancel()
        hide?.let { v.removeCallbacks(it) }
        (v.parent as? ViewGroup)?.removeView(v)
        cur = null
    }
}
