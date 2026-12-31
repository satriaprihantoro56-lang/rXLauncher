package nsun5.port.touch

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

enum class PadSkin { PLAYSTATION, XBOX, NINTENDO }

enum class PadStyle { INK, GLASS }

enum class TouchLayout { MOBILE, CLASSIC }

enum class TouchMode { OFF, AUTO, ALWAYS }

enum class PadScene { FIGHT, CAMPAIGN, MENU }

object Ps2 {
    const val SELECT = 0x0001
    const val L3 = 0x0002
    const val R3 = 0x0004
    const val START = 0x0008
    const val UP = 0x0010
    const val RIGHT = 0x0020
    const val DOWN = 0x0040
    const val LEFT = 0x0080
    const val L2 = 0x0100
    const val R2 = 0x0200
    const val L1 = 0x0400
    const val R1 = 0x0800
    const val TRIANGLE = 0x1000
    const val CIRCLE = 0x2000
    const val CROSS = 0x4000
    const val SQUARE = 0x8000

    
    val MACRO_BUTTONS = listOf(CROSS, CIRCLE, SQUARE, TRIANGLE, L1, R1, L2, R2, UP, DOWN, LEFT, RIGHT, L3, R3, START, SELECT)

    
    const val DIRECTIONS = UP or RIGHT or DOWN or LEFT

    
    fun label(skin: PadSkin, bit: Int): String = when (bit) {
        UP -> "↑"; DOWN -> "↓"; LEFT -> "←"; RIGHT -> "→"
        else -> when (skin) {
            PadSkin.PLAYSTATION -> when (bit) {
                CROSS -> "✕"; CIRCLE -> "○"; SQUARE -> "□"; TRIANGLE -> "△"
                L1 -> "L1"; L2 -> "L2"; R1 -> "R1"; R2 -> "R2"; L3 -> "L3"; R3 -> "R3"
                START -> "START"; SELECT -> "SELECT"; else -> "?"
            }
            PadSkin.XBOX -> when (bit) {
                CROSS -> "A"; CIRCLE -> "B"; SQUARE -> "X"; TRIANGLE -> "Y"
                L1 -> "LB"; L2 -> "LT"; R1 -> "RB"; R2 -> "RT"; L3 -> "LS"; R3 -> "RS"
                START -> "MENU"; SELECT -> "VIEW"; else -> "?"
            }
            PadSkin.NINTENDO -> when (bit) {
                CROSS -> "B"; CIRCLE -> "A"; SQUARE -> "Y"; TRIANGLE -> "X"
                L1 -> "L"; L2 -> "ZL"; R1 -> "R"; R2 -> "ZR"; L3 -> "LS"; R3 -> "RS"
                START -> "+"; SELECT -> "−"; else -> "?"
            }
        }
    }
}

enum class CtlKind { DPAD, CROSS, STICK, BUTTON, SHOULDER, PILL, SYSTEM, MACRO }

data class MacroStep(val buttons: Int, val ms: Int)

enum class Ctl(val kind: CtlKind, val bit: Int, val size: Float, val steps: List<MacroStep> = emptyList(), val holdLast: Boolean = false) {
    DPAD(CtlKind.DPAD, 0, 140f),
    STICK(CtlKind.STICK, 0, 150f),
    // PS2 style digital d-pad, separate from the round stick (DPAD)
    CROSS_PAD(CtlKind.CROSS, 0, 96f),
    ATTACK(CtlKind.BUTTON, Ps2.CIRCLE, 88f),
    JUMP(CtlKind.BUTTON, Ps2.CROSS, 66f),
    CHAKRA(CtlKind.BUTTON, Ps2.TRIANGLE, 64f),
    ITEM(CtlKind.BUTTON, Ps2.SQUARE, 62f),
    JUTSU(CtlKind.MACRO, 0, 60f, listOf(MacroStep(Ps2.TRIANGLE, 70), MacroStep(0, 50), MacroStep(Ps2.CIRCLE, 90))),
    OUGI(CtlKind.MACRO, 0, 60f, listOf(
        MacroStep(Ps2.TRIANGLE, 70), MacroStep(0, 50), MacroStep(Ps2.TRIANGLE, 70), MacroStep(0, 50), MacroStep(Ps2.CIRCLE, 90),
    )),
    SPECIAL_UP(CtlKind.MACRO, 0, 56f, listOf(
        MacroStep(Ps2.UP, 60), MacroStep(0, 45), MacroStep(Ps2.UP, 45), MacroStep(Ps2.UP or Ps2.CIRCLE, 90),
    ), holdLast = true),
    SPECIAL_DOWN(CtlKind.MACRO, 0, 56f, listOf(
        MacroStep(Ps2.DOWN, 60), MacroStep(0, 45), MacroStep(Ps2.DOWN, 45), MacroStep(Ps2.DOWN or Ps2.CIRCLE, 90),
    ), holdLast = true),
    GUARD(CtlKind.BUTTON, Ps2.R2, 60f),
    AWAKEN(CtlKind.BUTTON, Ps2.R3, 52f),
    ITEM_PREV(CtlKind.SHOULDER, Ps2.L1, 72f),
    ITEM_NEXT(CtlKind.SHOULDER, Ps2.R1, 72f),
    START(CtlKind.PILL, Ps2.START, 52f),
    SELECT(CtlKind.PILL, Ps2.SELECT, 56f),
    MENU(CtlKind.SYSTEM, 0, 52f),
    OPTIONS(CtlKind.SYSTEM, 0, 40f),
    SCENE(CtlKind.SYSTEM, 0, 44f),
}

