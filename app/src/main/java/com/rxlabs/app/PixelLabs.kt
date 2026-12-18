package com.rxlabs.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.View
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pratinjau Pixel Labs: adegan tembok + rumput dibuat prosedural, lalu "After"
 * dirender ulang sesuai level, Sharp Pixels dan Hard Distance Steps.
 */
internal object PixelScene {
    const val W = 360
    const val H = 450
    private const val SW = 120
    private const val SH = 150
    private val BASE = floatArrayOf(0f, 3.5f, 7f, 22f, 38f)

    /** Bitmap "Before" (sekali dibuat, dipakai ulang). */
    val before: Bitmap by lazy { buildScene() }
    private val beforePx: IntArray by lazy {
        IntArray(W * H).also { before.getPixels(it, 0, W, 0, 0, W, H) }
    }

    private class Rng(private var s: Int) {
        fun next(): Float {
            s += 0x6D2B79F5
            var t = (s xor (s ushr 15)) * (1 or s)
            t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
            return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
        }
    }

    private fun hash(a: Int, b: Int): Float {
        val t = sin(a * 127.1 + b * 311.7) * 43758.5453
        return (t - floor(t)).toFloat()
    }

    private fun c8(v: Float): Int = v.roundToInt().coerceIn(0, 255)

    private fun buildScene(): Bitmap {
        val px = IntArray(SW * SH)
        val r = Rng(11)
        val moss = HashMap<Int, Float>()
        val hz = 72
        val bw = 20
        val bh = 9

        fun put(x: Int, y: Int, cr: Float, cg: Float, cb: Float, k: Float) {
            px[y * SW + x] = (0xFF shl 24) or (c8(cr * k) shl 16) or (c8(cg * k) shl 8) or c8(cb * k)
        }

        for (y in 0 until hz) {
            val row = y / bh
            val off = if (row % 2 == 1) bw / 2 else 0
            for (x in 0 until SW) {
                val col = (x + off) / bw
                val lx = (x + off) - col * bw
                val ly = y - row * bh
                val key = row * 100 + col
                val m = moss.getOrPut(key) { r.next() }
                val n = (r.next() - 0.5f) * 34f
                val k = if (y > hz - 12) 0.75f + 0.25f * (hz - y) / 12f else 1f
                when {
                    lx == 0 || ly == 0 -> put(x, y, 52 + n / 2, 44 + n / 2, 40 + n / 2, k)
                    m < 0.24f || (m < 0.4f && lx > bw * 0.55f) -> put(x, y, 100 + n, 130 + n, 60 + n * 0.6f, k)
                    else -> put(x, y, 134 + n + m * 18, 114 + n + m * 12, 98 + n, k)
                }
            }
        }
        for (y in hz until SH) {
            val t = (y - hz).toFloat() / (SH - hz)
            val dk = 0.55f + 0.45f * min(1f, (y - hz) / 14f)
            for (x in 0 until SW) {
                val nn = (r.next() - 0.5f) * 30f
                val edge = 14 + t * 80
                val cell = hash(x shr 2, (y shr 2) + 9)
                if (x < edge && cell < 0.68f) {
                    val stripe = if ((y * 2 + x) % 7 == 0) -24f else 0f
                    put(x, y, 118 + nn + stripe, 82 + nn + stripe, 46 + nn * 0.6f + stripe, dk)
                } else {
                    val s2 = if (r.next() < 0.14f) 26f else 0f
                    put(x, y, 36 + nn * 0.6f + s2, 86 + nn + s2, 34 + nn * 0.5f, dk)
                }
            }
        }
        val sc = Bitmap.createBitmap(SW, SH, Bitmap.Config.ARGB_8888)
        sc.setPixels(px, 0, SW, 0, 0, SW, SH)
        val cv = Canvas(sc)
        val p = Paint().apply { color = 0xCCC8C8C3.toInt() }
        for (q in arrayOf(intArrayOf(9, 112, 2, 6), intArrayOf(14, 123, 3, 8), intArrayOf(8, 136, 3, 9), intArrayOf(21, 104, 1, 4))) {
            cv.drawRect(q[0].toFloat(), q[1].toFloat(), (q[0] + q[2]).toFloat(), (q[1] + q[3]).toFloat(), p)
        }
        return Bitmap.createScaledBitmap(sc, W, H, true)
    }

