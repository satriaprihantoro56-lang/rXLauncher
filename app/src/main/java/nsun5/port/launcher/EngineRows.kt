package nsun5.port.launcher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import nsun5.port.data.EngineSettings
import nsun5.port.data.GamePaths
import nsun5.port.data.GpuDrivers
import nsun5.port.data.SettingDefs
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
        e.set(EngineSettings.FPS60, 0)
    }

    private fun <T> next(values: List<T>, current: T, by: Int): T {
        val at = values.indexOf(current).coerceAtLeast(0)
        return values[Math.floorMod(at + by, values.size)]
    }

    private fun choice(def: SettingDefs.Choice) = SettingRow(
        def.label.uppercase(),
        value = { def.names.getOrElse(def.values.indexOf(engine().get(def.key, def.default))) { engine().get(def.key, def.default).toString() }.uppercase() },
        step = { by -> engine().let { it.set(def.key, next(def.values, it.get(def.key, def.default), by)) } },
    )

    private fun toggle(label: String, key: String, default: Int) =
        choice(SettingDefs.Choice(label, key, default, listOf(0, 1), listOf("Mati", "Nyala")))

    private fun shadowRow() = SettingRow(
        "BAYANGAN",
        value = { if (engine().get(EngineSettings.FX_OFF, 0) and 1 == 0) "NYALA" else "MATI" },
        step = { engine().let { it.set(EngineSettings.FX_OFF, (it.get(EngineSettings.FX_OFF, 0) and 1) xor 1) } },
    )

    // The accurate path is slower; it is for scenes where something is missing.
    private fun accuracyRow() = SettingRow(
        "AKURASI GRAFIS",
        value = { if (engine().get(EngineSettings.ACCURATE, 0) != 0) "AKURAT" else "CEPAT" },
        step = {
            val e = engine()
            val on = e.get(EngineSettings.ACCURATE, 0) == 0
            e.set(EngineSettings.ACCURATE, if (on) 1 else 0)
            e.set(EngineSettings.VU_NATIVE, if (on) 0 else 1)
        },
    )

    /** "Kembalikan ke bawaan": the game's settings and the touch buttons. */
    fun reset() {
        val e = engine()
        SettingDefs.DEFAULTS.forEach { (k, v) -> e.set(k, v) }
        touch.save(TouchConfig())
    }

    private fun touchRow(label: String, value: (TouchConfig) -> String, change: (TouchConfig, Int) -> TouchConfig) =
        SettingRow(label, { value(touch.load()) }, { by -> touch.save(change(touch.load(), by)) })

    fun rows(tab: SettingsTab): List<SettingRow> = when (tab) {
        SettingsTab.DISPLAY -> SettingDefs.DISPLAY.map(::choice)
        SettingsTab.GRAPHICS -> SettingDefs.GRAPHICS.map(::choice) + listOf(
            toggle("VSYNC", EngineSettings.VSYNC, 1),
            shadowRow(),
            accuracyRow(),
        )
        SettingsTab.DRIVER -> driverRows()
        SettingsTab.CONTROLS -> listOf(
            touchRow("KONTROL SENTUH", { if (it.mode == TouchMode.OFF) "MATI" else "NYALA" }) { c, _ ->
                c.copy(mode = if (c.mode == TouchMode.OFF) TouchMode.AUTO else TouchMode.OFF)
            },
            touchRow("OPASITAS TOMBOL", { "${it.opacity}%" }) { c, by -> c.copy(opacity = (c.opacity + by * 5).coerceIn(0, 100)) },
            touchRow("UKURAN TOMBOL", { "${Math.round(it.scale / TouchConfig.DEFAULT_SCALE * 100f)}%" }) { c, by ->
                c.copy(scale = (Math.round(c.scale / TouchConfig.DEFAULT_SCALE * 100f) + by * 5).coerceIn(60, 150) / 100f * TouchConfig.DEFAULT_SCALE)
            },
            touchRow("GETAR TOMBOL", { if (it.haptics) "NYALA" else "MATI" }) { c, _ -> c.copy(haptics = !c.haptics) },
        )
        SettingsTab.ADVANCED -> listOf(
            choice(SettingDefs.SKIP_INTRO),
        )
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
        val add = SettingRow("IMPORT DRIVER (.ZIP / .ADPKG)", { "PILIH FILE" }, {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            runCatching { activity.startActivityForResult(pick, REQUEST_DRIVER) }
                .onFailure { notice("Pemilih file tidak tersedia") }
        }, action = true)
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
