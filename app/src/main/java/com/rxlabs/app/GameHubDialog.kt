package com.rxlabs.app

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * rXL Game Deck (gaya gamer ROG / RedMagic):
 * - Latar: sampul game diburamkan + cahaya aurora yang bergerak pelan (hanya translasi, ringan di 120Hz)
 * - Panel kaca cair (Liquid) dengan kilau specular & bingkai gradasi, glow area sentuh di semua tombol
 * - Tab segmented kaca dengan thumb yang melar saat berpindah
 * - Tab: Setting Game, Memory Bloat, Pixel Labs (ANGLE, pratinjau before/after)
 * - Semua pengaturan tetap memakai kunci pref yang sama seperti sebelumnya
 */
internal object GameHubDialog {

    private const val BG_BASE = 0xFF050507.toInt()
    private const val TEXT_PRIMARY = 0xFFF5F8FF.toInt()
    private const val TEXT_MUTED = 0xFF8D93A3.toInt()
    private const val ACCENT_BLUE = Deck.ACCENT
    private const val ACCENT_GREEN = Gamer.CYAN
    private const val ACCENT_INDIGO = Gamer.AMBER
    private const val HAIR = Lq.DIV

    /** Batang progres mungil dengan animasi pegas. */
    private class MiniBar(c: Context, private val col: Int) : View(c) {
        private val d = c.resources.displayMetrics.density
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val r = android.graphics.RectF()
        private var frac = 0f
        private var anim: ValueAnimator? = null

        fun set(to: Float) {
            val t = to.coerceIn(0f, 1f)
            anim?.cancel()
            anim = ValueAnimator.ofFloat(frac, t).apply {
                duration = 700
                interpolator = Fx.IOS_SPRING
                addUpdateListener {
                    frac = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), (4f * d).roundToInt())
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.color = 0x26FFFFFF
            r.set(0f, 0f, w, h)
            c.drawRoundRect(r, h, h, p)
            if (frac > 0.005f) {
                p.color = col
                r.set(0f, 0f, max(h, w * frac), h)
                c.drawRoundRect(r, h, h, p)
            }
        }
    }

