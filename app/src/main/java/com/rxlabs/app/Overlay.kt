package com.rxlabs.app

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min

internal class GlassBar(c: Context, private val color: Int) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x26FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()
    private var value = 0f
    private var shown = 0f
    private var indeterminate = true
    private var phase = 0f
    private val loop = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1300
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            shown += (value - shown) * 0.18f
            invalidate()
        }
    }

    fun set(fraction: Float) {
        indeterminate = fraction < 0f
        value = fraction.coerceIn(0f, 1f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        loop.start()
    }

    override fun onDetachedFromWindow() {
        loop.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (8f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rf.set(0f, 0f, w, h)
        c.drawRoundRect(rf, h / 2f, h / 2f, track)
        val len = if (indeterminate) w * 0.36f else max(h, w * shown)
        val x = if (indeterminate) (w + len) * phase - len else 0f
        rf.set(max(0f, x), 0f, min(w, x + len), h)
        if (rf.width() <= 0f) return
        fill.shader = LinearGradient(rf.left, 0f, rf.right, 0f, color, 0xFFFFFFFF.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(rf, h / 2f, h / 2f, fill)
    }
}

internal class Overlay(private val act: MainActivity, title: String, onCancel: (() -> Unit)? = null) {
    private val dlg = Dialog(act, android.R.style.Theme_Translucent_NoTitleBar)
    private val card = act.box(LinearLayout.VERTICAL)
    private val tvMsg = act.text("", 13, MainActivity.DIM)
    private val tvSize = act.text("", 12, MainActivity.DIM)
    private val bar = GlassBar(act, act.tint())
    private val all = FrameLayout(act)

    init {
        all.setBackgroundColor(Lq.DIM)
        card.background = act.liquid(26, 0, Lq.T_ROW)
        card.setPadding(act.dp(22), act.dp(22), act.dp(22), act.dp(20))
        val tt = act.text(title, 17, MainActivity.TEXT)
        tt.typeface = act.font(2)
        card.addView(tt)
        tvMsg.setPadding(0, act.dp(6), 0, act.dp(14))
        card.addView(tvMsg)
        card.addView(bar, LinearLayout.LayoutParams(-1, -2))
        val foot = act.box(LinearLayout.HORIZONTAL)
        foot.setPadding(0, act.dp(10), 0, 0)
        foot.gravity = Gravity.CENTER_VERTICAL
        foot.addView(tvSize, LinearLayout.LayoutParams(0, -2, 1f))
        if (onCancel != null) {
            val x = act.text(act.t("Batal", "Cancel"), 13, MainActivity.RED)
            x.typeface = act.font(2)
            x.setPadding(act.dp(10), act.dp(6), 0, act.dp(6))
            x.setOnClickListener { Sfx.back(); onCancel() }
            foot.addView(x)
        }
        card.addView(foot)
        val w = min(act.resources.displayMetrics.widthPixels - act.dp(48), act.dp(340))
        all.addView(card, FrameLayout.LayoutParams(w, -2, Gravity.CENTER))
        dlg.setCancelable(false)
        dlg.setContentView(all)
    }

    fun show() {
        dlg.show()
        dlg.window?.setLayout(-1, -1)
        act.blurBehind(dlg.window!!)
        Fx.dialogIn(all, card)
    }

    fun update(msg: String, fraction: Float, size: String? = null) {
        act.runOnUiThread {
            tvMsg.text = msg
            bar.set(fraction)
            tvSize.text = if (fraction >= 0f) "${(fraction * 100).toInt()}%" + (if (size != null) "  ·  $size" else "") else (size ?: "")
        }
    }

    fun close() {
        act.runOnUiThread { if (dlg.isShowing) dlg.dismiss() }
    }

    private fun min(a: Int, b: Int): Int = if (a < b) a else b
}
