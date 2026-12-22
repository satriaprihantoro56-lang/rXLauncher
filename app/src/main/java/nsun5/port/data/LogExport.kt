package nsun5.port.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * One text file for a bug report, saved in Downloads: the device, the game's own log of its last run (bt3_log.txt,
 * with a crash report when it crashed) and the app's log from the system (logcat: the app may read its own lines,
 * the launcher's and the game's, which run as the same app; the crash buffer has the system's report of a crash).
 */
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
            paths.root.listFiles()?.sortedBy { it.name }?.forEach { f ->
                if (f.isDirectory) {
                    val all = f.walkTopDown().filter { it.isFile }.toList()
                    appendLine("${f.name}/  ${all.size} files, ${all.sumOf { it.length() } / (1024 * 1024)} MB")
                    if (f.name == "textures" || f.name == "textures_off" || f.name == "modlib") {
                        f.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { appendLine("    ${it.name}/") }
                    }
                } else {
                    appendLine("${f.name}  ${f.length()} bytes")
                }
            }
        }.onFailure { appendLine("(could not be listed: ${it.message})") }
        for (name in listOf("un5_settings.txt", "un5_mods.txt", "hl_env.txt", "gpu_name.txt")) {
            val f = File(paths.root, name)
            if (f.exists()) {
                appendLine("--- $name")
                runCatching { f.readLines().take(200).forEach { appendLine(it) } }
            }
        }
        appendLine()
        appendLine("===== un5_boot.txt (direct boot trace) =====")
        val boot = File(paths.root, "un5_boot.txt")
        if (boot.exists()) {
            append(headAndTail(boot, headBytes = 16_384, tailBytes = 65_536))
        } else {
            appendLine("(none: GameActivity has not run yet)")
        }
        appendLine()
        appendLine("===== un5_log.txt (the game's last run) =====")
        val log = File(paths.root, "un5_log.txt")
        if (log.exists()) {
            appendLine("(file size: ${log.length()} bytes)")
            append(headAndTail(log, headBytes = 24_576, tailBytes = 196_608))
        } else {
            appendLine("(none: the game has not been started yet)")
        }
        for ((name, label) in listOf("un5_log.1.txt" to "the run before", "un5_log.2.txt" to "two runs before")) {
            val f = File(paths.root, name)
            if (!f.exists()) continue
            appendLine()
            appendLine("===== $name ($label, ${f.length()} bytes, ${java.text.DateFormat.getDateTimeInstance().format(Date(f.lastModified()))}) =====")
            append(headAndTail(f, headBytes = 8_192, tailBytes = 65_536))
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

    /** Writes the report to Downloads; returns its address (for sharing) and its name. */
    fun saveToDownloads(): Triple<Uri, String, Int> {
        // Build content BEFORE inserting MediaStore entry so we never leave a 0 KB file.
        val bytes = build().toByteArray(Charsets.UTF_8)
        val name = "nsun5.log"
        val resolver = context.contentResolver
        runCatching {
            val sel = "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            resolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                sel,
                arrayOf(name, "${Environment.DIRECTORY_DOWNLOADS}%")
            )
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Downloads is not available")
        val os = resolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("Cannot open Download/$name for writing")
        os.use {
            it.write(bytes)
            it.flush()
        }
        return Triple(uri, name, bytes.size)
    }
}
