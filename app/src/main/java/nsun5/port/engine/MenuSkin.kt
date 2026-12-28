package nsun5.port.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View

/** Drawing for the settings menu. All numbers are pixels of the 1344x756 reference design. */
object MenuSkin {
    const val ORANGE = 0xFFF25C05.toInt()

    private var face: Typeface? = null
    fun font(c: Context): Typeface = face ?: runCatching {
        Typeface.createFromAsset(c.assets, "fonts/opensans_cond_bold.ttf")
    }.getOrDefault(Typeface.DEFAULT_BOLD).also { face = it }

    private abstract class Flat : Drawable() {
        protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Row group: solid dark on the left, clear over the artwork, thin outline. */
    fun panel(): Drawable = object : Flat() {
        override fun draw(c: Canvas) {
            val r = RectF(bounds)
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(
                r.left, 0f, r.left + 760f, 0f,
                intArrayOf(0xFF0E0E0E.toInt(), 0xF00E0E0E.toInt(), 0x000E0E0E), floatArrayOf(0f, 0.30f, 0.64f),
                Shader.TileMode.CLAMP,
            )
            c.drawRoundRect(r, 10f, 10f, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f
            p.color = 0x2EFFFFFF
            r.inset(0.5f, 0.5f)
            c.drawRoundRect(r, 10f, 10f, p)
        }
    }

    /** Selected row: orange fading out to the right, amber bar on the left edge. */
    fun selection(): Drawable = object : Flat() {
        override fun draw(c: Canvas) {
            val l = bounds.left.toFloat()
            val t = bounds.top.toFloat()
            val b = bounds.bottom.toFloat()
            p.shader = LinearGradient(
                l, 0f, l + 760f, 0f,
                intArrayOf(0xFFFF5F00.toInt(), 0xF8F85C00.toInt(), 0x8CD05000.toInt(), 0x00A04000),
                floatArrayOf(0f, 0.40f, 0.68f, 1f), Shader.TileMode.CLAMP,
            )
            c.drawRect(l, t, bounds.right.toFloat(), b, p)
            p.shader = null
            p.color = 0xFFFEB10D.toInt()
            c.drawRect(l, t, l + 7f, b, p)
        }
    }

    /** Line icons: music, reload, search, back, left, right, pad, circle, cross. */
    class Icon(c: Context, private val name: String, private val tint: Int = 0xFFD8D4D0.toInt()) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun onDraw(c: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            p.color = tint
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.6f
            fun line(x0: Float, y0: Float, x1: Float, y1: Float) = c.drawLine(cx + x0, cy + y0, cx + x1, cy + y1, p)
            when (name) {
                "music" -> {
                    line(-5f, 7f, -5f, -8f)
                    line(10f, 4f, 10f, -11f)
                    p.strokeWidth = 4.5f
                    line(-5f, -7f, 10f, -10f)
                    p.style = Paint.Style.FILL
                    c.drawOval(cx - 13f, cy + 4f, cx - 4f, cy + 12f, p)
                    c.drawOval(cx + 2f, cy + 1f, cx + 11f, cy + 9f, p)
                }
                "reload" -> {
                    c.drawArc(cx - 10f, cy - 10f, cx + 10f, cy + 10f, -145f, 310f, false, p)
                    line(-10f, -10f, -9f, -4f)
                    line(-9f, -4f, -3f, -5f)
                }
                "search" -> {
                    c.drawCircle(cx - 2f, cy - 2f, 9f, p)
                    line(5f, 5f, 11f, 11f)
                }
                "back" -> {
                    line(-11f, -4f, -3f, -11f)
                    line(-11f, -4f, -3f, 3f)
                    val path = Path()
                    path.moveTo(cx - 10f, cy - 4f)
                    path.lineTo(cx + 1f, cy - 4f)
                    path.cubicTo(cx + 8f, cy - 4f, cx + 11f, cy + 2f, cx + 11f, cy + 10f)
                    c.drawPath(path, p)
                }
                "left" -> {
                    p.strokeWidth = 3.4f
                    line(3f, -7f, -4f, 0f)
                    line(-4f, 0f, 3f, 7f)
                }
                "right" -> {
                    p.strokeWidth = 3.4f
                    line(-3f, -7f, 4f, 0f)
                    line(4f, 0f, -3f, 7f)
                }
                "pad" -> {
                    p.style = Paint.Style.FILL
                    fun key(l: Float, t: Float, r: Float, b: Float, color: Int) {
                        p.color = color
                        c.drawRoundRect(cx + l, cy + t, cx + r, cy + b, 2.5f, 2.5f, p)
                    }
                    key(-4.5f, -13f, 4.5f, -2f, Color.WHITE)
                    key(-4.5f, 2f, 4.5f, 13f, 0xFF4A4A50.toInt())
                    key(-13f, -4.5f, -2f, 4.5f, 0xFF4A4A50.toInt())
                    key(2f, -4.5f, 13f, 4.5f, 0xFF4A4A50.toInt())
                }
                "circle", "cross" -> {
                    p.style = Paint.Style.FILL
                    p.color = 0xFF16161C.toInt()
                    c.drawCircle(cx, cy, 13f, p)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 1.4f
                    p.color = 0xFF8A8A92.toInt()
                    c.drawCircle(cx, cy, 13f, p)
                    p.strokeWidth = 2.6f
                    if (name == "circle") {
                        p.color = 0xFFFF5C66.toInt()
                        c.drawCircle(cx, cy, 6.5f, p)
                    } else {
                        p.color = 0xFF6FB4FF.toInt()
                        line(-6f, -6f, 6f, 6f)
                        line(6f, -6f, -6f, 6f)
                    }
                }
            }
        }
    }
}
