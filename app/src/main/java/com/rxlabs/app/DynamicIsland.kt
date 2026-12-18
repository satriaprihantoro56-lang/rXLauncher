package com.rxlabs.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.WeakHashMap
import java.util.concurrent.Executors

/**
 * Dynamic Island bergaya iOS Liquid Glass:
 * - Mode compact: kapsul tipis kaca gelap dengan tint warna cover, lirik live, dan gelombang suara.
 * - Geser kiri/kanan pada kapsul untuk next/prev lagu.
 * - Geser atas atau tekan lama pada kapsul untuk menyembunyikan ke edge strip tipis; tap untuk memunculkan lagi.
 * - Mode expanded: kartu kaca cair dengan cover, judul/artis, waveform, SeekBar interaktif,
 *   kontrol prev/play-pause/next, dan slider volume asli.
 * - Klik area kosong di luar kartu untuk mengecilkan kembali ke kapsul tipis.
 */
internal object DynamicIsland {
    private val EXEC = Executors.newSingleThreadExecutor()
    private val TICK = Handler(Looper.getMainLooper())
    private val IOS_EASE = PathInterpolator(0.18f, 0.98f, 0.28f, 1f)
    private val ART_KEYS = WeakHashMap<ImageView, String>()
    private val TINT_CACHE = HashMap<String, Int>()

    private var lyricTrackKey = ""
    private var cachedLyrics: List<OnlineMusic.LyricLine> = ArrayList()
    private var lyricFetching = false
    private var lyricLastTryMs = 0L
    private var lyricRetries = 0

    private var appliedTintKey = ""
    private var currentTintColor = 0x12141B
    private var isSeeking = false

    private var overlayView: View? = null
    private var overlayTicker: Runnable? = null
    private var gameOverlayActive = false

    @JvmStatic
    fun clearLyricCache() {
        TICK.post {
            lyricTrackKey = ""
            cachedLyrics = ArrayList()
            lyricFetching = false
            lyricLastTryMs = 0L
            lyricRetries = 0
            TINT_CACHE.clear()
            appliedTintKey = ""
            currentTintColor = 0x12141B
        }
    }

    private fun dp(c: Context, v: Int): Int = Math.round(v * c.resources.displayMetrics.density)

    private fun fmtTime(msRaw: Int): String {
        val ms = if (msRaw < 0) 0 else msRaw
        val sec = ms / 1000
        return "${sec / 60}:${if (sec % 60 < 10) "0" else ""}${sec % 60}"
    }

