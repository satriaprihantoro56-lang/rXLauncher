package nsun5.port.data

object GpuProfiles {
    
    data class Profile(
        val gpu: String,
        val tier: Int,
        val scale4: Int,
        val fpsMode: Int,
        val lightMode: Int,
        val filter: Int,
    )

    
    private data class Rule(val family: String, val from: Int, val to: Int, val tier: Int)

    private fun mali(model: String, tier: Int) = Rule("mali-$model(?!\\d)", 0, 0, tier)

    private val rules = listOf(
        Rule("adreno", 300, 499, 0), Rule("adreno", 500, 512, 0), Rule("adreno", 530, 530, 1), Rule("adreno", 540, 540, 2),
        Rule("adreno", 600, 612, 0), Rule("adreno", 613, 620, 1), Rule("adreno", 630, 630, 2), Rule("adreno", 640, 644, 2),
        Rule("adreno", 650, 669, 3), Rule("adreno", 680, 699, 3), Rule("adreno", 702, 712, 1), Rule("adreno", 720, 729, 2),
        Rule("adreno", 730, 739, 3), Rule("adreno", 740, 799, 4), Rule("adreno", 800, 899, 4),
        Rule("mali-t\\d", 0, 0, 0), mali("g31", 0), mali("g51", 0), mali("g52", 0), mali("g57", 0), mali("g71", 1), mali("g72", 1),
        mali("g68", 1), mali("g76", 2), mali("g77", 2), mali("g78", 2), mali("g610", 2), mali("g615", 2), mali("g710", 3),
        mali("g715", 3), mali("g720", 3), mali("g725", 3), mali("g925", 4), Rule("immortalis", 0, 0, 4),
        Rule("xclipse", 500, 599, 1), Rule("xclipse", 900, 929, 3), Rule("xclipse", 930, 999, 4),
        Rule("\\bg[em]?\\d{4}", 0, 0, 0), Rule("bxe", 0, 0, 0), Rule("bxm", 0, 0, 1), Rule("dxt", 0, 0, 2),
        Rule("maleoon", 0, 0, 2),
    )

    
    private fun maliCores(name: String): Int = Regex("""MC(\d+)|MP(\d+)""", RegexOption.IGNORE_CASE).find(name)
        ?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull() ?: 0

    
    fun tierOf(gpu: String): Int {
        val n = gpu.lowercase().replace("(tm)", "").replace(Regex("\\s+"), " ").trim()
        val number = Regex("""(\d{3})""").find(n)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        for (r in rules) {
            if (!Regex(r.family).containsMatchIn(n)) continue
            if (r.from == 0 && r.to == 0 || number in r.from..r.to) {
                var t = r.tier
                if (n.startsWith("mali")) {
                    val cores = maliCores(gpu)
                    if (cores in 1..2 && t > 0) t--
                    if (cores >= 10 && t < 4) t++
                }
                return t
            }
        }
        return -1
    }

    fun profile(gpu: String): Profile? {
        val t = tierOf(gpu)
        return when (t) {
            0 -> Profile(gpu, 0, scale4 = 4, fpsMode = 60, lightMode = 1, filter = 0)
            1 -> Profile(gpu, 1, scale4 = 5, fpsMode = 60, lightMode = 1, filter = 0)
            2 -> Profile(gpu, 2, scale4 = 6, fpsMode = 60, lightMode = 0, filter = 0)
            3 -> Profile(gpu, 3, scale4 = 8, fpsMode = 60, lightMode = 0, filter = 0)
            4 -> Profile(gpu, 4, scale4 = 12, fpsMode = 60, lightMode = 0, filter = 0)
            else -> null
        }
    }

    
    fun apply(p: Profile, s: EngineSettings) {
        s.set(EngineSettings.SCALE4, p.scale4)
        s.set(EngineSettings.FPS_MODE, p.fpsMode)
        s.set(EngineSettings.LIGHT_MODE, p.lightMode)
        s.set(EngineSettings.FILTER, p.filter)
        s.set(EngineSettings.GPU_TIER, p.tier)
    }
}
