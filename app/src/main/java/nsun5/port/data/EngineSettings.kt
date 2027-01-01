package nsun5.port.data

import java.io.File

class EngineSettings(private val file: File) {
    private val values = linkedMapOf<String, Int>()

    init {
        load()
    }

    @Synchronized
    fun load() {
        values.clear()
        if (!file.exists()) return
        file.forEachLine { line ->
            val eq = line.indexOf('=')
            if (eq <= 0) return@forEachLine
            val name = line.substring(0, eq).trim()
            val v = line.substring(eq + 1).trim().toIntOrNull() ?: return@forEachLine
            if (name.isNotEmpty() && name.length < 24) values[name] = v
        }
    }

    @Synchronized
    fun get(name: String, default: Int): Int = values[name] ?: default

    @Synchronized
    fun snapshot(): Map<String, Int> = LinkedHashMap(values)

    @Synchronized
    fun set(name: String, value: Int) {
        require(name.length < 24) { "setting name too long: $name" }
        if (values[name] == value) return
        values[name] = value
        write()
    }

    private fun write() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(values.entries.joinToString(separator = "\n", postfix = "\n") { "${it.key}=${it.value}" })
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    companion object Keys {
        const val SCALE = "scale"
        const val SCALE4 = "scale4"
        const val RES_PCT = "res_pct"
        const val VSYNC = "vsync"
        const val SKIP_INTRO = "skip_intro"
        const val FX_OFF = "fx_off"
        const val FRAMEGEN = "framegen"
        const val ACCURATE = "gfx_accurate"
        const val GS_REF = "gs_ref"
        const val ASPECT = "aspect_milli"
        const val GLOW = "glow"
        const val MUSIC = "music"
        const val EFFECTS = "effects"
        const val METER = "meter"
        const val TEXTURE_PACK = "texture_pack"
        const val FILTER = "filter"
        const val SPECIAL_ONE = "special_one"
        const val SPECIAL_BUTTON = "special_button"
        const val MASH_PERCENT = "mash_percent"
        const val FPS_MODE = "fps_mode"
        const val EXTRA_FRAMES = "extra_frames"
        const val VU_NATIVE = "vu_native"
        const val PIN_RENDER = "pin_render"
        const val TEXT_ID = "text_id"

        const val UNLOCK_ALL = "dr_unlock_all"
        const val FPS60 = "dr_fps60"
        const val INTERP = "interp"
        const val PRESENT = "present"
        const val GPU_API = "gpu_api"
        const val RENDERER = "dr_renderer"
        const val CLASH_SQUARE = "clash_square"
        const val LANG = "dr_lang"
        const val FRAG_DEPTH = "frag_depth"
        const val ASTC = "astc"
        const val FRAME_SKIP = "frame_skip"
        const val GPU_TIER = "dr_gpu_tier"
        const val TOUCH = "dr_touch"
        const val TOUCH_OPACITY = "dr_touch_alpha"

        const val GLOW_DEFAULT = 60
        const val SCALE_DEFAULT = 1
        
        val SCALE_STEPS = listOf(2, 3, 4, 5, 6, 7, 8, 10, 12, 16, 20, 24, 32)

        
        fun wholeScale(scale4: Int): Int = maxOf(1, (scale4 + 2) / 4)
        const val ASPECT_DEFAULT = 0
    }
}
