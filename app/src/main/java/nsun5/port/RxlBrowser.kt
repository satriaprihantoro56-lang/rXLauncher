package nsun5.port

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.util.Locale

/** Pemilih file bawaan aplikasi (seperti browser rXL), tanpa membuka file manager HP. */
internal object RxlBrowser {
    fun open(a: Activity, title: String, exts: Set<String>, onPick: (File) -> Unit) {
        val home = Environment.getExternalStorageDirectory()
        val pref = a.getSharedPreferences("nsun5_prefs", Context.MODE_PRIVATE)
        val download = File(home, "Download")
        var dir = File(pref.getString("browseDir", "") ?: "")
        if (!dir.isDirectory) dir = if (download.isDirectory) download else home

        lateinit var screen: RxlScreen
        lateinit var render: () -> Unit

        fun go(f: File) {
            dir = f
            pref.edit().putString("browseDir", f.path).apply()
            render()
            screen.scrollTop()
        }

        screen = RxlScreen(a, "NSUN5  ·  BROWSER", title) {
            val parent = dir.parentFile
            if (allowed(a) && dir != home && parent != null && dir.path.startsWith(home.path)) {
                go(parent)
                true
            } else false
        }

        screen.actions.addView(Rxl.pill(a, Rxl.tr(a, "Penyimpanan", "Storage")) { go(home) })
        screen.actions.addView(
            Rxl.pill(a, "Download") { go(download) },
            android.widget.LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Rxl.dp(a, 8) },
        )

        render = {
            val body = screen.body
            body.removeAllViews()
            val rel = dir.path.removePrefix(home.path)
            screen.subtitle.text = Rxl.tr(a, "Penyimpanan Internal", "Internal Storage") + rel.replace("/", " / ")
            if (!allowed(a)) {
                val g = Rxl.group(a, body)
                Rxl.row(
                    a, g, "folder",
                    Rxl.tr(a, "Izinkan akses file", "Allow file access"),
                    Rxl.tr(a, "Ketuk, aktifkan izinnya, lalu kembali ke sini", "Tap, enable the permission, then come back"),
                ) { request(a) }
            } else {
                val all = dir.listFiles()
                val items = all.orEmpty()
                    .filter { !it.name.startsWith(".") && (it.isDirectory || it.extension.lowercase(Locale.ROOT) in exts) }
                    .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
                if (items.isEmpty()) {
                    val msg = if (all == null) {
                        Rxl.tr(a, "Folder ini tidak bisa dibaca", "This folder can't be read")
                    } else {
                        Rxl.tr(a, "Tidak ada file ", "No files: ") + exts.joinToString { ".$it" }
                    }
                    body.addView(Rxl.text(a, msg, 14f, Rxl.DIM).apply { setPadding(Rxl.dp(a, 8), Rxl.dp(a, 24), 0, 0) })
                } else {
                    val g = Rxl.group(a, body)
                    for (f in items) {
                        val icon = when {
                            f.isDirectory -> "folder"
                            f.extension.equals("iso", true) -> "play"
                            else -> "plus"
                        }
                        val info = if (f.isDirectory) Rxl.tr(a, "Folder", "Folder") else size(f.length())
                        Rxl.row(a, g, icon, f.name, info) {
                            if (f.isDirectory) go(f) else {
                                screen.close()
                                onPick(f)
                            }
                        }
                    }
                }
            }
        }

        var had = allowed(a)
        screen.onFocus {
            if (had != allowed(a)) {
                had = allowed(a)
                render()
            }
        }
        render()
        screen.show()
    }

    fun size(n: Long): String =
        if (n >= 1L shl 30) String.format(Locale.US, "%.2f GB", n / 1073741824.0)
        else String.format(Locale.US, "%.1f MB", n / 1048576.0)

    private fun allowed(a: Activity): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else a.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun request(a: Activity) {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                a.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${a.packageName}"))
                )
            }.onFailure {
                runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
        } else {
            a.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 77)
        }
    }
}
