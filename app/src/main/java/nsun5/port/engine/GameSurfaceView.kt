package nsun5.port.engine

import nsun5.port.engine.NativePlatformBridge

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView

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
