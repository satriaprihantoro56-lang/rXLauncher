package com.rxlabs.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.view.Gravity
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

internal object Updater {
    private const val ACTION = "com.rxlabs.app.UPDATE_DONE"
    @Volatile private var busy = false

    private class Release(val version: String, val notes: String, val url: String, val size: Long)

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").split('.', '-').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }

    private fun newer(remote: String, local: String): Boolean {
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun fetch(repo: String): Release? {
        val c = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode != 200) return null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val assets = j.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (name.endsWith(".apk") && !name.contains("debug")) {
                    return Release(j.optString("tag_name"), j.optString("body"), a.optString("browser_download_url"), a.optLong("size"))
                }
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    fun check(act: MainActivity, silent: Boolean) {
        val repo = act.getString(R.string.update_repo)
        if (busy || repo.isEmpty() || repo.startsWith("OWNER/")) {
            if (!silent) act.toast(act.t("Repo update belum diatur (strings.xml: update_repo)", "Update repo not set (strings.xml: update_repo)"))
            return
        }
        busy = true
        Thread {
            var rel: Release? = null
            try {
                rel = fetch(repo)
            } catch (_: Throwable) {
            }
            busy = false
            val cur = try {
                act.packageManager.getPackageInfo(act.packageName, 0).versionName ?: "0"
            } catch (_: Throwable) {
                "0"
            }
            act.runOnUiThread {
                val r = rel
                when {
                    r == null -> if (!silent) act.toast(act.t("Tidak bisa memeriksa update", "Could not check for updates"))
                    newer(r.version, cur) -> prompt(act, r, cur)
                    !silent -> act.toast(act.t("Sudah versi terbaru ($cur)", "You are up to date ($cur)"))
                }
            }
        }.start()
    }

    private fun size(b: Long): String = if (b <= 0) "" else String.format(Locale.US, "%.1f MB", b / 1048576.0)

    private fun prompt(act: MainActivity, r: Release, cur: String) {
        val card = act.glassCard()
        val head = act.text(act.t("Update tersedia", "Update available"), 18, MainActivity.TEXT)
        head.typeface = act.font(2)
        card.addView(head)
        val sub = act.text("$cur  →  ${r.version.removePrefix("v")}" + (if (r.size > 0) "  ·  ${size(r.size)}" else ""), 13, MainActivity.DIM)
        sub.setPadding(0, act.dp(4), 0, act.dp(12))
        card.addView(sub)
        if (r.notes.isNotBlank()) {
            val n = act.text(r.notes.trim().take(500), 13, MainActivity.TEXT)
            n.setPadding(0, 0, 0, act.dp(16))
            card.addView(n)
        }
        val row = act.box(LinearLayout.HORIZONTAL)
        row.gravity = Gravity.CENTER
        lateinit var dlg: android.app.Dialog
        val later = act.pillButton(act.t("Nanti", "Later"), false) { dlg.dismiss() }
        val go = act.pillButton(act.t("Unduh", "Download"), true) { dlg.dismiss(); download(act, r) }
        row.addView(later, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = act.dp(8) })
        row.addView(go, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row)
        dlg = act.showSheet(card, 340, true)
    }

    private fun download(act: MainActivity, r: Release) {
        var cancelled = false
        val ov = Overlay(act, act.t("Mengunduh update", "Downloading update")) { cancelled = true }
        ov.show()
        Thread {
            val out = File(act.cacheDir, "update.apk")
            var ok = false
            try {
                val c = URL(r.url).openConnection() as HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 15000
                c.instanceFollowRedirects = true
                val total = if (c.contentLengthLong > 0) c.contentLengthLong else r.size
                c.inputStream.use { ins ->
                    FileOutputStream(out).use { os ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = 0L
                        while (!cancelled) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - last > 120) {
                                last = now
                                ov.update(r.version.removePrefix("v"), if (total > 0) done.toFloat() / total else -1f, "${size(done)} / ${size(total)}")
                            }
                        }
                        ok = !cancelled && (total <= 0 || done >= total)
                    }
                }
                c.disconnect()
            } catch (_: Throwable) {
                ok = false
            }
            ov.close()
            act.runOnUiThread {
                if (ok) install(act, out) else if (!cancelled) act.toast(act.t("Unduhan gagal", "Download failed"))
            }
        }.start()
    }

    private fun install(act: MainActivity, apk: File) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            act.toast(act.t("Izinkan install dari rXL lalu coba lagi", "Allow installs from rXL, then try again"))
            act.startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + act.packageName))
            )
            return
        }
        val installer = act.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            apk.inputStream().use { ins -> s.openWrite("update", 0, apk.length()).use { os -> ins.copyTo(os); s.fsync(os) } }
            val recv = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
                    if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        val confirm = i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } else {
                        try {
                            c.unregisterReceiver(this)
                        } catch (_: Throwable) {
                        }
                        if (st != PackageInstaller.STATUS_SUCCESS) {
                            act.toast(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                        }
                    }
                }
            }
            ContextCompat.registerReceiver(act, recv, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            val pi = PendingIntent.getBroadcast(
                act, id, Intent(ACTION).setPackage(act.packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            s.commit(pi.intentSender)
        }
    }
}
