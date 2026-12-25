package nsun5.port

import android.app.AlertDialog
import android.widget.LinearLayout
import kotlinx.coroutines.launch
import nsun5.port.data.LogExport

/** Mods Manager, Import, dan Pengaturan lobby, semuanya layar penuh. */
internal object LobbyScreens {

    fun mods(act: MainActivity) {
        val screen = RxlScreen(act, "NSUN5  ·  MODS", "Mods Manager")
        screen.actions.addView(Rxl.pill(act, "+ Import", primary = true) {
            screen.close()
            imports(act)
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
                act.t("File mod ini dihapus permanen dari NSUN5.", "This mod is permanently removed from NSUN5."),
                act.t("Hapus", "Delete"),
            ) { change(delete) }
        }.apply { layoutParams = LinearLayout.LayoutParams(Rxl.dp(act, 36), Rxl.dp(act, 36)) }

        render = {
            val body = screen.body
            body.removeAllViews()
            val mods = runCatching { act.modMgr.listMods() }.getOrDefault(emptyList())
            val packs = runCatching { act.texPacks.list() }.getOrDefault(emptyList())
            screen.subtitle.text = act.t(
                "${mods.count { it.enabled }}/${mods.size} mod aktif · ${packs.count { it.enabled }}/${packs.size} texture aktif",
                "${mods.count { it.enabled }}/${mods.size} mods on · ${packs.count { it.enabled }}/${packs.size} textures on",
            )

            Rxl.section(act, body, "MOD ISO")
            val mg = Rxl.group(act, body)
            if (mods.isEmpty()) {
                Rxl.row(act, mg, "info", act.t("Belum ada mod", "No mods yet"), act.t("Ketuk + Import", "Tap + Import"))
            }
            for (m in mods) {
                Rxl.row(
                    act, mg, "folder", m.name, "${m.files} file · ${RxlBrowser.size(m.bytes)}",
                    listOf(
                        Rxl.toggle(act, m.enabled) { on -> change { act.modMgr.setEnabled(m, on) } },
                        trash(m.name) { act.modMgr.delete(m) },
                    ),
                )
            }

            Rxl.section(act, body, "TEXTURE PACK")
            val tg = Rxl.group(act, body)
            if (packs.isEmpty()) {
                Rxl.row(act, tg, "info", act.t("Belum ada texture pack", "No texture packs yet"), act.t("Ketuk + Import", "Tap + Import"))
            }
            for (p in packs) {
                Rxl.row(
                    act, tg, "sliders", p.name,
                    "${p.textures} ${act.t("tekstur", "textures")} · ${RxlBrowser.size(p.bytes)}",
                    listOf(
                        Rxl.toggle(act, p.enabled) { on -> change { act.texPacks.setEnabled(p, on) } },
                        trash(p.name) { act.texPacks.delete(p) },
                    ),
                )
            }
        }
        render()
        screen.show()
    }

    fun imports(act: MainActivity) {
        val screen = RxlScreen(act, "NSUN5  ·  IMPORT", "Import Mods")
        screen.subtitle.text = act.t("Pilih jenis file", "Choose a package type")
        val g = Rxl.group(act, screen.body)
        Rxl.row(act, g, "sliders", "Texture Pack (.zip)", act.t("Ganti tekstur HD dan UI", "Replace HD textures and UI")) {
            screen.close()
            act.pickTexturePack()
        }
        Rxl.row(act, g, "folder", "Mod Disc (.iso)", act.t("Pasang mod ISO NSUN5", "Install an NSUN5 mod ISO")) {
            screen.close()
            act.pickModIso()
        }
        screen.show()
    }

    fun settings(act: MainActivity) {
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
                settings(act)
            }),
        )
        Rxl.row(
            act, g, "info", act.t("Ekspor Log", "Export Logs"),
            act.t("Simpan nsun5.log ke folder Download", "Save nsun5.log to the Download folder"),
            listOf(Rxl.pill(act, act.t("Ekspor", "Export"), primary = true) { exportLog(act) }),
        )
        screen.show()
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
