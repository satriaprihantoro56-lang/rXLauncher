package nsun5.port.engine

import nsun5.port.engine.NativePlatformBridge

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * The game's window: the surface the engine's GS draws into (Vulkan, through the ANativeWindow of [NativePlatformBridge]).
 * The touch controls and the menus sit over it as sibling views. [onFirstSurface] runs once, after the engine knows its
 * first surface: the moment to start the engine, which waits for a window.
 */
class GameSurfaceView(context: Context, private val onFirstSurface: () -> Unit) : SurfaceView(context), SurfaceHolder.Callback {
    private var started = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        NativePlatformBridge.surfaceChanged(holder.surface, width, height)
        if (!started) {
            started = true
            onFirstSurface()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) { NativePlatformBridge.surfaceDestroyed() }
}
