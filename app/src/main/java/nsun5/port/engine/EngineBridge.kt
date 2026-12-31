package nsun5.port.engine

import nsun5.port.engine.NativePlatformBridge

import android.content.Context

object EngineBridge {
    const val LIBRARY = "nsun5port"
    const val JP_LIBRARY = "nsac2port"
    private const val V80 = "_v80"

    
    fun isAvailable(context: Context): Boolean = has(context, forCpu(LIBRARY))

    
    fun packOf(modId: String) = LIBRARY + "_" + modId.replace('-', '_')

    fun has(context: Context, library: String): Boolean {
        val loader = context.classLoader as? dalvik.system.BaseDexClassLoader ?: return false
        return loader.findLibrary(library) != null
    }

    
    val cpuIsV82: Boolean by lazy {
        val features = runCatching {
            java.io.File("/proc/cpuinfo").readLines().firstOrNull { it.startsWith("Features") }.orEmpty()
        }.getOrDefault("").split(' ', '\t', ':').toSet()
        features.isEmpty() || ("atomics" in features && "asimdrdm" in features)
    }

    
    fun forCpu(library: String) = if (cpuIsV82) library else library + V80

    
    fun libraryFor(context: Context, activeMods: java.io.File): String {
        val ids = runCatching { activeMods.readLines() }.getOrDefault(emptyList())
            .map { it.trim() }.filter { it.startsWith("modlib/") }.map { it.removePrefix("modlib/").substringBefore('/') }
        return ids.map { forCpu(packOf(it)) }.firstOrNull { has(context, it) } ?: forCpu(LIBRARY)
    }
}
