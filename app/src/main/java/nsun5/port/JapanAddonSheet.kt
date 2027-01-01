package nsun5.port

import android.app.Activity
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nsun5.port.data.DiscLibrary
import nsun5.port.data.JapanAddon
import nsun5.port.data.Net
import java.io.File

/** Asks for the Japanese addon: download it, or install a zip already on the phone. */
internal object JapanAddonSheet {
    fun show(a: Activity, pick: ((Uri) -> Unit) -> Unit, onInstalled: () -> Unit) {
        fun t(id: String, en: String) = Rxl.tr(a, id, en)
        if (!JapanAddon.available(a)) {
            Rxl.sheet(a, t("Addon Jepang", "Japanese addon"), t("Build ini tidak menyertakan addon Jepang.", "This build has no Japanese addon."), null, "OK", Rxl.ORANGE, null, {}, true) {}
            return
        }
        val fromFile = Rxl.text(a, t("Pasang dari file .zip", "Install from a .zip file"), 13f, Rxl.ORANGE, 700)
        fromFile.setPadding(0, 0, 0, (14 * a.resources.displayMetrics.density).toInt())
        val dialog = Rxl.sheet(
            a, t("Addon Jepang", "Japanese addon"),
            t("Dibutuhkan untuk memainkan disc Jepang.", "Needed to play the Japanese disc."),
            fromFile, "Download", Rxl.ORANGE, t("Nanti", "Later"), {}, true,
        ) {
            run(a, t("Mengunduh addon", "Downloading the addon"), onInstalled) { progress ->
                val zip = File(a.cacheDir, "jp_addon.zip")
                try {
                    Net.download(JapanAddon.url(a)!!, zip) { done, total ->
                        progress(if (total > 0) "${done * 100 / total}%" else "${done shr 20} MB")
                    }
                    progress(t("Memasang...", "Installing..."))
                    withContext(Dispatchers.IO) { zip.inputStream().use { JapanAddon.install(a, it) } }
                } finally {
                    zip.delete()
                }
            }
        }
        fromFile.setOnClickListener {
            dialog.dismiss()
            pick { uri ->
                run(a, t("Memasang addon", "Installing the addon"), onInstalled) {
                    withContext(Dispatchers.IO) {
                        val input = a.contentResolver.openInputStream(uri) ?: error("File tidak bisa dibuka")
                        input.use { JapanAddon.install(a, it) }
                    }
                }
            }
        }
    }

    private fun run(a: Activity, title: String, onInstalled: () -> Unit, work: suspend CoroutineScope.((String) -> Unit) -> Unit) {
        val status = Rxl.text(a, "...", 14f, Rxl.DIM)
        var job: Job? = null
        val dialog = Rxl.sheet(a, title, "", status, null, Rxl.ORANGE, Rxl.tr(a, "Batal", "Cancel"), { job?.cancel() }, false) {}
        job = MainScope().launch {
            val result = runCatching { work { text -> a.runOnUiThread { status.text = text } } }
            if (a.isDestroyed) return@launch
            val cancelled = result.exceptionOrNull() is kotlinx.coroutines.CancellationException
            dialog.dismiss()
            if (result.isSuccess) {
                DiscLibrary.jpEngine = true
                onInstalled()
            } else if (!cancelled) {
                Rxl.sheet(a, Rxl.tr(a, "Addon gagal dipasang", "The addon was not installed"), result.exceptionOrNull()?.message.orEmpty(), null, "OK", Rxl.ORANGE, null, {}, true) {}
            }
        }
    }
}
