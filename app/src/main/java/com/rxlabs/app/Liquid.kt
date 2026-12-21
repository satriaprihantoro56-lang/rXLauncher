package com.rxlabs.app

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
import kotlin.math.max
import kotlin.math.min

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

