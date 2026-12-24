package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import nsun5.port.Liquid
import nsun5.port.Lq
import nsun5.port.data.Lan
import nsun5.port.data.LobbyState
import nsun5.port.data.OnlineLobby
import kotlin.math.roundToInt

/**
 * Pure Kotlin liquid-glass in-game Online overlay (zero Compose).
 * Sits on the left side so the Mode Select scene and Naruto mascot stay visible behind it.
 */
enum class OnlinePage { MAIN, CODE, LAN, RANKED, LOBBY }

class OnlineMenuHost(
    context: Context,
    private val lobby: OnlineLobby,
    private val fp: String,
    private val close: () -> Unit,
    private val start: () -> Unit,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var page = OnlinePage.MAIN
    private var curState: LobbyState = LobbyState.Idle
    private var curLanHosts: List<Lan.Found> = emptyList()

    private val accent = Color.WHITE
    private val accentMuted = Color.argb(200, 255, 255, 255)
    private val rowBg = Color.argb(170, 56, 36, 20)
    private val rowStroke = Color.argb(140, 240, 195, 120)
    private val dangerBg = Color.argb(190, 130, 32, 32)
    private val primaryBg = Color.argb(225, 224, 124, 34)

    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private val statusText = TextView(context).apply {
        setTextColor(Color.argb(235, 255, 232, 178))
        textSize = 12f
        setPadding(dp(4), dp(8), dp(4), dp(6))
    }
    private val footerBtn = TextView(context).apply {
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(9), dp(16), dp(9))
        isFocusable = true
    }
    private var firstFocusView: View? = null

    init {
        // Keep Mode Select & Naruto mascot visible on the right side
        setBackgroundColor(Color.argb(95, 0, 0, 0))
        isClickable = true
        isFocusable = true

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Liquid(dp(22).toFloat(), density, 0, Lq.T_SHEET)
            val padH = dp(16)
            val padV = dp(14)
            setPadding(padH, padV, padH, padV)
        }

        val playerName = lobby.prefs.state.value.name.ifBlank { "Ninja" }
        panel.addView(TextView(context).apply {
            text = "NARUTO ONLINE"
            setTextColor(Color.rgb(255, 228, 160))
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        panel.addView(TextView(context).apply {
            text = "Playing as $playerName"
            setTextColor(accentMuted)
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(10))
        })

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(statusText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        panel.addView(footerBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val panelW = (context.resources.displayMetrics.widthPixels * 0.44f).roundToInt().coerceIn(dp(280), dp(420))
        val lp = LayoutParams(panelW, LayoutParams.MATCH_PARENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            setMargins(dp(12), dp(10), 0, dp(10))
        }
        addView(panel, lp)

        setOnClickListener { back() }
        panel.setOnClickListener { /* consume */ }

        render()
        lobby.checkService(fp)

        scope.launch {
            lobby.state.collectLatest { st ->
                curState = st
                updateStatusAndFooter()
                if (page == OnlinePage.LAN) render()
            }
        }
        scope.launch {
            lobby.lanHosts.collectLatest { hosts ->
                curLanHosts = hosts
                if (page == OnlinePage.LAN) render()
            }
        }
    }

    override fun onDetachedFromWindow() {
        scope.cancel()
        super.onDetachedFromWindow()
    }

    private fun isBusy(st: LobbyState): Boolean =
        st is LobbyState.Working || st is LobbyState.Waiting || st is LobbyState.Searching ||
            st is LobbyState.Starting || st is LobbyState.LanHosting || st is LobbyState.LanSearching

    private fun buttonView(title: String, subtitle: String? = null, bg: Int = rowBg, onClick: () -> Unit): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(bg)
                setStroke(dp(1), rowStroke)
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { onClick() }
        }
        box.addView(TextView(context).apply {
            text = title
            setTextColor(accent)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        })
        if (!subtitle.isNullOrBlank()) {
            box.addView(TextView(context).apply {
                text = subtitle
                setTextColor(Color.argb(205, 255, 240, 210))
                textSize = 10.5f
                setPadding(0, dp(2), 0, 0)
            })
        }
        return box
    }

    private fun addRow(view: View) {
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        }
        content.addView(view, lp)
        if (firstFocusView == null && view.isFocusable) firstFocusView = view
    }

    private fun render() {
        content.removeAllViews()
        firstFocusView = null

        when (page) {
            OnlinePage.MAIN -> {
                addRow(buttonView("Quick Match", "Cari lawan acak otomatis", primaryBg) {
                    lobby.cancel()
                    lobby.quick(fp, ranked = false, start = start)
                })
                addRow(buttonView("Ranked Match", "Match kompetitif (ELO / Rank)") {
                    lobby.cancel()
                    lobby.quick(fp, ranked = true, start = start)
                })
                addRow(buttonView("Create a Room", "Buat room dan dapatkan kode 6 digit") {
                    lobby.cancel()
                    lobby.create(fp, start = start)
                })
                addRow(buttonView("Join with a Code", "Masukkan kode 6 digit dari teman") {
                    lobby.cancel()
                    page = OnlinePage.CODE
                    render()
                })
                addRow(buttonView("Local Network (Wi-Fi)", "Main bareng satu jaringan Wi-Fi / hotspot") {
                    lobby.cancel()
                    page = OnlinePage.LAN
                    render()
                })
            }

            OnlinePage.CODE -> {
                val input = EditText(context).apply {
                    hint = "Kode 6 digit (contoh: 123456)"
                    setHintTextColor(Color.argb(140, 255, 255, 255))
                    setTextColor(Color.WHITE)
                    textSize = 16f
                    gravity = Gravity.CENTER
                    inputType = InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf(InputFilter.LengthFilter(6))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.argb(190, 20, 20, 28))
                        setStroke(dp(1), rowStroke)
                    }
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                addRow(input)
                addRow(buttonView("Join Room", "Masuk ke room teman", primaryBg) {
                    lobby.cancel()
                    lobby.join(input.text?.toString().orEmpty(), fp, start = start)
                })
                addRow(buttonView("Kembali", "Balik ke menu Online") {
                    lobby.cancel()
                    page = OnlinePage.MAIN
                    render()
                })
            }

            OnlinePage.LAN -> {
                addRow(buttonView("Host LAN Room", "Buka room di Wi-Fi / hotspot ini", primaryBg) {
                    lobby.cancel()
                    lobby.hostLan(fp, start = start)
                })
                addRow(buttonView("Search LAN Rooms", "Cari room di jaringan yang sama") {
                    lobby.cancel()
                    lobby.searchLan()
                })
                if (curLanHosts.isNotEmpty()) {
                    for (host in curLanHosts) {
                        addRow(buttonView(host.beacon.name.ifBlank { "Room LAN" }, "Tap untuk gabung (${host.from})") {
                            lobby.joinLan(host, fp, start = start)
                        })
                    }
                } else if (curState is LobbyState.LanSearching) {
                    content.addView(TextView(context).apply {
                        text = "Mencari host di jaringan Wi-Fi yang sama..."
                        setTextColor(accentMuted)
                        textSize = 11.5f
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                    })
                }
                addRow(buttonView("Kembali", "Balik ke menu Online") {
                    lobby.cancel()
                    page = OnlinePage.MAIN
                    render()
                })
            }

            OnlinePage.RANKED, OnlinePage.LOBBY -> {
                page = OnlinePage.MAIN
                render()
                return
            }
        }

        updateStatusAndFooter()
    }

    private fun updateStatusAndFooter() {
        val st = curState
        statusText.text = when (st) {
            is LobbyState.Idle -> "Pilih mode online untuk mulai."
            is LobbyState.Working -> runCatching { context.getString(st.step) }.getOrDefault("Menghubungkan...")
            is LobbyState.Waiting -> "Room aktif! Kode: ${st.code}  (menunggu lawan...)"
            is LobbyState.Searching -> "Mencari lawan..."
            is LobbyState.Starting -> "Lawan ditemukan: ${st.peer} (${st.code}). Memulai..."
            is LobbyState.LanHosting -> "Host LAN aktif (${st.ips.joinToString()}). Menunggu lawan..."
            is LobbyState.LanSearching -> "Mencari match LAN di Wi-Fi..."
            is LobbyState.Failed -> runCatching { context.getString(st.message) }.getOrDefault("Gagal terhubung.")
        }

        val busy = isBusy(st)
        footerBtn.text = if (busy) "Batal" else if (page == OnlinePage.MAIN) "Tutup (Mode Select)" else "Kembali"
        footerBtn.setTextColor(Color.WHITE)
        footerBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(if (busy) dangerBg else Color.argb(150, 255, 255, 255).let { Color.argb(95, 255, 255, 255) })
            setStroke(dp(1), Color.argb(110, 255, 255, 255))
        }
        footerBtn.setOnClickListener {
            if (busy) {
                lobby.cancel()
            } else {
                back()
            }
        }
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {
        // No-op: pure Android View requires no Compose owners.
    }

    fun focus() {
        (firstFocusView ?: footerBtn).requestFocus()
    }

    fun back() {
        if (isBusy(curState)) {
            lobby.cancel()
            return
        }
        if (page != OnlinePage.MAIN) {
            page = OnlinePage.MAIN
            render()
            return
        }
        close()
    }
}
