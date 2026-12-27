package nsun5.port.launcher.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.dpF
import kotlin.math.sin

enum class MediaGlyph {
    PREV,
    PLAY,
    PAUSE,
    NEXT,
    CLOSE,
    QUEUE,
}

/**
 * Crisp pure-vector Canvas media playback icons (zero emojis or Unicode symbols).
 */
class MediaVectorIconView(
    context: Context,
    private var glyph: MediaGlyph,
    private var iconColor: Int = Colors.TextPrimary,
) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = iconColor
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = iconColor
        strokeWidth = context.dpF(1.9f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    fun setGlyph(newGlyph: MediaGlyph) {
        if (glyph != newGlyph) {
            glyph = newGlyph
            invalidate()
        }
    }

    fun setIconColor(color: Int) {
        iconColor = color
        fillPaint.color = color
        strokePaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cr = context.dpF(1.2f)

        when (glyph) {
            MediaGlyph.PLAY -> {
                path.reset()
                path.moveTo(w * 0.24f, h * 0.16f)
                path.lineTo(w * 0.84f, h * 0.50f)
                path.lineTo(w * 0.24f, h * 0.84f)
                path.close()
                canvas.drawPath(path, fillPaint)
            }

            MediaGlyph.PAUSE -> {
                rect.set(w * 0.22f, h * 0.18f, w * 0.43f, h * 0.82f)
                canvas.drawRoundRect(rect, cr, cr, fillPaint)
                rect.set(w * 0.57f, h * 0.18f, w * 0.78f, h * 0.82f)
                canvas.drawRoundRect(rect, cr, cr, fillPaint)
            }

            MediaGlyph.PREV -> {
                rect.set(w * 0.16f, h * 0.20f, w * 0.28f, h * 0.80f)
                canvas.drawRoundRect(rect, cr, cr, fillPaint)
                path.reset()
                path.moveTo(w * 0.82f, h * 0.20f)
                path.lineTo(w * 0.34f, h * 0.50f)
                path.lineTo(w * 0.82f, h * 0.80f)
                path.close()
                canvas.drawPath(path, fillPaint)
            }

            MediaGlyph.NEXT -> {
                rect.set(w * 0.72f, h * 0.20f, w * 0.84f, h * 0.80f)
                canvas.drawRoundRect(rect, cr, cr, fillPaint)
                path.reset()
                path.moveTo(w * 0.18f, h * 0.20f)
                path.lineTo(w * 0.66f, h * 0.50f)
                path.lineTo(w * 0.18f, h * 0.80f)
                path.close()
                canvas.drawPath(path, fillPaint)
            }

            MediaGlyph.QUEUE -> {
                val x1 = w * 0.18f
                val x2 = w * 0.82f
                canvas.drawLine(x1, h * 0.28f, x2, h * 0.28f, strokePaint)
                canvas.drawLine(x1, h * 0.50f, x2, h * 0.50f, strokePaint)
                canvas.drawLine(x1, h * 0.72f, w * 0.62f, h * 0.72f, strokePaint)
            }
            MediaGlyph.CLOSE -> {
                val d = minOf(w, h) * 0.28f
                val cx = w / 2f
                val cy = h / 2f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, strokePaint)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, strokePaint)
            }
        }
    }
}

/**
 * Animated 3-bar audio equalizer waveform for the Dynamic Island pill.
 */
class EqualizerBarsView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Colors.AccentCyanEdge
    }
    private val rect = RectF()
    private var playing = false
    private var phase = 0f

    fun updateState(isPlaying: Boolean, timeSec: Float) {
        playing = isPlaying
        phase = timeSec
        paint.color = Colors.AccentCyanEdge
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val barW = w * 0.22f
        val gap = (w - barW * 3f) / 2f
        val minH = h * 0.24f

        for (i in 0 until 3) {
            val amp = if (playing) {
                0.35f + 0.65f * ((sin(phase * (5.2f + i * 1.7f) + i * 1.3f) + 1f) * 0.5f)
            } else {
                0.28f
            }
            val barH = (minH + (h - minH) * amp).coerceIn(minH, h)
            val left = i * (barW + gap)
            val top = (h - barH) / 2f
            rect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint)
        }
    }
}
