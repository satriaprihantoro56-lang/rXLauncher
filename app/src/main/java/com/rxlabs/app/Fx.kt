package com.rxlabs.app

import android.animation.LayoutTransition
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Animasi bergaya iOS ProMotion 120Hz.
 * - Interpolator pegas analitik (critically damped / underdamped) menggantikan kurva bezier.
 * - Sentuhan: skala pegas fisika yang tetap tertekan selama ditahan, glow radial yang tumbuh dari
 *   titik sentuh dan mengikuti jari, serta kemiringan 3D halus. Dilepas -> memantul balik.
 */
internal object Fx {

    /** Pegas analitik untuk t di 0..1. zeta=1 tanpa overshoot, zeta<1 memantul sedikit. */
    class Spring(private val zeta: Float, private val settle: Float = 8f) : Interpolator {
        private val wn: Float = if (zeta >= 1f) settle else settle / zeta
        private val wd: Float = if (zeta >= 1f) 0f else wn * sqrt(1f - zeta * zeta)

        override fun getInterpolation(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            return if (zeta >= 1f) {
                1f - exp(-wn * t) * (1f + wn * t)
            } else {
                val e = exp(-zeta * wn * t)
                1f - e * (cos(wd * t) + (zeta * wn / wd) * sin(wd * t))
            }
        }
    }

    @JvmField val IOS_SPRING: Interpolator = Spring(1f, 8f)
    @JvmField val IOS_MODAL: Interpolator = Spring(1f, 7f)
    @JvmField val IOS_EXIT: Interpolator = PathInterpolator(0.36f, 0f, 0.8f, 0.2f)
    @JvmField val IOS_BOUNCE: Interpolator = Spring(0.62f, 7.5f)

    // ---------------------------------------------------------------------------------------
    //  Refresh rate: kunci mode tertinggi di resolusi yang sama (120Hz+)
    // ---------------------------------------------------------------------------------------

