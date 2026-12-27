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

    private fun touchRow(label: String, value: (TouchConfig) -> String, change: (TouchConfig, Int) -> TouchConfig) =
        SettingRow(label, { value(touch.load()) }, { by -> touch.save(change(touch.load(), by)) })

    fun rows(tab: SettingsTab): List<SettingRow> = when (tab) {
        SettingsTab.DISPLAY -> listOf(
            toggle("TEKS GAME INDONESIA", EngineSettings.TEXT_ID, 0),
            choice("RASIO LAYAR", EngineSettings.ASPECT, 2333, listOf(1333, 1778, 2333, 0), listOf("4:3", "16:9", "21:9", "PENUH")),
            choice(
                "RESOLUSI INTERNAL", EngineSettings.RES_PCT, 100,
                listOf(25, 40, 50, 60, 75, 85, 100, 125, 150, 200),
                listOf("25%", "40%", "50%", "60%", "75%", "85%", "100%", "125%", "150%", "200%"),
            ),
            choice("LIMIT FPS", EngineSettings.FPS_MODE, 60, listOf(30, 60, 90, 120, 240, 0), listOf("30", "60", "90", "120", "240", "MAX")),
            toggle("FRAME TAMBAHAN", EngineSettings.EXTRA_FRAMES, 0),
            toggle("VSYNC", EngineSettings.VSYNC, 1),
            choice("PENAMPIL FPS", EngineSettings.METER, 0, listOf(0, 1, 3), listOf("MATI", "FPS", "LENGKAP")),
        )
        SettingsTab.GRAPHICS -> listOf(
            effect("BAYANGAN", 1),
            effect("GLOW", 8),
            toggle("TEKSTUR AKURAT", EngineSettings.ACCURATE, 0),
            toggle("VU1 NATIVE", EngineSettings.VU_NATIVE, 1),
            toggle("RENDERER DI CORE BESAR", EngineSettings.PIN_RENDER, 1),
            toggle("LEWATI INTRO", EngineSettings.SKIP_INTRO, 1),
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
            "DRIVER BAWAAN HP",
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
