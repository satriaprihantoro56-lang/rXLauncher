package nsun5.port.launcher.ui.components

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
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
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import nsun5.port.launcher.music.MusicService
import nsun5.port.launcher.music.OnlineMusic
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * In-app Dynamic Island faithfully modeled on the original NSUN5 DynamicIsland.kt:
 * - Zero overlay permission (lives inside MainActivity's root FrameLayout).
 * - Zero emojis (pure Canvas vector icons + animated waveform bars).
 * - Dominant album-art color tinting with dark frosted-glass surface & hairline border.
 * - Live synced lyrics: scrolling ticker in compact pill + prev/active/next lyric preview in expanded card.
 * - Tap outside (via full-screen backdrop) or swipe up to smoothly collapse at 120fps.
 */
@SuppressLint("ClickableViewAccessibility")
class DynamicIslandView(
    context: Context,
    private val backdrop: View?,
    private val onOpenMusic: () -> Unit,
    private val onMusicAction: () -> Unit,
) : FrameLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor()
    private val tintCache = HashMap<String, Int>()

    private val compactPill: LinearLayout
    private val pillArt: ImageView
    private val pillTitle: TextView
    private val pillDot: View
    private val pillLyric: LyricTickerView
    private val pillWave: WaveBarsView

    private val expandedCard: LinearLayout
    private val expArt: ImageView
    private val expTitle: TextView
    private val expArtist: TextView
    private val expWave: WaveBarsView
    private val lyricBox: LinearLayout
    private val lyricPrev: TextView
    private val lyricActive: TextView
    private val lyricNext: TextView
    private val progBar: SeekBar
    private val tCur: TextView
    private val tRem: TextView
    private val btnPrev: FrameLayout
    private val btnPlay: FrameLayout
    private val playIcon: MediaVectorIconView
    private val btnNext: FrameLayout
    private val btnRepeat: TextView
    private val btnOpen: FrameLayout
    private val volBar: SeekBar

    private var currentTintRgb = 0x12141B
    private var appliedTintKey = ""
    private var lastArtKey = ""
    private var expanded = false
    private var isSeeking = false

    private var lyricTrackKey = ""
    private var cachedLyrics: List<OnlineMusic.LyricLine> = emptyList()
    private var lyricFetching = false
    private var lyricLastTryMs = 0L
    private var lyricRetries = 0
    private var lastActiveLyricIdx = -1

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            syncStateInternal()
            handler.postDelayed(this, 180L)
        }
    }

    init {
        visibility = View.GONE
        clipChildren = false
        clipToPadding = false

        // --- Compact Pill ---
        compactPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(5), context.dp(10), context.dp(5))
            elevation = context.dpF(10f)
            background = buildGlassBg(999f, 0xE612141B.toInt(), 0x38FFFFFF)
        }

        pillArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = roundOutline(999f)
            setBackgroundColor(0x28FFFFFF)
        }
        compactPill.addView(pillArt, LinearLayout.LayoutParams(context.dp(24), context.dp(24)))

        pillTitle = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = context.dp(108)
            setPadding(context.dp(8), 0, context.dp(6), 0)
        }
        compactPill.addView(pillTitle)

        pillDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x70FFFFFF)
            }
            visibility = View.GONE
        }
        compactPill.addView(
            pillDot,
            LinearLayout.LayoutParams(context.dp(3), context.dp(3)).apply {
                marginEnd = context.dp(6)
            },
        )

        pillLyric = LyricTickerView(context).apply {
            visibility = View.GONE
        }
        compactPill.addView(
            pillLyric,
            LinearLayout.LayoutParams(context.dp(138), context.dp(18)).apply {
                marginEnd = context.dp(8)
            },
        )

        pillWave = WaveBarsView(context, 5)
        compactPill.addView(pillWave, LinearLayout.LayoutParams(context.dp(20), context.dp(14)))

        attachPillGestures(compactPill)
        addView(compactPill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))

        // --- Expanded Card ---
        val cardW = min(context.resources.displayMetrics.widthPixels - context.dp(28), context.dp(348))
        expandedCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(12))
            elevation = context.dpF(18f)
            background = buildGlassBg(26f, 0xEE14161D.toInt(), 0x42FFFFFF)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }

        // Top row: album art + meta + waveform
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        expArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = roundOutline(12f)
            setBackgroundColor(0x28FFFFFF)
        }
        topRow.addView(expArt, LinearLayout.LayoutParams(context.dp(46), context.dp(46)))

        val meta = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(12), 0, context.dp(8), 0)
        }
        expTitle = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 14.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        expArtist = TextView(context).apply {
            setTextColor(0xB8FFFFFF.toInt())
            textSize = 12f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        meta.addView(expTitle)
        meta.addView(expArtist)
        topRow.addView(meta, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        expWave = WaveBarsView(context, 6)
        topRow.addView(expWave, LinearLayout.LayoutParams(context.dp(26), context.dp(18)))
        expandedCard.addView(topRow)

        // Live synced lyrics panel right inside the expanded Dynamic Island
        lyricBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(context.dp(10), context.dp(7), context.dp(10), context.dp(7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(12f)
                setColor(0x22FFFFFF)
                setStroke(context.dp(1), 0x1EFFFFFF)
            }
            visibility = View.GONE
        }
        lyricPrev = TextView(context).apply {
            setTextColor(0x66FFFFFF)
            textSize = 10.5f
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        lyricActive = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        lyricNext = TextView(context).apply {
            setTextColor(0x66FFFFFF)
            textSize = 10.5f
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        lyricBox.addView(lyricPrev, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        lyricBox.addView(
            lyricActive,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(2)
                bottomMargin = context.dp(2)
            },
        )
        lyricBox.addView(lyricNext, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        expandedCard.addView(
            lyricBox,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(10)
            },
        )

        // Progress SeekBar row
        val progRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tCur = TextView(context).apply {
            text = "0:00"
            setTextColor(0xB0FFFFFF.toInt())
            textSize = 10f
        }
        tRem = TextView(context).apply {
            text = "-0:00"
            setTextColor(0xB0FFFFFF.toInt())
            textSize = 10f
        }
        progBar = SeekBar(context).apply {
            max = 1000
            progress = 0
            splitTrack = false
            thumb = null
            setPadding(0, context.dp(7), 0, context.dp(7))
            progressDrawable = thinWhiteTrack()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = max(0, sb.max)
                        tCur.text = fmtTime(progress)
                        tRem.text = "-${fmtTime(max(0, dur - progress))}"
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {
                    isSeeking = true
                }

                override fun onStopTrackingTouch(sb: SeekBar) {
                    isSeeking = false
                    if (sb.max > 0) {
                        MusicService.send(context, "seek", sb.progress)
                    }
                }
            })
        }
        progRow.addView(tCur)
        progRow.addView(
            progBar,
            LinearLayout.LayoutParams(0, context.dp(20), 1f).apply {
                marginStart = context.dp(8)
                marginEnd = context.dp(8)
            },
        )
        progRow.addView(tRem)
        expandedCard.addView(
            progRow,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(10)
                bottomMargin = context.dp(6)
            },
        )

        // Transport controls row
        val ctrlRow = FrameLayout(context)
        val centerCtrl = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        btnPrev = FrameLayout(context).apply {
            setOnClickListener {
                MusicService.send(context, "prev", 0)
                onMusicAction()
            }
            addView(
                MediaVectorIconView(context, MediaGlyph.PREV, Color.WHITE),
                LayoutParams(context.dp(22), context.dp(22), Gravity.CENTER),
            )
        }
        Motion.attachPressFeedback(btnPrev, 0.80f)

        playIcon = MediaVectorIconView(context, MediaGlyph.PLAY, Color.WHITE)
        btnPlay = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x28FFFFFF)
                setStroke(context.dp(1), 0x38FFFFFF)
            }
            setOnClickListener {
                MusicService.send(context, "toggle", 0)
                onMusicAction()
            }
            addView(playIcon, LayoutParams(context.dp(22), context.dp(22), Gravity.CENTER))
        }
        Motion.attachPressFeedback(btnPlay, 0.84f)

        btnNext = FrameLayout(context).apply {
            setOnClickListener {
                MusicService.send(context, "next", 0)
                onMusicAction()
            }
            addView(
                MediaVectorIconView(context, MediaGlyph.NEXT, Color.WHITE),
                LayoutParams(context.dp(22), context.dp(22), Gravity.CENTER),
            )
        }
        Motion.attachPressFeedback(btnNext, 0.80f)

        centerCtrl.addView(btnPrev, LinearLayout.LayoutParams(context.dp(44), context.dp(40)))
        centerCtrl.addView(
            btnPlay,
            LinearLayout.LayoutParams(context.dp(46), context.dp(46)).apply {
                marginStart = context.dp(12)
                marginEnd = context.dp(12)
            },
        )
        centerCtrl.addView(btnNext, LinearLayout.LayoutParams(context.dp(44), context.dp(40)))
        ctrlRow.addView(centerCtrl, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        btnRepeat = TextView(context).apply {
            text = "1x"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0x88FFFFFF.toInt())
            setOnClickListener {
                MusicService.toggleRepeatOne()
                updateRepeatBadge()
                Motion.popValue(this)
            }
        }
        Motion.attachPressFeedback(btnRepeat, 0.82f)
        ctrlRow.addView(btnRepeat, LayoutParams(context.dp(32), context.dp(24), Gravity.START or Gravity.CENTER_VERTICAL))

        btnOpen = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x1EFFFFFF)
            }
            setOnClickListener {
                collapse()
                onOpenMusic()
            }
            addView(
                MediaVectorIconView(context, MediaGlyph.QUEUE, 0xE6FFFFFF.toInt()),
                LayoutParams(context.dp(18), context.dp(18), Gravity.CENTER),
            )
        }
        Motion.attachPressFeedback(btnOpen, 0.82f)
        ctrlRow.addView(btnOpen, LayoutParams(context.dp(32), context.dp(32), Gravity.END or Gravity.CENTER_VERTICAL))
        expandedCard.addView(ctrlRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Volume slider row
        val volRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val vLow = TextView(context).apply {
            text = "-"
            setTextColor(0x99FFFFFF.toInt())
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(context.dp(2), 0, context.dp(8), 0)
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val maxVol = max(1, am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15)
        val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 10
        volBar = SeekBar(context).apply {
            max = maxVol
            progress = curVol
            splitTrack = false
            thumb = null
            setPadding(0, context.dp(6), 0, context.dp(6))
            progressDrawable = thinWhiteTrack()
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
        val vHi = TextView(context).apply {
            text = "+"
            setTextColor(0x99FFFFFF.toInt())
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(context.dp(8), 0, context.dp(2), 0)
        }
        volRow.addView(vLow)
        volRow.addView(volBar, LinearLayout.LayoutParams(0, context.dp(18), 1f))
        volRow.addView(vHi)
        expandedCard.addView(
            volRow,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(8)
            },
        )

        attachExpandedSwipeCollapse(expandedCard)
        addView(expandedCard, LayoutParams(cardW, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    fun isExpanded(): Boolean = expanded

    fun refreshTheme() {
        applyTint(currentTintRgb)
        updateRepeatBadge()
        if (lastActiveLyricIdx >= 0) {
            lyricActive.setTextColor(Colors.TextPrimary)
        }
    }

    fun syncState() {
        handler.post { syncStateInternal() }
    }

    fun expand() {
        if (expanded) return
        expanded = true
        backdrop?.let { bd ->
            bd.animate().cancel()
            bd.alpha = 0f
            bd.visibility = View.VISIBLE
            bd.postOnAnimation {
                bd.animate()
                    .alpha(1f)
                    .setDuration(240L)
                    .setInterpolator(Motion.FluidEaseOut)
                    .start()
            }
        }
        compactPill.animate().cancel()
        compactPill.visibility = View.GONE

        expandedCard.animate().cancel()
        expandedCard.visibility = View.VISIBLE
        expandedCard.scaleX = 0.80f
        expandedCard.scaleY = 0.70f
        expandedCard.translationY = -context.dpF(10f)
        expandedCard.alpha = 0f
        expandedCard.postOnAnimation {
            expandedCard.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .alpha(1f)
                .setDuration(320L)
                .setInterpolator(Motion.SoftSpring)
                .withLayer()
                .start()
        }
        syncStateInternal()
    }

    fun collapse() {
        if (!expanded) return
        expanded = false
        backdrop?.let { bd ->
            bd.animate().cancel()
            bd.animate()
                .alpha(0f)
                .setDuration(190L)
                .setInterpolator(Motion.FluidEaseInOut)
                .withEndAction {
                    if (!expanded) bd.visibility = View.GONE
                }
                .start()
        }
        expandedCard.animate().cancel()
        expandedCard.animate()
            .scaleX(0.82f)
            .scaleY(0.72f)
            .translationY(-context.dpF(10f))
            .alpha(0f)
            .setDuration(190L)
            .setInterpolator(Motion.FluidEaseInOut)
            .withLayer()
            .withEndAction {
                if (expanded) return@withEndAction
                expandedCard.visibility = View.GONE
                expandedCard.translationY = 0f
                compactPill.visibility = View.VISIBLE
                compactPill.scaleX = 0.90f
                compactPill.scaleY = 0.90f
                compactPill.alpha = 0f
                compactPill.postOnAnimation {
                    compactPill.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(250L)
                        .setInterpolator(Motion.SoftSpring)
                        .withLayer()
                        .start()
                }
            }
            .start()
    }

    private fun attachPillGestures(pill: View) {
        val swipeX = context.dpF(40f)
        val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var handled = false

        pill.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    handled = false
                    pill.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80L).start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!handled) {
                        if (abs(dx) < context.dpF(64f)) {
                            pill.translationX = dx * 0.35f
                        }
                        if (abs(dx) > swipeX && abs(dx) > abs(dy) * 1.2f) {
                            handled = true
                            MusicService.send(context, if (dx < 0) "next" else "prev", 0)
                            onMusicAction()
                            pill.animate()
                                .translationX(0f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(240L)
                                .setInterpolator(Motion.SoftSpring)
                                .withLayer()
                                .start()
                            return@setOnTouchListener true
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    pill.animate()
                        .translationX(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(Motion.SoftSpring)
                        .withLayer()
                        .start()
                    if (!handled) {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (abs(dx) < slop && abs(dy) < slop) {
                            expand()
                        }
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    pill.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(150L).start()
                    true
                }

                else -> false
            }
        }
    }

    private fun attachExpandedSwipeCollapse(card: View) {
        var downY = 0f
        var dragging = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

        card.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    dragging = false
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (!dragging && dy < -slop * 1.4f) {
                        dragging = true
                    }
                    if (dragging) {
                        card.translationY = (dy * 0.45f).coerceAtMost(0f)
                        true
                    } else {
                        false
                    }
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    val dy = e.rawY - downY
                    if (dragging && dy < -context.dpF(38f)) {
                        collapse()
                        dragging = false
                        true
                    } else if (dragging) {
                        card.animate()
                            .translationY(0f)
                            .setDuration(220L)
                            .setInterpolator(Motion.SoftSpring)
                            .start()
                        dragging = false
                        true
                    } else {
                        false
                    }
                }

                else -> false
            }
        }
    }

    private fun syncStateInternal() {
        val cur = MusicService.currentTrack()
        if (cur == null) {
            if (expanded) {
                expanded = false
                backdrop?.visibility = View.GONE
                expandedCard.visibility = View.GONE
                compactPill.visibility = View.VISIBLE
            }
            if (visibility == View.VISIBLE) {
                animate().cancel()
                animate()
                    .alpha(0f)
                    .translationY(-context.dpF(18f))
                    .setDuration(190L)
                    .setInterpolator(Motion.FluidEaseInOut)
                    .withEndAction {
                        if (MusicService.currentTrack() == null) visibility = View.GONE
                    }
                    .start()
            }
            return
        }

        if (visibility != View.VISIBLE) {
            alpha = 0f
            translationY = -context.dpF(18f)
            visibility = View.VISIBLE
            postOnAnimation {
                animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(300L)
                    .setInterpolator(Motion.SoftSpring)
                    .withLayer()
                    .start()
            }
        }

        val tKey = "${cur.id ?: ""}|${cur.title ?: ""}|${cur.artist ?: ""}"
        if (tKey != lyricTrackKey) {
            lyricTrackKey = tKey
            cachedLyrics = emptyList()
            lyricRetries = 0
            lyricLastTryMs = 0L
            lastActiveLyricIdx = -1
            pillLyric.setTrackKey(tKey)
        }

        val nowMs = System.currentTimeMillis()
        if (cachedLyrics.isEmpty() && !lyricFetching && lyricRetries < 3 && (nowMs - lyricLastTryMs > 4000L)) {
            lyricFetching = true
            lyricLastTryMs = nowMs
            lyricRetries++
            val ft = cur.title
            val fa = cur.artist
            val fk = tKey
            exec.execute {
                val res = try {
                    OnlineMusic.fetchLyrics(ft, fa)
                } catch (_: Throwable) {
                    null
                }
                handler.post {
                    if (fk == lyricTrackKey && !res.isNullOrEmpty()) {
                        cachedLyrics = res
                    }
                    lyricFetching = false
                }
            }
        }

        val posNow = MusicService.currentPosMs()
        var activeIdx = -1
        if (cachedLyrics.isNotEmpty()) {
            for (i in cachedLyrics.indices) {
                val ll = cachedLyrics[i]
                if (ll.timeMs < 0) {
                    if (activeIdx < 0) activeIdx = 0
                    break
                }
                if (ll.timeMs <= posNow + 800) {
                    activeIdx = i
                } else {
                    break
                }
            }
        }

        val activeText = if (activeIdx in cachedLyrics.indices) cachedLyrics[activeIdx].text.trim() else ""

        // Sync compact pill title + live lyric ticker
        val tStr = cur.title ?: ""
        if (pillTitle.text.toString() != tStr) {
            pillTitle.text = tStr
        }
        pillLyric.setPlaying(MusicService.isPlaying)
        if (activeText.isEmpty() && !pillLyric.hasText()) {
            pillDot.visibility = View.GONE
            pillLyric.visibility = View.GONE
        } else {
            pillDot.visibility = View.VISIBLE
            if (pillLyric.visibility != View.VISIBLE) {
                pillLyric.visibility = View.VISIBLE
            }
            if (activeText.isNotEmpty()) {
                pillLyric.pushLine(activeText)
            }
        }

        // Sync expanded card lyrics preview (prev / active / next)
        if (cachedLyrics.isNotEmpty() && activeIdx >= 0) {
            lyricBox.visibility = View.VISIBLE
            if (activeIdx != lastActiveLyricIdx) {
                lastActiveLyricIdx = activeIdx
                val prevTxt = if (activeIdx - 1 in cachedLyrics.indices) cachedLyrics[activeIdx - 1].text.trim() else ""
                val nextTxt = if (activeIdx + 1 in cachedLyrics.indices) cachedLyrics[activeIdx + 1].text.trim() else ""
                lyricPrev.text = prevTxt
                lyricPrev.visibility = if (prevTxt.isNotEmpty()) View.VISIBLE else View.GONE
                lyricActive.text = activeText
                lyricActive.setTextColor(Colors.AccentValueCyan)
                lyricNext.text = nextTxt
                lyricNext.visibility = if (nextTxt.isNotEmpty()) View.VISIBLE else View.GONE
                lyricActive.animate().cancel()
                lyricActive.alpha = 0.25f
                lyricActive.translationY = context.dpF(4f)
                lyricActive.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .setInterpolator(Motion.FluidEaseOut)
                    .start()
            }
        } else if (lyricFetching) {
            lyricBox.visibility = View.VISIBLE
            lyricPrev.visibility = View.GONE
            lyricNext.visibility = View.GONE
            lyricActive.text = "Memuat lirik..."
            lyricActive.setTextColor(0x99FFFFFF.toInt())
        } else {
            lyricBox.visibility = View.GONE
        }

        // Sync metadata & controls
        expTitle.text = cur.title ?: ""
        expArtist.text = if (MusicService.isLoading) "Memuat..." else (cur.artist ?: "")
        playIcon.setGlyph(if (MusicService.isPlaying) MediaGlyph.PAUSE else MediaGlyph.PLAY)
        pillWave.setActive(MusicService.isPlaying)
        expWave.setActive(MusicService.isPlaying)
        updateRepeatBadge()

        // Album art & dynamic tint
        val key = cur.thumbUrl ?: ""
        if (key != lastArtKey) {
            lastArtKey = key
            val cached = if (key.isNotEmpty()) OnlineMusic.THUMB_CACHE.get(key) else null
            if (cached != null) {
                pillArt.setImageBitmap(cached)
                expArt.setImageBitmap(cached)
                updateTintAsync(key, cached)
            } else if (key.isNotEmpty()) {
                exec.execute {
                    val bmp = OnlineMusic.fetchThumb(key)
                    if (bmp != null) {
                        handler.post {
                            if (key == lastArtKey) {
                                pillArt.setImageBitmap(bmp)
                                expArt.setImageBitmap(bmp)
                                updateTintAsync(key, bmp)
                            }
                        }
                    }
                }
            } else {
                pillArt.setImageDrawable(null)
                expArt.setImageDrawable(null)
                currentTintRgb = 0x12141B
                applyTint(currentTintRgb)
            }
        } else if (key.isNotEmpty() && key == appliedTintKey) {
            // Keep tint synced
        }

        val dur = MusicService.currentDurMs()
        if (!isSeeking && !progBar.isPressed) {
            progBar.max = max(1, dur)
            progBar.progress = min(max(0, posNow), max(1, dur))
            tCur.text = fmtTime(posNow)
            tRem.text = "-${fmtTime(max(0, dur - posNow))}"
        }
        if (!volBar.isPressed) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) volBar.progress = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
    }

    private fun updateRepeatBadge() {
        val active = MusicService.repeatOne
        btnRepeat.setTextColor(if (active) Color.WHITE else 0x7AFFFFFF)
        btnRepeat.background = if (active) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(99f)
                setColor(Colors.withAlpha(Colors.AccentTabUnderline, 0.72f))
            }
        } else {
            null
        }
    }

    private fun updateTintAsync(key: String, bmp: Bitmap) {
        val cached = tintCache[key]
        if (cached != null) {
            appliedTintKey = key
            currentTintRgb = cached
            applyTint(cached)
            return
        }
        exec.execute {
            val tint = computeDominantTint(bmp)
            handler.post {
                tintCache[key] = tint
                appliedTintKey = key
                currentTintRgb = tint
                applyTint(tint)
            }
        }
    }

    private fun applyTint(rgb: Int) {
        val pillColor = (0xE6 shl 24) or (rgb and 0x00FFFFFF)
        val expRgb = blendRgb(0x14161D, rgb, 0.58f)
        val expColor = (0xEE shl 24) or (expRgb and 0x00FFFFFF)
        compactPill.background = buildGlassBg(999f, pillColor, 0x3DFFFFFF)
        expandedCard.background = buildGlassBg(26f, expColor, 0x45FFFFFF)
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
            hsv[1] = min(hsv[1], 0.50f)
            hsv[2] = min(hsv[2], 0.36f)
            val muted = Color.HSVToColor(hsv)
            blendRgb(0x12141B, muted, 0.45f)
        } catch (_: Throwable) {
            0x12141B
        }
    }

    private fun blendRgb(base: Int, overlay: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(base) * inv + Color.red(overlay) * ratio).roundToInt()
        val g = (Color.green(base) * inv + Color.green(overlay) * ratio).roundToInt()
        val b = (Color.blue(base) * inv + Color.blue(overlay) * ratio).roundToInt()
        return (r shl 16) or (g shl 8) or b
    }

    private fun buildGlassBg(radDp: Float, fillColor: Int, strokeColor: Int): Drawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(radDp)
            setColor(fillColor)
            setStroke(context.dp(1), strokeColor)
        }
    }

    private fun thinWhiteTrack(): Drawable {
        val bg = GradientDrawable().apply {
            setColor(0x38FFFFFF)
            cornerRadius = context.dpF(3f)
        }
        val fill = GradientDrawable().apply {
            setColor(0xEEFFFFFF.toInt())
            cornerRadius = context.dpF(3f)
        }
        val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf<Drawable>(bg, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun roundOutline(radDp: Float): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            o.setRoundRect(0, 0, v.width, v.height, context.dpF(radDp))
        }
    }

    private fun fmtTime(msRaw: Int): String {
        val sec = max(0, msRaw) / 1000
        return "${sec / 60}:${if (sec % 60 < 10) "0" else ""}${sec % 60}"
    }

    private class WaveBarsView(context: Context, private val bars: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFFFF.toInt() }
        private val rf = RectF()
        private var active = false
        private var phase = 0f
        private val va: ValueAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { a ->
                phase = a.animatedValue as Float
                if (active) invalidate()
            }
            start()
        }

        fun setActive(a: Boolean) {
            if (active != a) {
                active = a
                invalidate()
            }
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
                val frac = if (active) {
                    0.26f + 0.70f * abs(sin((phase + i * 0.85f).toDouble()).toFloat())
                } else {
                    0.22f
                }
                val bh = h * frac
                rf.set(x, cy - bh / 2f, x + bw, cy + bh / 2f)
                c.drawRoundRect(rf, bw / 2f, bw / 2f, paint)
                x += bw + gap
            }
        }
    }

    /**
     * Smooth scrolling single-line synced lyric ticker inside the compact Dynamic Island pill.
     */
    private class LyricTickerView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val density = context.resources.displayMetrics.density
        private val fadePx = 10f * density
        private var trackKey = ""
        private var curLine = ""
        private var prevLine = ""
        private var curWidth = 0f
        private var curScrollX = 0f
        private var prevScrollX = 0f
        private var transition = 1f
        private var lastFrameMs = 0L
        private var lineStartMs = 0L
        private var playing = true
        private var fadePaint: Paint? = null
        private var lastW = -1

        init {
            val sp = context.resources.displayMetrics.scaledDensity
            paint.color = 0xE2FFFFFF.toInt()
            paint.textSize = 11f * sp
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            outPaint.set(paint)
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        fun setTrackKey(key: String) {
            if (key != trackKey) {
                trackKey = key
                curLine = ""
                prevLine = ""
                curWidth = 0f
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

        fun pushLine(line: String) {
            val clean = line.trim()
            if (clean.isEmpty() || clean == curLine) return
            prevLine = curLine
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
            val dt = if (playing && lastFrameMs > 0L) min(0.05f, (now - lastFrameMs) / 1000f) else 0f
            lastFrameMs = if (playing) now else 0L

            var animating = false
            if (transition < 1f) {
                transition = min(1f, transition + if (dt > 0f) dt / 0.24f else 0.04f)
                animating = true
            }
            val ease = 1f - (1f - transition).toDouble().pow(3.0).toFloat()

            val overflow = curWidth - (w - 6f * density)
            if (playing && overflow > 2f && (now - lineStartMs > 250L)) {
                val speed = max(28f * density, min(68f * density, overflow / 3.0f))
                if (curScrollX < overflow) {
                    curScrollX = min(overflow, curScrollX + speed * dt)
                    animating = true
                }
            }

            val save = c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
            val fm = paint.fontMetrics
            val baseY = (h - fm.ascent - fm.descent) / 2f

            if (prevLine.isNotEmpty() && transition < 1f) {
                outPaint.alpha = (226 * (1f - ease)).roundToInt()
                val px = -prevScrollX - (14f * density * ease)
                c.drawText(prevLine, px, baseY, outPaint)
            }

            if (curLine.isNotEmpty()) {
                paint.alpha = (226 * ease).roundToInt()
                val enterOffset = (16f * density) * (1f - ease)
                val cx = -curScrollX + enterOffset
                c.drawText(curLine, cx, baseY, paint)
            }

            var fp = fadePaint
            if (fp == null || lastW != w) {
                lastW = w
                val fL = min(0.05f, (fadePx * 0.4f) / max(1f, w.toFloat()))
                val fR = 1f - min(0.14f, fadePx / max(1f, w.toFloat()))
                fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    shader = LinearGradient(
                        0f, 0f, w.toFloat(), 0f,
                        intArrayOf(0x00FFFFFF, Color.WHITE, Color.WHITE, 0x00FFFFFF),
                        floatArrayOf(0f, fL, fR, 1f),
                        Shader.TileMode.CLAMP,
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