    /** Render "After": blok rata-rata per baris, lebar blok mengecil menurut jarak, lalu blur jika Sharp mati. */
    fun render(level: Int, sharp: Boolean, hard: Boolean): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        if (level == 0) {
            out.setPixels(beforePx, 0, W, 0, 0, W, H)
            return out
        }
        val s = beforePx
        val base = BASE[level]
        val ch = Array(3) { IntArray(W * H) }
        var y = 0
        while (y < H) {
            val p = y.toFloat() / H
            val f = if (hard) {
                if (p < 0.3f) 1f else if (p < 0.55f) 0.7f else if (p < 0.8f) 0.5f else 0.32f
            } else 1f - 0.68f * p
            val b = max(1, (base * f).roundToInt())
            val h = min(b, H - y)
            var x = 0
            while (x < W) {
                val w = min(b, W - x)
                var sr = 0L
                var sg = 0L
                var sb = 0L
                for (yy in y until y + h) for (xx in x until x + w) {
                    val c = s[yy * W + xx]
                    sr += (c shr 16) and 0xFF
                    sg += (c shr 8) and 0xFF
                    sb += c and 0xFF
                }
                val cnt = (w * h).toFloat()
                val vr = c8(sr / cnt)
                val vg = c8(sg / cnt)
                val vb = c8(sb / cnt)
                for (yy in y until y + h) for (xx in x until x + w) {
                    val j = yy * W + xx
                    ch[0][j] = vr
                    ch[1][j] = vg
                    ch[2][j] = vb
                }
                x += b
            }
            y += b
        }
        if (!sharp) {
            val rad = max(1, min(14, (base * 0.5f).roundToInt()))
            val tmp = IntArray(W * H)
            for (c in 0 until 3) {
                blur(ch[c], tmp, rad, true)
                blur(tmp, ch[c], rad, false)
                blur(ch[c], tmp, rad, true)
                blur(tmp, ch[c], rad, false)
            }
        }
        val px = IntArray(W * H) { (0xFF shl 24) or (ch[0][it] shl 16) or (ch[1][it] shl 8) or ch[2][it] }
        out.setPixels(px, 0, W, 0, 0, W, H)
        return out
    }

    private fun blur(src: IntArray, dst: IntArray, rad: Int, horiz: Boolean) {
        val n = if (horiz) W else H
        val lines = if (horiz) H else W
        val step = if (horiz) 1 else W
        val ls = if (horiz) W else 1
        val div = 2 * rad + 1
        for (l in 0 until lines) {
            val o = l * ls
            var sum = 0
            for (k in -rad..rad) sum += src[o + k.coerceIn(0, n - 1) * step]
            for (i in 0 until n) {
                dst[o + i * step] = (sum.toFloat() / div).roundToInt()
                sum += src[o + min(n - 1, i + rad + 1) * step] - src[o + max(0, i - rad) * step]
            }
        }
    }
}

