package com.rxlabs.app

import android.app.Dialog
import android.graphics.drawable.GradientDrawable
import android.os.Environment
import android.text.TextUtils
import android.view.*
import android.widget.*
import java.io.File
import java.util.*

/** Pemilih file bawaan launcher. */
internal class Browser private constructor(
    private val a: MainActivity,
    title: String,
    exts: Array<String>?,
    private val multi: Boolean,
    private val cb: Pick?
) {
    fun interface Pick {
        fun done(files: List<File>)
    }

    companion object {
        @JvmStatic
        fun files(a: MainActivity, title: String, exts: Array<String>?, multi: Boolean, cb: Pick?) {
            Browser(a, title, exts, multi, cb)
        }
    }

    private val extsSet: Set<String>? = exts?.toSet()
    private val home: File = Environment.getExternalStorageDirectory()
    private val sel = LinkedHashSet<File>()
    private var d: Dialog? = null
    private var rootView: LinearLayout? = null
    private var dir: File
    private lateinit var list: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var path: TextView
    private var note: TextView? = null
    private lateinit var scroll: ScrollView
    private var busy = false

    init {
        val start = File(a.pref.getString("browseDir", "") ?: "")
        val dl = File(home, "Download")
        dir = when {
            start.isDirectory -> start
            dl.isDirectory -> dl
            else -> home
        }
        build(title)
        render()
    }

    private fun build(title: String) {
        val dialog = Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        d = dialog
        dialog.window?.attributes?.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        val root = a.box(LinearLayout.VERTICAL)
        rootView = root
        root.setPadding(a.dp(40), a.dp(14), a.dp(40), a.dp(14))

        val head = a.box(LinearLayout.HORIZONTAL).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.circleButton("back") { up() })
        val names = a.box(LinearLayout.VERTICAL).apply { setPadding(a.dp(8), 0, 0, 0) }
        val h = a.text(title, 22, MainActivity.TEXT).apply { typeface = a.font(2) }
        path = a.text("", 12, MainActivity.DIM).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        names.addView(h)
        names.addView(path)
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(head)

        val chips = a.box(LinearLayout.HORIZONTAL).apply { setPadding(0, a.dp(10), 0, a.dp(4)) }
        chips.addView(a.chipButton(a.t("Penyimpanan", "Storage"), false) { go(home) })
        chips.addView(a.chipButton("Download", false) { go(File(home, "Download")) })
        chips.addView(a.chipButton("rXL", false) { go(a.root) })
        root.addView(chips)

        list = a.box(LinearLayout.VERTICAL).apply { setPadding(0, a.dp(8), 0, a.dp(12)) }
        scroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        bar = a.box(LinearLayout.HORIZONTAL).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, a.dp(8), 0, 0)
        }
        root.addView(bar)
        buildBar()

        val holder = FrameLayout(a)
        holder.setBackgroundColor(a.themeBgColor())
        holder.addView(a.lqBackdrop(), FrameLayout.LayoutParams(-1, -1))
        holder.addView(root, FrameLayout.LayoutParams(-1, -1))
        holder.setOnApplyWindowInsetsListener { v, ins ->
            root.setPadding(root.paddingLeft, ins.safeTop(v) + a.dp(14), root.paddingRight, root.paddingBottom)
            ins
        }
        dialog.setContentView(holder)
        dialog.setOnKeyListener { _, key, e ->
            if (key == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                up()
                return@setOnKeyListener true
            }
            key == KeyEvent.KEYCODE_BACK
        }
        dialog.show()
        a.immerse(dialog.window)
        Fx.sheetIn(rootView)
        Fx.`in`(scroll, 60)
    }

    private fun buildBar() {
        bar.removeAllViews()
        val n = a.text("", 12, MainActivity.DIM)
        note = n
        bar.addView(n, LinearLayout.LayoutParams(0, -2, 1f))
        if (multi) {
            val lp = LinearLayout.LayoutParams(a.dp(150), a.dp(46))
            bar.addView(a.pillButton(a.t("Pilih", "Select"), true) {
                if (sel.isNotEmpty()) finish(ArrayList(sel))
            }, lp)
        }
        status()
    }

    private fun status() {
        val n = note ?: return
        n.text = if (multi) {
            if (sel.isEmpty()) a.t("KETUK FILE UNTUK DIPILIH", "TAP FILES TO SELECT")
            else "${sel.size}${a.t(" DIPILIH", " SELECTED")}"
        } else {
            a.t("KETUK FILE UNTUK MEMILIH", "TAP A FILE TO PICK")
        }
    }

    private fun render() {
        list.removeAllViews()
        val rel = if (dir.path.startsWith(home.path)) dir.path.substring(home.path.length) else dir.path
        path.text = a.t("Penyimpanan Internal", "Internal Storage") + rel.replace("/", " / ")
        val fs = dir.listFiles()
        val items = ArrayList<File>()
        if (fs != null) {
            for (f in fs) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory || match(f)) items.add(f)
            }
        }
        items.sortWith(Comparator { x, y ->
            if (x.isDirectory != y.isDirectory) (if (x.isDirectory) -1 else 1)
            else x.name.compareTo(y.name, ignoreCase = true)
        })
        if (items.isEmpty()) {
            val e = a.text(
                if (fs == null) a.t("Folder ini tidak bisa dibaca", "This folder can't be read")
                else a.t("Tidak ada file di sini", "Nothing here"),
                14, MainActivity.DIM
            )
            e.setPadding(a.dp(8), a.dp(24), 0, 0)
            list.addView(e)
        }
        for (f in items) list.addView(row(f))
        status()
    }

    private fun row(f: File): View {
        val dirF = f.isDirectory
        val chosen = sel.contains(f)
        val r = a.box(LinearLayout.HORIZONTAL).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(12), a.dp(12))
        }
        r.background = if (chosen) a.liquid(18, 1, Lq.T_ON) else a.liquid(18, 2, Lq.T_ROW)
        r.clipToOutline = true

        val ic = ImageView(a).apply { setImageDrawable(Ic(if (dirF) "folder" else iconFor(f))) }
        r.addView(ic, LinearLayout.LayoutParams(a.dp(26), a.dp(26)))

        val col = a.box(LinearLayout.VERTICAL).apply { setPadding(a.dp(14), 0, a.dp(8), 0) }
        val n = a.text(f.name + if (dirF) "/" else "", 16, MainActivity.TEXT).apply {
            typeface = a.font(1)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        col.addView(n)
        col.addView(a.text(info(f), 11, MainActivity.DIM))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

        if (!dirF && multi) {
            val mark = FrameLayout(a)
            val m = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (chosen) setColor(MainActivity.BLUE) else setStroke(a.dp(2), 0x66FFFFFF)
            }
            mark.background = m
            if (chosen) {
                val c = ImageView(a).apply { setImageDrawable(Ic("check")) }
                mark.addView(c, FrameLayout.LayoutParams(a.dp(14), a.dp(14), Gravity.CENTER))
            }
            val mp = LinearLayout.LayoutParams(a.dp(24), a.dp(24)).apply { leftMargin = a.dp(6) }
            r.addView(mark, mp)
        }

        r.isFocusable = true
        r.setOnClickListener {
            if (busy) return@setOnClickListener
            if (dirF) { go(f); return@setOnClickListener }
            if (!multi) { finish(Collections.singletonList(f)); return@setOnClickListener }
            if (!sel.remove(f)) sel.add(f)
            val y = scroll.scrollY
            render()
            scroll.post { scroll.scrollTo(0, y) }
        }
        r.setOnFocusChangeListener { _, has ->
            if (has) Sfx.tick()
            r.background = when {
                has -> a.liquid(18, 1, Lq.T_FOCUS)
                chosen -> a.liquid(18, 1, Lq.T_ON)
                else -> a.liquid(18, 2, Lq.T_ROW)
            }
        }
        Fx.pressFlat(r)
        r.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = a.dp(8) }
        return r
    }

    private fun go(f: File) {
        if (busy || !f.isDirectory) return
        dir = f
        a.pref.edit().putString("browseDir", f.path).apply()
        render()
        scroll.scrollTo(0, 0)
        Fx.slide(list, 0)
    }

    private fun up() {
        if (busy) return
        val p = dir.parentFile
        if (dir == home || p == null || !dir.path.startsWith(home.path)) {
            close()
            return
        }
        go(p)
    }

    private fun close() {
        val dialog = d ?: return
        if (!dialog.isShowing) return
        val rv = rootView
        if (rv != null) Fx.sheetOut(rv) { dialog.dismiss() } else dialog.dismiss()
    }

    private fun finish(picked: List<File>) {
        val dialog = d ?: return
        val rv = rootView
        if (rv != null) Fx.sheetOut(rv) {
            dialog.dismiss()
            cb?.done(picked)
        } else {
            dialog.dismiss()
            cb?.done(picked)
        }
    }

    private fun match(f: File): Boolean {
        val ex = extsSet ?: return true
        val n = f.name.lowercase(Locale.ROOT)
        val i = n.lastIndexOf('.')
        return i >= 0 && ex.contains(n.substring(i + 1))
    }

    private fun iconFor(f: File): String {
        val n = f.name.lowercase(Locale.ROOT)
        return when {
            n.endsWith(".apk") || n.endsWith(".xapk") || n.endsWith(".apks") -> "phone"
            n.endsWith(".zip") -> "folder"
            n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp") -> "image"
            else -> "info"
        }
    }

    private fun info(f: File): String {
        if (f.isDirectory) return "${f.list()?.size ?: 0}${a.t(" item", " items")}"
        val n = f.length()
        return if (n >= 1073741824L) String.format(Locale.US, "%.2f GB", n / 1073741824f)
        else String.format(Locale.US, "%.1f MB", n / 1048576f)
    }
}
