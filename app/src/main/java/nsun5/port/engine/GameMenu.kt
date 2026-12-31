package nsun5.port.engine

import nsun5.port.touch.Macro
import nsun5.port.touch.PadMap
import nsun5.port.touch.PadScene
import nsun5.port.touch.TouchConfig

class GameMenuState(
    var engine: Map<String, Int>,
    var touch: TouchConfig,
    var padMap: PadMap,
    val online: Boolean = false,
    val maxRefresh: Float = 60f,
    val rendererInUse: String = "Vulkan",
    var look: MenuLook = MenuLook(),
    var open: Boolean = false,
    var tab: Int = 0,
    var capture: Int? = null,
    var overlay: MenuOverlay? = null,
    var confirmQuit: Boolean = false,
    var controllers: List<String> = emptyList(),
    var helpScene: PadScene = PadScene.FIGHT,
    var padNav: Boolean = false,
    var focusTick: Int = 0,
    val pendingRestart: LinkedHashSet<String> = LinkedHashSet(),
    var restartBannerDismissed: Boolean = false,
) {
    fun get(key: String, default: Int): Int = engine[key] ?: default

    fun markRestart(reason: String) {
        pendingRestart.add(reason)
        restartBannerDismissed = false
    }

    fun hasPendingRestart(): Boolean = pendingRestart.isNotEmpty()

    fun back(): Boolean = when {
        capture != null -> {
            capture = null
            true
        }
        overlay != null -> {
            overlay = null
            true
        }
        confirmQuit -> {
            confirmQuit = false
            true
        }
        else -> false
    }

    fun nextTab(step: Int) {
        tab = ((tab + step) % TAB_COUNT + TAB_COUNT) % TAB_COUNT
    }

    companion object {
        const val TAB_GAME = 0
        const val TAB_GRAPHICS = 1
        const val TAB_PAD = 2
        const val TAB_TOUCH = 3
        const val TAB_HELP = 4
        const val TAB_COUNT = 5
    }
}

sealed interface MenuOverlay {
    data class EditMacro(val macro: Macro) : MenuOverlay
}

interface GameMenuActions {
    fun setting(key: String, value: Int)
    fun touch(c: TouchConfig)
    fun padMap(m: PadMap)
    fun editLayout()
    fun openOnline()
    fun openMusic()
    fun pickFile(title: String, extensions: Set<String>, onPick: (android.net.Uri) -> Unit)
    fun displayChanged()
    fun onlineBlocked(): String?
    fun resume()
    fun restart()
    fun quit()
}
