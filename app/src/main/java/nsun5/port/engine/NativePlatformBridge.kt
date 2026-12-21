package nsun5.port.engine

import nsun5.port.engine.EngineBridge
import nsun5.port.R

import android.app.Activity
import android.app.AlertDialog
import android.util.Log
import android.view.Surface
import java.lang.ref.WeakReference

/**
 * The link between the game's activity and the engine's platform layer (recomp/android/host/hl_android_native.cpp), what
 * SDLActivity and libSDL3.so were: the surface the GS draws into, the lifecycle, and the engine's start. libnsun5port.so must be
 * loaded ([load]) before any call.
 */
object NativePlatformBridge {
    private const val TAG = "un5"

    const val LIFE_QUIT = 1
    const val LIFE_BACKGROUND = 2
    const val LIFE_FOREGROUND = 3

    /** A new or resized surface (pixels). */
    @JvmStatic external fun nativeSurfaceChanged(surface: Surface?, width: Int, height: Int)

    /** The surface is going: returns once the engine let go of it (Android wants it untouched after surfaceDestroyed). */
    @JvmStatic external fun nativeSurfaceDestroyed()

    @JvmStatic external fun nativeLifecycle(code: Int)

    /** Starts the engine on its own thread with SDL_main's old arguments; false when it was started before. */
    @JvmStatic external fun nativeStart(args: Array<String>): Boolean

    private var activity = WeakReference<Activity>(null)

    /** The engine library of this start (libnsun5port, a mod's pack, the _v80 builds: [EngineBridge.libraryFor]). */
    fun load(library: String) = System.loadLibrary(library)

    fun attach(a: Activity) {
        activity = WeakReference(a)
    }

    fun surfaceChanged(surface: Surface, width: Int, height: Int) =
        guard("surfaceChanged") { nativeSurfaceChanged(surface, width, height) }

    fun surfaceDestroyed() = guard("surfaceDestroyed") { nativeSurfaceDestroyed() }

    fun lifecycle(code: Int) = guard("lifecycle $code") { nativeLifecycle(code) }

    fun start(args: Array<String>): Boolean = guard("start") { nativeStart(args) } ?: false

    /** Called by the engine on its own thread (hl_android_native.cpp showError): what SDL_ShowSimpleMessageBox was. */
    @JvmStatic
    fun showFatal(message: String) {
        val a = activity.get() ?: return
        a.runOnUiThread {
            if (a.isFinishing || a.isDestroyed) return@runOnUiThread
            runCatching {
                AlertDialog.Builder(a)
                    .setTitle(a.applicationInfo.loadLabel(a.packageManager))
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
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