    @JvmStatic
    fun boostRefreshRate(w: Window?) {
        if (w == null) return
        try {
            w.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val lp = w.attributes
            @Suppress("DEPRECATION")
            val d: Display? = w.context.display ?: w.windowManager?.defaultDisplay
            if (d != null) {
                val cur = d.mode
                var best: Display.Mode? = cur
                var bestHz = cur?.refreshRate ?: 0f
                val cw = cur?.physicalWidth ?: 0
                val ch = cur?.physicalHeight ?: 0
                for (m in d.supportedModes) {
                    val sameRes = cw == 0 || (m.physicalWidth == cw && m.physicalHeight == ch)
                    if (sameRes && m.refreshRate > bestHz) {
                        bestHz = m.refreshRate
                        best = m
                    }
                }
                if (bestHz <= 0f) {
                    for (m in d.supportedModes) {
                        if (m.refreshRate > bestHz) {
                            bestHz = m.refreshRate
                            best = m
                        }
                    }
                }
                if (best != null) {
                    lp.preferredDisplayModeId = best.modeId
                    lp.preferredRefreshRate = best.refreshRate
                    // Cegah panel LTPO turun ke 60/90Hz saat animasi berjalan
                    try { lp.javaClass.getField("preferredMinDisplayRefreshRate").setFloat(lp, best.refreshRate) } catch (_: Throwable) {}
                }
            }
            w.attributes = lp
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------
    //  Animasi masuk / keluar
    // ---------------------------------------------------------------------------------------

    @JvmStatic
    fun `in`(v: View?, delay: Int) {
        if (v == null) return
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = 26f
        v.scaleX = 0.985f
        v.scaleY = 0.985f
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setStartDelay(delay.toLong()).setDuration(460).setInterpolator(IOS_SPRING)
            .withLayer().start()
    }

    @JvmStatic
    fun slide(v: View?, delay: Int) {
        if (v == null) return
        v.animate().cancel()
        v.alpha = 0f
        v.translationX = -30f
        v.animate().alpha(1f).translationX(0f).setStartDelay(delay.toLong()).setDuration(440)
            .setInterpolator(IOS_SPRING).withLayer().start()
    }

    @JvmStatic
    fun pop(v: View?, delay: Int) = pop(v, delay, 1f)

    @JvmStatic
    fun pop(v: View?, delay: Int, to: Float) {
        if (v == null) return
        v.animate().cancel()
        v.alpha = 0f
        v.scaleX = 0.92f
        v.scaleY = 0.92f
        v.animate().alpha(to).scaleX(1f).scaleY(1f).setStartDelay(delay.toLong()).setDuration(420)
            .setInterpolator(IOS_BOUNCE).withLayer().start()
    }



    @JvmStatic
    fun sheetIn(v: View?) {
        if (v == null) return
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = 56f
        v.scaleX = 0.985f
        v.scaleY = 0.985f
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(460).setInterpolator(IOS_MODAL).withLayer().start()
    }

    @JvmStatic
    fun sheetOut(v: View?, end: Runnable?) {
        if (v == null) {
            end?.run()
            return
        }
        v.animate().cancel()
        v.animate().alpha(0f).translationY(40f).scaleX(0.98f).scaleY(0.98f)
            .setDuration(220).setInterpolator(IOS_EXIT).withLayer()
            .withEndAction(end).start()
    }

    @JvmStatic
    fun dialogIn(backdrop: View, body: View) {
        backdrop.animate().cancel()
        body.animate().cancel()
        backdrop.alpha = 0f
        backdrop.animate().alpha(1f).setDuration(260).setInterpolator(IOS_SPRING).withLayer().start()
        body.alpha = 0f
        body.scaleX = 0.90f
        body.scaleY = 0.90f
        body.translationY = 16f
        body.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setDuration(440).setInterpolator(IOS_BOUNCE).withLayer().start()
    }

    @JvmStatic
    fun dialogOut(backdrop: View, body: View, end: Runnable?) {
        backdrop.animate().cancel()
        body.animate().cancel()
        backdrop.animate().alpha(0f).setDuration(190).setInterpolator(IOS_EXIT).withLayer().start()
        body.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(10f)
            .setDuration(190).setInterpolator(IOS_EXIT).withLayer()
            .withEndAction(end).start()
    }

    @JvmStatic
    fun smoothLayout(vg: ViewGroup) {
        val lt = LayoutTransition()
        lt.setDuration(320)
        lt.setInterpolator(LayoutTransition.CHANGE_APPEARING, IOS_SPRING)
        lt.setInterpolator(LayoutTransition.CHANGE_DISAPPEARING, IOS_SPRING)
        lt.setInterpolator(LayoutTransition.APPEARING, IOS_SPRING)
        lt.setInterpolator(LayoutTransition.DISAPPEARING, IOS_EXIT)
        vg.layoutTransition = lt
    }

    // ---------------------------------------------------------------------------------------
    //  Sentuhan: pegas fisika + glow area sentuh + tahan (hold)
    // ---------------------------------------------------------------------------------------

    /** Satu pegas skalar dengan sisa kecepatan (retarget tidak patah). */
    internal class Spr(var x: Float, var target: Float, private var k: Float, private var zeta: Float) {
        var v = 0f
        fun tune(newK: Float, newZeta: Float) {
            k = newK
            zeta = newZeta
        }

        fun step(dt: Float) {
            val c = 2f * zeta * sqrt(k)
            var rem = dt
            while (rem > 0f) {
                val h = min(rem, 1f / 240f)
                val a = -k * (x - target) - c * v
                v += a * h
                x += v * h
                rem -= h
            }
        }

        fun rest(): Boolean = abs(x - target) < 0.0006f && abs(v) < 0.008f
        fun snap() {
            x = target
            v = 0f
        }
    }

    /** Cahaya radial yang tumbuh dari titik sentuh, terpotong ke bentuk tombol. */
    private class TouchGlow : Drawable() {
        var gx = 0f
        var gy = 0f
        var prog = 0f   // 0..1 jari-jari tumbuh
        var amp = 0f    // 0..1+ kekuatan cahaya
        var corner = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val base = Paint(Paint.ANTI_ALIAS_FLAG)
        private val m = Matrix()
        private val clip = Path()
        private val rf = RectF()
        private val shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x66FFFFFF, 0x30FFFFFF, 0x0FFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )

        init {
            p.shader = shader
            base.color = 0xFFFFFFFF.toInt()
        }

        override fun draw(c: Canvas) {
            if (amp <= 0.002f) return
            val b = bounds
            if (b.isEmpty) return
            rf.set(b)
            c.save()
            clip.reset()
            clip.addRoundRect(rf, corner, corner, Path.Direction.CW)
            c.clipPath(clip)
            base.alpha = (min(1f, amp) * 26f).toInt()
            c.drawRect(rf, base)
            val rad = max(8f, max(rf.width(), rf.height()) * (0.35f + 0.75f * prog))
            m.reset()
            m.setScale(rad, rad)
            m.postTranslate(gx, gy)
            shader.setLocalMatrix(m)
            p.alpha = (min(1f, amp) * 255f).toInt()
            c.drawRect(rf, p)
            c.restore()
        }

        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class Press(
        private val v: View,
        private val focusScale: Float,
        private val muteFocus: Boolean,
        private val flat: Boolean = false
    ) :
        View.OnTouchListener, Runnable {
        private val d = v.resources.displayMetrics.density
        private val sc = Spr(1f, 1f, 760f, 0.86f)
        private val glowA = Spr(0f, 0f, 260f, 1f)
        private val rad = Spr(0f, 0f, 120f, 1f)
        private val tx = Spr(0f, 0f, 220f, 0.8f)
        private val ty = Spr(0f, 0f, 220f, 0.8f)
        private val gxS = Spr(0f, 0f, 700f, 1f)
        private val gyS = Spr(0f, 0f, 700f, 1f)
        private val glow = TouchGlow()
        private var attached = false
        private var running = false
        private var last = 0L
        private var held = false
        private var down = false
        private val holdRun = Runnable {
            if (down) {
                held = true
                if (!flat) {
                    sc.target = 0.93f
                    sc.tune(520f, 0.9f)
                }
                glowA.target = 1.35f
                try {
                    v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                } catch (_: Throwable) {
                }
                kick()
            }
        }

        private fun rest(): Float = if (v.isFocused) focusScale else 1f

        private fun corner(): Float {
            val w = v.width.toFloat()
            val h = v.height.toFloat()
            val cap = min(w, h) / 2f
            if (flat) return 0f
            val bg = v.background
            if (bg is GradientDrawable) {
                val r = bg.cornerRadius
                if (r > 0f) return min(r, cap)
            }
            if (bg is Liquid) return min(bg.radius(), cap)
            return min(cap, 22f * d)
        }

        private fun ensureGlow() {
            if (!attached) {
                attached = true
                v.overlay.add(glow)
                v.cameraDistance = 9000f * d
            }
            glow.setBounds(0, 0, v.width, v.height)
            glow.corner = corner()
        }

        private fun kick() {
            if (!running) {
                running = true
                last = System.nanoTime()
                v.postOnAnimation(this)
            }
        }

        override fun run() {
            val now = System.nanoTime()
            val dt = min(0.034f, (now - last) / 1_000_000_000f)
            last = now
            sc.step(dt); glowA.step(dt); rad.step(dt)
            tx.step(dt); ty.step(dt); gxS.step(dt); gyS.step(dt)
            v.scaleX = sc.x
            v.scaleY = sc.x
            v.rotationX = ty.x
            v.rotationY = tx.x
            glow.setBounds(0, 0, v.width, v.height)
            glow.gx = gxS.x
            glow.gy = gyS.x
            glow.prog = rad.x.coerceIn(0f, 1f)
            glow.amp = glowA.x.coerceAtLeast(0f)
            glow.invalidateSelf()
            val done = sc.rest() && glowA.rest() && rad.rest() && tx.rest() && ty.rest() &&
                gxS.rest() && gyS.rest()
            if (done) {
                running = false
                if (!down) {
                    sc.snap(); glowA.snap(); tx.snap(); ty.snap()
                    v.scaleX = sc.x; v.scaleY = sc.x
                    v.rotationX = 0f; v.rotationY = 0f
                    glow.amp = 0f
                    glow.invalidateSelf()
                }
            } else {
                v.postOnAnimation(this)
            }
        }

        private fun aim(e: MotionEvent) {
            val w = max(1, v.width).toFloat()
            val h = max(1, v.height).toFloat()
            gxS.target = e.x.coerceIn(0f, w)
            gyS.target = e.y.coerceIn(0f, h)
            val nx = ((e.x / w) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
            val ny = ((e.y / h) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
            val amp = if (flat) 0f else 5f * (min(w, h) / (90f * d)).coerceIn(0.3f, 1f)
            tx.target = nx * amp
            ty.target = -ny * amp
        }

        override fun onTouch(x: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (muteFocus) Sfx.mute(150)
                    down = true
                    held = false
                    ensureGlow()
                    x.animate().cancel()
                    if (!running) {
                        sc.x = x.scaleX
                        sc.v = 0f
                    }
                    gxS.x = e.x; gyS.x = e.y
                    gxS.v = 0f; gyS.v = 0f
                    aim(e)
                    sc.tune(900f, 0.86f)
                    sc.target = if (flat) rest() else 0.955f
                    glowA.target = 1f
                    rad.x = 0f; rad.v = 0f
                    rad.target = 1f
                    v.removeCallbacks(holdRun)
                    v.postDelayed(holdRun, 380)
                    kick()
                }

                MotionEvent.ACTION_MOVE -> {
                    if (down) {
                        aim(e)
                        kick()
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(holdRun)
                    if (e.actionMasked == MotionEvent.ACTION_UP && inside(x, e)) Sfx.click()
                    down = false
                    sc.tune(430f, 0.52f) // pantulan balik halus ala iOS
                    sc.target = rest()
                    glowA.target = 0f
                    tx.target = 0f
                    ty.target = 0f
                    kick()
                }
            }
            return false
        }
    }

    @JvmStatic
    fun press(v: View) {
        v.setOnTouchListener(Press(v, 1f, false))
    }

    /** Hanya glow area sentuh (tanpa skala/miring): untuk baris dalam kartu. */
    @JvmStatic
    fun pressFlat(v: View) {
        v.setOnTouchListener(Press(v, 1f, false, true))
    }

    @JvmStatic
    fun press(v: View, focusScale: Float) {
        v.setOnTouchListener(Press(v, focusScale, true))
    }

    @JvmStatic
    fun inside(v: View, e: MotionEvent): Boolean =
        e.x >= 0 && e.y >= 0 && e.x <= v.width && e.y <= v.height

    @JvmStatic
    fun focus(v: View, has: Boolean, scale: Float) {
        if (has) Sfx.tick()
        v.animate().cancel()
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
            .setStartDelay(0).setDuration(if (has) 340 else 260)
            .setInterpolator(IOS_SPRING).withLayer().start()
    }

    @JvmStatic
    fun glow(d: Drawable, has: Boolean, low: Int) {
        ValueAnimator.ofInt(d.alpha, if (has) 255 else low).apply {
            duration = 260
            interpolator = IOS_SPRING
            addUpdateListener { d.alpha = it.animatedValue as Int }
            start()
        }
    }
}
