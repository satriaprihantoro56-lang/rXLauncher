package nsun5.port

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/** Komponen gaya rXL yang dipakai lobby dan menu di dalam game. */
internal object Rxl {
    const val TEXT = 0xFFF5F7FA.toInt()
    const val DIM = 0xFF8A90A2.toInt()
    const val ORANGE = 0xFFFF8A1E.toInt()
    const val RED = 0xFFFF6961.toInt()
    const val BG = 0xFF07090E.toInt()

    private val fonts = HashMap<String, Typeface>()

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).roundToInt()

    fun tr(c: Context, id: String, en: String): String =
        if (c.getSharedPreferences("nsun5_prefs", Context.MODE_PRIVATE).getInt("lang", 0) == 1) en else id

    fun font(c: Context, w: Int): Typeface {
        val path = when {
            w >= 700 -> "fonts/kanit_bold.ttf"
            w >= 600 -> "fonts/kanit_semibold.ttf"
            else -> "fonts/kanit_regular.ttf"
        }
        return fonts.getOrPut(path) {
            runCatching { AppRes.font(c, path) }.getOrDefault(Typeface.DEFAULT)
        }
    }

    fun liquid(c: Context, rad: Int, kind: Int = 0, tint: Int = Lq.T_ROW): Liquid =
        Liquid(dp(c, rad).toFloat(), c.resources.displayMetrics.density, kind, tint)

    fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    fun line(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun text(c: Context, s: String, size: Float, color: Int = TEXT, weight: Int = 400) = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = font(c, weight)
    }

    fun icon(c: Context, name: String, color: Int = TEXT) = ImageView(c).apply {
        setImageDrawable(Ic(name))
        setColorFilter(color)
    }

    private fun clickable(v: View, onClick: () -> Unit) {
        v.isFocusable = true
        v.setOnClickListener {
            Sfx.click()
            onClick()
        }
        v.setOnFocusChangeListener { x, has -> Fx.focus(x, has, 1.02f) }
        Fx.pressFlat(v)
    }

    fun iconButton(c: Context, name: String, color: Int = TEXT, onClick: () -> Unit): View =
        FrameLayout(c).apply {
            background = liquid(c, 21)
            addView(icon(c, name, color), FrameLayout.LayoutParams(dp(c, 18), dp(c, 18), Gravity.CENTER))
            clickable(this, onClick)
        }

    fun pill(c: Context, label: String, primary: Boolean = false, color: Int = TEXT, onClick: () -> Unit): TextView =
        text(c, label, 13f, if (primary) 0xFF111318.toInt() else color, 700).apply {
            gravity = Gravity.CENTER
            setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 10))
            background = if (primary) Lq.primary(dp(c, 22).toFloat()) else liquid(c, 22, 1)
            clickable(this, onClick)
        }

    fun section(c: Context, parent: LinearLayout, title: String) {
        parent.addView(text(c, title, 12f, DIM, 600).apply {
            setPadding(dp(c, 6), dp(c, 14), 0, dp(c, 7))
        })
    }

    fun group(c: Context, parent: LinearLayout): LinearLayout {
        val g = column(c)
        g.background = liquid(c, 18, 0)
        g.clipToOutline = true
        parent.addView(g, LinearLayout.LayoutParams(-1, -2))
        return g
    }

    private fun divider(c: Context, g: LinearLayout) {
        if (g.childCount == 0) return
        g.addView(View(c).apply { setBackgroundColor(Lq.DIV) }, LinearLayout.LayoutParams(-1, 1).apply {
            leftMargin = dp(c, 16)
            rightMargin = dp(c, 16)
        })
    }

    /** Baris standar: ikon, judul, keterangan, lalu kontrol di kanan. */
    fun row(
        c: Context,
        g: LinearLayout,
        iconName: String?,
        title: String,
        sub: String? = null,
        trailing: List<View> = emptyList(),
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        divider(c, g)
        val r = line(c)
        r.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
        if (iconName != null) {
            val badge = FrameLayout(c)
            badge.background = liquid(c, 10, 1)
            badge.addView(icon(c, iconName), FrameLayout.LayoutParams(dp(c, 17), dp(c, 17), Gravity.CENTER))
            r.addView(badge, LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)).apply { rightMargin = dp(c, 12) })
        }
        val col = column(c)
        col.addView(text(c, title, 14.5f, TEXT, 600).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        if (!sub.isNullOrEmpty()) col.addView(text(c, sub, 11.5f, DIM).apply { maxLines = 3 })
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        for (t in trailing) {
            r.addView(t, (t.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-2, -2)).apply {
                leftMargin = dp(c, 8)
            })
        }
        if (onClick != null) clickable(r, onClick)
        g.addView(r, LinearLayout.LayoutParams(-1, -2))
        return r
    }

    fun toggle(c: Context, on: Boolean, onChange: (Boolean) -> Unit): View =
        text(c, if (on) "ON" else "OFF", 12f, if (on) 0xFF111318.toInt() else DIM, 700).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(c, 16).toFloat()
                setColor(if (on) Color.WHITE else 0x1FFFFFFF)
            }
            layoutParams = LinearLayout.LayoutParams(dp(c, 56), dp(c, 32))
            clickable(this) { onChange(!on) }
        }

    fun choices(c: Context, options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val track = line(c)
        track.background = GradientDrawable().apply {
            cornerRadius = dp(c, 12).toFloat()
            setColor(0x18FFFFFF)
        }
        track.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3))
        options.forEachIndexed { i, label ->
            val sel = i == selected
            track.addView(text(c, label, 12f, if (sel) TEXT else DIM, if (sel) 700 else 400).apply {
                gravity = Gravity.CENTER
                minWidth = dp(c, 50)
                setPadding(dp(c, 9), dp(c, 6), dp(c, 9), dp(c, 6))
                background = if (sel) GradientDrawable().apply {
                    cornerRadius = dp(c, 9).toFloat()
                    setColor(0x3AFFFFFF)
                } else null
                clickable(this) { onPick(i) }
            })
        }
        return track
    }

    fun immerse(w: Window?) {
        w ?: return
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                w.decorView
                w.insetsController?.let {
                    it.hide(WindowInsets.Type.systemBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            }
        }
    }

    fun confirm(
        a: Activity, title: String, message: String, ok: String, cancel: String? = null,
        onCancel: () -> Unit = {}, onOk: () -> Unit,
    ) {
        sheet(a, title, message, null, ok, RED, cancel ?: tr(a, "Batal", "Cancel"), onCancel, true, onOk)
    }

    /** Every pop-up of the app goes through this one liquid sheet. */
    fun sheet(
        a: Activity, title: String, message: String, body: View?, ok: String?, okColor: Int,
        cancel: String?, onCancel: () -> Unit, cancelable: Boolean, onOk: () -> Unit,
    ): Dialog {
        val d = Dialog(a, android.R.style.Theme_Translucent_NoTitleBar)
        val all = FrameLayout(a)
        all.setBackgroundColor(Lq.DIM)
        val card = column(a)
        card.background = liquid(a, 26, 0, Lq.T_SHEET)
        card.setPadding(dp(a, 22), dp(a, 20), dp(a, 22), dp(a, 18))
        card.isClickable = true
        card.addView(text(a, title, 18f, TEXT, 700))
        if (message.isNotEmpty()) card.addView(text(a, message, 13f, DIM).apply { setPadding(0, dp(a, 6), 0, dp(a, 16)) })
        if (body != null) card.addView(body)
        val buttons = line(a)
        buttons.gravity = Gravity.END
        if (cancel != null) buttons.addView(pill(a, cancel) { d.dismiss(); onCancel() })
        if (ok != null) buttons.addView(pill(a, ok, color = okColor) {
            d.dismiss()
            onOk()
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(a, 10) })
        card.addView(buttons)
        all.addView(card, FrameLayout.LayoutParams(dp(a, 380), -2, Gravity.CENTER))
        d.setCancelable(cancelable)
        if (cancelable) all.setOnClickListener { d.dismiss() }
        d.setContentView(all)
        d.window?.setLayout(-1, -1)
        d.show()
        immerse(d.window)
        return d
    }
}