/** Kartu pratinjau Before | After dengan garis pembagi yang bisa digeser dan tombol tahan "Before". */
internal class PixelPreview(c: Context, private val fBold: Typeface?, private val holdLabel: String) : View(c) {
    private val d = c.resources.displayMetrics.density
    private var after: Bitmap? = null
    private var sharp = false
    private var pos = 0.5f
    private var hold = false
    private var dragging = false

    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val crisp = Paint()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.2f * d
        color = 0xFF0B1B3A.toInt()
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = fBold
        color = 0xFFFFFFFF.toInt()
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
    }
    private val scrim = Paint()
    private val sky = 0xFF8CC4FF.toInt()
    private val clip = Path()
    private val src = Rect()
    private val dst = RectF()
    private val holdRect = RectF()
    private val tmp = RectF()
    private val arrows = Path()

    fun setAfter(b: Bitmap, sharpEdges: Boolean) {
        after = b
        sharp = sharpEdges
        invalidate()
    }

    private fun drawScrim(canvas: Canvas, w: Float, h: Float) {
        scrim.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x66060810, 0x00060810, 0x00060810, 0x80060810.toInt()), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, scrim)
    }

    /** Pil kaca: isi gelap tembus pandang + garis tepi putih tipis, senada kartu liquid-glass app. */
    private fun glassPill(canvas: Canvas, r: RectF, accent: Boolean) {
        val rad = r.height() / 2
        fill.color = 0x990A0F1A.toInt()
        canvas.drawRoundRect(r, rad, rad, fill)
        edge.color = if (accent) 0x778CC4FF else 0x30FFFFFF
        canvas.drawRoundRect(r, rad, rad, edge)
    }

    private fun pill(canvas: Canvas, label: String, size: Float, spacing: Float, l: Float, t: Float, padX: Float, padY: Float) {
        text.textSize = size * d
        text.letterSpacing = spacing
        val w = text.measureText(label)
        tmp.set(l, t, l + w + padX * 2, t + text.textSize + padY * 2)
        glassPill(canvas, tmp, false)
        canvas.drawText(label, tmp.left + padX, tmp.bottom - padY - text.descent(), text)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 26f * d
        clip.reset()
        clip.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)

        val sc = max(w / PixelScene.W, h / PixelScene.H)
        val sw = w / sc
        val sh = h / sc
        src.set(((PixelScene.W - sw) / 2).toInt(), ((PixelScene.H - sh) / 2).toInt(), ((PixelScene.W + sw) / 2).toInt(), ((PixelScene.H + sh) / 2).toInt())
        dst.set(0f, 0f, w, h)
        canvas.drawBitmap(PixelScene.before, src, dst, smooth)

        val a = after
        val m = 16f * d
        if (a != null && !hold) {
            val sx = w * pos
            canvas.save()
            canvas.clipRect(sx, 0f, w, h)
            canvas.drawBitmap(a, src, dst, if (sharp) crisp else smooth)
            canvas.restore()
            drawScrim(canvas, w, h)
            fill.color = 0xCCFFFFFF.toInt()
            canvas.drawRect(sx - 1f * d, 0f, sx + 1f * d, h, fill)
            val cy = h / 2
            val hr = 19f * d
            fill.color = 0x338CC4FF
            canvas.drawCircle(sx, cy, hr + 5f * d, fill)
            fill.color = 0xE60A0F1A.toInt()
            canvas.drawCircle(sx, cy, hr, fill)
            edge.color = 0xAA8CC4FF.toInt()
            canvas.drawCircle(sx, cy, hr, edge)
            arrows.reset()
            val hd = 4.5f * d
            arrows.moveTo(sx - 3f * d, cy - hd); arrows.lineTo(sx - 3f * d - hd, cy); arrows.lineTo(sx - 3f * d, cy + hd)
            arrows.moveTo(sx + 3f * d, cy - hd); arrows.lineTo(sx + 3f * d + hd, cy); arrows.lineTo(sx + 3f * d, cy + hd)
            stroke.color = 0xFFFFFFFF.toInt()
            stroke.strokeWidth = 2f * d
            canvas.drawPath(arrows, stroke)
            text.textSize = 11.5f * d
            text.letterSpacing = 0.18f
            val aw = text.measureText("AFTER") + 28f * d
            pill(canvas, "AFTER", 11.5f, 0.18f, w - m - aw, m, 14f * d, 8f * d)
        }
        if (a == null || hold) drawScrim(canvas, w, h)
        pill(canvas, "BEFORE", 11.5f, 0.18f, m, m, 14f * d, 8f * d)

        text.textSize = 13f * d
        text.letterSpacing = 0f
        val bh = text.textSize + 20f * d
        val bw = 16f * d + 16f * d + 10f * d + text.measureText(holdLabel) + 18f * d
        holdRect.set(w - m - bw, h - m - bh, w - m, h - m)
        glassPill(canvas, holdRect, hold)
        canvas.drawText(holdLabel, holdRect.left + 42f * d, holdRect.bottom - 10f * d - text.descent(), text)
        val ic = holdRect.left + 24f * d
        val icy = holdRect.centerY()
        stroke.color = sky
        stroke.strokeWidth = 1.8f * d
        canvas.drawCircle(ic, icy, 8f * d, stroke)
        fill.color = sky
        canvas.drawCircle(ic, icy, 2.6f * d, fill)
        canvas.restore()
        // garis tepi kartu
        edge.color = 0x2EFFFFFF
        canvas.drawRoundRect(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d, r, r, edge)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
    }

    /** Hanya tombol "Before" dan gagang pembagi yang menangkap sentuhan; sisanya diteruskan agar halaman bisa di-scroll. */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val sx = width * pos
                val nearHandle = Math.abs(e.x - sx) < 16f * d ||
                    Math.hypot((e.x - sx).toDouble(), (e.y - height / 2f).toDouble()) < 46f * d
                if (holdRect.contains(e.x, e.y)) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    hold = true
                } else if (nearHandle) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    pos = (e.x / width).coerceIn(0.02f, 0.98f)
                } else {
                    return false
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                pos = (e.x / width).coerceIn(0.02f, 0.98f)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                hold = false
                dragging = false
                invalidate()
            }
        }
        return true
    }
}

