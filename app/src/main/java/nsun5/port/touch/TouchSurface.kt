package nsun5.port.touch

import android.content.Context
import android.view.View

/** What the in-game overlay and the launcher's editor need of the on-screen controller. */
interface TouchListener {
    fun onPad(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) {}
    fun onMenu() {}
    fun onOptions() {}
    fun onConfigChanged(config: TouchConfig) {}
    fun onEditDone() {}
}

interface TouchSurface {
    var listener: TouchListener?
    var config: TouchConfig
    var editing: Boolean
    var suppressed: Boolean
    var hiddenForPad: Boolean
    var previewScene: PadScene?
}

/** Uses NinjaPadView exclusively (the skinned NSUN5 touch button layout). */
fun createTouchSurface(context: Context, config: TouchConfig, editing: Boolean = false): TouchSurface =
    NinjaPadView(context, config, editing)

val TouchSurface.view: View get() = this as View
