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

/** Menu jeda di dalam game: hanya pengaturan inti (Grafis & Driver). */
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

    private val tabs = listOf("Grafis", "Driver")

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
        head.addView(
            Rxl.pill(context, "Keluar", primary = false) { actions.quit() },
            LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) },
        )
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
        if (activeTab == 0) graphics() else driver()
    }

    private fun graphics() {
        val g = Rxl.group(context, content)

        val curRen = if (state.get(EngineSettings.RENDERER, 1) == 2) 1 else 0
        Rxl.row(
            context, g, null, "Render", "Berlaku setelah game dibuka ulang",
            listOf(Rxl.choices(context, listOf("Vulkan", "OpenGL ES"), curRen) { idx ->
                setEng(EngineSettings.RENDERER, if (idx == 1) 2 else 1)
            }),
        )

        val curRes = state.get(
            EngineSettings.RES_PCT,
            (state.get(EngineSettings.SCALE4, 4) * 25).coerceIn(25, 200),
        ).coerceIn(25, 200)
        slider(g, "Resolusi", 25, 200, curRes, 5, { "$it%" }) { v ->
            setEng(EngineSettings.RES_PCT, v)
        }

        val aspects = listOf(0, 1333, 1778, 2222)
        val curAspect = aspects.indexOf(state.get(EngineSettings.ASPECT, 0)).coerceAtLeast(0)
        Rxl.row(
            context, g, null, "Layar",
            trailing = listOf(Rxl.choices(context, listOf("Full", "4:3", "16:9", "Wide"), curAspect) { idx ->
                setEng(EngineSettings.ASPECT, aspects[idx])
            }),
        )

        val fpsSteps = listOf(30, 60, 90, 120, 240)
        val rawFps = state.get(EngineSettings.FPS_MODE, 60)
        val curFpsIdx = fpsSteps.indexOf(rawFps).let { if (it >= 0) it else 1 }
        Rxl.row(
            context, g, null, "FPS Limit",
            trailing = listOf(Rxl.choices(context, listOf("30", "60", "90", "120", "240"), curFpsIdx) { idx ->
                setEng(EngineSettings.FPS_MODE, fpsSteps[idx])
            }),
        )

        Rxl.row(
            context, g, null, "VSync",
            trailing = listOf(Rxl.toggle(context, state.get(EngineSettings.VSYNC, 0) != 0) { on ->
                setEng(EngineSettings.VSYNC, if (on) 1 else 0)
            }),
        )
    }

    private fun driver() {
        Rxl.section(context, content, "DRIVER CUSTOM")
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
    }

    private fun pickDriver(id: String?) {
        drivers.select(id)
        rerender()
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
        seek.progress = ((current - min) / step).coerceIn(0, seek.max)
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
