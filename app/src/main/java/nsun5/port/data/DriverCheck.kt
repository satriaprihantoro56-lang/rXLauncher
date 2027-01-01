package nsun5.port.data

import java.io.File

/** Is a custom Vulkan driver made for this phone, and did the engine really load it? */
object DriverCheck {
    enum class Fit { OK, WRONG_GPU, NOT_ARM64, UNKNOWN }
    enum class Run { WORKING, SYSTEM, FAILED, PENDING, UNKNOWN }

    private var cachedGpu: String? = null

    private fun log(paths: GamePaths): List<String> = runCatching { paths.log.readLines() }.getOrDefault(emptyList())

    /** The GPU as the engine reported it, else a guess from the kernel driver. */
    fun gpuName(paths: GamePaths): String {
        cachedGpu?.let { return it }
        val line = log(paths).lastOrNull { it.contains("HLGS_VK: GPU: ") }
        if (line != null) return line.substringAfter("GPU: ").substringBefore(" (").also { cachedGpu = it }
        return when {
            File("/sys/class/kgsl").exists() -> "Adreno"
            File("/dev/mali0").exists() -> "Mali"
            else -> "?"
        }
    }

    data class Info(val api: String?, val driverVersion: String?, val screen: String?)

    /** Details from this session's engine log, null where the engine has not written them. */
    fun info(paths: GamePaths): Info {
        val lines = log(paths)
        val gpu = lines.lastOrNull { it.contains("HLGS_VK: GPU: ") }
        val swap = lines.lastOrNull { it.contains("swapchain ready: ") }
        return Info(
            api = gpu?.let { Regex("\\(API ([0-9.]+)").find(it)?.groupValues?.get(1) },
            driverVersion = gpu?.let { Regex(", driver ([0-9]+)\\)").find(it)?.groupValues?.get(1) },
            screen = swap?.let { Regex("swapchain ready: ([0-9]+x[0-9]+)").find(it)?.groupValues?.get(1) },
        )
    }

    private fun isArm64(lib: File): Boolean = runCatching {
        val h = ByteArray(20)
        lib.inputStream().use { require(it.read(h) == h.size) }
        h[0] == 0x7F.toByte() && h[1] == 'E'.code.toByte() && h[4] == 2.toByte() && h[18] == 0xB7.toByte()
    }.getOrDefault(false)

    fun fit(paths: GamePaths, d: GpuDriver): Fit {
        if (!isArm64(File(d.dir, d.library))) return Fit.NOT_ARM64
        val label = "${d.name} ${d.library}".lowercase()
        val forAdreno = listOf("turnip", "freedreno", "adreno", "qualcomm").any { it in label }
        val forMali = listOf("mali", "panvk", "panfrost").any { it in label }
        val gpu = gpuName(paths).lowercase()
        val adreno = "adreno" in gpu || "turnip" in gpu
        val mali = "mali" in gpu
        return when {
            (forAdreno && mali) || (forMali && adreno) -> Fit.WRONG_GPU
            (forAdreno && adreno) || (forMali && mali) -> Fit.OK
            else -> Fit.UNKNOWN
        }
    }

    /** Reads this session's engine log. [selected] is the driver chosen in the menu, null for the system one. */
    fun run(paths: GamePaths, selected: GpuDriver?): Run {
        val lines = log(paths)
        if (selected != null && File(paths.sys, "gs_failed.txt").let { it.isFile && selected.dir.path in it.readText() }) return Run.FAILED
        val custom = lines.lastOrNull { "custom Vulkan driver loaded" in it || "custom Vulkan ICD loaded" in it }
        val refused = lines.any { "custom driver vkCreateInstance failed" in it || "falling back to system libvulkan" in it }
        val system = lines.any { "Vulkan loaded via system" in it }
        val frame = lines.any { "first Vulkan frame presented" in it }
        if (selected == null) return if (custom != null) Run.PENDING else if (frame) Run.WORKING else Run.UNKNOWN
        return when {
            refused -> Run.FAILED
            custom != null && selected.dir.path in custom -> if (frame) Run.WORKING else Run.UNKNOWN
            custom != null || system -> Run.PENDING
            else -> Run.UNKNOWN
        }
    }
}
