package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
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
import nsun5.port.data.Lan
import nsun5.port.data.LobbyState
import nsun5.port.data.OnlineLobby
import kotlin.math.roundToInt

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
    private fun dpf(v: Float): Float = v * density

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var page = OnlinePage.MAIN
    private var curState: LobbyState = LobbyState.Idle
    private var curLanHosts: List<Lan.Found> = emptyList()

    private val accentOrange = Color.parseColor("#FF8A1E")
    private val accentGold = Color.parseColor("#FFC857")
    private val accentGreen = Color.parseColor("#34D399")
    private val dangerRed = Color.parseColor("#FF453A")
    private val textPrimary = Color.parseColor("#F5F7FA")
    private val textSecondary = Color.argb(165, 226, 232, 240)
    private val surfacePanel = Color.argb(226, 14, 16, 22)
    private val surfaceGroup = Color.argb(150, 26, 30, 40)
    private val borderSubtle = Color.argb(30, 255, 255, 255)
    private val dividerColor = Color.argb(20, 255, 255, 255)

    private val panel: LinearLayout
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private val statusDot = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accentOrange)
        }
    }
    private val statusText = TextView(context).apply {
        setTextColor(textSecondary)
        textSize = 11f
    }
    private val footerBtn = TextView(context).apply {
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(9), dp(14), dp(9))
        isFocusable = true
    }
    private var firstFocusView: View? = null

    init {
        setBackgroundColor(Color.argb(68, 4, 6, 10))
        isClickable = true
        isFocusable = true

        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = LayerDrawable(
                arrayOf(
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dpf(22f)
                        setColor(surfacePanel)
                        setStroke(1, borderSubtle)
                    },
                    GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(accentOrange, accentGold, Color.TRANSPARENT)
                    ).apply {
                        cornerRadius = dpf(2f)
                    }
                )
            ).apply {
                setLayerInset(1, dp(16), 0, dp(16), 0)
                setLayerGravity(1, Gravity.TOP)
                setLayerHeight(1, dp(2))
            }
            elevation = dpf(14f)
            setPadding(dp(16), dp(16), dp(16), dp(14))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(12))
        }
        val titleStack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleStack.addView(TextView(context).apply {
            text = "NSUN5 ONLINE"
            setTextColor(textPrimary)
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        })
        val playerName = lobby.prefs.state.value.name.ifBlank { "Ninja" }
        titleStack.addView(TextView(context).apply {
            text = playerName
            setTextColor(accentGold)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(1), 0, 0)
        })
        header.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(FrameLayout(context).apply {
            background = pillBg(Color.argb(24, 255, 255, 255), 14)
            addView(ImageView(context).apply {
                setImageDrawable(Ic("close"))
                setColorFilter(textPrimary)
            }, LayoutParams(dp(12), dp(12), Gravity.CENTER))
            setOnClickListener { back() }
        }, LinearLayout.LayoutParams(dp(28), dp(28)))
        panel.addView(header)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val statusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.argb(20, 255, 255, 255), 10)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            addView(statusDot, LinearLayout.LayoutParams(dp(6), dp(6)).apply { rightMargin = dp(8) })
            addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
        }
        panel.addView(statusRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
            bottomMargin = dp(8)
        })
        panel.addView(footerBtn, LinearLayout.LayoutParams(-1, -2))

        val panelW = (context.resources.displayMetrics.widthPixels * 0.34f).roundToInt().coerceIn(dp(264), dp(328))
        val lp = LayoutParams(panelW, LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            setMargins(dp(14), dp(20), 0, dp(20))
        }
        addView(panel, lp)

        setOnClickListener { back() }
        panel.setOnClickListener { }

        render()
        lobby.checkService(fp)

        alpha = 0f
        panel.translationX = -dpf(22f)
        animate().alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        panel.animate().translationX(0f).setDuration(240).setInterpolator(DecelerateInterpolator(1.3f)).start()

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
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(14f)
            setColor(surfaceGroup)
            setStroke(1, borderSubtle)
        }
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(context).apply {
            setBackgroundColor(dividerColor)
        }, LinearLayout.LayoutParams(-1, 1).apply {
            leftMargin = dp(42)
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
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { onClick() }
        }
        val iconWrap = FrameLayout(context).apply {
            background = pillBg(Color.argb(30, Color.red(accent), Color.green(accent), Color.blue(accent)), 8)
            addView(ImageView(context).apply {
                setImageDrawable(Ic(iconName))
                setColorFilter(accent)
            }, LayoutParams(dp(14), dp(14), Gravity.CENTER))
        }
        row.addView(iconWrap, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(10) })

        val txt = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        txt.addView(TextView(context).apply {
            text = title
            setTextColor(textPrimary)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
        txt.addView(TextView(context).apply {
            text = subtitle
            setTextColor(textSecondary)
            textSize = 10f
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
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(if (primary) accentOrange else Color.argb(26, 255, 255, 255), 11)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun render() {
        content.removeAllViews()
        firstFocusView = null

        when (page) {
            OnlinePage.MAIN -> {
                val grp = groupBox()
                grp.addView(menuRow("bolt", "Quick Match", "Cari lawan acak", accentOrange) {
                    lobby.cancel()
                    lobby.quick(fp, ranked = false, start = start)
                })
                divider(grp)
                grp.addView(menuRow("star", "Ranked Match", "Match kompetitif & ELO", accentGold) {
                    lobby.cancel()
                    lobby.quick(fp, ranked = true, start = start)
                })
                divider(grp)
                grp.addView(menuRow("plus", "Create Room", "Buat room kode 6 digit", Color.parseColor("#60A5FA")) {
                    lobby.cancel()
                    lobby.create(fp, start = start)
                })
                divider(grp)
                grp.addView(menuRow("hash", "Join Code", "Gabung pakai kode teman", Color.parseColor("#A78BFA")) {
                    lobby.cancel()
                    page = OnlinePage.CODE
                    render()
                })
                divider(grp)
                grp.addView(menuRow("wifi", "Local Wi-Fi", "Main satu hotspot / LAN", accentGreen) {
                    lobby.cancel()
                    page = OnlinePage.LAN
                    render()
                })
                content.addView(grp)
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
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dpf(12f)
                        setColor(Color.argb(32, 255, 255, 255))
                        setStroke(1, borderSubtle)
                    }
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
        footerBtn.background = pillBg(if (busy) Color.argb(40, 255, 69, 58) else Color.argb(24, 255, 255, 255), 11)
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
