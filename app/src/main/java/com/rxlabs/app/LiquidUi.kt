package com.rxlabs.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.animation.PropertyValuesHolder
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Latar liquid glass untuk layar penuh (Pengaturan, Konfigurasi game, Lanjutan, Musik).
 * Sampul game yang sudah diburamkan (LqSrc.src) + scrim gelap + dua cahaya aurora yang
 * hanya bergeser (translasi), jadi ringan di 120Hz. Animasi berhenti saat view dilepas.
 */
internal class LiquidBackdrop(c: Context, accent: Int, art: Bitmap? = LqSrc.src) : FrameLayout(c) {
    private val anims = ArrayList<ObjectAnimator>()

    init {
        val d = c.resources.displayMetrics.density
        setBackgroundColor(0xFF07090E.toInt())
        isClickable = false
        if (art != null) {
            val iv = ImageView(c)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageBitmap(art)
            val cm = ColorMatrix()
            cm.setSaturation(1.4f)
            iv.colorFilter = ColorMatrixColorFilter(cm)
            iv.alpha = 0.9f
            iv.scaleX = 1.12f
            iv.scaleY = 1.12f
            addView(iv, LayoutParams(-1, -1))
        }
        val scrim = View(c)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xB8050710.toInt(), 0x9007090E.toInt(), 0xD8050710.toInt())
        )
        addView(scrim, LayoutParams(-1, -1))
        blob(accent, 0x46, (380f * d).toInt(), Gravity.TOP or Gravity.START, 46f * d, 34f * d, 15000L)
        blob(0xFF5B6BFF.toInt(), 0x3C, (430f * d).toInt(), Gravity.BOTTOM or Gravity.END, -52f * d, -30f * d, 19000L)
    }

    private fun blob(color: Int, alpha: Int, size: Int, g: Int, dx: Float, dy: Float, ms: Long) {
        val v = View(context)
        val col = (color and 0xFFFFFF) or (alpha shl 24)
        v.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = size / 2f
            colors = intArrayOf(col, col and 0x00FFFFFF)
        }
        addView(v, LayoutParams(size, size, g))
        val a = ObjectAnimator.ofPropertyValuesHolder(
            v,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, dx),
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, dy)
        )
        a.duration = ms
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        anims.add(a)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        for (a in anims) if (!a.isStarted) a.start()
    }

    override fun onDetachedFromWindow() {
        for (a in anims) a.cancel()
        super.onDetachedFromWindow()
    }
}

/**
 * Token tunggal sistem Liquid. Semua layar (Utama, Setelan, Dialog, Onboarding, Musik, Browser,
 * Dynamic Island, Game Hub) mengambil tint, tombol utama, pemisah, dan sorotan dari sini,
 * jadi tampilannya sama di mana pun. Hanya tema Original yang sengaja datar.
 */
internal object Lq {
    /** Baris, pil, grup, dan chip di atas latar. */
    const val T_ROW = 0x30080B12
    /** Kartu dan panel. */
    const val T_CARD = 0x5E080B12
    /** Sheet, dialog, dan kartu yang menimpa konten (lebih pekat agar teks terbaca). */
    const val T_SHEET = 0xC20A0D14.toInt()
    /** Item terpilih dan item yang sedang fokus. */
    const val T_ON = 0x34FFFFFF
    const val T_FOCUS = 0x44FFFFFF
    /** Garis pemisah dan sorotan fokus baris. */
    const val DIV = 0x1AFFFFFF
    const val HILITE = 0x2EFFFFFF
    /** Peredup di belakang dialog/sheet modal. */
    const val DIM = 0x99060810.toInt()

    /** Penutup panel samping/bilah yang tidak punya bingkai sendiri. */
    const val SCRIM = 0x80060810.toInt()

    /** Tint bawaan per jenis kaca: 0 = kartu, 1 = aktif/terpilih, 2 = chip/kolom halus. */
    fun defTint(kind: Int): Int = when (kind) {
        0 -> T_CARD
        2 -> T_ROW
        else -> 0
    }

    /** Satu-satunya pintu untuk membuat permukaan kaca. */
    fun glass(radPx: Float, d: Float, kind: Int = 0, tint: Int = 0): Liquid =
        Liquid(radPx, d, kind, if (tint != 0) tint else defTint(kind))

    /** Tombol utama: putih solid (kontras tertinggi), sama di semua layar. */
    fun primary(radPx: Float): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFFFFFFF.toInt(), 0xFFE2E6EF.toInt())).apply {
            cornerRadius = radPx
        }

    /** Sorotan fokus untuk baris yang tidak punya latar sendiri. */
    fun hilite(radPx: Float): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radPx
            setColor(HILITE)
        }
}
