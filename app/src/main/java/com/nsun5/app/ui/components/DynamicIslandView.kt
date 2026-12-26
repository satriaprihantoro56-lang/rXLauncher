package com.nsun5.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.nsun5.app.music.MusicService
import com.nsun5.app.music.OnlineMusic
import com.nsun5.app.ui.theme.Colors
import com.nsun5.app.ui.theme.Motion
import com.nsun5.app.ui.theme.dp
import com.nsun5.app.ui.theme.dpF
import com.nsun5.app.ui.theme.styleText

/**
 * In-app Dynamic Island pill inspired by iOS (NO overlay permission needed).
 * Supports smooth 120fps spring expand/collapse and swipe-up-to-collapse drag gesture.
 */
@SuppressLint("ClickableViewAccessibility")
class DynamicIslandView(
    context: Context,
    private val onOpenMusic: () -> Unit,
    private val onMusicAction: () -> Unit,
) : FrameLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val pillBg = GradientDrawable()

    private val compactRow: LinearLayout
    private val expandedCol: LinearLayout

    private val compactThumb: ImageView
    private val compactTitle: TextView
    private val compactEq: EqualizerBarsView
    private val compactPlayBtn: FrameLayout
    private val compactPlayIcon: MediaVectorIconView

    private val expThumb: ImageView
    private val expTitle: TextView
    private val expArtist: TextView
    private val expEq: EqualizerBarsView
    private val expProgress: ProgressBar
    private val expPlayIcon: MediaVectorIconView

    private var expanded = false
    private var lastTrackId = ""
    private var animTime = 0f
    private var dragStartY = 0f
    private var isDragging = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (visibility != View.VISIBLE) return
            animTime += 0.05f
            val playing = MusicService.isPlaying
            compactEq.updateState(playing, animTime)
            expEq.updateState(playing, animTime)

            val dur = MusicService.currentDurMs()
            val pos = MusicService.currentPosMs()
            if (dur > 0) {
                expProgress.progress = ((pos.toLong() * 1000L) / dur).toInt().coerceIn(0, 1000)
            }
            if (playing || MusicService.isLoading) {
                handler.postDelayed(this, 33L)
            }
        }
    }

    init {
        pillBg.apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(22f)
            setColor(Color.parseColor("#EB060B18"))
            setStroke(context.dp(1), Colors.withAlpha(Colors.AccentCyanEdge, 0.55f))
        }
        background = pillBg
        elevation = context.dpF(10f)
        setLayerType(View.LAYER_TYPE_HARDWARE, null)

        // Allow fluid vertical drag on expanded island to swipe up & collapse
        setOnTouchListener { _, ev ->
            if (!expanded) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartY = ev.rawY
                    isDragging = false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - dragStartY
                    if (dy < -6f || dy > 6f) isDragging = true
                    if (isDragging) {
                        translationY = dy.coerceIn(-context.dpF(40f), context.dpF(18f))
                    }
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    val dy = ev.rawY - dragStartY
                    if (isDragging && dy < -context.dpF(24f)) {
                        translationY = 0f
                        setExpanded(false)
                        return@setOnTouchListener true
                    }
                    animate().translationY(0f).setDuration(220L).setInterpolator(Motion.SoftSpring).start()
                    isDragging = false
                }
            }
            false
        }

        // Compact pill layout
        compactRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(5), context.dp(10), context.dp(5))
            isClickable = true
            isFocusable = true
            setOnClickListener { setExpanded(true) }
        }
        Motion.attachPressFeedback(compactRow, 0.96f)

        compactThumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#33FFFFFF"))
            }
            clipToOutline = true
        }
        compactRow.addView(compactThumb, LayoutParams(context.dp(22), context.dp(22)))

        compactTitle = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(sizeSp = 11f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.01f)
        }
        compactRow.addView(compactTitle, LinearLayout.LayoutParams(context.dp(120), LayoutParams.WRAP_CONTENT).apply {
            marginStart = context.dp(8)
            marginEnd = context.dp(8)
        })

        compactEq = EqualizerBarsView(context)
        compactRow.addView(compactEq, LinearLayout.LayoutParams(context.dp(13), context.dp(12)).apply {
            marginEnd = context.dp(8)
        })

        compactPlayIcon = MediaVectorIconView(context, MediaGlyph.PAUSE, Colors.AccentCyanEdge)
        compactPlayBtn = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                MusicService.send(context, "toggle", 0)
                onMusicAction()
            }
            addView(compactPlayIcon, LayoutParams(context.dp(11), context.dp(11), Gravity.CENTER))
        }
        Motion.attachPressFeedback(compactPlayBtn, 0.85f)
        compactRow.addView(compactPlayBtn, LayoutParams(context.dp(22), context.dp(22)))

        addView(compactRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        // Expanded card layout
        expandedCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            visibility = View.GONE
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setExpanded(false)
                onOpenMusic()
            }
        }
        Motion.attachPressFeedback(topRow, 0.96f)
        expThumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(6f)
                setColor(Color.parseColor("#33FFFFFF"))
            }
            clipToOutline = true
        }
        topRow.addView(expThumb, LinearLayout.LayoutParams(context.dp(34), context.dp(34)))

        val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        expTitle = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(sizeSp = 12f, color = Colors.TextPrimary, bold = true)
        }
        expArtist = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(sizeSp = 10f, color = Colors.TextMuted, bold = false)
        }
        textCol.addView(expTitle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        textCol.addView(expArtist, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        topRow.addView(textCol, LinearLayout.LayoutParams(context.dp(170), LayoutParams.WRAP_CONTENT).apply {
            marginStart = context.dp(10)
            marginEnd = context.dp(10)
        })

        expEq = EqualizerBarsView(context)
        topRow.addView(expEq, LinearLayout.LayoutParams(context.dp(15), context.dp(14)))
        expandedCol.addView(topRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        expProgress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(2f)
                setColor(Color.parseColor("#2AFFFFFF"))
            }
        }
        expandedCol.addView(expProgress, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(3)).apply {
            topMargin = context.dp(8)
            bottomMargin = context.dp(8)
        })

        val ctrlRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val prevBtn = buildIslandCtrl(MediaGlyph.PREV) {
            MusicService.send(context, "prev", 0)
            onMusicAction()
        }
        expPlayIcon = MediaVectorIconView(context, MediaGlyph.PAUSE, Colors.TextPrimary)
        val playBtn = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                MusicService.send(context, "toggle", 0)
                onMusicAction()
            }
            addView(expPlayIcon, LayoutParams(context.dp(15), context.dp(15), Gravity.CENTER))
        }
        Motion.attachPressFeedback(playBtn, 0.85f)
        val nextBtn = buildIslandCtrl(MediaGlyph.NEXT) {
            MusicService.send(context, "next", 0)
            onMusicAction()
        }
        val collapseBtn = buildIslandCtrl(MediaGlyph.CLOSE) {
            setExpanded(false)
        }

        ctrlRow.addView(prevBtn, LinearLayout.LayoutParams(context.dp(34), context.dp(28)))
        ctrlRow.addView(playBtn, LinearLayout.LayoutParams(context.dp(40), context.dp(28)).apply {
            marginStart = context.dp(8)
            marginEnd = context.dp(8)
        })
        ctrlRow.addView(nextBtn, LinearLayout.LayoutParams(context.dp(34), context.dp(28)))
        ctrlRow.addView(collapseBtn, LinearLayout.LayoutParams(context.dp(34), context.dp(28)).apply {
            marginStart = context.dp(14)
        })
        expandedCol.addView(ctrlRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(expandedCol, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        visibility = View.GONE
        alpha = 0f
    }

    private fun buildIslandCtrl(glyph: MediaGlyph, onClick: () -> Unit): FrameLayout = FrameLayout(context).apply {
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        Motion.attachPressFeedback(this, 0.85f)
        addView(MediaVectorIconView(context, glyph, Colors.TextSecondary), LayoutParams(context.dp(14), context.dp(14), Gravity.CENTER))
    }

    fun refreshTheme() {
        pillBg.setStroke(context.dp(1), Colors.withAlpha(Colors.AccentCyanEdge, 0.55f))
        compactPlayIcon.setIconColor(Colors.AccentCyanEdge)
        invalidate()
    }

    fun setExpanded(expand: Boolean) {
        if (expanded == expand) return
        expanded = expand
        animate().cancel()
        scaleX = 0.90f
        scaleY = 0.90f
        compactRow.visibility = if (expand) View.GONE else View.VISIBLE
        expandedCol.visibility = if (expand) View.VISIBLE else View.GONE
        pillBg.cornerRadius = context.dpF(if (expand) 16f else 22f)
        animate()
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(Motion.SoftSpring)
            .withLayer()
            .start()
    }

    fun syncState() {
        val tr = MusicService.currentTrack()
        val active = tr != null && (MusicService.isPlaying || MusicService.isLoading || MusicService.currentIndex >= 0)
        if (!active) {
            handler.removeCallbacks(tickRunnable)
            if (visibility == View.VISIBLE) {
                animate().cancel()
                animate()
                    .alpha(0f)
                    .scaleX(0.84f)
                    .scaleY(0.84f)
                    .translationY(-context.dpF(16f))
                    .setDuration(190L)
                    .setInterpolator(Motion.FluidEaseInOut)
                    .withEndAction {
                        visibility = View.GONE
                        expanded = false
                        compactRow.visibility = View.VISIBLE
                        expandedCol.visibility = View.GONE
                    }
                    .start()
            }
            return
        }

        val track = tr!!
        compactTitle.text = track.title ?: ""
        expTitle.text = track.title ?: ""
        expArtist.text = track.artist ?: ""

        val glyph = if (MusicService.isPlaying) MediaGlyph.PAUSE else MediaGlyph.PLAY
        compactPlayIcon.setGlyph(glyph)
        expPlayIcon.setGlyph(glyph)

        val id = track.id ?: ""
        if (id != lastTrackId) {
            lastTrackId = id
            val url = track.thumbUrl
            if (!url.isNullOrEmpty()) {
                val cached = OnlineMusic.THUMB_CACHE.get(url)
                if (cached != null) {
                    compactThumb.setImageBitmap(cached)
                    expThumb.setImageBitmap(cached)
                } else {
                    Thread {
                        val bmp = OnlineMusic.fetchThumb(url)
                        if (bmp != null) handler.post {
                            if (id == lastTrackId) {
                                compactThumb.setImageBitmap(bmp)
                                expThumb.setImageBitmap(bmp)
                            }
                        }
                    }.start()
                }
            }
        }

        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
            alpha = 0f
            scaleX = 0.80f
            scaleY = 0.80f
            translationY = -context.dpF(16f)
            animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(280L)
                .setInterpolator(Motion.SoftSpring)
                .withLayer()
                .start()
        }

        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }
}
