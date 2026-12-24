package nsun5.port.data

import java.io.File

object LastRun {
    enum class Problem { DATA, MEMORY, ENGINE, CRASH, TEXTURES }

    data class Report(val problem: Problem, val detail: String)

    fun check(paths: GamePaths): Report? {
        val log = File(paths.root, "nsun5_log.txt")
        val seen = File(paths.root, ".lastrun_seen")
        if (!log.exists()) return null
        val stamp = log.lastModified().toString()
        if (runCatching { seen.readText() }.getOrNull() == stamp) return null
        runCatching { seen.writeText(stamp) }
        val lines = runCatching { log.readLines() }.getOrNull() ?: return null
        fun find(vararg keys: String) = lines.lastOrNull { l -> keys.any { l.contains(it) } }
        find("The game's data comes from your own disc image", "not the unmodified USA release", "damaged file", "was not found")?.let {
            val i = lines.indexOf(it)
            val reason = (if (it.contains("comes from your own disc image") && i > 0) lines[i - 1] else it).substringAfter("nsun5: ").trim()
            return Report(Problem.DATA, reason)
        }
        find("no room below 4 GB", "no free place below 4 GB", "no memory below 4 GB", "cannot map ")?.let { return Report(Problem.MEMORY, it.substringAfter("nsun5: ").trim()) }
        find("the engine did not load", "cannot read the engine", "the engine has no entry point")?.let { return Report(Problem.ENGINE, it.trim()) }
        find("CRASH: signal")?.let { return Report(Problem.CRASH, it.substringAfter("CRASH: ").trim()) }
        find("texture pack: no replacement textures")?.let { return Report(Problem.TEXTURES, it.substringAfter("nsun5: ").trim()) }
        val packLine = find("replacement textures in ")
        val replaced = find("textures replaced so far")
        if (packLine != null && replaced != null && lines.any { it.contains(", fight)") } &&
            Regex("""(\d+) textures replaced so far""").find(replaced)?.groupValues?.get(1) == "0") {
            return Report(Problem.TEXTURES, packLine.substringAfter("nsun5: ").trim() + "; 0 used")
        }
        return null
    }
}