/** Layar penuh gaya rXL: tombol kembali, judul, lalu isi yang bisa digulir. */
internal class RxlScreen(
    private val a: Activity,
    overline: String,
    title: String,
    private val onBack: (() -> Boolean)? = null,
) {
    private val dialog = Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen)
    private val holder = FrameLayout(a)
    val body: LinearLayout = Rxl.column(a)
    val actions: LinearLayout = Rxl.line(a)
    val subtitle: TextView = Rxl.text(a, "", 12f, Rxl.DIM)
    private val scroll = ScrollView(a)

    init {
        dialog.window?.attributes?.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val page = Rxl.column(a)
        page.setPadding(Rxl.dp(a, 36), Rxl.dp(a, 16), Rxl.dp(a, 36), 0)

        val head = Rxl.line(a)
        head.addView(Rxl.iconButton(a, "back") { back() }, LinearLayout.LayoutParams(Rxl.dp(a, 42), Rxl.dp(a, 42)))
        val names = Rxl.column(a)
        names.setPadding(Rxl.dp(a, 14), 0, Rxl.dp(a, 8), 0)
        names.addView(Rxl.text(a, overline, 10f, Rxl.ORANGE, 700).apply { letterSpacing = 0.14f })
        names.addView(Rxl.text(a, title, 23f, Rxl.TEXT, 700))
        subtitle.isSingleLine = true
        subtitle.ellipsize = TextUtils.TruncateAt.MIDDLE
        names.addView(subtitle)
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(actions)
        page.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Rxl.dp(a, 8) })

        scroll.isVerticalScrollBarEnabled = false
        body.setPadding(0, 0, 0, Rxl.dp(a, 30))
        scroll.addView(body)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        holder.setBackgroundColor(Rxl.BG)
        holder.addView(LiquidBackdrop(a, Rxl.ORANGE), FrameLayout.LayoutParams(-1, -1))
        holder.addView(page, FrameLayout.LayoutParams(-1, -1))
        dialog.setContentView(holder)
        dialog.setOnKeyListener { _, key, e ->
            if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) {
                if (e.action == KeyEvent.ACTION_UP) back()
                true
            } else false
        }
    }

    private fun back() {
        Sfx.back()
        if (onBack?.invoke() == true) return
        close()
    }

    fun show() {
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        Rxl.immerse(dialog.window)
        Fx.sheetIn(holder)
    }

    /** Dipanggil tiap layar ini kembali mendapat fokus, misalnya setelah memberi izin. */
    fun onFocus(run: () -> Unit) {
        holder.viewTreeObserver.addOnWindowFocusChangeListener { if (it) run() }
    }

    fun scrollTop() = scroll.scrollTo(0, 0)

    fun keepScroll(render: () -> Unit) {
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
    }

    fun close() {
        if (!dialog.isShowing) return
        Fx.sheetOut(holder) { if (!a.isDestroyed) dialog.dismiss() }
    }
}
