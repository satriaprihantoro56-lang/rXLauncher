package nsun5.port.launcher.ui.theme

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator

/**
 * Fluid iOS-inspired 120fps motion system.
 * Entrance animations defer start via postOnAnimation() so the first frame
 * renders after layout/measure completes with zero dropped frames or instant pops.
 */
object Motion {
    /** Apple-style silky deceleration: crisp launch, long buttery glide landing. */
    val FluidEaseOut = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)

    /** Smooth gentle curve for exits and subtle shifts. */
    val FluidEaseInOut = PathInterpolator(0.40f, 0.0f, 0.20f, 1.0f)

    /** Controlled spring overshoot for pills, Dynamic Island, buttons, and gliding bars. */
    val SoftSpring = OvershootInterpolator(0.85f)

    const val DURATION_SCREEN_IN = 340L
    const val DURATION_SCREEN_OUT = 240L
    const val DURATION_TAB_SLIDE = 280L
    const val DURATION_GLIDE = 300L
    const val DURATION_PRESS_DOWN = 85L
    const val DURATION_PRESS_UP = 280L
    const val DURATION_FOCUS = 260L

    /**
     * Attaches silky GPU-layered tactile scale bounce on touch without blocking clicks.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun attachPressFeedback(view: View, downScale: Float = 0.94f) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(downScale)
                        .scaleY(downScale)
                        .setDuration(DURATION_PRESS_DOWN)
                        .setInterpolator(FluidEaseOut)
                        .withLayer()
                        .start()
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(DURATION_PRESS_UP)
                        .setInterpolator(SoftSpring)
                        .withLayer()
                        .start()
                }
            }
            false
        }
    }

    /**
     * Crisp spring pop animation when switching values, chips, or tabs.
     */
    fun popValue(view: View) {
        view.animate().cancel()
        view.scaleX = 0.90f
        view.scaleY = 0.90f
        view.alpha = 0.70f
        view.postOnAnimation {
            view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(260L)
                .setInterpolator(SoftSpring)
                .withLayer()
                .start()
        }
    }

    /**
     * Smooth directional horizontal slide + fade when switching tabs.
     * Waits one Choreographer frame via postOnAnimation() so layout never eats the animation.
     */
    fun slideInHorizontal(view: View, direction: Int, distanceDp: Float = 28f) {
        val dist = view.context.dpF(distanceDp) * (if (direction >= 0) 1f else -1f)
        view.animate().cancel()
        view.alpha = 0f
        view.translationX = dist
        view.scaleX = 0.985f
        view.scaleY = 0.985f
        view.postOnAnimation {
            view.animate()
                .alpha(1f)
                .translationX(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(DURATION_TAB_SLIDE)
                .setInterpolator(FluidEaseOut)
                .withLayer()
                .start()
        }
    }

    /**
     * Smoothly glides a floating indicator bar (e.g. tab underline) to match target view X and width.
     */
    fun glideIndicatorX(indicator: View, target: View, animate: Boolean) {
        val targetX = target.x
        val targetW = target.width
        if (targetW <= 0) return
        val lp = indicator.layoutParams
        if (!animate) {
            indicator.animate().cancel()
            lp.width = targetW
            indicator.layoutParams = lp
            indicator.translationX = targetX
            indicator.alpha = 1f
            return
        }
        indicator.animate().cancel()
        if (lp.width != targetW) {
            val startW = indicator.width.coerceAtLeast(1)
            val anim = android.animation.ValueAnimator.ofInt(startW, targetW).apply {
                duration = DURATION_GLIDE
                interpolator = FluidEaseOut
                addUpdateListener { va ->
                    val p = indicator.layoutParams
                    p.width = va.animatedValue as Int
                    indicator.layoutParams = p
                }
            }
            anim.start()
        }
        indicator.animate()
            .translationX(targetX)
            .alpha(1f)
            .setDuration(DURATION_GLIDE)
            .setInterpolator(FluidEaseOut)
            .withLayer()
            .start()
    }
}
