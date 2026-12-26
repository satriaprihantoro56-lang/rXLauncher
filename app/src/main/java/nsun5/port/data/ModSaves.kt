package nsun5.port.data

import java.io.File

object ModSaves {
    const val BASE_FOLDER = "BESLES-55605NARUTO5"

    fun prepare(paths: GamePaths) {
        val ids = runCatching { paths.activeMods.readLines() }.getOrDefault(emptyList())
            .map { it.trim() }.filter { it.startsWith("modlib/") }.map { it.removePrefix("modlib/").substringBefore('/') }
        for (id in ids) {
            val folder = KnownVersions.MODS.firstOrNull { it.id == id }?.cardFolder.orEmpty()
            if (folder.isNotEmpty()) makeFrom(File(paths.saves, BASE_FOLDER), File(paths.saves, folder))
        }
    }

    
    fun hasGame(folder: File): Boolean =
        (1..4).any { n ->
            val f = File(folder, "data0$n")
            f.isFile && runCatching { f.readBytes().any { it != 0xFF.toByte() } }.getOrDefault(false)
        }

    
    fun makeFrom(base: File, target: File): Boolean {
        if (!File(base, base.name).isFile) return false
        if (target.exists()) {
            if (hasGame(target) || !hasGame(base)) return false
        }
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) return false
        base.listFiles { f -> f.isFile }.orEmpty().forEach { f ->
            f.copyTo(File(tmp, if (f.name == base.name) target.name else f.name), overwrite = true)
        }
        if (target.exists()) {
            val old = File(target.parentFile, ".${target.name}.empty")
            old.deleteRecursively()
            if (!target.renameTo(old)) return false
            if (!tmp.renameTo(target)) { old.renameTo(target); return false }
            old.deleteRecursively()
            return true
        }
        return tmp.renameTo(target)
    }
}
