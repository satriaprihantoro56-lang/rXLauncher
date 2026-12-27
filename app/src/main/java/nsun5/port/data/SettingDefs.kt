package nsun5.port.data

/**
 * Single source of truth for game settings shared by:
 * - Launcher (launcher/EngineRows.kt)
 * - In-game menu (engine/GameMenuHost.kt)
 *
 * Adding, renaming, or reordering a setting here updates both UIs automatically.
 */
object SettingDefs {
    data class Choice(
        val label: String,
        val key: String,
        val default: Int,
        val values: List<Int>,
        val names: List<String>,
        val note: String? = null,
    )

    val DISPLAY = listOf(
        Choice("Rasio Layar", EngineSettings.ASPECT, 2333, listOf(1333, 1778, 2333, 0), listOf("4:3", "16:9", "21:9", "Penuh")),
        Choice("Tampilkan FPS", EngineSettings.METER, 0, listOf(0, 1, 3), listOf("Mati", "Nyala", "Detail")),
        Choice("Bahasa Game", EngineSettings.TEXT_ID, 1, listOf(0, 1), listOf("Inggris", "Indonesia")),
    )

    val GRAPHICS = listOf(
        Choice("Resolusi Render", EngineSettings.RES_PCT, 100, listOf(50, 75, 100, 125, 150), listOf("50%", "75%", "100%", "125%", "150%")),
        Choice("Batas FPS", EngineSettings.FPS_MODE, 60, listOf(30, 60, 90, 120, 144), listOf("30", "60", "90", "120", "144")),
        Choice("Logika FPS Native", EngineSettings.FPS60, 0, listOf(0, 1, 2), listOf("25 Asli", "50 Native", "60 Native")),
        Choice("Frame Generation", EngineSettings.FRAMEGEN, 2, listOf(1, 2, 3, 4), listOf("Mati", "2x", "3x", "4x")),
        Choice("Filter Tekstur", EngineSettings.FILTER, 0, listOf(0, 1), listOf("Asli", "Tajam")),
    )

    val SKIP_INTRO = Choice("Lewati Intro", EngineSettings.SKIP_INTRO, 1, listOf(0, 1), listOf("Mati", "Nyala"))

    // Reset values used by "Kembalikan ke bawaan".
    val DEFAULTS: Map<String, Int> = mapOf(
        EngineSettings.ASPECT to 2333,
        EngineSettings.METER to 0,
        EngineSettings.FPS_MODE to 60,
        EngineSettings.FPS60 to 0,
        EngineSettings.FRAMEGEN to 2,
        EngineSettings.VSYNC to 1,
        EngineSettings.RES_PCT to 100,
        EngineSettings.FILTER to 0,
        EngineSettings.FX_OFF to 0,
        EngineSettings.ACCURATE to 0,
        EngineSettings.VU_NATIVE to 1,
        EngineSettings.TEXT_ID to 1,
        EngineSettings.SKIP_INTRO to 1,
    )
}
