package com.nsun5.app.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.nsun5.app.R
import com.nsun5.app.ui.theme.Colors

/**
 * Full-bleed HD background artwork with directional scrims and optional sub-screen dim.
 */
class LauncherBackgroundView(context: Context) : FrameLayout(context) {
    private val scrimView = ScrimOverlayView(context)
    private val dimView = View(context).apply {
        setBackgroundColor(Colors.SubScreenDim)
        alpha = 0f
    }

    init {
        setBackgroundColor(Colors.MidnightDeep)

        val artwork = ImageView(context).apply {
            setImageResource(R.drawable.bg_artwork)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        addView(artwork, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.FILL))
    }

    fun setDimmed(dimmed: Boolean, animate: Boolean = true) {
        val target = if (dimmed) 1f else 0f
        dimView.animate().cancel()
        if (animate) {
            dimView.animate().alpha(target).setDuration(180L).start()
        } else {
            dimView.alpha = target
        }
    }

    private class ScrimOverlayView(context: Context) : View(context) {
        private val horizPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val vertPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return

            horizPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(
                    Colors.MidnightScrimLeft,
                    Colors.MidnightScrimCenter,
                    Colors.MidnightScrimRight,
                    Colors.MidnightScrimFarRight,
                ),
                floatArrayOf(0f, 0.32f, 0.68f, 1f),
                Shader.TileMode.CLAMP,
            )

            vertPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    Colors.TopVignette,
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Colors.BottomVignette,
                ),
                floatArrayOf(0f, 0.18f, 0.80f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, horizPaint)
            canvas.drawRect(0f, 0f, w, h, vertPaint)
        }
    }
}