    /** Grafik garis generik (CPU / RAM / suhu), bergeser halus tiap sampel. */
    private class LineGraph(
        c: Context,
        private val hist: List<Float>,
        private val col: Int,
        private val minSpan: Float,
        private val cap: Float,
        private val hDp: Float,
        private val fmt: (Float) -> String
    ) : View(c) {
        companion object { const val MAX = 60 }
        private val d = c.resources.displayMetrics.density
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * d
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = col
        }
        private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grid = Paint().apply { color = 0x1AFFFFFF; strokeWidth = 1f }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); textSize = 9.5f * d }
        private val path = Path()
        private val fillPath = Path()
        private var shift = 0f
        private var anim: ValueAnimator? = null

        fun push() {
            anim?.cancel()
            anim = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 1400
                interpolator = LinearInterpolator()
                addUpdateListener {
                    shift = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            anim?.cancel()
            super.onDetachedFromWindow()
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), (hDp * d).roundToInt())
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            fillP.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                (col and 0xFFFFFF) or 0x55000000, (col and 0xFFFFFF), Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val padT = 12f * d
            val padB = 20f * d
            val left = 38f * d
            val right = w - 8f * d
            for (i in 0..2) {
                val y = padT + (h - padT - padB) * i / 2f
                c.drawLine(left, y, w, y, grid)
            }
            txt.textAlign = Paint.Align.LEFT
            c.drawText("60s", left, h - 5f * d, txt)
            txt.textAlign = Paint.Align.RIGHT
            c.drawText("NOW", w - 4f * d, h - 5f * d, txt)
            txt.textAlign = Paint.Align.LEFT
            val n = hist.size
            if (n < 2) return
            var lo = Float.MAX_VALUE
            var hi = -Float.MAX_VALUE
            for (v in hist) {
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            val pad = minSpan * 0.25f
            lo = max(0f, lo - pad)
            hi = min(cap, hi + pad)
            if (hi - lo < minSpan) {
                val mid = (hi + lo) / 2f
                lo = max(0f, mid - minSpan / 2f)
                hi = lo + minSpan
            }
            c.drawText(fmt(hi), 2f * d, padT + 3f * d, txt)
            c.drawText(fmt(lo), 2f * d, h - padB, txt)

            val step = (right - left) / (MAX - 1)
            fun px(k: Int) = right - (n - 1 - k) * step + shift * step
            fun py(v: Float) = padT + (h - padT - padB) * (1f - (v - lo) / (hi - lo))
            path.reset()
            var lx = px(0)
            var ly = py(hist[0])
            path.moveTo(lx, ly)
            for (k in 1 until n) {
                val x = px(k)
                val y = py(hist[k])
                val cx = (lx + x) / 2f
                path.cubicTo(cx, ly, cx, y, x, y)
                lx = x
                ly = y
            }
            c.save()
            c.clipRect(left, 0f, w, h)
            fillPath.set(path)
            fillPath.lineTo(lx, h - padB)
            fillPath.lineTo(px(0), h - padB)
            fillPath.close()
            c.drawPath(fillPath, fillP)
            c.drawPath(path, line)
            c.restore()
            dot.color = (col and 0xFFFFFF) or 0x44000000
            c.drawCircle(lx, ly, 6f * d, dot)
            dot.color = col
            c.drawCircle(lx, ly, 3f * d, dot)
        }
    }

    /** Ikon baterai bergambar sendiri (isi mengikuti level). */
    private class BatteryView(c: Context) : View(c) {
        private val d = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = android.graphics.RectF()
        private var level = 0f
        private var charging = false

        fun set(l: Float, ch: Boolean) {
            level = l.coerceIn(0f, 1f)
            charging = ch
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val nub = 5f * d
            val sw = 2f * d
            val col = when {
                charging -> Gamer.CYAN
                level <= 0.15f -> Deck.ACCENT
                else -> 0xFF35E08A.toInt()
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = sw
            p.color = col
            r.set(sw / 2, sw / 2, w - nub - sw / 2, h - sw / 2)
            c.drawRoundRect(r, 6f * d, 6f * d, p)
            p.style = Paint.Style.FILL
            r.set(w - nub, h * 0.32f, w, h * 0.68f)
            c.drawRoundRect(r, 2f * d, 2f * d, p)
            val inL = sw * 2.2f
            val inW = (w - nub - sw * 4.4f) * level
            if (inW > 0f) {
                r.set(inL, inL, inL + max(inW, 4f * d), h - inL)
                c.drawRoundRect(r, 3f * d, 3f * d, p)
            }
        }
    }

    /** Bilah suhu 30–50° dengan penanda posisi. */
    private class TempBar(c: Context) : View(c) {
        private val d = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = android.graphics.RectF()
        private val clip = Path()
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f * d }
        private var temp = 0f

        fun set(t: Float) {
            temp = t
            invalidate()
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), (48f * d).roundToInt())
        }

        private fun xAt(v: Float, w: Float) = ((v - 30f) / 20f).coerceIn(0f, 1f) * w

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val top = 12f * d
            val bh = 7f * d
            clip.reset()
            r.set(0f, top, w, top + bh)
            clip.addRoundRect(r, bh, bh, Path.Direction.CW)
            c.save()
            c.clipPath(clip)
            p.style = Paint.Style.FILL
            p.color = 0x6635E08A
            c.drawRect(0f, top, xAt(40f, w), top + bh, p)
            p.color = 0x66FFB020
            c.drawRect(xAt(40f, w), top, xAt(45f, w), top + bh, p)
            p.color = 0x66FF2A3D
            c.drawRect(xAt(45f, w), top, w, top + bh, p)
            c.restore()
            val labels = floatArrayOf(30f, 40f, 45f, 50f)
            for (v in labels) {
                txt.color = when {
                    v == 40f -> Gamer.AMBER
                    v == 45f -> Deck.ACCENT
                    else -> 0x99FFFFFF.toInt()
                }
                txt.textAlign = when (v) {
                    30f -> Paint.Align.LEFT
                    50f -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                c.drawText("${v.toInt()}°", xAt(v, w), top + bh + 17f * d, txt)
            }
            if (temp > 0f) {
                p.color = when {
                    temp >= 45f -> Deck.ACCENT
                    temp >= 40f -> Gamer.AMBER
                    else -> 0xFF35E08A.toInt()
                }
                val mx = xAt(temp, w)
                r.set(mx - 2.5f * d, top - 5f * d, mx + 2.5f * d, top + bh + 5f * d)
                c.drawRoundRect(r, 3f * d, 3f * d, p)
            }
        }
    }

    private class BloatApp(val label: String, val pkg: String, val icon: Drawable, val system: Boolean)

    /** Segmented kaca: thumb melar saat berpindah ala iOS 26. */
    private class Segmented(
        c: Context,
        private val labels: List<String>,
        private val fSemi: Typeface?,
        private val fBold: Typeface?,
        private val onPick: (Int) -> Unit
    ) : DragPill(c) {
        private val d = c.resources.displayMetrics.density
        private val pad = (4f * d).roundToInt()
        private val thumb = View(c)
        private val row = LinearLayout(c)
        private val tvs = ArrayList<TextView>()
        private var segW = 0f
        private var cur = 0
        private var shown = 0f
        private var anim: ValueAnimator? = null

        init {
            background = Gamer.panel(d, 10f, 0xCC0B0C10.toInt(), 0x30FFFFFF)
            clipToOutline = true
            thumb.background = Deck.primary(d, 8f)
            addView(thumb, LayoutParams(0, (38f * d).roundToInt()).apply {
                leftMargin = pad
                topMargin = pad
            })
            row.orientation = LinearLayout.HORIZONTAL
            addView(row, LayoutParams(-1, -1).apply { setMargins(pad, pad, pad, pad) })
            for ((i, s) in labels.withIndex()) {
                val tv = TextView(c).apply {
                    text = s.uppercase(Locale.ROOT)
                    textSize = 11.5f
                    letterSpacing = 0.06f
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setOnClickListener {
                        if (cur != i) {
                            Sfx.click()
                            select(i, true)
                            onPick(i)
                        }
                    }
                }
                tvs.add(tv)
                row.addView(tv, LinearLayout.LayoutParams(0, (38f * d).roundToInt(), 1f))
            }
            style(0)
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            segW = (w - pad * 2f) / labels.size
            val lp = thumb.layoutParams
            lp.width = segW.roundToInt()
            thumb.layoutParams = lp
            thumb.translationX = segW * shown
        }

        override fun onMeasure(w: Int, h: Int) {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec((46f * d).roundToInt(), MeasureSpec.EXACTLY))
        }

        private fun style(sel: Int) {
            for ((i, tv) in tvs.withIndex()) {
                tv.setTextColor(if (i == sel) TEXT_PRIMARY else TEXT_MUTED)
                tv.typeface = if (i == sel) fBold else fSemi
            }
        }

        private var dragHover = -1

        private fun posAt(x: Float): Float {
            if (segW <= 0f) return cur.toFloat()
            return ((x - pad) / segW - 0.5f).coerceIn(0f, (labels.size - 1).toFloat())
        }

        override fun dragStart(x: Float) {
            anim?.removeAllListeners()
            anim?.cancel()
            dragHover = cur
            thumb.animate().cancel()
            thumb.scaleX = 1.12f
            thumb.scaleY = 1.1f
            dragMove(x)
        }

        override fun dragMove(x: Float) {
            val pos = posAt(x)
            shown = pos
            thumb.translationX = segW * pos
            val h = pos.roundToInt()
            if (h != dragHover) {
                dragHover = h
                style(h)
                Sfx.click()
            }
        }

        override fun dragEnd(x: Float, cancel: Boolean) {
            val pos = posAt(x)
            shown = pos
            val target = if (cancel) cur else pos.roundToInt()
            if (target != cur) {
                Sfx.click()
                select(target, true)
                onPick(target)
            } else {
                select(cur, true)
            }
            dragHover = -1
        }

        fun select(i: Int, animate: Boolean) {
            val from = shown
            cur = i
            style(i)
            anim?.removeAllListeners()
            anim?.cancel()
            if (!animate || segW <= 0f) {
                shown = i.toFloat()
                thumb.translationX = segW * shown
                return
            }
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 520
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val t = it.animatedValue as Float
                    val e = Fx.IOS_BOUNCE.getInterpolation(t)
                    shown = from + (i - from) * e
                    thumb.translationX = segW * shown
                    val stretch = 1f + 0.18f * sin(PI * min(1.0, t * 1.15)).toFloat()
                    thumb.scaleX = stretch
                    thumb.scaleY = 1f - 0.04f * (stretch - 1f) / 0.18f
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        shown = i.toFloat()
                        thumb.translationX = segW * shown
                        thumb.scaleX = 1f
                        thumb.scaleY = 1f
                    }
                })
                start()
            }
        }
    }

    fun show(
        act: MainActivity,
        pkgInfo: PackageInfo,
        gameTitle: String,
        art: Drawable?,
        accent: Int,
        bgCol: Int,
        fSemi: Typeface?,
        fBold: Typeface?,
        onPlay: () -> Unit
    ) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).roundToInt()

        val pref = act.pref
        val pkg = pkgInfo.packageName
        val isPort = act.isPort()
        val tint = Deck.ACCENT

        fun glass(r: Float, kind: Int = 0, tintCol: Int = 0): Drawable =
            Deck.glass(d, if (r >= 90f) 99f else r, kind, tintCol)

        val dlg = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dlg.window?.apply {
            attributes?.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setDecorFitsSystemWindows(false)
            setBackgroundDrawable(ColorDrawable(BG_BASE))
        }

        val root = FrameLayout(act).apply { setBackgroundColor(BG_BASE) }

        // ===== Latar gamer: sampul game diredupkan + cahaya merah =====
        root.addView(DeckBackdrop(act, softBlur(act, art)), FrameLayout.LayoutParams(-1, -1))

        val shell = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            shell.setPadding(b.left + dp(20f), ins.safeTop(root) + dp(14f), b.right + dp(20f), b.bottom + dp(14f))
            ins
        }
        shell.setPadding(dp(20f), dp(14f), dp(20f), dp(14f))

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(act).apply {
            text = s
            textSize = size
            setTextColor(color)
            typeface = if (bold) fBold else fSemi
        }

        fun circleBtn(icon: String, onClick: () -> Unit): FrameLayout = FrameLayout(act).apply {
            isClickable = true
            isFocusable = true
            background = glass(99f, 0)
            addView(ImageView(act).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(TEXT_PRIMARY)
            }, FrameLayout.LayoutParams(dp(19f), dp(19f), Gravity.CENTER))
            setOnClickListener { onClick() }
            Fx.press(this)
        }

        // ===== Panel hero / info (kiri di landscape, atas di portrait) =====
        var closing = false
        fun close(after: () -> Unit) {
            if (closing) return
            closing = true
            shell.animate().cancel()
            shell.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(190)
                .setInterpolator(Fx.IOS_EXIT).withLayer()
                .withEndAction { after() }.start()
        }

        val backBtn = circleBtn("back") {
            Sfx.back()
            close { dlg.dismiss() }
        }

        // ===== Bar atas: info game (kiri) + status perangkat (kanan) =====
        val playBtn = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            if (isPort) setPadding(dp(18f), dp(13f), dp(22f), dp(13f))
            else setPadding(dp(30f), dp(15f), dp(36f), dp(15f))
            background = Deck.primary(d, 99f)
            elevation = dp(8f).toFloat()
            setOnClickListener {
                Sfx.game()
                close {
                    dlg.dismiss()
                    onPlay()
                }
            }
        }
        playBtn.addView(ImageView(act).apply {
            val dr = Ic("play")
            dr.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
            setImageDrawable(dr)
        }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { rightMargin = dp(9f) })
        playBtn.addView(tv(act.t("Mainkan", "Play").uppercase(Locale.ROOT), if (isPort) 14f else 17f, 0xFFFFFFFF.toInt(), true).apply { letterSpacing = 0.1f })
        Fx.press(playBtn)

        val gamePill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glass(99f, 0)
            setPadding(dp(8f), dp(8f), dp(22f), dp(8f))
        }
        gamePill.addView(ImageView(act).apply {
            setImageDrawable(try { act.packageManager.getApplicationIcon(pkg) } catch (_: Throwable) { art })
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(11f).toFloat())
            }
        }, LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { rightMargin = dp(12f) })
        gamePill.addView(tv(gameTitle, 17f, TEXT_PRIMARY, true).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            if (!isPort) maxWidth = dp(300f)
        }, if (isPort) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2))

        val clockTv = tv("", 15f, TEXT_PRIMARY, true)
        val tvBatPct = tv("—", 15f, TEXT_PRIMARY, true)
        val sbBat = BatteryView(act)
        val ivNet = ImageView(act).apply {
            setImageDrawable(Ic("wifi"))
            setColorFilter(TEXT_PRIMARY)
        }
        val ivVol = ImageView(act).apply {
            setImageDrawable(Ic("volume"))
            setColorFilter(TEXT_PRIMARY)
        }
        val statusPill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glass(99f, 0)
            setPadding(dp(20f), dp(11f), dp(22f), dp(11f))
        }
        if (!isPort) statusPill.addView(ivNet, LinearLayout.LayoutParams(dp(21f), dp(21f)).apply { rightMargin = dp(16f) })
        statusPill.addView(sbBat, LinearLayout.LayoutParams(dp(28f), dp(14f)).apply { rightMargin = dp(8f) })
        statusPill.addView(tvBatPct)
        if (!isPort) statusPill.addView(ivVol, LinearLayout.LayoutParams(dp(21f), dp(21f)).apply { leftMargin = dp(16f) })
        statusPill.addView(clockTv, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16f) })

        // ===== Konten kanan =====
        val contentHost = FrameLayout(act)
        var currentTab = 0

        val tvTemp = TextView(act)
        val tvPing = TextView(act)
        val tvFps = TextView(act)
        val tvCpu = TextView(act)
        val tvRam = TextView(act)
        val tvBat = TextView(act)
        val barTemp = MiniBar(act, 0xFFFF9F0A.toInt())
        val barCpu = MiniBar(act, ACCENT_BLUE)
        val barRam = MiniBar(act, ACCENT_GREEN)
        val barBat = MiniBar(act, 0xFF64D2FF.toInt())

        // chip ringkasan profil (diperbarui langsung)
        val chipVals = HashMap<String, TextView>()
        fun refreshChips() {
            val curRes = GameCfg.SCALE[pref.getInt(GameCfg.key(pkg, "res"), 0).coerceIn(0, GameCfg.SCALE.lastIndex)]
            val curFps = GameCfg.FPS[pref.getInt(GameCfg.key(pkg, "fps"), 0).coerceIn(0, GameCfg.FPS.lastIndex)]
            val curHz = GameCfg.HZ[pref.getInt(GameCfg.key(pkg, "hz"), 0).coerceIn(0, GameCfg.HZ.lastIndex)]
            chipVals["res"]?.text = "$curRes%"
            chipVals["fps"]?.text = if (curFps == 0) "Auto" else "$curFps FPS"
            chipVals["hz"]?.text = if (curHz == 0) "Auto" else "$curHz Hz"
            chipVals["boost"]?.text = if (pref.getBoolean(GameCfg.key(pkg, "perf"), false)) "ON" else "OFF"
            chipVals["sum"]?.text = "$curRes% · " + (if (curFps == 0) "Auto" else "$curFps") + " FPS · " + (if (curHz == 0) "Auto" else "$curHz") + " Hz"
            val dispHz = try { act.display?.refreshRate?.roundToInt() ?: 60 } catch (_: Throwable) { 60 }
            tvFps.text = (if (curFps > 0) curFps else if (curHz > 0) curHz else dispHz).toString()
        }

        // ----- builder umum -----
        fun makeCard(): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(24f, 0)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) }
        }

        fun sectionLabel(s: String): TextView = tv(s.uppercase(Locale.ROOT), 10.5f, TEXT_MUTED, true).apply {
            letterSpacing = 0.14f
            setPadding(dp(2f), dp(2f), 0, dp(8f))
            val bar = GradientDrawable().apply {
                setColor(Deck.ACCENT)
                setSize(dp(3f), dp(11f))
            }
            setCompoundDrawablesWithIntrinsicBounds(bar, null, null, null)
            compoundDrawablePadding = dp(8f)
        }

        fun divider(parent: LinearLayout) {
            parent.addView(View(act).apply { setBackgroundColor(HAIR) }, LinearLayout.LayoutParams(-1, 1).apply {
                leftMargin = dp(18f)
                rightMargin = dp(18f)
            })
        }

        fun switchRow(
            grp: LinearLayout, title: String, sub: String?, initial: Boolean, dividerTop: Boolean,
            onColor: Int = Deck.ACCENT, onToggle: (Boolean) -> Unit
        ): DeckSwitch {
            if (dividerTop) divider(grp)
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setPadding(dp(18f), dp(13f), dp(16f), dp(13f))
            }
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(title, 14f, TEXT_PRIMARY, true))
            if (!sub.isNullOrEmpty()) col.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(2f), 0, 0) })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12f) })
            val sw = DeckSwitch(act, initial, onColor)
            row.addView(sw)
            row.setOnClickListener {
                Sfx.click()
                val next = !sw.isOn()
                sw.set(next, true)
                onToggle(next)
            }
            Fx.pressFlat(row)
            grp.addView(row, LinearLayout.LayoutParams(-1, -2))
            return sw
        }

        fun sliderRow(
            grp: LinearLayout, title: String, minVal: Int, maxVal: Int, initial: Int, dividerTop: Boolean,
            formatVal: (Int) -> String, onChanged: (Int) -> Unit
        ): Pair<LiquidSlider, TextView> {
            if (dividerTop) divider(grp)
            val wrap = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(13f), dp(18f), dp(8f))
            }
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(tv(title, 14f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f))
            val valTv = tv(formatVal(initial), 12.5f, TEXT_PRIMARY, true).apply {
                setPadding(dp(11f), dp(4f), dp(11f), dp(4f))
                background = glass(99f, 2)
            }
            top.addView(valTv)
            wrap.addView(top, LinearLayout.LayoutParams(-1, -2))
            val sl = LiquidSlider(act, (maxVal - minVal).coerceAtLeast(1), (initial - minVal), tint)
            sl.onLabel = { valTv.text = formatVal(minVal + it) }
            sl.onChange = { onChanged(minVal + it) }
            wrap.addView(sl, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = -dp(8f); rightMargin = -dp(8f) })
            grp.addView(wrap, LinearLayout.LayoutParams(-1, -2))
            return sl to valTv
        }

        fun actionRow(
            grp: LinearLayout, title: String, sub: String, btnLabel: String, primary: Boolean,
            dividerTop: Boolean, onClick: () -> Unit
        ) {
            if (dividerTop) divider(grp)
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18f), dp(12f), dp(14f), dp(12f))
            }
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(title, 14f, TEXT_PRIMARY, true))
            col.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(2f), 0, 0) })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12f) })
            val btn = tv(btnLabel, 12.5f, if (primary) 0xFFFFFFFF.toInt() else TEXT_PRIMARY, true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(18f), dp(9f), dp(18f), dp(9f))
                background = if (primary) Deck.primary(d, 9f) else glass(99f, 1)
                setOnClickListener { Sfx.click(); onClick() }
            }
            Fx.press(btn)
            row.addView(btn)
            grp.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        fun statTile(label: String, value: TextView, bar: MiniBar): LinearLayout = LinearLayout(act).apply {
            // view statis dipakai ulang antar render tab: lepas dulu dari induk lama
            (value.parent as? ViewGroup)?.removeView(value)
            (bar.parent as? ViewGroup)?.removeView(bar)
            orientation = LinearLayout.VERTICAL
            background = glass(20f, 0)
            setPadding(dp(14f), dp(12f), dp(14f), dp(13f))
            addView(tv(label, 9.5f, TEXT_MUTED, true).apply { letterSpacing = 0.1f })
            value.apply {
                text = "—"
                textSize = 19f
                setTextColor(TEXT_PRIMARY)
                typeface = fBold
                setPadding(0, dp(3f), 0, dp(9f))
            }
            addView(value)
            addView(bar, LinearLayout.LayoutParams(-1, -2))
        }

        fun toggleTile(
            icon: String, title: String, prefKey: String, onColor: Int, extra: ((Boolean) -> Unit)? = null
        ): LinearLayout {
            var on = pref.getBoolean(GameCfg.key(pkg, prefKey), false)
            val tile = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                setPadding(dp(14f), dp(13f), dp(14f), dp(13f))
            }
            val ic = ImageView(act).apply { setImageDrawable(Ic(icon)) }
            tile.addView(ic, LinearLayout.LayoutParams(dp(22f), dp(22f)))
            tile.addView(tv(title, 12.5f, TEXT_PRIMARY, true).apply {
                setPadding(0, dp(14f), 0, 0)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            val st = tv("", 11f, TEXT_MUTED)
            tile.addView(st)
            fun paint() {
                tile.background = if (on) glass(20f, 1, (onColor and 0xFFFFFF) or 0x66000000) else glass(20f, 0)
                ic.setColorFilter(if (on) 0xFFFFFFFF.toInt() else 0xFFB4BED0.toInt())
                st.text = if (on) act.t("Aktif", "On") else act.t("Mati", "Off")
                st.setTextColor(if (on) 0xFFFFFFFF.toInt() else TEXT_MUTED)
            }
            paint()
            tile.setOnClickListener {
                Sfx.click()
                on = !on
                paint()
                pref.edit().putBoolean(GameCfg.key(pkg, prefKey), on).apply()
                extra?.invoke(on)
                refreshChips()
            }
            Fx.press(tile)
            return tile
        }

        fun tilesRow(vararg items: View): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((i, v) in items.withIndex()) {
                addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (i < items.size - 1) rightMargin = dp(10f)
                })
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
        }

        fun scroller(list: LinearLayout): ScrollView = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(0, 0, 0, dp(8f))
            addView(list)
        }

        // ----- isi tiap tab -----
        fun tabPixel(): View {
            val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val sky = Deck.ACCENT
            val levels = GameCfg.PX_LEVELS
            val presets = GameCfg.PX_PRESETS

            // ----- pratinjau Before | After -----
            val previewH = if (isPort) ((act.resources.displayMetrics.widthPixels - dp(40f)) * 0.62f).toInt() else dp(210f)
            val preview = PixelPreview(act, fBold, act.t("Tahan: Before", "Hold: Before"))
            list.addView(preview, LinearLayout.LayoutParams(-1, previewH).apply { bottomMargin = dp(14f) })

            // ----- kartu game + saklar aktif -----
            val gameCard = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glass(24f, 0)
                setPadding(dp(14f), dp(12f), dp(16f), dp(12f))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16f) }
            }
            gameCard.addView(ImageView(act).apply {
                setImageDrawable(act.packageManager.getApplicationIcon(pkg))
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(11f).toFloat())
                }
            }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { rightMargin = dp(14f) })
            val gameCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            gameCol.addView(tv(gameTitle, 16f, TEXT_PRIMARY, true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            gameCol.addView(tv(act.t("Aktifkan untuk $gameTitle", "Enable for $gameTitle"), 12.5f, TEXT_MUTED).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            gameCard.addView(gameCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12f) })
            val swEnable = DeckSwitch(act, GameCfg.pxEnabled(pref, pkg), ACCENT_BLUE)
            gameCard.addView(swEnable)
            list.addView(gameCard)

            // ----- kontrol (redup saat dimatikan) -----
            val ctrl = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

            ctrl.addView(tv("Preset", 16f, TEXT_PRIMARY, true).apply { setPadding(dp(2f), 0, 0, dp(10f)) })
            val chipRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            val chips = ArrayList<TextView>()
            for (i in presets.indices) {
                val b = tv(presets[i], 11.5f, TEXT_MUTED).apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(4f), dp(12f), dp(4f), dp(12f))
                }
                Fx.press(b)
                chips.add(b)
                chipRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < presets.lastIndex) rightMargin = dp(6f) })
            }
            ctrl.addView(chipRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18f) })

            val levelHead = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            levelHead.addView(tv("Texture Detail", 16f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f))
            val levelName = tv("", 16f, sky, true)
            levelHead.addView(levelName)
            ctrl.addView(levelHead, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(2f); bottomMargin = dp(4f) })

            lateinit var swSharp: DeckSwitch
            lateinit var swHard: DeckSwitch
            val toggles = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }

            fun refresh() {
                val lv = GameCfg.pxLevel(pref, pkg)
                val sharp = GameCfg.pxSharp(pref, pkg)
                val hard = GameCfg.pxHard(pref, pkg)
                val cur = GameCfg.pxPreset(pref, pkg)
                for ((i, b) in chips.withIndex()) {
                    val on = i == cur
                    b.setTextColor(if (on) 0xFFFFFFFF.toInt() else TEXT_MUTED)
                    b.typeface = if (on) fBold else fSemi
                    b.background = if (on) Deck.primary(d, 9f) else glass(99f, 2)
                }
                levelName.text = levels[lv]
                toggles.alpha = if (lv == 0) 0.5f else 1f
                preview.setAfter(PixelScene.render(lv, sharp, hard), sharp)
            }

            val slider = StopSlider(act, levels, fSemi, fBold, sky, TEXT_MUTED) { lv ->
                if (lv != GameCfg.pxLevel(pref, pkg)) pref.edit().putInt(GameCfg.pxKey(pkg, "preset"), GameCfg.PX_CUSTOM).apply()
                pref.edit().putInt(GameCfg.pxKey(pkg, "level"), lv).apply()
                refresh()
            }
            slider.setLevel(GameCfg.pxLevel(pref, pkg), false)
            ctrl.addView(slider, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })

            fun toggleCard(title: String, sub: String, key: String, initial: Boolean): Pair<LinearLayout, DeckSwitch> {
                val card = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    background = glass(24f, 0)
                    setPadding(dp(16f), dp(14f), dp(14f), dp(14f))
                }
                val top = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                top.addView(tv(title, 14f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8f) })
                val sw = DeckSwitch(act, initial, ACCENT_BLUE)
                top.addView(sw)
                card.addView(top)
                card.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(8f), 0, 0) })
                card.setOnClickListener {
                    Sfx.click()
                    val next = !sw.isOn()
                    sw.set(next, true)
                    pref.edit()
                        .putBoolean(GameCfg.pxKey(pkg, key), next)
                        .putInt(GameCfg.pxKey(pkg, "preset"), GameCfg.PX_CUSTOM)
                        .apply()
                    refresh()
                }
                Fx.press(card)
                return card to sw
            }

            val sharpCard = toggleCard(
                "Sharp Pixels",
                act.t("Tepi tekstur kotak tajam. Matikan untuk blur halus.", "Blocky texture edges. Turn off for a soft blur."),
                "sharp", GameCfg.pxSharp(pref, pkg)
            )
            val hardCard = toggleCard(
                "Hard Distance Steps",
                act.t("Perubahan detail dekat ke jauh jadi berundak.", "Near-to-far detail changes become stepped."),
                "hard", GameCfg.pxHard(pref, pkg)
            )
            swSharp = sharpCard.second
            swHard = hardCard.second
            toggles.addView(sharpCard.first, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6f) })
            toggles.addView(hardCard.first, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6f) })
            ctrl.addView(toggles, LinearLayout.LayoutParams(-1, -2))

            for ((i, b) in chips.withIndex()) {
                b.setOnClickListener {
                    Sfx.click()
                    GameCfg.pxSelectPreset(pref, pkg, i)
                    slider.setLevel(GameCfg.pxLevel(pref, pkg), true)
                    swSharp.set(GameCfg.pxSharp(pref, pkg), true)
                    swHard.set(GameCfg.pxHard(pref, pkg), true)
                    refresh()
                }
            }

            val ctrlHost = FrameLayout(act)
            ctrlHost.addView(ctrl)
            val blocker = View(act).apply { isClickable = true }
            ctrlHost.addView(blocker, FrameLayout.LayoutParams(-1, -1))
            fun paintEnabled() {
                val on = swEnable.isOn()
                ctrl.alpha = if (on) 1f else 0.4f
                blocker.visibility = if (on) View.GONE else View.VISIBLE
            }
            gameCard.isClickable = true
            gameCard.setOnClickListener {
                Sfx.click()
                val next = !swEnable.isOn()
                swEnable.set(next, true)
                pref.edit().putBoolean(GameCfg.pxKey(pkg, "enabled"), next).apply()
                paintEnabled()
            }
            Fx.press(gameCard)
            list.addView(ctrlHost)

            paintEnabled()
            refresh()
            return scroller(list)
        }

        // ===== state tab Performa / Baterai =====
        val skip = setOf(pkg, act.packageName)
        val cpuHist = ArrayList<Float>()
        val ramHist = ArrayList<Float>()
        val tempHist = ArrayList<Float>()
        val perfVals = arrayOfNulls<TextView>(3)
        var perfMetric = 1
        var perfGraph: LineGraph? = null
        var tvRamDetail: TextView? = null
        var tvPerfUsed: TextView? = null
        var heavyHost: LinearLayout? = null
        var heavyLoading = false
        var batUpdate: ((Intent) -> Unit)? = null
        var tick = 0
        var tStart = 0f
        var tSum = 0f
        var tCnt = 0
        var tMax = 0f
        val sessStart = System.currentTimeMillis()
        var bloatApps: List<BloatApp>? = null
        var appsLoading = false
        val appCbs = ArrayList<() -> Unit>()
        lateinit var goTab: (Int) -> Unit
        val pingHist = ArrayList<Float>()
        var pingNow = -1
        var pingMin = Int.MAX_VALUE
        var pingMax = 0
        var pingSum = 0L
        var pingCnt = 0
        var pinging = false
        var netGraph: LineGraph? = null
        var netRefresh: (() -> Unit)? = null
        var netTypeName = "—"
        var netOn = true
        var netDown = 0
        var netUp = 0
        var netIconName = "wifi"
        val pingHosts = arrayOf("1.1.1.1", "8.8.8.8", "9.9.9.9")
        val pingNames = arrayOf("Cloudflare", "Google", "Quad9")

        fun pushH(l: ArrayList<Float>, v: Float) {
            l.add(v)
            while (l.size > LineGraph.MAX) l.removeAt(0)
        }

        fun readNet() {
            try {
                val cm = act.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                val nc = cm?.getNetworkCapabilities(cm.activeNetwork)
                if (nc == null) {
                    netOn = false
                    netTypeName = "Offline"
                    netDown = 0
                    netUp = 0
                    return
                }
                netOn = true
                netTypeName = when {
                    nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> act.t("Seluler", "Cellular")
                    nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    else -> act.t("Lainnya", "Other")
                }
                netDown = nc.linkDownstreamBandwidthKbps / 1000
                netUp = nc.linkUpstreamBandwidthKbps / 1000
            } catch (_: Throwable) {
                netTypeName = "—"
            }
        }

        fun doPing() {
            if (pinging) return
            pinging = true
            val host = pingHosts[pref.getInt("deck:pingsrv", 0).coerceIn(0, pingHosts.lastIndex)]
            Thread {
                var ms = -1
                try {
                    val t0 = System.nanoTime()
                    java.net.Socket().use { s -> s.connect(java.net.InetSocketAddress(host, 443), 1500) }
                    ms = ((System.nanoTime() - t0) / 1_000_000L).toInt()
                } catch (_: Throwable) {
                }
                act.runOnUiThread {
                    pinging = false
                    if (dlg.isShowing) {
                        pingNow = ms
                        tvPing.text = if (ms >= 0) "$ms ms" else "—"
                        if (ms >= 0) {
                            pushH(pingHist, ms.toFloat())
                            if (ms < pingMin) pingMin = ms
                            if (ms > pingMax) pingMax = ms
                            pingSum += ms
                            pingCnt++
                        }
                        netRefresh?.invoke()
                    }
                }
            }.start()
        }

        fun ensureApps(cb: () -> Unit) {
            if (bloatApps != null) {
                cb()
                return
            }
            appCbs.add(cb)
            if (appsLoading) return
            appsLoading = true
            Thread {
                val pm = act.packageManager
                val found = pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
                )
                val seen = HashSet<String>()
                val out = ArrayList<BloatApp>()
                for (ri in found) {
                    val ai = ri.activityInfo.applicationInfo
                    if (!seen.add(ai.packageName)) continue
                    val sys = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (ai.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    out.add(BloatApp(ai.loadLabel(pm).toString(), ai.packageName, ai.loadIcon(pm), sys))
                }
                out.sortBy { it.label.lowercase(Locale.ROOT) }
                act.runOnUiThread {
                    bloatApps = out
                    appsLoading = false
                    val cbs = ArrayList(appCbs)
                    appCbs.clear()
                    if (dlg.isShowing) for (f in cbs) f()
                }
            }.start()
        }

        fun styleChip(tv: TextView, on: Boolean, colr: Int) {
            tv.setTextColor(if (on) 0xFFFFFFFF.toInt() else TEXT_MUTED)
            tv.background = GradientDrawable().apply {
                cornerRadius = dp(99f).toFloat()
                if (on) {
                    setColor((colr and 0xFFFFFF) or 0x88000000.toInt())
                    setStroke(dp(1f), colr)
                } else {
                    setColor(0x14FFFFFF)
                    setStroke(dp(1f), 0x26FFFFFF)
                }
            }
        }

        fun pillBtn(label: String, primary: Boolean, onClick: () -> Unit): TextView =
            tv(label, 12.5f, if (primary) 0xFFFFFFFF.toInt() else TEXT_PRIMARY, true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
                background = if (primary) Deck.primary(d, 9f) else glass(99f, 1)
                setOnClickListener { Sfx.click(); onClick() }
                Fx.press(this)
            }

        fun cols(left: View, right: View): LinearLayout = LinearLayout(act).apply {
            orientation = if (isPort) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (isPort) {
                addView(left, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4f) })
                addView(right, LinearLayout.LayoutParams(-1, -2))
            } else {
                addView(left, LinearLayout.LayoutParams(0, -2, 1.65f).apply { rightMargin = dp(14f) })
                addView(right, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }

        fun cardPad(): LinearLayout = makeCard().apply { setPadding(dp(16f), dp(14f), dp(16f), dp(14f)) }

        fun refreshPerfTexts() {
            if (cpuHist.isNotEmpty()) perfVals[0]?.text = "${cpuHist.last().roundToInt()}%"
            if (ramHist.isNotEmpty()) perfVals[1]?.text = "${ramHist.last().roundToInt()}%"
            if (tempHist.isNotEmpty()) perfVals[2]?.text = String.format(Locale.US, "%.1f°C", tempHist.last())
        }

        // ----- app berat di background (butuh Shizuku/Root) -----
        fun renderHeavy(items: List<Pair<BloatApp, Long>>?, msg: String?, onStop: (BloatApp) -> Unit) {
            val host = heavyHost ?: return
            host.removeAllViews()
            if (items == null) {
                host.addView(tv(msg ?: "", 12f, TEXT_MUTED).apply {
                    setPadding(0, dp(8f), 0, dp(8f))
                    if (msg != null && msg.startsWith("»")) {
                        isClickable = true
                        setTextColor(Deck.ACCENT)
                        setOnClickListener { Sfx.click(); ActivationCenter.show(act) { } }
                    }
                })
                return
            }
            if (items.isEmpty()) {
                host.addView(tv(act.t("Tidak ada app berat.", "No heavy apps."), 12f, TEXT_MUTED).apply { setPadding(0, dp(8f), 0, dp(8f)) })
                return
            }
            for ((a, kb) in items) {
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6f), 0, dp(6f))
                }
                row.addView(ImageView(act).apply { setImageDrawable(a.icon) },
                    LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { rightMargin = dp(12f) })
                row.addView(tv(a.label, 13.5f, TEXT_PRIMARY, true).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8f) })
                row.addView(tv("${kb / 1024} MB", 12f, TEXT_MUTED),
                    LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10f) })
                val stop = tv("Stop", 11.5f, Deck.ACCENT, true).apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(99f).toFloat()
                        setColor(0x22FF2A3D)
                        setStroke(dp(1f), 0x99FF2A3D.toInt())
                    }
                    setOnClickListener { Sfx.click(); onStop(a) }
                }
                Fx.press(stop)
                row.addView(stop)
                host.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        }

        fun loadHeavy() {
            if (heavyLoading) return
            val apps = bloatApps ?: return
            heavyLoading = true
            Thread {
                var items: List<Pair<BloatApp, Long>>? = null
                var msg: String? = null
                try {
                    if (!GameCfg.envReady(pref)) {
                        msg = "» " + act.t("Aktifkan Shizuku/Root di Activation Center untuk melihat app berat.",
                            "Enable Shizuku/Root in Activation Center to see heavy apps.")
                    } else {
                        val txt = GameCfg.sh("dumpsys meminfo 2>/dev/null | sed -n '/Total PSS by process:/,/Total PSS by OOM adjustment:/p'")
                        val rx = Regex("^\\s*([\\d.,]+)K: (\\S+)")
                        val byPkg = HashMap<String, Long>()
                        for (line in txt.lines()) {
                            val m = rx.find(line) ?: continue
                            val kb = m.groupValues[1].replace(",", "").replace(".", "").toLongOrNull() ?: continue
                            val p = m.groupValues[2].substringBefore(':')
                            byPkg[p] = (byPkg[p] ?: 0L) + kb
                        }
                        val lookup = apps.filter { !it.system && it.pkg !in skip }.associateBy { it.pkg }
                        items = byPkg.entries.mapNotNull { e -> lookup[e.key]?.let { it to e.value } }
                            .sortedByDescending { it.second }.take(5)
                    }
                } catch (e: Throwable) {
                    msg = e.message ?: e.toString()
                }
                act.runOnUiThread {
                    heavyLoading = false
                    if (!dlg.isShowing) return@runOnUiThread
                    renderHeavy(items, msg) { a ->
                        Thread {
                            val err = GameCfg.run(pref, "am force-stop " + a.pkg)
                            act.runOnUiThread {
                                act.toast(if (err == null) act.t("${a.label} dihentikan", "${a.label} stopped") else err)
                                loadHeavy()
                            }
                        }.start()
                    }
                }
            }.start()
        }

        // ----- otomatisasi + pemilih app bloat -----
        fun bloatSection(list: LinearLayout) {
            list.addView(sectionLabel(act.t("Otomatisasi", "Automation")))
            val g1 = makeCard()
            switchRow(g1, act.t("RAM Boost Otomatis", "Auto RAM Boost"),
                act.t("Saat masuk game: bersihkan/hentikan app bloat terpilih (kosong = semua background).",
                    "On launch: clean/stop the selected bloat apps (none selected = all background)."),
                pref.getBoolean(GameCfg.key(pkg, "ram"), false), false
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "ram"), it).apply() }
            list.addView(g1)

            list.addView(sectionLabel(act.t("Pilih App Bloat", "Pick Bloat Apps")))
            val bCard = makeCard()
            val tvSel = tv("", 11.5f, TEXT_MUTED).apply { setPadding(dp(18f), dp(10f), dp(18f), dp(10f)) }
            val listHost = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

            fun updateSel() {
                val (c, s) = GameCfg.bloatCounts(pref)
                tvSel.text = if (c + s == 0) act.t("Belum ada app dipilih.", "No apps selected.")
                else act.t("$c dibersihkan · $s dihentikan", "$c to clean · $s to stop")
            }

            fun buildRows() {
                listHost.removeAllViews()
                val apps = bloatApps
                if (apps == null) {
                    listHost.addView(tv(act.t("Memuat daftar app…", "Loading apps…"), 12f, TEXT_MUTED).apply {
                        setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
                    })
                    return
                }
                val showSys = pref.getBoolean("bloat:sys", false)
                var first = true
                for (a in apps) {
                    if (a.system && !showSys) continue
                    if (a.pkg in skip) continue
                    if (!first) divider(listHost)
                    first = false
                    val row = LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(16f), dp(10f), dp(12f), dp(10f))
                    }
                    row.addView(ImageView(act).apply { setImageDrawable(a.icon) },
                        LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { rightMargin = dp(12f) })
                    val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
                    col.addView(tv(a.label, 13.5f, TEXT_PRIMARY, true).apply {
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    col.addView(tv(a.pkg, 10.5f, TEXT_MUTED).apply {
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.MIDDLE
                    })
                    row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8f) })
                    val cClean = tv(act.t("Bersihkan", "Clean"), 10.5f, TEXT_MUTED, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
                    }
                    val cStop = tv(act.t("Hentikan", "Stop"), 10.5f, TEXT_MUTED, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
                    }
                    fun paint() {
                        val m = GameCfg.bloatMode(pref, a.pkg)
                        styleChip(cClean, m == 1, ACCENT_GREEN)
                        styleChip(cStop, m == 2, Deck.ACCENT)
                    }
                    paint()
                    cClean.setOnClickListener {
                        Sfx.click()
                        GameCfg.bloatSetMode(pref, a.pkg, if (GameCfg.bloatMode(pref, a.pkg) == 1) 0 else 1)
                        paint(); updateSel()
                    }
                    cStop.setOnClickListener {
                        Sfx.click()
                        GameCfg.bloatSetMode(pref, a.pkg, if (GameCfg.bloatMode(pref, a.pkg) == 2) 0 else 2)
                        paint(); updateSel()
                    }
                    Fx.press(cClean)
                    Fx.press(cStop)
                    row.addView(cClean, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6f) })
                    row.addView(cStop)
                    listHost.addView(row, LinearLayout.LayoutParams(-1, -2))
                }
                if (first) listHost.addView(tv(act.t("Tidak ada app.", "No apps."), 12f, TEXT_MUTED).apply {
                    setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
                })
            }

            switchRow(bCard, act.t("Tampilkan App Sistem", "Show System Apps"),
                act.t("Default hanya app yang kamu pasang.", "Default shows only apps you installed."),
                pref.getBoolean("bloat:sys", false), false
            ) {
                pref.edit().putBoolean("bloat:sys", it).apply()
                buildRows()
            }
            divider(bCard)
            bCard.addView(tvSel)
            actionRow(bCard, act.t("Jalankan Sekarang", "Run Now"),
                act.t("Bersihkan = kill + hapus cache. Hentikan = force stop.", "Clean = kill + clear cache. Stop = force stop."),
                act.t("Jalankan", "Run"), true, true
            ) {
                val cmd = GameCfg.bloatCmd(pref, skip)
                if (cmd.isEmpty()) {
                    act.toast(act.t("Pilih app dulu", "Select apps first"))
                } else {
                    Runtime.getRuntime().gc()
                    Thread {
                        val err = GameCfg.run(pref, cmd)
                        act.runOnUiThread {
                            act.toast(
                                when (err) {
                                    null -> act.t("Selesai", "Done")
                                    "env" -> act.t("Lingkungan belum aktif (Shizuku/Root)", "Environment not active (Shizuku/Root)")
                                    else -> err
                                }
                            )
                            loadHeavy()
                        }
                    }.start()
                }
            }
            actionRow(bCard, act.t("Kosongkan Pilihan", "Clear Selection"),
                act.t("Batalkan semua app terpilih.", "Unselect every app."),
                act.t("Kosongkan", "Clear"), false, true
            ) {
                GameCfg.bloatClear(pref)
                updateSel()
                buildRows()
            }
            divider(bCard)
            bCard.addView(listHost, LinearLayout.LayoutParams(-1, -2))
            list.addView(bCard)
            updateSel()
            buildRows()
            ensureApps { buildRows() }
        }

        // ===== Komponen panel ala desain =====
        fun gapLp(b: Float): LinearLayout.LayoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(b) }

        fun panelHead(title: String, sub: String?): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2f), 0, 0, dp(10f))
            addView(tv(title.uppercase(Locale.ROOT), 14f, TEXT_PRIMARY, true).apply { letterSpacing = 0.04f })
            if (!sub.isNullOrEmpty()) addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(2f), 0, 0) })
        }

        fun toggleBlock(
            grp: LinearLayout, title: String, sub: String?, initial: Boolean, topGap: Boolean,
            onToggle: (Boolean) -> Unit
        ) {
            val box = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                setPadding(dp(2f), if (topGap) dp(16f) else 0, dp(2f), dp(2f))
            }
            box.addView(tv(title.uppercase(Locale.ROOT), 14f, TEXT_PRIMARY, true).apply { letterSpacing = 0.04f })
            if (!sub.isNullOrEmpty()) box.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(2f), 0, 0) })
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val sw = DeckSwitch(act, initial, Deck.ACCENT)
            val st = tv(if (initial) "ON" else "OFF", 14f, if (initial) TEXT_PRIMARY else TEXT_MUTED, true)
            row.addView(sw, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10f) })
            row.addView(st)
            box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9f) })
            box.setOnClickListener {
                Sfx.click()
                val next = !sw.isOn()
                sw.set(next, true)
                st.text = if (next) "ON" else "OFF"
                st.setTextColor(if (next) TEXT_PRIMARY else TEXT_MUTED)
                onToggle(next)
            }
            Fx.pressFlat(box)
            grp.addView(box, LinearLayout.LayoutParams(-1, -2))
        }

        // ===== Menu 1: Grafis (resolusi, FPS, refresh rate + mode performa) =====
        fun tabSettings(rerender: () -> Unit): View {
            val left = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val right = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

            val p1 = cardPad().apply { setPadding(dp(20f), dp(18f), dp(20f), dp(6f)) }
            p1.addView(panelHead(
                act.t("Skala Resolusi", "Resolution Scale"),
                act.t("Turunkan agar lebih mulus, naikkan agar lebih tajam", "Lower for smoother, higher for sharper")
            ))
            val last = GameCfg.SCALE.lastIndex
            val resStored = pref.getInt(GameCfg.key(pkg, "res"), 0).coerceIn(0, last)
            p1.addView(DeckStops(act, (last downTo 0).map { "${GameCfg.SCALE[it]}%" }, last - resStored, fSemi, fBold) { pos ->
                pref.edit().putInt(GameCfg.key(pkg, "res"), last - pos).apply()
                refreshChips()
            }, gapLp(10f))

            p1.addView(panelHead("Target FPS", act.t("Auto mengikuti layar", "Auto follows the display")))
            val fpsInit = pref.getInt(GameCfg.key(pkg, "fps"), 0).coerceIn(0, GameCfg.FPS.lastIndex)
            p1.addView(DeckSeg(act, GameCfg.FPS.map { if (it == 0) "Auto" else "$it" }, fpsInit, fSemi, fBold) {
                pref.edit().putInt(GameCfg.key(pkg, "fps"), it).apply()
                refreshChips()
            }, gapLp(16f))

            p1.addView(panelHead("Refresh Rate", act.t("Paksa laju segar layar saat bermain", "Force display refresh rate while playing")))
            val hzInit = pref.getInt(GameCfg.key(pkg, "hz"), 0).coerceIn(0, GameCfg.HZ.lastIndex)
            p1.addView(DeckSeg(act, GameCfg.HZ.map { if (it == 0) "Auto" else "$it Hz" }, hzInit, fSemi, fBold) {
                pref.edit().putInt(GameCfg.key(pkg, "hz"), it).apply()
                refreshChips()
            }, gapLp(14f))
            left.addView(p1)

            val p2 = cardPad().apply { setPadding(dp(20f), dp(18f), dp(20f), dp(20f)) }
            toggleBlock(p2, act.t("Mode Performa", "Performance Mode"),
                act.t("Clock CPU/GPU stabil.", "Steady CPU/GPU clocks."),
                pref.getBoolean(GameCfg.key(pkg, "perf"), false), false
            ) {
                pref.edit()
                    .putBoolean(GameCfg.key(pkg, "perf"), it)
                    .putInt(GameCfg.key(pkg, "mode"), if (it) 1 else 0)
                    .apply()
                refreshChips()
            }
            toggleBlock(p2, "Thermal Guard",
                act.t("Kurangi throttling saat sesi lama.", "Reduce throttling in long sessions."),
                pref.getBoolean(GameCfg.key(pkg, "thermal"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "thermal"), it).apply() }
            toggleBlock(p2, act.t("Prioritas Game", "Game Priority"),
                act.t("Jaga proses game tetap diprioritaskan.", "Keep the game process prioritized."),
                pref.getBoolean(GameCfg.key(pkg, "prio"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "prio"), it).apply() }
            right.addView(p2)

            val p3 = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glass(24f, 0)
                setPadding(dp(20f), dp(14f), dp(14f), dp(14f))
            }
            val p3col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            p3col.addView(tv(act.t("PROFIL GAME", "GAME PROFILE"), 11f, TEXT_MUTED, true).apply { letterSpacing = 0.12f })
            val sumTv = tv("—", 13.5f, TEXT_PRIMARY, true).apply { setPadding(0, dp(3f), 0, 0) }
            chipVals["sum"] = sumTv
            p3col.addView(sumTv)
            p3.addView(p3col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10f) })
            val rst = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(14f), dp(10f), dp(16f), dp(10f))
                background = glass(99f, 1)
                setOnClickListener {
                    Sfx.click()
                    val ed = pref.edit()
                    for (k in arrayOf("res", "hz", "fps", "mode", "noanim", "perf", "thermal", "ram", "prio", "dnd")) {
                        ed.remove(GameCfg.key(pkg, k))
                    }
                    ed.apply()
                    GameCfg.pxClear(pref, pkg)
                    act.toast(act.t("Profil game direset", "Game profile reset"))
                    rerender()
                }
            }
            rst.addView(ImageView(act).apply {
                setImageDrawable(Ic("refresh"))
                setColorFilter(TEXT_PRIMARY)
            }, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { rightMargin = dp(7f) })
            rst.addView(tv("RESET", 12.5f, TEXT_PRIMARY, true).apply { letterSpacing = 0.08f })
            Fx.press(rst)
            p3.addView(rst)
            right.addView(p3, gapLp(14f))
            refreshChips()
            return scroller(cols(left, right))
        }

        // ===== Menu 3: Jaringan (ping live + server) =====
        fun tabNetwork(): View {
            val left = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val right = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            readNet()

            val top = cardPad().apply { setPadding(dp(20f), dp(16f), dp(20f), dp(10f)) }
            val head = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val hcol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            hcol.addView(tv(act.t("LATENSI", "LATENCY"), 11f, TEXT_MUTED, true).apply { letterSpacing = 0.14f })
            val tvNow = tv("—", 34f, TEXT_PRIMARY, true)
            hcol.addView(tvNow)
            head.addView(hcol, LinearLayout.LayoutParams(0, -2, 1f))
            val tvType = tv(netTypeName, 12.5f, TEXT_PRIMARY, true).apply {
                setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
                background = glass(99f, 2)
            }
            head.addView(tvType)
            top.addView(head, gapLp(6f))
            val g = LineGraph(act, pingHist, Deck.ACCENT, 30f, 500f, 150f) { "${it.roundToInt()}ms" }
            netGraph = g
            top.addView(g, LinearLayout.LayoutParams(-1, -2))
            left.addView(top)

            fun mini(label: String): Pair<LinearLayout, TextView> {
                val t = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    background = glass(18f, 0)
                    setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                }
                t.addView(tv(label, 9.5f, TEXT_MUTED, true).apply { letterSpacing = 0.12f })
                val v = tv("—", 15f, TEXT_PRIMARY, true).apply { setPadding(0, dp(3f), 0, 0) }
                t.addView(v)
                return t to v
            }
            val (mMin, vMin) = mini("MIN")
            val (mAvg, vAvg) = mini(act.t("RATA-RATA", "AVG"))
            val (mMax, vMax) = mini("MAX")
            val (mLink, vLink) = mini(act.t("KECEPATAN", "LINK"))
            val mrow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(mMin, mAvg, mMax, mLink).forEachIndexed { i, v ->
                mrow.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < 3) rightMargin = dp(8f) })
            }
            left.addView(mrow, gapLp(14f))

            netRefresh = {
                tvNow.text = if (pingNow >= 0) "$pingNow ms" else "—"
                tvNow.setTextColor(
                    when {
                        pingNow < 0 -> TEXT_MUTED
                        pingNow < 60 -> 0xFF35E08A.toInt()
                        pingNow < 120 -> Gamer.AMBER
                        else -> 0xFFFF5A5F.toInt()
                    }
                )
                tvType.text = netTypeName
                vMin.text = if (pingCnt > 0) "$pingMin ms" else "—"
                vAvg.text = if (pingCnt > 0) "${pingSum / pingCnt} ms" else "—"
                vMax.text = if (pingCnt > 0) "$pingMax ms" else "—"
                vLink.text = if (netDown > 0) "$netDown Mbps" else "—"
                netGraph?.push()
            }
            netRefresh?.invoke()

            val sCard = cardPad().apply { setPadding(dp(20f), dp(18f), dp(20f), dp(8f)) }
            sCard.addView(panelHead(act.t("Server Ping", "Ping Server"), act.t("Titik acuan pengukuran latensi", "Reference point for latency")))
            sCard.addView(DeckSeg(act, pingNames.toList(), pref.getInt("deck:pingsrv", 0).coerceIn(0, pingNames.lastIndex), fSemi, fBold) { i ->
                pref.edit().putInt("deck:pingsrv", i).apply()
                pingHist.clear()
                pingNow = -1
                pingMin = Int.MAX_VALUE
                pingMax = 0
                pingSum = 0L
                pingCnt = 0
                tvPing.text = "—"
                netRefresh?.invoke()
                doPing()
            }, gapLp(10f))
            right.addView(sCard)

            val iCard = makeCard()
            fun infoRow(title: String, value: String, dividerTop: Boolean) {
                if (dividerTop) divider(iCard)
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20f), dp(13f), dp(20f), dp(13f))
                }
                row.addView(tv(title, 14f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(tv(value, 13f, TEXT_MUTED, true))
                iCard.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
            infoRow(act.t("Koneksi", "Connection"), netTypeName, false)
            infoRow(act.t("Unduh (perkiraan)", "Downlink (est.)"), if (netDown > 0) "$netDown Mbps" else "—", true)
            infoRow(act.t("Unggah (perkiraan)", "Uplink (est.)"), if (netUp > 0) "$netUp Mbps" else "—", true)
            right.addView(iCard)
            return scroller(cols(left, right))
        }

        // ===== Tab: Performa =====
        fun tabPerf(): View {
            val left = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val right = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

            val graphHost = FrameLayout(act)
            fun makeGraph(i: Int): LineGraph {
                val g = when (i) {
                    0 -> LineGraph(act, cpuHist, Deck.ACCENT, 20f, 100f, 150f) { "${it.roundToInt()}%" }
                    1 -> LineGraph(act, ramHist, ACCENT_GREEN, 12f, 100f, 150f) { "${it.roundToInt()}%" }
                    else -> LineGraph(act, tempHist, 0xFFFF9F0A.toInt(), 4f, 80f, 150f) { String.format(Locale.US, "%.0f°", it) }
                }
                perfGraph = g
                return g
            }
            val tiles = ArrayList<LinearLayout>()
            fun paintTiles() {
                for ((i, t) in tiles.withIndex()) t.background = if (i == perfMetric) glass(20f, 1, Deck.ACCENT) else glass(20f, 0)
            }
            val mrow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            val labels = arrayOf("CPU", "RAM", act.t("SUHU", "TEMP"))
            for (i in 0..2) {
                val t = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    setPadding(dp(14f), dp(11f), dp(14f), dp(12f))
                }
                t.addView(tv(labels[i], 9.5f, TEXT_MUTED, true).apply { letterSpacing = 0.12f })
                val v = tv("—", 20f, TEXT_PRIMARY, true).apply { setPadding(0, dp(2f), 0, 0) }
                perfVals[i] = v
                t.addView(v)
                t.setOnClickListener {
                    Sfx.click()
                    perfMetric = i
                    paintTiles()
                    graphHost.removeAllViews()
                    graphHost.addView(makeGraph(i), FrameLayout.LayoutParams(-1, -2))
                }
                Fx.press(t)
                tiles.add(t)
                mrow.addView(t, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < 2) rightMargin = dp(8f) })
            }
            paintTiles()
            left.addView(mrow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
            val gCard = makeCard().apply { setPadding(dp(10f), dp(10f), dp(10f), dp(6f)) }
            graphHost.addView(makeGraph(perfMetric), FrameLayout.LayoutParams(-1, -2))
            gCard.addView(graphHost)
            left.addView(gCard)
            refreshPerfTexts()
            bloatSection(left)

            // ----- kanan: toggle performa + Clear RAM + app berat -----
            val tCard = cardPad().apply { setPadding(dp(20f), dp(16f), dp(20f), dp(18f)) }
            toggleBlock(tCard, act.t("Matikan Animasi Sistem", "Disable System Animations"),
                act.t("Transisi layar lebih responsif.", "Faster UI transitions while playing."),
                pref.getBoolean(GameCfg.key(pkg, "noanim"), false), false
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "noanim"), it).apply() }
            toggleBlock(tCard, act.t("Jangan Ganggu", "Do Not Disturb"),
                act.t("Redam notifikasi saat bermain.", "Mute distractions during gameplay."),
                pref.getBoolean(GameCfg.key(pkg, "dnd"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "dnd"), it).apply() }
            right.addView(tCard)

            val rCard = cardPad()
            val rHead = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            rHead.addView(tv("Clear RAM", 16f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f))
            val usedTv = tv(if (ramHist.isNotEmpty()) "${ramHist.last().roundToInt()}%" else "—", 16f, TEXT_PRIMARY, true)
            tvPerfUsed = usedTv
            rHead.addView(usedTv)
            rCard.addView(rHead, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
            val rRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val detail = tv("—", 12f, TEXT_MUTED)
            tvRamDetail = detail
            rRow.addView(pillBtn("Clear RAM", true) {
                Runtime.getRuntime().gc()
                Thread {
                    val bc = GameCfg.bloatCmd(pref, skip)
                    val err = GameCfg.run(pref, if (bc.isNotEmpty()) bc else "am kill-all")
                    act.runOnUiThread {
                        act.toast(
                            when (err) {
                                null -> act.t("RAM Boost selesai", "RAM Boost complete")
                                "env" -> act.t("Lingkungan belum aktif (Shizuku/Root)", "Environment not active (Shizuku/Root)")
                                else -> err
                            }
                        )
                        loadHeavy()
                    }
                }.start()
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(14f) })
            rRow.addView(detail)
            rCard.addView(rRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
            rCard.addView(View(act).apply { setBackgroundColor(HAIR) }, LinearLayout.LayoutParams(-1, 1))
            rCard.addView(tv(act.t("APP BERAT DI BACKGROUND", "HEAVY BACKGROUND APPS"), 10f, TEXT_MUTED, true).apply {
                letterSpacing = 0.14f
                setPadding(0, dp(12f), 0, dp(4f))
            })
            val hh = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            heavyHost = hh
            hh.addView(tv(act.t("Memuat…", "Loading…"), 12f, TEXT_MUTED).apply { setPadding(0, dp(8f), 0, dp(8f)) })
            rCard.addView(hh, LinearLayout.LayoutParams(-1, -2))
            rCard.addView(tv(act.t("Game, app sistem, dan rXL tidak ditampilkan.", "Games, system apps and rXL are not shown."), 10.5f, TEXT_MUTED).apply {
                setPadding(0, dp(10f), 0, 0)
            })
            right.addView(rCard)
            ensureApps { loadHeavy() }
            return scroller(cols(left, right))
        }

        // ===== Tab: Baterai =====
        fun tabBattery(): View {
            val left = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val right = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

            val top = cardPad()
            val hr = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val bv = BatteryView(act)
            hr.addView(bv, LinearLayout.LayoutParams(dp(68f), dp(32f)).apply { rightMargin = dp(14f) })
            val tvPct = tv("—", 40f, TEXT_PRIMARY, true)
            hr.addView(tvPct, LinearLayout.LayoutParams(0, -2, 1f))
            val rc = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            rc.addView(tv(act.t("ESTIMASI", "ESTIMATE"), 9.5f, TEXT_MUTED, true).apply { letterSpacing = 0.14f })
            val tvEst = tv("—", 17f, TEXT_PRIMARY, true)
            rc.addView(tvEst)
            hr.addView(rc)
            top.addView(hr, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })

            fun mini(label: String): Pair<LinearLayout, TextView> {
                val t = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    background = glass(16f, 2)
                    setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                }
                t.addView(tv(label, 9f, TEXT_MUTED, true).apply { letterSpacing = 0.12f })
                val v = tv("—", 15f, TEXT_PRIMARY, true).apply { setPadding(0, dp(3f), 0, 0) }
                t.addView(v)
                return t to v
            }
            val (mT, vT) = mini(act.t("SUHU", "TEMP"))
            val (mV, vV) = mini(act.t("TEGANGAN", "VOLTAGE"))
            val (mC, vC) = mini(act.t("ARUS", "CURRENT"))
            val (mH, vH) = mini(act.t("KESEHATAN", "HEALTH"))
            val mrow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(mT, mV, mC, mH).forEachIndexed { i, v ->
                mrow.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < 3) rightMargin = dp(8f) })
            }
            top.addView(mrow)
            left.addView(top)

            val tc = cardPad()
            val th = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tvSess = tv("", 10f, TEXT_MUTED, true).apply { letterSpacing = 0.1f }
            th.addView(tvSess, LinearLayout.LayoutParams(0, -2, 1f))
            val tvState = tv("—", 13f, 0xFF35E08A.toInt(), true)
            th.addView(tvState)
            tc.addView(th, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
            val tbar = TempBar(act)
            tc.addView(tbar, LinearLayout.LayoutParams(-1, -2))
            val (sA, vA) = mini(act.t("MULAI", "START"))
            val (sB, vB) = mini(act.t("RATA-RATA", "AVG"))
            val (sC, vCc) = mini("MAX")
            val srow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(sA, sB, sC).forEachIndexed { i, v ->
                srow.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < 2) rightMargin = dp(8f) })
            }
            tc.addView(srow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })
            left.addView(tc)

            val rc1 = cardPad()
            rc1.addView(tv(act.t("PENGISIAN", "CHARGING"), 10f, TEXT_MUTED, true).apply { letterSpacing = 0.14f })
            val tvChg = tv("—", 18f, TEXT_PRIMARY, true).apply { setPadding(0, dp(6f), 0, 0) }
            rc1.addView(tvChg)
            val tvSrc = tv("", 12f, TEXT_MUTED).apply { setPadding(0, dp(3f), 0, 0) }
            rc1.addView(tvSrc)
            right.addView(rc1)
            val rc2 = makeCard()
            switchRow(rc2, "Thermal Guard",
                act.t("Kurangi throttling saat sesi lama.", "Reduce throttling during long sessions."),
                pref.getBoolean(GameCfg.key(pkg, "thermal"), false), false
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "thermal"), it).apply() }
            right.addView(rc2)

            val bm = act.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            batUpdate = { bi ->
                val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val frac = if (lvl >= 0 && scale > 0) lvl.toFloat() / scale else 0f
                val status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                bv.set(frac, charging)
                tvPct.text = "${(frac * 100).roundToInt()}%"
                val tempC = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
                vT.text = if (tempC > 0f) String.format(Locale.US, "%.1f°C", tempC) else "—"
                val mv = bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
                vV.text = if (mv > 0) String.format(Locale.US, "%.2f V", mv / 1000f) else "—"
                vH.text = when (bi.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                    BatteryManager.BATTERY_HEALTH_GOOD -> act.t("Baik", "Good")
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> act.t("Panas", "Overheat")
                    BatteryManager.BATTERY_HEALTH_COLD -> act.t("Dingin", "Cold")
                    BatteryManager.BATTERY_HEALTH_DEAD -> act.t("Rusak", "Dead")
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> act.t("Tegangan lebih", "Over voltage")
                    else -> "—"
                }
                var est = "—"
                val raw = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
                if (raw != 0) {
                    val ma = if (kotlin.math.abs(raw) > 20000) kotlin.math.abs(raw) / 1000 else kotlin.math.abs(raw)
                    vC.text = (if (charging) "+" else "−") + "$ma mA"
                    val cc = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
                    if (!charging && cc > 0 && ma > 0) {
                        val mins = (cc / 1000f) / ma * 60f
                        est = "≈ " + (if (mins >= 60) "${(mins / 60).toInt()} ${act.t("j", "h")} ${(mins % 60).toInt()} ${act.t("mnt", "min")}" else "${mins.toInt()} ${act.t("mnt", "min")}")
                    }
                } else vC.text = "—"
                tvEst.text = if (charging) act.t("Mengisi", "Charging") else est
                tvChg.text = when {
                    status == BatteryManager.BATTERY_STATUS_FULL -> act.t("Penuh", "Full")
                    charging -> act.t("Sedang mengisi", "Charging")
                    else -> act.t("Memakai baterai", "On battery")
                }
                tvSrc.text = when (plugged) {
                    BatteryManager.BATTERY_PLUGGED_AC -> act.t("Sumber: Adaptor (AC)", "Source: AC adapter")
                    BatteryManager.BATTERY_PLUGGED_USB -> act.t("Sumber: USB", "Source: USB")
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> act.t("Sumber: Nirkabel", "Source: Wireless")
                    else -> act.t("Colok charger untuk melihat status pengisian.", "Plug in a charger to see charging status.")
                }
                if (tempC > 0f) {
                    tbar.set(tempC)
                    val mins = (System.currentTimeMillis() - sessStart) / 60000
                    tvSess.text = act.t("SUHU BATERAI · $mins MNT SESI", "BATTERY TEMP · $mins MIN SESSION")
                    val (txt, colr) = when {
                        tempC >= 45f -> act.t("Panas", "Hot") to Deck.ACCENT
                        tempC >= 40f -> act.t("Hangat", "Warm") to Gamer.AMBER
                        else -> "Normal" to 0xFF35E08A.toInt()
                    }
                    tvState.text = txt
                    tvState.setTextColor(colr)
                    vA.text = String.format(Locale.US, "%.1f°", tStart)
                    vB.text = String.format(Locale.US, "%.1f°", if (tCnt > 0) tSum / tCnt else tempC)
                    vCc.text = String.format(Locale.US, "%.1f°C", tMax)
                }
            }
            act.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { batUpdate?.invoke(it) }
            return scroller(cols(left, right))
        }

        // ===== Navigasi (icon saja) + susunan layout =====
        val navIcons = arrayOf("chip", "gauge", "wifi", "battery", "grid")
        val navLabels = arrayOf(
            act.t("Grafis", "Graphics"), act.t("Performa", "Performance"), act.t("Jaringan", "Network"),
            act.t("Baterai", "Battery"), "Pixel Labs"
        )
        val navItems = ArrayList<LinearLayout>()

        fun paintNav() {
            for ((i, item) in navItems.withIndex()) {
                val on = i == currentTab
                item.background = if (on) glass(18f, 1, Deck.ACCENT) else ColorDrawable(0)
                (item.getChildAt(0) as ImageView).setColorFilter(if (on) 0xFFFFFFFF.toInt() else 0xFFB4BED0.toInt())
            }
        }

        fun renderTab(idx: Int, dir: Int) {
            currentTab = idx
            paintNav()
            val nv: View = when (idx) {
                0 -> tabSettings { renderTab(0, 0) }
                1 -> tabPerf()
                2 -> tabNetwork()
                3 -> tabBattery()
                else -> tabPixel()
            }
            if (idx != 1) { perfGraph = null; tvRamDetail = null; tvPerfUsed = null; heavyHost = null }
            if (idx != 2) { netGraph = null; netRefresh = null }
            if (idx != 3) batUpdate = null
            val old = if (contentHost.childCount > 0) contentHost.getChildAt(contentHost.childCount - 1) else null
            nv.alpha = 0f
            nv.translationX = dir * dp(30f).toFloat()
            contentHost.addView(nv, FrameLayout.LayoutParams(-1, -1))
            nv.animate().alpha(1f).translationX(0f).setDuration(460)
                .setInterpolator(Fx.IOS_SPRING).withLayer().start()
            if (old != null) {
                old.animate().cancel()
                old.animate().alpha(0f).translationX(-dir * dp(22f).toFloat()).setDuration(200)
                    .setInterpolator(Fx.IOS_EXIT).withLayer()
                    .withEndAction { contentHost.removeView(old) }.start()
            }
        }
        goTab = { i ->
            if (i != currentTab) renderTab(i, if (i >= currentTab) 1 else -1)
        }

        val navIcSize = if (isPort) 22f else 26f
        for (i in navIcons.indices) {
            val item = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                contentDescription = navLabels[i]
                if (isPort) setPadding(dp(4f), dp(11f), dp(4f), dp(11f))
                else setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
                setOnClickListener { Sfx.click(); goTab(i) }
            }
            item.addView(ImageView(act).apply { setImageDrawable(Ic(navIcons[i])) }, LinearLayout.LayoutParams(dp(navIcSize), dp(navIcSize)))
            Fx.press(item)
            navItems.add(item)
        }

        val navCard = LinearLayout(act).apply {
            orientation = if (isPort) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            background = glass(if (isPort) 99f else 28f, 0)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        for ((i, item) in navItems.withIndex()) {
            navCard.addView(item, if (isPort) LinearLayout.LayoutParams(0, -2, 1f)
            else LinearLayout.LayoutParams(-2, -2).apply { if (i < navItems.lastIndex) bottomMargin = dp(6f) })
        }

        // ----- bar atas -----
        val topRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backSz = if (isPort) 46f else 52f
        topRow.addView(backBtn, LinearLayout.LayoutParams(dp(backSz), dp(backSz)).apply { rightMargin = dp(12f) })
        topRow.addView(gamePill, if (isPort) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2))
        if (!isPort) topRow.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(statusPill, LinearLayout.LayoutParams(-2, -2).apply { if (isPort) leftMargin = dp(10f) })

        // ----- bar stat bawah: SUHU | CPU | PING | FPS -----
        fun statCell(label: String, v: TextView): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(tv(label, 10.5f, TEXT_MUTED, true).apply { letterSpacing = 0.12f })
            (v.parent as? ViewGroup)?.removeView(v)
            v.textSize = 17f
            v.setTextColor(TEXT_PRIMARY)
            v.typeface = fBold
            v.gravity = Gravity.CENTER_HORIZONTAL
            v.setPadding(0, dp(2f), 0, 0)
            if (v.text.isNullOrEmpty()) v.text = "—"
            addView(v)
        }
        val statsPill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = glass(99f, 0)
            setPadding(dp(if (isPort) 12f else 28f), dp(9f), dp(if (isPort) 12f else 28f), dp(9f))
        }
        val statCells = listOf(
            statCell(act.t("SUHU", "TEMP"), tvTemp), statCell("CPU", tvCpu),
            statCell("PING", tvPing), statCell("FPS", tvFps)
        )
        for ((i, cell) in statCells.withIndex()) {
            if (i > 0) statsPill.addView(
                View(act).apply { setBackgroundColor(0x33FFFFFF) },
                LinearLayout.LayoutParams(dp(1f), dp(30f)).apply {
                    leftMargin = dp(if (isPort) 8f else 24f)
                    rightMargin = dp(if (isPort) 8f else 24f)
                }
            )
            statsPill.addView(cell, if (isPort) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2))
        }
        refreshChips()

        val bottomRow: ViewGroup
        if (isPort) {
            val navRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            navRow.addView(navCard, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10f) })
            navRow.addView(playBtn, LinearLayout.LayoutParams(-2, -2))
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            col.addView(statsPill, gapLp(10f))
            col.addView(navRow, LinearLayout.LayoutParams(-1, -2))
            bottomRow = col
        } else {
            val fl = FrameLayout(act)
            fl.addView(statsPill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
            fl.addView(playBtn, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM))
            bottomRow = fl
        }

        if (isPort) {
            shell.addView(topRow, gapLp(12f))
            shell.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))
            shell.addView(bottomRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
        } else {
            shell.addView(topRow, gapLp(14f))
            val body = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            body.addView(navCard, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER_VERTICAL
                rightMargin = dp(16f)
            })
            body.addView(contentHost, LinearLayout.LayoutParams(0, -1, 1f))
            shell.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            shell.addView(bottomRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
        }

        renderTab(0, 0)

        val handler = Handler(Looper.getMainLooper())
        val updateStats = object : Runnable {
            override fun run() {
                val bi = act.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                var tempC = 0f
                if (bi != null) {
                    val tempRaw = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
                    if (tempRaw > 0) {
                        val c = tempRaw / 10f
                        tempC = c
                        tvTemp.text = String.format(Locale.US, "%.1f°C", c)
                        barTemp.set((c - 20f) / 30f)
                        if (tStart == 0f) tStart = c
                        tSum += c
                        tCnt++
                        if (c > tMax) tMax = c
                    } else tvTemp.text = "—"
                    val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (lvl >= 0 && scale > 0) {
                        tvBat.text = "${lvl * 100 / scale}%"
                        barBat.set(lvl.toFloat() / scale)
                        tvBatPct.text = "${lvl * 100 / scale}%"
                        val stt = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                        sbBat.set(lvl.toFloat() / scale, stt == BatteryManager.BATTERY_STATUS_CHARGING || stt == BatteryManager.BATTERY_STATUS_FULL)
                    } else tvBat.text = "—"
                    batUpdate?.invoke(bi)
                }
                val cpu = readCpu()
                tvCpu.text = cpu.first
                barCpu.set(cpu.second)
                pushH(cpuHist, cpu.second * 100f)
                val am = act.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val mi = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(mi)
                    tvRam.text = String.format(Locale.US, "%.1f GB", mi.availMem / (1024f * 1024f * 1024f))
                    barRam.set(mi.availMem.toFloat() / max(1L, mi.totalMem))
                    val usedF = 1f - mi.availMem.toFloat() / max(1L, mi.totalMem)
                    pushH(ramHist, (usedF * 100f).coerceIn(0f, 100f))
                    val gb = 1024f * 1024f * 1024f
                    tvRamDetail?.text = String.format(Locale.US, "%.1f / %.0f GB %s", (mi.totalMem - mi.availMem) / gb, mi.totalMem / gb, act.t("terpakai", "used"))
                    tvPerfUsed?.text = "${(usedF * 100).roundToInt()}%"
                }
                if (tempC > 0f) pushH(tempHist, tempC)
                clockTv.text = java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date())
                if (tick % 2 == 0) doPing()
                if (tick % 4 == 0) {
                    readNet()
                    val nn = if (netTypeName == "Wi-Fi") "wifi" else "globe"
                    if (nn != netIconName) {
                        netIconName = nn
                        ivNet.setImageDrawable(Ic(nn))
                    }
                    ivNet.alpha = if (netOn) 1f else 0.35f
                    val am2 = act.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                    ivVol.alpha = if (am2 != null && am2.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) 0.35f else 1f
                }
                refreshPerfTexts()
                perfGraph?.push()
                tick++
                if (currentTab == 1 && tick % 7 == 0 && bloatApps != null) loadHeavy()
                handler.postDelayed(this, 1500L)
            }
        }

        dlg.setOnDismissListener {
            handler.removeCallbacks(updateStats)
            perfGraph = null
            tvRamDetail = null
            tvPerfUsed = null
            heavyHost = null
            batUpdate = null
            netGraph = null
            netRefresh = null
        }
        dlg.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                close { dlg.dismiss() }
                true
            } else code == KeyEvent.KEYCODE_BACK
        }
        dlg.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        shell.alpha = 0f
        shell.scaleX = 0.97f
        shell.scaleY = 0.97f
        dlg.show()
        Fx.boostRefreshRate(dlg.window)
        root.requestApplyInsets()
        shell.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(480).setInterpolator(Fx.IOS_SPRING).withLayer().start()
        Fx.`in`(navCard, 40)
        Fx.`in`(topRow, 90)
        Fx.`in`(bottomRow, 140)
        handler.post(updateStats)
    }

    /** Sampul diperkecil lalu diburamkan: bilinear upscale = blur halus, nyaris gratis di GPU. */
    private fun softBlur(ctx: Context, d: Drawable?): Bitmap? {
        if (d == null) return null
        return try {
            val dm = ctx.resources.displayMetrics
            val sw = 56
            val sh = max(28, sw * max(dm.widthPixels, dm.heightPixels) / min(dm.widthPixels, dm.heightPixels))
            // sisi panjang layar menentukan rasio; bitmap dibuat mengikuti orientasi layar sekarang
            val w = if (dm.widthPixels >= dm.heightPixels) sh else sw
            val h = if (dm.widthPixels >= dm.heightPixels) sw else sh
            val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bm)
            val dw = if (d.intrinsicWidth > 0) d.intrinsicWidth else 108
            val dh = if (d.intrinsicHeight > 0) d.intrinsicHeight else 108
            val sc = max(w / dw.toFloat(), h / dh.toFloat())
            val rw = (dw * sc).roundToInt()
            val rh = (dh * sc).roundToInt()
            val dd = d.constantState?.newDrawable()?.mutate() ?: d
            val old = dd.copyBounds()
            dd.setBounds((w - rw) / 2, (h - rh) / 2, (w - rw) / 2 + rw, (h - rh) / 2 + rh)
            dd.draw(c)
            dd.bounds = old
            LqSrc.blur(bm, 2)
            LqSrc.blur(bm, 2)
            bm
        } catch (_: Throwable) {
            null
        }
    }

    /** Frekuensi tertinggi dari semua core + rasio terhadap batas maksimalnya. */
    private fun readCpu(): Pair<String, Float> {
        return try {
            var best = 0L
            var bestMax = 0L
            for (i in 0 until 12) {
                val base = "/sys/devices/system/cpu/cpu$i/cpufreq/"
                val cf = File(base + "scaling_cur_freq")
                if (!cf.exists()) continue
                val cur = cf.readText().trim().toLongOrNull() ?: continue
                val mx = File(base + "cpuinfo_max_freq").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: cur
                if (cur > best) {
                    best = cur
                    bestMax = mx
                }
            }
            if (best <= 0L) "—" to 0f
            else String.format(Locale.US, "%.2f GHz", best / 1_000_000f) to (best.toFloat() / max(1L, bestMax))
        } catch (_: Exception) {
            "—" to 0f
        }
    }
}
