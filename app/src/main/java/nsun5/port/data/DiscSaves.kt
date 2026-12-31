package nsun5.port.data

import java.io.File

/**
 * One memory card per imported disc. The engine always reads save/, so the card of the disc about to
 * be played is moved there before it starts; the others wait in sistem/kartu/<disc file>/.
 */
object DiscSaves {
    private fun store(paths: GamePaths) = File(paths.sys, "kartu")
    private fun ownerFile(paths: GamePaths) = File(paths.sys, "kartu_aktif.txt")
    private fun owner(paths: GamePaths): String? =
        runCatching { ownerFile(paths).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun activeDisc(paths: GamePaths): DiscLibrary.Disc? = DiscLibrary(paths).list().firstOrNull()

    /** Save folders are named BE... (Europe), BI... (Japan). */
    fun prefix(serial: String): String = if (serial == KnownVersions.JP_SERIAL) "BI" else "BE"

    /** Where this disc's card is right now. */
    fun cardDir(paths: GamePaths, disc: DiscLibrary.Disc): File {
        adopt(paths)
        return if (owner(paths) == disc.file.name) paths.saves else File(store(paths), disc.file.name)
    }

    fun saveFolders(paths: GamePaths, disc: DiscLibrary.Disc): List<String> =
        cardDir(paths, disc).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name }?.sorted().orEmpty()

    /** First run of this version: save/ belongs to the active disc; other regions keep a copy of their folders. */
    private fun adopt(paths: GamePaths) {
        if (owner(paths) != null) return
        val active = activeDisc(paths) ?: return
        for (d in DiscLibrary(paths).list()) {
            if (d.file.name == active.file.name || prefix(d.serial) == prefix(active.serial)) continue
            paths.saves.listFiles()?.filter { it.isDirectory && it.name.startsWith(prefix(d.serial)) }?.forEach {
                it.copyRecursively(File(store(paths), "${d.file.name}/${it.name}"), overwrite = false)
            }
        }
        ownerFile(paths).writeText(active.file.name)
    }

    /** Call before the engine starts. */
    fun activate(paths: GamePaths) {
        adopt(paths)
        val want = activeDisc(paths)?.file?.name ?: return
        val have = owner(paths) ?: return
        val incoming = File(store(paths), want)
        if (have != want) {
            store(paths).mkdirs()
            val park = File(store(paths), have)
            if (park.exists() && !park.renameTo(File(store(paths), "$have.lama-${System.currentTimeMillis()}"))) return
            if (paths.saves.exists() && !paths.saves.renameTo(park)) return
            ownerFile(paths).writeText(want)
        }
        // Also finishes a switch that was interrupted half way.
        if (incoming.isDirectory && paths.saves.list().isNullOrEmpty()) {
            paths.saves.delete()
            incoming.renameTo(paths.saves)
        }
        paths.saves.mkdirs()
    }
}
