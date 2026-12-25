package nsun5.port

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.widget.LinearLayout
import android.widget.SeekBar
import kotlinx.coroutines.launch
import nsun5.port.data.EngineSettings
import nsun5.port.data.GpuDrivers
import nsun5.port.data.LogExport
import nsun5.port.data.SaveManager
import kotlin.math.roundToInt

/**
 * - mods(): 1 menu gabungan Mod ISO + Texture Pack (ON/OFF + Hapus)
 * - imports(): langsung buka browser file .zip/.iso
 * - settings(): Pengaturan Game lengkap (terpisah dari pengaturan launcher)
 * - systemSettings(): HANYA Bahasa & Ekspor Log (dipanggil dari icon NSUN5 kanan atas)
 */
internal object LobbyScreens {

    fun mods(act: MainActivity) {
        val screen = RxlScreen(act, "NSUN5  ·  MODS", "Mods Manager")
        screen.actions.addView(Rxl.pill(act, "+ Import", primary = true) {
            screen.close()
            act.pickAnyMod()
        })

        lateinit var render: () -> Unit
        var busy = false

        fun change(work: suspend () -> Unit) {
            if (busy) return
            busy = true
            act.scope.launch {
                try {
                    work()
                } catch (e: Exception) {
                    act.toast(e.message ?: e.toString())
                }
                busy = false
                screen.keepScroll(render)
                act.refreshStatus()
            }
        }

        fun trash(name: String, delete: suspend () -> Unit) = Rxl.iconButton(act, "trash", Rxl.RED) {
            Rxl.confirm(
                act,
                act.t("Hapus $name?", "Delete $name?"),
                act.t("File ini dihapus permanen dari NSUN5.", "This item is permanently removed from NSUN5."),
                act.t("Hapus", "Delete"),
            ) { change(delete) }
        }.apply { layoutParams = LinearLayout.LayoutParams(Rxl.dp(act, 36), Rxl.dp(act, 36)) }

        render = {
            val body = screen.body
            body.removeAllViews()
            val mods = runCatching { act.modMgr.listMods() }.getOrDefault(emptyList())
            val packs = runCatching { act.texPacks.list() }.getOrDefault(emptyList())
            val totalOn = mods.count { it.enabled } + packs.count { it.enabled }
            val totalAll = mods.size + packs.size
            screen.subtitle.text = act.t(
                "$totalOn/$totalAll aktif · ${mods.size} mod · ${packs.size} texture",
                "$totalOn/$totalAll on · ${mods.size} mods · ${packs.size} textures",
            )

            val g = Rxl.group(act, body)
            if (totalAll == 0) {
                Rxl.row(
                    act, g, "info",
                    act.t("Belum ada mod atau texture", "No mods or texture packs yet"),
                    act.t("Ketuk + Import untuk memilih file .zip atau .iso", "Tap + Import to pick a .zip or .iso file"),
                )
            } else {
                for (m in mods) {
                    Rxl.row(
                        act, g, "folder", m.name,
                        "MOD ISO · ${m.files} file · ${RxlBrowser.size(m.bytes)}",
                        listOf(
                            Rxl.toggle(act, m.enabled) { on -> change { act.modMgr.setEnabled(m, on) } },
                            trash(m.name) { act.modMgr.delete(m) },
                        ),
                    )
                }
                for (p in packs) {
                    Rxl.row(
                        act, g, "sliders", p.name,
                        "TEXTURE · ${p.textures} ${act.t("tekstur", "textures")} · ${RxlBrowser.size(p.bytes)}",
                        listOf(
                            Rxl.toggle(act, p.enabled) { on -> change { act.texPacks.setEnabled(p, on) } },
                            trash(p.name) { act.texPacks.delete(p) },
                        ),
                    )
                }
            }
        }
        render()
        screen.show()
    }

    fun imports(act: MainActivity) {
        act.pickAnyMod()
    }