data class Placement(val x: Float, val y: Float, val scale: Float = 1f, val visible: Boolean = true, val opacity: Int = 100)

object PadDefaults {
    private val top = listOf(
        Ctl.MENU to Placement(0.455f, 0.114f),
        Ctl.START to Placement(0.545f, 0.114f),
    )

    val FIGHT: Map<Ctl, Placement> = linkedMapOf(
        Ctl.DPAD to Placement(0.121f, 0.709f, 0.80f),
        Ctl.CROSS_PAD to Placement(0.175f, 0.40f, 0.80f),
        Ctl.ATTACK to Placement(0.882f, 0.771f),
        Ctl.JUMP to Placement(0.948f, 0.576f, 0.78f),
        Ctl.CHAKRA to Placement(0.870f, 0.540f, 0.78f),
        Ctl.ITEM to Placement(0.777f, 0.804f, 0.80f),
        Ctl.JUTSU to Placement(0.799f, 0.629f, 0.82f),
        Ctl.GUARD to Placement(0.948f, 0.406f, 0.82f),
        Ctl.ITEM_PREV to Placement(0.075f, 0.243f),
        Ctl.ITEM_NEXT to Placement(0.925f, 0.243f),
        Ctl.OUGI to Placement(0.62f, 0.30f, visible = false),
        Ctl.SPECIAL_UP to Placement(0.52f, 0.30f, visible = false),
        Ctl.SPECIAL_DOWN to Placement(0.42f, 0.30f, visible = false),
        Ctl.AWAKEN to Placement(0.32f, 0.30f, visible = false),
    ) + top

    val CAMPAIGN: Map<Ctl, Placement> = linkedMapOf(
        Ctl.STICK to Placement(0.15f, 0.70f),
        Ctl.CROSS_PAD to Placement(0.175f, 0.33f, 0.80f),
        Ctl.ATTACK to Placement(0.84f, 0.74f),
        Ctl.JUMP to Placement(0.955f, 0.60f),
        Ctl.CHAKRA to Placement(0.86f, 0.49f),
        Ctl.ITEM to Placement(0.725f, 0.82f),
        Ctl.ITEM_PREV to Placement(0.07f, 0.20f),
        Ctl.ITEM_NEXT to Placement(0.93f, 0.17f),
    ) + top

    val MENU: Map<Ctl, Placement> = linkedMapOf(
        Ctl.DPAD to Placement(0.14f, 0.62f),
        Ctl.CHAKRA to Placement(0.855f, 0.43f, 0.95f),
        Ctl.ATTACK to Placement(0.935f, 0.62f, 0.72f),
        Ctl.JUMP to Placement(0.855f, 0.81f, 0.95f),
        Ctl.ITEM to Placement(0.775f, 0.62f, 1f),
        Ctl.ITEM_PREV to Placement(0.07f, 0.20f),
        Ctl.ITEM_NEXT to Placement(0.93f, 0.20f),
    ) + top

    fun of(scene: PadScene): Map<Ctl, Placement> = when (scene) {
        PadScene.FIGHT -> FIGHT
        PadScene.CAMPAIGN -> CAMPAIGN
        PadScene.MENU -> MENU
    }

    
    fun macroPlace(i: Int) = Placement(0.54f - 0.075f * (i % 3), 0.40f - 0.14f * (i / 3))
}

data class Macro(
    val id: String,
    val name: String,
    val steps: List<MacroStep>,
    val repeat: Boolean = false,
    val place: Placement? = null,
)

