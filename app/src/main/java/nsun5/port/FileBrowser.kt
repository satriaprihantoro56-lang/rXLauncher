package nsun5.port

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale

/**
 * The app's own file picker. It is a dialog, so the game's surface stays alive while picking.
 * [extensions] are lower case without the dot; empty shows every file.
 */
internal class FileBrowser(
    private val a: Activity,
    private val title: String,
    private val extensions: Set<String>,
    private val systemPicker: () -> Unit,
    private val onPick: (Uri) -> Unit,
) {
    private val storage: File = Environment.getExternalStorageDirectory()
    private val download = File(storage, Environment.DIRECTORY_DOWNLOADS)
    private val appDir: File? = a.getExternalFilesDir(null)

    private val prefs = a.getSharedPreferences("nsun5_prefs", Activity.MODE_PRIVATE)
    private var dir: File = prefs.getString("browse_dir", null)?.let(::File)?.takeIf { it.isDirectory } ?: download
    private var chosen: File? = null

    private val dialog = Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen)
    private val list = Rxl.column(a)
    private val path = Rxl.text(a, "", 12f, Rxl.DIM)
    private val footer = Rxl.text(a, "", 11f, Rxl.DIM)
    private val scroll = ScrollView(a)
    private lateinit var select: TextView

    private fun t(id: String, en: String) = Rxl.tr(a, id, en)
    private fun dp(v: Int) = Rxl.dp(a, v)

    private fun allowed(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else a.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun askAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                a.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${a.packageName}")))
            }.onFailure {
                runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
        } else {
            a.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 4102)
        }
    }

    fun show() {
        dialog.window?.attributes?.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val page = Rxl.column(a)
        page.setPadding(dp(30), dp(14), dp(30), dp(12))

        val head = Rxl.line(a)
        head.addView(Rxl.iconButton(a, "back") { up() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        val names = Rxl.column(a)
        names.setPadding(dp(14), 0, 0, 0)
        names.addView(Rxl.text(a, title, 18f, Rxl.TEXT, 700))
        names.addView(path)
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Rxl.iconButton(a, "close") { dialog.dismiss() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        page.addView(head)

        val chips = Rxl.line(a)
        fun chip(label: String, to: File) =
            chips.addView(Rxl.pill(a, label) { open(to) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        chip("Storage", storage)
        chip("Download", download)
        appDir?.let { chip("NSUN5", it) }
        page.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(8) })

        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(list)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = Rxl.line(a)
        bottom.addView(footer, LinearLayout.LayoutParams(0, -2, 1f))
        select = Rxl.pill(a, t("Pilih", "Select"), primary = true) { confirm() }
        select.minWidth = dp(110)
        bottom.addView(select)
        page.addView(bottom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val holder = FrameLayout(a)
        holder.setBackgroundColor(Rxl.BG)
        holder.addView(LiquidBackdrop(a, Rxl.ORANGE), FrameLayout.LayoutParams(-1, -1))
        holder.addView(page, FrameLayout.LayoutParams(-1, -1))
        dialog.setContentView(holder)
        dialog.setOnKeyListener { _, key, e ->
            if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) {
                if (e.action == KeyEvent.ACTION_UP) up()
                true
            } else false
        }
        // Coming back from the permission screen: list again.
        var hadAccess = allowed()
        holder.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (focused && hadAccess != allowed()) {
                hadAccess = allowed()
                render()
            }
        }
        render()
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        Rxl.immerse(dialog.window)
    }

    private fun up() {
        Sfx.back()
        val parent = dir.parentFile
        if (dir == storage || parent == null || !dir.path.startsWith(storage.path)) dialog.dismiss() else open(parent)
    }

    private fun open(to: File) {
        dir = to
        chosen = null
        prefs.edit().putString("browse_dir", to.path).apply()
        render()
        scroll.scrollTo(0, 0)
    }

    private fun confirm() {
        val file = chosen
        if (file == null) {
            footer.text = t("BELUM ADA FILE DIPILIH", "NO FILE SELECTED YET")
            return
        }
        dialog.dismiss()
        onPick(Uri.fromFile(file))
    }

    private fun render() {
        list.removeAllViews()
        val rel = dir.path.removePrefix(storage.path).trim('/')
        path.text = (listOf(t("Penyimpanan Internal", "Internal Storage")) + rel.split('/').filter { it.isNotEmpty() }).joinToString(" / ")
        footer.text = t("KETUK FILE UNTUK MEMILIH", "TAP A FILE TO SELECT")

        if (!allowed()) {
            note(t("NSUN5 butuh izin akses file untuk menampilkan isi penyimpanan.", "NSUN5 needs file access to show your storage."))
            row("folder", t("Beri izin akses file", "Grant file access"), null) { askAccess() }
            row("folder", t("Pakai pemilih file bawaan HP", "Use the phone's file picker"), null) {
                dialog.dismiss()
                systemPicker()
            }
            return
        }

        val all = dir.listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()
        val folders = all.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val files = all.filter { it.isFile && (extensions.isEmpty() || it.extension.lowercase() in extensions) }
            .sortedBy { it.name.lowercase() }
        if (folders.isEmpty() && files.isEmpty()) {
            val types = extensions.joinToString(", ") { ".$it" }
            note(t("Tidak ada file $types di folder ini.", "No $types files in this folder."))
        }
        for (f in folders.take(LIMIT)) {
            val n = f.list()?.size ?: 0
            row("folder", "${f.name}/", "$n item") { open(f) }
        }
        for (f in files.take(LIMIT)) {
            val picked = f == chosen
            row(if (picked) "check" else "plus", f.name, size(f.length()), picked) {
                chosen = f
                val y = scroll.scrollY
                render()
                footer.text = f.name
                scroll.post { scroll.scrollTo(0, y) }
            }
        }
    }

    private fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        else -> "${(bytes + 1023) / 1024} KB"
    }

    private fun note(s: String) = list.addView(Rxl.text(a, s, 12f, Rxl.DIM).apply { setPadding(dp(6), dp(8), dp(6), dp(8)) })

    private fun row(icon: String, name: String, sub: String?, picked: Boolean = false, onClick: () -> Unit) {
        val card = Rxl.column(a)
        card.background = Rxl.liquid(a, 14, if (picked) 1 else 0)
        Rxl.row(a, card, icon, name, sub, onClick = onClick)
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        if (picked) card.getChildAt(0).post { card.getChildAt(0).requestFocus() }
    }

    private companion object {
        const val LIMIT = 500
    }
}
