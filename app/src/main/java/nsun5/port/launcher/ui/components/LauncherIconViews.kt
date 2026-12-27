package nsun5.port.launcher.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF

enum class SocialGlyph {
    MUSIC,
    YOUTUBE,
    TELEGRAM,
    COFFEE,
    GITHUB,
}

enum class HeaderGlyph {
    IMPORT_FOLDER,
    BACK_ARROW,
    RESET,
    SEARCH,
}

class SocialIconView(
    context: Context,
    glyph: SocialGlyph,
    onClick: () -> Unit,
) : FrameLayout(context) {
    private val icon = SocialGlyphCanvas(context, glyph)

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        addView(icon, LayoutParams(context.dp(20), context.dp(20), Gravity.CENTER))
    }

    fun setMuted(muted: Boolean) {
        icon.setMuted(muted)
    }

    private class SocialGlyphCanvas(
        context: Context,
        private val glyph: SocialGlyph,
    ) : View(context) {
        private var isMuted = false

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val rect = RectF()
        private val path = Path()

        fun setMuted(muted: Boolean) {
            isMuted = muted
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            when (glyph) {
                SocialGlyph.MUSIC -> {
                    val alpha = if (isMuted) 0.50f else 1.0f
                    fillPaint.color = Colors.withAlpha(Colors.TextPrimary, alpha)
                    strokePaint.color = Colors.withAlpha(Colors.TextPrimary, alpha)
                    strokePaint.strokeWidth = context.dpF(1.9f)

                    // Beamed eighth note pair (clean crisp music icon)
                    // Left stem
                    canvas.drawLine(w * 0.34f, h * 0.24f, w * 0.34f, h * 0.72f, strokePaint)
                    // Right stem
                    canvas.drawLine(w * 0.78f, h * 0.16f, w * 0.78f, h * 0.64f, strokePaint)
                    // Top beam
                    path.reset()
                    path.moveTo(w * 0.34f, h * 0.22f)
                    path.lineTo(w * 0.78f, h * 0.14f)
                    path.lineTo(w * 0.78f, h * 0.27f)
                    path.lineTo(w * 0.34f, h * 0.35f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                    // Left note head
                    rect.set(w * 0.12f, h * 0.63f, w * 0.38f, h * 0.85f)
                    canvas.drawOval(rect, fillPaint)
                    // Right note head
                    rect.set(w * 0.56f, h * 0.55f, w * 0.82f, h * 0.77f)
                    canvas.drawOval(rect, fillPaint)

                    if (isMuted) {
                        strokePaint.color = Colors.AccentCyanEdge
                        strokePaint.strokeWidth = context.dpF(2.0f)
                        canvas.drawLine(w * 0.14f, h * 0.14f, w * 0.86f, h * 0.86f, strokePaint)
                    }
                }

                SocialGlyph.YOUTUBE -> {
                    fillPaint.color = Colors.TextPrimary
                    rect.set(0f, h * 0.14f, w, h * 0.86f)
                    canvas.drawRoundRect(rect, context.dpF(4f), context.dpF(4f), fillPaint)
                    fillPaint.color = Colors.IconCutoutDark
                    path.reset()
                    path.moveTo(w * 0.41f, h * 0.34f)
                    path.lineTo(w * 0.68f, h * 0.50f)
                    path.lineTo(w * 0.41f, h * 0.66f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                }

                SocialGlyph.TELEGRAM -> {
                    fillPaint.color = Colors.TextPrimary
                    path.reset()
                    path.moveTo(w * 0.94f, h * 0.14f)
                    path.lineTo(w * 0.08f, h * 0.48f)
                    path.lineTo(w * 0.39f, h * 0.59f)
                    path.lineTo(w * 0.78f, h * 0.30f)
                    path.lineTo(w * 0.48f, h * 0.65f)
                    path.lineTo(w * 0.76f, h * 0.87f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                    fillPaint.color = Colors.withAlpha(Colors.TextPrimary, 0.85f)
                    path.reset()
                    path.moveTo(w * 0.41f, h * 0.62f)
                    path.lineTo(w * 0.41f, h * 0.84f)
                    path.lineTo(w * 0.54f, h * 0.71f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                }

                SocialGlyph.COFFEE -> {
                    fillPaint.color = Colors.TextPrimary
                    path.reset()
                    path.moveTo(w * 0.10f, h * 0.24f)
                    path.lineTo(w * 0.76f, h * 0.24f)
                    path.lineTo(w * 0.76f, h * 0.62f)
                    path.cubicTo(w * 0.76f, h * 0.84f, w * 0.10f, h * 0.84f, w * 0.10f, h * 0.62f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                    strokePaint.color = Colors.TextPrimary
                    strokePaint.strokeWidth = context.dpF(2f)
                    rect.set(w * 0.64f, h * 0.31f, w * 0.92f, h * 0.63f)
                    canvas.drawArc(rect, -90f, 180f, false, strokePaint)
                    fillPaint.color = Colors.IconCutoutDark
                    path.reset()
                    path.moveTo(w * 0.43f, h * 0.64f)
                    path.cubicTo(w * 0.25f, h * 0.52f, w * 0.28f, h * 0.36f, w * 0.43f, h * 0.44f)
                    path.cubicTo(w * 0.58f, h * 0.36f, w * 0.61f, h * 0.52f, w * 0.43f, h * 0.64f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                }

                SocialGlyph.GITHUB -> {
                    fillPaint.color = Colors.TextPrimary
                    canvas.drawCircle(w / 2f, h / 2f, minOf(w, h) * 0.48f, fillPaint)
                    fillPaint.color = Colors.IconCutoutDark
                    path.reset()
                    path.moveTo(w * 0.38f, h * 0.96f)
                    path.lineTo(w * 0.38f, h * 0.78f)
                    path.cubicTo(w * 0.26f, h * 0.80f, w * 0.24f, h * 0.71f, w * 0.24f, h * 0.71f)
                    path.cubicTo(w * 0.20f, h * 0.64f, w * 0.16f, h * 0.63f, w * 0.16f, h * 0.63f)
                    path.cubicTo(w * 0.24f, h * 0.62f, w * 0.28f, h * 0.69f, w * 0.28f, h * 0.69f)
                    path.cubicTo(w * 0.33f, h * 0.76f, w * 0.39f, h * 0.72f, w * 0.41f, h * 0.69f)
                    path.cubicTo(w * 0.30f, h * 0.67f, w * 0.23f, h * 0.61f, w * 0.23f, h * 0.45f)
                    path.cubicTo(w * 0.23f, h * 0.39f, w * 0.25f, h * 0.34f, w * 0.28f, h * 0.30f)
                    path.lineTo(w * 0.29f, h * 0.18f)
                    path.lineTo(w * 0.40f, h * 0.25f)
                    path.lineTo(w * 0.60f, h * 0.25f)
                    path.lineTo(w * 0.71f, h * 0.18f)
                    path.lineTo(w * 0.72f, h * 0.30f)
                    path.cubicTo(w * 0.75f, h * 0.34f, w * 0.77f, h * 0.39f, w * 0.77f, h * 0.45f)
                    path.cubicTo(w * 0.77f, h * 0.61f, w * 0.70f, h * 0.67f, w * 0.59f, h * 0.69f)
                    path.cubicTo(w * 0.62f, h * 0.72f, w * 0.62f, h * 0.77f, w * 0.62f, h * 0.81f)
                    path.lineTo(w * 0.62f, h * 0.96f)
                    path.close()
                    canvas.drawPath(path, fillPaint)
                }
            }
        }
    }
}

class HeaderActionIconView(
    context: Context,
    glyph: HeaderGlyph,
    onClick: () -> Unit,
) : FrameLayout(context) {
    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        val icon = HeaderGlyphCanvas(context, glyph)
        addView(icon, LayoutParams(context.dp(19), context.dp(19), Gravity.CENTER))
    }

    private class HeaderGlyphCanvas(
        context: Context,
        private val glyph: HeaderGlyph,
    ) : View(context) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Colors.withAlpha(Colors.TextPrimary, 0.92f)
            strokeWidth = context.dpF(1.8f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val rect = RectF()
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            when (glyph) {
                HeaderGlyph.IMPORT_FOLDER -> {
                    path.reset()
                    path.moveTo(w * 0.08f, h * 0.22f)
                    path.lineTo(w * 0.40f, h * 0.22f)
                    path.lineTo(w * 0.50f, h * 0.34f)
                    path.lineTo(w * 0.92f, h * 0.34f)
                    path.lineTo(w * 0.92f, h * 0.82f)
                    path.lineTo(w * 0.08f, h * 0.82f)
                    path.close()
                    canvas.drawPath(path, strokePaint)
                    canvas.drawLine(w * 0.50f, h * 0.46f, w * 0.50f, h * 0.70f, strokePaint)
                    canvas.drawLine(w * 0.38f, h * 0.58f, w * 0.62f, h * 0.58f, strokePaint)
                }

                HeaderGlyph.BACK_ARROW -> {
                    path.reset()
                    path.moveTo(w * 0.30f, h * 0.28f)
                    path.lineTo(w * 0.12f, h * 0.44f)
                    path.lineTo(w * 0.30f, h * 0.60f)
                    canvas.drawPath(path, strokePaint)
                    path.reset()
                    path.moveTo(w * 0.14f, h * 0.44f)
                    path.lineTo(w * 0.64f, h * 0.44f)
                    path.cubicTo(w * 0.90f, h * 0.44f, w * 0.90f, h * 0.78f, w * 0.64f, h * 0.78f)
                    path.lineTo(w * 0.38f, h * 0.78f)
                    canvas.drawPath(path, strokePaint)
                }

                HeaderGlyph.RESET -> {
                    rect.set(w * 0.12f, h * 0.12f, w * 0.88f, h * 0.88f)
                    canvas.drawArc(rect, -50f, 290f, false, strokePaint)
                    path.reset()
                    path.moveTo(w * 0.20f, h * 0.20f)
                    path.lineTo(w * 0.16f, h * 0.42f)
                    path.lineTo(w * 0.38f, h * 0.38f)
                    canvas.drawPath(path, strokePaint)
                }

                HeaderGlyph.SEARCH -> {
                    canvas.drawCircle(w * 0.43f, h * 0.43f, w * 0.31f, strokePaint)
                    canvas.drawLine(w * 0.66f, h * 0.66f, w * 0.89f, h * 0.89f, strokePaint)
                }
            }
        }
    }
}

class ChevronView(
    context: Context,
    private val isRight: Boolean,
    color: Int,
    strokeWidthDp: Float = 1.8f,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        strokeWidth = context.dpF(strokeWidthDp)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    fun setColor(color: Int) {
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        path.reset()
        if (isRight) {
            path.moveTo(w * 0.26f, h * 0.12f)
            path.lineTo(w * 0.76f, h * 0.50f)
            path.lineTo(w * 0.26f, h * 0.88f)
        } else {
            path.moveTo(w * 0.74f, h * 0.12f)
            path.lineTo(w * 0.24f, h * 0.50f)
            path.lineTo(w * 0.74f, h * 0.88f)
        }
        canvas.drawPath(path, paint)
    }
}

class BumperButtonView(
    context: Context,
    isRight: Boolean,
    onClick: () -> Unit,
) : FrameLayout(context) {
    init {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(4f)
            setColor(Colors.BumperBg)
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        val arrow = ChevronView(context, isRight = isRight, color = Colors.BumperIcon, strokeWidthDp = 1.9f)
        addView(arrow, LayoutParams(context.dp(9), context.dp(9), Gravity.CENTER))
    }
}
