package nsun5.port.engine

import android.app.AlertDialog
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import nsun5.port.Ic
import nsun5.port.Lq
import nsun5.port.Rxl
import nsun5.port.data.Lan
import nsun5.port.data.LobbyState
import nsun5.port.data.OnlineLobby
import kotlin.math.roundToInt

enum class OnlinePage { MAIN, CODE, LAN, RANKED, LOBBY }

/** Menu online ringkas bergaya iOS Liquid Glass (Hidden Leaf style). */
class OnlineMenuHost(
    context: Context,
    private val lobby: OnlineLobby,
    private val fp: String,
    private val close: () -> Unit,
    private val start: () -> Unit,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()
    private fun dpf(v: Float): Float = v * density

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var page = OnlinePage.MAIN
    private var curState: LobbyState = LobbyState.Idle
    private var curLanHosts: List<Lan.Found> = emptyList()

    private val accentOrange = Color.parseColor("#FF8A1E")
    private val accentGold = Color.parseColor("#FFC857")
    private val accentGreen = Color.parseColor("#34D399")
    private val dangerRed = Color.parseColor("#FF5E57")
    private val textPrimary = Color.parseColor("#F5F7FA")
    private val textSecondary = Color.argb(170, 226, 232, 240)

    private val panel: LinearLayout
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val statusDot = View(context)
    private val statusText = TextView(context).apply {
        setTextColor(textSecondary)
        textSize = 11f
    }
    private val footerBtn = TextView(context).apply {
        textSize = 12.5f
        typeface = Rxl.font(context, 700)
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(10), dp(14), dp(10))
        isFocusable = true
    }
    private var firstFocusView: View? = null
    private val nameView = TextView(context)

    init {
        setBackgroundColor(Color.argb(115, 4, 6, 12))
        isClickable = true
        isFocusable = true

        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.argb(242, 14, 14, 14), 6).also { it.setStroke(1, Color.argb(46, 255, 255, 255)) }
            elevation = dpf(18f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(12))
        }
        val titleStack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleStack.addView(TextView(context).apply {
            text = "NSUN5 · ONLINE"
            setTextColor(accentOrange)
            textSize = 9.5f
            typeface = Rxl.font(context, 700)
            letterSpacing = 0.14f
        })
        titleStack.addView(nameView.apply {
            text = lobby.prefs.state.value.name.ifBlank { "Ninja" }
            setTextColor(textPrimary)
            textSize = 15f
            typeface = Rxl.font(context, 700)
        })
        header.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Rxl.iconButton(context, "close") { back() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        panel.addView(header)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val statusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.argb(26, 255, 255, 255), 12)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(statusDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(8) })
            addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
        }
        panel.addView(statusRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
            bottomMargin = dp(8)
        })
        panel.addView(footerBtn, LinearLayout.LayoutParams(-1, -2))

        val panelW = (context.resources.displayMetrics.widthPixels * 0.42f).roundToInt().coerceIn(dp(300), dp(380))
        addView(panel, LayoutParams(panelW, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        setOnClickListener { back() }
        panel.setOnClickListener { }

        render()
        lobby.checkService(fp)

        alpha = 0f
        panel.scaleX = 0.94f
        panel.scaleY = 0.94f
        animate().alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
        panel.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(DecelerateInterpolator(1.4f)).start()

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

    private fun groupBox(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = Rxl.liquid(context, 18, 0, Lq.T_ROW)
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(context).apply {
            setBackgroundColor(Color.argb(22, 255, 255, 255))
        }, LinearLayout.LayoutParams(-1, 1).apply {
            leftMargin = dp(46)
            rightMargin = dp(12)
        })
    }

    private fun menuRow(
        iconName: String,
        title: String,
        subtitle: String,
        accent: Int = accentOrange,
        onClick: () -> Unit,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { onClick() }
        }
        val iconWrap = FrameLayout(context).apply {
            background = pillBg(Color.argb(34, Color.red(accent), Color.green(accent), Color.blue(accent)), 10)
            addView(ImageView(context).apply {
                setImageDrawable(Ic(iconName))
                setColorFilter(accent)
            }, LayoutParams(dp(15), dp(15), Gravity.CENTER))
        }
        row.addView(iconWrap, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(10) })

        val txt = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        txt.addView(TextView(context).apply {
            text = title
            setTextColor(textPrimary)
            textSize = 12.5f
            typeface = Rxl.font(context, 600)
        })
        txt.addView(TextView(context).apply {
            text = subtitle
            setTextColor(textSecondary)
            textSize = 10.5f
        })
        row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))

        row.addView(ImageView(context).apply {
            setImageDrawable(Ic("chev"))
            setColorFilter(Color.argb(120, 255, 255, 255))
        }, LinearLayout.LayoutParams(dp(12), dp(12)))

        if (firstFocusView == null) firstFocusView = row
        return row
    }

    private fun actionPill(title: String, primary: Boolean, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = title
            setTextColor(if (primary) Color.parseColor("#0B0D12") else textPrimary)
            textSize = 12.5f
            typeface = Rxl.font(context, 700)
            gravity = Gravity.CENTER
            background = pillBg(if (primary) Color.WHITE else Color.argb(30, 255, 255, 255), 14)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun tileRow(left: View, right: View) {
        for (row in listOf(left, right)) {
            row.background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), MenuSkin.selection())
                addState(intArrayOf(android.R.attr.state_focused), MenuSkin.selection())
                addState(intArrayOf(), pillBg(Color.argb(14, 255, 255, 255), 4))
            }
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) })
        }
    }

    private fun editName() {
        val input = EditText(context).apply {
            setText(lobby.prefs.state.value.name)
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(16))
            setSingleLine()
            selectAll()
        }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Nick online")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    lobby.update(lobby.prefs.state.value.copy(name = name))
                    nameView.text = name
                }
            }
            .show()
    }

    private fun render() {
        content.removeAllViews()
        firstFocusView = null

        when (page) {
            OnlinePage.MAIN -> {
                tileRow(
                    menuRow("bolt", "Quick Match", "Cari lawan acak", accentOrange) {
                        lobby.cancel()
                        lobby.quick(fp, ranked = false, start = start)
                    },
                    menuRow("star", "Ranked Match", "Kompetitif & ELO", accentGold) {
                        lobby.cancel()
                        lobby.quick(fp, ranked = true, start = start)
                    },
                )
                tileRow(
                    menuRow("plus", "Buat Room", "Kode 6 digit", Color.parseColor("#60A5FA")) {
                        lobby.cancel()
                        lobby.create(fp, start = start)
                    },
                    menuRow("hash", "Gabung Kode", "Pakai kode teman", Color.parseColor("#A78BFA")) {
                        lobby.cancel()
                        page = OnlinePage.CODE
                        render()
                    },
                )
                tileRow(
                    menuRow("wifi", "Wi-Fi Lokal", "Hotspot atau LAN", accentGreen) {
                        lobby.cancel()
                        page = OnlinePage.LAN
                        render()
                    },
                    menuRow("sliders", "Ganti Nick", "Nama yang dilihat lawan", accentOrange) { editName() },
                )
            }

            OnlinePage.CODE -> {
                val input = EditText(context).apply {
                    hint = "Kode 6 digit"
                    setHintTextColor(Color.argb(120, 255, 255, 255))
                    setTextColor(textPrimary)
                    textSize = 18f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    letterSpacing = 0.2f
                    inputType = InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf(InputFilter.LengthFilter(6))
                    background = pillBg(Color.argb(36, 255, 255, 255), 14)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                }
                content.addView(input, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                content.addView(actionPill("Masuk Room", primary = true) {
                    lobby.cancel()
                    lobby.join(input.text?.toString().orEmpty(), fp, start = start)
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                content.addView(actionPill("Kembali", primary = false) {
                    lobby.cancel()
                    page = OnlinePage.MAIN
                    render()
                }, LinearLayout.LayoutParams(-1, -2))
            }

            OnlinePage.LAN -> {
                content.addView(actionPill("Host Room LAN", primary = true) {
                    lobby.cancel()
                    lobby.hostLan(fp, start = start)
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                content.addView(actionPill("Cari Room LAN", primary = false) {
                    lobby.cancel()
                    lobby.searchLan()
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                if (curLanHosts.isNotEmpty()) {
                    val grp = groupBox()
                    curLanHosts.forEachIndexed { idx, host ->
                        if (idx > 0) divider(grp)
                        grp.addView(menuRow("wifi", host.beacon.name.ifBlank { "Room LAN" }, host.from, accentGreen) {
                            lobby.joinLan(host, fp, start = start)
                        })
                    }
                    content.addView(grp, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                }
                content.addView(actionPill("Kembali", primary = false) {
                    lobby.cancel()
                    page = OnlinePage.MAIN
                    render()
                }, LinearLayout.LayoutParams(-1, -2))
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
            is LobbyState.Idle -> "Siap terhubung"
            is LobbyState.Working -> runCatching { context.getString(st.step) }.getOrDefault("Menghubungkan...")
            is LobbyState.Waiting -> "Room: ${st.code} · Menunggu..."
            is LobbyState.Searching -> "Mencari lawan..."
            is LobbyState.Starting -> "Terhubung: ${st.peer}"
            is LobbyState.LanHosting -> "Host: ${st.ips.joinToString()}"
            is LobbyState.LanSearching -> "Memindai Wi-Fi..."
            is LobbyState.Failed -> runCatching { context.getString(st.message) }.getOrDefault("Gagal terhubung.")
        }

        val dotColor = when (st) {
            is LobbyState.Starting, is LobbyState.LanHosting -> accentGreen
            is LobbyState.Failed -> dangerRed
            else -> accentOrange
        }
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }

        val busy = isBusy(st)
        footerBtn.text = if (busy) "Batal" else if (page == OnlinePage.MAIN) "Tutup" else "Kembali"
        footerBtn.setTextColor(if (busy) dangerRed else textPrimary)
        footerBtn.background = pillBg(if (busy) Color.argb(44, 255, 94, 87) else Color.argb(28, 255, 255, 255), 14)
        footerBtn.setOnClickListener {
            if (busy) lobby.cancel() else back()
        }
    }

    private fun pillBg(color: Int, radDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(radDp.toFloat())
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
