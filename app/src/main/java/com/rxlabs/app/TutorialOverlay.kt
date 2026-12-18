package com.rxlabs.app

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tutorial spotlight interaktif step-by-step:
 * - Seluruh layar selain target diredupkan abu-abu gelap.
 * - Target yang sedang diajarkan menyala terang (cutout) dengan cincin berdenyut halus.
 * - Kartu panduan memiliki panah penunjuk yang tepat mengarah ke tombol target.
 * - Pengguna bisa mengetuk tombol yang disorot langsung ATAU menekan tombol Lanjut.
 */
internal object TutorialOverlay {

    data class Step(
        val target: View,
        val title: String,
        val body: String
    )

    @JvmStatic
    fun show(
        act: Activity?, host: FrameLayout?, target: View?,
        titleTxt: String, bodyTxt: String, skipTxt: String, nextTxt: String,
        fSemi: Typeface?, fBold: Typeface?, onFinish: Runnable?
    ) {
        if (act == null || host == null || target == null) return
        showSteps(
            act, host,
            listOf(Step(target, titleTxt, bodyTxt)),
            skipTxt, nextTxt, fSemi, fBold, onFinish = onFinish
        )
    }

    @JvmStatic
    fun showSteps(
        act: Activity?,
        host: FrameLayout?,
        steps: List<Step>,
        skipTxt: String,
        doneTxt: String,
        fSemi: Typeface?,
        fBold: Typeface?,
        nextTxt: String = "Next",
        stepFmt: String = "STEP %d OF %d",
        onFinish: Runnable?
    ) {
        if (act == null || host == null || steps.isEmpty()) {
            onFinish?.run()
            return
        }
        val dens = act.resources.displayMetrics.density
        val dp = dens.roundToInt()
        var index = 0

        val layer = FrameLayout(act).apply {
            isClickable = true
            isFocusable = true
        }
        val spot = SpotlightView(act, host, dens)
        layer.addView(spot, FrameLayout.LayoutParams(-1, -1))



        // Panah segitiga kecil yang mengarah langsung ke tombol yang disorot
        val arrowView = ArrowView(act, dens)
        layer.addView(arrowView, FrameLayout.LayoutParams(dp * 18, dp * 10, Gravity.TOP or Gravity.START))

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp * 18, dp * 15, dp * 18, dp * 15)
            background = Lq.glass((dp * 22).toFloat(), dens, 0, Lq.T_SHEET)
        }

        val stepBadge = TextView(act).apply {
            textSize = 10.5f
            setTextColor(0xFFA0AEC6.toInt())
            typeface = fBold
            letterSpacing = 0.08f
        }
        card.addView(stepBadge)

        val titleView = TextView(act).apply {
            textSize = 15.5f
            setTextColor(0xFFFFFFFF.toInt())
            typeface = fBold
            setPadding(0, dp * 3, 0, 0)
        }
        card.addView(titleView)

        val bodyView = TextView(act).apply {
            textSize = 12.5f
            setTextColor(0xFFC2CADC.toInt())
            typeface = fSemi
            setLineSpacing(dens * 2.5f, 1f)
            setPadding(0, dp * 5, 0, dp * 12)
        }
        card.addView(bodyView)

        val bottomRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dotsRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotViews = ArrayList<View>()
        for (i in steps.indices) {
            val dv = View(act)
            dotsRow.addView(dv, LinearLayout.LayoutParams(dp * 6, dp * 6).apply { marginEnd = dp * 5 })
            dotViews.add(dv)
        }
        bottomRow.addView(dotsRow, LinearLayout.LayoutParams(0, -2, 1f))

        val ok = TextView(act).apply {
            textSize = 12f
            setTextColor(0xFF0A0C12.toInt())
            typeface = fBold
            gravity = Gravity.CENTER
            setPadding(dp * 18, dp * 8, dp * 18, dp * 8)
            background = Lq.primary((dp * 999).toFloat())
        }
        bottomRow.addView(ok, LinearLayout.LayoutParams(-2, -2))
        card.addView(bottomRow)

        val maxW = min(act.resources.displayMetrics.widthPixels - dp * 32, dp * 300)
        layer.addView(card, FrameLayout.LayoutParams(maxW, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp * 140
        })

        fun positionCardAndArrow(r: RectF, animate: Boolean) {
            if (r.isEmpty) return
            val hostH = host.height
            val hostW = host.width
            val below = r.centerY() <= hostH * 0.52f
            val cardTop = if (below) {
                min(hostH - dp * 188, (r.bottom + dp * 18).roundToInt())
            } else {
                max(dp * 76, (r.top - dp * 172).roundToInt())
            }
            val nlp = card.layoutParams as FrameLayout.LayoutParams
            nlp.topMargin = cardTop
            card.layoutParams = nlp

            val desiredTx = (r.centerX() - hostW * 0.5f) * 0.55f
            val maxTx = max(0f, (hostW - maxW) * 0.5f - dp * 12)
            val clampedTx = desiredTx.coerceIn(-maxTx, maxTx)

            if (animate) {
                card.animate().translationX(clampedTx).setDuration(280)
                    .setInterpolator(Fx.IOS_SPRING).withLayer().start()
            } else {
                card.translationX = clampedTx
            }

            // Letakkan panah segitiga tepat menghadap tengah target
            val alp = arrowView.layoutParams as FrameLayout.LayoutParams
            alp.leftMargin = (r.centerX() - dp * 9).roundToInt().coerceIn(dp * 16, hostW - dp * 34)
            alp.topMargin = if (below) cardTop - dp * 9 else cardTop + card.height - dp * 1
            arrowView.layoutParams = alp
            arrowView.pointUp = below
            arrowView.invalidate()
        }

        val dismiss = Runnable {
            spot.stopPulse()
            Sfx.back()
            layer.animate().alpha(0f).setDuration(200).withEndAction {
                (layer.parent as? ViewGroup)?.removeView(layer)
                onFinish?.run()
            }.start()
        }

        lateinit var advance: () -> Unit

        fun applyStep(idx: Int, animate: Boolean) {
            val st = steps[idx]
            stepBadge.text = String.format(java.util.Locale.ROOT, stepFmt, idx + 1, steps.size)
            titleView.text = st.title
            bodyView.text = st.body
            ok.text = if (idx < steps.size - 1) nextTxt else doneTxt

            for (i in dotViews.indices) {
                val active = i == idx
                val lp = dotViews[i].layoutParams as LinearLayout.LayoutParams
                lp.width = if (active) dp * 18 else dp * 6
                dotViews[i].layoutParams = lp
                dotViews[i].background = GradientDrawable().apply {
                    cornerRadius = (dp * 999).toFloat()
                    setColor(if (active) 0xFFFFFFFF.toInt() else 0x44FFFFFF)
                }
            }

            st.target.post {
                val rect = spot.focusTarget(st.target, animate)
                positionCardAndArrow(rect, animate)
                card.post { positionCardAndArrow(rect, false) }
                if (animate) {
                    card.alpha = 0.68f
                    card.scaleX = 0.96f
                    card.scaleY = 0.96f
                    card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(260).setInterpolator(Fx.IOS_SPRING).withLayer().start()
                }
            }
        }

        advance = {
            Sfx.click()
            if (index < steps.size - 1) {
                index++
                applyStep(index, true)
            } else {
                dismiss.run()
            }
        }

        // Ketuk langsung di area tombol yang menyala juga memajukan tutorial
        spot.onHoleTap = { advance() }
        ok.setOnClickListener { advance() }
        Fx.press(ok, 0.95f)

        layer.alpha = 0f
        host.addView(layer, FrameLayout.LayoutParams(-1, -1))
        applyStep(0, false)
        layer.animate().alpha(1f).setDuration(260).setInterpolator(Fx.IOS_SPRING).start()
        Fx.pop(card, 90)
    }

    private class ArrowView(ctx: Context, private val dens: Float) : View(ctx) {
        var pointUp = true
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE612151E.toInt()
            style = Paint.Style.FILL
        }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x40FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = max(1f, dens)
        }
        private val path = Path()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            path.reset()
            if (pointUp) {
                path.moveTo(0f, h)
                path.lineTo(w * 0.5f, 0f)
                path.lineTo(w, h)
            } else {
                path.moveTo(0f, 0f)
                path.lineTo(w * 0.5f, h)
                path.lineTo(w, 0f)
            }
            path.close()
            c.drawPath(path, p)
            c.drawPath(path, stroke)
        }
    }

    private class SpotlightView(
        ctx: Context,
        private val host: View,
        private val dens: Float
    ) : View(ctx) {
        private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBA0E1117.toInt() }
        private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.6f, dens * 1.6f)
            color = 0xEEFFFFFF.toInt()
        }
        private val pulseRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.4f, dens * 1.4f)
            color = 0x66FFFFFF
        }
        val hole = RectF()
        private val pulseRect = RectF()
        private var anim: ValueAnimator? = null
        private var pulsePhase = 0f
        private var pulsing = true
        var onHoleTap: (() -> Unit)? = null

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        fun stopPulse() {
            pulsing = false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP && !hole.isEmpty && hole.contains(event.x, event.y)) {
                onHoleTap?.invoke()
                return true
            }
            return true
        }

        fun focusTarget(target: View, animate: Boolean): RectF {
            val tl = IntArray(2)
            val hl = IntArray(2)
            target.getLocationInWindow(tl)
            host.getLocationInWindow(hl)
            val pad = dens * 7f
            val l = tl[0] - hl[0] - pad
            val t = tl[1] - hl[1] - pad
            val dst = RectF(l, t, l + target.width + pad * 2f, t + target.height + pad * 2f)

            anim?.cancel()
            if (!animate || hole.isEmpty) {
                hole.set(dst)
                invalidate()
            } else {
                val src = RectF(hole)
                anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 320L
                    interpolator = Fx.IOS_SPRING
                    addUpdateListener { va ->
                        val f = va.animatedValue as Float
                        hole.set(
                            src.left + (dst.left - src.left) * f,
                            src.top + (dst.top - src.top) * f,
                            src.right + (dst.right - src.right) * f,
                            src.bottom + (dst.bottom - src.bottom) * f
                        )
                        invalidate()
                    }
                    start()
                }
            }
            return dst
        }

        override fun onDraw(c: Canvas) {
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
            if (hole.isEmpty) return
            val rad = dens * 20f
            c.drawRoundRect(hole, rad, rad, clear)
            c.drawRoundRect(hole, rad, rad, ring)

            // Cincin denyut lembut di sekeliling tombol yang menyala
            val t = (System.nanoTime() / 1_000_000_000.0)
            pulsePhase = ((sin(t * 3.2) + 1.0) * 0.5).toFloat()
            val expand = dens * (3f + pulsePhase * 8f)
            pulseRect.set(hole.left - expand, hole.top - expand, hole.right + expand, hole.bottom + expand)
            pulseRing.alpha = ((1f - pulsePhase) * 145).toInt().coerceIn(0, 255)
            c.drawRoundRect(pulseRect, rad + expand * 0.5f, rad + expand * 0.5f, pulseRing)

            if (pulsing) postInvalidateOnAnimation()
        }
    }
}
