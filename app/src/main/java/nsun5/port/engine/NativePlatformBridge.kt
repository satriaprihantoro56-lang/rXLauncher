package nsun5.port.engine

import nsun5.port.engine.EngineBridge
import nsun5.port.R

import android.app.Activity
import android.util.Log
import android.view.Surface
import java.lang.ref.WeakReference

object NativePlatformBridge {
    private const val TAG = "nsun5"

    const val LIFE_QUIT = 1
    const val LIFE_BACKGROUND = 2
    const val LIFE_FOREGROUND = 3

    
    @JvmStatic external fun nativeSurfaceChanged(surface: Surface?, width: Int, height: Int)

    
    @JvmStatic external fun nativeSurfaceDestroyed()

    @JvmStatic external fun nativeLifecycle(code: Int)

    
    @JvmStatic external fun nativeStart(args: Array<String>): Boolean

    private var activity = WeakReference<Activity>(null)

    
    /** A name from the APK, or the full path of an addon's library. */
    fun load(library: String) = if (library.startsWith("/")) System.load(library) else System.loadLibrary(library)

    fun attach(a: Activity) {
        activity = WeakReference(a)
    }

    fun surfaceChanged(surface: Surface, width: Int, height: Int) =
        guard("surfaceChanged") { nativeSurfaceChanged(surface, width, height) }

    fun surfaceDestroyed() = guard("surfaceDestroyed") { nativeSurfaceDestroyed() }

    fun lifecycle(code: Int) = guard("lifecycle $code") { nativeLifecycle(code) }

    fun start(args: Array<String>): Boolean = guard("start") { nativeStart(args) } ?: false

    
    @JvmStatic
    fun showFatal(message: String) {
        val a = activity.get() ?: return
        a.runOnUiThread {
            if (a.isFinishing || a.isDestroyed) return@runOnUiThread
            runCatching {
                nsun5.port.Rxl.sheet(a, a.applicationInfo.loadLabel(a.packageManager).toString(), message, null,
                    "OK", nsun5.port.Rxl.RED, null, {}, true) {}
            }
        }
    }

    private inline fun <T> guard(what: String, block: () -> T): T? = try {
        block()
    } catch (e: UnsatisfiedLinkError) {
        Log.e(TAG, "NativePlatformBridge.$what: the engine library is not loaded", e)
        null
    }
}
