package nsun5.port

import android.app.Activity
import android.widget.Toast
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executors

internal class MusicUi internal constructor(
    private val act: Activity,
    private val pref: SharedPreferences,
    @Suppress("UNUSED_PARAMETER") tint: Int
) {
    private val en: Boolean = pref.getInt("lang", 0) == 1
    private val land: Boolean = act.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private var dlg: Dialog? = null
    private var nowDlg: Dialog? = null
    private lateinit var rootWrap: FrameLayout
    private var onlineTracks: List<OnlineMusic.Track> = ArrayList()
    private var currentList: List<OnlineMusic.Track> = ArrayList()
    private val rowTitles = HashMap<String, TextView>()
    private val favIds = HashSet<String>()

    private var navTab = 0
    private var homeChip = 0
    private var libChip = 0
    private var lastQuery = ""
    private var searching = false

    private lateinit var contentHost: LinearLayout
    private var navBar: LinearLayout? = null
    private var sideNavBox: LinearLayout? = null
    private var searchInput: EditText? = null

    private lateinit var miniArt: ImageView
    private lateinit var miniHeart: ImageView
    private lateinit var miniPlay: ImageView
    private var miniRepeat: ImageView? = null
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private var miniPos: TextView? = null
    private var miniDur: TextView? = null
    private var miniProgFill: View? = null

    private lateinit var npArtWrap: FrameLayout
    private lateinit var npLyricsScroll: ScrollView
    private lateinit var npQueueScroll: ScrollView
    private lateinit var npLyricsBox: LinearLayout
    private lateinit var npQueueBox: LinearLayout
    private var npTabLyrics: TextView? = null
    private var npTabQueue: TextView? = null
    private lateinit var npArt: ImageView
    private lateinit var npHeart: ImageView
    private lateinit var npPlay: ImageView
    private lateinit var npShuffle: ImageView
    private lateinit var npRepeat: ImageView
    private lateinit var npSource: TextView
    private lateinit var npTitle: TextView
    private lateinit var npArtist: TextView
    private lateinit var npPos: TextView
    private lateinit var npDur: TextView
    private var npSeek: SeekBar? = null
    private var npSeeking = false
    private var npMode = 0
    private var npLyricsTrackId = ""
    private var npLyrics: List<OnlineMusic.LyricLine> = ArrayList()
    private val npLyricViews = ArrayList<TextView>()
    private val npLyricTrViews = ArrayList<TextView?>()
    private var npLyricsTrId: List<String> = ArrayList()
    private var npLyricsTrTrackId = ""
    private var activeLyricIdx = -1

    private val ticker = object : Runnable {
        override fun run() {
            if (dlg?.isShowing == true) {
                updateMiniProgress()
                if (nowDlg?.isShowing == true) syncNowPlayingProgress()
                TICK.postDelayed(this, 400)
            }
        }
    }

    private fun t(id: String, eng: String): String = if (en) eng else id
    private fun dp(v: Int): Int = act.dp(v)

    private fun solidBox(fill: Int, stroke: Int, radDp: Int): Drawable {
        val rad = dp(radDp).toFloat()
        if (!act.isOriginal()) {
            val a = Color.alpha(fill)
            val mx = Math.max(Color.red(fill), Math.max(Color.green(fill), Color.blue(fill)))
            val mn = Math.min(Color.red(fill), Math.min(Color.green(fill), Color.blue(fill)))
            val dens = act.resources.displayMetrics.density
            val rgb = fill and 0xFFFFFF
            if (a >= 0xF0 && mn >= 0xE0) return Lq.primary(rad)
            if (a in 1..0x40 && stroke != 0) {
                return Lq.glass(rad, dens, 2, if (mx - mn <= 14) 0 else (rgb or (0x38 shl 24)))
            }
            if (a > 0x40 && mx <= 0x70 && mx - mn <= 0x50) {
                val ta = if (a >= 0xF0) 0x5C else a
                return Lq.glass(rad, dens, 0, rgb or (ta shl 24))
            }
        }
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = rad
            if (stroke != 0) setStroke(Math.max(1, dp(1)), stroke)
        }
    }

    internal fun open() {
        val d = Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dlg = d
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.window?.setBackgroundDrawable(ColorDrawable(BG))

        rootWrap = FrameLayout(act).apply {
            setBackgroundColor(BG)
            if (!act.isOriginal()) addView(LiquidBackdrop(act, GREEN), FrameLayout.LayoutParams(-1, -1))
        }

        if (land) {
            buildDesktopShell()
        } else {
            buildMobileShell()
        }

        d.setContentView(rootWrap)
        d.window?.setLayout(-1, -1)
        fitBars(rootWrap, rootWrap.getChildAt(rootWrap.childCount - if (land) 1 else 2))
        d.setOnKeyListener { _, key, e ->
            if ((key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                closeWithAnim()
                true
            } else {
                false
            }
        }
        d.setOnDismissListener {
            TICK.removeCallbacks(ticker)
            MusicService.onUpdate = null
            if (nowDlg?.isShowing == true) nowDlg?.dismiss()
        }

        rootWrap.alpha = 0f
        rootWrap.translationY = dp(24).toFloat()
        d.show()
        act.immerse(d.window)
        rootWrap.animate().alpha(1f).translationY(0f).setDuration(300).setInterpolator(EASE_OUT).start()

        MusicService.onUpdate = Runnable {
            if (dlg?.isShowing == true) {
                updateMiniPlayer()
                refreshPlayingHighlight()
                if (navTab == 3) renderScreen(false)
                if (MusicService.lastError.isNotEmpty()) {
                    act.toast(MusicService.lastError)
                    MusicService.lastError = ""
                }
            }
            if (nowDlg?.isShowing == true) syncNowPlaying()
        }

        rebuildNav()
        updateMiniPlayer()
        TICK.post(ticker)
        rootWrap.post {
            if (dlg?.isShowing != true) return@post
            refreshFavCache()
            OnlineMusic.warmVisitorData()
            runSearch("")
        }
    }

    private fun buildDesktopShell() {
        val shell = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }

        val sidebar = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (act.isOriginal()) SIDEBAR_BG else Lq.SCRIM)
            setPadding(dp(12), dp(14), dp(12), dp(12))
        }

        val brand = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(14))
        }
        brand.addView(iconBtn("back", TXT) { Sfx.back(); closeWithAnim() }, LinearLayout.LayoutParams(dp(30), dp(30)))

        val profPill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(10), dp(4))
            background = solidBox(0x14FFFFFF, 0x26FFFFFF, 16)
        }
        val av = FrameLayout(act).apply {
            background = solidBox(GREEN, 0, 13)
            addView(label("R", 12, DARK_TXT, true), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        profPill.addView(av, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(8) })
        profPill.addView(label("rXMusic", 14, TXT, true))
        profPill.setOnClickListener { Sfx.click(); openProfileSettings() }
        Fx.press(profPill)
        brand.addView(profPill, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        sidebar.addView(brand)

        sideNavBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        sidebar.addView(sideNavBox)

        val div = View(act).apply { setBackgroundColor(if (act.isOriginal()) 0xFF1F1F1F.toInt() else Lq.DIV) }
        sidebar.addView(div, LinearLayout.LayoutParams(-1, Math.max(1, dp(1))).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        })

        val qlHead = label(t("KOLEKSI CEPAT", "QUICK LIBRARY"), 10, MUTED, true).apply {
            setPadding(dp(6), 0, 0, dp(8))
        }
        sidebar.addView(qlHead)

        val favs = loadSavedList("music:favs")
        sidebar.addView(
            sideQuickCard(
                t("Lagu yang Disukai", "Liked Songs"),
                "${favs.size} ${t("lagu", "songs")}",
                "heartfill",
                intArrayOf(0xFF450AF5.toInt(), 0xFF8E8EE5.toInt())
            ) {
                Sfx.click()
                navTab = 2
                libChip = 1
                rebuildNav()
                renderScreen(true)
            }
        )

        val rec = loadSavedList("music:recent")
        val recCard = sideQuickCard(
            t("Baru saja diputar", "Recently played"),
            "${rec.size} ${t("lagu", "songs")}",
            "clock",
            intArrayOf(0xFF9E4B00.toInt(), 0xFF3A2400.toInt())
        ) {
            Sfx.click()
            navTab = 2
            libChip = 2
            rebuildNav()
            renderScreen(true)
        }
        sidebar.addView(recCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        body.addView(sidebar, LinearLayout.LayoutParams(dp(208), -1))

        val vDiv = View(act).apply { setBackgroundColor(if (act.isOriginal()) 0xFF1F1F1F.toInt() else Lq.DIV) }
        body.addView(vDiv, LinearLayout.LayoutParams(Math.max(1, dp(1)), -1))

        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            if (act.isOriginal()) setBackgroundColor(BG)
        }
        contentHost = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(22))
        }
        scroll.addView(contentHost, FrameLayout.LayoutParams(-1, -2))
        body.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))

        shell.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        val hDiv = View(act).apply { setBackgroundColor(if (act.isOriginal()) 0xFF1F1F1F.toInt() else Lq.DIV) }
        shell.addView(hDiv, LinearLayout.LayoutParams(-1, Math.max(1, dp(1))))

        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(if (act.isOriginal()) 0xFF0D0D0D.toInt() else Lq.SCRIM)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }

        val left = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        miniArt = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = roundOutline(4)
        }
        left.addView(miniArt, LinearLayout.LayoutParams(dp(44), dp(44)))

        val mMeta = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }
        miniTitle = label(t("Belum ada lagu diputar", "Nothing playing"), 13, TXT, true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        miniArtist = label(t("Ketuk lagu untuk memutar", "Tap a song to play"), 11, MUTED, false).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        mMeta.addView(miniTitle)
        mMeta.addView(miniArtist)
        left.addView(mMeta, LinearLayout.LayoutParams(0, -2, 1f))
        left.setOnClickListener {
            if (MusicService.currentTrack() != null) openNowPlaying(0)
        }

        miniHeart = ImageView(act).apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setOnClickListener { toggleCurrentFav() }
        }
        left.addView(miniHeart, LinearLayout.LayoutParams(dp(30), dp(30)))
        bar.addView(left, LinearLayout.LayoutParams(0, -2, 0.32f))

        val center = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), 0, dp(12), 0)
        }

        val ctrls = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val dShuf = ctrlIcon("shuffle", 16, MUTED) {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "shuffle", 0)
        }
        val dPrev = ctrlIcon("prev", 18, TXT) {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "prev", 0)
        }
        val playWrap = FrameLayout(act).apply {
            background = solidBox(TXT, 0, 18)
        }
        miniPlay = ImageView(act).apply { setColorFilter(DARK_TXT) }
        playWrap.addView(miniPlay, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        playWrap.setOnClickListener {
            Sfx.click()
            if (MusicService.queue.isEmpty() && currentList.isNotEmpty()) playAt(0)
            else if (MusicService.queue.isNotEmpty()) MusicService.send(act, "toggle", 0)
        }
        Fx.press(playWrap)

        val dNext = ctrlIcon("next", 18, TXT) {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "next", 0)
        }
        val mRep = ctrlIcon("repeat", 16, if (MusicService.repeatOne) GREEN else MUTED) {
            Sfx.click()
            MusicService.repeatOne = !MusicService.repeatOne
            miniRepeat?.setColorFilter(if (MusicService.repeatOne) GREEN else MUTED)
            act.toast(if (MusicService.repeatOne) t("Ulangi lagu aktif", "Repeat one on") else t("Ulangi mati", "Repeat off"))
        }
        miniRepeat = mRep

        ctrls.addView(dShuf, LinearLayout.LayoutParams(dp(32), dp(32)))
        ctrls.addView(dPrev, LinearLayout.LayoutParams(dp(34), dp(34)))
        ctrls.addView(playWrap, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
            leftMargin = dp(8)
            rightMargin = dp(8)
        })
        ctrls.addView(dNext, LinearLayout.LayoutParams(dp(34), dp(34)))
        ctrls.addView(mRep, LinearLayout.LayoutParams(dp(32), dp(32)))
        center.addView(ctrls)

        val progRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        miniPos = label("0:00", 10, MUTED, false)
        miniDur = label("0:00", 10, MUTED, false)
        val progBg = FrameLayout(act).apply { background = solidBox(0x33FFFFFF, 0, 2) }
        val pFill = View(act).apply { background = solidBox(GREEN, 0, 2) }
        miniProgFill = pFill
        progBg.addView(pFill, FrameLayout.LayoutParams(0, -1))
        progRow.addView(miniPos)
        progRow.addView(progBg, LinearLayout.LayoutParams(0, dp(3), 1f).apply {
            leftMargin = dp(8)
            rightMargin = dp(8)
        })
        progRow.addView(miniDur)
        center.addView(progRow, LinearLayout.LayoutParams(-1, -2))

        bar.addView(center, LinearLayout.LayoutParams(0, -2, 0.44f))

        val right = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        right.addView(iconBtn("moon", if (MusicService.getSleepRemainingMin() > 0) GREEN else MUTED) {
            Sfx.click()
            openSleepTimerPicker()
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        right.addView(iconBtn("lyrics", MUTED) {
            Sfx.click()
            if (MusicService.currentTrack() != null) openNowPlaying(1)
            else act.toast(t("Putar lagu dulu untuk melihat lirik", "Play a song first to view lyrics"))
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        right.addView(iconBtn("queue", if (navTab == 3) GREEN else MUTED) {
            Sfx.click()
            navTab = 3
            rebuildNav()
            renderScreen(true)
        }, LinearLayout.LayoutParams(dp(34), dp(34)))

        val npBtn = label(t("Layar Penuh", "Now Playing"), 11, TXT, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = solidBox(SURFACE, 0, 14)
            setOnClickListener {
                Sfx.click()
                if (MusicService.currentTrack() != null) openNowPlaying(0)
                else act.toast(t("Ketuk lagu untuk memutar", "Tap a song to play"))
            }
        }
        Fx.press(npBtn)
        right.addView(npBtn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        bar.addView(right, LinearLayout.LayoutParams(0, -2, 0.24f))

        shell.addView(bar, LinearLayout.LayoutParams(-1, dp(72)))
        rootWrap.addView(shell, FrameLayout.LayoutParams(-1, -1))
    }

    private fun sideQuickCard(
        title: String,
        sub: String,
        icon: String,
        grad: IntArray,
        click: View.OnClickListener
    ): LinearLayout {
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = solidBox(0xFF141414.toInt(), 0, 8)
        }
        val sq = FrameLayout(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, grad)
            clipToOutline = true
            outlineProvider = roundOutline(4)
        }
        val iv = ImageView(act).apply {
            setImageDrawable(Ic(icon))
            setColorFilter(TXT)
        }
        sq.addView(iv, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        r.addView(sq, LinearLayout.LayoutParams(dp(34), dp(34)))

        val meta = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        val tt = label(title, 11, TXT, true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        val st = label(sub, 10, MUTED, false).apply { setSingleLine() }
        meta.addView(tt)
        meta.addView(st)
        r.addView(meta, LinearLayout.LayoutParams(0, -2, 1f))
        r.setOnClickListener(click)
        Fx.pressFlat(r)
        return r
    }

    private fun buildMobileShell() {
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false }
        contentHost = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(138))
        }
        scroll.addView(contentHost, FrameLayout.LayoutParams(-1, -2))
        rootWrap.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val dockWrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00080A10, 0xB8080A10.toInt(), 0xE8080A10.toInt())
            )
        }

        val miniOuter = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = solidBox(MINI_BG, 0x18FFFFFF, 8)
            clipToOutline = true
            outlineProvider = roundOutline(8)
        }
        val mop = LinearLayout.LayoutParams(-1, -2).apply {
            leftMargin = dp(8)
            rightMargin = dp(8)
        }

        val mini = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }

        miniArt = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = roundOutline(4)
        }
        mini.addView(miniArt, LinearLayout.LayoutParams(dp(40), dp(40)))

        val mMeta = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }
        miniTitle = label(t("Belum ada lagu diputar", "Nothing playing"), 13, TXT, true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        miniArtist = label(t("Ketuk lagu untuk memutar", "Tap a song to play"), 11, MUTED, false).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        mMeta.addView(miniTitle)
        mMeta.addView(miniArtist)
        mini.addView(mMeta, LinearLayout.LayoutParams(0, -2, 1f))

        miniHeart = ImageView(act).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { toggleCurrentFav() }
        }
        mini.addView(miniHeart, LinearLayout.LayoutParams(dp(36), dp(36)))

        miniPlay = ImageView(act).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener {
                Sfx.click()
                if (MusicService.queue.isEmpty() && currentList.isNotEmpty()) playAt(0)
                else if (MusicService.queue.isNotEmpty()) MusicService.send(act, "toggle", 0)
            }
        }
        mini.addView(miniPlay, LinearLayout.LayoutParams(dp(36), dp(36)))
        miniOuter.addView(mini)

        val progBg = FrameLayout(act).apply { setBackgroundColor(0x33FFFFFF) }
        val pFill = View(act).apply { setBackgroundColor(GREEN) }
        miniProgFill = pFill
        progBg.addView(pFill, FrameLayout.LayoutParams(0, -1))
        miniOuter.addView(progBg, LinearLayout.LayoutParams(-1, dp(2)))

        mini.setOnClickListener {
            if (MusicService.currentTrack() != null) openNowPlaying(0)
        }
        Fx.press(miniOuter)
        dockWrap.addView(miniOuter, mop)

        val nb = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(10))
        }
        navBar = nb
        dockWrap.addView(nb, LinearLayout.LayoutParams(-1, dp(56)))

        rootWrap.addView(dockWrap, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    private fun closeWithAnim() {
        rootWrap.animate().alpha(0f).translationY(dp(24).toFloat()).setDuration(220).setInterpolator(EASE_OUT)
            .withEndAction { dlg?.dismiss() }.start()
    }

    private fun renderScreen(animate: Boolean) {
        rowTitles.clear()
        contentHost.removeAllViews()
        when (navTab) {
            0 -> renderHome()
            1 -> renderSearch()
            2 -> renderLibrary()
            else -> renderQueue()
        }

        if (animate) {
            contentHost.alpha = 0f
            contentHost.translationY = dp(10).toFloat()
            contentHost.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(EASE_OUT).start()
        }
    }

    private fun refreshPlayingHighlight() {
        val cid = MusicService.currentId
        for ((k, v) in rowTitles) {
            val active = cid == k
            v.setTextColor(if (active) GREEN else TXT)
        }
    }

    private fun renderHome() {
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }

        if (!land) {
            top.addView(iconBtn("back", TXT) { Sfx.back(); closeWithAnim() }, LinearLayout.LayoutParams(dp(34), dp(34)))

            val av = FrameLayout(act).apply {
                background = solidBox(GREEN, 0x33FFFFFF, 17)
                addView(label("R", 13, DARK_TXT, true), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                setOnClickListener { Sfx.click(); openProfileSettings() }
            }
            Fx.press(av)
            top.addView(av, LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                leftMargin = dp(8)
                rightMargin = dp(10)
            })
        }

        val chips = arrayOf(t("Semua", "All"), t("Musik", "Music"), t("Favorit", "Favorites"))
        for (i in chips.indices) {
            val idx = i
            val active = homeChip == i
            val ch = label(chips[i], 12, if (active) DARK_TXT else TXT, active).apply {
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = solidBox(if (active) GREEN else SURFACE, 0, 18)
                setOnClickListener {
                    Sfx.click()
                    homeChip = idx
                    renderScreen(true)
                }
            }
            Fx.press(ch)
            val cp = LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = dp(8) }
            top.addView(ch, cp)
        }

        top.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))

        val favs = loadSavedList("music:favs")
        val rec = loadSavedList("music:recent")
        val feed = if (homeChip == 2) favs else onlineTracks
        currentList = feed

        if (feed.isNotEmpty()) {
            val shuf = label(t("Putar Acak", "Shuffle Play"), 12, DARK_TXT, true).apply {
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = solidBox(GREEN, 0, 18)
                setOnClickListener {
                    Sfx.click()
                    currentList = feed
                    pushQueue(feed)
                    MusicService.send(act, "shuffle", 0)
                    refreshPlayingHighlight()
                }
            }
            Fx.press(shuf)
            top.addView(shuf)
        }
        contentHost.addView(top)

        if (feed.isNotEmpty()) {
            val hero = feed[0]
            val heroCard = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFF1E3A5F.toInt(), 0xFF192438.toInt(), 0xFF1A1A1A.toInt())
                )
                clipToOutline = true
                outlineProvider = roundOutline(12)
            }

            val hArt = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = roundOutline(8)
            }
            loadThumb(hArt, hero)
            heroCard.addView(hArt, LinearLayout.LayoutParams(dp(if (land) 84 else 72), dp(if (land) 84 else 72)))

            val hMeta = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, dp(10), 0)
            }
            hMeta.addView(label(t("PILIHAN HARI INI", "TODAY'S PICK"), 10, GREEN, true))
            val ht = label(hero.title, if (land) 20 else 17, TXT, true).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, dp(2))
            }
            hMeta.addView(ht)
            val ha = label(hero.artist, 13, MUTED, false).apply { setSingleLine() }
            hMeta.addView(ha)
            heroCard.addView(hMeta, LinearLayout.LayoutParams(0, -2, 1f))

            val hPlay = FrameLayout(act).apply { background = solidBox(GREEN, 0, 22) }
            val hpIc = ImageView(act).apply {
                setImageDrawable(Ic("playfill"))
                setColorFilter(DARK_TXT)
            }
            hPlay.addView(hpIc, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            heroCard.addView(hPlay, LinearLayout.LayoutParams(dp(44), dp(44)))

            heroCard.setOnClickListener {
                Sfx.click()
                currentList = feed
                playAt(0)
            }
            Fx.press(heroCard)
            contentHost.addView(heroCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        }

        if (feed.isNotEmpty()) {
            val cols = if (land) 3 else 2
            val gridCount = Math.min(6, feed.size)
            val rows = (gridCount + cols - 1) / cols
            for (r in 0 until rows) {
                val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in 0 until cols) {
                    val idx = r * cols + c
                    if (idx < gridCount) {
                        val tr = feed[idx]
                        val card = LinearLayout(act).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = solidBox(CARD, 0, 6)
                        }

                        val iv = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                        loadThumb(iv, tr)
                        card.addView(iv, LinearLayout.LayoutParams(dp(48), dp(48)))

                        val tv = label(
                            tr.title,
                            12,
                            if (tr.id != null && tr.id == MusicService.currentId) GREEN else TXT,
                            true
                        ).apply {
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(dp(8), 0, dp(8), 0)
                        }
                        tr.id?.let { rowTitles["${it}_q$idx"] = tv }
                        card.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))

                        card.setOnClickListener {
                            Sfx.click()
                            currentList = feed
                            playAt(idx)
                        }
                        Fx.press(card)
                        val cp = LinearLayout.LayoutParams(0, dp(48), 1f).apply { if (c > 0) leftMargin = dp(8) }
                        row.addView(card, cp)
                    } else {
                        val sp = LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(8) }
                        row.addView(View(act), sp)
                    }
                }
                val rlp = LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = dp(8) }
                contentHost.addView(row, rlp)
            }
        }

        val mh = label(t("Jelajahi Mood & Genre", "Mood & Genre Mixes"), 17, TXT, true).apply {
            setPadding(0, dp(18), 0, dp(10))
        }
        contentHost.addView(mh)

        val moods = arrayOf(
            arrayOf("Pop Indonesia", "top hits pop indonesia", "0xFFE91E63", "0xFF560027"),
            arrayOf("Galau Hits", "lagu galau indonesia terbaru", "0xFF3949AB", "0xFF121858"),
            arrayOf("Phonk & Gaming", "phonk drift gaming music", "0xFF7B1FA2", "0xFF2A0845"),
            arrayOf("Lo-Fi Chill", "lofi chill beats study", "0xFF00897B", "0xFF003D33"),
            arrayOf("Rock & Metal", "rock hits energetic", "0xFFD84315", "0xFF4E0D00"),
            arrayOf("DJ & Remix", "dj remix jedag jedug viral", "0xFF1DB954", "0xFF0B4F24"),
            arrayOf("Indie & Akustik", "indie akustik indonesia santai", "0xFF0077B6", "0xFF023E8A")
        )
        val mhsv = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false }
        val mrow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in moods.indices) {
            val title = moods[i][0]
            val query = moods[i][1]
            val c1 = moods[i][2].substring(2).toLong(16).toInt()
            val c2 = moods[i][3].substring(2).toLong(16).toInt()
            val mc = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2))
            }
            mc.addView(label(title, 13, TXT, true))
            val sub = label(t("Putar Mix", "Play Mix"), 10, 0xCCFFFFFF.toInt(), false).apply {
                setPadding(0, dp(4), 0, 0)
            }
            mc.addView(sub)
            mc.setOnClickListener {
                Sfx.click()
                homeChip = 0
                recordGenrePref(query)
                runSearch(query)
            }
            Fx.press(mc)
            val mp = LinearLayout.LayoutParams(dp(134), dp(68)).apply { if (i > 0) leftMargin = dp(10) }
            mrow.addView(mc, mp)
        }
        mhsv.addView(mrow)
        contentHost.addView(mhsv)

        if (rec.isNotEmpty()) {
            val rh = label(t("Baru saja diputar", "Recently played"), 17, TXT, true).apply {
                setPadding(0, dp(18), 0, dp(10))
            }
            contentHost.addView(rh)

            val hsv = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false }
            val hrow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            val count = Math.min(rec.size, 10)
            for (i in 0 until count) {
                val tr = rec[i]
                val item = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
                val iv = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                loadThumb(iv, tr)
                item.addView(iv, LinearLayout.LayoutParams(dp(106), dp(106)))
                val tt = label(tr.title, 12, TXT, true).apply {
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                }
                item.addView(tt, LinearLayout.LayoutParams(dp(106), -2))
                val ta = label(tr.artist, 10, MUTED, false).apply {
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                }
                item.addView(ta, LinearLayout.LayoutParams(dp(106), -2))
                item.setOnClickListener {
                    Sfx.click()
                    currentList = rec
                    playAt(i)
                }
                Fx.press(item)
                val ip = LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = dp(12) }
                hrow.addView(item, ip)
            }
            hsv.addView(hrow)
            contentHost.addView(hsv)
        }

        val secTitle = if (homeChip == 2) {
            t("Lagu yang Disukai", "Liked Songs")
        } else if (lastQuery.isEmpty()) {
            t("Dibuat untukmu", "Made for you")
        } else {
            "${t("Hasil: ", "Results: ")}$lastQuery"
        }
        val sh = label(secTitle, 17, TXT, true).apply { setPadding(0, dp(18), 0, dp(10)) }
        contentHost.addView(sh)

        val homeFeed = if (feed.size > 12) feed.subList(0, 12) else feed
        renderTrackCollection(contentHost, homeFeed, searching && homeChip != 2)
    }

    private fun renderSearch() {
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (!land) top.addView(iconBtn("back", TXT) { Sfx.back(); closeWithAnim() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        top.addView(label((if (land) "" else "  ") + t("Cari", "Search"), 22, TXT, true))
        contentHost.addView(top)

        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(9), dp(10), dp(9))
            background = solidBox(TXT, 0, 8)
        }
        val bp = LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        }

        val mag = ImageView(act).apply {
            setImageDrawable(Ic("search"))
            setColorFilter(DARK_TXT)
        }
        bar.addView(mag, LinearLayout.LayoutParams(dp(18), dp(18)))

        val si = EditText(act).apply {
            background = null
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(DARK_TXT)
            setHintTextColor(0xFF555555.toInt())
            hint = t("Apa yang ingin kamu dengarkan?", "What do you want to listen to?")
            setText(lastQuery)
            textSize = 14f
            setPadding(dp(10), dp(2), dp(8), dp(2))
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    hideKb()
                    runSearch(text.toString())
                    true
                } else {
                    false
                }
            }
        }
        searchInput = si
        bar.addView(si, LinearLayout.LayoutParams(0, -2, 1f))

        val go = label(t("Cari", "Go"), 12, TXT, true).apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = solidBox(GREEN, 0, 14)
            setOnClickListener {
                hideKb()
                runSearch(si.text.toString())
            }
        }
        bar.addView(go)
        contentHost.addView(bar, bp)

        val genres = arrayOf("Pop Indonesia", "Galau", "Phonk", "Lo-Fi", "Alan Walker", "Taylor Swift", "Sheila On 7", "Tulus")
        val ghsv = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(16))
        }
        val grow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in genres.indices) {
            val g = genres[i]
            val tv = label(g, 12, TXT, true).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = solidBox(SURFACE, 0, 18)
                setOnClickListener {
                    Sfx.click()
                    runSearch(g)
                }
            }
            Fx.press(tv)
            val gp = LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = dp(8) }
            grow.addView(tv, gp)
        }
        ghsv.addView(grow)
        contentHost.addView(ghsv)

        currentList = onlineTracks
        renderTrackCollection(contentHost, onlineTracks, searching)
    }

    private fun renderLibrary() {
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }

        if (!land) {
            top.addView(iconBtn("back", TXT) { Sfx.back(); closeWithAnim() }, LinearLayout.LayoutParams(dp(34), dp(34)))
            val av = FrameLayout(act).apply {
                background = solidBox(GREEN, 0, 17)
                addView(label("R", 14, DARK_TXT, true), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            }
            top.addView(av, LinearLayout.LayoutParams(dp(32), dp(32)).apply { leftMargin = dp(8) })
        }
        top.addView(
            label((if (land) "" else "  ") + t("Pustaka Kamu", "Your Library"), 20, TXT, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        top.addView(iconBtn("plus", TXT) {
            Sfx.click()
            navTab = 1
            rebuildNav()
            renderScreen(true)
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        contentHost.addView(top)

        val chips = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(14))
        }
        val cNames = arrayOf(t("Semua", "All"), t("Favorit", "Liked Songs"), t("Riwayat", "Recently played"))
        for (i in cNames.indices) {
            val idx = i
            val active = libChip == i
            val tv = label(cNames[i], 12, if (active) DARK_TXT else TXT, active).apply {
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = solidBox(if (active) GREEN else SURFACE, 0, 18)
                setOnClickListener {
                    Sfx.click()
                    libChip = idx
                    renderScreen(true)
                }
            }
            val cp = LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = dp(8) }
            chips.addView(tv, cp)
        }
        contentHost.addView(chips)

        val favs = loadSavedList("music:favs")
        val rec = loadSavedList("music:recent")

        val cardsRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(16))
        }

        cardsRow.addView(
            libFeatureCard(
                t("Lagu yang Disukai", "Liked Songs"),
                "${favs.size} ${t("lagu", "songs")}",
                "heartfill",
                intArrayOf(0xFF450AF5.toInt(), 0xFF8E8EE5.toInt())
            ) {
                Sfx.click()
                if (favs.isEmpty()) {
                    libChip = 1
                    renderScreen(true)
                } else {
                    currentList = favs
                    playAt(0)
                }
            },
            LinearLayout.LayoutParams(0, dp(88), 1f)
        )

        cardsRow.addView(
            libFeatureCard(
                t("Riwayat Putar", "Recently Played"),
                "${rec.size} ${t("lagu", "songs")}",
                "clock",
                intArrayOf(0xFFB25900.toInt(), 0xFF3E2200.toInt())
            ) {
                Sfx.click()
                libChip = 2
                renderScreen(true)
            },
            LinearLayout.LayoutParams(0, dp(88), 1f).apply { leftMargin = dp(10) }
        )

        if (land) {
            cardsRow.addView(
                libFeatureCard(
                    t("Antrian Putar", "Play Queue"),
                    "${MusicService.queue.size} ${t("lagu", "songs")}",
                    "queue",
                    intArrayOf(0xFF0E7A38.toInt(), 0xFF072B14.toInt())
                ) {
                    Sfx.click()
                    navTab = 3
                    rebuildNav()
                    renderScreen(true)
                },
                LinearLayout.LayoutParams(0, dp(88), 1f).apply { leftMargin = dp(10) }
            )
        }
        contentHost.addView(cardsRow)

        val list: List<OnlineMusic.Track> = when (libChip) {
            1 -> favs
            2 -> rec
            else -> {
                val merged = ArrayList(favs)
                val seen = HashSet<String>()
                for (tr in merged) tr.id?.let { seen.add(it) }
                for (tr in rec) {
                    val id = tr.id
                    if (id != null && seen.add(id)) merged.add(tr)
                }
                merged
            }
        }

        if (list.isEmpty()) {
            val emptyCard = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(24), dp(20), dp(24))
                background = solidBox(0xFF1A1A1A.toInt(), 0x18FFFFFF, 12)
            }
            emptyCard.addView(label(t("Pustakamu masih kosong", "Your library is empty"), 15, TXT, true))
            val sub = label(
                t(
                    "Ketuk ikon hati pada lagu favoritmu atau cari lagu baru untuk mulai mengisi pustaka.",
                    "Tap the heart icon on your favorite tracks or search for new music."
                ),
                12,
                MUTED,
                false
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(14))
            }
            emptyCard.addView(sub)
            val explore = label(t("Jelajahi Musik", "Explore Music"), 12, DARK_TXT, true).apply {
                setPadding(dp(18), dp(9), dp(18), dp(9))
                background = solidBox(GREEN, 0, 18)
                setOnClickListener {
                    Sfx.click()
                    navTab = 0
                    rebuildNav()
                    renderScreen(true)
                }
            }
            Fx.press(explore)
            emptyCard.addView(explore)
            contentHost.addView(emptyCard)
            return
        }

        currentList = list
        renderTrackCollection(contentHost, list, false)
    }

    private fun libFeatureCard(
        title: String,
        sub: String,
        icon: String,
        grad: IntArray,
        click: View.OnClickListener
    ): LinearLayout {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, grad)
            clipToOutline = true
            outlineProvider = roundOutline(10)
        }

        val iv = ImageView(act).apply {
            setImageDrawable(Ic(icon))
            setColorFilter(TXT)
        }
        card.addView(iv, LinearLayout.LayoutParams(dp(22), dp(22)))

        card.addView(View(act), LinearLayout.LayoutParams(1, 0, 1f))
        val tt = label(title, 13, TXT, true).apply { setSingleLine() }
        card.addView(tt)
        card.addView(label(sub, 11, 0xCCFFFFFF.toInt(), false))
        card.setOnClickListener(click)
        Fx.press(card)
        return card
    }

    private fun renderQueue() {
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        if (!land) top.addView(iconBtn("back", TXT) { Sfx.back(); closeWithAnim() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        top.addView(
            label((if (land) "" else "  ") + t("Antrian Putar", "Play Queue"), 20, TXT, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        if (MusicService.queue.isNotEmpty()) {
            val shuf = label(t("Acak", "Shuffle"), 11, DARK_TXT, true).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = solidBox(GREEN, 0, 14)
                setOnClickListener { Sfx.click(); MusicService.send(act, "shuffle", 0) }
            }
            top.addView(shuf)
        }
        contentHost.addView(top)

        populateQueueViews(contentHost)
    }

    private fun populateQueueViews(host: LinearLayout) {
        if (MusicService.queue.isEmpty()) {
            val tv = label(
                t(
                    "Antrian masih kosong. Putar lagu atau ketuk '+' untuk menambahkan ke antrian.",
                    "Queue is empty. Play a song or tap '+' to add to queue."
                ),
                13,
                MUTED,
                false
            ).apply { setPadding(0, dp(16), 0, dp(16)) }
            host.addView(tv)
            return
        }

        val cur = MusicService.currentTrack()
        if (cur != null) {
            host.addView(label(t("Sedang Diputar", "Now Playing"), 13, GREEN, true))
            host.addView(buildQueueRow(cur, MusicService.currentIndex, true))
        }

        if (MusicService.queue.size > 1) {
            val nextH = label(t("Berikutnya di Antrian", "Next in Queue"), 13, MUTED, true).apply {
                setPadding(0, dp(12), 0, dp(4))
            }
            host.addView(nextH)
            for (i in MusicService.queue.indices) {
                if (i == MusicService.currentIndex) continue
                host.addView(buildQueueRow(MusicService.queue[i], i, false))
            }
        }
    }

    private fun buildQueueRow(tr: OnlineMusic.Track, idx: Int, isCurrent: Boolean): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
            if (isCurrent) background = solidBox(0xFF1D2B22.toInt(), 0x331DB954, 8)
        }

        val art = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        loadThumb(art, tr)
        row.addView(art, LinearLayout.LayoutParams(dp(42), dp(42)))

        val meta = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
        }
        val tt = label(tr.title, 13, if (isCurrent) GREEN else TXT, true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        val ta = label(tr.artist, 11, MUTED, false).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        meta.addView(tt)
        meta.addView(ta)
        row.addView(meta, LinearLayout.LayoutParams(0, -2, 1f))

        row.setOnClickListener {
            Sfx.click()
            MusicService.send(act, "play", idx)
            askIslandPermission()
        }
        if (isCurrent) return row
        val remove: () -> Unit = { MusicService.removeFromQueue(idx) }
        // A gamepad cannot swipe: X on the focused row does the same.
        row.setOnKeyListener { _, code, ev ->
            if (code != KeyEvent.KEYCODE_BUTTON_X) return@setOnKeyListener false
            if (ev.action == KeyEvent.ACTION_UP) remove()
            true
        }
        return swipeToDelete(row, remove, dp(22), dp(16), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun renderTrackCollection(host: LinearLayout, tracks: List<OnlineMusic.Track>, isLoading: Boolean) {
        if (isLoading && tracks.isEmpty()) {
            val tv = label(t("Mencari lagu...", "Searching tracks..."), 13, MUTED, false).apply {
                setPadding(0, dp(16), 0, dp(16))
            }
            host.addView(tv)
            return
        }
        if (tracks.isEmpty()) {
            val tv = label(t("Belum ada lagu di sini.", "No songs here yet."), 13, MUTED, false).apply {
                setPadding(0, dp(16), 0, dp(16))
            }
            host.addView(tv)
            return
        }

        if (land) {
            val rows = (tracks.size + 1) / 2
            for (r in 0 until rows) {
                val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in 0 until 2) {
                    val idx = r * 2 + c
                    if (idx < tracks.size) {
                        val card = buildTrackRow(tracks, idx, true)
                        val cp = LinearLayout.LayoutParams(0, -2, 1f).apply { if (c == 1) leftMargin = dp(10) }
                        row.addView(card, cp)
                    } else {
                        val sp = LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(10) }
                        row.addView(View(act), sp)
                    }
                }
                val rlp = LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = dp(8) }
                host.addView(row, rlp)
            }
        } else {
            for (i in tracks.indices) {
                host.addView(buildTrackRow(tracks, i, false))
            }
        }
    }

    private fun buildTrackRow(tracks: List<OnlineMusic.Track>, pos: Int, cardStyle: Boolean): LinearLayout {
        val tr = tracks[pos]
        val playing = tr.id != null && tr.id == MusicService.currentId

        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (cardStyle) {
                background = solidBox(0xFF1B1B1B.toInt(), 0, 8)
                setPadding(dp(8), dp(7), dp(6), dp(7))
            } else {
                setPadding(0, dp(8), 0, dp(8))
            }
        }

        val art = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        loadThumb(art, tr)
        row.addView(art, LinearLayout.LayoutParams(dp(46), dp(46)))

        val meta = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }
        val tTv = label(tr.title, 13, if (playing) GREEN else TXT, true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        tr.id?.let { rowTitles[it] = tTv }
        val aTv = label(tr.artist, 11, MUTED, false).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        meta.addView(tTv)
        meta.addView(aTv)
        row.addView(meta, LinearLayout.LayoutParams(0, -2, 1f))

        val addQ = ImageView(act).apply {
            setImageDrawable(Ic("plus"))
            setColorFilter(MUTED)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setOnClickListener {
                Sfx.click()
                MusicService.addToQueue(tr)
                act.toast("${t("Ditambahkan ke antrian: ", "Added to queue: ")}${tr.title}")
            }
        }
        row.addView(addQ, LinearLayout.LayoutParams(dp(30), dp(30)))

        val liked = isFav(tr.id)
        val fav = ImageView(act).apply {
            setImageDrawable(Ic(if (liked) "heartfill" else "heart"))
            setColorFilter(if (liked) GREEN else MUTED)
            setPadding(dp(6), dp(6), dp(4), dp(6))
            setOnClickListener { toggleFav(tr) }
        }
        row.addView(fav, LinearLayout.LayoutParams(dp(30), dp(30)))

        row.setOnClickListener {
            Sfx.click()
            currentList = tracks
            playAt(pos)
        }
        return row
    }

    private fun openNowPlaying(initialMode: Int) {
        if (nowDlg?.isShowing == true) return
        val nd = Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        nowDlg = nd
        nd.requestWindowFeature(Window.FEATURE_NO_TITLE)
        nd.window?.setBackgroundDrawable(ColorDrawable(BG))
        npMode = if (land) (if (initialMode == 2) 1 else 0) else initialMode

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (act.isOriginal()) intArrayOf(0xFF36272F.toInt(), 0xFF1C161A.toInt(), 0xFF121212.toInt()) else intArrayOf(0x6636272F, 0x331C161A, 0x00121212)
            )
            setPadding(dp(22), dp(12), dp(22), dp(if (land) 14 else 20))
        }

        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(iconBtn("back", TXT) { Sfx.back(); closeNowPlaying() }, LinearLayout.LayoutParams(dp(36), dp(36)))
        val hm = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        hm.addView(label(t("MEMUTAR DARI", "PLAYING FROM"), 10, MUTED, true))
        npSource = label("rXL", 12, TXT, true)
        hm.addView(npSource)
        top.addView(hm, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(iconBtn("moon", if (MusicService.getSleepRemainingMin() > 0) GREEN else TXT) {
            Sfx.click()
            openSleepTimerPicker()
        }, LinearLayout.LayoutParams(dp(36), dp(36)))
        if (!land) {
            top.addView(iconBtn("queue", TXT) { setPortraitNpMode(if (npMode == 2) 0 else 2) }, LinearLayout.LayoutParams(dp(36), dp(36)))
            top.addView(iconBtn("lyrics", TXT) { setPortraitNpMode(if (npMode == 1) 0 else 1) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        root.addView(top)

        npLyricsScroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            background = solidBox(0xFF1E3264.toInt(), 0, 12)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        npLyricsBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        npLyricsScroll.addView(npLyricsBox)

        npQueueScroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            background = solidBox(0xFF181818.toInt(), 0, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        npQueueBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        npQueueScroll.addView(npQueueBox)

        if (land) {
            val split = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }

            val leftCol = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }

            npArtWrap = FrameLayout(act)
            npArt = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = roundOutline(10)
            }
            npArtWrap.addView(npArt, FrameLayout.LayoutParams(dp(176), dp(176), Gravity.CENTER))
            leftCol.addView(npArtWrap, LinearLayout.LayoutParams(-1, 0, 1f))
            addNowPlayingControls(leftCol, -1)
            split.addView(leftCol, LinearLayout.LayoutParams(0, -1, 0.45f))

            val rightCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val tabs = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(10))
            }
            val tl = label(t("Lirik", "Lyrics"), 13, TXT, true).apply {
                setPadding(dp(16), dp(7), dp(16), dp(7))
                setOnClickListener { Sfx.click(); setDesktopNpPanel(0) }
            }
            val tq = label(t("Antrian", "Queue"), 13, TXT, true).apply {
                setPadding(dp(16), dp(7), dp(16), dp(7))
                setOnClickListener { Sfx.click(); setDesktopNpPanel(1) }
            }
            npTabLyrics = tl
            npTabQueue = tq
            tabs.addView(tl)
            tabs.addView(tq, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
            rightCol.addView(tabs)

            val panelStage = FrameLayout(act).apply {
                addView(npLyricsScroll, FrameLayout.LayoutParams(-1, -1))
                addView(npQueueScroll, FrameLayout.LayoutParams(-1, -1))
            }
            rightCol.addView(panelStage, LinearLayout.LayoutParams(-1, 0, 1f))

            split.addView(rightCol, LinearLayout.LayoutParams(0, -1, 0.55f).apply { leftMargin = dp(20) })
            root.addView(split, LinearLayout.LayoutParams(-1, 0, 1f))
            setDesktopNpPanel(npMode)
        } else {
            val stage = FrameLayout(act)
            val artSz = Math.min(act.resources.displayMetrics.widthPixels - dp(56), dp(310))
            npArtWrap = FrameLayout(act)
            npArt = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = roundOutline(8)
            }
            npArtWrap.addView(npArt, FrameLayout.LayoutParams(artSz, artSz, Gravity.CENTER))
            stage.addView(npArtWrap, FrameLayout.LayoutParams(-1, -1))
            stage.addView(npLyricsScroll, FrameLayout.LayoutParams(-1, -1))
            stage.addView(npQueueScroll, FrameLayout.LayoutParams(-1, -1))

            root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                topMargin = dp(16)
                bottomMargin = dp(16)
            })
            addNowPlayingControls(root, -1)
            setPortraitNpMode(npMode)
        }

        val npHolder = FrameLayout(act).apply {
            setBackgroundColor(BG)
            if (!act.isOriginal()) addView(LiquidBackdrop(act, GREEN), FrameLayout.LayoutParams(-1, -1))
            addView(root, FrameLayout.LayoutParams(-1, -1))
        }
        nd.setContentView(npHolder)
        nd.window?.setLayout(-1, -1)
        fitBars(npHolder, root)
        nd.setOnKeyListener { _, key, e ->
            if ((key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                closeNowPlaying()
                true
            } else {
                false
            }
        }

        root.translationY = dp(240).toFloat()
        root.alpha = 0f
        nd.show()
        act.immerse(nd.window)
        root.animate().translationY(0f).alpha(1f).setDuration(320).setInterpolator(EASE_OUT).start()

        syncNowPlaying()
    }

    private fun addNowPlayingControls(host: LinearLayout, widthPx: Int) {
        val info = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val im = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        npTitle = label("", if (land) 18 else 20, TXT, true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        npArtist = label("", 13, MUTED, false).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        im.addView(npTitle)
        im.addView(npArtist)
        info.addView(im, LinearLayout.LayoutParams(0, -2, 1f))

        npHeart = ImageView(act).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { toggleCurrentFav() }
        }
        info.addView(npHeart, LinearLayout.LayoutParams(dp(40), dp(40)))
        host.addView(info, LinearLayout.LayoutParams(widthPx, -2))

        val sk = SeekBar(act).apply {
            setPadding(0, dp(8), 0, dp(2))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                    if (user) npPos.text = fmtTime(p)
                }

                override fun onStartTrackingTouch(s: SeekBar) {
                    npSeeking = true
                }

                override fun onStopTrackingTouch(s: SeekBar) {
                    npSeeking = false
                    MusicService.seekTo(s.progress)
                }
            })
        }
        npSeek = sk
        host.addView(sk, LinearLayout.LayoutParams(widthPx, -2))

        val times = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        npPos = label("0:00", 11, MUTED, false)
        npDur = label("0:00", 11, MUTED, false)
        times.addView(npPos, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(npDur)
        host.addView(times, LinearLayout.LayoutParams(widthPx, -2))

        val ctrl = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(if (land) 8 else 14), 0, dp(if (land) 2 else 10))
        }

        npShuffle = ctrlIcon("shuffle", 20, MUTED) {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "shuffle", 0)
        }
        val pv = ctrlIcon("prev", 26, TXT) {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "prev", 0)
        }
        val btnSz = dp(if (land) 56 else 64)
        val plWrap = FrameLayout(act).apply {
            background = solidBox(TXT, 0, if (land) 28 else 32)
        }
        npPlay = ImageView(act).apply { setColorFilter(DARK_TXT) }
        plWrap.addView(npPlay, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        plWrap.setOnClickListener {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "toggle", 0)
        }
        Fx.press(plWrap)
        val nx = ctrlIcon("next", 26, TXT) {
            Sfx.click()
            if (MusicService.queue.isNotEmpty()) MusicService.send(act, "next", 0)
        }
        npRepeat = ctrlIcon("repeat", 20, if (MusicService.repeatOne) GREEN else MUTED) {
            Sfx.click()
            MusicService.repeatOne = !MusicService.repeatOne
            npRepeat.setColorFilter(if (MusicService.repeatOne) GREEN else MUTED)
            act.toast(if (MusicService.repeatOne) t("Ulangi lagu aktif", "Repeat one on") else t("Ulangi mati", "Repeat off"))
        }

        ctrl.addView(npShuffle, LinearLayout.LayoutParams(dp(44), dp(44)))
        ctrl.addView(pv, LinearLayout.LayoutParams(dp(50), dp(50)))
        ctrl.addView(plWrap, LinearLayout.LayoutParams(btnSz, btnSz).apply {
            leftMargin = dp(10)
            rightMargin = dp(10)
        })
        ctrl.addView(nx, LinearLayout.LayoutParams(dp(50), dp(50)))
        ctrl.addView(npRepeat, LinearLayout.LayoutParams(dp(44), dp(44)))
        host.addView(ctrl)
    }

    private fun setDesktopNpPanel(mode: Int) {
        npMode = mode
        val showLyr = mode == 0
        npLyricsScroll.visibility = if (showLyr) View.VISIBLE else View.GONE
        npQueueScroll.visibility = if (showLyr) View.GONE else View.VISIBLE
        npTabLyrics?.background = solidBox(if (showLyr) GREEN else SURFACE, 0, 16)
        npTabLyrics?.setTextColor(if (showLyr) DARK_TXT else TXT)
        npTabQueue?.background = solidBox(if (!showLyr) GREEN else SURFACE, 0, 16)
        npTabQueue?.setTextColor(if (!showLyr) DARK_TXT else TXT)
        if (showLyr) loadLyricsForCurrent()
        else refreshNpQueue()
    }

    private fun setPortraitNpMode(mode: Int) {
        npMode = mode
        Sfx.click()
        npArtWrap.visibility = if (mode == 0) View.VISIBLE else View.GONE
        npLyricsScroll.visibility = if (mode == 1) View.VISIBLE else View.GONE
        npQueueScroll.visibility = if (mode == 2) View.VISIBLE else View.GONE
        if (mode == 1) loadLyricsForCurrent()
        else if (mode == 2) refreshNpQueue()
    }

    private fun refreshNpQueue() {
        npQueueBox.removeAllViews()
        populateQueueViews(npQueueBox)
    }

    private fun closeNowPlaying() {
        val nd = nowDlg ?: return
        if (!nd.isShowing) return
        val v = nd.window?.decorView ?: return
        v.animate().translationY(dp(220).toFloat()).alpha(0f).setDuration(220).setInterpolator(EASE_OUT)
            .withEndAction { nd.dismiss() }.start()
    }

    private fun openSleepTimerPicker() {
        val labels = arrayOf(t("Mati", "Off"), "15m", "30m", "60m")
        val mins = intArrayOf(0, 15, 30, 60)
        val rem = MusicService.getSleepRemainingMin()
        val sub = if (rem > 0) {
            t("Aktif · sisa ${rem}m", "Active · ${rem}m left")
        } else {
            t("Hentikan musik otomatis", "Stop music automatically")
        }
        act.ios(t("Waktu Tidur", "Sleep Timer"), sub, labels) { idx ->
            MusicService.setSleepTimerMinutes(act, mins[idx])
            act.toast(if (mins[idx] > 0) "${t("Waktu tidur: ", "Sleep timer: ")}${mins[idx]}m" else t("Waktu tidur dimatikan", "Sleep timer off"))
        }
    }

    private fun renderLyricsBox() {
        npLyricViews.clear()
        npLyricTrViews.clear()
        activeLyricIdx = -1
        npLyricsBox.removeAllViews()

        if (npLyrics.isEmpty()) {
            npLyricsBox.addView(label(t("Lirik tidak tersedia untuk lagu ini.", "Lyrics not available for this song."), 16, 0xCCFFFFFF.toInt(), true))
            return
        }

        val showTr = npLyricsTrackId == npLyricsTrTrackId && npLyricsTrId.isNotEmpty()
        for (i in npLyrics.indices) {
            val ln = npLyrics[i]
            val tv = label(ln.text, if (land) 18 else 20, 0x88FFFFFF.toInt(), true).apply {
                setPadding(0, dp(if (showTr) 6 else 7), 0, dp(if (showTr) 1 else 7))
                setLineSpacing(dp(2).toFloat(), 1.1f)
                if (ln.timeMs >= 0) setOnClickListener { MusicService.seekTo(ln.timeMs) }
            }
            npLyricViews.add(tv)
            npLyricsBox.addView(tv)

            if (showTr && i < npLyricsTrId.size) {
                val tLine = npLyricsTrId[i]
                if (tLine.isNotEmpty() && !tLine.equals(ln.text.trim(), ignoreCase = true)) {
                    val trTv = label(tLine, if (land) 13 else 14, 0x88D8E6FF.toInt(), false).apply {
                        setTypeface(null, Typeface.ITALIC)
                        setPadding(0, 0, 0, dp(8))
                        if (ln.timeMs >= 0) setOnClickListener { MusicService.seekTo(ln.timeMs) }
                    }
                    npLyricTrViews.add(trTv)
                    npLyricsBox.addView(trTv)
                } else {
                    npLyricTrViews.add(null)
                }
            }
        }
    }

    private fun loadLyricsForCurrent() {
        val cur = MusicService.currentTrack() ?: return
        if (cur.id != null && cur.id == npLyricsTrackId && npLyrics.isNotEmpty()) return
        npLyricsTrackId = cur.id ?: ""
        npLyrics = ArrayList()
        npLyricsTrId = ArrayList()
        npLyricsTrTrackId = ""
        npLyricViews.clear()
        npLyricTrViews.clear()
        activeLyricIdx = -1
        npLyricsBox.removeAllViews()
        npLyricsBox.addView(label(t("Memuat lirik...", "Loading lyrics..."), 16, 0xCCFFFFFF.toInt(), true))

        Thread {
            val lines = OnlineMusic.fetchLyrics(cur.title, cur.artist)
            act.runOnUiThread {
                if (nowDlg?.isShowing != true || npLyricsTrackId != cur.id) return@runOnUiThread
                npLyrics = lines
                renderLyricsBox()
                if (lines.isNotEmpty()) {
                    val tid = npLyricsTrackId
                    val srcLines = ArrayList(lines)
                    Thread {
                        val tr = OnlineMusic.translateLinesToId(srcLines)
                        if (tr.isEmpty()) return@Thread
                        act.runOnUiThread {
                            if (nowDlg?.isShowing != true || tid != npLyricsTrackId) return@runOnUiThread
                            npLyricsTrId = tr
                            npLyricsTrTrackId = tid
                            renderLyricsBox()
                        }
                    }.start()
                }
            }
        }.start()
    }

    private fun syncNowPlaying() {
        val cur = MusicService.currentTrack() ?: return
        npSource.text = cur.artist
        npTitle.text = cur.title
        npArtist.text = if (MusicService.isLoading) t("Memuat stream...", "Loading stream...") else cur.artist
        loadThumb(npArt, cur)
        val liked = isFav(cur.id)
        npHeart.setImageDrawable(Ic(if (liked) "heartfill" else "heart"))
        npHeart.setColorFilter(if (liked) GREEN else TXT)
        npPlay.setImageDrawable(Ic(if (MusicService.isPlaying) "pause" else "playfill"))
        if ((land && npMode == 0) || (!land && npMode == 1)) {
            if (npLyricsTrackId != cur.id) loadLyricsForCurrent()
        }
        if ((land && npMode == 1) || (!land && npMode == 2)) refreshNpQueue()
        syncNowPlayingProgress()
    }

    private fun syncNowPlayingProgress() {
        val sk = npSeek ?: return
        if (npSeeking) return
        val dur = MusicService.currentDurMs()
        val pos = MusicService.currentPosMs()
        if (dur > 0) {
            sk.max = dur
            sk.progress = Math.min(pos, dur)
            npDur.text = fmtTime(dur)
        } else {
            sk.max = 100
            sk.progress = 0
            npDur.text = "0:00"
        }
        npPos.text = fmtTime(pos)

        val lyricsVisible = (land && npMode == 0) || (!land && npMode == 1)
        if (lyricsVisible && npLyrics.isNotEmpty() && npLyrics.size == npLyricViews.size) {
            var active = -1
            for (i in npLyrics.indices) {
                val tm = npLyrics[i].timeMs
                if (tm >= 0 && pos >= tm) active = i
            }
            if (active != activeLyricIdx) {
                activeLyricIdx = active
                for (i in npLyricViews.indices) {
                    val tv = npLyricViews[i]
                    val isAct = i == active
                    tv.setTextColor(if (isAct) TXT else if (i < active) 0x66FFFFFF else 0x99FFFFFF.toInt())
                    if (isAct) npLyricsScroll.smoothScrollTo(0, Math.max(0, tv.top - dp(90)))
                }
            }
        }
    }

    private fun updateMiniProgress() {
        val fill = miniProgFill ?: return
        val parent = fill.parent as? View ?: return
        val pw = parent.width
        val dur = MusicService.currentDurMs()
        val pos = MusicService.currentPosMs()
        val pStr = fmtTime(pos)
        val dStr = fmtTime(dur)
        miniPos?.let { if (it.text.toString() != pStr) it.text = pStr }
        miniDur?.let { if (it.text.toString() != dStr) it.text = dStr }
        if (pw <= 0) return
        val frac = if (dur > 0) Math.min(1f, Math.max(0f, pos / dur.toFloat())) else 0f
        val lp = fill.layoutParams
        if (lp.width != -1) {
            lp.width = -1
            fill.layoutParams = lp
        }
        fill.pivotX = 0f
        fill.scaleX = frac
    }

    private fun fmtTime(ms: Int): String {
        val sec = Math.max(0, ms / 1000)
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
    }

    private fun ctrlIcon(ic: String, szDp: Int, col: Int, click: View.OnClickListener): ImageView {
        val pad = dp(Math.max(4, (44 - szDp) / 2))
        return ImageView(act).apply {
            setImageDrawable(Ic(ic))
            setColorFilter(col)
            setPadding(pad, pad, pad, pad)
            setOnClickListener(click)
            Fx.press(this)
        }
    }

    private fun rebuildNav() {
        val labels = arrayOf(t("Beranda", "Home"), t("Cari", "Search"), t("Pustaka", "Library"), t("Antrian", "Queue"))
        val icons = arrayOf("home", "search", "music", "queue")
        val side = sideNavBox
        if (land && side != null) {
            side.removeAllViews()
            for (i in labels.indices) {
                val idx = i
                val active = navTab == i
                val item = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                    if (active) background = solidBox(0xFF1F1F1F.toInt(), 0, 8)
                }

                val iv = ImageView(act).apply {
                    setImageDrawable(Ic(icons[i]))
                    setColorFilter(if (active) GREEN else MUTED)
                }
                item.addView(iv, LinearLayout.LayoutParams(dp(18), dp(18)))

                val tv = label(labels[i], 13, if (active) TXT else MUTED, active).apply {
                    setPadding(dp(10), 0, 0, 0)
                }
                item.addView(tv)

                item.setOnClickListener {
                    if (navTab == idx) return@setOnClickListener
                    Sfx.click()
                    navTab = idx
                    rebuildNav()
                    renderScreen(true)
                }
                Fx.pressFlat(item)
                val ip = LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(4) }
                side.addView(item, ip)
            }
            return
        }

        val nb = navBar ?: return
        nb.removeAllViews()
        for (i in labels.indices) {
            val idx = i
            val active = navTab == i
            val item = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }

            val iv = ImageView(act).apply {
                setImageDrawable(Ic(icons[i]))
                setColorFilter(if (active) TXT else MUTED)
            }
            item.addView(iv, LinearLayout.LayoutParams(dp(20), dp(20)))

            val tv = label(labels[i], 10, if (active) TXT else MUTED, active).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            }
            item.addView(tv, LinearLayout.LayoutParams(-2, -2))

            item.setOnClickListener {
                if (navTab == idx) return@setOnClickListener
                Sfx.click()
                navTab = idx
                rebuildNav()
                renderScreen(true)
            }
            nb.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun runSearch(query: String?) {
        val isInitialAuto = query.isNullOrBlank()
        val q = if (isInitialAuto) pickPersonalizedQuery() else query!!.trim()
        lastQuery = if (isInitialAuto) "" else q
        if (!isInitialAuto) recordGenrePref(q)
        searching = true
        renderScreen(true)

        Thread {
            val res = OnlineMusic.search(q)
            if (isInitialAuto && res.size > 2) {
                Collections.shuffle(res, Random())
            }
            act.runOnUiThread {
                if (dlg?.isShowing != true) return@runOnUiThread
                searching = false
                onlineTracks = res
                renderScreen(true)
            }
        }.start()
    }

    private fun pickPersonalizedQuery(): String {
        val defaults = arrayOf(
            "lagu viral tiktok indonesia terbaru 2025 2026",
            "top 50 indonesia viral hits bernadya mahalini",
            "trending global hits sabrina carpenter bruno mars lady gaga",
            "tulus sal priadi hindia pamungkas",
            "the weeknd billie eilish dua lipa sza",
            "sheila on 7 dewa 19 noah peterpan",
            "phonk viral tiktok dj remix hits"
        )
        return try {
            val stats = JSONObject(pref.getString("music:genre_stats", "{}") ?: "{}")
            val weighted = ArrayList<String>()
            val keys = stats.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val cnt = Math.min(8, Math.max(1, stats.optInt(k, 1)))
                for (i in 0 until cnt) weighted.add(k)
            }
            val rnd = Random()
            if (weighted.isNotEmpty() && rnd.nextInt(100) < 72) {
                weighted[rnd.nextInt(weighted.size)]
            } else {
                defaults[rnd.nextInt(defaults.size)]
            }
        } catch (_: Exception) {
            defaults[Random().nextInt(defaults.size)]
        }
    }

    private fun recordGenrePref(key: String?) {
        if (key.isNullOrBlank()) return
        val k = key.trim().lowercase(Locale.US)
        try {
            val stats = JSONObject(pref.getString("music:genre_stats", "{}") ?: "{}")
            stats.put(k, stats.optInt(k, 0) + 1)
            pref.edit().putString("music:genre_stats", stats.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun topGenreLabel(): String = try {
        val stats = JSONObject(pref.getString("music:genre_stats", "{}") ?: "{}")
        var best = "-"
        var max = 0
        val keys = stats.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = stats.optInt(k, 0)
            if (v > max) {
                max = v
                best = k
            }
        }
        best
    } catch (_: Exception) {
        "-"
    }

    private fun openProfileSettings() {
        val pd = Dialog(act, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        pd.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val overlay = FrameLayout(act).apply {
            setBackgroundColor(Lq.DIM)
            setOnClickListener { pd.dismiss() }
        }

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = solidBox(0xE8181A22.toInt(), 0x38FFFFFF, 18)
            setOnClickListener { }
        }

        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val av = FrameLayout(act).apply {
            background = solidBox(GREEN, 0, 22)
            addView(label("R", 18, DARK_TXT, true), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        head.addView(av, LinearLayout.LayoutParams(dp(44), dp(44)))

        val hm = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        hm.addView(label("rXL Music", 17, TXT, true))
        val plays = pref.getInt("music:plays", 0)
        val favCnt = loadSavedList("music:favs").size
        hm.addView(label("$plays ${t("diputar", "plays")}  ·  $favCnt ${t("favorit", "liked")}", 12, MUTED, false))
        head.addView(hm, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(iconBtn("close", MUTED) { Sfx.back(); pd.dismiss() }, LinearLayout.LayoutParams(dp(32), dp(32)))
        card.addView(head)

        val tg = label("${t("Tema favorit: ", "Top theme: ")}${topGenreLabel()}", 11, MUTED, false).apply {
            setPadding(0, dp(10), 0, dp(12))
        }
        card.addView(tg)

        val sep = View(act).apply { setBackgroundColor(Lq.DIV) }
        card.addView(sep, LinearLayout.LayoutParams(-1, Math.max(1, dp(1))))

        val refreshBtn = label(t("Acak Ulang Beranda", "Shuffle Home Feed"), 12, DARK_TXT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = solidBox(GREEN, 0, 12)
            setOnClickListener {
                Sfx.click()
                pd.dismiss()
                navTab = 0
                rebuildNav()
                runSearch("")
            }
        }
        Fx.press(refreshBtn)
        card.addView(refreshBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        if (false) {
            val ovBtn = label(t("Izinkan Dynamic Island di Game", "Allow In-Game Dynamic Island"), 12, TXT, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = solidBox(0x22FFFFFF, 0x38FFFFFF, 12)
                setOnClickListener {
                    Sfx.click()
                    pd.dismiss()
                    act.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${act.packageName}")))
                }
            }
            Fx.press(ovBtn)
            card.addView(ovBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }

        val resetBtn = label(t("Reset Preferensi Genre", "Reset Genre Preferences"), 12, 0xFFFF8A80.toInt(), true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = solidBox(0x18FF453A, 0x33FF6961, 12)
            setOnClickListener {
                Sfx.click()
                pref.edit().remove("music:genre_stats").apply()
                act.toast(t("Preferensi genre direset", "Genre preferences reset"))
                pd.dismiss()
            }
        }
        Fx.press(resetBtn)
        card.addView(resetBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        overlay.addView(card, FrameLayout.LayoutParams(dp(if (land) 420 else 340), -2, Gravity.CENTER))
        pd.setContentView(overlay)
        pd.show()
        act.immerse(pd.window)
        Fx.pop(card, 0)
    }

    private fun playAt(pos: Int) {
        if (pos < 0 || pos >= currentList.size) return
        val tr = currentList[pos]
        recordRecent(tr)
        val artist = tr.artist
        if (!artist.isNullOrEmpty() && artist != "Music") recordGenrePref(artist)
        pushQueue(currentList)
        MusicService.send(act, "play", pos)
        refreshPlayingHighlight()
        askIslandPermission()
    }

    /** Sekali per sesi: saat musik diputar tanpa izin overlay, buka halaman izinnya. */
    private fun askIslandPermission() {
        if (true) return
        islandAsked = true
        act.toast(
            act.t(
                "Aktifkan 'Tampil di atas aplikasi lain' untuk Dynamic Island",
                "Enable 'Display over other apps' for Dynamic Island"
            )
        )
        runCatching {
            act.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${act.packageName}")))
        }
    }

    private fun loadSavedList(key: String): MutableList<OnlineMusic.Track> {
        val out = ArrayList<OnlineMusic.Track>()
        try {
            val arr = JSONArray(pref.getString(key, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id.isNotEmpty()) {
                    out.add(OnlineMusic.Track().apply {
                        this.id = id
                        title = o.optString("title", "Unknown")
                        artist = o.optString("artist", "Music")
                        thumbUrl = o.optString("thumb", "")
                    })
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun saveList(key: String, list: List<OnlineMusic.Track>) {
        val arr = JSONArray()
        for (tr in list) {
            try {
                arr.put(JSONObject().apply {
                    put("id", tr.id)
                    put("title", tr.title)
                    put("artist", tr.artist)
                    put("thumb", tr.thumbUrl ?: "")
                })
            } catch (_: Exception) {
            }
        }
        pref.edit().putString(key, arr.toString()).apply()
    }

    private fun recordRecent(tr: OnlineMusic.Track?) {
        val id = tr?.id ?: return
        var rec: MutableList<OnlineMusic.Track> = loadSavedList("music:recent")
        rec.removeAll { it.id == id }
        rec.add(0, tr)
        if (rec.size > 30) rec = rec.subList(0, 30)
        saveList("music:recent", rec)
    }

    private fun refreshFavCache() {
        favIds.clear()
        for (tr in loadSavedList("music:favs")) {
            val id = tr.id
            if (!id.isNullOrEmpty()) favIds.add(id)
        }
    }

    private fun isFav(id: String?): Boolean = !id.isNullOrEmpty() && favIds.contains(id)

    private fun toggleFav(tr: OnlineMusic.Track?) {
        val id = tr?.id ?: return
        val favs = loadSavedList("music:favs")
        val existed = favs.removeAll { it.id == id }
        if (!existed) favs.add(0, tr)
        saveList("music:favs", favs)
        refreshFavCache()
        Sfx.click()
        renderScreen(false)
        updateMiniPlayer()
        if (nowDlg?.isShowing == true) syncNowPlaying()
    }

    private fun toggleCurrentFav() {
        MusicService.currentTrack()?.let { toggleFav(it) }
    }

    private fun updateMiniPlayer() {
        val cur = MusicService.currentTrack()
        if (cur != null) {
            miniTitle.text = cur.title
            miniArtist.text = if (MusicService.isLoading) t("Memuat stream...", "Loading stream...") else cur.artist
            loadThumb(miniArt, cur)
            val liked = isFav(cur.id)
            miniHeart.setImageDrawable(Ic(if (liked) "heartfill" else "heart"))
            miniHeart.setColorFilter(if (liked) GREEN else MUTED)
        } else {
            miniTitle.text = t("Belum ada lagu diputar", "Nothing playing")
            miniArtist.text = t("Ketuk lagu untuk memutar", "Tap a song to play")
            setPlaceholderArt(miniArt)
            miniHeart.setImageDrawable(Ic("heart"))
            miniHeart.setColorFilter(MUTED)
        }
        miniPlay.setImageDrawable(Ic(if (MusicService.isPlaying) "pause" else "playfill"))
        miniPlay.setColorFilter(if (land) DARK_TXT else TXT)
        updateMiniProgress()
    }

    private fun pushQueue(q: List<OnlineMusic.Track>) {
        MusicService.queue.clear()
        MusicService.queue.addAll(q)
    }

    private fun hideKb() {
        val si = searchInput ?: return
        val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(si.windowToken, 0)
    }

    private fun loadThumb(iv: ImageView, tr: OnlineMusic.Track) {
        val key = tr.thumbUrl ?: ""
        iv.tag = key
        if (key.isEmpty()) {
            setPlaceholderArt(iv)
            return
        }
        val cached = OnlineMusic.THUMB_CACHE.get(key)
        if (cached != null) {
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageBitmap(cached)
            iv.colorFilter = null
            iv.background = null
            return
        }
        setPlaceholderArt(iv)
        THUMB_EXEC.execute {
            val bmp: Bitmap = OnlineMusic.fetchThumb(key) ?: return@execute
            act.runOnUiThread {
                if (key == iv.tag) {
                    iv.scaleType = ImageView.ScaleType.CENTER_CROP
                    iv.setImageBitmap(bmp)
                    iv.colorFilter = null
                    iv.background = null
                }
            }
        }
    }

    private fun setPlaceholderArt(iv: ImageView) {
        iv.setImageDrawable(Ic("music"))
        iv.setColorFilter(MUTED)
        iv.background = solidBox(SURFACE, 0, 4)
        iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
    }

    private fun iconBtn(icon: String, color: Int, click: View.OnClickListener): FrameLayout = FrameLayout(act).apply {
        val iv = ImageView(act).apply {
            setImageDrawable(Ic(icon))
            setColorFilter(color)
        }
        addView(iv, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        setOnClickListener(click)
        Fx.press(this)
    }

    private fun label(text: String?, sp: Int, color: Int, bold: Boolean): TextView = TextView(act).apply {
        this.text = text
        textSize = sp.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun roundOutline(radDp: Int): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            o.setRoundRect(0, 0, v.width, v.height, dp(radDp).toFloat())
        }
    }

    internal fun isOpen(): Boolean = dlg?.isShowing == true

    internal fun close() {
        closeWithAnim()
    }

    private fun fitBars(wrap: View, content: View) {
        wrap.setOnApplyWindowInsetsListener { _, insets ->
            val top: Int
            val bottom: Int
            val left: Int
            val right: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                top = b.top; bottom = b.bottom; left = b.left; right = b.right
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                left = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                right = insets.systemWindowInsetRight
            }
            content.setPadding(left, top, right, bottom)
            insets
        }
        wrap.requestApplyInsets()
    }

    companion object {
        private const val BG = 0xFF121212.toInt()
        private const val SIDEBAR_BG = 0xFF090909.toInt()
        private const val SURFACE = 0xFF242424.toInt()
        private const val CARD = 0xFF2A2A2A.toInt()
        private const val MINI_BG = 0xFF282828.toInt()
        private const val GREEN = 0xFF1DB954.toInt()
        private const val TXT = 0xFFFFFFFF.toInt()
        private const val MUTED = 0xFFB3B3B3.toInt()
        private const val DARK_TXT = 0xFF000000.toInt()

        private val THUMB_EXEC = Executors.newFixedThreadPool(4)
        private val TICK = Handler(Looper.getMainLooper())
        private val EASE_OUT: Interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

        @JvmStatic
        private var islandAsked = false

        fun show(act: Activity, pref: SharedPreferences, tint: Int) {
            MusicUi(act, pref, tint).open()
        }
    }
}

private fun Activity.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
private fun Activity.isOriginal(): Boolean = false
private fun Activity.t(id: String, en: String): String = id
private fun Activity.toast(msg: String) = runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
private fun Activity.immerse(w: Window?) = Rxl.immerse(w)
private fun Activity.ios(title: String, sub: String?, labels: Array<String>, onPick: (Int) -> Unit) {
    val list = Rxl.column(this)
    var dialog: android.app.Dialog? = null
    labels.forEachIndexed { which, label ->
        list.addView(Rxl.pill(this, label) { dialog?.dismiss(); onPick(which) })
    }
    val scroll = android.widget.ScrollView(this).apply { addView(list) }
    dialog = Rxl.sheet(this, title, sub.orEmpty(), scroll, null, Rxl.RED, "Batal", {}, true) {}
}
