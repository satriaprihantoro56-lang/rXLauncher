package nsun5.port

import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** Drag the row left or right past a quarter of its width to delete it. [icon] and [gap] are in the row's own pixels. */
fun swipeToDelete(r: View, onSwipe: () -> Unit, icon: Int = 40, gap: Int = 36, height: Int = ViewGroup.LayoutParams.MATCH_PARENT): View {
    val context = r.context
    val trash = android.widget.ImageView(context).apply {
        setImageDrawable(Ic("trash"))
        setColorFilter(Color.WHITE)
    }
    val under = FrameLayout(context).apply {
        setBackgroundColor(0xCCC0392B.toInt())
        alpha = 0f
        addView(trash, FrameLayout.LayoutParams(icon, icon))
    }
    val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    var downX = 0f
    var downY = 0f
    var dragging = false
    r.setOnTouchListener { v, ev ->
        // The menu stage is scaled: finger pixels are not row units.
        var scale = 1f
        var p: View? = v
        while (p != null) {
            scale *= p.scaleX
            p = p.parent as? View
        }
        val dx = ev.rawX - downX
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
                false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(ev.rawY - downY)) {
                    dragging = true
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    // Drop the pending tap, or letting go would also click the row.
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    v.onTouchEvent(cancel)
                    cancel.recycle()
                }
                if (dragging) {
                    v.translationX = dx / scale
                    under.alpha = (kotlin.math.abs(v.translationX) / (v.width / 4f)).coerceAtMost(1f)
                    trash.layoutParams = FrameLayout.LayoutParams(icon, icon, Gravity.CENTER_VERTICAL or if (dx > 0) Gravity.LEFT else Gravity.RIGHT)
                        .apply { setMargins(gap, 0, gap, 0) }
                }
                dragging
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = dragging
                dragging = false
                if (was) {
                    val far = ev.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(v.translationX) >= v.width / 4f
                    v.animate().translationX(0f).setDuration(180).start()
                    under.animate().alpha(0f).setDuration(180).start()
                    if (far) {
                        Sfx.click()
                        onSwipe()
                    }
                }
                was
            }
            else -> false
        }
    }
    return FrameLayout(context).apply {
        addView(under, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(r, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
    }
}
