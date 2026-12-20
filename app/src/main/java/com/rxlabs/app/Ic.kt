package com.rxlabs.app

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Ikon garis digambar sendiri. */
internal class Ic(private val k: String) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        c.drawLine(x1, y1, x2, y2, p)
    }

    override fun draw(c: Canvas) {
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        c.scale(bounds.width() / 24f, bounds.height() / 24f)
        when (k) {
            "grid" -> {
                p.style = Paint.Style.FILL
                var x = 6
                while (x < 20) {
                    var y = 6
                    while (y < 20) {
                        c.drawCircle(x.toFloat(), y.toFloat(), 2f, p)
                        y += 6
                    }
                    x += 6
                }
                p.style = Paint.Style.STROKE
            }
            "chev" -> { line(c, 9f, 6f, 15f, 12f); line(c, 15f, 12f, 9f, 18f) }
            "chip" -> {
                c.drawRoundRect(RectF(6f, 6f, 18f, 18f), 2.5f, 2.5f, p)
                c.drawRoundRect(RectF(9.5f, 9.5f, 14.5f, 14.5f), 1f, 1f, p)
                for (v in floatArrayOf(9f, 12f, 15f)) {
                    line(c, v, 2.5f, v, 6f); line(c, v, 18f, v, 21.5f)
                    line(c, 2.5f, v, 6f, v); line(c, 18f, v, 21.5f, v)
                }
            }
            "wifi" -> {
                for (r in floatArrayOf(4f, 7.5f, 11f)) {
                    c.drawArc(RectF(12f - r, 19f - r, 12f + r, 19f + r), 225f, 90f, false, p)
                }
                p.style = Paint.Style.FILL
                c.drawCircle(12f, 19f, 1.4f, p)
                p.style = Paint.Style.STROKE
            }
            "volume" -> {
                val q = Path()
                q.moveTo(4f, 9.5f); q.lineTo(8f, 9.5f); q.lineTo(13f, 5f); q.lineTo(13f, 19f); q.lineTo(8f, 14.5f); q.lineTo(4f, 14.5f); q.close()
                c.drawPath(q, p)
                c.drawArc(RectF(8f, 7f, 18f, 17f), -45f, 90f, false, p)
                c.drawArc(RectF(4f, 3f, 22f, 21f), -45f, 90f, false, p)
            }
            "target" -> {
                c.drawCircle(12f, 12f, 7.5f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(12f, 12f, 1.8f, p)
                p.style = Paint.Style.STROKE
                line(c, 12f, 2f, 12f, 6f); line(c, 12f, 18f, 12f, 22f)
                line(c, 2f, 12f, 6f, 12f); line(c, 18f, 12f, 22f, 12f)
            }
            "refresh" -> {
                c.drawArc(RectF(5f, 5f, 19f, 19f), 30f, 300f, false, p)
                line(c, 18f, 8.5f, 18f, 4.5f); line(c, 18f, 8.5f, 13.5f, 8.5f)
            }
            "back" -> { line(c, 15f, 5f, 8f, 12f); line(c, 8f, 12f, 15f, 19f) }
            "search" -> { c.drawCircle(10f, 10f, 6.5f, p); line(c, 15f, 15f, 21f, 21f) }
            "plus" -> { line(c, 12f, 4f, 12f, 20f); line(c, 4f, 12f, 20f, 12f) }
            "music" -> {
                c.drawCircle(7f, 18f, 3f, p); c.drawCircle(17f, 16f, 3f, p)
                line(c, 10f, 18f, 10f, 5f); line(c, 20f, 16f, 20f, 3f); line(c, 10f, 5f, 20f, 3f)
            }
            "more" -> { var x = 5; while (x < 20) { c.drawCircle(x.toFloat(), 12f, 1.2f, p); x += 7 } }
            "person" -> { c.drawCircle(12f, 8f, 4f, p); c.drawArc(4f, 14f, 20f, 28f, 180f, 180f, false, p) }
            "phone" -> { c.drawRoundRect(6f, 2f, 18f, 22f, 3f, 3f, p); line(c, 11f, 18f, 13f, 18f) }
            "play" -> { line(c, 7f, 4f, 19f, 12f); line(c, 19f, 12f, 7f, 20f); line(c, 7f, 20f, 7f, 4f) }
            "next" -> { line(c, 5f, 5f, 15f, 12f); line(c, 15f, 12f, 5f, 19f); line(c, 5f, 19f, 5f, 5f); line(c, 19f, 5f, 19f, 19f) }
            "globe" -> { c.drawCircle(12f, 12f, 9f, p); line(c, 3f, 12f, 21f, 12f); c.drawOval(RectF(8f, 3f, 16f, 21f), p) }
            "image" -> {
                c.drawRoundRect(3f, 4f, 21f, 20f, 3f, 3f, p); c.drawCircle(9f, 10f, 1.8f, p)
                val q = Path()
                q.moveTo(3f, 17f); q.lineTo(9f, 12.5f); q.lineTo(14f, 17f); q.lineTo(17f, 14.5f); q.lineTo(21f, 18f)
                c.drawPath(q, p)
            }
            "clock" -> { c.drawCircle(12f, 12f, 9f, p); line(c, 12f, 7f, 12f, 12f); line(c, 12f, 12f, 16f, 14f) }
            "gauge" -> {
                c.drawArc(RectF(3f, 4f, 21f, 22f), 150f, 240f, false, p)
                line(c, 12f, 13f, 16.5f, 8.5f)
                c.drawCircle(12f, 13f, 1.4f, p)
            }
            "battery" -> {
                c.drawRoundRect(7f, 4f, 17f, 21f, 2.5f, 2.5f, p)
                line(c, 10.5f, 2.2f, 13.5f, 2.2f)
                val q = Path()
                q.moveTo(12.6f, 8f); q.lineTo(9.8f, 13f); q.lineTo(12f, 13f); q.lineTo(11.4f, 18f); q.lineTo(14.4f, 12f); q.lineTo(12.2f, 12f); q.close()
                c.drawPath(q, p)
            }
            "hash" -> {
                line(c, 9f, 4f, 7f, 20f); line(c, 17f, 4f, 15f, 20f)
                line(c, 4.5f, 9f, 20f, 9f); line(c, 4f, 15f, 19.5f, 15f)
            }
            "plug" -> {
                line(c, 9f, 3f, 9f, 8f); line(c, 15f, 3f, 15f, 8f)
                c.drawRoundRect(6f, 8f, 18f, 14f, 2f, 2f, p)
                c.drawArc(RectF(8f, 8f, 16f, 20f), 0f, 180f, false, p)
                line(c, 12f, 20f, 12f, 22f)
            }
            "bolt" -> {
                val q = Path()
                q.moveTo(13f, 2f); q.lineTo(5f, 13f); q.lineTo(11f, 13f); q.lineTo(10f, 22f); q.lineTo(19f, 10f); q.lineTo(13f, 10f); q.close()
                c.drawPath(q, p)
            }
            "lock" -> {
                c.drawRoundRect(5f, 11f, 19f, 21f, 3f, 3f, p)
                c.drawArc(RectF(8f, 4f, 16f, 12f), 180f, 180f, false, p)
                line(c, 8f, 8f, 8f, 11f); line(c, 16f, 8f, 16f, 11f)
            }
            "folder" -> {
                val q = Path()
                q.moveTo(3f, 7f); q.lineTo(3f, 19f); q.quadTo(3f, 20f, 4f, 20f); q.lineTo(20f, 20f)
                q.quadTo(21f, 20f, 21f, 19f); q.lineTo(21f, 9f); q.quadTo(21f, 8f, 20f, 8f)
                q.lineTo(11f, 8f); q.lineTo(9f, 5f); q.lineTo(4f, 5f); q.quadTo(3f, 5f, 3f, 6f); q.close()
                c.drawPath(q, p)
            }
            "info" -> { c.drawCircle(12f, 12f, 9f, p); line(c, 12f, 11f, 12f, 17f); line(c, 12f, 7.6f, 12f, 7.7f) }
            "check" -> { line(c, 5f, 12.5f, 10f, 17.5f); line(c, 10f, 17.5f, 19f, 7f) }
            "sliders" -> {
                line(c, 4f, 7f, 20f, 7f); line(c, 4f, 17f, 20f, 17f)
                c.drawCircle(9f, 7f, 2.4f, p); c.drawCircle(15f, 17f, 2.4f, p)
            }
            "trash" -> {
                line(c, 4f, 7f, 20f, 7f); line(c, 9f, 7f, 9f, 4f); line(c, 9f, 4f, 15f, 4f); line(c, 15f, 4f, 15f, 7f)
                c.drawRoundRect(6f, 7f, 18f, 21f, 2f, 2f, p); line(c, 10f, 11f, 10f, 17f); line(c, 14f, 11f, 14f, 17f)
            }
            "star", "starfill" -> {
                val q = Path()
                for (i in 0 until 10) {
                    val ang = -PI / 2.0 + i * PI / 5.0
                    val rad = if (i % 2 == 0) 10f else 4.4f
                    val px = 12f + rad * cos(ang).toFloat()
                    val py = 12.8f + rad * sin(ang).toFloat()
                    if (i == 0) q.moveTo(px, py) else q.lineTo(px, py)
                }
                q.close()
                if (k == "starfill") p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(q, p)
                p.style = Paint.Style.STROKE
            }
            "landscape" -> { c.drawRoundRect(2f, 6f, 22f, 18f, 3f, 3f, p); c.drawCircle(19f, 12f, 0.8f, p) }
            "portrait" -> { c.drawRoundRect(6f, 2f, 18f, 22f, 3f, 3f, p); c.drawCircle(12f, 19f, 0.8f, p) }
            "close" -> { line(c, 6f, 6f, 18f, 18f); line(c, 18f, 6f, 6f, 18f) }
            "prev" -> { line(c, 19f, 5f, 9f, 12f); line(c, 9f, 12f, 19f, 19f); line(c, 19f, 19f, 19f, 5f); line(c, 5f, 5f, 5f, 19f) }
            "pause" -> { line(c, 8f, 5f, 8f, 19f); line(c, 16f, 5f, 16f, 19f) }
            "playfill" -> {
                val q = Path()
                q.moveTo(8.5f, 4.5f); q.lineTo(19.5f, 12f); q.lineTo(8.5f, 19.5f); q.close()
                p.style = Paint.Style.FILL_AND_STROKE; c.drawPath(q, p); p.style = Paint.Style.STROKE
            }
            "shuffle" -> {
                line(c, 3f, 7f, 8f, 7f); line(c, 8f, 7f, 15f, 17f); line(c, 15f, 17f, 20f, 17f)
                line(c, 17f, 14f, 20f, 17f); line(c, 17f, 20f, 20f, 17f)
                line(c, 3f, 17f, 8f, 17f); line(c, 10f, 14f, 11f, 12.5f); line(c, 13f, 10f, 15f, 7f); line(c, 15f, 7f, 20f, 7f)
                line(c, 17f, 4f, 20f, 7f); line(c, 17f, 10f, 20f, 7f)
            }
            "heart", "heartfill" -> {
                val q = Path()
                q.moveTo(12f, 20f)
                q.cubicTo(4f, 14.5f, 3f, 9.5f, 5.5f, 6.5f)
                q.cubicTo(7.5f, 4.2f, 10.6f, 4.8f, 12f, 7.2f)
                q.cubicTo(13.4f, 4.8f, 16.5f, 4.2f, 18.5f, 6.5f)
                q.cubicTo(21f, 9.5f, 20f, 14.5f, 12f, 20f); q.close()
                if (k == "heartfill") p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(q, p); p.style = Paint.Style.STROKE
            }
            "home" -> {
                val q = Path()
                q.moveTo(4f, 10.5f); q.lineTo(12f, 3.5f); q.lineTo(20f, 10.5f)
                q.lineTo(20f, 20f); q.lineTo(14.5f, 20f); q.lineTo(14.5f, 14f)
                q.lineTo(9.5f, 14f); q.lineTo(9.5f, 20f); q.lineTo(4f, 20f); q.close()
                c.drawPath(q, p)
            }
            "lyrics" -> {
                c.drawRoundRect(4f, 4f, 20f, 17f, 3f, 3f, p)
                line(c, 8f, 9f, 16f, 9f); line(c, 8f, 12.5f, 13f, 12.5f)
                line(c, 8f, 17f, 6f, 21f); line(c, 6f, 21f, 11f, 17f)
            }
            "queue" -> { line(c, 4f, 7f, 20f, 7f); line(c, 4f, 12f, 20f, 12f); line(c, 4f, 17f, 14f, 17f) }
            "repeat" -> {
                line(c, 4f, 9f, 19f, 9f); line(c, 16f, 6f, 19f, 9f); line(c, 16f, 12f, 19f, 9f)
                line(c, 20f, 15f, 5f, 15f); line(c, 8f, 12f, 5f, 15f); line(c, 8f, 18f, 5f, 15f)
            }
            "moon" -> {
                val q = Path()
                q.moveTo(19.5f, 14.2f)
                q.cubicTo(18.2f, 14.8f, 16.7f, 15.1f, 15.1f, 15.1f)
                q.cubicTo(10.5f, 15.1f, 6.9f, 11.5f, 6.9f, 6.9f)
                q.cubicTo(6.9f, 5.5f, 7.2f, 4.1f, 7.8f, 2.9f)
                q.cubicTo(4.7f, 4.2f, 2.6f, 7.3f, 2.6f, 10.9f)
                q.cubicTo(2.6f, 15.8f, 6.6f, 19.8f, 11.5f, 19.8f)
                q.cubicTo(15.2f, 19.8f, 18.3f, 17.5f, 19.5f, 14.2f); q.close()
                c.drawPath(q, p)
            }
            "flame" -> {
                val q = Path()
                q.moveTo(12f, 2f)
                q.cubicTo(17f, 7f, 19f, 11f, 19f, 14.5f)
                q.cubicTo(19f, 18.8f, 15.8f, 22f, 12f, 22f)
                q.cubicTo(8.2f, 22f, 5f, 18.8f, 5f, 14.5f)
                q.cubicTo(5f, 11.5f, 7f, 9f, 8.5f, 7.5f)
                q.cubicTo(8.5f, 10f, 10f, 11f, 10.5f, 11f)
                q.cubicTo(9.5f, 7.5f, 10.5f, 4.5f, 12f, 2f); q.close()
                p.style = Paint.Style.FILL_AND_STROKE; c.drawPath(q, p); p.style = Paint.Style.STROKE
            }
        }
        if (k == "gear") {
            c.drawCircle(12f, 12f, 3f, p); c.drawCircle(12f, 12f, 7f, p)
            for (i in 0 until 8) {
                val a = i * PI / 4.0
                line(c, 12f + 7f * cos(a).toFloat(), 12f + 7f * sin(a).toFloat(), 12f + 10f * cos(a).toFloat(), 12f + 10f * sin(a).toFloat())
            }
        } else if (k.length == 1) {
            val f = Paint(Paint.ANTI_ALIAS_FLAG)
            f.color = Color.WHITE; c.drawCircle(12f, 12f, 11f, f)
            f.color = 0xFF15161C.toInt(); f.textSize = 15f; f.textAlign = Paint.Align.CENTER; f.isFakeBoldText = true
            c.drawText(k, 12f, 17.3f, f)
        }
        c.restore()
    }

    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
