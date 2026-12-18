package com.rxlabs.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sumber latar untuk sistem Liquid: sampul game yang sudah diburamkan (src) dan ukuran layar.
 * Tidak menggambar apa pun; kartu dan tombol semuanya digambar oleh [Liquid].
 */
internal object LqSrc {
    @JvmField var src: Bitmap? = null
    @JvmField var winW: Int = 0
    @JvmField var winH: Int = 0
    @JvmField var dens: Float = 3f

    @JvmStatic
    fun setSource(d: Drawable?) {
        if (d == null || winW <= 0) {
            src = null
            return
        }
        val sw = 64
        val sh = max(24, sw * winH / winW)
        val bm = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        val dw = if (d.intrinsicWidth > 0) d.intrinsicWidth else 108
        val dh = if (d.intrinsicHeight > 0) d.intrinsicHeight else 108
        val sc = max(sw / dw.toFloat(), sh / dh.toFloat())
        val w = (dw * sc).roundToInt()
        val h = (dh * sc).roundToInt()
        val dd = d.constantState?.newDrawable()?.mutate() ?: d
        val old = dd.copyBounds()
        dd.setBounds((sw - w) / 2, (sh - h) / 2, (sw - w) / 2 + w, (sh - h) / 2 + h)
        dd.draw(c)
        dd.bounds = old
        c.drawColor(0x66000000)
        blur(bm, 3)
        blur(bm, 3)
        src = bm
    }

    @JvmStatic
    fun blur(bm: Bitmap, rad: Int) {
        val w = bm.width
        val h = bm.height
        val px = IntArray(w * h)
        val tmp = IntArray(w * h)
        bm.getPixels(px, 0, w, 0, 0, w, h)
        pass(px, tmp, w, h, rad, true)
        pass(tmp, px, w, h, rad, false)
        bm.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun pass(inArr: IntArray, out: IntArray, w: Int, h: Int, rad: Int, horiz: Boolean) {
        val n = if (horiz) w else h
        val lines = if (horiz) h else w
        for (l in 0 until lines) {
            for (i in 0 until n) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var cnt = 0
                for (k in -rad..rad) {
                    val j = min(n - 1, max(0, i + k))
                    val p = if (horiz) inArr[l * w + j] else inArr[j * w + l]
                    a += p ushr 24
                    rr += (p shr 16) and 255
                    g += (p shr 8) and 255
                    b += p and 255
                    cnt++
                }
                val v = ((a / cnt) shl 24) or ((rr / cnt) shl 16) or ((g / cnt) shl 8) or (b / cnt)
                if (horiz) out[l * w + i] = v else out[i * w + l] = v
            }
        }
    }
}
