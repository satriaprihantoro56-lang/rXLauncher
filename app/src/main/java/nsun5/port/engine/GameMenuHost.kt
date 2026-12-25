package nsun5.port.engine

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Toast
import nsun5.port.Rxl
import nsun5.port.RxlBrowser
import nsun5.port.data.EngineSettings
import nsun5.port.data.GpuDrivers
import nsun5.port.touch.PadMap
import nsun5.port.touch.PadSkin
import nsun5.port.touch.PadStyle
import nsun5.port.touch.TouchLayout
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

/** Menu jeda di dalam game, layar penuh 5 tab lengkap bergaya rXL. */
class GameMenuHost(
    context: Context,
    val state: GameMenuState,
    private val actions: GameMenuActions,
) : FrameLayout(context) {
    private val drivers = GpuDrivers(context, context.contentResolver)
    private val tabBar = Rxl.line(context)
    private val subtitle = Rxl.text(context, "", 12f, Rxl.DIM)
    private val scroll = ScrollView(context)
    private val content = Rxl.column(context)
    private var activeTab = 0

    private val tabs = listOf("Grafis", "Kontrol", "Online", "Driver", "Sistem")

    init {
        setBackgroundColor(Color.argb(236, 7, 9, 14))
        isClickable = true
        isFocusable = true
        visibility = GONE

        val page = Rxl.column(context)
        page.setPadding(dp(36), dp(16), dp(36), 0)

        val head = Rxl.line(context)
        head.addView(Rxl.iconButton(context, "back") { actions.resume() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val names = Rxl.column(context)
        names.setPadding(dp(14), 0, dp(8), 0)
        names.addView(
            Rxl.text(context, if (state.online) "NSUN5  ·  ONLINE" else "NSUN5  ·  PAUSED", 10f, Rxl.ORANGE, 700)
                .apply { letterSpacing = 0.14f }
        )
        names.addView(Rxl.text(context, "Pengaturan", 23f, Rxl.TEXT, 700))
        names.addView(subtitle)
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Rxl.pill(context, "Lanjutkan", primary = true) { actions.resume() })
        page.addView(head)

        page.addView(tabBar, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })

        scroll.isVerticalScrollBarEnabled = false
        content.setPadding(0, 0, 0, dp(30))
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(page, LayoutParams(-1, -1))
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
        animate().alpha(1f).setDuration(180).start()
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
        tabBar.removeAllViews()
        tabs.forEachIndexed { i, label ->
            tabBar.addView(
                Rxl.pill(context, label, primary = i == activeTab) {
                    activeTab = i
                    render()
                    scroll.scrollTo(0, 0)
                },
                LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(8) },
            )
        }
        content.removeAllViews()
        subtitle.text = "Renderer: ${state.rendererInUse}"
        when (activeTab) {
            0 -> graphics()
            1 -> controls()
            2 -> online()
            3 -> driver()
            else -> system()
        }
    }

    private fun graphics() {
        val g = Rxl.group(context, content)

        val curRen = if (state.get(EngineSettings.RENDERER, 1) == 2) 1 else 0
        Rxl.row(context, g, null, "Renderer", "Berlaku setelah game dibuka ulang", listOf(Rxl.choices(
            context, listOf("Vulkan", "OpenGL ES"), curRen,
        ) { idx -> setEng(EngineSettings.RENDERER, if (idx == 1) 2 else 1) }))

        val steps = EngineSettings.SCALE_STEPS
        val q = state.get(EngineSettings.SCALE4, 4).let { v ->
            steps.minByOrNull { kotlin.math.abs(it - v) } ?: 4
        }
        fun scaleLbl(v: Int): String = if (v % 4 == 0) "${v / 4}x" else "${v / 4.0}x"
        val resBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val resHead = Rxl.line(context)
        resHead.addView(Rxl.text(context, "Resolusi Internal", 14f, Rxl.TEXT, 600), LinearLayout.LayoutParams(0, -2, 1f))
        resHead.addView(Rxl.text(context, "${scaleLbl(q)} · ${128 * q}×${112 * q}", 12.5f, Rxl.ORANGE, 700))
        resBox.addView(resHead, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        listOf(steps.take(7), steps.drop(7)).forEachIndexed { rIdx, rowSteps ->
            val row = Rxl.line(context)
            rowSteps.forEachIndexed { i, sv ->
                val pill = Rxl.pill(context, scaleLbl(sv), primary = sv == q) {
                    setEng(EngineSettings.SCALE4, sv)
                }
                row.addView(pill, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (i > 0) leftMargin = dp(6)
                })
            }
            resBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                if (rIdx > 0) topMargin = dp(6)
            })
        }
        g.addView(resBox, LinearLayout.LayoutParams(-1, -2))

        Rxl.row(context, g, null, "Filter Layar", trailing = listOf(Rxl.choices(
            context, listOf("Bilinear", "Sharp", "FXAA", "CAS"),
            state.get(EngineSettings.FILTER, 0).coerceIn(0, 3),
        ) { setEng(EngineSettings.FILTER, it) }))

        val aspects = listOf(1333, 1778, 2222, 0)
        Rxl.row(context, g, null, "Rasio Aspek", trailing = listOf(Rxl.choices(
            context, listOf("4:3", "16:9", "20:9", "Layar Penuh"),
            aspects.indexOf(state.get(EngineSettings.ASPECT, 0)).coerceAtLeast(0),
        ) { setEng(EngineSettings.ASPECT, aspects[it]) }))

        val fpsVal = if (state.get(EngineSettings.FPS_MODE, 50) == 30) 30 else 50
        Rxl.row(context, g, null, "FPS Limit", trailing = listOf(Rxl.choices(
            context, listOf("30", "50"),
            if (fpsVal == 30) 0 else 1,
        ) { idx -> setEng(EngineSettings.FPS_MODE, if (idx == 0) 30 else 50) }))

        val fgs = listOf(0, 2, 3, 4)
        val fgCur = fgs.indexOf(state.get(EngineSettings.ZERO_FG, 0)).coerceAtLeast(0)
        Rxl.row(context, g, null, "Frame Gen (ZeroFG)", "Offline · berlaku setelah restart", listOf(Rxl.choices(
            context, listOf("Off", "2x", "3x", "4x"), fgCur,
        ) { setEng(EngineSettings.ZERO_FG, fgs[it]) }))

        Rxl.row(context, g, null, "Light Mode", "Berlaku setelah restart", listOf(Rxl.toggle(
            context, state.get(EngineSettings.LIGHT_MODE, 0) == 1,
        ) { on -> setEng(EngineSettings.LIGHT_MODE, if (on) 1 else 0) }))

        Rxl.row(context, g, null, "Native Renderer (Eksperimental)", "Berlaku setelah restart", listOf(Rxl.toggle(
            context, state.get(EngineSettings.NATIVE_RENDER, 0) == 1,
        ) { on -> setEng(EngineSettings.NATIVE_RENDER, if (on) 1 else 0) }))

        val meter = state.get(EngineSettings.METER, 0).coerceIn(0, 3)
        Rxl.row(context, g, null, "Penghitung FPS", trailing = listOf(Rxl.choices(
            context, listOf("Off", "FPS", "FPS+ms", "Full"),
            meter,
        ) { setEng(EngineSettings.METER, it) }))
    }

    private fun controls() {
        val tc = state.touch
        val g = Rxl.group(context, content)
        Rxl.row(context, g, null, "Kontrol Sentuh", trailing = listOf(Rxl.choices(
            context, listOf("Off", "Auto", "Selalu"),
            tc.mode.ordinal.coerceIn(0, 2),
        ) { idx ->
            val next = state.touch.copy(mode = TouchMode.entries[idx])
            state.touch = next
            actions.touch(next)
            rerender()
        }))
        Rxl.row(context, g, null, "Tata Letak", trailing = listOf(Rxl.choices(
            context, listOf("Mobile", "Klasik"),
            tc.layout.ordinal.coerceIn(0, 1),
        ) { idx ->
            val next = state.touch.copy(layout = TouchLayout.entries[idx])
            state.touch = next
            actions.touch(next)
            rerender()
        }))
        if (tc.layout == TouchLayout.MOBILE) {
            Rxl.row(context, g, null, "Gaya Tombol", trailing = listOf(Rxl.choices(
                context, listOf("Ink", "Glass"),
                tc.style.ordinal.coerceIn(0, 1),
            ) { idx ->
                val next = state.touch.copy(style = PadStyle.entries[idx])
                state.touch = next
                actions.touch(next)
                rerender()
            }))
        }
        Rxl.row(context, g, null, "Skin Ikon", trailing = listOf(Rxl.choices(
            context, listOf("PS", "Xbox", "Nintendo"),
            tc.skin.ordinal.coerceIn(0, 2),
        ) { idx ->
            val next = state.touch.copy(skin = PadSkin.entries[idx])
            state.touch = next
            actions.touch(next)
            rerender()
        }))
        slider(g, "Opasitas", 10, 100, tc.opacity.coerceIn(10, 100), 10, { "$it%" }) { v ->
            val next = state.touch.copy(opacity = v)
            state.touch = next
            actions.touch(next)
        }
        slider(g, "Ukuran Tombol", 50, 200, (tc.scale * 100f).roundToInt().coerceIn(50, 200), 10, { "$it%" }) { v ->
            val next = state.touch.copy(scale = v / 100f)
            state.touch = next
            actions.touch(next)
        }
        if (tc.layout == TouchLayout.MOBILE) {
            Rxl.row(context, g, null, "Nama Tombol", trailing = listOf(Rxl.toggle(context, tc.showNames) { on ->
                val next = state.touch.copy(showNames = on)
                state.touch = next
                actions.touch(next)
            }))
        }
        Rxl.row(context, g, null, "Getar Sentuh", trailing = listOf(Rxl.toggle(context, tc.haptics) { on ->
            val next = state.touch.copy(haptics = on)
            state.touch = next
            actions.touch(next)
        }))
        Rxl.row(context, g, null, "Analog Mengambang", trailing = listOf(Rxl.toggle(context, tc.sticksFloat) { on ->
            val next = state.touch.copy(sticksFloat = on)
            state.touch = next
            actions.touch(next)
        }))

        val mashSteps = listOf(100, 125, 150, 165, 200)
        Rxl.row(context, g, null, "Bantuan Mash", trailing = listOf(Rxl.choices(
            context, listOf("1x", "1.25x", "1.5x", "1.65x", "2x"),
            mashSteps.indexOf(state.get(EngineSettings.MASH_PERCENT, 100)).coerceAtLeast(0),
        ) { setEng(EngineSettings.MASH_PERCENT, mashSteps[it]) }))

        Rxl.section(context, content, "TATA LETAK & GAMEPAD")
        val more = Rxl.group(context, content)
        Rxl.row(context, more, "target", "Edit Posisi Tombol", "Geser dan atur ukuran tiap tombol") { actions.editLayout() }
        Rxl.row(
            context, more, "sliders", "Reset Mapping Gamepad",
            if (state.controllers.isEmpty()) "Tidak ada gamepad terhubung" else state.controllers.joinToString(),
        ) {
            val map = PadMap()
            state.padMap = map
            actions.padMap(map)
            toast("Mapping gamepad di-reset")
        }
    }

    private fun online() {
        val blocked = actions.onlineBlocked()
        val g = Rxl.group(context, content)
        Rxl.row(
            context, g, "globe", "Mode Online",
            blocked ?: "Main lawan pemain lain lewat internet atau Wi-Fi",
            if (blocked == null) listOf(Rxl.pill(context, "Buka", primary = true) { actions.openOnline() }) else emptyList(),
        )
    }

    private fun driver() {
        Rxl.section(context, content, "DRIVER GPU")
        val g = Rxl.group(context, content)
        val selected = drivers.selected()
        Rxl.row(
            context, g, "bolt", "Driver Bawaan HP", "Driver Vulkan dari sistem Android",
            listOf(Rxl.toggle(context, selected == null) { pickDriver(null) }),
        )
        for (d in drivers.list()) {
            val remove = Rxl.iconButton(context, "trash", Rxl.RED) {
                (context as? Activity)?.let { a ->
                    Rxl.confirm(a, "Hapus ${d.name}?", "Driver ini dihapus dari NSUN5.", "Hapus") {
                        drivers.delete(d)
                        rerender()
                    }
                }
            }
            remove.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            Rxl.row(
                context, g, "bolt", d.name, "${d.version} ${d.library}".trim(),
                listOf(Rxl.toggle(context, selected?.id == d.id) { pickDriver(d.id) }, remove),
            )
        }
        Rxl.row(context, g, "plus", "Import Driver (.zip / .adpkg)", "Pilih lewat browser NSUN5") {
            val a = context as? Activity ?: return@row
            RxlBrowser.open(a, "Pilih Driver GPU", setOf("zip", "adpkg")) { file ->
                val drv = runCatching { drivers.import(Uri.fromFile(file)) }.getOrNull()
                if (drv == null) {
                    toast("File driver tidak valid")
                } else {
                    drivers.select(drv.id)
                    toast("Driver '${drv.name}' tersimpan")
                    rerender()
                }
            }
        }
        content.addView(
            Rxl.text(
                context,
                "Mendukung driver kustom Mali (PanVK) dan Adreno (Turnip) melalui AdrenoTools namespace bypass; jika driver gagal dimuat, game otomatis fallback ke driver bawaan HP.",
                11.5f, Rxl.DIM,
            ).apply { setPadding(dp(6), dp(10), dp(6), 0) }
        )
    }

    private fun pickDriver(id: String?) {
        drivers.select(id)
        rerender()
    }

    private fun system() {
        val g = Rxl.group(context, content)
        Rxl.row(context, g, null, "Orientasi", "Terkunci di Lanskap")
        Rxl.row(context, g, null, "Skip Intro", "Lewati logo dan intro otomatis saat game dibuka", listOf(Rxl.toggle(
            context, state.get(EngineSettings.SKIP_INTRO, 0) == 1,
        ) { on -> setEng(EngineSettings.SKIP_INTRO, if (on) 1 else 0) }))
        Rxl.row(context, g, "playfill", "Lanjutkan Game") { actions.resume() }
        Rxl.row(context, g, "close", "Keluar ke Lobby", "Progres yang belum disimpan akan hilang") { actions.quit() }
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
        box.setPadding(dp(14), dp(12), dp(14), dp(8))
        val top = Rxl.line(context)
        top.addView(Rxl.text(context, title, 14.5f, Rxl.TEXT, 600), LinearLayout.LayoutParams(0, -2, 1f))
        val value = Rxl.text(context, label(current), 12f, Rxl.ORANGE, 700)
        top.addView(value)
        box.addView(top)
        val seek = SeekBar(context)
        seek.max = (max - min) / step
        seek.progress = (current - min) / step
        seek.progressTintList = android.content.res.ColorStateList.valueOf(Rxl.ORANGE)
        seek.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(19), dp(19))
            setColor(Color.WHITE)
        }
        seek.splitTrack = false
        seek.setPadding(dp(10), dp(8), dp(10), dp(8))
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

    private fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}