data class TouchConfig(
    val mode: TouchMode = TouchMode.AUTO,
    val skin: PadSkin = PadSkin.PLAYSTATION,
    val style: PadStyle = PadStyle.INK,
    val opacity: Int = 50,
    val scale: Float = DEFAULT_SCALE,
    val haptics: Boolean = true,
    val sticksFloat: Boolean = true,
    val places: Map<String, Placement> = emptyMap(),
    val layout: TouchLayout = TouchLayout.MOBILE,
    val autoMode: Boolean = true,
    val classicPlaces: Map<String, Placement> = emptyMap(),
    val macros: List<Macro> = emptyList(),
    val menuTouch: Boolean = false,
    val showNames: Boolean = false,
    val pro: ProTouch = ProTouch(),
) {
    fun placeOf(scene: PadScene, c: Ctl): Placement? = places["${scene.name}.${c.name}"] ?: PadDefaults.of(scene)[c]

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 5)
        put("mode", mode.name)
        put("skin", skin.name)
        put("style", style.name)
        put("opacity2", opacity)
        put("scale", scale.toDouble())
        put("haptics", haptics)
        put("sticksFloat", sticksFloat)
        put("places", JSONObject().apply { places.forEach { (k, p) -> put(k, p.json()) } })
        put("layout", layout.name)
        put("autoMode", autoMode)
        put("menuTouch2", menuTouch)
        put("showNames", showNames)
        put("pro", pro.json())
        put("classicPlaces", JSONObject().apply { classicPlaces.forEach { (n, p) -> put(n, p.json()) } })
        put("macros", JSONArray().apply {
            macros.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("repeat", m.repeat)
                    m.place?.let { put("place", it.json()) }
                    put("steps", JSONArray().apply { m.steps.forEach { put(JSONArray().put(it.buttons).put(it.ms)) } })
                })
            }
        })
    }

    companion object {
        
        const val DEFAULT_SCALE = 1.3f
        fun fromJson(o: JSONObject): TouchConfig {
            val places = mutableMapOf<String, Placement>()
            if (o.optInt("version", 1) >= 3) {
                o.optJSONObject("places")?.let { p -> p.keys().forEach { k -> p.optJSONObject(k)?.let { places[k] = placement(it) } } }
            }
            val classic = mutableMapOf<String, Placement>()
            o.optJSONObject("classicPlaces")?.let { p ->
                p.keys().forEach { k -> p.optJSONObject(k)?.let { classic[k] = placement(it) } }
            }
            val macros = mutableListOf<Macro>()
            o.optJSONArray("macros")?.let { a ->
                for (i in 0 until a.length()) {
                    val m = a.optJSONObject(i) ?: continue
                    val steps = mutableListOf<MacroStep>()
                    m.optJSONArray("steps")?.let { s ->
                        for (j in 0 until s.length()) {
                            val st = s.optJSONArray(j) ?: continue
                            steps += MacroStep(st.optInt(0), st.optInt(1, 100).coerceIn(16, 5000))
                        }
                    }
                    macros += Macro(
                        id = m.optString("id").ifEmpty { "m$i" },
                        name = m.optString("name").ifEmpty { "M${i + 1}" },
                        steps = steps,
                        repeat = m.optBoolean("repeat"),
                        place = m.optJSONObject("place")?.let { placement(it) },
                    )
                }
            }
            return TouchConfig(
                mode = runCatching { TouchMode.valueOf(o.optString("mode")) }.getOrDefault(TouchMode.AUTO),
                skin = runCatching { PadSkin.valueOf(o.optString("skin")) }.getOrDefault(PadSkin.PLAYSTATION),
                style = runCatching { PadStyle.valueOf(o.optString("style")) }.getOrDefault(PadStyle.INK),
                opacity = o.optInt("opacity2", 50).coerceIn(10, 100),
                scale = o.optDouble("scale", DEFAULT_SCALE.toDouble()).toFloat().coerceIn(minOf(0.5f, DEFAULT_SCALE), DEFAULT_SCALE),
                haptics = o.optBoolean("haptics", true),
                sticksFloat = o.optBoolean("sticksFloat", true),
                places = places,
                layout = runCatching { TouchLayout.valueOf(o.optString("layout")) }.getOrDefault(TouchLayout.MOBILE),
                autoMode = o.optBoolean("autoMode", true),
                classicPlaces = classic,
                macros = macros,
                menuTouch = false, // touching the game picture does nothing; only the buttons work
                showNames = o.optBoolean("showNames", false),
                pro = o.optJSONObject("pro")?.let { ProTouch.fromJson(it) } ?: ProTouch(),
            )
        }

        private fun Placement.json() = JSONObject().put("x", x.toDouble()).put("y", y.toDouble()).put("s", scale.toDouble()).put("v", visible).put("o", opacity)

        private fun placement(o: JSONObject) = Placement(
            o.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
            o.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
            o.optDouble("s", 1.0).toFloat().coerceIn(0.4f, 1f),
            o.optBoolean("v", true),
            o.optInt("o", 100).coerceIn(10, 100),
        )
    }
}

data class ProTouch(
    val on: Boolean = false,
    val slideAll: Boolean = true,
    val padSize: Int = 125,
    val dead: Int = 18,
    val hit: Int = 120,
) {
    fun json(): JSONObject = JSONObject()
        .put("on", on).put("slideAll", slideAll)
        .put("dpadSize", padSize).put("dead", dead).put("hit", hit)

    companion object {
        
        const val PRO_DPAD_HIT = 1.5f

        fun fromJson(o: JSONObject) = ProTouch(
            on = o.optBoolean("on", false),
            slideAll = o.optBoolean("slideAll", true),
            padSize = o.optInt("dpadSize", 125).coerceIn(80, 160),
            dead = o.optInt("dead", 18).coerceIn(0, 50),
            hit = o.optInt("hit", 120).coerceIn(100, 160),
        )
    }
}

class TouchStore(root: File) {
    val file = File(root, "touch_controls.json")

    fun load(): TouchConfig = runCatching {
        if (file.exists()) TouchConfig.fromJson(JSONObject(file.readText())) else TouchConfig()
    }.getOrDefault(TouchConfig())

    fun save(c: TouchConfig) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(c.toJson().toString(2))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }
}
