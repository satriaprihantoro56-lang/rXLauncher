package nsun5.port.engine

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

object DisplayCaps {
    
    fun maxRefresh(context: Context): Float {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return 60f
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
        return display.supportedModes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
    }

    
    fun offers120(context: Context): Boolean = maxRefresh(context) >= 100f
}
