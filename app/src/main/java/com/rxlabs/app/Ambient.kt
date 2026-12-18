package com.rxlabs.app

import android.content.Context
import android.graphics.*
import android.view.View
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Efek latar atmosferik natural 120fps:
 * - 3 lapisan kedalaman salju halus natural (bukan titik besar kasar)
 * - 3 garis lengkung mengalir halus (smooth silky wave ribbons) dengan gradasi lembut
 * - Tanpa alokasi objek di dalam onDraw() agar tetap ringan & stabil 120fps
 */
internal class Ambient(c: Context) : View(c) {
    private val d: Float = c.resources.displayMetrics.density
    private val count = 48
    // [0]=xBase, [1]=yStart, [2]=radiusDp, [3]=fallSpeed, [4]=phase, [5]=swayAmpDp, [6]=swayFreq, [7]=baseAlpha, [8]=layer
    private val flakes = Array(count) { FloatArray(9) }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint3 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        isClickable = false
        isFocusable = false
        val r = Random(1337)
        for (i in 0 until count) {
            val layer = when {
                i < 22 -> 0 // jauh: sangat halus & lambat
                i < 38 -> 1 // sedang: lembut natural
                else -> 2   // dekat: sedikit lebih terang & mengambang pelan
            }
            val p = flakes[i]
            p[0] = r.nextFloat()
            p[1] = r.nextFloat()
            p[2] = when (layer) {
                0 -> 0.55f + r.nextFloat() * 0.35f
                1 -> 0.90f + r.nextFloat() * 0.50f
                else -> 1.35f + r.nextFloat() * 0.65f
            }
            p[3] = when (layer) {
                0 -> 0.011f + r.nextFloat() * 0.008f
                1 -> 0.020f + r.nextFloat() * 0.012f
                else -> 0.032f + r.nextFloat() * 0.016f
            }
            p[4] = r.nextFloat() * 6.28318f
            p[5] = when (layer) {
                0 -> 10f + r.nextFloat() * 10f
                1 -> 18f + r.nextFloat() * 16f
                else -> 26f + r.nextFloat() * 20f
            }
            p[6] = 0.28f + r.nextFloat() * 0.36f
            p[7] = when (layer) {
                0 -> 0.18f + r.nextFloat() * 0.14f
                1 -> 0.30f + r.nextFloat() * 0.18f
                else -> 0.44f + r.nextFloat() * 0.22f
            }
            p[8] = layer.toFloat()
        }
        halo.color = 0xFFEAF2FF.toInt()
        core.color = 0xFFFFFFFF.toInt()

        for (wp in arrayOf(wavePaint1, wavePaint2, wavePaint3)) {
            wp.style = Paint.Style.STROKE
            wp.strokeCap = Paint.Cap.ROUND
        }
        wavePaint1.strokeWidth = 1.25f * d
        wavePaint2.strokeWidth = 1.0f * d
        wavePaint3.strokeWidth = 0.85f * d
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0) return
        wavePaint1.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x00FFFFFF, 0x1AFFFFFF, 0x26D8E8FF, 0x12FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.24f, 0.52f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        wavePaint2.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x00C8DCFF, 0x12FFFFFF, 0x1C9BC2FF, 0x0FFFFFFF, 0x00C8DCFF),
            floatArrayOf(0f, 0.22f, 0.50f, 0.80f, 1f),
            Shader.TileMode.CLAMP
        )
        wavePaint3.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x00FFFFFF, 0x0EFFFFFF, 0x14B8D4FF, 0x0AFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun drawWave(
        c: Canvas,
        baseY: Float,
        amp1: Float,
        amp2: Float,
        phase1: Float,
        phase2: Float,
        paint: Paint
    ) {
        val w = width.toFloat()
        val steps = 12
        val step = w / steps
        path.reset()
        var px = 0f
        var py = 0f
        for (i in 0..steps) {
            val u = i / steps.toFloat()
            val x = i * step
            val y = baseY +
                amp1 * sin(u * 6.28318f * 1.15f + phase1) +
                amp2 * cos(u * 6.28318f * 2.0f + phase2)
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                // kurva kuadrat lewat titik tengah: mulus meski titik sedikit
                path.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
            }
            px = x
            py = y
        }
        path.lineTo(px, py)
        c.drawPath(path, paint)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() / 1_000_000L % 100_000_000L) / 1000.0
        val p1 = (t * 0.16 % (2 * PI)).toFloat()
        val p2 = (t * 0.11 % (2 * PI)).toFloat()

        // Smooth layered curved flow lines
        drawWave(c, h * 0.50f, h * 0.036f, h * 0.014f, p1, -p2 * 0.8f, wavePaint1)
        drawWave(c, h * 0.62f, h * 0.046f, h * 0.018f, -p1 * 0.9f + 1.8f, p2 + 0.9f, wavePaint2)
        drawWave(c, h * 0.74f, h * 0.028f, h * 0.012f, p2 * 1.2f + 3.4f, -p1 + 2.2f, wavePaint3)

        // Delicate natural snow drift
        val pad = 24f * d
        val spanH = h + pad * 2f
        val breeze = (sin(t * 0.12) * 14.0 + cos(t * 0.07) * 8.0).toFloat() * d

        for (p in flakes) {
            val prog = (((p[1] + t * p[3]) % 1.0) + 1.0) % 1.0
            val y = prog.toFloat() * spanH - pad
            val edgeFade = when {
                prog < 0.08 -> (prog / 0.08).toFloat()
                prog > 0.92 -> ((1.0 - prog) / 0.08).toFloat()
                else -> 1f
            }
            val depth = 0.45f + p[8] * 0.35f
            val sway = sin(t * p[6] + p[4]).toFloat() * p[5] * d +
                cos(t * 0.21 + p[4] * 1.4).toFloat() * 5f * d +
                breeze * depth
            val x = ((p[0] * w + sway) % w + w) % w
            val twinkle = 0.78f + 0.22f * sin(t * 0.75 + p[4]).toFloat()
            val alpha = (p[7] * twinkle * edgeFade).coerceIn(0.03f, 0.72f)
            val rad = p[2] * d

            // Soft subtle halo (natural frosted glow, never blobby)
            halo.alpha = (alpha * 34f).toInt()
            c.drawCircle(x, y, rad * 1.95f, halo)
            // Delicate crisp core
            core.alpha = (alpha * 205f).toInt()
            c.drawCircle(x, y, rad, core)
        }
        postInvalidateOnAnimation()
    }
}