    private fun computeDominantTint(bmp: Bitmap?): Int {
        if (bmp == null || bmp.isRecycled) return 0x12141B
        return try {
            val s = Bitmap.createScaledBitmap(bmp, 8, 8, true)
            var r = 0L
            var g = 0L
            var b = 0L
            var n = 0L
            for (y in 0 until s.height) {
                for (x in 0 until s.width) {
                    val c = s.getPixel(x, y)
                    if (Color.alpha(c) < 128) continue
                    r += Color.red(c)
                    g += Color.green(c)
                    b += Color.blue(c)
                    n++
                }
            }
            if (s !== bmp) s.recycle()
            if (n == 0L) return 0x12141B
            val hsv = FloatArray(3)
            Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (b / n).toInt(), hsv)
            // Redam saturasi & kecerahan agar tetap elegan di atas obsidian
            hsv[1] = Math.min(hsv[1], 0.48f)
            hsv[2] = Math.min(hsv[2], 0.34f)
            val muted = Color.HSVToColor(hsv)
            blendRgb(0x12141B, muted, 0.42f)
        } catch (_: Throwable) {
            0x12141B
        }
    }

    private fun blendRgb(base: Int, overlay: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = Math.round(Color.red(base) * inv + Color.red(overlay) * ratio)
        val g = Math.round(Color.green(base) * inv + Color.green(overlay) * ratio)
        val b = Math.round(Color.blue(base) * inv + Color.blue(overlay) * ratio)
        return (r shl 16) or (g shl 8) or b
    }

    private fun applyTint(ctx: Context, pill: LinearLayout, exp: LinearLayout, rgb: Int) {
        pill.background = glassSurface(ctx, 999, 0xCC000000.toInt() or (rgb and 0x00FFFFFF), 0x42FFFFFF)
        val expRgb = blendRgb(0x15151B, rgb, 0.55f)
        exp.background = glassSurface(ctx, 28, 0xD6000000.toInt() or (expRgb and 0x00FFFFFF), 0x48FFFFFF)
    }

    /** Aktifkan / matikan Dynamic Island melayang di atas game atau aplikasi lain. */
    @JvmStatic
    fun setGameOverlay(ctx: Context, active: Boolean) {
        gameOverlayActive = active
        TICK.post {
            if (!active || MusicService.currentTrack() == null || !Settings.canDrawOverlays(ctx)) {
                removeOverlay(ctx)
                return@post
            }
            if (overlayView == null) showOverlay(ctx.applicationContext)
        }
    }

    private fun removeOverlay(ctx: Context) {
        MusicService.onOverlayUpdate = null
        overlayTicker?.let {
            TICK.removeCallbacks(it)
            overlayTicker = null
        }
        overlayView?.let { ov ->
            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.removeViewImmediate(ov)
            } catch (_: Exception) {
            }
            overlayView = null
        }
    }

    private fun buildEdgeStrip(ctx: Context): View = View(ctx).apply {
        background = GradientDrawable().apply {
            setColor(0x99FFFFFF.toInt())
            cornerRadius = dp(ctx, 99).toFloat()
        }
        alpha = 0.55f
        visibility = View.GONE
    }

    private fun showEdgeStrip(pill: View, exp: View, edge: View) {
        if (edge.visibility == View.VISIBLE) return
        exp.visibility = View.GONE
        pill.animate().translationY((-pill.height - 24).toFloat()).alpha(0f).setDuration(180)
            .setInterpolator(IOS_EASE).withEndAction {
                pill.visibility = View.GONE
                pill.translationY = 0f
                pill.alpha = 1f
                edge.visibility = View.VISIBLE
                edge.alpha = 0f
                edge.scaleX = 0.6f
                edge.animate().alpha(0.65f).scaleX(1f).setDuration(200)
                    .setInterpolator(OvershootInterpolator(1.12f)).withLayer().start()
            }.start()
    }

    private fun restoreFromEdge(pill: View, edge: View) {
        if (edge.visibility != View.VISIBLE) return
        edge.visibility = View.GONE
        pill.visibility = View.VISIBLE
        pill.alpha = 0f
        pill.translationY = -18f
        pill.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(OvershootInterpolator(1.08f)).withLayer().start()
    }

    private fun attachPillGestures(ctx: Context, pill: View, edge: View, exp: View, expand: Runnable) {
        val swipeX = dp(ctx, 42)
        val swipeUp = dp(ctx, 28)
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        val down = FloatArray(2)
        val handled = BooleanArray(1)
        val longHide = Runnable {
            if (!handled[0]) {
                handled[0] = true
                Sfx.click()
                showEdgeStrip(pill, exp, edge)
            }
        }

        pill.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down[0] = e.rawX
                    down[1] = e.rawY
                    handled[0] = false
                    TICK.postDelayed(longHide, 520)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - down[0]
                    val dy = e.rawY - down[1]
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        TICK.removeCallbacks(longHide)
                    }
                    if (!handled[0]) {
                        if (Math.abs(dx) < dp(ctx, 64)) {
                            pill.translationX = dx * 0.35f
                        }
                        if (dy < -swipeUp && Math.abs(dy) > Math.abs(dx)) {
                            handled[0] = true
                            pill.translationX = 0f
                            Sfx.click()
                            showEdgeStrip(pill, exp, edge)
                            return@setOnTouchListener true
                        }
                        if (Math.abs(dx) > swipeX && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                            handled[0] = true
                            Sfx.click()
                            MusicService.send(ctx, if (dx < 0) "next" else "prev", 0)
                            pill.animate().translationX(0f).setDuration(220)
                                .setInterpolator(OvershootInterpolator(1.2f)).withLayer().start()
                            return@setOnTouchListener true
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    TICK.removeCallbacks(longHide)
                    pill.animate().translationX(0f).setDuration(200)
                        .setInterpolator(OvershootInterpolator(1.18f)).withLayer().start()
                    if (!handled[0]) {
                        val dx = e.rawX - down[0]
                        val dy = e.rawY - down[1]
                        if (Math.abs(dx) < slop && Math.abs(dy) < slop) {
                            Sfx.click()
                            expand.run()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    TICK.removeCallbacks(longHide)
                    pill.animate().translationX(0f).setDuration(140).start()
                    true
                }
                else -> false
            }
        }

        edge.setOnClickListener {
            Sfx.click()
            restoreFromEdge(pill, edge)
        }
    }

    private fun showOverlay(ctx: Context) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(ctx, 10)
        }

        val wrap = FrameLayout(ctx)
        val pill = buildCompactPill(ctx)
        val exp = buildExpandedCard(ctx, false)
        val edge = buildEdgeStrip(ctx)
        exp.visibility = View.GONE
        wrap.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
        wrap.addView(exp, FrameLayout.LayoutParams(dp(ctx, 326), -2, Gravity.CENTER_HORIZONTAL))
        val edgeLp = FrameLayout.LayoutParams(dp(ctx, 48), dp(ctx, 5), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(ctx, 2)
        }
        wrap.addView(edge, edgeLp)

        val collapse = Runnable { collapseViews(pill, exp, null) }
        val expand = Runnable { expandViews(pill, exp, null) }

        wrap.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) {
                collapse.run()
                true
            } else {
                false
            }
        }

        attachPillGestures(ctx, pill, edge, exp, expand)
        exp.setOnClickListener { /* konsumsi klik dalam kartu supaya tidak mengecil */ }

        val sync = Runnable {
            val cur = MusicService.currentTrack()
            if (!gameOverlayActive || cur == null) {
                removeOverlay(ctx)
                return@Runnable
            }
            syncViews(ctx, pill, exp, cur)
        }

        MusicService.onOverlayUpdate = Runnable { TICK.post(sync) }
        overlayTicker?.let { TICK.removeCallbacks(it) }
        val ticker = object : Runnable {
            override fun run() {
                if (!gameOverlayActive || overlayView == null) return
                sync.run()
                TICK.postDelayed(this, 180)
            }
        }
        overlayTicker = ticker
        TICK.post(ticker)

        try {
            wm.addView(wrap, lp)
            overlayView = wrap
            wrap.alpha = 0f
            wrap.translationY = (-dp(ctx, 18)).toFloat()
            wrap.animate().alpha(1f).translationY(0f).setDuration(280)
                .setInterpolator(OvershootInterpolator(1.08f)).withLayer().start()
        } catch (_: Exception) {
            overlayView = null
        }
    }

    @JvmStatic
    fun attach(act: MainActivity, root: FrameLayout) {
        // Area kosong transparan untuk menangkap klik di luar kartu expanded
        val backdrop = View(act).apply {
            visibility = View.GONE
            setBackgroundColor(0x00000000)
            isClickable = true
        }
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))

        val wrap = FrameLayout(act).apply { visibility = View.GONE }
        val wp = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(act, 10)
        }

        val pill = buildCompactPill(act)
        val exp = buildExpandedCard(act, true)
        val edge = buildEdgeStrip(act)
        exp.visibility = View.GONE
        exp.setOnClickListener { /* klik di dalam kartu tidak mengecil */ }

        val collapse = Runnable { collapseViews(pill, exp, backdrop) }
        val expand = Runnable { expandViews(pill, exp, backdrop) }

        backdrop.setOnClickListener { collapse.run() }
        attachPillGestures(act, pill, edge, exp, expand)

        exp.findViewWithTag<ImageView>("open_btn")?.setOnClickListener {
            Sfx.click()
            collapse.run()
            act.music()
        }

        wrap.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
        val cardW = Math.min(act.resources.displayMetrics.widthPixels - dp(act, 24), dp(act, 336))
        wrap.addView(exp, FrameLayout.LayoutParams(cardW, -2, Gravity.CENTER_HORIZONTAL))
        val edgeLp = FrameLayout.LayoutParams(dp(act, 52), dp(act, 5), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(act, 2)
        }
        wrap.addView(edge, edgeLp)
        root.addView(wrap, wp)

        val sync = object : Runnable {
            override fun run() {
                if (act.isFinishing || act.isDestroyed) return
                val cur = MusicService.currentTrack()
                if (cur == null) {
                    wrap.visibility = View.GONE
                    backdrop.visibility = View.GONE
                } else {
                    if (wrap.visibility != View.VISIBLE) {
                        wrap.visibility = View.VISIBLE
                        wrap.alpha = 0f
                        wrap.translationY = (-dp(act, 16)).toFloat()
                        wrap.animate().alpha(1f).translationY(0f).setDuration(260)
                            .setInterpolator(OvershootInterpolator(1.08f)).withLayer().start()
                    }
                    syncViews(act, pill, exp, cur)
                }
                TICK.postDelayed(this, 180)
            }
        }
        TICK.post(sync)
    }

    private fun expandViews(pill: View, exp: View, backdrop: View?) {
        if (exp.visibility == View.VISIBLE) return
        backdrop?.visibility = View.VISIBLE
        pill.visibility = View.GONE
        exp.visibility = View.VISIBLE
        exp.scaleX = 0.84f
        exp.scaleY = 0.76f
        exp.alpha = 0f
        exp.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(270)
            .setInterpolator(OvershootInterpolator(1.08f)).withLayer().start()
    }

    private fun collapseViews(pill: View, exp: View, backdrop: View?) {
        if (exp.visibility != View.VISIBLE) return
        backdrop?.visibility = View.GONE
        exp.animate().scaleX(0.84f).scaleY(0.76f).alpha(0f).setDuration(170)
            .setInterpolator(IOS_EASE).withEndAction {
                exp.visibility = View.GONE
                pill.visibility = View.VISIBLE
                pill.scaleX = 0.92f
                pill.scaleY = 0.92f
                pill.alpha = 0f
                pill.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220)
                    .setInterpolator(OvershootInterpolator(1.10f)).withLayer().start()
            }.start()
    }

    // ---------- MODE COMPACT: kapsul tipis + cover bulat + lirik live + wave ----------
    private fun buildCompactPill(ctx: Context): LinearLayout {
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 8), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5))
            background = glassSurface(ctx, 999, 0xCC12141B.toInt(), 0x42FFFFFF)
            elevation = dp(ctx, 10).toFloat()
        }

        val pArt = ImageView(ctx).apply {
            tag = "p_art"
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = round(ctx, 999)
        }
        pill.addView(pArt, LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)))

        val pTitle = TextView(ctx).apply {
            tag = "p_title"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(ctx, 96)
            setPadding(dp(ctx, 8), 0, dp(ctx, 6), 0)
        }
        pill.addView(pTitle)

        val pDot = View(ctx).apply {
            tag = "p_dot"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x66FFFFFF)
            }
            visibility = View.GONE
        }
        val dlp = LinearLayout.LayoutParams(dp(ctx, 3), dp(ctx, 3)).apply { rightMargin = dp(ctx, 6) }
        pill.addView(pDot, dlp)

        val pLyric = LyricTickerView(ctx).apply {
            tag = "p_lyric"
            visibility = View.GONE
        }
        val lrp = LinearLayout.LayoutParams(dp(ctx, 136), dp(ctx, 18)).apply { rightMargin = dp(ctx, 8) }
        pill.addView(pLyric, lrp)

        val pWave = WaveView(ctx, 5).apply { tag = "p_wave" }
        pill.addView(pWave, LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 14)))
        return pill
    }

    // ---------- MODE EXPANDED: kartu kaca cair + SeekBar interaktif + slider volume ----------
    private fun buildExpandedCard(ctx: Context, showOpenBtn: Boolean): LinearLayout {
        val exp = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 18), dp(ctx, 16), dp(ctx, 18), dp(ctx, 14))
            background = glassSurface(ctx, 28, 0xD615151B.toInt(), 0x48FFFFFF)
            elevation = dp(ctx, 18).toFloat()
        }

        // Baris 1: Cover bulat + Judul & Artis + Waveform kanan
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val eArt = ImageView(ctx).apply {
            tag = "e_art"
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = round(ctx, 12)
        }
        top.addView(eArt, LinearLayout.LayoutParams(dp(ctx, 46), dp(ctx, 46)))

        val meta = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 12), 0, dp(ctx, 8), 0)
        }

        val eTitle = TextView(ctx).apply {
            tag = "e_title"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }

        val eArtist = TextView(ctx).apply {
            tag = "e_artist"
            setTextColor(0xB8FFFFFF.toInt())
            textSize = 12f
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        meta.addView(eTitle)
        meta.addView(eArtist)
        top.addView(meta, LinearLayout.LayoutParams(0, -2, 1f))

        val eWave = WaveView(ctx, 6).apply { tag = "e_wave" }
        top.addView(eWave, LinearLayout.LayoutParams(dp(ctx, 26), dp(ctx, 18)))
        exp.addView(top)

        // Baris 2: Waktu berjalan + SeekBar interaktif + Sisa waktu
        val progRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prp = LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(ctx, 14)
            bottomMargin = dp(ctx, 10)
        }

        val tCur = TextView(ctx).apply {
            tag = "t_cur"
            text = "0:00"
            setTextColor(0xA6FFFFFF.toInt())
            textSize = 10f
        }

        val tRem = TextView(ctx).apply {
            tag = "t_rem"
            text = "-0:00"
            setTextColor(0xA6FFFFFF.toInt())
            textSize = 10f
        }

        val progBar = SeekBar(ctx).apply {
            tag = "prog_bar"
            max = 1000
            progress = 0
            splitTrack = false
            thumb = null
            setPadding(0, dp(ctx, 7), 0, dp(ctx, 7))
            progressDrawable = thinWhiteTrack(ctx)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = Math.max(0, sb.max)
                        tCur.text = fmtTime(progress)
                        tRem.text = "-${fmtTime(Math.max(0, dur - progress))}"
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {
                    isSeeking = true
                }

                override fun onStopTrackingTouch(sb: SeekBar) {
                    isSeeking = false
                    if (sb.max > 0) {
                        MusicService.send(ctx, "seek", sb.progress)
                    }
                }
            })
        }

        val pbp = LinearLayout.LayoutParams(0, dp(ctx, 20), 1f).apply {
            leftMargin = dp(ctx, 8)
            rightMargin = dp(ctx, 8)
        }

        progRow.addView(tCur)
        progRow.addView(progBar, pbp)
        progRow.addView(tRem)
        exp.addView(progRow, prp)

        // Baris 3: Kontrol Prev / Play-Pause / Next (+ ikon buka pemutar di kanan)
        val ctrlRow = FrameLayout(ctx)
        val centerCtrl = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val ePrev = ImageView(ctx).apply {
            setImageDrawable(Ic("prev"))
            setColorFilter(0xFFFFFFFF.toInt())
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            setOnClickListener {
                Sfx.click()
                MusicService.send(ctx, "prev", 0)
            }
        }
        Fx.press(ePrev)

        val ePlay = ImageView(ctx).apply {
            tag = "e_play"
            setColorFilter(0xFFFFFFFF.toInt())
            setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6))
            setOnClickListener {
                Sfx.click()
                MusicService.send(ctx, "toggle", 0)
            }
        }
        Fx.press(ePlay)

        val eNext = ImageView(ctx).apply {
            setImageDrawable(Ic("next"))
            setColorFilter(0xFFFFFFFF.toInt())
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            setOnClickListener {
                Sfx.click()
                MusicService.send(ctx, "next", 0)
            }
        }
        Fx.press(eNext)

        centerCtrl.addView(ePrev, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 40)))
        val playLp = LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 44)).apply {
            leftMargin = dp(ctx, 12)
            rightMargin = dp(ctx, 12)
        }
        centerCtrl.addView(ePlay, playLp)
        centerCtrl.addView(eNext, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 40)))
        ctrlRow.addView(centerCtrl, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val eRep = TextView(ctx).apply {
            tag = "rep_btn"
            text = "1x"
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0x99FFFFFF.toInt())
            setOnClickListener {
                Sfx.click()
                MusicService.toggleRepeatOne()
                setTextColor(if (MusicService.repeatOne) 0xFFFFFFFF.toInt() else 0x66FFFFFF)
                background = if (MusicService.repeatOne) activeFill(ctx, 99) else null
            }
        }
        Fx.press(eRep)
        ctrlRow.addView(eRep, FrameLayout.LayoutParams(dp(ctx, 30), dp(ctx, 24), Gravity.START or Gravity.CENTER_VERTICAL))

        if (showOpenBtn) {
            val eOpen = ImageView(ctx).apply {
                tag = "open_btn"
                setImageDrawable(Ic("music"))
                setColorFilter(0xCCFFFFFF.toInt())
                setPadding(dp(ctx, 7), dp(ctx, 7), dp(ctx, 7), dp(ctx, 7))
            }
            Fx.press(eOpen)
            ctrlRow.addView(eOpen, FrameLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32), Gravity.END or Gravity.CENTER_VERTICAL))
        }
        exp.addView(ctrlRow, LinearLayout.LayoutParams(-1, -2))

        // Baris 4: Slider Volume asli (STREAM_MUSIC)
        val volRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val vrp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 10) }

        val vLow = TextView(ctx).apply {
            text = "−"
            setTextColor(0x99FFFFFF.toInt())
            textSize = 14f
            setPadding(dp(ctx, 2), 0, dp(ctx, 6), 0)
        }

        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val maxVol = if (am != null) Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) else 15
        val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 10

        val volBar = SeekBar(ctx).apply {
            tag = "vol_bar"
            max = maxVol
            progress = curVol
            splitTrack = false
            thumb = null
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 6))
            progressDrawable = thinWhiteTrack(ctx)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser && am != null) {
                        try {
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                        } catch (_: Exception) {
                        }
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }

        val vHi = TextView(ctx).apply {
            text = "+"
            setTextColor(0x99FFFFFF.toInt())
            textSize = 14f
            setPadding(dp(ctx, 6), 0, dp(ctx, 2), 0)
        }

        volRow.addView(vLow)
        volRow.addView(volBar, LinearLayout.LayoutParams(0, dp(ctx, 18), 1f))
        volRow.addView(vHi)
        exp.addView(volRow, vrp)

        return exp
    }

    private fun thinWhiteTrack(ctx: Context): Drawable {
        val bg = solid(ctx, 0x33FFFFFF, 3)
        val fill = solid(ctx, 0xEEFFFFFF.toInt(), 3)
        val clip = ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf<Drawable>(bg, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun syncViews(ctx: Context, pill: LinearLayout, exp: LinearLayout, cur: OnlineMusic.Track) {
        val pTitle = pill.findViewWithTag<TextView>("p_title")
        val pDot = pill.findViewWithTag<View>("p_dot")
        val pLyric = pill.findViewWithTag<LyricTickerView>("p_lyric")
        val pArt = pill.findViewWithTag<ImageView>("p_art")
        val pWave = pill.findViewWithTag<WaveView>("p_wave")

        val eTitle = exp.findViewWithTag<TextView>("e_title")
        val eArtist = exp.findViewWithTag<TextView>("e_artist")
        val ePlay = exp.findViewWithTag<ImageView>("e_play")
        val eArt = exp.findViewWithTag<ImageView>("e_art")
        val eWave = exp.findViewWithTag<WaveView>("e_wave")
        val progBar = exp.findViewWithTag<SeekBar>("prog_bar")
        val tCur = exp.findViewWithTag<TextView>("t_cur")
        val tRem = exp.findViewWithTag<TextView>("t_rem")
        val volBar = exp.findViewWithTag<SeekBar>("vol_bar")

        val tKey = "${cur.id ?: ""}|${cur.title ?: ""}|${cur.artist ?: ""}"
        if (tKey != lyricTrackKey) {
            lyricTrackKey = tKey
            cachedLyrics = ArrayList()
            lyricRetries = 0
            lyricLastTryMs = 0L
        }
        val nowMs = System.currentTimeMillis()
        if (cachedLyrics.isEmpty() && !lyricFetching && lyricRetries < 3 && (nowMs - lyricLastTryMs > 4000L)) {
            lyricFetching = true
            lyricLastTryMs = nowMs
            lyricRetries++
            val ft = cur.title
            val fa = cur.artist
            val fk = tKey
            EXEC.execute {
                var res: List<OnlineMusic.LyricLine>? = null
                try {
                    res = OnlineMusic.fetchLyrics(ft, fa)
                } catch (_: Throwable) {
                }
                val finalRes = res
                TICK.post {
                    if (fk == lyricTrackKey && !finalRes.isNullOrEmpty()) {
                        cachedLyrics = finalRes
                    }
                    lyricFetching = false
                }
            }
        }
        var activeLyric = ""
        val curPosNow = MusicService.currentPosMs()
        if (cachedLyrics.isNotEmpty()) {
            var activeLine: String? = null
            for (ll in cachedLyrics) {
                if (ll.timeMs <= curPosNow + 1000) activeLine = ll.text
                else break
            }
            if (!activeLine.isNullOrBlank()) {
                activeLyric = activeLine.trim()
            }
        }
        if (pTitle != null) {
            val tStr = cur.title ?: ""
            if (tStr != pTitle.text.toString()) {
                pTitle.text = tStr
            }
        }
        if (pLyric != null && pDot != null) {
            pLyric.setTrackKey(tKey)
            pLyric.setPlaying(MusicService.isPlaying)
            if (activeLyric.isEmpty() && !pLyric.hasText()) {
                pDot.visibility = View.GONE
                pLyric.visibility = View.GONE
            } else {
                pDot.visibility = View.VISIBLE
                if (pLyric.visibility != View.VISIBLE) {
                    pLyric.visibility = View.VISIBLE
                }
                if (activeLyric.isNotEmpty()) {
                    pLyric.pushLine(activeLyric)
                }
            }
        }
        eTitle?.text = cur.title
        eArtist?.text = if (MusicService.isLoading) "Loading..." else cur.artist
        ePlay?.setImageDrawable(Ic(if (MusicService.isPlaying) "pause" else "playfill"))
        pWave?.setActive(MusicService.isPlaying)
        eWave?.setActive(MusicService.isPlaying)
        exp.findViewWithTag<TextView>("rep_btn")?.let { eRep ->
            eRep.setTextColor(if (MusicService.repeatOne) 0xFFFFFFFF.toInt() else 0x66FFFFFF)
            eRep.background = if (MusicService.repeatOne) activeFill(ctx, 99) else null
        }

        val key = cur.thumbUrl ?: ""
        val prevKey = if (pArt != null) ART_KEYS[pArt] else null
        if (pArt != null && key != prevKey) {
            ART_KEYS[pArt] = key
            val bmp = OnlineMusic.THUMB_CACHE.get(key)
            if (bmp != null) {
                pArt.setImageBitmap(bmp)
                eArt?.setImageBitmap(bmp)
                updateTintAsync(ctx, pill, exp, key, bmp)
            } else if (key.isNotEmpty()) {
                EXEC.execute {
                    val b = OnlineMusic.fetchThumb(key)
                    if (b != null) TICK.post {
                        if (key == ART_KEYS[pArt]) {
                            pArt.setImageBitmap(b)
                            eArt?.setImageBitmap(b)
                            updateTintAsync(ctx, pill, exp, key, b)
                        }
                    }
                }
            } else {
                currentTintColor = 0x12141B
                applyTint(ctx, pill, exp, currentTintColor)
            }
        } else if (key.isNotEmpty() && key == appliedTintKey && pill.tag == null) {
            applyTint(ctx, pill, exp, currentTintColor)
            pill.tag = key
        }

        val dur = MusicService.currentDurMs()
        val pos = MusicService.currentPosMs()
        if (!isSeeking && (progBar == null || !progBar.isPressed)) {
            if (progBar != null) {
                progBar.max = Math.max(1, dur)
                progBar.progress = Math.min(Math.max(0, pos), Math.max(1, dur))
            }
            tCur?.text = fmtTime(pos)
            tRem?.text = "-${fmtTime(Math.max(0, dur - pos))}"
        }
        if (volBar != null && !volBar.isPressed) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) volBar.progress = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
    }

    private fun updateTintAsync(ctx: Context, pill: LinearLayout, exp: LinearLayout, key: String, bmp: Bitmap) {
        val cached = TINT_CACHE[key]
        if (cached != null) {
            appliedTintKey = key
            currentTintColor = cached
            applyTint(ctx, pill, exp, cached)
            pill.tag = key
            return
        }
        EXEC.execute {
            val tint = computeDominantTint(bmp)
            TICK.post {
                TINT_CACHE[key] = tint
                appliedTintKey = key
                currentTintColor = tint
                applyTint(ctx, pill, exp, tint)
                pill.tag = key
            }
        }
    }

    private fun glassSurface(ctx: Context, radDp: Int, fill: Int, @Suppress("UNUSED_PARAMETER") stroke: Int): android.graphics.drawable.Drawable =
        Lq.glass(
            dp(ctx, radDp).toFloat(), ctx.resources.displayMetrics.density, 0,
            (fill and 0x00FFFFFF) or 0xEE000000.toInt()
        )

    /** Trek dan isi bilah progres (indikator, bukan permukaan). */
    private fun solid(ctx: Context, fill: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(ctx, radDp).toFloat()
    }

    private fun activeFill(ctx: Context, radDp: Int): android.graphics.drawable.Drawable =
        Lq.glass(dp(ctx, radDp).toFloat(), ctx.resources.displayMetrics.density, 1)

    private fun round(ctx: Context, radDp: Int): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            o.setRoundRect(0, 0, v.width, v.height, dp(ctx, radDp).toFloat())
        }
    }

    /** Animasi gelombang suara (equalizer) putih halus di sisi kanan Dynamic Island. */
    private class WaveView(ctx: Context, private val bars: Int) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFFFF.toInt() }
        private val rf = RectF()
        private var active = true
        private var t = 0f
        private val va: ValueAnimator

        init {
            va = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
                duration = 1400
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { a ->
                    t = a.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun setActive(a: Boolean) {
            active = a
            invalidate()
        }

        override fun onDetachedFromWindow() {
            va.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val gap = w / (bars * 2f)
            val bw = gap
            val total = bars * bw + (bars - 1) * gap
            var x = (w - total) / 2f
            val cy = h / 2f
            for (i in 0 until bars) {
                val frac = if (active) (0.28f + 0.68f * Math.abs(Math.sin((t + i * 0.85f).toDouble()).toFloat())) else 0.22f
                val bh = h * frac
                rf.set(x, cy - bh / 2f, x + bw, cy + bh / 2f)
                c.drawRoundRect(rf, bw / 2f, bw / 2f, p)
                x += bw + gap
            }
        }
    }

    /** Ticker lirik 120fps tersinkron real-time: masuk tepat saat vokal, transisi silang halus, dan scroll mulus untuk baris panjang. */
    private class LyricTickerView(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fadePx: Float
        private val density: Float
        private var trackKey = ""
        private var curLine = ""
        private var prevLine = ""
        private var curWidth = 0f
        private var prevWidth = 0f
        private var curScrollX = 0f
        private var prevScrollX = 0f
        private var transition = 1f // 0 -> 1
        private var lastFrameMs = 0L
        private var lineStartMs = 0L
        private var playing = true
        private var fadePaint: Paint? = null
        private var lastW = -1

        init {
            density = ctx.resources.displayMetrics.density
            val sp = ctx.resources.displayMetrics.scaledDensity
            paint.color = 0xE2FFFFFF.toInt()
            paint.textSize = 11f * sp
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            outPaint.set(paint)
            fadePx = 10f * density
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        fun setTrackKey(key: String?) {
            val k = key ?: ""
            if (k != trackKey) {
                trackKey = k
                curLine = ""
                prevLine = ""
                curWidth = 0f
                prevWidth = 0f
                curScrollX = 0f
                prevScrollX = 0f
                transition = 1f
                lastFrameMs = 0L
                lineStartMs = 0L
                invalidate()
            }
        }

        fun setPlaying(p: Boolean) {
            if (playing != p) {
                playing = p
                lastFrameMs = 0L
                if (p) postInvalidateOnAnimation()
            }
        }

        fun hasText(): Boolean = curLine.isNotEmpty()

        fun pushLine(line: String?) {
            if (line == null) return
            val clean = line.trim()
            if (clean.isEmpty() || clean == curLine) return
            prevLine = curLine
            prevWidth = curWidth
            prevScrollX = curScrollX
            curLine = clean
            curWidth = paint.measureText(clean)
            curScrollX = 0f
            transition = if (prevLine.isEmpty()) 0.25f else 0f
            lineStartMs = SystemClock.uptimeMillis()
            lastFrameMs = lineStartMs
            postInvalidateOnAnimation()
        }

        override fun onDraw(c: Canvas) {
            val w = width
            val h = height
            if (w <= 0 || h <= 0 || (curLine.isEmpty() && prevLine.isEmpty())) return

            val now = SystemClock.uptimeMillis()
            val dt = if (playing && lastFrameMs > 0L) Math.min(0.05f, (now - lastFrameMs) / 1000f) else 0f
            lastFrameMs = if (playing) now else 0L

            var animating = false
            if (transition < 1f) {
                transition = Math.min(1f, transition + if (dt > 0f) dt / 0.24f else 0.04f)
                animating = true
            }
            val ease = 1f - Math.pow((1f - transition).toDouble(), 3.0).toFloat()

            // Jika baris lebih lebar dari kotak, gulir halus ke kiri mulai 250ms setelah muncul
            val overflow = curWidth - (w - 6f * density)
            if (playing && overflow > 2f && (now - lineStartMs > 250L)) {
                val speed = Math.max(28f * density, Math.min(68f * density, overflow / 3.0f))
                if (curScrollX < overflow) {
                    curScrollX = Math.min(overflow, curScrollX + speed * dt)
                    animating = true
                }
            }

            val save = c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
            val fm = paint.fontMetrics
            val baseY = (h - fm.ascent - fm.descent) / 2f

            // Baris lama keluar lembut ke kiri sambil memudar
            if (prevLine.isNotEmpty() && transition < 1f) {
                outPaint.alpha = Math.round(226 * (1f - ease))
                val px = -prevScrollX - (14f * density * ease)
                c.drawText(prevLine, px, baseY, outPaint)
            }

            // Baris baru masuk tepat pada ketukan vokal dari kanan dekat tepi kiri
            if (curLine.isNotEmpty()) {
                paint.alpha = Math.round(226 * ease)
                val enterOffset = (16f * density) * (1f - ease)
                val cx = -curScrollX + enterOffset
                c.drawText(curLine, cx, baseY, paint)
            }

            // Fade halus hanya di tepi kanan (dan tipis di kiri) agar tetap terbaca instan
            var fp = fadePaint
            if (fp == null || lastW != w) {
                lastW = w
                val fL = Math.min(0.05f, (fadePx * 0.4f) / Math.max(1f, w.toFloat()))
                val fR = 1f - Math.min(0.14f, fadePx / Math.max(1f, w.toFloat()))
                fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    shader = LinearGradient(
                        0f, 0f, w.toFloat(), 0f,
                        intArrayOf(0x00FFFFFF, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00FFFFFF),
                        floatArrayOf(0f, fL, fR, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                fadePaint = fp
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fp)
            c.restoreToCount(save)

            if (animating || (playing && overflow > 2f && curScrollX < overflow)) {
                postInvalidateOnAnimation()
            }
        }
    }
}
