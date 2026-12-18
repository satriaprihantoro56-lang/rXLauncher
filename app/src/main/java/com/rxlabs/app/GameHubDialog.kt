package com.rxlabs.app

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * rX-Labs Game Deck (liquid glass):
 * - Latar: sampul game diburamkan + cahaya aurora yang bergerak pelan (hanya translasi, ringan di 120Hz)
 * - Panel kaca cair (Liquid) dengan kilau specular & bingkai gradasi, glow area sentuh di semua tombol
 * - Tab segmented kaca dengan thumb yang melar saat berpindah
 * - Tab: Beranda (statistik langsung + akses cepat), Performa, Pixel Labs (ANGLE, pratinjau before/after), Sistem
 * - Semua pengaturan tetap memakai kunci pref yang sama seperti sebelumnya
 */
internal object GameHubDialog {

    private const val BG_BASE = 0xFF07090E.toInt()
    private const val TEXT_PRIMARY = 0xFFF5F8FF.toInt()
    private const val TEXT_MUTED = 0xFF9AA6BC.toInt()
    private const val ACCENT_BLUE = 0xFF0A84FF.toInt()
    private const val ACCENT_GREEN = 0xFF30D158.toInt()
    private const val ACCENT_INDIGO = 0xFF5E5CE6.toInt()
    private const val HAIR = Lq.DIV

    /** Batang progres mungil dengan animasi pegas. */
    private class MiniBar(c: Context, private val col: Int) : View(c) {
        private val d = c.resources.displayMetrics.density
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val r = android.graphics.RectF()
        private var frac = 0f
        private var anim: ValueAnimator? = null

        fun set(to: Float) {
            val t = to.coerceIn(0f, 1f)
            anim?.cancel()
            anim = ValueAnimator.ofFloat(frac, t).apply {
                duration = 700
                interpolator = Fx.IOS_SPRING
                addUpdateListener {
                    frac = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), (4f * d).roundToInt())
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.color = 0x26FFFFFF
            r.set(0f, 0f, w, h)
            c.drawRoundRect(r, h, h, p)
            if (frac > 0.005f) {
                p.color = col
                r.set(0f, 0f, max(h, w * frac), h)
                c.drawRoundRect(r, h, h, p)
            }
        }
    }

    /** Segmented kaca: thumb melar saat berpindah ala iOS 26. */
    private class Segmented(
        c: Context,
        private val labels: List<String>,
        private val fSemi: Typeface?,
        private val fBold: Typeface?,
        private val onPick: (Int) -> Unit
    ) : DragPill(c) {
        private val d = c.resources.displayMetrics.density
        private val pad = (4f * d).roundToInt()
        private val thumb = View(c)
        private val row = LinearLayout(c)
        private val tvs = ArrayList<TextView>()
        private var segW = 0f
        private var cur = 0
        private var shown = 0f
        private var anim: ValueAnimator? = null

        init {
            background = Lq.glass(99f * d, d, 2)
            clipToOutline = true
            thumb.background = Lq.glass(99f * d, d, 1)
            addView(thumb, LayoutParams(0, (38f * d).roundToInt()).apply {
                leftMargin = pad
                topMargin = pad
            })
            row.orientation = LinearLayout.HORIZONTAL
            addView(row, LayoutParams(-1, -1).apply { setMargins(pad, pad, pad, pad) })
            for ((i, s) in labels.withIndex()) {
                val tv = TextView(c).apply {
                    text = s
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setOnClickListener {
                        if (cur != i) {
                            Sfx.click()
                            select(i, true)
                            onPick(i)
                        }
                    }
                }
                tvs.add(tv)
                row.addView(tv, LinearLayout.LayoutParams(0, (38f * d).roundToInt(), 1f))
            }
            style(0)
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            segW = (w - pad * 2f) / labels.size
            val lp = thumb.layoutParams
            lp.width = segW.roundToInt()
            thumb.layoutParams = lp
            thumb.translationX = segW * shown
        }

        override fun onMeasure(w: Int, h: Int) {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec((46f * d).roundToInt(), MeasureSpec.EXACTLY))
        }

        private fun style(sel: Int) {
            for ((i, tv) in tvs.withIndex()) {
                tv.setTextColor(if (i == sel) TEXT_PRIMARY else TEXT_MUTED)
                tv.typeface = if (i == sel) fBold else fSemi
            }
        }

        private var dragHover = -1

        private fun posAt(x: Float): Float {
            if (segW <= 0f) return cur.toFloat()
            return ((x - pad) / segW - 0.5f).coerceIn(0f, (labels.size - 1).toFloat())
        }

        override fun dragStart(x: Float) {
            anim?.removeAllListeners()
            anim?.cancel()
            dragHover = cur
            thumb.animate().cancel()
            thumb.scaleX = 1.12f
            thumb.scaleY = 1.1f
            dragMove(x)
        }

