package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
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
 * NSUN5 ONLINE — PS GameDeck × Liquid Glass iOS 27.3 in-game online overlay.
 * Frosted dark glass panel anchored on the left so the Mode Select & Naruto mascot remain visible.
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

    private val onAccent = Color.parseColor("#0A0C12")
    private val accentOrange = Color.parseColor("#FF8A1E")
    private val accentBlue = Color.parseColor("#60A5FA")
    private val glassRowBg = Color.argb(30, 255, 255, 255)
    private val glassStroke = Color.argb(42, 255, 255, 255)
    private val dangerBg = Color.parseColor("#DC2626")

    private val panel: LinearLayout
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private val statusText = TextView(context).apply {
        setTextColor(Color.argb(225, 215, 228, 248))
        textSize = 11.5f
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(Color.argb(24, 255, 255, 255))
            setStroke(dp(1), Color.argb(26, 255, 255, 255))
        }
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    private val footerBtn = TextView(context).apply {
        textSize = 12.5f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(10), dp(16), dp(10))
        isFocusable = true
    }
    private var firstFocusView: View? = null

    init {
        setBackgroundColor(Color.argb(110, 4, 6, 12))
        isClickable = true
        isFocusable = true

        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Liquid(dp(26).toFloat(), density, 0, Lq.T_SHEET)
            val padH = dp(18)
            val padV = dp(16)
            setPadding(padH, padV, padH, padV)
        }

        // Sleek GameDeck header with NSUN5 accent badge
        val badge = TextView(context).apply {
            text = "MULTIPLAYER"
            setTextColor(accentOrange)
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(40, 255, 138, 30), 10)
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }
        panel.addView(badge, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(6)
        })

        panel.addView(TextView(context).apply {
            text = "NSUN5 ONLINE"
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.03f
            gravity = Gravity.CENTER
        })

        val playerName = lobby.prefs.state.value.name.ifBlank { "Ninja" }
        panel.addView(TextView(context).apply {
            text = "$playerName  ·  SLES-55605"
            setTextColor(Color.argb(175, 210, 224, 245))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(12))
        })

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(statusText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        panel.addView(footerBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val panelW = (context.resources.displayMetrics.widthPixels * 0.44f).roundToInt().coerceIn(dp(290), dp(420))
        val lp = LayoutParams(panelW, LayoutParams.MATCH_PARENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            setMargins(dp(14), dp(14), 0, dp(14))
        }
        addView(panel, lp)

        setOnClickListener { back() }
        panel.setOnClickListener { /* consume */ }

        render()
        lobby.checkService(fp)

        // Smooth entrance animation
        alpha = 0f
        panel.translationX = -dp(28).toFloat()
        animate().alpha(1f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        panel.animate().translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.4f)).start()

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

    private fun buttonView(
        title: String,
        subtitle: String? = null,
        primary: Boolean = false,
        onClick: () -> Unit,
    ): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(if (primary) Color.WHITE else glassRowBg)
                if (!primary) setStroke(dp(1), glassStroke)
            }
            setPadding(dp(15), dp(11), dp(15), dp(11))
            setOnClickListener { onClick() }
        }
        box.addView(TextView(context).apply {
            text = title
            setTextColor(if (primary) onAccent else Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        })
        if (!subtitle.isNullOrBlank()) {
            box.addView(TextView(context).apply {
                text = subtitle
                setTextColor(if (primary) Color.argb(190, 10, 12, 18) else Color.argb(175, 210, 224, 245))
                textSize = 10.5f
                setPadding(0, dp(2), 0, 0)
            })
        }
        return box
    }

    private fun addRow(view: View) {
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        }
        content.addView(view, lp)
        if (firstFocusView == null && view.isFocusable) firstFocusView = view
    }

    private fun render() {
        content.removeAllViews()
        firstFocusView = null

        when (page) {
            OnlinePage.MAIN -> {
                addRow(buttonView("Quick Match", "Cari lawan acak otomatis", primary = true) {
                    lobby.cancel()
                    lobby.quick(fp, ranked = false, start = start)
                })
                addRow(buttonView("Ranked Match", "Match kompetitif & ELO") {
                    lobby.cancel()
                    lobby.quick(fp, ranked = true, start = start)
                })
                addRow(buttonView("Create Room", "Buat room dengan kode 6 digit") {
                    lobby.cancel()
                    lobby.create(fp, start = start)
                })
                addRow(buttonView("Join Code", "Masukkan kode 6 digit dari teman") {
                    lobby.cancel()
                    page = OnlinePage.CODE
                    render()
                })
                addRow(buttonView("Local Wi-Fi", "Main bareng satu hotspot / LAN") {
                    lobby.cancel()
                    page = OnlinePage.LAN
                    render()
                })
            }

            OnlinePage.CODE -> {
                val input = EditText(context).apply {
                    hint = "Kode 6 digit"
                    setHintTextColor(Color.argb(130, 255, 255, 255))
                    setTextColor(Color.WHITE)
                    textSize = 17f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    inputType = InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf(InputFilter.LengthFilter(6))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(14).toFloat()
                        setColor(Color.argb(40, 255, 255, 255))
                        setStroke(dp(1), Color.argb(80, 96, 165, 250))
                    }
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                }
                addRow(input)
                addRow(buttonView("Masuk Room", "Gabung ke room teman", primary = true) {
                    lobby.cancel()
                    lobby.join(input.text?.toString().orEmpty(), fp, start = start)
                })
                addRow(buttonView("Kembali", "Balik ke NSUN5 ONLINE") {
                    lobby.cancel()
                    page = OnlinePage.MAIN
                    render()
                })
            }

            OnlinePage.LAN -> {
                addRow(buttonView("Host Room LAN", "Buka room di Wi-Fi / hotspot ini", primary = true) {
                    lobby.cancel()
                    lobby.hostLan(fp, start = start)
                })
                addRow(buttonView("Cari Room LAN", "Pindai host di jaringan yang sama") {
                    lobby.cancel()
                    lobby.searchLan()
                })
                if (curLanHosts.isNotEmpty()) {
                    for (host in curLanHosts) {
                        addRow(buttonView(host.beacon.name.ifBlank { "Room LAN" }, "Gabung (${host.from})") {
                            lobby.joinLan(host, fp, start = start)
                        })
                    }
                } else if (curState is LobbyState.LanSearching) {
                    content.addView(TextView(context).apply {
                        text = "Mencari room LAN..."
                        setTextColor(accentBlue)
                        textSize = 11.5f
                        gravity = Gravity.CENTER
                        setPadding(dp(6), dp(8), dp(6), dp(8))
                    })
                }
                addRow(buttonView("Kembali", "Balik ke NSUN5 ONLINE") {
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
            is LobbyState.Waiting -> "Kode Room: ${st.code}  ·  Menunggu lawan..."
            is LobbyState.Searching -> "Mencari lawan..."
            is LobbyState.Starting -> "Lawan siap: ${st.peer} (${st.code})"
            is LobbyState.LanHosting -> "Host aktif: ${st.ips.joinToString()}"
            is LobbyState.LanSearching -> "Memindai jaringan Wi-Fi..."
            is LobbyState.Failed -> runCatching { context.getString(st.message) }.getOrDefault("Gagal terhubung.")
        }

        val busy = isBusy(st)
        footerBtn.text = if (busy) "Batal" else if (page == OnlinePage.MAIN) "Tutup" else "Kembali"
        footerBtn.setTextColor(Color.WHITE)
        footerBtn.background = pillBg(if (busy) dangerBg else Color.argb(34, 255, 255, 255), 14)
        footerBtn.setOnClickListener {
            if (busy) lobby.cancel() else back()
        }
    }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radDp).toFloat()
        setColor(color)
    }

    fun installOwners(@Suppress("UNUSED_PARAMETER") vararg roots: View) {}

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
        animate().alpha(0f).setDuration(150).withEndAction { close() }.start()
    }
}
