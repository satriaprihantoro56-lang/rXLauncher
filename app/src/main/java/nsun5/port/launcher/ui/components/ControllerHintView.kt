package nsun5.port.launcher.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF
import nsun5.port.launcher.ui.theme.styleText

enum class ControllerGlyph {
    DPAD,
    CROSS,
    CIRCLE,
    TRIANGLE,
    SQUARE,
}

/**
 * PlayStation-style vector button hint badge paired with a short uppercase label.
 */
class ControllerHintView(
    context: Context,
    glyph: ControllerGlyph,
    initialLabel: String,
    onClick: (() -> Unit)? = null,
) : LinearLayout(context) {

    private val labelView: TextView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(4), context.dp(2), context.dp(4), context.dp(2))

        val badge = ControllerBadgeView(context, glyph)
        addView(badge, LayoutParams(context.dp(19), context.dp(19)).apply {
            marginEnd = context.dp(6)
        })

        labelView = TextView(context).apply {
            text = initialLabel
            styleText(sizeSp = 11f, color = Colors.TextSecondary, bold = true, letterSpacingEm = 0.06f)
        }
        addView(labelView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        if (onClick != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    fun setLabel(label: String) {
        labelView.text = label
    }

    private class ControllerBadgeView(
        context: Context,
        private val glyph: ControllerGlyph,
    ) : View(context) {

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Colors.HintRingStroke
            strokeWidth = context.dpF(1.4f)
        }
        private val glyphStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = context.dpF(1.5f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val rect = RectF()
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val radius = (minOf(w, h) / 2f) - context.dpF(1f)

            when (glyph) {
                ControllerGlyph.DPAD -> {
                    val arm = w * 0.28f
                    val len = w * 0.44f
                    val cr = context.dpF(2f)
                    fillPaint.color = Colors.HintDpadFill
                    rect.set(cx - arm / 2f, cy - len, cx + arm / 2f, cy + len)
                    canvas.drawRoundRect(rect, cr, cr, fillPaint)
                    rect.set(cx - len, cy - arm / 2f, cx + len, cy + arm / 2f)
                    canvas.drawRoundRect(rect, cr, cr, fillPaint)
                    fillPaint.color = Colors.IconCutoutDark
                    canvas.drawCircle(cx, cy, arm * 0.42f, fillPaint)
                }

                ControllerGlyph.CROSS -> {
                    fillPaint.color = Colors.HintRingBg
                    canvas.drawCircle(cx, cy, radius, fillPaint)
                    canvas.drawCircle(cx, cy, radius, ringStrokePaint)
                    glyphStrokePaint.color = Colors.HintCrossBlue
                    val d = radius * 0.46f
                    canvas.drawLine(cx - d, cy - d, cx + d, cy + d, glyphStrokePaint)
                    canvas.drawLine(cx + d, cy - d, cx - d, cy + d, glyphStrokePaint)
                }

                ControllerGlyph.CIRCLE -> {
                    fillPaint.color = Colors.HintRingBg
                    canvas.drawCircle(cx, cy, radius, fillPaint)
                    canvas.drawCircle(cx, cy, radius, ringStrokePaint)
                    glyphStrokePaint.color = Colors.HintCirclePink
                    canvas.drawCircle(cx, cy, radius * 0.50f, glyphStrokePaint)
                }

                ControllerGlyph.TRIANGLE -> {
                    fillPaint.color = Colors.HintRingBg
                    canvas.drawCircle(cx, cy, radius, fillPaint)
                    canvas.drawCircle(cx, cy, radius, ringStrokePaint)
                    glyphStrokePaint.color = Colors.HintTriangleMint
                    val r = radius * 0.54f
                    path.reset()
                    path.moveTo(cx, cy - r * 0.92f)
                    path.lineTo(cx + r * 0.92f, cy + r * 0.68f)
                    path.lineTo(cx - r * 0.92f, cy + r * 0.68f)
                    path.close()
                    canvas.drawPath(path, glyphStrokePaint)
                }

                ControllerGlyph.SQUARE -> {
                    fillPaint.color = Colors.HintRingBg
                    canvas.drawCircle(cx, cy, radius, fillPaint)
                    canvas.drawCircle(cx, cy, radius, ringStrokePaint)
                    glyphStrokePaint.color = Colors.HintSquareLavender
                    val s = radius * 0.90f
                    canvas.drawRect(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f, glyphStrokePaint)
                }
            }
        }
    }
}