        override fun dragMove(x: Float) {
            val pos = posAt(x)
            shown = pos
            thumb.translationX = segW * pos
            val h = pos.roundToInt()
            if (h != dragHover) {
                dragHover = h
                style(h)
                Sfx.click()
            }
        }

        override fun dragEnd(x: Float, cancel: Boolean) {
            val pos = posAt(x)
            shown = pos
            val target = if (cancel) cur else pos.roundToInt()
            if (target != cur) {
                Sfx.click()
                select(target, true)
                onPick(target)
            } else {
                select(cur, true)
            }
            dragHover = -1
        }

        fun select(i: Int, animate: Boolean) {
            val from = shown
            cur = i
            style(i)
            anim?.removeAllListeners()
            anim?.cancel()
            if (!animate || segW <= 0f) {
                shown = i.toFloat()
                thumb.translationX = segW * shown
                return
            }
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 520
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val t = it.animatedValue as Float
                    val e = Fx.IOS_BOUNCE.getInterpolation(t)
                    shown = from + (i - from) * e
                    thumb.translationX = segW * shown
                    val stretch = 1f + 0.18f * sin(PI * min(1.0, t * 1.15)).toFloat()
                    thumb.scaleX = stretch
                    thumb.scaleY = 1f - 0.04f * (stretch - 1f) / 0.18f
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        shown = i.toFloat()
                        thumb.translationX = segW * shown
                        thumb.scaleX = 1f
                        thumb.scaleY = 1f
                    }
                })
                start()
            }
        }
    }

    fun show(
        act: MainActivity,
        pkgInfo: PackageInfo,
        gameTitle: String,
        art: Drawable?,
        accent: Int,
        bgCol: Int,
        fSemi: Typeface?,
        fBold: Typeface?,
        onPlay: () -> Unit
    ) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).roundToInt()

        val pref = act.pref
        val pkg = pkgInfo.packageName
        val isPort = act.isPort()
        val tint = (accent and 0xFFFFFF) or 0xFF000000.toInt()

        fun glass(r: Float, kind: Int = 0, tintCol: Int = 0): Drawable = Lq.glass(dp(r).toFloat(), d, kind, tintCol)

        val dlg = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dlg.window?.apply {
            attributes?.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setDecorFitsSystemWindows(false)
            setBackgroundDrawable(ColorDrawable(BG_BASE))
        }

        val root = FrameLayout(act).apply { setBackgroundColor(BG_BASE) }

        // ===== Latar: sistem Liquid yang sama dengan layar lain (sampul game diburamkan) =====
        root.addView(LiquidBackdrop(act, tint, softBlur(act, art)), FrameLayout.LayoutParams(-1, -1))
        root.addView(Ambient(act), FrameLayout.LayoutParams(-1, -1))

        val shell = LinearLayout(act).apply {
            orientation = if (isPort) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            shell.setPadding(b.left + dp(20f), b.top + dp(14f), b.right + dp(20f), b.bottom + dp(14f))
            ins
        }
        shell.setPadding(dp(20f), dp(14f), dp(20f), dp(14f))

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(act).apply {
            text = s
            textSize = size
            setTextColor(color)
            typeface = if (bold) fBold else fSemi
        }

        fun circleBtn(icon: String, onClick: () -> Unit): FrameLayout = FrameLayout(act).apply {
            isClickable = true
            isFocusable = true
            background = glass(99f, 0)
            addView(ImageView(act).apply {
                setImageDrawable(Ic(icon))
                setColorFilter(TEXT_PRIMARY)
            }, FrameLayout.LayoutParams(dp(19f), dp(19f), Gravity.CENTER))
            setOnClickListener { onClick() }
            Fx.press(this)
        }

        // ===== Panel hero / info (kiri di landscape, atas di portrait) =====
        var closing = false
        fun close(after: () -> Unit) {
            if (closing) return
            closing = true
            shell.animate().cancel()
            shell.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(190)
                .setInterpolator(Fx.IOS_EXIT).withLayer()
                .withEndAction { after() }.start()
        }

        val backBtn = circleBtn("back") {
            Sfx.back()
            close { dlg.dismiss() }
        }

        val hero = FrameLayout(act).apply {
            clipToOutline = true
            background = glass(26f, 0)
            elevation = dp(14f).toFloat()
            isClickable = true
        }
        hero.addView(ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageDrawable(art)
        }, FrameLayout.LayoutParams(-1, -1))
        hero.addView(View(act).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00000000, 0x08000000, 0xC0050710.toInt())
            )
        }, FrameLayout.LayoutParams(-1, -1))
        Fx.press(hero)

        val titleTv = tv(gameTitle, if (isPort) 19f else 22f, TEXT_PRIMARY, true).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        val pkgTv = tv(pkg, 11f, TEXT_MUTED).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }

        val playBtn = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(22f), dp(14f), dp(24f), dp(14f))
            background = Lq.primary(dp(99f).toFloat())
            elevation = dp(8f).toFloat()
            setOnClickListener {
                Sfx.game()
                close {
                    dlg.dismiss()
                    onPlay()
                }
            }
        }
        playBtn.addView(ImageView(act).apply {
            val dr = Ic("play")
            dr.colorFilter = PorterDuffColorFilter(0xFF0A0D14.toInt(), PorterDuff.Mode.SRC_IN)
            setImageDrawable(dr)
        }, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { rightMargin = dp(9f) })
        playBtn.addView(tv(act.t("Mainkan", "Play"), 14.5f, 0xFF0A0D14.toInt(), true))
        Fx.press(playBtn)

        // ===== Konten kanan =====
        val contentHost = FrameLayout(act)
        var currentTab = 0

        val tvTemp = TextView(act)
        val tvCpu = TextView(act)
        val tvRam = TextView(act)
        val tvBat = TextView(act)
        val barTemp = MiniBar(act, 0xFFFF9F0A.toInt())
        val barCpu = MiniBar(act, ACCENT_BLUE)
        val barRam = MiniBar(act, ACCENT_GREEN)
        val barBat = MiniBar(act, 0xFF64D2FF.toInt())

        // chip ringkasan profil (diperbarui langsung)
        val chipVals = HashMap<String, TextView>()
        fun refreshChips() {
            val curRes = GameCfg.SCALE[pref.getInt(GameCfg.key(pkg, "res"), 0).coerceIn(0, GameCfg.SCALE.lastIndex)]
            val curFps = GameCfg.FPS[pref.getInt(GameCfg.key(pkg, "fps"), 0).coerceIn(0, GameCfg.FPS.lastIndex)]
            val curHz = GameCfg.HZ[pref.getInt(GameCfg.key(pkg, "hz"), 0).coerceIn(0, GameCfg.HZ.lastIndex)]
            chipVals["res"]?.text = "$curRes%"
            chipVals["fps"]?.text = if (curFps == 0) "Auto" else "$curFps FPS"
            chipVals["hz"]?.text = if (curHz == 0) "Auto" else "$curHz Hz"
            chipVals["boost"]?.text = if (pref.getBoolean(GameCfg.key(pkg, "perf"), false)) "ON" else "OFF"
        }

        // ----- builder umum -----
        fun makeCard(): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(24f, 0)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) }
        }

        fun sectionLabel(s: String): TextView = tv(s.uppercase(Locale.ROOT), 10.5f, TEXT_MUTED, true).apply {
            letterSpacing = 0.1f
            setPadding(dp(8f), dp(2f), 0, dp(7f))
        }

        fun divider(parent: LinearLayout) {
            parent.addView(View(act).apply { setBackgroundColor(HAIR) }, LinearLayout.LayoutParams(-1, 1).apply {
                leftMargin = dp(18f)
                rightMargin = dp(18f)
            })
        }

        fun switchRow(
            grp: LinearLayout, title: String, sub: String?, initial: Boolean, dividerTop: Boolean,
            onColor: Int = ACCENT_GREEN, onToggle: (Boolean) -> Unit
        ): LiquidSwitch {
            if (dividerTop) divider(grp)
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setPadding(dp(18f), dp(13f), dp(16f), dp(13f))
            }
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(title, 14f, TEXT_PRIMARY, true))
            if (!sub.isNullOrEmpty()) col.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(2f), 0, 0) })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12f) })
            val sw = LiquidSwitch(act, initial, onColor)
            row.addView(sw)
            row.setOnClickListener {
                Sfx.click()
                val next = !sw.isOn()
                sw.set(next, true)
                onToggle(next)
            }
            Fx.pressFlat(row)
            grp.addView(row, LinearLayout.LayoutParams(-1, -2))
            return sw
        }

        fun sliderRow(
            grp: LinearLayout, title: String, minVal: Int, maxVal: Int, initial: Int, dividerTop: Boolean,
            formatVal: (Int) -> String, onChanged: (Int) -> Unit
        ): Pair<LiquidSlider, TextView> {
            if (dividerTop) divider(grp)
            val wrap = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(13f), dp(18f), dp(8f))
            }
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(tv(title, 14f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f))
            val valTv = tv(formatVal(initial), 12.5f, TEXT_PRIMARY, true).apply {
                setPadding(dp(11f), dp(4f), dp(11f), dp(4f))
                background = glass(99f, 2)
            }
            top.addView(valTv)
            wrap.addView(top, LinearLayout.LayoutParams(-1, -2))
            val sl = LiquidSlider(act, (maxVal - minVal).coerceAtLeast(1), (initial - minVal), tint)
            sl.onLabel = { valTv.text = formatVal(minVal + it) }
            sl.onChange = { onChanged(minVal + it) }
            wrap.addView(sl, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = -dp(8f); rightMargin = -dp(8f) })
            grp.addView(wrap, LinearLayout.LayoutParams(-1, -2))
            return sl to valTv
        }

        fun actionRow(
            grp: LinearLayout, title: String, sub: String, btnLabel: String, primary: Boolean,
            dividerTop: Boolean, onClick: () -> Unit
        ) {
            if (dividerTop) divider(grp)
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18f), dp(12f), dp(14f), dp(12f))
            }
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(title, 14f, TEXT_PRIMARY, true))
            col.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(2f), 0, 0) })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12f) })
            val btn = tv(btnLabel, 12.5f, if (primary) 0xFF0A0D14.toInt() else TEXT_PRIMARY, true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(18f), dp(9f), dp(18f), dp(9f))
                background = if (primary) Lq.primary(dp(99f).toFloat()) else glass(99f, 1)
                setOnClickListener { Sfx.click(); onClick() }
            }
            Fx.press(btn)
            row.addView(btn)
            grp.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        fun statTile(label: String, value: TextView, bar: MiniBar): LinearLayout = LinearLayout(act).apply {
            // view statis dipakai ulang antar render tab: lepas dulu dari induk lama
            (value.parent as? ViewGroup)?.removeView(value)
            (bar.parent as? ViewGroup)?.removeView(bar)
            orientation = LinearLayout.VERTICAL
            background = glass(20f, 0)
            setPadding(dp(14f), dp(12f), dp(14f), dp(13f))
            addView(tv(label, 9.5f, TEXT_MUTED, true).apply { letterSpacing = 0.1f })
            value.apply {
                text = "—"
                textSize = 19f
                setTextColor(TEXT_PRIMARY)
                typeface = fBold
                setPadding(0, dp(3f), 0, dp(9f))
            }
            addView(value)
            addView(bar, LinearLayout.LayoutParams(-1, -2))
        }

        fun toggleTile(
            icon: String, title: String, prefKey: String, onColor: Int, extra: ((Boolean) -> Unit)? = null
        ): LinearLayout {
            var on = pref.getBoolean(GameCfg.key(pkg, prefKey), false)
            val tile = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                setPadding(dp(14f), dp(13f), dp(14f), dp(13f))
            }
            val ic = ImageView(act).apply { setImageDrawable(Ic(icon)) }
            tile.addView(ic, LinearLayout.LayoutParams(dp(22f), dp(22f)))
            tile.addView(tv(title, 12.5f, TEXT_PRIMARY, true).apply {
                setPadding(0, dp(14f), 0, 0)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            val st = tv("", 11f, TEXT_MUTED)
            tile.addView(st)
            fun paint() {
                tile.background = if (on) glass(20f, 1, (onColor and 0xFFFFFF) or 0x66000000) else glass(20f, 0)
                ic.setColorFilter(if (on) 0xFFFFFFFF.toInt() else 0xFFB4BED0.toInt())
                st.text = if (on) act.t("Aktif", "On") else act.t("Mati", "Off")
                st.setTextColor(if (on) 0xFFFFFFFF.toInt() else TEXT_MUTED)
            }
            paint()
            tile.setOnClickListener {
                Sfx.click()
                on = !on
                paint()
                pref.edit().putBoolean(GameCfg.key(pkg, prefKey), on).apply()
                extra?.invoke(on)
                refreshChips()
            }
            Fx.press(tile)
            return tile
        }

        fun tilesRow(vararg items: View): LinearLayout = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((i, v) in items.withIndex()) {
                addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (i < items.size - 1) rightMargin = dp(10f)
                })
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
        }

        fun scroller(list: LinearLayout): ScrollView = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(0, 0, 0, dp(8f))
            addView(list)
        }

        // ----- isi tiap tab -----
        fun tabHome(): View {
            val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            chipVals.clear()

            list.addView(sectionLabel(act.t("Kondisi Perangkat", "Device Status")))
            val t1 = statTile(act.t("SUHU", "TEMP"), tvTemp, barTemp)
            val t2 = statTile("CPU", tvCpu, barCpu)
            val t3 = statTile(act.t("RAM BEBAS", "RAM FREE"), tvRam, barRam)
            val t4 = statTile(act.t("BATERAI", "BATTERY"), tvBat, barBat)
            if (isPort) {
                list.addView(tilesRow(t1, t2))
                list.addView(tilesRow(t3, t4))
            } else {
                list.addView(tilesRow(t1, t2, t3, t4))
            }

            list.addView(sectionLabel(act.t("Akses Cepat", "Quick Access")))
            list.addView(tilesRow(
                toggleTile("bolt", act.t("Mode Performa", "Performance"), "perf", ACCENT_BLUE) {
                    pref.edit().putInt(GameCfg.key(pkg, "mode"), if (it) 1 else 0).apply()
                },
                toggleTile("flame", "RAM Boost", "ram", ACCENT_GREEN),
                toggleTile("moon", act.t("Jangan Ganggu", "Do Not Disturb"), "dnd", ACCENT_INDIGO)
            ))

            refreshChips()
            return scroller(list)
        }

        fun tabPerf(): View {
            val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            list.addView(sectionLabel(act.t("Tampilan & FPS", "Display & FPS")))
            val g1 = makeCard()
            // Slider dibalik: kiri = 60%, mentok kanan = 100%
            val resStored = pref.getInt(GameCfg.key(pkg, "res"), 0).coerceIn(0, GameCfg.SCALE.lastIndex)
            sliderRow(g1, act.t("Skala Resolusi", "Resolution Scale"), 0, GameCfg.SCALE.lastIndex,
                GameCfg.SCALE.lastIndex - resStored, false,
                { "${GameCfg.SCALE[GameCfg.SCALE.lastIndex - it]}%" }
            ) { pos ->
                pref.edit().putInt(GameCfg.key(pkg, "res"), GameCfg.SCALE.lastIndex - pos).apply()
                refreshChips()
            }
            val fpsInit = pref.getInt(GameCfg.key(pkg, "fps"), 0).coerceIn(0, GameCfg.FPS.lastIndex)
            sliderRow(g1, "Target FPS", 0, GameCfg.FPS.lastIndex, fpsInit, true,
                { if (it == 0) "Auto" else "${GameCfg.FPS[it]} FPS" }
            ) {
                pref.edit().putInt(GameCfg.key(pkg, "fps"), it).apply()
                refreshChips()
            }
            val hzInit = pref.getInt(GameCfg.key(pkg, "hz"), 0).coerceIn(0, GameCfg.HZ.lastIndex)
            sliderRow(g1, "Refresh Rate", 0, GameCfg.HZ.lastIndex, hzInit, true,
                { if (it == 0) "Auto" else "${GameCfg.HZ[it]} Hz" }
            ) {
                pref.edit().putInt(GameCfg.key(pkg, "hz"), it).apply()
                refreshChips()
            }
            list.addView(g1)

            list.addView(sectionLabel(act.t("Kontrol Performa", "Performance Controls")))
            val g2 = makeCard()
            switchRow(g2, act.t("Mode Performa", "Performance Mode"),
                act.t("Aktifkan clock CPU/GPU stabil.", "Enable steady CPU/GPU boost."),
                pref.getBoolean(GameCfg.key(pkg, "perf"), false), false
            ) {
                pref.edit()
                    .putBoolean(GameCfg.key(pkg, "perf"), it)
                    .putInt(GameCfg.key(pkg, "mode"), if (it) 1 else 0)
                    .apply()
                refreshChips()
            }
            switchRow(g2, "Thermal Guard",
                act.t("Kurangi throttling saat sesi lama.", "Reduce throttling during long sessions."),
                pref.getBoolean(GameCfg.key(pkg, "thermal"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "thermal"), it).apply() }
            switchRow(g2, act.t("Matikan Animasi Sistem", "Disable System Animations"),
                act.t("Transisi layar lebih responsif.", "Faster UI transitions while playing."),
                pref.getBoolean(GameCfg.key(pkg, "noanim"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "noanim"), it).apply() }
            list.addView(g2)
            return scroller(list)
        }

        fun tabPixel(): View {
            val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val sky = 0xFF8CC4FF.toInt()
            val levels = GameCfg.PX_LEVELS
            val presets = GameCfg.PX_PRESETS

            // ----- pratinjau Before | After -----
            val previewH = if (isPort) ((act.resources.displayMetrics.widthPixels - dp(40f)) * 0.62f).toInt() else dp(210f)
            val preview = PixelPreview(act, fBold, act.t("Tahan: Before", "Hold: Before"))
            list.addView(preview, LinearLayout.LayoutParams(-1, previewH).apply { bottomMargin = dp(14f) })

            // ----- kartu game + saklar aktif -----
            val gameCard = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glass(24f, 0)
                setPadding(dp(14f), dp(12f), dp(16f), dp(12f))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16f) }
            }
            gameCard.addView(ImageView(act).apply {
                setImageDrawable(act.packageManager.getApplicationIcon(pkg))
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(11f).toFloat())
                }
            }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { rightMargin = dp(14f) })
            val gameCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            gameCol.addView(tv(gameTitle, 16f, TEXT_PRIMARY, true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            gameCol.addView(tv(act.t("Aktifkan untuk $gameTitle", "Enable for $gameTitle"), 12.5f, TEXT_MUTED).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            gameCard.addView(gameCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12f) })
            val swEnable = LiquidSwitch(act, GameCfg.pxEnabled(pref, pkg), ACCENT_BLUE)
            gameCard.addView(swEnable)
            list.addView(gameCard)

            // ----- kontrol (redup saat dimatikan) -----
            val ctrl = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

            ctrl.addView(tv("Preset", 16f, TEXT_PRIMARY, true).apply { setPadding(dp(2f), 0, 0, dp(10f)) })
            val chipRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            val chips = ArrayList<TextView>()
            for (i in presets.indices) {
                val b = tv(presets[i], 11.5f, TEXT_MUTED).apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(4f), dp(12f), dp(4f), dp(12f))
                }
                Fx.press(b)
                chips.add(b)
                chipRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < presets.lastIndex) rightMargin = dp(6f) })
            }
            ctrl.addView(chipRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18f) })

            val levelHead = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            levelHead.addView(tv("Texture Detail", 16f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f))
            val levelName = tv("", 16f, sky, true)
            levelHead.addView(levelName)
            ctrl.addView(levelHead, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(2f); bottomMargin = dp(4f) })

            lateinit var swSharp: LiquidSwitch
            lateinit var swHard: LiquidSwitch
            val toggles = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }

            fun refresh() {
                val lv = GameCfg.pxLevel(pref, pkg)
                val sharp = GameCfg.pxSharp(pref, pkg)
                val hard = GameCfg.pxHard(pref, pkg)
                val cur = GameCfg.pxPreset(pref, pkg)
                for ((i, b) in chips.withIndex()) {
                    val on = i == cur
                    b.setTextColor(if (on) 0xFF0A1730.toInt() else TEXT_MUTED)
                    b.typeface = if (on) fBold else fSemi
                    b.background = if (on) Lq.primary(dp(99f).toFloat()) else glass(99f, 2)
                }
                levelName.text = levels[lv]
                toggles.alpha = if (lv == 0) 0.5f else 1f
                preview.setAfter(PixelScene.render(lv, sharp, hard), sharp)
            }

            val slider = StopSlider(act, levels, fSemi, fBold, sky, TEXT_MUTED) { lv ->
                if (lv != GameCfg.pxLevel(pref, pkg)) pref.edit().putInt(GameCfg.pxKey(pkg, "preset"), GameCfg.PX_CUSTOM).apply()
                pref.edit().putInt(GameCfg.pxKey(pkg, "level"), lv).apply()
                refresh()
            }
            slider.setLevel(GameCfg.pxLevel(pref, pkg), false)
            ctrl.addView(slider, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })

            fun toggleCard(title: String, sub: String, key: String, initial: Boolean): Pair<LinearLayout, LiquidSwitch> {
                val card = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    background = glass(24f, 0)
                    setPadding(dp(16f), dp(14f), dp(14f), dp(14f))
                }
                val top = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                top.addView(tv(title, 14f, TEXT_PRIMARY, true), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8f) })
                val sw = LiquidSwitch(act, initial, ACCENT_BLUE)
                top.addView(sw)
                card.addView(top)
                card.addView(tv(sub, 11.5f, TEXT_MUTED).apply { setPadding(0, dp(8f), 0, 0) })
                card.setOnClickListener {
                    Sfx.click()
                    val next = !sw.isOn()
                    sw.set(next, true)
                    pref.edit()
                        .putBoolean(GameCfg.pxKey(pkg, key), next)
                        .putInt(GameCfg.pxKey(pkg, "preset"), GameCfg.PX_CUSTOM)
                        .apply()
                    refresh()
                }
                Fx.press(card)
                return card to sw
            }

            val sharpCard = toggleCard(
                "Sharp Pixels",
                act.t("Tepi tekstur kotak tajam. Matikan untuk blur halus.", "Blocky texture edges. Turn off for a soft blur."),
                "sharp", GameCfg.pxSharp(pref, pkg)
            )
            val hardCard = toggleCard(
                "Hard Distance Steps",
                act.t("Perubahan detail dekat ke jauh jadi berundak.", "Near-to-far detail changes become stepped."),
                "hard", GameCfg.pxHard(pref, pkg)
            )
            swSharp = sharpCard.second
            swHard = hardCard.second
            toggles.addView(sharpCard.first, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6f) })
            toggles.addView(hardCard.first, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6f) })
            ctrl.addView(toggles, LinearLayout.LayoutParams(-1, -2))

            for ((i, b) in chips.withIndex()) {
                b.setOnClickListener {
                    Sfx.click()
                    GameCfg.pxSelectPreset(pref, pkg, i)
                    slider.setLevel(GameCfg.pxLevel(pref, pkg), true)
                    swSharp.set(GameCfg.pxSharp(pref, pkg), true)
                    swHard.set(GameCfg.pxHard(pref, pkg), true)
                    refresh()
                }
            }

            val ctrlHost = FrameLayout(act)
            ctrlHost.addView(ctrl)
            val blocker = View(act).apply { isClickable = true }
            ctrlHost.addView(blocker, FrameLayout.LayoutParams(-1, -1))
            fun paintEnabled() {
                val on = swEnable.isOn()
                ctrl.alpha = if (on) 1f else 0.4f
                blocker.visibility = if (on) View.GONE else View.VISIBLE
            }
            gameCard.isClickable = true
            gameCard.setOnClickListener {
                Sfx.click()
                val next = !swEnable.isOn()
                swEnable.set(next, true)
                pref.edit().putBoolean(GameCfg.pxKey(pkg, "enabled"), next).apply()
                paintEnabled()
            }
            Fx.press(gameCard)
            list.addView(ctrlHost)

            paintEnabled()
            refresh()
            return scroller(list)
        }

        fun tabSystem(rerender: () -> Unit): View {
            val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            list.addView(sectionLabel(act.t("Otomatisasi Saat Main", "Launch Automation")))
            val g1 = makeCard()
            switchRow(g1, act.t("RAM Boost Otomatis", "Auto RAM Boost"),
                act.t("Bebaskan memori background saat masuk game.", "Clear background memory on launch."),
                pref.getBoolean(GameCfg.key(pkg, "ram"), false), false
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "ram"), it).apply() }
            switchRow(g1, act.t("Prioritas Game", "Game Priority"),
                act.t("Jaga game tetap aktif di sistem.", "Keep game process prioritized."),
                pref.getBoolean(GameCfg.key(pkg, "prio"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "prio"), it).apply() }
            switchRow(g1, act.t("Jangan Ganggu", "Do Not Disturb"),
                act.t("Redam notifikasi saat bermain.", "Mute distractions during gameplay."),
                pref.getBoolean(GameCfg.key(pkg, "dnd"), false), true
            ) { pref.edit().putBoolean(GameCfg.key(pkg, "dnd"), it).apply() }
            list.addView(g1)

            list.addView(sectionLabel(act.t("Tindakan Cepat", "Quick Actions")))
            val g2 = makeCard()
            actionRow(g2, act.t("RAM Boost Sekarang", "Boost RAM Now"),
                act.t("Bersihkan memori sementara sekarang.", "Release unused memory immediately."),
                "Boost", true, false
            ) {
                Runtime.getRuntime().gc()
                Thread {
                    val err = GameCfg.run(pref, "am kill-all")
                    act.runOnUiThread {
                        act.toast(
                            when (err) {
                                null -> act.t("RAM Boost selesai", "RAM Boost complete")
                                "env" -> act.t("Lingkungan belum aktif (Shizuku/Root)", "Environment not active (Shizuku/Root)")
                                else -> err
                            }
                        )
                    }
                }.start()
            }
            actionRow(g2, act.t("Bersihkan Cache", "Clear Cache"),
                act.t("Hapus cache cover & musik sementara.", "Clear temporary artwork and audio cache."),
                act.t("Bersihkan", "Clear"), false, true
            ) {
                OnlineMusic.THUMB_CACHE.evictAll()
                OnlineMusic.STREAM_CACHE.evictAll()
                DynamicIsland.clearLyricCache()
                act.artCache.clear()
                act.toast(act.t("Cache dibersihkan", "Cache cleared"))
            }
            actionRow(g2, act.t("Reset Profil Game", "Reset Game Profile"),
                act.t("Kembalikan semua setelan ke default.", "Restore all settings to defaults."),
                "Reset", false, true
            ) {
                val ed = pref.edit()
                for (k in arrayOf("res", "hz", "fps", "mode", "noanim", "perf", "thermal", "ram", "prio", "dnd")) {
                    ed.remove(GameCfg.key(pkg, k))
                }
                ed.apply()
                GameCfg.pxClear(pref, pkg)
                act.toast(act.t("Profil game direset", "Game profile reset"))
                rerender()
            }
            list.addView(g2)
            return scroller(list)
        }

        lateinit var seg: Segmented
        fun renderTab(idx: Int, dir: Int) {
            currentTab = idx
            val nv: View = when (idx) {
                0 -> tabHome()
                1 -> tabPerf()
                2 -> tabPixel()
                else -> tabSystem { renderTab(3, 0) }
            }
            val old = if (contentHost.childCount > 0) contentHost.getChildAt(contentHost.childCount - 1) else null
            nv.alpha = 0f
            nv.translationX = dir * dp(30f).toFloat()
            contentHost.addView(nv, FrameLayout.LayoutParams(-1, -1))
            nv.animate().alpha(1f).translationX(0f).setDuration(460)
                .setInterpolator(Fx.IOS_SPRING).withLayer().start()
            if (old != null) {
                old.animate().cancel()
                old.animate().alpha(0f).translationX(-dir * dp(22f).toFloat()).setDuration(200)
                    .setInterpolator(Fx.IOS_EXIT).withLayer()
                    .withEndAction { contentHost.removeView(old) }.start()
            }
        }

        seg = Segmented(
            act,
            listOf(
                act.t("Beranda", "Home"),
                act.t("Performa", "Performance"),
                "Pixel Labs",
                act.t("Sistem", "System")
            ),
            fSemi, fBold
        ) { i ->
            val dir = if (i >= currentTab) 1 else -1
            renderTab(i, dir)
        }

        // ===== Susun layout =====
        val rightCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val segRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        segRow.addView(seg, LinearLayout.LayoutParams(0, -2, 1f))
        rightCol.addView(segRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })
        rightCol.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))

        val leftCol: LinearLayout
        if (isPort) {
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(backBtn, LinearLayout.LayoutParams(dp(42f), dp(42f)))
            top.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            val info = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            info.addView(hero, LinearLayout.LayoutParams(dp(112f), dp(78f)).apply { rightMargin = dp(14f) })
            val tcol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            tcol.addView(titleTv)
            tcol.addView(pkgTv)
            info.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f))
            leftCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            leftCol.addView(top, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
            leftCol.addView(info, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })
            leftCol.addView(playBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })
            shell.addView(leftCol, LinearLayout.LayoutParams(-1, -2))
            shell.addView(rightCol, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            val screenW = act.resources.displayMetrics.widthPixels
            val lw = min(dp(310f), (screenW * 0.38f).toInt())
            leftCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            leftCol.addView(backBtn, LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { bottomMargin = dp(14f) })
            leftCol.addView(hero, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                bottomMargin = dp(14f)
            })
            leftCol.addView(titleTv)
            leftCol.addView(pkgTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })
            leftCol.addView(playBtn, LinearLayout.LayoutParams(-1, -2))
            shell.addView(leftCol, LinearLayout.LayoutParams(lw, -1).apply { rightMargin = dp(22f) })
            shell.addView(rightCol, LinearLayout.LayoutParams(0, -1, 1f))
        }

        renderTab(0, 0)
        seg.select(0, false)

        val handler = Handler(Looper.getMainLooper())
        val updateStats = object : Runnable {
            override fun run() {
                val bi = act.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (bi != null) {
                    val tempRaw = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
                    if (tempRaw > 0) {
                        val c = tempRaw / 10f
                        tvTemp.text = String.format(Locale.US, "%.1f°C", c)
                        barTemp.set((c - 20f) / 30f)
                    } else tvTemp.text = "—"
                    val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (lvl >= 0 && scale > 0) {
                        tvBat.text = "${lvl * 100 / scale}%"
                        barBat.set(lvl.toFloat() / scale)
                    } else tvBat.text = "—"
                }
                val cpu = readCpu()
                tvCpu.text = cpu.first
                barCpu.set(cpu.second)
                val am = act.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val mi = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(mi)
                    tvRam.text = String.format(Locale.US, "%.1f GB", mi.availMem / (1024f * 1024f * 1024f))
                    barRam.set(mi.availMem.toFloat() / max(1L, mi.totalMem))
                }
                handler.postDelayed(this, 1500L)
            }
        }

        dlg.setOnDismissListener {
            handler.removeCallbacks(updateStats)
        }
        dlg.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                close { dlg.dismiss() }
                true
            } else code == KeyEvent.KEYCODE_BACK
        }
        dlg.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        shell.alpha = 0f
        shell.scaleX = 0.97f
        shell.scaleY = 0.97f
        dlg.show()
        Fx.boostRefreshRate(dlg.window)
        root.requestApplyInsets()
        shell.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(480).setInterpolator(Fx.IOS_SPRING).withLayer().start()
        Fx.`in`(leftCol, 40)
        Fx.`in`(segRow, 90)
        handler.post(updateStats)
    }

    /** Sampul diperkecil lalu diburamkan: bilinear upscale = blur halus, nyaris gratis di GPU. */
    private fun softBlur(ctx: Context, d: Drawable?): Bitmap? {
        if (d == null) return null
        return try {
            val dm = ctx.resources.displayMetrics
            val sw = 56
            val sh = max(28, sw * max(dm.widthPixels, dm.heightPixels) / min(dm.widthPixels, dm.heightPixels))
            // sisi panjang layar menentukan rasio; bitmap dibuat mengikuti orientasi layar sekarang
            val w = if (dm.widthPixels >= dm.heightPixels) sh else sw
            val h = if (dm.widthPixels >= dm.heightPixels) sw else sh
            val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bm)
            val dw = if (d.intrinsicWidth > 0) d.intrinsicWidth else 108
            val dh = if (d.intrinsicHeight > 0) d.intrinsicHeight else 108
            val sc = max(w / dw.toFloat(), h / dh.toFloat())
            val rw = (dw * sc).roundToInt()
            val rh = (dh * sc).roundToInt()
            val dd = d.constantState?.newDrawable()?.mutate() ?: d
            val old = dd.copyBounds()
            dd.setBounds((w - rw) / 2, (h - rh) / 2, (w - rw) / 2 + rw, (h - rh) / 2 + rh)
            dd.draw(c)
            dd.bounds = old
            LqSrc.blur(bm, 2)
            LqSrc.blur(bm, 2)
            bm
        } catch (_: Throwable) {
            null
        }
    }

    /** Frekuensi tertinggi dari semua core + rasio terhadap batas maksimalnya. */
    private fun readCpu(): Pair<String, Float> {
        return try {
            var best = 0L
            var bestMax = 0L
            for (i in 0 until 12) {
                val base = "/sys/devices/system/cpu/cpu$i/cpufreq/"
                val cf = File(base + "scaling_cur_freq")
                if (!cf.exists()) continue
                val cur = cf.readText().trim().toLongOrNull() ?: continue
                val mx = File(base + "cpuinfo_max_freq").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: cur
                if (cur > best) {
                    best = cur
                    bestMax = mx
                }
            }
            if (best <= 0L) "—" to 0f
            else String.format(Locale.US, "%.2f GHz", best / 1_000_000f) to (best.toFloat() / max(1L, bestMax))
        } catch (_: Exception) {
            "—" to 0f
        }
    }
}
