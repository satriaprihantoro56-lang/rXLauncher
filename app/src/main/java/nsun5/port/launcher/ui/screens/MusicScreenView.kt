package nsun5.port.launcher.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import nsun5.port.launcher.localization.AppStrings
import nsun5.port.launcher.music.MusicService
import nsun5.port.launcher.music.OnlineMusic
import nsun5.port.launcher.ui.components.ControllerGlyph
import nsun5.port.launcher.ui.components.ControllerHintView
import nsun5.port.launcher.ui.components.FocusHighlightView
import nsun5.port.launcher.ui.components.HeaderActionIconView
import nsun5.port.launcher.ui.components.HeaderGlyph
import nsun5.port.launcher.ui.components.MediaGlyph
import nsun5.port.launcher.ui.components.MediaVectorIconView
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF
import nsun5.port.launcher.ui.theme.styleText
import java.util.Locale

private enum class MusicPaneTab {
    HOME,
    RESULTS,
    QUEUE,
    LYRICS,
}

/**
 * Custom music player screen built strictly on OnlineMusic + MusicService,
 * styled identically to the NSUN5 launcher UI.
 * ZERO emojis — uses pure Canvas vector icons only.
 * Includes a Home/FYP feed featuring popular artists (Justin Bieber, Taylor Swift, etc.).
 */
