package nsun5.port.launcher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import nsun5.port.data.EngineSettings
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDrivers
import nsun5.port.launcher.ui.screens.SettingsTab
import nsun5.port.touch.TouchConfig
import nsun5.port.touch.TouchMode
import nsun5.port.touch.TouchStore

/** The rows of the settings screen. Each one writes what the engine reads at the next start of the game. */
class EngineRows(private val activity: Activity, private val notice: (String) -> Unit) {
    private val paths = GamePaths(activity).also { it.ensure() }
    private val drivers = GpuDrivers(activity, activity.contentResolver)
    private val touch = TouchStore(paths.root)

    // Read again each time: the in-game menu writes the same files.
    private fun engine() = EngineSettings(paths.settings)

    init {
        // Switches that are gone from the menus go back to their defaults.
        val e = engine()
        e.set(EngineSettings.PIN_RENDER, 1)
        e.set(EngineSettings.UNLOCK_ALL, 0)
    }

    private fun <T> next(values: List<T>, current: T, by: Int): T {
        val at = values.indexOf(current).coerceAtLeast(0)
        return values[Math.floorMod(at + by, values.size)]
    }

    private fun choice(label: String, key: String, default: Int, values: List<Int>, names: List<String>) = SettingRow(
        label,
        value = { names.getOrElse(values.indexOf(engine().get(key, default))) { engine().get(key, default).toString() } },
        step = { by -> engine().let { it.set(key, next(values, it.get(key, default), by)) } },
    )

    private fun toggle(label: String, key: String, default: Int) =
        choice(label, key, default, listOf(0, 1), listOf("MATI", "NYALA"))

    private fun effect(label: String, bit: Int) = SettingRow(
        label,
        value = { if (engine().get(EngineSettings.FX_OFF, 0) and bit == 0) "NYALA" else "MATI" },
        step = { engine().let { it.set(EngineSettings.FX_OFF, it.get(EngineSettings.FX_OFF, 0) xor bit) } },
    )

    // One "FPS" choice instead of two settings: 0 = the game's own frames, else extra frames up to that number.
    private fun fpsRow() = SettingRow(
        "FPS",
        value = {
            val e = engine()
            val max = e.get(EngineSettings.FPS_MODE, 60)
            if (e.get(EngineSettings.EXTRA_FRAMES, 0) == 0) "ASLI" else if (max == 0) "MAX" else max.toString()
        },
        step = { by ->
            val e = engine()
            val now = if (e.get(EngineSettings.EXTRA_FRAMES, 0) == 0) 0 else e.get(EngineSettings.FPS_MODE, 60)
            val pick = next(listOf(0, 30, 60, 90, 120, 240), now, by)
            e.set(EngineSettings.EXTRA_FRAMES, if (pick == 0) 0 else 1)
            e.set(EngineSettings.FPS_MODE, if (pick == 0) 60 else pick)
        },
    )

    // For missing textures: the slower, more exact drawing paths.
    private fun safeRow() = SettingRow(
        "PERBAIKI GAMBAR HILANG (LEBIH BERAT)",
        value = { if (engine().get(EngineSettings.ACCURATE, 0) != 0) "NYALA" else "MATI" },
        step = {
            val e = engine()
            val on = e.get(EngineSettings.ACCURATE, 0) == 0
            e.set(EngineSettings.ACCURATE, if (on) 1 else 0)
            e.set(EngineSettings.VU_NATIVE, if (on) 0 else 1)
        },
    )

    private fun touchRow(label: String, value: (TouchConfig) -> String, change: (TouchConfig, Int) -> TouchConfig) =
        SettingRow(label, { value(touch.load()) }, { by -> touch.save(change(touch.load(), by)) })

    fun rows(tab: SettingsTab): List<SettingRow> = when (tab) {
        SettingsTab.DISPLAY -> listOf(
            choice("TEKS GAME", EngineSettings.TEXT_ID, 0, listOf(0, 1), listOf("INGGRIS", "INDONESIA")),
            choice("RASIO LAYAR", EngineSettings.ASPECT, 2333, listOf(1333, 1778, 2333, 0), listOf("4:3", "16:9", "21:9", "PENUH")),
            toggle("LEWATI INTRO", EngineSettings.SKIP_INTRO, 1),
            choice("TAMPILKAN FPS", EngineSettings.METER, 0, listOf(0, 1, 3), listOf("MATI", "NYALA", "DETAIL")),
        )
        SettingsTab.GRAPHICS -> listOf(
            choice("RESOLUSI", EngineSettings.RES_PCT, 100, listOf(50, 75, 100, 150), listOf("RENDAH", "SEDANG", "TINGGI", "ULTRA")),
            fpsRow(),
            effect("BAYANGAN", 1),
            effect("EFEK CAHAYA", 8),
            toggle("VSYNC", EngineSettings.VSYNC, 1),
            safeRow(),
        )
        SettingsTab.DRIVER -> driverRows()
        SettingsTab.CONTROLS -> listOf(
            touchRow("KONTROL SENTUH", { if (it.mode == TouchMode.OFF) "MATI" else "NYALA" }) { c, _ ->
                c.copy(mode = if (c.mode == TouchMode.OFF) TouchMode.AUTO else TouchMode.OFF)
            },
            touchRow("OPASITAS TOMBOL", { "${it.opacity}%" }) { c, by -> c.copy(opacity = (c.opacity + by * 5).coerceIn(0, 100)) },
            touchRow("UKURAN TOMBOL", { "${Math.round(it.scale * 100f)}%" }) { c, by ->
                c.copy(scale = (Math.round(c.scale * 100f) + by * 5).coerceIn(60, 150) / 100f)
            },
            touchRow("GETAR TOMBOL", { if (it.haptics) "NYALA" else "MATI" }) { c, _ -> c.copy(haptics = !c.haptics) },
        )
        SettingsTab.ADVANCED -> emptyList()
    }

    private fun driverRows(): List<SettingRow> {
        val system = SettingRow(
            "DRIVER HP (BAWAAN)",
            { if (drivers.selected() == null) "DIPAKAI" else "PILIH" },
            { drivers.select(null) },
        )
        val imported = drivers.list().map { d ->
            SettingRow(d.name, { if (drivers.selected()?.id == d.id) "DIPAKAI" else "PILIH" }, { drivers.select(d.id) })
        }
        val add = SettingRow("IMPORT DRIVER (.ZIP / .ADPKG)", { "PILIH FILE" }) {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            runCatching { activity.startActivityForResult(pick, REQUEST_DRIVER) }
                .onFailure { notice("Pemilih file tidak tersedia") }
        }
        return listOf(system) + imported + add
    }

    fun importDriver(uri: Uri) {
        runCatching { drivers.import(uri) }
            .onSuccess { d ->
                if (d == null) {
                    notice("Tidak ada library driver (.so) di file itu")
                } else {
                    drivers.select(d.id)
                    notice("Driver '${d.name}' dipilih")
                }
            }
            .onFailure { notice("Gagal import: ${it.message}") }
    }

    companion object {
        const val REQUEST_DRIVER = 2001
    }
}