/** Slider 5 titik (Original, Light, Retro, Blocky, Extreme) dengan ikon piksel dan label di bawah tiap titik. */
internal class StopSlider(
    c: Context,
    private val names: Array<String>,
    private val fSemi: Typeface?,
    private val fBold: Typeface?,
    private val sky: Int,
    private val muted: Int,
    private val onPick: (Int) -> Unit
) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12f * d
    }
    private val rect = RectF()
    private val iconClip = Path()
    private var cur = 0
    private var shown = 0f
    private var anim: ValueAnimator? = null
    private val grid = intArrayOf(8, 5, 4, 3, 2)
    private val shade = floatArrayOf(0.95f, 0.55f, 0.75f, 0.35f)

    fun setLevel(level: Int, animate: Boolean) {
        val to = level.coerceIn(0, names.lastIndex)
        cur = to
        anim?.cancel()
        if (!animate) {
            shown = to.toFloat()
            invalidate()
            return
        }
        val from = shown
        anim = ValueAnimator.ofFloat(from, to.toFloat()).apply {
            duration = 240
            interpolator = Fx.IOS_SPRING
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (112f * d).roundToInt())
    }

    private fun x0() = 30f * d
    private fun step() = (width - 60f * d) / (names.size - 1)

    override fun onDraw(canvas: Canvas) {
        val x0 = x0()
        val st = step()
        val cy = 24f * d
        val rh = 6f * d
        val tx = x0 + st * shown

        fill.color = 0x30FFFFFF
        rect.set(x0 - 8f * d, cy - rh / 2, x0 + st * (names.size - 1) + 8f * d, cy + rh / 2)
        canvas.drawRoundRect(rect, rh, rh, fill)
        fill.color = sky
        rect.set(x0 - 8f * d, cy - rh / 2, tx, cy + rh / 2)
        canvas.drawRoundRect(rect, rh, rh, fill)

        for (i in names.indices) {
            val cx = x0 + st * i
            fill.color = if (i <= shown + 0.01f) sky else 0x55FFFFFF
            rect.set(cx - 4.5f * d, cy - 4.5f * d, cx + 4.5f * d, cy + 4.5f * d)
            canvas.drawRoundRect(rect, 3f * d, 3f * d, fill)
        }

        fill.color = (sky and 0xFFFFFF) or 0x40000000
        rect.set(tx - 21f * d, cy - 21f * d, tx + 21f * d, cy + 21f * d)
        canvas.drawRoundRect(rect, 14f * d, 14f * d, fill)
        fill.color = 0xFFFFFFFF.toInt()
        rect.set(tx - 16f * d, cy - 16f * d, tx + 16f * d, cy + 16f * d)
        canvas.drawRoundRect(rect, 11f * d, 11f * d, fill)

        for (i in names.indices) {
            val on = i == cur
            val cx = x0 + st * i
            val isz = 22f * d
            val top = 56f * d
            rect.set(cx - isz / 2, top, cx + isz / 2, top + isz)
            iconClip.reset()
            iconClip.addRoundRect(rect, 6f * d, 6f * d, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(iconClip)
            val n = grid[i]
            val cell = isz / n
            val base = if (on) sky else 0xFF9AA6BC.toInt()
            for (gy in 0 until n) for (gx in 0 until n) {
                val a = (shade[(gx * 7 + gy * 13 + i * 5) % 4] * 255).roundToInt()
                fill.color = (base and 0xFFFFFF) or (a shl 24)
                canvas.drawRect(rect.left + gx * cell, top + gy * cell, rect.left + (gx + 1) * cell + 0.5f, top + (gy + 1) * cell + 0.5f, fill)
            }
            canvas.restore()
            label.typeface = if (on) fBold else fSemi
            label.color = if (on) 0xFFFFFFFF.toInt() else muted
            canvas.drawText(names[i], cx, top + isz + 20f * d, label)
        }
    }

    private fun pick(x: Float) {
        val i = ((x - x0()) / step()).roundToInt().coerceIn(0, names.lastIndex)
        if (i == cur) return
        Sfx.click()
        setLevel(i, true)
        onPick(i)
    }

    private var downX = 0f
    private var downY = 0f
    private var locked = false
    private val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop

    /** Tap memilih titik; geser horizontal menyeret. Geser vertikal dibiarkan untuk scroll halaman. */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                locked = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!locked && Math.abs(e.x - downX) > slop && Math.abs(e.x - downX) > Math.abs(e.y - downY)) {
                    locked = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (locked) pick(e.x)
            }
            MotionEvent.ACTION_UP -> {
                if (!locked && Math.abs(e.x - downX) <= slop && Math.abs(e.y - downY) <= slop) pick(e.x)
            }
        }
        return true
    }
}
