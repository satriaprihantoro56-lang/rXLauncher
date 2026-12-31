package nsun5.port.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import nsun5.port.R
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Properties
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class FileMod(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val files: Int,
    val bytes: Long,
    val dir: File,
    val changesCode: Boolean = false,
    val known: Boolean = false,
    val pack: Boolean = true,
    val boot: String = "",
    val baseCode: Boolean = false,
    val needsBaseSave: Boolean = false,
    val language: String = "",
)

class Mods(private val context: Context, private val paths: GamePaths, private val resolver: ContentResolver) {

    class Stop(message: String) : Exception(message)

    private val stateFile get() = File(paths.modLibrary, "mods.txt")

    fun listMods(): List<FileMod> {
        val dirs = paths.modLibrary.listFiles { f -> f.isDirectory && !f.name.startsWith("_") }.orEmpty().associateBy { it.name }
        val state = readState()
        val ordered = state.map { it.first }.filter { it in dirs } + dirs.keys.filter { k -> state.none { it.first == k } }.sorted()
        return ordered.map { id ->
            val d = dirs.getValue(id)
            val p = Properties().apply { runCatching { File(d, "mod.properties").inputStream().use { load(it) } } }
            FileMod(
                id = id,
                name = p.getProperty("name", id),
                enabled = state.firstOrNull { it.first == id }?.second ?: false,
                files = p.getProperty("files")?.toIntOrNull() ?: File(d, "disc").countFiles(),
                bytes = p.getProperty("bytes")?.toLongOrNull() ?: File(d, "disc").sizeDeep(),
                dir = d,
                changesCode = KnownVersions.MODS.firstOrNull { it.id == id }?.changesCode ?: (p.getProperty("code") == "1"),
                known = p.getProperty("known") == "1",
                pack = nsun5.port.engine.EngineBridge.run { has(context, forCpu(packOf(id))) } ||
                    (KnownVersions.MODS.firstOrNull { it.id == id }?.pack ?: (p.getProperty("code") != "1")),
                boot = p.getProperty("boot", ""),
                baseCode = KnownVersions.MODS.firstOrNull { it.id == id }?.baseCode ?: false,
                language = KnownVersions.MODS.firstOrNull { it.id == id }?.language.orEmpty(),
                needsBaseSave = KnownVersions.MODS.firstOrNull { it.id == id }?.cardFolder.orEmpty().let { folder ->
                    folder.isNotEmpty() && !ModSaves.hasGame(File(paths.saves, folder)) &&
                        !ModSaves.hasGame(File(paths.saves, ModSaves.BASE_FOLDER))
                },
            )
        }
    }

    private fun readState(): List<Pair<String, Boolean>> =
        if (!stateFile.exists()) emptyList()
        else stateFile.readLines().mapNotNull { l ->
            val bar = l.indexOf('|')
            if (bar < 1) null else l.substring(bar + 1) to (l.substring(0, bar) == "1")
        }

    private fun writeState(mods: List<FileMod>) {
        stateFile.writeText(mods.joinToString("\n", postfix = "\n") { "${if (it.enabled) 1 else 0}|${it.id}" })
        apply(mods)
    }

    
    private fun apply(mods: List<FileMod>) {
        paths.activeMods.writeText(mods.filter { it.enabled }.joinToString("\n", postfix = "\n") { "mod/${it.id}/disc" })
    }

    
    suspend fun setEnabled(mod: FileMod, enabled: Boolean) = withContext(Dispatchers.IO) {
        writeState(listMods().map {
            when {
                it.id == mod.id -> it.copy(enabled = enabled)
                enabled && mod.changesCode && it.changesCode -> it.copy(enabled = false)
                else -> it
            }
        })
    }

