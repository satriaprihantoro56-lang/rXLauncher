package nsun5.port.data

import android.content.Context
import java.io.File

/** files/ holds only disc/, mod/, save/, cache/, sistem/, nsun5.cfg and nsun5.log. */
class GamePaths(context: Context) {
    val root: File = (context.getExternalFilesDir(null) ?: context.filesDir).also { it.mkdirs() }
    val discs = File(root, "disc")
    val modLibrary = File(root, "mod")
    val saves = File(root, "save")
    val cache = File(root, "cache")
    val sys = File(root, "sistem")
    val settings = File(root, "nsun5.cfg")
    val log = File(root, "nsun5.log")
    val boot = File(cache, "boot")
    val isoUri = File(sys, "disc_aktif.txt")
    val installedMarker = File(sys, "installed")
    val activeMods = File(sys, "mod_aktif.txt")
    val textures = File(modLibrary, "_textures")
    val texturesOff = File(modLibrary, "_textures_off")
    val temp = File(context.cacheDir, "import")

    // Old layouts are renamed once, on the same volume: nothing is copied or deleted.
    init {
        listOf(cache, sys).forEach { it.mkdirs() }
        move("discs", discs)
        move("modlib", modLibrary)
        move("saves", saves)
        move("runtime/data", boot)
        move("indo", File(cache, "indo"))
        move("textures", textures)
        move("textures_off", texturesOff)
        move("iso_uri.txt", isoUri)
        move(".installed", installedMarker)
        move("nsun5_mods.txt", activeMods)
        move("nsun5_config.txt", settings)
        move("nsun5_log.txt", log)
        // Everything else the app made lives in sistem/.
        val keep = setOf("disc", "mod", "save", "cache", "sistem", "nsun5.cfg", "nsun5.log", "discs", "modlib", "saves")
        root.listFiles().orEmpty().filter { it.name !in keep }.forEach { move(it.name, File(sys, it.name)) }
        rewrite(isoUri, "discs", "/discs/", "/disc/")
        rewrite(activeMods, "modlib", "modlib/", "mod/")
    }

    private fun move(old: String, new: File) {
        val from = File(root, old)
        if (!from.exists()) return
        if (new.isDirectory && new.list()?.isEmpty() == true) new.delete()
        if (new.exists()) return
        new.parentFile?.mkdirs()
        from.renameTo(new)
    }

    /** Only once the folder has really moved, so a failed rename leaves the old paths valid. */
    private fun rewrite(file: File, oldDir: String, old: String, new: String) {
        if (File(root, oldDir).exists()) return
        runCatching {
            val text = file.readText()
            if (text.contains(old)) file.writeText(text.replace(old, new))
        }
    }

    fun ensure() {
        activeMods.delete()
        listOf(discs, modLibrary, saves, boot, textures, texturesOff, temp).forEach { it.mkdirs() }
    }
}
