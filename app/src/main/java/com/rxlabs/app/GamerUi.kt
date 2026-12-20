package com.rxlabs.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Gaya gamer (ROG / RedMagic): hitam pekat, merah neon, siku terpotong miring. Dipakai Game Deck. */
internal object Gamer {
    const val RED = 0xFFFF2A3D.toInt()
    const val RED_DEEP = 0xFFB3001B.toInt()
    const val CYAN = 0xFF00E5FF.toInt()
    const val AMBER = 0xFFFFB020.toInt()

    /** Panel siku terpotong (kiri-atas & kanan-bawah) dengan bingkai tipis dan aksen sudut opsional. */
    fun panel(d: Float, cutDp: Float, fill: Int, edge: Int, edgeDp: Float = 1f, accent: Int = 0): Drawable =
        AngledDrawable(d, cutDp, fill, edge, edgeDp, accent, false)

    /** Tombol utama: gradasi merah neon, siku terpotong. */
    fun primary(d: Float, cutDp: Float): Drawable =
        AngledDrawable(d, cutDp, RED, 0, 0f, 0, true)
}

internal class AngledDrawable(
    private val d: Float,
    private val cutDp: Float,
    private val fill: Int,
    private val edge: Int,
    private val edgeDp: Float,
    private val accent: Int,
    private val gradient: Boolean
) : Drawable() {
    private val path = Path()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        path.reset()
        if (b.isEmpty) return
        val inset = if (edgeDp > 0f) edgeDp * d / 2f else 0f
        val l = b.left + inset
        val t = b.top + inset
        val r = b.right - inset
        val bt = b.bottom - inset
        val cut = max(0f, min(cutDp * d, min(r - l, bt - t) / 2.2f))
        path.moveTo(l + cut, t)
        path.lineTo(r, t)
        path.lineTo(r, bt - cut)
        path.lineTo(r - cut, bt)
        path.lineTo(l, bt)
        path.lineTo(l, t + cut)
        path.close()
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        p.style = Paint.Style.FILL
        if (gradient) {
            p.shader = LinearGradient(
                b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
                Gamer.RED, Gamer.RED_DEEP, Shader.TileMode.CLAMP
            )
        } else {
            p.shader = null
            p.color = fill
        }
        c.drawPath(path, p)
        p.shader = null
        if (edgeDp > 0f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = edgeDp * d
            p.color = edge
            c.drawPath(path, p)
        }
        if (accent != 0) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f * d
            p.strokeCap = Paint.Cap.SQUARE
            p.color = accent
            val len = min(14f * d, min(b.width(), b.height()) / 3f)
            val s = 1f * d
            val l = b.left + s
            val t = b.top + s
            val r = b.right - s
            val bt = b.bottom - s
            // kanan-atas
            c.drawLine(r - len, t, r, t, p)
            c.drawLine(r, t, r, t + len, p)
            // kiri-bawah
            c.drawLine(l, bt - len, l, bt, p)
            c.drawLine(l, bt, l + len, bt, p)
            p.strokeCap = Paint.Cap.BUTT
        }
        p.style = Paint.Style.FILL
    }

    override fun getOutline(outline: Outline) {
        if (!path.isEmpty) outline.setPath(path) else outline.setRect(bounds)
        outline.alpha = if (gradient) 1f else 0f
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Latar Game Deck: sampul game diredupkan, cahaya merah di kiri-bawah, garis diagonal tipis. Statis (ringan). */
internal class GamerBackdrop(c: Context, private val art: Bitmap?) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = Rect()

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        c.drawColor(0xFF050507.toInt())

        val a = art
        if (a != null && !a.isRecycled && a.height > 0) {
            val sr = a.width.toFloat() / a.height
            val dr = w / h
            if (sr > dr) {
                val nw = (a.height * dr).toInt()
                src.set((a.width - nw) / 2, 0, (a.width + nw) / 2, a.height)
            } else {
                val nh = (a.width / dr).toInt()
                src.set(0, (a.height - nh) / 2, a.width, (a.height + nh) / 2)
            }
            dst.set(0, 0, width, height)
            p.alpha = 64
            c.drawBitmap(a, src, dst, p)
            p.alpha = 255
        }

        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, h, 0x99050507.toInt(), 0xDD050507.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(0f, h, max(w, h) * 0.85f, 0x66FF2A3D, 0x00FF2A3D, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(w, 0f, max(w, h) * 0.6f, 0x2400E5FF, 0x0000E5FF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = 0x0AFFFFFF
        val step = 22f * d
        var x = -h
        while (x < w) {
            c.drawLine(x, h, x + h, 0f, p)
            x += step
        }
        p.style = Paint.Style.FILL
    }
}

/** Saklar gamer: trek jajar genjang, merah saat aktif. API sama dengan LiquidSwitch. */
internal class GamerSwitch(c: Context, checked: Boolean, private val onColor: Int) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val ev = ArgbEvaluator()
    private var pos: Float = if (checked) 1f else 0f
    private var on: Boolean = checked
    private var anim: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension((54f * d).roundToInt(), (28f * d).roundToInt())
    }

    fun isOn(): Boolean = on

    fun set(v: Boolean, animate: Boolean) {
        on = v
        anim?.cancel()
        if (!animate) {
            pos = if (v) 1f else 0f
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(pos, if (v) 1f else 0f).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                pos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun poly(l: Float, t: Float, r: Float, b: Float, skew: Float) {
        path.reset()
        path.moveTo(l + skew, t)
        path.lineTo(r, t)
        path.lineTo(r - skew, b)
        path.lineTo(l, b)
        path.close()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = pos.coerceIn(0f, 1f)
        val sk = 6f * d

        poly(d, d, w - d, h - d, sk)
        p.style = Paint.Style.FILL
        p.color = ev.evaluate(t, 0xFF1C1E27.toInt(), onColor) as Int
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = ev.evaluate(t, 0x44FFFFFF, onColor) as Int
        c.drawPath(path, p)

        val kw = 22f * d
        val x0 = 4f * d
        val x1 = w - 4f * d - kw
        val x = x0 + (x1 - x0) * t
        poly(x, 4f * d, x + kw, h - 4f * d, 4f * d)
        p.style = Paint.Style.FILL
        p.color = ev.evaluate(t, 0xFFB8BDC9.toInt(), 0xFFFFFFFF.toInt()) as Int
        c.drawPath(path, p)
    }
}
