package com.rxlabs.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Kaca cair gaya iOS 26: isian putih tembus pandang bergradasi, kilau specular di sisi atas,
 * cahaya dalam di sisi bawah, dan bingkai tipis bergradasi (terang di sudut kiri-atas).
 * Dipakai di atas latar yang sudah diburamkan, jadi tidak perlu blur per-view.
 *
 * kind: 0 = kartu, 1 = aktif/terpilih (lebih terang), 2 = chip halus.
 */
internal class Liquid(
    private val rad: Float,
    private val d: Float,
    private val kind: Int = 0,
    private val tintCol: Int = 0
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spec = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, d * 1.0f)
    }
    private val rf = RectF()
    private val clip = Path()
    private var a = 255
    private var rimOnly = false

    fun radius(): Float = rad

    /** Hanya bingkai gradasi (tanpa isian), untuk lapisan foreground di atas gambar. */
    fun rimOnly(): Liquid {
        rimOnly = true
        return this
    }

    override fun onBoundsChange(b: Rect) {
        val w = max(1, b.width()).toFloat()
        val h = max(1, b.height()).toFloat()
        val (t, bt) = when (kind) {
            1 -> 0x44 to 0x22
            2 -> 0x14 to 0x0A
            else -> 0x24 to 0x0F
        }
        fill.shader = LinearGradient(
            0f, 0f, 0f, h,
            (t shl 24) or 0xFFFFFF, (bt shl 24) or 0xFFFFFF, Shader.TileMode.CLAMP
        )
        spec.shader = LinearGradient(
            0f, 0f, 0f, h * 0.5f,
            if (kind == 1) 0x55FFFFFF else 0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        glowP.shader = LinearGradient(
            0f, h, 0f, h * 0.62f,
            0x1CFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        rim.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xB8FFFFFF.toInt(), 0x1CFFFFFF, 0x0AFFFFFF, 0x55FFFFFF),
            floatArrayOf(0f, 0.34f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        rf.set(b)
        val r = min(rad, min(rf.width(), rf.height()) / 2f)
        if (!rimOnly) {
        c.save()
        clip.reset()
        clip.addRoundRect(rf, r, r, Path.Direction.CW)
        c.clipPath(clip)
        c.translate(rf.left, rf.top)
        fill.alpha = a
        c.drawRect(0f, 0f, rf.width(), rf.height(), fill)
        if (tintCol != 0) {
            val tp = glowP
            val old = tp.shader
            tp.shader = null
            tp.color = tintCol
            tp.alpha = a * (tintCol ushr 24) / 255
            c.drawRect(0f, 0f, rf.width(), rf.height(), tp)
            tp.shader = old
        }
        spec.alpha = a
        c.drawRect(0f, 0f, rf.width(), rf.height() * 0.5f, spec)
        glowP.alpha = a
        c.drawRect(0f, rf.height() * 0.62f, rf.width(), rf.height(), glowP)
        c.restore()
        }
        val s = rim.strokeWidth / 2f
        c.save()
        c.translate(rf.left, rf.top)
        rim.alpha = a
        c.drawRoundRect(RECT.also { it.set(s, s, rf.width() - s, rf.height() - s) }, max(0f, r - s), max(0f, r - s), rim)
        c.restore()
    }

    override fun getOutline(outline: Outline) {
        val b = bounds
        outline.setRoundRect(b, min(rad, min(b.width(), b.height()) / 2f))
    }

    override fun setAlpha(alpha: Int) {
        a = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = a
    override fun setColorFilter(f: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        val RECT = RectF()
    }
}

/**
 * Slider kaca: trek kapsul tipis, isian berwarna, kenop putih yang memanjang saat ditekan
 * (bergaya iOS 26). Bergeser per langkah dengan pegas, aman di dalam ScrollView.
 */
internal class LiquidSlider(
    c: Context,
    private val steps: Int,
    initial: Int,
    private val accent: Int
) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var prog = initial.coerceIn(0, steps)
    private var disp = prog.toFloat()
    private var press = 0f
    private var anim: ValueAnimator? = null
    private var pressAnim: ValueAnimator? = null
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop

    @JvmField var onChange: ((Int) -> Unit)? = null
    @JvmField var onLabel: ((Int) -> Unit)? = null

    var progress: Int
        get() = prog
        set(v) {
            setProgress(v, true)
        }

    fun setProgress(v: Int, animate: Boolean) {
        val nv = v.coerceIn(0, steps)
        prog = nv
        onLabel?.invoke(nv)
        moveTo(nv.toFloat(), animate)
    }

    private fun moveTo(t: Float, animate: Boolean) {
        anim?.cancel()
        if (!animate) {
            disp = t
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(disp, t).apply {
            duration = 320
            interpolator = Fx.IOS_SPRING
            addUpdateListener {
                disp = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun squeeze(down: Boolean) {
        pressAnim?.cancel()
        pressAnim = ValueAnimator.ofFloat(press, if (down) 1f else 0f).apply {
            duration = if (down) 220 else 380
            interpolator = if (down) Fx.IOS_SPRING else Fx.IOS_BOUNCE
            addUpdateListener {
                press = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (36f * d).roundToInt())
    }

    private fun trackLeft() = 16f * d
    private fun trackRight() = width - 16f * d

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val cy = h / 2f
        val th = 6f * d
        val l = trackLeft()
        val rr = trackRight()
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = 0x2EFFFFFF
        r.set(l, cy - th / 2f, rr, cy + th / 2f)
        c.drawRoundRect(r, th, th, p)
        val frac = if (steps <= 0) 0f else (disp / steps).coerceIn(0f, 1f)
        val kh = 24f * d
        val kw = kh * (1f + 0.5f * press)
        val travel = (rr - l)
        val kx = l + travel * frac
        p.shader = LinearGradient(l, 0f, max(l + 1f, kx), 0f, (accent and 0xFFFFFF) or 0xAA000000.toInt(), accent or 0xFF000000.toInt(), Shader.TileMode.CLAMP)
        r.set(l, cy - th / 2f, kx, cy + th / 2f)
        c.drawRoundRect(r, th, th, p)
        p.shader = null
        // bayangan kenop
        p.color = 0x30000000
        r.set(kx - kw / 2f, cy - kh / 2f + 1.6f * d, kx + kw / 2f, cy + kh / 2f + 1.6f * d)
        c.drawRoundRect(r, kh / 2f, kh / 2f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.alpha = (255f * (1f - 0.1f * press)).roundToInt()
        r.set(kx - kw / 2f, cy - kh / 2f, kx + kw / 2f, cy + kh / 2f)
        c.drawRoundRect(r, kh / 2f, kh / 2f, p)
        p.alpha = 255
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0x00FFFFFF, 0x22000000, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, kh / 2f, kh / 2f, p)
        p.shader = null
    }

    private fun fromX(x: Float): Int {
        val l = trackLeft()
        val t = ((x - l) / max(1f, trackRight() - l)).coerceIn(0f, 1f)
        return (t * steps).roundToInt()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                dragging = false
                squeeze(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop && abs(e.x - downX) > abs(e.y - downY)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    val np = fromX(e.x)
                    // geser halus mengikuti jari, label/nilai berubah per langkah
                    val l = trackLeft()
                    val t = ((e.x - l) / max(1f, trackRight() - l)).coerceIn(0f, 1f)
                    anim?.cancel()
                    disp = t * steps
                    invalidate()
                    if (np != prog) {
                        prog = np
                        onLabel?.invoke(np)
                        onChange?.invoke(np)
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!dragging && abs(e.x - downX) <= slop && abs(e.y - downY) <= slop) {
                    val np = fromX(e.x)
                    if (np != prog) {
                        prog = np
                        onLabel?.invoke(np)
                        onChange?.invoke(np)
                    }
                }
                moveTo(prog.toFloat(), true)
                squeeze(false)
                Sfx.tick()
                parent?.requestDisallowInterceptTouchEvent(false)
            }

            MotionEvent.ACTION_CANCEL -> {
                moveTo(prog.toFloat(), true)
                squeeze(false)
            }
        }
        return true
    }
}