    suspend fun move(mod: FileMod, delta: Int) = withContext(Dispatchers.IO) {
        val list = listMods().toMutableList()
        val i = list.indexOfFirst { it.id == mod.id }
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i < 0 || i == j) return@withContext
        list.add(j, list.removeAt(i))
        writeState(list)
    }

    suspend fun delete(mod: FileMod) = withContext(Dispatchers.IO) {
        mod.dir.deleteRecursively()
        writeState(listMods())
    }

    
    suspend fun importIso(uri: Uri, base: IsoImage, onProgress: (String) -> Unit): FileMod = withContext(Dispatchers.IO) {
        val pfd = resolver.openFileDescriptor(uri, "r") ?: throw Stop(context.getString(R.string.err_open_file))
        pfd.use {
            val iso = try {
                IsoImage(FileInputStream(pfd.fileDescriptor).channel)
            } catch (e: IOException) {
                throw Stop(context.getString(R.string.err_not_iso))
            }
            iso.use { importFrom(iso, base, onProgress) }
        }
    }

    private suspend fun importFrom(iso: IsoImage, base: IsoImage, onProgress: (String) -> Unit): FileMod {
        val boot = bootName(iso) ?: throw Stop(context.getString(R.string.err_not_ps2))
        val elf = iso.find(boot) ?: throw Stop(context.getString(R.string.err_not_ps2))
        onProgress(context.getString(R.string.detail_checksums))
        val elfSha = GameDataInstaller.sha256(iso, elf)
        // The base decides the region. Japanese mods often name their program SLES_556.05.
        val japan = bootName(base).equals(KnownVersions.JP_ELF, ignoreCase = true)
        val modJapan = boot.equals(KnownVersions.JP_ELF, ignoreCase = true) ||
            (elf.size == KnownVersions.JP_ELF_SIZE && iso.find("PRG/TEXTENG.BIN") == null)
        if (modJapan && !japan) throw Stop("Ini mod disc Jepang. Pilih dulu disc Jepang asli sebagai disc teratas.")
        if (japan && !modJapan) throw Stop("Ini bukan mod disc Jepang. Pilih dulu disc Eropa asli sebagai disc teratas.")
        if (japan) {
            for ((path, want) in KnownVersions.JP_FILES) {
                val e = base.find(path)
                if (e == null || GameDataInstaller.sha256(base, e) != want)
                    throw Stop("Disc dasar Jepang bukan yang asli ($path beda). Import disc Jepang asli dulu.")
            }
        }
        val baseElf = if (japan) KnownVersions.JP_ELF else KnownVersions.BASE_ELF
        val baseElfSha = if (japan) KnownVersions.JP_FILES.getValue(KnownVersions.JP_ELF) else KnownVersions.BASE_ELF_SHA256
        val known = KnownVersions.modByElf(elfSha)
        val isoSha = GameDataInstaller.imageSha256(iso) { percent ->
            onProgress(context.getString(R.string.detail_image_checksum, percent))
        }
        val isoVariant = known != null && known.isoSha256.isNotEmpty() && isoSha !in known.isoSha256
        val id = known?.id ?: "mod-${isoSha.take(12)}"
        val dir = File(paths.modLibrary, id)
        val disc = File(dir, "disc")
        dir.deleteRecursively()
        disc.mkdirs()

        val total = iso.files.sumOf { it.size }.coerceAtLeast(1)
        var seen = 0L
        var files = 0
        var bytes = 0L
        var code = elfSha != baseElfSha || (!japan && !boot.equals(baseElf, ignoreCase = true))
        val buf = ByteBuffer.allocateDirect(1 shl 20)
        try {
            for (f in iso.files) {
                coroutineContext.ensureActive()
                // the Japanese engine opens SLPS_258.37, whatever the mod named its program
                val path = if (japan && f.path.equals(boot, ignoreCase = true)) KnownVersions.JP_ELF else f.path.uppercase()
                val b = base.find(path)
                val same = b != null && b.size == f.size && sameBytes(iso, f, base, b) { n ->
                    seen += n
                    onProgress(context.getString(R.string.detail_compare, (seen * 100 / total).toInt(), f.path))
                }
                if (b == null || b.size != f.size) seen += f.size
                if (same) continue
                val out = File(disc, path)
                out.parentFile?.mkdirs()
                GameDataInstaller.copyOut(iso, f.offset, f.size, out, buf)
                if (out.length() != f.size) throw Stop(context.getString(R.string.err_copy_short, f.path))
                files++
                bytes += f.size
                if (f.path.uppercase().startsWith("PRG/")) code = true
                onProgress(context.getString(R.string.detail_compare, (seen * 100 / total).toInt(), f.path))
            }
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
        if (files == 0) {
            dir.deleteRecursively()
            throw Stop(context.getString(R.string.err_mod_is_base))
        }
        val p = Properties()
        p["name"] = known?.name ?: context.getString(R.string.mod_unknown_name, boot)
        p["boot"] = if (japan) KnownVersions.JP_ELF else boot
        if (japan) p["region"] = "jp"
        p["elf_sha256"] = elfSha
        p["iso_sha256"] = isoSha
        p["files"] = files.toString()
        p["bytes"] = bytes.toString()
        p["code"] = if (code) "1" else "0"
        p["known"] = if (known != null) "1" else "0"
        if (isoVariant) p["iso_variant"] = "1"
        File(dir, "mod.properties").outputStream().use { p.store(it, "NSUN5 mod") }
        val mod = listMods().first { it.id == id }
        setEnabled(mod, true)
        return listMods().first { it.id == id }
    }

    private suspend fun sameBytes(a: IsoImage, fa: IsoImage.Entry, b: IsoImage, fb: IsoImage.Entry, onBytes: (Long) -> Unit): Boolean {
        if (fa.size != fb.size) return false
        if (fa.offset == fb.offset && a === b) return true
        val ba = ByteBuffer.allocate(1 shl 20)
        val bb = ByteBuffer.allocate(1 shl 20)
        var pos = 0L
        while (pos < fa.size) {
            coroutineContext.ensureActive()
            val n = minOf(fa.size - pos, ba.capacity().toLong()).toInt()
            ba.clear(); ba.limit(n); a.readInto(fa.offset + pos, ba)
            bb.clear(); bb.limit(n); b.readInto(fb.offset + pos, bb)
            ba.flip(); bb.flip()
            if (ba != bb) {
                onBytes(fa.size - pos)
                return false
            }
            pos += n
            onBytes(n.toLong())
        }
        return true
    }

    private fun bootName(iso: IsoImage): String? {
        val cnf = iso.find("SYSTEM.CNF") ?: return null
        val text = String(iso.read(cnf.offset, cnf.size.toInt().coerceAtMost(4096)), Charsets.ISO_8859_1)
        val line = text.lines().firstOrNull { it.trim().startsWith("BOOT2", ignoreCase = true) } ?: return null
        return line.substringAfter('=').trim().substringAfterLast('\\').substringBefore(';').trim().ifEmpty { null }
    }

    companion object {
        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s ->
                val b = ByteArray(1 shl 16)
                while (true) {
                    val n = s.read(b)
                    if (n < 0) break
                    md.update(b, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
