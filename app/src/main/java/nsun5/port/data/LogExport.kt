package nsun5.port.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class LogExport(private val context: Context, private val paths: GamePaths) {

    fun build(): String = buildString {
        val pm = context.packageManager
        val version = runCatching { pm.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        appendLine("NSUN5 log  ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())}")
        appendLine("app ${context.packageName} $version")
        appendLine("device ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) appendLine("SoC ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
        appendLine("hardware ${Build.HARDWARE}, board ${Build.BOARD}, ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
        val mem = android.app.ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mem)
        appendLine("memory ${mem.totalMem / (1024 * 1024)} MB")
        appendLine("game data: " + (runCatching { paths.installedMarker.readText().replace('\n', ' ') }.getOrNull() ?: "not installed"))
        appendLine()
        appendLine("===== app_activity.txt (what the app did: installs, packs, mods, drivers, updates, errors) =====")
        val activity = ActivityLog.tail(1500)
        if (activity.isEmpty()) appendLine("(empty)") else activity.forEach { appendLine(it) }
        appendLine()
        appendLine("===== the game folder =====")
        runCatching {
            (paths.root.listFiles().orEmpty().toList() + paths.sys.listFiles().orEmpty().toList()).sortedBy { it.name }.forEach { f ->
                if (f.isDirectory) {
                    val all = f.walkTopDown().filter { it.isFile }.toList()
                    appendLine("${f.name}/  ${all.size} files, ${all.sumOf { it.length() } / (1024 * 1024)} MB")
                    if (f.name == "textures" || f.name == "textures_off" || f.name == "mod" || f.name == "disc" || f.name == "sistem" || f.name == "cache") {
                        f.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { appendLine("    ${it.name}/") }
                    }
                } else {
                    appendLine("${f.name}  ${f.length()} bytes")
                }
            }
        }.onFailure { appendLine("(could not be listed: ${it.message})") }
        for (name in listOf("nsun5.cfg", "mod_aktif.txt", "hl_env.txt", "gpu_name.txt")) {
            val f = File(if (name == "nsun5.cfg") paths.root else paths.sys, name)
            if (f.exists()) {
                appendLine("--- $name")
                runCatching { f.readLines().take(200).forEach { appendLine(it) } }
            }
        }
        appendLine()
        appendLine("===== nsun5_boot.txt (direct boot trace) =====")
        val boot = File(paths.sys, "nsun5_boot.txt")
        if (boot.exists()) {
            append(headAndTail(boot, headBytes = 16_384, tailBytes = 65_536))
        } else {
            appendLine("(none: GameActivity has not run yet)")
        }
        appendLine()
        appendLine("===== nsun5.log (the game's last run) =====")
        val log = paths.log
        if (log.exists()) {
            appendLine("(file size: ${log.length()} bytes)")
            append(headAndTail(log, headBytes = 24_576, tailBytes = 196_608))
        } else {
            appendLine("(none: the game has not been started yet)")
        }
        for ((name, label) in listOf("nsun5_log.1.txt" to "the run before", "nsun5_log.2.txt" to "two runs before")) {
            val f = File(paths.sys, name)
            if (!f.exists()) continue
            appendLine()
            appendLine("===== $name ($label, ${f.length()} bytes, ${java.text.DateFormat.getDateTimeInstance().format(Date(f.lastModified()))}) =====")
            append(headAndTail(f, headBytes = 8_192, tailBytes = 65_536))
        }
        File(paths.sys, "vucensus").listFiles()?.filter { it.name.endsWith(".bin") }?.sortedBy { it.name }?.take(128)?.forEach { f ->
            appendLine()
            appendLine("===== vucensus/${f.name} (${f.length()} bytes, base64 of gzip) =====")
            runCatching {
                val packed = java.io.ByteArrayOutputStream()
                java.util.zip.GZIPOutputStream(packed).use { it.write(f.readBytes()) }
                appendLine(android.util.Base64.encodeToString(packed.toByteArray(), android.util.Base64.DEFAULT))
            }.onFailure { appendLine("(could not be read: ${it.message})") }
        }
        appendLine()
        appendLine("===== logcat (this app) =====")
        append(logcat("main,system,crash", 4000))
    }

    private fun headAndTail(file: File, headBytes: Int, tailBytes: Int): String = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len <= headBytes + tailBytes) {
                val buf = ByteArray(len.toInt())
                raf.readFully(buf)
                return@use String(buf, Charsets.UTF_8) + "\n"
            }
            val head = ByteArray(headBytes)
            raf.seek(0)
            raf.readFully(head)
            val tail = ByteArray(tailBytes)
            raf.seek(len - tailBytes)
            raf.readFully(tail)
            val skipped = len - headBytes - tailBytes
            buildString(headBytes + tailBytes + 128) {
                append(String(head, Charsets.UTF_8))
                appendLine("\n... ($skipped bytes skipped in middle) ...\n")
                append(String(tail, Charsets.UTF_8))
                appendLine()
            }
        }
    }.getOrElse { "(could not read ${file.name}: ${it.message})\n" }

    private fun logcat(buffers: String, lines: Int): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", buffers, "-t", lines.toString())
            .redirectErrorStream(true)
            .start()
        val sb = StringBuilder()
        val reader = Thread {
            runCatching {
                p.inputStream.bufferedReader().useLines { seq ->
                    for (line in seq) {
                        if (sb.length > 200_000) {
                            sb.appendLine("(logcat truncated at 200 KB)")
                            break
                        }
                        sb.appendLine(line)
                    }
                }
            }
        }
        reader.start()
        val done = p.waitFor(3, TimeUnit.SECONDS)
        if (!done) {
            p.destroyForcibly()
            sb.appendLine("(logcat timed out after 3s)")
        }
        reader.join(500)
        sb.toString()
    }.getOrElse { "(logcat could not be read: ${it.message})\n" }

    /** Copies the PGO recordings (<game folder>/pgo, only a recording build writes them) to Download/nsun5log. */
    fun saveProfiles(): Int {
        val files = File(paths.sys, "pgo").listFiles()?.filter { it.name.endsWith(".profraw") && it.length() > 0 }
            ?: return 0
        val resolver = context.contentResolver
        // The three longest runs hold the most play; more only makes the push bigger.
        val picked = files.sortedByDescending { it.length() }.take(3)
        for (file in picked) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/nsun5log")
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("folder Download tidak tersedia")
            val os = resolver.openOutputStream(uri, "w")
                ?: throw IllegalStateException("profil tidak bisa ditulis")
            os.use { out -> file.inputStream().use { it.copyTo(out) } }
        }
        return picked.size
    }

    fun saveToDownloads(): String {
        val bytes = build().toByteArray(Charsets.UTF_8)
        val name = "nsun5.log"
        val relPath = "${Environment.DIRECTORY_DOWNLOADS}/"
        val resolver = context.contentResolver
        // Remove previous nsun5.log so MediaStore never creates duplicates like "nsun5 (1).log".
        runCatching {
            resolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(name, relPath),
            )
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, relPath)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("folder Download tidak tersedia")
        val os = resolver.openOutputStream(uri, "wt")
            ?: resolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("file log tidak bisa ditulis")
        os.use { it.write(bytes) }
        return name
    }
}
