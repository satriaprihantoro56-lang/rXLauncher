package nsun5.port.engine

import android.util.Log

object TouchBridge {
    
    @JvmStatic external fun nativeSetPad(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int)

    
    @JvmStatic external fun nativeMenuOpen(): Boolean

    
    @JvmStatic external fun nativeScene(): Int

    
    @JvmStatic external fun nativePerfLine(): String

    
    @JvmStatic external fun nativeDivider(): Int

    
    @JvmStatic external fun nativePresentRate(): Int

    
    @JvmStatic external fun nativeSetPaused(paused: Boolean)

    
    @JvmStatic external fun nativeSetAssist(specialOne: Int, specialButton: Int, mashPercent: Int)

    
    @JvmStatic external fun nativeSetVideo(scale4: Int, filter: Int, aspectMilli: Int, fpsMode: Int)
    @JvmStatic external fun nativeSetResPct(pct: Int)
    @JvmStatic external fun nativeSetZeroFg(multiplier: Int)
    @JvmStatic external fun nativeSetVsync(enabled: Boolean)
    @JvmStatic external fun nativeSetFxOff(mask: Int)
    @JvmStatic external fun nativeSetFrameGen(multiplier: Int)
    @JvmStatic external fun nativeSetAccurate(on: Boolean)
    @JvmStatic external fun nativeSetTextId(on: Boolean)

    
    @JvmStatic external fun nativeSetMenuOnline(on: Boolean)

    
    @JvmStatic external fun nativeOnlineMenu(): Int

    
    @JvmStatic external fun nativeMenuTap(nx: Float, ny: Float): Int

    
    @JvmStatic external fun nativeP1CharId(): Int

    
    @JvmStatic external fun nativeMatchResult(): String

    fun menuTap(nx: Float, ny: Float): Int = runCatching { nativeMenuTap(nx, ny) }.getOrDefault(0)

    fun p1CharId(): Int = runCatching { nativeP1CharId() }.getOrDefault(0)

    fun matchResult(): Map<String, Int> = runCatching {
        nativeMatchResult().split(';').mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i) to (it.substring(i + 1).toIntOrNull() ?: 0) else null
        }.toMap()
    }.getOrDefault(emptyMap())

    fun perfLine(): String = runCatching { nativePerfLine() }.getOrDefault("")

    fun divider(): Int = runCatching { nativeDivider() }.getOrDefault(2)

    fun presentRate(): Int = runCatching { nativePresentRate() }.getOrDefault(0)

    @JvmStatic external fun nativeSetPadHeld(held: Boolean)

    
    fun setPadHeld(held: Boolean) {
        runCatching { nativeSetPadHeld(held) }
    }

    fun setPaused(paused: Boolean) {
        runCatching { nativeSetPaused(paused) }
    }

    fun setAssist(specialOne: Int, specialButton: Int, mashPercent: Int) {
        runCatching { nativeSetAssist(specialOne, specialButton, mashPercent) }
    }

    fun setVideo(scale4: Int, filter: Int, aspectMilli: Int, fpsMode: Int) {
        runCatching { nativeSetVideo(scale4, filter, aspectMilli, fpsMode) }
    }

    fun setResPct(pct: Int) {
        runCatching { nativeSetResPct(pct) }
    }

    fun setZeroFg(multiplier: Int) {
        runCatching { nativeSetZeroFg(multiplier) }
    }

    fun setVsync(enabled: Boolean) {
        runCatching { nativeSetVsync(enabled) }
    }

    fun setFrameGen(multiplier: Int) {
        runCatching { nativeSetFrameGen(multiplier) }
    }

    fun setAccurate(on: Boolean) {
        runCatching { nativeSetAccurate(on) }
    }

    @JvmStatic external fun nativeSetAppIndo(on: Boolean)

    fun setAppIndo(on: Boolean) {
        runCatching { nativeSetAppIndo(on) }
    }

    fun setTextId(on: Boolean) {
        runCatching { nativeSetTextId(on) }
    }

    fun setFxOff(mask: Int) {
        runCatching { nativeSetFxOff(mask) }
    }

    private var nativeMissing = false
    private var logged = false

    fun scene(): Int = if (nativeMissing) 0 else try {
        nativeScene().coerceIn(0, 4)
    } catch (t: Throwable) {
        if (t is UnsatisfiedLinkError) nativeMissing = true
        if (!logged) {
            logged = true
            Log.w("nsun5", "touch: the engine does not say the scene", t)
        }
        0
    }

    private val touch = intArrayOf(0, 128, 128, 128, 128)
    private val physical = intArrayOf(0, 128, 128, 128, 128)

    
    fun setPad(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) = synchronized(this) {
        touch[0] = buttons; touch[1] = lx; touch[2] = ly; touch[3] = rx; touch[4] = ry
        push()
    }

    
    fun setPhysical(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) = synchronized(this) {
        physical[0] = buttons; physical[1] = lx; physical[2] = ly; physical[3] = rx; physical[4] = ry
        push()
    }

    
    fun releaseAll() = synchronized(this) {
        touch.fill(128); touch[0] = 0
        physical.fill(128); physical[0] = 0
        push()
    }

    private fun push() {
        val touchAtRest = touch[1] == 128 && touch[2] == 128 && touch[3] == 128 && touch[4] == 128
        val sticks = if (touchAtRest) physical else touch
        runCatching { nativeSetPad(touch[0] or physical[0], sticks[1], sticks[2], sticks[3], sticks[4]) }
    }

    fun menuOpen(): Boolean = runCatching { nativeMenuOpen() }.getOrDefault(false)
}
