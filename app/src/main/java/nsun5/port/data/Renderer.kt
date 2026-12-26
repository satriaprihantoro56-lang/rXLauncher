package nsun5.port.data

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.util.Log
import java.io.File

object Renderer {
    const val AUTO = 0
    const val VULKAN = 1
    const val OPENGL = 2

    
    fun gpuName(paths: GamePaths): String {
        val cache = File(paths.root, "gpu_name.txt")
        runCatching { cache.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val name = queryGlRenderer() ?: return ""
        runCatching { cache.writeText(name + "\n") }
        return name
    }

    fun isMali(gpu: String) = gpu.contains("Mali", ignoreCase = true)

    
    fun gpuApi(choice: Int, gpu: String): Int = 0

    
    fun apply(settings: EngineSettings, paths: GamePaths) {
        val choice = settings.get(EngineSettings.RENDERER, AUTO)
        val api = gpuApi(choice, if (choice == AUTO) gpuName(paths) else "")
        if (settings.get(EngineSettings.GPU_API, -1) != api) settings.set(EngineSettings.GPU_API, api)
    }

    
    private fun queryGlRenderer(): String? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] < 1) return null
        val config = configs[0] ?: return null
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) return null
        val surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        return try {
            if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) null
            else GLES20.glGetString(GLES20.GL_RENDERER)?.trim()
        } catch (t: Throwable) {
            Log.w("nsun5", "GPU name could not be read", t)
            null
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    }
}
