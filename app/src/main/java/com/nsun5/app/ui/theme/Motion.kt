package com.nsun5.app.ui.theme

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator

/**
 * Fluid iOS-inspired 120fps motion system with GPU-accelerated spring curves,
 * tactile press feedback, and directional slide transitions.
 */
object Motion {
    /** Apple-style fluid deceleration: snappy launch, silky glide landing. */
    val FluidEaseOut = PathInterpolator(0.18f, 1.0f, 0.30f, 1.0f)

    /** Smooth gentle curve for exits and subtle shifts. */
    val FluidEaseInOut = PathInterpolator(0.42f, 0.0f, 0.18f, 1.0f)

    /** Controlled spring overshoot for pills, banners, buttons, and Dynamic Island. */
    val SoftSpring = OvershootInterpolator(0.9f)

    const val DURATION_SCREEN_IN = 280L
    const val DURATION_SCREEN_OUT = 190L
    const val DURATION_TAB_SLIDE = 230L
    const val DURATION_PRESS_DOWN = 70L
    const val DURATION_PRESS_UP = 240L
    const val DURATION_FOCUS = 200L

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
        view.scaleX = 0.91f
        view.scaleY = 0.91f
        view.alpha = 0.72f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(210L)
            .setInterpolator(SoftSpring)
            .withLayer()
            .start()
    }

    /**
     * Smooth directional horizontal slide + fade when switching tabs.
     * direction > 0 slides in from right; direction < 0 slides in from left.
     */
    fun slideInHorizontal(view: View, direction: Int, distanceDp: Float = 22f) {
        val dist = view.context.dpF(distanceDp) * (if (direction >= 0) 1f else -1f)
        view.animate().cancel()
        view.alpha = 0f
        view.translationX = dist
        view.scaleX = 0.985f
        view.scaleY = 0.985f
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