class MusicScreenView(
    context: Context,
    private val onBack: () -> Unit,
    private val onMusicStateChanged: () -> Unit,
) : LinearLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val titleView: TextView
    private val searchInput: EditText
    private val searchBtn: TextView
    private val tabHome: TextView
    private val tabResults: TextView
    private val tabQueue: TextView
    private val tabLyrics: TextView
    private val tabUnderlines = mutableMapOf<MusicPaneTab, View>()
    private val fypChipsScroll: HorizontalScrollView
    private val fypChipsRow: LinearLayout
    private val listContainer: LinearLayout
    private val emptyStateText: TextView

    // Now playing right pane (vector icons only — zero emojis!)
    private val nowArtView: ImageView
    private val nowTitleView: TextView
    private val nowArtistView: TextView
    private val seekBar: SeekBar
    private val timeCurView: TextView
    private val timeDurView: TextView
    private val btnPrev: FrameLayout
    private val btnPlayPause: FrameLayout
    private val playPauseIcon: MediaVectorIconView
    private val btnNext: FrameLayout
    private val btnRepeat: TextView
    private val statusTextView: TextView
    private val backHint: ControllerHintView
    private val stopHint: ControllerHintView

    private val searchBg = GradientDrawable()
    private val searchBtnBg = GradientDrawable()
    private val playBtnBg = GradientDrawable()
    private val chipBg = GradientDrawable()
    private val artBg = GradientDrawable()

    private val fypArtists = listOf(
        "Pop Hits" to "Justin Bieber Taylor Swift top hits",
        "Justin Bieber" to "Justin Bieber popular songs",
        "Taylor Swift" to "Taylor Swift popular songs",
        "The Weeknd" to "The Weeknd top hits",
        "Bruno Mars" to "Bruno Mars popular songs",
        "Naruto OST" to "Naruto Shippuden OST",
        "Lo-Fi Chill" to "lofi chill beats",
    )
    private var activeFypLabel: String = "Pop Hits"
    private val fypChipViews = mutableMapOf<String, Pair<TextView, GradientDrawable>>()

    private var currentStrings: AppStrings? = null
    private var activeTab: MusicPaneTab = MusicPaneTab.HOME
    private var homeTracks: List<OnlineMusic.Track> = emptyList()
    private var searchResults: List<OnlineMusic.Track> = emptyList()
    private var lyricsLines: List<OnlineMusic.LyricLine> = emptyList()
    private var lastLyricsTrackId: String = ""
    private var isLoadingHome = false
    private var isSearching = false
    private var isUserSeeking = false
    private var lastArtTrackId: String = ""

    private val progressRunnable = object : Runnable {
        override fun run() {
            syncNowPlayingUi()
            if (visibility == View.VISIBLE && (MusicService.isPlaying || MusicService.isLoading)) {
                handler.postDelayed(this, 450L)
            }
        }
    }

    init {
        orientation = VERTICAL
        setPadding(context.dp(36), context.dp(20), context.dp(36), context.dp(18))

        // Header row
        val header = FrameLayout(context)
        titleView = TextView(context).apply {
            styleText(sizeSp = 27f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.04f)
        }
        header.addView(
            titleView,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START),
        )

        val actionsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backBtn = HeaderActionIconView(context, HeaderGlyph.BACK_ARROW, onBack)
        Motion.attachPressFeedback(backBtn, 0.88f)
        val stopBtn = HeaderActionIconView(context, HeaderGlyph.RESET) {
            MusicService.send(context, "stop", 0)
            onMusicStateChanged()
        }
        Motion.attachPressFeedback(stopBtn, 0.88f)
        actionsRow.addView(backBtn, LayoutParams(context.dp(36), context.dp(36)))
        actionsRow.addView(stopBtn, LayoutParams(context.dp(36), context.dp(36)).apply { marginStart = context.dp(8) })
        header.addView(
            actionsRow,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
        )
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Search bar row
        val searchRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchBg.apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(6f)
            setColor(Colors.MidnightPanel)
            setStroke(context.dp(1), Colors.PanelBorder)
        }
        searchInput = EditText(context).apply {
            background = searchBg
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
            setTextColor(Colors.TextPrimary)
            setHintTextColor(Colors.TextSubtle)
            textSize = 13f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    performSearch()
                    true
                } else {
                    false
                }
            }
        }
        searchRow.addView(searchInput, LayoutParams(0, context.dp(38), 1f))

        searchBtnBg.apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(6f)
            setColor(Colors.AccentTabUnderline)
        }
        searchBtn = TextView(context).apply {
            background = searchBtnBg
            gravity = Gravity.CENTER
            setPadding(context.dp(18), 0, context.dp(18), 0)
            styleText(sizeSp = 12f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.06f)
            isClickable = true
            isFocusable = true
            setOnClickListener { performSearch() }
        }
        Motion.attachPressFeedback(searchBtn, 0.94f)
        searchRow.addView(searchBtn, LayoutParams(LayoutParams.WRAP_CONTENT, context.dp(38)).apply {
            marginStart = context.dp(10)
        })
        addView(searchRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(10)
            bottomMargin = context.dp(10)
        })

        // Main split panel (Left: tabs + FYP chips + list, Right: Now Playing card)
        val mainSplit = LinearLayout(context).apply {
            orientation = HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(4f)
                setColor(Colors.MidnightPanel)
                setStroke(context.dp(1), Colors.PanelBorder)
            }
        }

        // Left pane
        val leftPane = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        val tabBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(14), context.dp(6), context.dp(14), 0)
        }
        tabHome = buildPaneTab(MusicPaneTab.HOME, tabBar)
        tabResults = buildPaneTab(MusicPaneTab.RESULTS, tabBar)
        tabQueue = buildPaneTab(MusicPaneTab.QUEUE, tabBar)
        tabLyrics = buildPaneTab(MusicPaneTab.LYRICS, tabBar)
        leftPane.addView(tabBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        leftPane.addView(View(context).apply { setBackgroundColor(Colors.RowDivider) }, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))

        // FYP popular artist chips row (visible in HOME tab)
        fypChipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(4))
        }
        fypChipsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fypArtists.forEachIndexed { idx, (label, query) ->
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(12f)
            }
            val chip = TextView(context).apply {
                text = label
                background = bg
                setPadding(context.dp(11), context.dp(4), context.dp(11), context.dp(4))
                styleText(sizeSp = 10f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.03f)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    activeFypLabel = label
                    refreshFypChipStyles()
                    Motion.popValue(this)
                    loadFypFeed(query)
                }
            }
            Motion.attachPressFeedback(chip, 0.92f)
            fypChipViews[label] = chip to bg
            fypChipsRow.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (idx > 0) marginStart = context.dp(6)
            })
        }
        fypChipsScroll.addView(fypChipsRow)
        leftPane.addView(fypChipsScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        listContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, context.dp(2), 0, context.dp(6))
        }
        emptyStateText = TextView(context).apply {
            gravity = Gravity.CENTER
            setPadding(context.dp(18), context.dp(28), context.dp(18), context.dp(28))
            styleText(sizeSp = 12f, color = Colors.TextSubtle, bold = false)
        }
        scroll.addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        leftPane.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        mainSplit.addView(leftPane, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.38f))

        // Vertical divider
        mainSplit.addView(View(context).apply { setBackgroundColor(Colors.RowDivider) }, LayoutParams(context.dp(1), LayoutParams.MATCH_PARENT))

        // Right pane: Now Playing
        val rightPane = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(12))
        }
        artBg.apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(8f)
            setColor(Color.parseColor("#33000000"))
            setStroke(context.dp(1), Colors.PanelBorder)
        }
        nowArtView = ImageView(context).apply {
            background = artBg
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }
        rightPane.addView(nowArtView, LayoutParams(context.dp(88), context.dp(88)))

        nowTitleView = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(sizeSp = 13f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.02f)
        }
        rightPane.addView(nowTitleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8)
        })

        nowArtistView = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(sizeSp = 11f, color = Colors.TextMuted, bold = false)
        }
        rightPane.addView(nowArtistView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(2)
        })

        seekBar = SeekBar(context).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = MusicService.currentDurMs()
                        if (dur > 0) timeCurView.text = fmtTime((progress.toLong() * dur / 1000L).toInt())
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {
                    isUserSeeking = true
                }

                override fun onStopTrackingTouch(sb: SeekBar) {
                    isUserSeeking = false
                    val dur = MusicService.currentDurMs()
                    if (dur > 0) {
                        val target = (sb.progress.toLong() * dur / 1000L).toInt()
                        MusicService.seekTo(target)
                    }
                }
            })
        }
        rightPane.addView(seekBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(6)
        })

        val timeRow = FrameLayout(context)
        timeCurView = TextView(context).apply {
            text = "00:00"
            styleText(sizeSp = 10f, color = Colors.TextSubtle, bold = false)
        }
        timeDurView = TextView(context).apply {
            text = "00:00"
            styleText(sizeSp = 10f, color = Colors.TextSubtle, bold = false)
        }
        timeRow.addView(timeCurView, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.START))
        timeRow.addView(timeDurView, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END))
        rightPane.addView(timeRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Controls row: pure Canvas vector buttons (zero emojis!)
        val ctrlRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnPrev = buildVectorControlButton(MediaGlyph.PREV, false) {
            if (MusicService.queue.isNotEmpty()) {
                MusicService.send(context, "prev", 0)
                onMusicStateChanged()
            }
        }
        playPauseIcon = MediaVectorIconView(context, MediaGlyph.PLAY, Colors.TextPrimary)
        btnPlayPause = FrameLayout(context).apply {
            background = playBtnBg.apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(8f)
                setColor(Colors.AccentTabUnderline)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (MusicService.queue.isNotEmpty()) {
                    MusicService.send(context, "toggle", 0)
                    onMusicStateChanged()
                }
            }
            addView(playPauseIcon, FrameLayout.LayoutParams(context.dp(17), context.dp(17), Gravity.CENTER))
        }
        Motion.attachPressFeedback(btnPlayPause, 0.90f)

        btnNext = buildVectorControlButton(MediaGlyph.NEXT, false) {
            if (MusicService.queue.isNotEmpty()) {
                MusicService.send(context, "next", 0)
                onMusicStateChanged()
            }
        }
        ctrlRow.addView(btnPrev, LayoutParams(context.dp(38), context.dp(34)))
        ctrlRow.addView(btnPlayPause, LayoutParams(context.dp(48), context.dp(36)).apply {
            marginStart = context.dp(10)
            marginEnd = context.dp(10)
        })
        ctrlRow.addView(btnNext, LayoutParams(context.dp(38), context.dp(34)))
        rightPane.addView(ctrlRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(6)
        })

        // Repeat One chip
        chipBg.apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(6f)
            setColor(Color.TRANSPARENT)
            setStroke(context.dp(1), Colors.PanelBorder)
        }
        btnRepeat = TextView(context).apply {
            background = chipBg
            setPadding(context.dp(12), context.dp(4), context.dp(12), context.dp(4))
            styleText(sizeSp = 10f, color = Colors.TextSecondary, bold = true, letterSpacingEm = 0.04f)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                MusicService.toggleRepeatOne()
                Motion.popValue(this)
            }
        }
        Motion.attachPressFeedback(btnRepeat, 0.92f)
        rightPane.addView(btnRepeat, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(6)
        })

        mainSplit.addView(rightPane, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.88f))
        addView(mainSplit, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            bottomMargin = context.dp(10)
        })

        // Footer bar
        val footer = FrameLayout(context)
        statusTextView = TextView(context).apply {
            styleText(sizeSp = 11f, color = Colors.TextSubtle, bold = true, letterSpacingEm = 0.04f)
        }
        footer.addView(statusTextView, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START))

        val hintsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stopHint = ControllerHintView(context, ControllerGlyph.SQUARE, "") {
            MusicService.send(context, "stop", 0)
            onMusicStateChanged()
        }
        Motion.attachPressFeedback(stopHint, 0.92f)
        backHint = ControllerHintView(context, ControllerGlyph.CIRCLE, "", onBack)
        Motion.attachPressFeedback(backHint, 0.92f)
        hintsRow.addView(stopHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        hintsRow.addView(backHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(14) })
        footer.addView(hintsRow, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END))
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Subscribe to MusicService UI updates
        MusicService.onUpdate = Runnable {
            if (visibility == View.VISIBLE) {
                syncNowPlayingUi()
                renderActivePane()
                restartProgressLoop()
            }
            onMusicStateChanged()
        }
    }

    private fun buildPaneTab(tab: MusicPaneTab, container: LinearLayout): TextView {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(context.dp(4), 0, context.dp(4), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (activeTab == tab) {
                    Motion.popValue(this)
                    return@setOnClickListener
                }
                val prevIdx = activeTab.ordinal
                activeTab = tab
                if (tab == MusicPaneTab.LYRICS) loadLyricsIfNeeded()
                refreshTabStyles()
                renderActivePane()
                Motion.slideInHorizontal(listContainer, direction = if (tab.ordinal >= prevIdx) 1 else -1)
                Motion.popValue(this)
            }
        }
        Motion.attachPressFeedback(col, 0.92f)
        val label = TextView(context).apply {
            setPadding(0, context.dp(4), 0, context.dp(5))
            styleText(sizeSp = 11f, color = Colors.TextSecondary, bold = true, letterSpacingEm = 0.06f)
        }
        val underline = View(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        tabUnderlines[tab] = underline
        col.addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        col.addView(underline, LayoutParams(context.dp(48), context.dpF(2f).toInt().coerceAtLeast(2)))
        container.addView(col, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            if (tab != MusicPaneTab.HOME) marginStart = context.dp(14)
        })
        return label
    }

    private fun buildVectorControlButton(glyph: MediaGlyph, primary: Boolean, onClick: () -> Unit): FrameLayout {
        val btn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(8f)
                setColor(if (primary) Colors.AccentTabUnderline else Color.TRANSPARENT)
                if (!primary) setStroke(context.dp(1), Colors.PanelBorder)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            addView(MediaVectorIconView(context, glyph, Colors.TextPrimary), FrameLayout.LayoutParams(context.dp(15), context.dp(15), Gravity.CENTER))
        }
        Motion.attachPressFeedback(btn, 0.90f)
        return btn
    }

    fun bind(strings: AppStrings) {
        currentStrings = strings
        titleView.text = strings.musicTitle
        searchInput.hint = strings.musicSearchHint
        searchBtn.text = strings.musicSearchAction
        tabHome.text = strings.musicHomeTab
        tabResults.text = strings.musicResultsTab
        tabQueue.text = strings.musicQueueTab
        tabLyrics.text = strings.musicLyricsTab
        btnRepeat.text = strings.musicRepeatOne
        stopHint.setLabel(strings.musicStop)
        backHint.setLabel(strings.hintBack)
        refreshTheme()
        syncNowPlayingUi()
        renderActivePane()
    }

    fun refreshTheme() {
        searchBtnBg.setColor(Colors.AccentTabUnderline)
        playBtnBg.setColor(Colors.AccentTabUnderline)
        refreshTabStyles()
        refreshFypChipStyles()
        syncNowPlayingUi()
        renderActivePane()
    }

    fun onScreenShown() {
        OnlineMusic.warmVisitorData()
        if (homeTracks.isEmpty() && !isLoadingHome) {
            loadFypFeed(fypArtists.first().second)
        }
        syncNowPlayingUi()
        renderActivePane()
        restartProgressLoop()
    }

    fun onScreenHidden() {
        handler.removeCallbacks(progressRunnable)
    }

    private fun restartProgressLoop() {
        handler.removeCallbacks(progressRunnable)
        if (visibility == View.VISIBLE && (MusicService.isPlaying || MusicService.isLoading)) {
            handler.postDelayed(progressRunnable, 450L)
        }
    }

    private fun refreshTabStyles() {
        val map = mapOf(
            MusicPaneTab.HOME to tabHome,
            MusicPaneTab.RESULTS to tabResults,
            MusicPaneTab.QUEUE to tabQueue,
            MusicPaneTab.LYRICS to tabLyrics,
        )
        map.forEach { (tab, view) ->
            val selected = tab == activeTab
            view.setTextColor(if (selected) Colors.TextPrimary else Colors.withAlpha(Colors.TextSecondary, 0.78f))
            tabUnderlines[tab]?.setBackgroundColor(if (selected) Colors.AccentTabUnderline else Color.TRANSPARENT)
        }
        fypChipsScroll.visibility = if (activeTab == MusicPaneTab.HOME) View.VISIBLE else View.GONE
    }

    private fun refreshFypChipStyles() {
        fypChipViews.forEach { (label, pair) ->
            val (tv, bg) = pair
            val active = label == activeFypLabel
            bg.setColor(if (active) Colors.AccentTabUnderline else Color.parseColor("#24FFFFFF"))
            bg.setStroke(context.dp(1), if (active) Colors.AccentCyanEdge else Colors.PanelBorder)
            tv.setTextColor(if (active) Colors.TextPrimary else Colors.TextSecondary)
        }
    }

    private fun loadFypFeed(query: String) {
        isLoadingHome = true
        if (activeTab == MusicPaneTab.HOME) renderActivePane()
        Thread {
            val found = try {
                OnlineMusic.search(query)
            } catch (_: Exception) {
                emptyList()
            }
            handler.post {
                isLoadingHome = false
                homeTracks = found
                if (activeTab == MusicPaneTab.HOME) renderActivePane()
            }
        }.start()
    }

    private fun performSearch() {
        val q = searchInput.text.toString().trim()
        if (q.isEmpty() || isSearching) return
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)

        isSearching = true
        activeTab = MusicPaneTab.RESULTS
        refreshTabStyles()
        renderActivePane()

        Thread {
            val found = try {
                OnlineMusic.search(q)
            } catch (_: Exception) {
                emptyList()
            }
            handler.post {
                isSearching = false
                searchResults = found
                renderActivePane()
            }
        }.start()
    }

    private fun loadLyricsIfNeeded() {
        val tr = MusicService.currentTrack() ?: return
        val id = tr.id ?: return
        if (id == lastLyricsTrackId && lyricsLines.isNotEmpty()) return
        lastLyricsTrackId = id
        lyricsLines = emptyList()
        renderActivePane()
        Thread {
            val lines = try {
                OnlineMusic.fetchLyrics(tr.title, tr.artist)
            } catch (_: Exception) {
                emptyList()
            }
            handler.post {
                if (id == lastLyricsTrackId) {
                    lyricsLines = lines
                    if (activeTab == MusicPaneTab.LYRICS) renderActivePane()
                }
            }
        }.start()
    }

    private fun renderActivePane() {
        listContainer.removeAllViews()
        val s = currentStrings ?: return

        when (activeTab) {
            MusicPaneTab.HOME -> {
                if (isLoadingHome) {
                    emptyStateText.text = s.musicLoading
                    listContainer.addView(emptyStateText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    return
                }
                if (homeTracks.isEmpty()) {
                    emptyStateText.text = s.musicEmptyResults
                    listContainer.addView(emptyStateText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    return
                }
                homeTracks.forEachIndexed { idx, tr ->
                    listContainer.addView(buildTrackRow(tr, isCurrent = tr.id == MusicService.currentId && !tr.id.isNullOrEmpty()) {
                        MusicService.queue.clear()
                        MusicService.queue.addAll(homeTracks)
                        MusicService.send(context, "play", idx)
                        onMusicStateChanged()
                    }, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(50)))
                }
            }

            MusicPaneTab.RESULTS -> {
                if (isSearching) {
                    emptyStateText.text = s.musicLoading
                    listContainer.addView(emptyStateText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    return
                }
                if (searchResults.isEmpty()) {
                    emptyStateText.text = s.musicEmptyResults
                    listContainer.addView(emptyStateText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    return
                }
                searchResults.forEachIndexed { idx, tr ->
                    listContainer.addView(buildTrackRow(tr, isCurrent = tr.id == MusicService.currentId && !tr.id.isNullOrEmpty()) {
                        MusicService.queue.clear()
                        MusicService.queue.addAll(searchResults)
                        MusicService.send(context, "play", idx)
                        onMusicStateChanged()
                    }, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(50)))
                }
            }

            MusicPaneTab.QUEUE -> {
                val q = MusicService.queue
                if (q.isEmpty()) {
                    emptyStateText.text = s.musicEmptyQueue
                    listContainer.addView(emptyStateText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    return
                }
                q.forEachIndexed { idx, tr ->
                    listContainer.addView(buildTrackRow(tr, isCurrent = idx == MusicService.currentIndex) {
                        MusicService.send(context, "play", idx)
                        onMusicStateChanged()
                    }, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(50)))
                }
            }

            MusicPaneTab.LYRICS -> {
                if (lyricsLines.isEmpty()) {
                    emptyStateText.text = s.musicNoLyrics
                    listContainer.addView(emptyStateText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    return
                }
                val posNow = MusicService.currentPosMs()
                var activeIdx = -1
                for (i in lyricsLines.indices) {
                    val ll = lyricsLines[i]
                    if (ll.timeMs < 0) break
                    if (ll.timeMs <= posNow + 800) activeIdx = i else break
                }
                lyricsLines.forEachIndexed { idx, line ->
                    val isActive = idx == activeIdx
                    val tv = TextView(context).apply {
                        tag = "lyric_$idx"
                        text = line.text
                        setPadding(context.dp(16), context.dp(if (isActive) 8 else 5), context.dp(16), context.dp(if (isActive) 8 else 5))
                        styleText(
                            sizeSp = if (isActive) 14f else 12f,
                            color = if (isActive) Colors.AccentValueCyan else Colors.withAlpha(Colors.TextSecondary, 0.72f),
                            bold = isActive,
                        )
                    }
                    listContainer.addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
            }
        }
    }

    private fun buildTrackRow(tr: OnlineMusic.Track, isCurrent: Boolean, onClick: () -> Unit): View {
        val row = FocusHighlightView(context, gradientEndFraction = 0.98f).apply {
            isClickable = true
            isFocusable = true
            setFocusedHighlight(isCurrent, animate = false)
            setOnClickListener { onClick() }
        }
        Motion.attachPressFeedback(row, 0.97f)
        val inner = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(12), context.dp(4), context.dp(12), context.dp(4))
        }
        val thumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#33000000"))
        }
        val url = tr.thumbUrl
        if (!url.isNullOrEmpty()) {
            val cached = OnlineMusic.THUMB_CACHE.get(url)
            if (cached != null) {
                thumb.setImageBitmap(cached)
            } else {
                Thread {
                    val bmp = OnlineMusic.fetchThumb(url)
                    if (bmp != null) handler.post { thumb.setImageBitmap(bmp) }
                }.start()
            }
        }
        inner.addView(thumb, LayoutParams(context.dp(34), context.dp(34)))

        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        val title = TextView(context).apply {
            text = tr.title ?: "-"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(
                sizeSp = 12f,
                color = if (isCurrent) Colors.TextPrimary else Colors.withAlpha(Colors.TextSecondary, 0.92f),
                bold = isCurrent,
            )
        }
        val artist = TextView(context).apply {
            text = tr.artist ?: ""
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(sizeSp = 10f, color = Colors.TextMuted, bold = false)
        }
        textCol.addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        textCol.addView(artist, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        inner.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = context.dp(10)
            marginEnd = context.dp(8)
        })

        val dur = TextView(context).apply {
            text = if (tr.durationMs > 0L) fmtTime(tr.durationMs.toInt()) else ""
            styleText(
                sizeSp = 10f,
                color = if (isCurrent) Colors.AccentValueCyan else Colors.TextSubtle,
                bold = isCurrent,
            )
        }
        inner.addView(dur, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        row.addView(inner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        return row
    }

    private fun syncNowPlayingUi() {
        val s = currentStrings ?: return
        val tr = MusicService.currentTrack()
        if (tr == null) {
            nowTitleView.text = s.musicNowPlayingIdle
            nowArtistView.text = ""
            nowArtView.setImageDrawable(null)
            lastArtTrackId = ""
            seekBar.progress = 0
            timeCurView.text = "00:00"
            timeDurView.text = "00:00"
            playPauseIcon.setGlyph(MediaGlyph.PLAY)
            statusTextView.text = "${MusicService.queue.size} ${s.musicQueueTab}"
        } else {
            nowTitleView.text = tr.title ?: "-"
            nowArtistView.text = tr.artist ?: ""
            playPauseIcon.setGlyph(if (MusicService.isPlaying) MediaGlyph.PAUSE else MediaGlyph.PLAY)
            val pos = MusicService.currentPosMs()
            val dur = MusicService.currentDurMs().coerceAtLeast(tr.durationMs.toInt())
            if (!isUserSeeking) {
                timeCurView.text = fmtTime(pos)
                timeDurView.text = fmtTime(dur)
                seekBar.progress = if (dur > 0) ((pos.toLong() * 1000L) / dur).toInt().coerceIn(0, 1000) else 0
            }
            val id = tr.id ?: ""
            if (id != lastArtTrackId) {
                lastArtTrackId = id
                val url = tr.thumbUrl
                if (!url.isNullOrEmpty()) {
                    val cached = OnlineMusic.THUMB_CACHE.get(url)
                    if (cached != null) {
                        nowArtView.setImageBitmap(cached)
                    } else {
                        Thread {
                            val bmp = OnlineMusic.fetchThumb(url)
                            if (bmp != null) handler.post {
                                if (id == lastArtTrackId) nowArtView.setImageBitmap(bmp)
                            }
                        }.start()
                    }
                }
            }
            statusTextView.text = when {
                MusicService.isLoading -> s.musicLoading.uppercase(Locale.US)
                MusicService.lastError.isNotEmpty() -> MusicService.lastError
                else -> "${MusicService.currentIndex + 1}/${MusicService.queue.size} | ${tr.title ?: ""}"
            }
        }

        val rep = MusicService.repeatOne
        btnRepeat.setTextColor(if (rep) Colors.AccentValueCyan else Colors.TextPrimary)
        chipBg.setStroke(context.dp(1), if (rep) Colors.AccentValueCyan else Colors.PanelBorder)
    }

    private fun fmtTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val m = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", m, sec)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(progressRunnable)
        super.onDetachedFromWindow()
    }
}
