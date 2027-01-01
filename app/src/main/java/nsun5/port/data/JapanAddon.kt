package nsun5.port.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * The Japanese engine (libnsac2port.so) is not in the APK: it is an optional download. CI writes
 * assets/jp_addon.txt (SHA-256 of the library, then the download address), so only the library built
 * together with this APK is ever installed and loaded.
 */
object JapanAddon {
    private const val ENTRY = "libnsac2port.so"

    private fun info(context: Context): List<String>? = runCatching {
        context.assets.open("jp_addon.txt").bufferedReader().use { it.readLines() }
            .map { it.trim() }.takeIf { it.size >= 2 && it[0].length == 64 }
    }.getOrNull()

    /** False when this build came without a Japanese engine. */
    fun available(context: Context): Boolean = info(context) != null

    fun url(context: Context): String? = info(context)?.get(1)

    // Internal storage: a library cannot be loaded from the shared one.
    private fun dir(context: Context) = File(context.filesDir, "addon/japan")

    fun library(context: Context) = File(dir(context), ENTRY)

    private fun mark(context: Context) = File(dir(context), "sha256")

    /** Installed and made for this APK. An app update with another engine asks for it again. */
    fun ready(context: Context): Boolean {
        val want = info(context)?.get(0) ?: return false
        return library(context).isFile && runCatching { mark(context).readText() }.getOrNull() == want
    }

    /** Installs from the addon zip. Throws when it is not the one made for this APK. */
    fun install(context: Context, zip: InputStream) {
        val want = info(context)?.get(0) ?: throw IOException("APK ini tidak punya addon Jepang")
        dir(context).mkdirs()
        val part = File(dir(context), "$ENTRY.part")
        try {
            ZipInputStream(zip).use { z ->
                while (true) {
                    val e = z.nextEntry ?: throw IOException("Bukan file addon Jepang")
                    if (e.name == ENTRY) break
                }
                val sha = MessageDigest.getInstance("SHA-256")
                part.delete()
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = z.read(buf)
                        if (n < 0) break
                        sha.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                val got = sha.digest().joinToString("") { "%02x".format(it) }
                if (got != want) throw IOException("Addon tidak cocok dengan versi app ini. Pakai addon dari rilis yang sama dengan APK.")
            }
            delete(context)
            dir(context).mkdirs()
            if (!part.setReadOnly() || !part.renameTo(library(context))) throw IOException("Addon tidak bisa disimpan")
            mark(context).writeText(want)
        } finally {
            part.delete()
        }
    }

    fun delete(context: Context) {
        mark(context).delete()
        library(context).delete()
    }
}
