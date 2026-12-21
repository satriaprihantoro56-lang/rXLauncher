package nsun5.port

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Updater {
    private const val RELEASES_API = "https://api.github.com/repos/satriaprihantoro56-lang/rXLauncher/releases/latest"

    fun currentVersion(act: MainActivity): String =
        try {
            act.packageManager.getPackageInfo(act.packageName, 0).versionName ?: BuildInfo.VERSION_NAME
        } catch (_: Throwable) {
            BuildInfo.VERSION_NAME
        }

    fun check(act: MainActivity, manual: Boolean) {
        if (manual) {
            Toast.makeText(
                act,
                act.t("Memeriksa update...", "Checking for updates..."),
                Toast.LENGTH_SHORT
            ).show()
        }
        Thread {
            try {
                val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "NSUN5/${BuildInfo.VERSION_NAME}")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    if (manual) {
                        act.runOnUiThread {
                            AlertDialog.Builder(act)
                                .setTitle(act.t("Update", "Update"))
                                .setMessage(
                                    act.t(
                                        "Versi terpasang: ${currentVersion(act)}\nTidak ada update tersedia saat ini.",
                                        "Installed version: ${currentVersion(act)}\nNo updates available right now."
                                    )
                                )
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").removePrefix("v").trim()
                val htmlUrl = json.optString("html_url", "")
                val cur = currentVersion(act)
                act.runOnUiThread {
                    if (tag.isNotEmpty() && isNewer(tag, cur)) {
                        AlertDialog.Builder(act)
                            .setTitle(act.t("Update Tersedia: v$tag", "Update Available: v$tag"))
                            .setMessage(
                                act.t(
                                    "Versi terpasang: v$cur\nVersi terbaru: v$tag",
                                    "Installed: v$cur\nLatest: v$tag"
                                )
                            )
                            .setPositiveButton(act.t("Unduh", "Download")) { _, _ ->
                                if (htmlUrl.isNotEmpty()) {
                                    act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl)))
                                }
                            }
                            .setNegativeButton(act.t("Nanti", "Later"), null)
                            .show()
                    } else if (manual) {
                        AlertDialog.Builder(act)
                            .setTitle(act.t("Sudah Terbaru", "Up to Date"))
                            .setMessage(
                                act.t(
                                    "Versi terpasang: v$cur",
                                    "Installed version: v$cur"
                                )
                            )
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            } catch (_: Throwable) {
                if (manual) {
                    act.runOnUiThread {
                        Toast.makeText(
                            act,
                            act.t(
                                "Gagal memeriksa update. Versi: v${currentVersion(act)}",
                                "Update check failed. Version: v${currentVersion(act)}"
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }.start()
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.').map { it.toIntOrNull() ?: 0 }
        val n = maxOf(r.size, l.size)
        for (i in 0 until n) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }
}
