package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import nsun5.port.Lq
import nsun5.port.Rxl
import nsun5.port.data.EngineSettings
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

/** Menu jeda dalam game yang ringkas, simpel, dan elegan bergaya iOS Liquid Glass. */
class GameMenuHost(
    context: Context,
    val state: GameMenuState,
    private val actions: GameMenuActions,
) : FrameLayout(context) {
    private val card = Rxl.column(context)
    private val subtitle = Rxl.text(context, "", 11f, Rxl.DIM)
    private val scroll = ScrollView(context)
    private val content = Rxl.column(context)

    init {
        setBackgroundColor(Color.argb(120, 4, 6, 12))
        isClickable = true
        isFocusable = true
        visibility = GONE
        setOnClickListener { actions.resume() }

        card.background = Rxl.liquid(context, 26, 0, Lq.T_CARD)
        card.elevation = dp(18).toFloat()
        card.setPadding(dp(18), dp(16), dp(18), dp(14))
        card.setOnClickListener { }

        val head = Rxl.line(context)
        val titles = Rxl.column(context)
        titles.addView(
            Rxl.text(context, if (state.online) "NSUN5 · ONLINE" else "NSUN5 · PAUSED", 9.5f, Rxl.ORANGE, 700)
                .apply { letterSpacing = 0.14f }
        )
        titles.addView(Rxl.text(context, "Menu Cepat", 19f, Rxl.TEXT, 700))
        titles.addView(subtitle)
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Rxl.iconButton(context, "close") { actions.resume() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        card.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(content)
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val foot = Rxl.line(context)
        foot.addView(
            Rxl.pill(context, "Lanjutkan", primary = true) { actions.resume() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) },
        )
        foot.addView(
            Rxl.pill(context, "Keluar", primary = false, color = Rxl.RED) { actions.quit() },
            LinearLayout.LayoutParams(-2, -2),
        )
        card.addView(foot, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val dm = context.resources.displayMetrics
        val cardW = (dm.widthPixels * 0.44f).roundToInt().coerceIn(dp(300), dp(420))
        val cardH = (dm.heightPixels * 0.84f).roundToInt().coerceIn(dp(260), dp(520))
        addView(card, LayoutParams(cardW, cardH, Gravity.CENTER))
    }

    private fun dp(v: Int): Int = Rxl.dp(context, v)

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}

    val isOpen: Boolean get() = state.open
    val isShowing: Boolean get() = state.open && visibility == VISIBLE

    fun show(byPad: Boolean) {
        state.padNav = byPad
        state.open = true
        state.focusTick++
        render()
        visibility = VISIBLE
        alpha = 0f
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        animate().alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
        card.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(DecelerateInterpolator(1.4f)).start()
        requestFocus()
    }

    fun hide() {
        state.open = false
        state.capture = null
        state.overlay = null
        state.confirmQuit = false
        visibility = GONE
    }

    fun stepAside() {
        state.capture = null
        visibility = GONE
    }

    fun comeBack() {
        visibility = VISIBLE
        render()
        requestFocus()
    }

    fun ensureFocus() {
        if (!hasFocus()) requestFocus()
    }

    private fun setEng(key: String, value: Int) {
        state.engine = state.engine + (key to value)
        actions.setting(key, value)
        rerender()
    }

    private fun rerender() {
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun render() {
        content.removeAllViews()
        subtitle.text = state.rendererInUse

        val g = Rxl.group(context, content)
        val pct = state.get(EngineSettings.RES_PCT, (state.get(EngineSettings.SCALE4, 4) * 25)).coerceIn(20, 200)
        slider(g, "Resolusi", 20, 200, pct, 5, { "$it%" }) { setEng(EngineSettings.RES_PCT, it) }

        val rates = listOf(30, 60, 90, 120)
        Rxl.row(context, g, null, "Frame", trailing = listOf(Rxl.choices(
            context, rates.map { it.toString() },
            rates.indexOf(state.get(EngineSettings.FPS_MODE, 60)).coerceAtLeast(0),
        ) { setEng(EngineSettings.FPS_MODE, rates[it]) }))

        val meter = state.get(EngineSettings.METER, 0)
        Rxl.row(context, g, null, "Perf Overlay", trailing = listOf(Rxl.choices(
            context, listOf("Off", "FPS", "Full"),
            if (meter <= 0) 0 else if (meter == 1) 1 else 2,
        ) { setEng(EngineSettings.METER, listOf(0, 1, 3)[it]) }))

        val tc = state.touch
        Rxl.row(context, g, null, "Kontrol Sentuh", trailing = listOf(Rxl.toggle(context, tc.mode != TouchMode.OFF) { on ->
            val next = state.touch.copy(mode = if (on) TouchMode.AUTO else TouchMode.OFF)
            state.touch = next
            actions.touch(next)
            rerender()
        }))

        val more = Rxl.group(context, content)
        Rxl.row(context, more, "target", "Edit Posisi Tombol") { actions.editLayout() }
        val blocked = actions.onlineBlocked()
        if (blocked == null) {
            Rxl.row(context, more, "globe", "Mode Online") { actions.openOnline() }
        }

        content.addView(
            Rxl.text(
                context,
                "Pengaturan lengkap (Driver, Save 100%, Renderer, Bahasa) ada di menu Pengaturan di lobby.",
                10.5f, Rxl.DIM,
            ).apply { setPadding(dp(6), dp(10), dp(6), dp(4)) }
        )
    }

    private fun slider(
        group: LinearLayout,
        title: String,
        min: Int,
        max: Int,
        current: Int,
        step: Int,
        label: (Int) -> String,
        onCommit: (Int) -> Unit,
    ) {
        val box = Rxl.column(context)
        box.setPadding(dp(14), dp(10), dp(14), dp(6))
        val top = Rxl.line(context)
        top.addView(Rxl.text(context, title, 14f, Rxl.TEXT, 600), LinearLayout.LayoutParams(0, -2, 1f))
        val value = Rxl.text(context, label(current), 12f, Rxl.ORANGE, 700)
        top.addView(value)
        box.addView(top)
        val seek = SeekBar(context)
        seek.max = (max - min) / step
        seek.progress = (current - min) / step
        seek.progressTintList = android.content.res.ColorStateList.valueOf(Rxl.ORANGE)
        seek.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(18), dp(18))
            setColor(Color.WHITE)
        }
        seek.splitTrack = false
        seek.setPadding(dp(8), dp(6), dp(8), dp(6))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                value.text = label(min + p * step)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                onCommit(min + seek.progress * step)
            }
        })
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))
        group.addView(box, LinearLayout.LayoutParams(-1, -2))
    }
}
