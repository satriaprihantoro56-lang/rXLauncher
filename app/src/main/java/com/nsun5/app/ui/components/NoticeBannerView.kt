package com.nsun5.app.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.nsun5.app.ui.theme.Colors
import com.nsun5.app.ui.theme.dp
import com.nsun5.app.ui.theme.dpF
import com.nsun5.app.ui.theme.styleText

/**
 * Subtle transient pill banner for preview notices, theme/language changes, and ambient toggles.
 */
class NoticeBannerView(context: Context) : FrameLayout(context) {
    private val textView = TextView(context).apply {
        styleText(sizeSp = 12f, color = Colors.TextPrimary, bold = false, letterSpacingEm = 0.02f)
    }
    private val bgDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(6f)
        setColor(Colors.NoticeBg)
        setStroke(context.dp(1), Colors.NoticeBorder)
    }
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { hide() }

    init {
        background = bgDrawable
        setPadding(context.dp(18), context.dp(9), context.dp(18), context.dp(9))
        addView(textView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        visibility = View.GONE
        alpha = 0f
    }

    fun refreshTheme() {
        bgDrawable.setColor(Colors.NoticeBg)
        bgDrawable.setStroke(context.dp(1), Colors.NoticeBorder)
        invalidate()
    }

    fun show(message: String) {
        refreshTheme()
        handler.removeCallbacks(hideRunnable)
        textView.text = message
        animate().cancel()
        visibility = View.VISIBLE
        translationY = context.dpF(10f)
        animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(180L)
            .start()
        handler.postDelayed(hideRunnable, 2100L)
    }

    private fun hide() {
        animate().cancel()
        animate()
            .alpha(0f)
            .translationY(context.dpF(10f))
            .setDuration(180L)
            .withEndAction { visibility = View.GONE }
            .start()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(hideRunnable)
        super.onDetachedFromWindow()
    }
}
