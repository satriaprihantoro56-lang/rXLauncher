package nsun5.port.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import nsun5.port.R
import nsun5.port.Rxl
import nsun5.port.data.Lan
import nsun5.port.data.LobbyState
import nsun5.port.data.OnlineLobby
import nsun5.port.data.ServerTest
import kotlin.math.roundToInt

enum class OnlinePage { MAIN, CODE, LAN, RANKED, LOBBY, SETUP }

private const val GOLD = 0xFFFFE6A0.toInt()
private const val SOFT = 0xFFEDE6DE.toInt()
private const val ORANGE = 0xFFFF7A1A.toInt()
private const val INK = 0xFF2A160A.toInt()

/** The in-game online screen: sizes and colours of Hidden Leaf's OnlineMenu.kt (dp/sp). */
class OnlineMenuHost(
    context: Context,
    private val lobby: OnlineLobby,
    private val fp: String,
    private val close: () -> Unit,
    private val start: () -> Unit,
) : FrameLayout(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var page = OnlinePage.MAIN
    private var curState: LobbyState = LobbyState.Idle
    private var curLanHosts: List<Lan.Found> = emptyList()
    private var firstFocusView: View? = null
    private var waitingSince = 0L
    private var waitingLine: TextView? = null
    private var dots: List<View> = emptyList()

    /** Strings in the app's language as it is when the menu opens. */
    private val loc = nsun5.port.AppLang.wrap(context)
    private val face: Typeface = resources.getFont(R.font.shojumaru_regular)
    private val body: Typeface = resources.getFont(R.font.kanit_semibold)
    private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val stage = FrameLayout(context)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private fun sp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v.toFloat(), resources.displayMetrics).roundToInt()

    init {
        isClickable = true
        isFocusable = true
        setWillNotDraw(false)
        addView(panel, LayoutParams(0, LayoutParams.MATCH_PARENT))
        panel.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xF21B1009.toInt(), 0xE6120A05.toInt(), 0x00120A05),
        )
        panel.setPadding(dp(14), dp(8), dp(18), dp(6))
        render()
        lobby.checkService(fp)
        alpha = 0f
        animate().alpha(1f).setDuration(180).start()

        scope.launch {
            lobby.state.collectLatest {
                val wasBusy = isBusy(curState)
                curState = it
                if (!wasBusy && isBusy(it)) waitingSince = System.currentTimeMillis()
                render()
            }
        }
        scope.launch { lobby.test.collectLatest { if (page == OnlinePage.SETUP) render() } }
        scope.launch {
            lobby.lanHosts.collectLatest {
                curLanHosts = it
                if (page == OnlinePage.LAN) render()
            }
        }
        // the clock and the three diamonds while waiting
        scope.launch {
            var tick = 0
            while (true) {
                delay(350)
                if (!isBusy(curState)) continue
                tick++
                waitingLine?.text = waitingText()
                dots.forEachIndexed { i, d -> (d as TextView).setTextColor(dotColor(i == tick % 3)) }
            }
        }
    }

    private fun t(id: String, en: String) = Rxl.tr(context, id, en)

    private fun dotColor(on: Boolean) = if (on) ORANGE else 0x59FFE6A0

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        panel.layoutParams.width = (w * if (w < h * 1.45f) 0.64f else 0.47f).toInt()
        super.onMeasure(widthSpec, heightSpec)
    }

    /** The orange line at the panel's right edge. */
    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        val r = panel.right.toFloat()
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height.toFloat(), intArrayOf(0, ORANGE, 0), null, Shader.TileMode.CLAMP)
        }
        c.drawRect(r - dp(3), 0f, r, height.toFloat(), paint)
    }

    /** Wooden board with all four corners cut. */
    private class Plate(private val top: Int, private val bottom: Int, private val edge: Int, private val stroke: Float, private val cut: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) {
            val h = stroke / 2
            val l = bounds.left + h
            val r = bounds.right - h
            val t = bounds.top + h
            val b = bounds.bottom - h
            val path = Path()
            path.moveTo(l, t + cut); path.lineTo(l + cut, t); path.lineTo(r - cut, t); path.lineTo(r, t + cut)
            path.lineTo(r, b - cut); path.lineTo(r - cut, b); path.lineTo(l + cut, b); path.lineTo(l, b - cut); path.close()
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, t, 0f, b, top, bottom, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = stroke
            p.color = edge
            c.drawPath(path, p)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun plate() = StateListDrawable().apply {
        val lit = { Plate(0xFF9A5A26.toInt(), 0xFF5E3414.toInt(), ORANGE, dp(3).toFloat(), dp(10).toFloat()) }
        addState(intArrayOf(android.R.attr.state_pressed), lit())
        addState(intArrayOf(android.R.attr.state_focused), lit())
        addState(intArrayOf(), Plate(0xFF7A4A24.toInt(), 0xFF4A2A12.toInt(), INK, dp(2).toFloat(), dp(10).toFloat()))
    }

    private fun label(s: CharSequence, size: Int, color: Int, font: Typeface) = TextView(context).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
        setTextColor(color)
        typeface = font
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        minHeight = sp(24)
        if (font === face) setShadowLayer(2f, 2.5f, 2.5f, INK) else setShadowLayer(2f, 1f, 1f, Color.BLACK)
    }

    private fun menuRow(title: String, sub: String?, onClick: () -> Unit): View {
        val arrow = label(" ", 18, 0xFF3FB14A.toInt(), body)
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 17, GOLD, face))
        if (sub != null) texts.addView(label(sub, 12, 0xE6EDE6DE.toInt(), body))
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = plate()
            setPadding(dp(14), dp(6), dp(14), dp(6))
            addView(arrow, LinearLayout.LayoutParams(dp(22), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            isFocusable = true
            isClickable = true
            setOnFocusChangeListener { _, f -> arrow.text = if (f) "▶" else " " }
            setOnClickListener { nsun5.port.Sfx.click(); onClick() }
        }
        if (firstFocusView == null) firstFocusView = row
        return row
    }

    /** Title and name, the content in the middle, the help bar at the bottom. */
    private fun frame(name: String, content: View) {
        panel.removeAllViews()
        fun wide() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        panel.addView(label("Naruto Online", 26, GOLD, face).apply { gravity = Gravity.CENTER }, wide())
        panel.addView(label(loc.getString(R.string.ingame_online_who, name), 12, 0xD9FFE6A0.toInt(), body).apply { gravity = Gravity.CENTER }, wide())
        stage.removeAllViews()
        stage.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        panel.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) })
        panel.addView(label(loc.getString(R.string.ingame_online_help), 13, SOFT, body).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(5))
            setBackgroundColor(0x99223A55.toInt())
        }, wide())
    }

    override fun onDetachedFromWindow() {
        scope.cancel()
        super.onDetachedFromWindow()
    }

    /** Waiting for the other side. Searching the LAN is not one: its list of rooms stays up. */
    private fun isBusy(st: LobbyState): Boolean =
        st is LobbyState.Working || st is LobbyState.Waiting || st is LobbyState.Searching ||
            st is LobbyState.Starting || st is LobbyState.LanHosting

    private fun waitingText(): String {
        val sec = (System.currentTimeMillis() - waitingSince) / 1000
        val clock = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
        return when (val st = curState) {
            is LobbyState.Searching -> loc.getString(R.string.online_quick_searching, clock)
            is LobbyState.Waiting -> "${t("Kode room", "Room code")} ${st.code} · $clock"
            is LobbyState.Starting -> "${t("Terhubung", "Connected")}: ${st.peer}"
            is LobbyState.LanHosting -> "Host: ${st.ips.joinToString()}"
            is LobbyState.Working -> runCatching { loc.getString(st.step) }.getOrDefault(t("Menghubungkan...", "Connecting..."))
            else -> ""
        }
    }

    private fun editName() = editText(Rxl.tr(context, "Nick online", "Online nick"), lobby.prefs.state.value.name, 16) {
        lobby.update(lobby.prefs.state.value.copy(name = it))
        render()
    }

    private fun editText(title: String, current: String, max: Int, save: (String) -> Unit) {
        val a = context as? android.app.Activity ?: return
        val input = EditText(context).apply {
            setText(current)
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(max))
            setSingleLine()
            selectAll()
            setTextColor(Rxl.TEXT)
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        Rxl.sheet(a, title, "", input, Rxl.tr(context, "Simpan", "Save"), Rxl.RED, Rxl.tr(context, "Batal", "Cancel"), {}, true) {
            val value = input.text.toString().trim()
            if (value.isNotEmpty()) save(value)
        }
    }

    /** Name and connection settings. */
    private fun setupRows(list: MutableList<View>) {
        val p = lobby.prefs.state.value
        val test = when (val r = lobby.test.value) {
            is ServerTest.Idle -> t("Ketuk untuk memeriksa", "Tap to check")
            is ServerTest.Running -> t("Menghubungi server...", "Contacting server...")
            is ServerTest.Done -> t("Server tersambung", "Server reachable")
            is ServerTest.Failed -> loc.getString(r.message)
        }
        list += menuRow(t("Ubah Nama", "Edit Name"), p.name) { editName() }
        list += menuRow("Server", p.server) {
            editText(t("Alamat server", "Server address"), p.server, 200) {
                lobby.update(lobby.prefs.state.value.copy(server = it))
                render()
            }
        }
        list += menuRow(t("Tes Server", "Test Server"), test) { lobby.testServer() }
        list += menuRow("Input Delay", if (p.delay == 0) "Auto" else "${p.delay} frame") {
            lobby.update(p.copy(delay = (p.delay + 1) % 5))
            render()
        }
        list += menuRow("Relay", if (p.relay) t("Nyala", "On") else t("Mati", "Off")) {
            lobby.update(p.copy(relay = !p.relay))
            render()
        }
    }

    private fun go(to: OnlinePage) {
        lobby.cancel()
        page = to
        render()
    }

    private fun render() {
        // a room code half typed must survive a redraw
        val typed = stage.findViewWithTag<EditText>("code")?.text?.toString().orEmpty()
        firstFocusView = null
        waitingLine = null
        dots = emptyList()
        val name = lobby.prefs.state.value.name.ifBlank { "Ninja" }
        if (isBusy(curState)) renderWaiting(name) else renderList(name, typed)
        focus()
    }

    private fun renderWaiting(name: String) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun add(v: View, w: Int = LinearLayout.LayoutParams.WRAP_CONTENT) =
            box.addView(v, LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        val line = label(waitingText(), 18, GOLD, face).apply { gravity = Gravity.CENTER }
        waitingLine = line
        add(line)
        val row = LinearLayout(context)
        dots = (0 until 3).map { i ->
            label("◆", 18, dotColor(i == 0), body).also {
                row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(5); rightMargin = dp(5) })
            }
        }
        add(row)
        add(menuRow(loc.getString(android.R.string.cancel), null) { lobby.cancel() }, dp(260))
        frame(name, box)
    }

    private fun renderList(name: String, typed: String) {
        val list = ArrayList<View>()
        when (page) {
            OnlinePage.SETUP -> setupRows(list)
            OnlinePage.CODE -> {
                val input = EditText(context).apply {
                    tag = "code"
                    setText(typed)
                    hint = t("Kode 6 digit", "6-digit code")
                    setHintTextColor(0x88FFE3A1.toInt())
                    setTextColor(GOLD)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                    typeface = face
                    gravity = Gravity.CENTER
                    inputType = InputType.TYPE_CLASS_NUMBER
                    imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    filters = arrayOf(InputFilter.LengthFilter(6))
                    background = plate()
                }
                list += input
                list += menuRow(t("Masuk Room", "Join Room"), t("Gabung pakai kode di atas", "Join with the code above")) {
                    lobby.cancel()
                    lobby.join(input.text?.toString().orEmpty(), fp, start = start)
                }
            }
            OnlinePage.LAN -> {
                list += menuRow(t("Host Room LAN", "Host LAN Room"), loc.getString(R.string.ingame_lan_create_hint)) {
                    lobby.cancel()
                    lobby.hostLan(fp, start = start)
                }
                list += menuRow(t("Cari Room LAN", "Find LAN Room"), loc.getString(R.string.ingame_lan_search_hint)) {
                    lobby.cancel()
                    lobby.searchLan()
                }
                for (host in curLanHosts) {
                    list += menuRow(host.beacon.name.ifBlank { "Room LAN" }, host.from) { lobby.joinLan(host, fp, start = start) }
                }
            }
            else -> {
                page = OnlinePage.MAIN
                fun str(id: Int) = loc.getString(id)
                list += menuRow(str(R.string.online_quick), str(R.string.online_quick_hint)) {
                    lobby.cancel()
                    lobby.quick(fp, ranked = false, start = start)
                }
                list += menuRow(str(R.string.online_create), str(R.string.ingame_online_create_hint)) {
                    lobby.cancel()
                    lobby.create(fp, start = start)
                }
                list += menuRow(str(R.string.ingame_online_join), str(R.string.ingame_online_join_hint)) { go(OnlinePage.CODE) }
                list += menuRow(str(R.string.online_mode_lan), str(R.string.ingame_online_lan_hint)) { go(OnlinePage.LAN) }
                list += menuRow("Ranked Match", t("Kompetitif & ELO", "Competitive & ELO")) {
                    lobby.cancel()
                    lobby.quick(fp, ranked = true, start = start)
                }
                list += menuRow(t("Ganti Nick", "Change Nick"), t("Nama yang dilihat lawan", "Name your opponent sees")) { go(OnlinePage.SETUP) }
            }
        }

        val status = when (val st = curState) {
            is LobbyState.LanSearching -> t("Memindai Wi-Fi...", "Scanning Wi-Fi...")
            is LobbyState.Failed -> runCatching { loc.getString(st.message) }.getOrDefault(t("Gagal terhubung.", "Connection failed."))
            else -> null
        }
        if (status != null) list.add(0, label(status, 14, SOFT, body).apply { gravity = Gravity.CENTER })
        list += menuRow(if (page == OnlinePage.MAIN) t("Tutup", "Close") else t("Kembali", "Back"), null) { back() }

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        list.forEach { column.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }) }
        frame(name, ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
        })
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}

    fun focus() {
        firstFocusView?.requestFocus()
    }

    fun back() {
        if (isBusy(curState)) {
            lobby.cancel()
            return
        }
        if (page != OnlinePage.MAIN) {
            go(OnlinePage.MAIN)
            return
        }
        animate().alpha(0f).setDuration(150).withEndAction { close() }.start()
    }
}
