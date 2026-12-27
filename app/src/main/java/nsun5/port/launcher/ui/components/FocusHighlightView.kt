package nsun5.port.launcher.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.widget.FrameLayout
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dpF

/**
 * Container rendering the glowing themed horizontal focus highlight bar
 * with silky 120fps slide-and-fade interpolation like a PS5 console menu.
 */
class FocusHighlightView(
    context: Context,
    private val gradientEndFraction: Float = 0.96f,
) : FrameLayout(context) {

    private var highlightAlpha = 0f
    private var animator: ValueAnimator? = null

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = context.dpF(1f)
    }

    init {
        setWillNotDraw(false)
    }

    fun setFocusedHighlight(focused: Boolean, animate: Boolean = true) {
        val target = if (focused) 1f else 0f
        animator?.cancel()
        if (!animate) {
            highlightAlpha = target
            translationX = 0f
            invalidate()
            return
        }
        val startOffset = if (focused) -context.dpF(8f) else translationX
        animator = ValueAnimator.ofFloat(highlightAlpha, target).apply {
            duration = Motion.DURATION_FOCUS
            interpolator = Motion.FluidEaseOut
            addUpdateListener {
                highlightAlpha = it.animatedValue as Float
                if (focused) {
                    translationX = startOffset * (1f - highlightAlpha)
                } else {
                    translationX = 0f
                }
                invalidate()
            }
            start()
        }
    }

    fun refreshTheme() {
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (highlightAlpha <= 0.01f) return

        val w = width.toFloat()
        val h = height.toFloat()
        val gradWidth = w * gradientEndFraction

        barPaint.shader = LinearGradient(
            0f, 0f, gradWidth, 0f,
            intArrayOf(
                Colors.withAlpha(Colors.AccentBlueStart, highlightAlpha),
                Colors.withAlpha(Colors.AccentBlueMid, highlightAlpha),
                Colors.AccentBlueEnd,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, gradWidth, h, barPaint)

        val glowWidth = context.dpF(28f)
        glowPaint.shader = LinearGradient(
            0f, 0f, glowWidth, 0f,
            Colors.withAlpha(Colors.AccentCyanGlow, 0.42f * highlightAlpha),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, glowWidth, h, glowPaint)

        linePaint.color = Colors.withAlpha(Colors.AccentCyanEdge, 0.25f * highlightAlpha)
        canvas.drawLine(0f, 0.5f, gradWidth * 0.72f, 0.5f, linePaint)

        linePaint.color = Colors.withAlpha(Colors.AccentCyanEdge, 0.18f * highlightAlpha)
        canvas.drawLine(0f, h - 0.5f, gradWidth * 0.72f, h - 0.5f, linePaint)

        edgePaint.color = Colors.withAlpha(Colors.AccentCyanEdge, highlightAlpha)
        canvas.drawRect(0f, 0f, context.dpF(4f), h, edgePaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
