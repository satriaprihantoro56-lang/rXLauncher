package com.rxlabs.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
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
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Inset atas (status bar / cutout). Di portrait tetap dihitung walau bar sistem sedang
 * disembunyikan (mode imersif), jadi konten tidak tabrakan dengan bar bawaan HP.
 */
internal fun WindowInsets.safeTop(v: View): Int {
    val mask = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    val vis = getInsets(mask).top
    if (v.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return vis
    return max(vis, getInsetsIgnoringVisibility(mask).top)
}

/** Gaya Game Deck ala "liquid glass": panel kaca membulat, aksen biru-cyan, kontrol pil. */
internal object Deck {
    const val ACCENT = 0xFF5CCBFF.toInt()
    const val ACCENT_DEEP = 0xFF2C7FD8.toInt()

    /** kind: 0 = kaca biasa, 1 = kaca terang (aktif / tombol), 2 = kaca redup (cekungan). */
    fun glass(d: Float, rDp: Float, kind: Int = 0, tint: Int = 0): Drawable = DeckGlass(d, rDp, kind, tint, false)

    /** Tombol utama: gradasi cyan-biru, kapsul. */
    fun primary(d: Float, rDp: Float): Drawable = DeckGlass(d, rDp, 0, 0, true)
}

internal class DeckGlass(
    private val d: Float,
    private val rDp: Float,
    private val kind: Int,
    private val tint: Int,
    private val primary: Boolean
) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var radius = 0f
    private var fillShader: Shader? = null
    private var edgeShader: Shader? = null

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val inset = 0.5f * d
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        radius = min(rDp * d, min(rect.width(), rect.height()) / 2f)
        val top = b.top.toFloat()
        val bot = b.bottom.toFloat()
        if (primary) {
            fillShader = LinearGradient(0f, top, 0f, bot, 0xFF5FC4F6.toInt(), 0xFF2B72D6.toInt(), Shader.TileMode.CLAMP)
            edgeShader = LinearGradient(0f, top, 0f, bot, 0xCCFFFFFF.toInt(), 0x44FFFFFF, Shader.TileMode.CLAMP)
        } else {
            val a0 = when (kind) { 1 -> 0x42; 2 -> 0x10; else -> 0x26 }
            val a1 = when (kind) { 1 -> 0x1C; 2 -> 0x06; else -> 0x0E }
            fillShader = LinearGradient(
                0f, top, 0f, bot,
                (a0 shl 24) or 0xFFFFFF, (a1 shl 24) or 0xFFFFFF, Shader.TileMode.CLAMP
            )
            val e0 = if (tint != 0) (tint and 0xFFFFFF) or 0xD0000000.toInt() else 0x8CFFFFFF.toInt()
            val e1 = if (tint != 0) (tint and 0xFFFFFF) or 0x50000000 else 0x24FFFFFF
            edgeShader = LinearGradient(0f, top, 0f, bot, e0, e1, Shader.TileMode.CLAMP)
        }
    }

    override fun draw(c: Canvas) {
        if (bounds.isEmpty) return
        p.style = Paint.Style.FILL
        if (!primary) {
            p.shader = null
            p.color = if (kind == 2) 0x66050810 else 0x78080C14
            c.drawRoundRect(rect, radius, radius, p)
            if (tint != 0) {
                p.color = (tint and 0xFFFFFF) or 0x40000000
                c.drawRoundRect(rect, radius, radius, p)
            }
        }
        p.shader = fillShader
        c.drawRoundRect(rect, radius, radius, p)
        p.shader = edgeShader
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        c.drawRoundRect(rect, radius, radius, p)
        p.shader = null
        p.style = Paint.Style.FILL
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
        outline.alpha = if (primary) 1f else 0f
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Latar Game Deck: sampul game diredupkan + cahaya biru lembut. Statis (ringan). */
internal class DeckBackdrop(c: Context, private val art: Bitmap?) : View(c) {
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
        c.drawColor(0xFF04060A.toInt())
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
            p.alpha = 120
            c.drawBitmap(a, src, dst, p)
            p.alpha = 255
        }
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, h, 0x66040608, 0xCC040608.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(w * 0.15f, h, max(w, h) * 0.75f, 0x4A2C7FD8, 0x002C7FD8, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(w, 0f, max(w, h) * 0.6f, 0x305CCBFF, 0x005CCBFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
    }
}

/** Saklar kapsul kaca: biru-cyan saat aktif. API sama dengan GamerSwitch. */
internal class DeckSwitch(c: Context, checked: Boolean, private val onColor: Int) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val ev = ArgbEvaluator()
    private var pos: Float = if (checked) 1f else 0f
    private var on: Boolean = checked
    private var anim: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension((52f * d).roundToInt(), (30f * d).roundToInt())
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
            duration = 320
            interpolator = Fx.IOS_SPRING
            addUpdateListener {
                pos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = pos.coerceIn(0f, 1f)
        r.set(d, d, w - d, h - d)
        p.style = Paint.Style.FILL
        p.color = ev.evaluate(t, 0x40FFFFFF, (onColor and 0xFFFFFF) or 0xE6000000.toInt()) as Int
        c.drawRoundRect(r, h / 2f, h / 2f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = ev.evaluate(t, 0x55FFFFFF, 0xAAFFFFFF.toInt()) as Int
        c.drawRoundRect(r, h / 2f, h / 2f, p)
        val kr = h / 2f - 3.5f * d
        val x0 = 3.5f * d + kr
        val x1 = w - 3.5f * d - kr
        val x = x0 + (x1 - x0) * t
        p.style = Paint.Style.FILL
        p.color = 0x33000000
        c.drawCircle(x, h / 2f + d, kr, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(x, h / 2f, kr, p)
    }
}

/** Segmented kapsul: thumb kaca bernuansa biru meluncur, lencana centang di pojok kanan atas. */
internal class DeckSeg(
    c: Context,
    private val labels: List<String>,
    selected: Int,
    private val fSemi: Typeface?,
    private val fBold: Typeface?,
    private val onPick: (Int) -> Unit
) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 14f * d
    }
    private val track = DeckGlass(d, 99f, 2, 0, false)
    private val thumb = DeckGlass(d, 99f, 1, Deck.ACCENT, false)
    private val check = Path()
    private var cur = selected.coerceIn(0, labels.lastIndex)
    private var shown = cur.toFloat()
    private var anim: ValueAnimator? = null
    private var downX = 0f
    private val topPad = 8f * d
    private val inset = 4f * d

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (56f * d).roundToInt())
    }

    private fun segW(): Float = (width - inset * 2f) / max(1, labels.size)

    override fun onDraw(c: Canvas) {
        val w = width
        val tTop = topPad
        val tBot = height - 2f * d
        track.setBounds(0, tTop.roundToInt(), w, tBot.roundToInt())
        track.draw(c)
        val sw = segW()
        val tl = inset + sw * shown
        thumb.setBounds(
            tl.roundToInt(), (tTop + inset).roundToInt(),
            (tl + sw).roundToInt(), (tBot - inset).roundToInt()
        )
        thumb.draw(c)

        val cy = (tTop + tBot) / 2f
        val fm = tp.fontMetrics
        val base = cy - (fm.ascent + fm.descent) / 2f
        for (i in labels.indices) {
            val sel = abs(i - shown) < 0.5f
            tp.typeface = if (sel) fBold else fSemi
            tp.color = if (sel) 0xFFFFFFFF.toInt() else 0xFFB8C0D0.toInt()
            c.drawText(labels[i], inset + sw * (i + 0.5f), base, tp)
        }

        // lencana centang
        val near = abs(shown - shown.roundToInt())
        val al = (1f - near * 2f).coerceIn(0f, 1f)
        if (al > 0.02f) {
            val cx = tl + sw - 7f * d
            val by = tTop + 1f * d
            p.style = Paint.Style.FILL
            p.color = (Deck.ACCENT and 0xFFFFFF) or ((al * 255).toInt() shl 24)
            c.drawCircle(cx, by, 8f * d, p)
            check.reset()
            check.moveTo(cx - 3.4f * d, by + 0.2f * d)
            check.lineTo(cx - 1f * d, by + 2.6f * d)
            check.lineTo(cx + 3.4f * d, by - 2.4f * d)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.8f * d
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = (0xFF06121C.toInt() and 0xFFFFFF) or ((al * 255).toInt() shl 24)
            c.drawPath(check, p)
            p.style = Paint.Style.FILL
        }
    }

    private fun pick(i: Int) {
        if (i == cur) return
        Sfx.click()
        cur = i
        anim?.cancel()
        anim = ValueAnimator.ofFloat(shown, i.toFloat()).apply {
            duration = 420
            interpolator = Fx.IOS_SPRING
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        onPick(i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> downX = e.x
            MotionEvent.ACTION_MOVE -> {
                if (abs(e.x - downX) > 12f * d) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_UP -> {
                val sw = segW()
                if (sw > 0f) pick(((e.x - inset) / sw).toInt().coerceIn(0, labels.lastIndex))
            }
        }
        return true
    }
}

/** Slider bertitik (seperti Anti-Aliasing di desain): jalur, titik-titik, kenop bercahaya, label di bawah. */
internal class DeckStops(
    c: Context,
    private val labels: List<String>,
    selected: Int,
    private val fSemi: Typeface?,
    private val fBold: Typeface?,
    private val onPick: (Int) -> Unit
) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12.5f * d
    }
    private val rect = RectF()
    private var cur = selected.coerceIn(0, labels.lastIndex)
    private var shown = cur.toFloat()
    private var anim: ValueAnimator? = null

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (74f * d).roundToInt())
    }

    private fun x0() = 24f * d
    private fun x1() = width - 24f * d
    private fun stepW() = (x1() - x0()) / max(1, labels.size - 1)
    private fun posAt(x: Float): Float = ((x - x0()) / max(1f, stepW())).coerceIn(0f, labels.lastIndex.toFloat())

    override fun onDraw(c: Canvas) {
        val cy = 24f * d
        val a = x0()
        val b = x1()
        val st = stepW()
        val kx = a + st * shown
        val half = 3f * d

        p.style = Paint.Style.FILL
        p.shader = null
        p.color = 0x33FFFFFF
        rect.set(a, cy - half, b, cy + half)
        c.drawRoundRect(rect, half, half, p)

        p.shader = LinearGradient(a, 0f, max(kx, a + 1f), 0f, Deck.ACCENT_DEEP, Deck.ACCENT, Shader.TileMode.CLAMP)
        rect.set(a, cy - half, max(kx, a + 1f), cy + half)
        c.drawRoundRect(rect, half, half, p)
        p.shader = null

        for (i in labels.indices) {
            val x = a + st * i
            if (i <= shown + 0.01f) {
                p.color = Deck.ACCENT
                c.drawCircle(x, cy, 6f * d, p)
            } else {
                p.color = 0xFF4A5468.toInt()
                c.drawCircle(x, cy, 6f * d, p)
                p.color = 0xFF121722.toInt()
                c.drawCircle(x, cy, 3.4f * d, p)
            }
        }

        p.color = (Deck.ACCENT and 0xFFFFFF) or 0x40000000
        c.drawCircle(kx, cy, 19f * d, p)
        p.color = 0xFFF2FBFF.toInt()
        c.drawCircle(kx, cy, 12f * d, p)
        p.color = Deck.ACCENT
        c.drawCircle(kx, cy, 5f * d, p)

        val near = shown.roundToInt()
        for (i in labels.indices) {
            val sel = i == near
            tp.typeface = if (sel) fBold else fSemi
            tp.color = if (sel) 0xFFFFFFFF.toInt() else 0xFF9AA3B5.toInt()
            c.drawText(labels[i], a + st * i, 62f * d, tp)
        }
    }

    private fun settle(i: Int) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(shown, i.toFloat()).apply {
            duration = 300
            interpolator = Fx.IOS_SPRING
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        if (i != cur) {
            cur = i
            Sfx.click()
            onPick(i)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                anim?.cancel()
                shown = posAt(e.x)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                shown = posAt(e.x)
                invalidate()
            }
            MotionEvent.ACTION_UP -> settle(posAt(e.x).roundToInt())
            MotionEvent.ACTION_CANCEL -> settle(cur)
        }
        return true
    }
}
