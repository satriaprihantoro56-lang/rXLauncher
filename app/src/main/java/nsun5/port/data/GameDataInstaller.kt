package nsun5.port.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import nsun5.port.R
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface InstallState {
    data object NotInstalled : InstallState
    data class Working(val step: String, val progress: Float, val detail: String) : InstallState
    data class Installed(val files: Int, val bytes: Long, val modified: Boolean = false) : InstallState
    data class Failed(val message: String) : InstallState
}

class GameDataInstaller(
    private val context: Context,
    private val paths: GamePaths,
    private val resolver: ContentResolver,
) {

    class Stop(message: String) : Exception(message)

    fun currentState(): InstallState {
        if (!paths.installedMarker.exists()) return InstallState.NotInstalled
        val lines = paths.installedMarker.readText().lines()
        val files = lines.firstOrNull { it.startsWith("files=") }?.substringAfter('=')?.toIntOrNull() ?: 0
        val bytes = lines.firstOrNull { it.startsWith("bytes=") }?.substringAfter('=')?.toLongOrNull() ?: 0L
        return InstallState.Installed(files, bytes, false)
    }

    
    fun baseUri(): Uri? = runCatching { Uri.parse(paths.isoUri.readText().trim()) }.getOrNull()

    
    fun openBase(): ParcelFileDescriptor? = baseUri()?.let { runCatching { resolver.openFileDescriptor(it, "r") }.getOrNull() }

    /** Checks the image, copies all of it into the app and lists it in the disc library. */
    suspend fun install(uri: Uri, report: (InstallState.Working) -> Unit): DiscLibrary.Disc = withContext(Dispatchers.IO) {
        val pfd = resolver.openFileDescriptor(uri, "r") ?: throw Stop(context.getString(R.string.err_open_file))
        pfd.use {
            val iso = try {
                IsoImage(FileInputStream(pfd.fileDescriptor).channel)
            } catch (e: IOException) {
                throw Stop(context.getString(R.string.err_not_iso))
            }
            iso.use {
                report(InstallState.Working(context.getString(R.string.step_checking), 0f, context.getString(R.string.detail_finding)))
                // The Japanese disc: its own engine library, the game as it is
                val japan = isJapan(iso)
                if (japan) verifyJapan(iso) else verify(iso, report)
                val library = DiscLibrary(paths)
                val serial = if (japan) KnownVersions.JP_SERIAL else KnownVersions.BASE_SERIAL
                val out = library.freeName(serial)
                val part = File(out.path + ".part")
                val total = iso.length
                val free = StatFs(paths.root.path).availableBytes
                if (free < total + 128L * 1024 * 1024) throw Stop(context.getString(R.string.err_space, formatBytes(total), formatBytes(free)))
                try {
                    var done = 0L
                    var shown = -1
                    copyOut(iso, 0L, total, part, ByteBuffer.allocateDirect(4 shl 20)) { n ->
                        done += n
                        val percent = (done * 100 / total).toInt()
                        if (percent != shown) {
                            shown = percent
                            report(InstallState.Working("Menyalin disc", percent / 100f, "$percent%"))
                        }
                    }
                    if (part.length() != total || !part.renameTo(out)) throw Stop(context.getString(R.string.err_copy_short, out.name))
                } finally {
                    part.delete()
                }
                val disc = DiscLibrary.Disc(out, serial)
                try {
                    if (disc.playable && !paths.installedMarker.exists()) copyBoot(iso, serial, report)
                } catch (e: Throwable) {
                    out.delete()
                    throw e
                }
                library.add(disc)
                // The disc just imported is the one to play (no effect if it cannot be played). The others stay listed.
                library.makeTop(disc)
                disc
            }
        }
    }

    
    private fun bootName(iso: IsoImage): String? {
        val cnf = iso.find("SYSTEM.CNF") ?: return null
        val text = String(iso.read(cnf.offset, cnf.size.toInt().coerceAtMost(4096)), Charsets.ISO_8859_1)
        val line = text.lines().firstOrNull { it.trim().startsWith("BOOT2", ignoreCase = true) } ?: return null
        return line.substringAfter('=').trim().substringAfterLast('\\').substringBefore(';').trim().ifEmpty { null }
    }

    /** True for a European disc that is not the clean dump. It is accepted: its data is used, but the program that
     *  runs is still the recompiled original one, so changes to the game's code have no effect (or may crash). */
    private suspend fun verify(iso: IsoImage, report: (InstallState.Working) -> Unit): Boolean {
        val boot = bootName(iso) ?: throw Stop(context.getString(R.string.err_not_ps2))
        val elf = iso.find(boot) ?: throw Stop(context.getString(R.string.err_not_ps2))
        report(InstallState.Working(context.getString(R.string.step_checking), 0.05f, context.getString(R.string.detail_checksums)))
        coroutineContext.ensureActive()
        val elfSha = sha256(iso, elf)
        // A modified disc may name its program differently; the game's text files tell that it is this game.
        if (!boot.equals(KnownVersions.BASE_ELF, ignoreCase = true) && iso.find("PRG/TEXTENG.BIN") == null) {
            throw Stop(context.getString(R.string.err_not_nsun5, boot.replace('_', '-').replace(".", "")))
        }
        var modified = elfSha != KnownVersions.BASE_ELF_SHA256 || !boot.equals(KnownVersions.BASE_ELF, ignoreCase = true)
        var i = 0
        for ((path, want) in KnownVersions.BASE_OVERLAYS) {
            coroutineContext.ensureActive()
            val e = iso.find(path) ?: throw Stop(context.getString(R.string.err_missing_file, path))
            if (sha256(iso, e) != want) modified = true
            i++
            report(InstallState.Working(context.getString(R.string.step_checking), 0.05f + 0.1f * i / KnownVersions.BASE_OVERLAYS.size, path))
        }
        if (modified) return true
        val sha = imageSha256(iso) { percent ->
            report(InstallState.Working(context.getString(R.string.step_checking), 0.15f + 0.85f * percent / 100, context.getString(R.string.detail_image_checksum, percent)))
        }
        return sha != KnownVersions.BASE_ISO_SHA256
    }

    private suspend fun copyBoot(iso: IsoImage, serial: String, report: (InstallState.Working) -> Unit): InstallState.Installed {
        val take = iso.files.filter { isBootFile(it) }
        val total = take.sumOf { it.size }
        val free = StatFs(paths.root.path).availableBytes
        if (free < total + 64L * 1024 * 1024) throw Stop(context.getString(R.string.err_space, formatBytes(total), formatBytes(free)))
        paths.installedMarker.delete()
        paths.boot.deleteRecursively()
        paths.boot.mkdirs()
        val boot = bootName(iso) ?: throw Stop(context.getString(R.string.err_not_ps2))
        val engineElf = if (serial == KnownVersions.JP_SERIAL) KnownVersions.JP_ELF else KnownVersions.BASE_ELF
        val buf = ByteBuffer.allocateDirect(1 shl 20)
        var done = 0L
        var files = 0
        for (f in take) {
            coroutineContext.ensureActive()
            // Each engine opens its own program name, whatever the mod named the disc's boot program.
            val name = f.path.uppercase()
            if (name == engineElf && !boot.equals(engineElf, ignoreCase = true)) continue
            val out = File(paths.boot, if (name.equals(boot, ignoreCase = true)) engineElf else name)
            out.parentFile?.mkdirs()
            copyOut(iso, f.offset, f.size, out, buf)
            if (out.length() != f.size) throw Stop(context.getString(R.string.err_copy_short, f.path))
            done += f.size
            files++
            val percent = if (total > 0) (done * 100 / total).toInt() else 100
            report(InstallState.Working(context.getString(R.string.step_extracting), done.toFloat() / total.coerceAtLeast(1), context.getString(R.string.detail_extract, percent, files)))
        }
        paths.installedMarker.writeText("version=$serial\nfiles=$files\nbytes=$total\nlayout=recomp\n")
        return InstallState.Installed(files, total)
    }

    /** By content, not only by name: Japanese mods often rename the program to SLES_556.05.
     *  Those discs have no PRG/TEXT*.BIN, and their program keeps the Japanese size. */
    private fun isJapan(iso: IsoImage): Boolean {
        val boot = bootName(iso) ?: return false
        if (boot.equals(KnownVersions.JP_ELF, ignoreCase = true)) return true
        val elf = iso.find(boot) ?: return false
        return elf.size == KnownVersions.JP_ELF_SIZE && iso.find("PRG/TEXTENG.BIN") == null
    }

    /** Original or modified: the engine finds the changed code by itself. */
    private fun verifyJapan(iso: IsoImage) {
        val boot = bootName(iso) ?: throw Stop(context.getString(R.string.err_not_ps2))
        iso.find(boot) ?: throw Stop(context.getString(R.string.err_not_ps2))
        for (path in KnownVersions.JP_FILES.keys) {
            if (path == KnownVersions.JP_ELF) continue
            iso.find(path) ?: throw Stop(context.getString(R.string.err_missing_file, path))
        }
    }

    /** The boot files must be those of the disc that is played: copied again after a change of region. */
    suspend fun ensureBoot() = withContext(Dispatchers.IO) {
        val top = DiscLibrary(paths).list().firstOrNull()?.takeIf { it.playable } ?: return@withContext
        // Two European discs share a serial (clean and modified): remember which file the boot files came from.
        val tag = File(paths.boot, ".disc")
        val id = "${top.file.name}:${top.file.length()}:${top.file.lastModified()}"
        if (paths.installedMarker.exists() && installedSerial(paths) == top.serial && runCatching { tag.readText() }.getOrNull() == id) return@withContext
        FileInputStream(top.file).use { input ->
            IsoImage(input.channel).use { copyBoot(it, top.serial) {} }
        }
        tag.writeText(id)
    }

    fun uninstall() {
        baseUri()?.let { runCatching { resolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        paths.installedMarker.delete()
        paths.isoUri.delete()
        paths.boot.deleteRecursively()
    }

    companion object {
        fun installedSerial(paths: GamePaths): String = runCatching {
            paths.installedMarker.readLines().first { it.startsWith("version=") }.substringAfter('=')
        }.getOrDefault(KnownVersions.BASE_SERIAL)
        
        fun isBootFile(e: IsoImage.Entry): Boolean {
            val u = e.path.uppercase()
            return u == "SYSTEM.CNF" || Regex("^S[LC][A-Z]{2}_\\d{3}\\.\\d{2}$").matches(u) ||
                u.startsWith("PRG/") || u.startsWith("MODULES/") ||
                (u.startsWith("DATA/") && u.endsWith(".BIN") && e.size <= 2L * 1024 * 1024)
        }

        suspend fun sha256(iso: IsoImage, e: IsoImage.Entry): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteBuffer.allocate(1 shl 20)
            var pos = e.offset
            var left = e.size
            while (left > 0) {
                coroutineContext.ensureActive()
                buf.clear()
                buf.limit(minOf(left, buf.capacity().toLong()).toInt())
                iso.readInto(pos, buf)
                md.update(buf.array(), 0, buf.limit())
                pos += buf.limit()
                left -= buf.limit()
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        
        suspend fun imageSha256(iso: IsoImage, progress: (Int) -> Unit): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteBuffer.allocate(4 shl 20)
            val total = iso.length
            var pos = 0L
            var shown = -1
            while (pos < total) {
                coroutineContext.ensureActive()
                buf.clear()
                buf.limit(minOf(total - pos, buf.capacity().toLong()).toInt())
                iso.readInto(pos, buf)
                md.update(buf.array(), 0, buf.limit())
                pos += buf.limit()
                val percent = (pos * 100 / total).toInt()
                if (percent != shown) {
                    shown = percent
                    progress(percent)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        suspend fun copyOut(iso: IsoImage, offset: Long, size: Long, out: File, buf: ByteBuffer, onBytes: (Long) -> Unit = {}) {
            out.outputStream().channel.use { oc ->
                var pos = offset
                var left = size
                while (left > 0) {
                    coroutineContext.ensureActive()
                    buf.clear()
                    buf.limit(minOf(left, buf.capacity().toLong()).toInt())
                    iso.readInto(pos, buf)
                    buf.flip()
                    val n = buf.limit().toLong()
                    while (buf.hasRemaining()) oc.write(buf)
                    pos += n
                    left -= n
                    onBytes(n)
                }
            }
        }
    }
}
