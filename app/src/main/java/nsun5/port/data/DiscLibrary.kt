package nsun5.port.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/** The imported game discs, one line each in discs/list.txt: "file<TAB>serial". The top one is played. */
class DiscLibrary(private val paths: GamePaths) {
    data class Disc(val file: File, val serial: String) {
        val playable: Boolean get() = serial == KnownVersions.BASE_SERIAL || (serial == KnownVersions.JP_SERIAL && jpEngine && JP_READY)
        val title: String get() = file.name
        val region: String get() = if (serial == KnownVersions.BASE_SERIAL) "Eropa (PAL)" else "Jepang (NTSC-J)"
    }

    val dir = paths.discs
    private val index = File(dir, "list.txt")

    fun list(): List<Disc> = runCatching {
        index.readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 2) null else Disc(File(dir, p[0]), p[1]).takeIf { it.file.isFile }
        }
    }.getOrDefault(emptyList())

    fun freeName(serial: String): File {
        dir.mkdirs()
        var n = 1
        var f = File(dir, "$serial.iso")
        while (f.exists()) f = File(dir, "$serial-${++n}.iso")
        return f
    }

    private fun save(discs: List<Disc>) {
        dir.mkdirs()
        index.writeText(discs.joinToString("") { "${it.file.name}\t${it.serial}\n" })
    }

    /** New discs go to the bottom; a playable one goes to the top when nothing playable is there yet. */
    fun add(disc: Disc) {
        val all = list().filter { it.file != disc.file }
        if (disc.playable && all.firstOrNull()?.playable != true) {
            save(listOf(disc) + all)
            use(disc)
        } else {
            save(all + disc)
        }
    }

    fun makeTop(disc: Disc) {
        if (!disc.playable) return
        save(listOf(disc) + list().filter { it.file != disc.file })
        use(disc)
    }

    /** Deletes the disc. Returns false when no playable disc is left (the game then asks for one again). */
    fun delete(disc: Disc): Boolean {
        val wasUsed = runCatching { paths.isoUri.readText().trim() == Uri.fromFile(disc.file).toString() }.getOrDefault(false)
        disc.file.delete()
        val rest = list().filter { it.file != disc.file }
        val next = rest.firstOrNull { it.playable }
        save(if (next == null) rest else listOf(next) + rest.filter { it.file != next.file })
        if (!wasUsed) return true
        if (next != null) {
            use(next)
            return true
        }
        paths.installedMarker.delete()
        paths.isoUri.delete()
        return false
    }

    private fun use(disc: Disc) = paths.isoUri.writeText(Uri.fromFile(disc.file).toString())

    companion object {
        /** The Japanese program is still experimental: MainActivity offers the way back to Europe. */
        const val JP_READY = true

        /** True when the Japanese addon is installed (JapanAddon.ready). */
        @Volatile var jpEngine = false

        /** Removes the file the disc was imported from. False when its provider does not allow it. */
        fun deleteSource(resolver: ContentResolver, uri: Uri): Boolean =
            runCatching {
                if (uri.scheme == "file") File(uri.path!!).delete() else DocumentsContract.deleteDocument(resolver, uri)
            }.getOrDefault(false)
    }
}
