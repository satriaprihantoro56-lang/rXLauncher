package com.rxlabs.app

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Kapsul menu dengan gestur "tahan lalu geser": tekan lama (atau geser) pada kapsul,
 * thumb kaca ikut jari, lepas di atas menu lain untuk langsung membukanya.
 * Ketukan biasa tetap diteruskan ke tombol di dalamnya.
 */
internal open class DragPill(c: Context) : FrameLayout(c) {
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private var downX = 0f
    private var dragging = false
    private val longPress = Runnable {
        if (!dragging) beginDrag(downX)
    }

    init {
        isClickable = true
    }

    protected open fun dragStart(x: Float) {}
    protected open fun dragMove(x: Float) {}
    protected open fun dragEnd(x: Float, cancel: Boolean) {}

    private fun beginDrag(x: Float) {
        dragging = true
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        dragStart(x)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                dragging = false
                removeCallbacks(longPress)
                postDelayed(longPress, 240L)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop * 1.6f) {
                    removeCallbacks(longPress)
                    beginDrag(e.x)
                }
                if (dragging) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (dragging) return true
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> dragMove(e.x)
            MotionEvent.ACTION_UP -> {
                dragging = false
                dragEnd(e.x, false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                dragEnd(e.x, true)
            }
        }
        return true
    }

    /** Posisi kiri tab relatif ke kapsul. */
    protected fun leftOf(t: View): Int = t.left + ((t.parent as? View)?.takeIf { it !== this }?.left ?: 0)
}
