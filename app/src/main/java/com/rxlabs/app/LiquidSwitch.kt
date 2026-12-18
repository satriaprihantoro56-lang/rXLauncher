package com.rxlabs.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Saklar kaca: trek berwarna, tombol kapsul putih yang melar saat ditekan, geser dengan pegas. */
internal class LiquidSwitch(c: Context, checked: Boolean, private val onColor: Int) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val evaluator = ArgbEvaluator()
    private var pos: Float = if (checked) 1f else 0f
    private var press: Float = 0f
    private var on: Boolean = checked
    private var move: ValueAnimator? = null
    private var squeeze: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension((58f * d).roundToInt(), (34f * d).roundToInt())
    }

    fun isOn(): Boolean = on

    fun set(v: Boolean, animate: Boolean) {
        on = v
        move?.cancel()
        if (!animate) {
            pos = if (v) 1f else 0f
            invalidate()
            return
        }
        move = ValueAnimator.ofFloat(pos, if (v) 1f else 0f).apply {
            duration = 460
            interpolator = Fx.IOS_BOUNCE
            addUpdateListener {
                pos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun press(down: Boolean) {
        squeeze?.cancel()
        squeeze = ValueAnimator.ofFloat(press, if (down) 1f else 0f).apply {
            duration = if (down) 120 else 260
            interpolator = if (down) Fx.IOS_SPRING else Fx.IOS_BOUNCE
            addUpdateListener {
                press = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = max(0f, min(1f, pos))
        val off = 0x52787880
        p.style = Paint.Style.FILL
        p.color = evaluator.evaluate(t, off, onColor) as Int
        r.set(0f, 0f, w, h)
        c.drawRoundRect(r, h / 2f, h / 2f, p)
        p.shader = LinearGradient(0f, 0f, 0f, h, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, h / 2f, h / 2f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = 0x33FFFFFF
        r.set(d / 2f, d / 2f, w - d / 2f, h - d / 2f)
        c.drawRoundRect(r, h / 2f, h / 2f, p)

        val kh = h - 6f * d
        val kw = kh * (1.28f + 0.34f * press)
        val x0 = 3f * d
        val x1 = w - 3f * d - kw
        val x = x0 + (x1 - x0) * pos
        r.set(x, 3f * d, x + kw, 3f * d + kh)
        p.style = Paint.Style.FILL
        p.color = 0x24000000
        r.offset(0f, 1.6f * d)
        c.drawRoundRect(r, kh / 2f, kh / 2f, p)
        r.offset(0f, -1.6f * d)
        p.color = 0xFFFFFFFF.toInt()
        p.alpha = (255f * (1f - 0.12f * press)).roundToInt()
        c.drawRoundRect(r, kh / 2f, kh / 2f, p)
        p.alpha = 255
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0x00FFFFFF, 0x26000000, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, kh / 2f, kh / 2f, p)
        p.shader = null
    }
}
