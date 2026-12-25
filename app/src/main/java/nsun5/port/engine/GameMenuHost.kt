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
import nsun5.port.touch.TouchMode
import kotlin.math.roundToInt

/** Menu jeda di dalam game, layar penuh bergaya rXL. */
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
        val pct = state.get(EngineSettings.RES_PCT, (state.get(EngineSettings.SCALE4, 4) * 25)).coerceIn(20, 200)
        val dm = context.resources.displayMetrics
        val baseW = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1280)
        val baseH = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
        fun size(p: Int): String {
            val w = ((baseW * p / 100.0).roundToInt().coerceIn(160, 4096) / 2) * 2
            val h = ((baseH * p / 100.0).roundToInt().coerceIn(90, 4096) / 2) * 2
            return "$p% · ${w}×${h}"
        }

        val g = Rxl.group(context, content)
        slider(g, "Resolusi", 20, 200, pct, 5, ::size) { setEng(EngineSettings.RES_PCT, it) }

        val aspects = listOf(0, 1333, 1778, 2389)
        Rxl.row(context, g, null, "Rasio Aspek", trailing = listOf(Rxl.choices(
            context, listOf("Full", "4:3", "16:9", "Wide"),
            aspects.indexOf(state.get(EngineSettings.ASPECT, 0)).coerceAtLeast(0),
        ) { setEng(EngineSettings.ASPECT, aspects[it]) }))

        val rates = listOf(30, 60, 90, 120)
        Rxl.row(context, g, null, "Frame", trailing = listOf(Rxl.choices(
            context, rates.map { it.toString() },
            rates.indexOf(state.get(EngineSettings.FPS_MODE, 60)).coerceAtLeast(0),
        ) { setEng(EngineSettings.FPS_MODE, rates[it]) }))

        val fxMask = EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW
        val fxOff = (state.get(EngineSettings.FX_OFF, 0) and fxMask) != 0
        Rxl.row(context, g, null, "Partikel Efek", trailing = listOf(Rxl.toggle(context, !fxOff) { on ->
            setEng(EngineSettings.FX_OFF, if (on) 0 else fxMask)
        }))

        Rxl.row(context, g, null, "VSync", trailing = listOf(
            Rxl.toggle(context, state.get(EngineSettings.VSYNC, 0) == 1) { on ->
                setEng(EngineSettings.VSYNC, if (on) 1 else 0)
            }
        ))

        val meter = state.get(EngineSettings.METER, 0)
        Rxl.row(context, g, null, "Info Performa", trailing = listOf(Rxl.choices(
            context, listOf("Off", "FPS", "Full"),
            if (meter <= 0) 0 else if (meter == 1) 1 else 2,
        ) { setEng(EngineSettings.METER, listOf(0, 1, 3)[it]) }))

        Rxl.row(context, g, null, "Renderer", "Berlaku setelah game dibuka ulang", listOf(Rxl.choices(
            context, listOf("Auto", "Vulkan", "GLES"),
            state.get(EngineSettings.RENDERER, 0).coerceIn(0, 2),
        ) { setEng(EngineSettings.RENDERER, it) }))
    }

    private fun controls() {
        val tc = state.touch
        val g = Rxl.group(context, content)
        Rxl.row(context, g, null, "Kontrol Sentuh", trailing = listOf(Rxl.toggle(context, tc.mode != TouchMode.OFF) { on ->
            val next = state.touch.copy(mode = if (on) TouchMode.AUTO else TouchMode.OFF)
            state.touch = next
            actions.touch(next)
            rerender()
        }))
        slider(g, "Opasitas Tombol", 0, 100, tc.opacity.coerceIn(0, 100), 1, { "$it%" }) { v ->
            val next = state.touch.copy(opacity = v)
            state.touch = next
            actions.touch(next)
        }
        slider(g, "Ukuran Tombol", 60, 150, (tc.scale * 100f).roundToInt().coerceIn(60, 150), 1, { "$it%" }) { v ->
            val next = state.touch.copy(scale = v / 100f)
            state.touch = next
            actions.touch(next)
        }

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
                "Catatan: renderer Vulkan Standalone saat ini masih memakai driver bawaan HP, " +
                    "jadi pilihan ini belum mengubah performa. Driver Turnip hanya untuk GPU Adreno, bukan Mali.",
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
        Rxl.row(context, g, null, "Orientasi Layar", trailing = listOf(Rxl.choices(
            context, listOf("Lanskap", "Potret", "Auto"),
            state.get(EngineSettings.ORIENTATION, 0).coerceIn(0, 2),
        ) { setEng(EngineSettings.ORIENTATION, it) }))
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
