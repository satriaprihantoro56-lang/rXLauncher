package nsun5.port.launcher.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF
import nsun5.port.launcher.ui.theme.styleText

/**
 * Subtle transient pill banner with smooth iOS-style spring pop-in animation.
 */
class NoticeBannerView(context: Context) : FrameLayout(context) {
    private val textView = TextView(context).apply {
        styleText(sizeSp = 12f, color = Colors.TextPrimary, bold = false, letterSpacingEm = 0.02f)
    }
    private val bgDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(10f)
        setColor(Colors.NoticeBg)
        setStroke(context.dp(1), Colors.NoticeBorder)
    }
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { hide() }

    init {
        background = bgDrawable
        elevation = context.dpF(6f)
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
        alpha = 0f
        scaleX = 0.90f
        scaleY = 0.90f
        translationY = context.dpF(14f)
        animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(Motion.SoftSpring)
            .start()
        handler.postDelayed(hideRunnable, 2100L)
    }

    private fun hide() {
        animate().cancel()
        animate()
            .alpha(0f)
            .scaleX(0.94f)
            .scaleY(0.94f)
            .translationY(context.dpF(10f))
            .setDuration(190L)
            .setInterpolator(Motion.FluidEaseInOut)
            .withEndAction { visibility = View.GONE }
            .start()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(hideRunnable)
        super.onDetachedFromWindow()
    }
}