    /** Khusus icon NSUN5 pojok kanan atas: HANYA Bahasa dan Ekspor Log. */
    fun systemSettings(act: MainActivity) {
        val screen = RxlScreen(act, "rX-LABS  ·  SYSTEM", act.t("Pengaturan", "Settings"))
        screen.subtitle.text = "NSUN5 v${Updater.currentVersion(act)}"
        val g = Rxl.group(act, screen.body)
        val english = act.pref.getInt("lang", 0) == 1
        Rxl.row(
            act, g, "globe", act.t("Bahasa", "Language"), act.t("Bahasa tampilan launcher", "Launcher language"),
            listOf(Rxl.choices(act, listOf("Indonesia", "English"), if (english) 1 else 0) { i ->
                act.pref.edit().putInt("lang", i).apply()
                screen.close()
                act.rebuild()
                systemSettings(act)
            }),
        )
        Rxl.row(
            act, g, "info", act.t("Ekspor Log", "Export Logs"),
            act.t("Simpan nsun5.log ke folder Download", "Save nsun5.log to the Download folder"),
            listOf(Rxl.pill(act, act.t("Ekspor", "Export"), primary = true) { exportLog(act) }),
        )
        screen.show()
    }

    /** Khusus tile Pengaturan Game di samping tile game/Mods/Import: terpisah dari Bahasa/Log. */
    fun settings(act: MainActivity) {
        val es = EngineSettings(act.paths.settings)
        val drivers = GpuDrivers(act, act.contentResolver)
        val screen = RxlScreen(act, "NSUN5  ·  GAME SETTINGS", act.t("Pengaturan Game", "Game Settings"))
        screen.subtitle.text = act.t("Grafis, Save 100%, Driver GPU, dan Orientasi", "Graphics, 100% Save, GPU Driver, and Orientation")

        lateinit var render: () -> Unit

        fun setEng(key: String, value: Int) {
            es.set(key, value)
            screen.keepScroll(render)
        }

        render = {
            val body = screen.body
            body.removeAllViews()

            // --- GRAFIS ---
            Rxl.section(act, body, act.t("GRAFIS", "GRAPHICS"))
            val gfx = Rxl.group(act, body)

            val pct = es.get(EngineSettings.RES_PCT, (es.get(EngineSettings.SCALE4, 4) * 25)).coerceIn(20, 200)
            val dm = act.resources.displayMetrics
            val baseW = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1280)
            val baseH = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
            fun sizeLabel(p: Int): String {
                val w = ((baseW * p / 100.0).roundToInt().coerceIn(160, 4096) / 2) * 2
                val h = ((baseH * p / 100.0).roundToInt().coerceIn(90, 4096) / 2) * 2
                return "$p% · ${w}×${h}"
            }
            sliderRow(act, gfx, act.t("Resolusi Render", "Render Resolution"), 20, 200, pct, 5, ::sizeLabel) {
                setEng(EngineSettings.RES_PCT, it)
            }

            val aspects = listOf(0, 1333, 1778, 2389)
            Rxl.row(
                act, gfx, null, act.t("Rasio Aspek", "Aspect Ratio"),
                trailing = listOf(Rxl.choices(
                    act, listOf("Full", "4:3", "16:9", "Wide"),
                    aspects.indexOf(es.get(EngineSettings.ASPECT, 0)).coerceAtLeast(0),
                ) { setEng(EngineSettings.ASPECT, aspects[it]) }),
            )

            val rates = listOf(30, 60, 90, 120)
            Rxl.row(
                act, gfx, null, act.t("Target Frame", "Frame Target"),
                act.t("30 = stabil di HP low-end · 60+ = mode cepat", "30 = stable on low-end · 60+ = fast mode"),
                listOf(Rxl.choices(
                    act, rates.map { it.toString() },
                    rates.indexOf(es.get(EngineSettings.FPS_MODE, 60)).coerceAtLeast(0),
                ) { setEng(EngineSettings.FPS_MODE, rates[it]) }),
            )

            val fxMask = EngineSettings.FX_OFF_PARTICLES or EngineSettings.FX_OFF_GLOW
            val fxOff = (es.get(EngineSettings.FX_OFF, 0) and fxMask) != 0
            Rxl.row(
                act, gfx, null, act.t("Partikel & Glow", "Particles & Glow"),
                act.t("Matikan agar lebih ringan di HP low-end", "Turn off for better low-end performance"),
                listOf(Rxl.toggle(act, !fxOff) { on ->
                    setEng(EngineSettings.FX_OFF, if (on) 0 else fxMask)
                }),
            )

            Rxl.row(
                act, gfx, null, "VSync",
                trailing = listOf(Rxl.toggle(act, es.get(EngineSettings.VSYNC, 0) == 1) { on ->
                    setEng(EngineSettings.VSYNC, if (on) 1 else 0)
                }),
            )

            val meter = es.get(EngineSettings.METER, 0)
            Rxl.row(
                act, gfx, null, "Perf Overlay",
                trailing = listOf(Rxl.choices(
                    act, listOf("Off", "FPS", "Full"),
                    if (meter <= 0) 0 else if (meter == 1) 1 else 2,
                ) { setEng(EngineSettings.METER, listOf(0, 1, 3)[it]) }),
            )

            Rxl.row(
                act, gfx, null, "Renderer",
                act.t("Berlaku saat game dibuka ulang", "Applies on next game launch"),
                listOf(Rxl.choices(
                    act, listOf("Auto", "Vulkan", "GLES"),
                    es.get(EngineSettings.RENDERER, 0).coerceIn(0, 2),
                ) { setEng(EngineSettings.RENDERER, it) }),
            )

            Rxl.row(
                act, gfx, null, act.t("Orientasi Layar", "Orientation"),
                trailing = listOf(Rxl.choices(
                    act, listOf(act.t("Lanskap", "Landscape"), act.t("Potret", "Portrait"), "Auto"),
                    es.get(EngineSettings.ORIENTATION, 0).coerceIn(0, 2),
                ) { setEng(EngineSettings.ORIENTATION, it) }),
            )

            // --- SAVE DATA ---
            Rxl.section(act, body, "SAVE DATA")
            val saveGrp = Rxl.group(act, body)
            Rxl.row(
                act, saveGrp, "star", act.t("Pasang Save 100%", "Install 100% Save"),
                act.t("Buka semua karakter & mode (save lama di-backup otomatis)", "Unlock all characters & modes (old save is auto-backed up)"),
                listOf(Rxl.pill(act, act.t("Pasang", "Install"), primary = true) {
                    Rxl.confirm(
                        act,
                        act.t("Pasang Save 100%?", "Install 100% Save?"),
                        act.t("Save saat ini akan di-backup dulu lalu diganti save 100%.", "Your current save will be backed up and replaced with the 100% save."),
                        act.t("Pasang", "Install"),
                    ) {
                        act.scope.launch {
                            val res = runCatching { SaveManager(act, act.paths).install100PercentSave() }
                            res.onSuccess {
                                act.toast(act.t("Save 100% berhasil dipasang!", "100% save installed!"))
                            }.onFailure {
                                act.toast(act.t("Gagal pasang save: ${it.message}", "Failed to install save: ${it.message}"))
                            }
                        }
                    }
                }),
            )

            // --- DRIVER GPU ---
            Rxl.section(act, body, "DRIVER GPU")
            val drvGrp = Rxl.group(act, body)
            val selected = drivers.selected()
            Rxl.row(
                act, drvGrp, "bolt", act.t("Driver Bawaan HP", "System Driver"),
                act.t("Vulkan bawaan sistem Android", "Default Android Vulkan driver"),
                listOf(Rxl.toggle(act, selected == null) {
                    drivers.select(null)
                    screen.keepScroll(render)
                }),
            )
            for (d in drivers.list()) {
                val remove = Rxl.iconButton(act, "trash", Rxl.RED) {
                    Rxl.confirm(
                        act,
                        act.t("Hapus ${d.name}?", "Delete ${d.name}?"),
                        act.t("Driver ini dihapus dari NSUN5.", "This driver will be removed from NSUN5."),
                        act.t("Hapus", "Delete"),
                    ) {
                        drivers.delete(d)
                        screen.keepScroll(render)
                    }
                }.apply { layoutParams = LinearLayout.LayoutParams(Rxl.dp(act, 36), Rxl.dp(act, 36)) }
                Rxl.row(
                    act, drvGrp, "bolt", d.name, "${d.version} ${d.library}".trim(),
                    listOf(
                        Rxl.toggle(act, selected?.id == d.id) {
                            drivers.select(d.id)
                            screen.keepScroll(render)
                        },
                        remove,
                    ),
                )
            }
            Rxl.row(
                act, drvGrp, "plus",
                act.t("Import Driver (.zip / .adpkg)", "Import Driver (.zip / .adpkg)"),
                act.t("Pilih lewat browser file NSUN5", "Pick via NSUN5 file browser"),
            ) {
                RxlBrowser.open(act, act.t("Pilih Driver GPU", "Pick GPU Driver"), setOf("zip", "adpkg")) { file ->
                    val drv = runCatching { drivers.import(Uri.fromFile(file)) }.getOrNull()
                    if (drv == null) {
                        act.toast(act.t("File driver tidak valid", "Invalid driver package"))
                    } else {
                        drivers.select(drv.id)
                        act.toast(act.t("Driver '${drv.name}' tersimpan", "Driver '${drv.name}' saved"))
                        screen.keepScroll(render)
                    }
                }
            }
            body.addView(
                Rxl.text(
                    act,
                    act.t(
                        "Mendukung driver kustom Mali (PanVK) dan Adreno (Turnip) melalui AdrenoTools namespace bypass; jika driver gagal dimuat, game otomatis fallback ke driver bawaan HP.",
                        "Supports custom Mali (PanVK) and Adreno (Turnip) drivers via AdrenoTools namespace bypass; falls back to the system driver if loading fails.",
                    ),
                    11f, Rxl.DIM,
                ).apply { setPadding(Rxl.dp(act, 6), Rxl.dp(act, 8), Rxl.dp(act, 6), 0) }
            )
        }
        render()
        screen.show()
    }

    private fun sliderRow(
        act: MainActivity,
        group: LinearLayout,
        title: String,
        min: Int,
        max: Int,
        current: Int,
        step: Int,
        label: (Int) -> String,
        onCommit: (Int) -> Unit,
    ) {
        val box = Rxl.column(act)
        box.setPadding(Rxl.dp(act, 14), Rxl.dp(act, 12), Rxl.dp(act, 14), Rxl.dp(act, 8))
        val top = Rxl.line(act)
        top.addView(Rxl.text(act, title, 14.5f, Rxl.TEXT, 600), LinearLayout.LayoutParams(0, -2, 1f))
        val value = Rxl.text(act, label(current), 12f, Rxl.ORANGE, 700)
        top.addView(value)
        box.addView(top)
        val seek = SeekBar(act)
        seek.max = (max - min) / step
        seek.progress = (current - min) / step
        seek.progressTintList = android.content.res.ColorStateList.valueOf(Rxl.ORANGE)
        seek.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(Rxl.dp(act, 19), Rxl.dp(act, 19))
            setColor(Color.WHITE)
        }
        seek.splitTrack = false
        seek.setPadding(Rxl.dp(act, 10), Rxl.dp(act, 8), Rxl.dp(act, 10), Rxl.dp(act, 8))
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

    private fun exportLog(act: MainActivity) {
        Thread {
            val message = runCatching {
                val (_, name, size) = LogExport(act, act.paths).saveToDownloads()
                act.t("Log disimpan: Download/$name", "Log saved: Download/$name") + " (${(size + 1023) / 1024} KB)"
            }.getOrElse { act.t("Gagal ekspor log: ${it.message}", "Log export failed: ${it.message}") }
            act.toast(message)
        }.start()
    }

    fun error(act: MainActivity, title: String, e: Throwable) {
        AlertDialog.Builder(act).setTitle(title).setMessage(e.message ?: e.toString()).setPositiveButton("OK", null).show()
    }
}
