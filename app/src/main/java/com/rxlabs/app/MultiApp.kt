package com.rxlabs.app

import android.app.AlertDialog
import android.app.Dialog
import android.text.InputType
import android.widget.EditText
import android.content.pm.ApplicationInfo
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.concurrent.Executors

/**
 * Multi App: kelola "space" virtual di atas engine BlackBox (VBox).
 *  - Space 0 = utama, space 1+ = clone (data & akun terpisah per space)
 *  - Tambah app dari HP ke space, duplikat app ke space baru (akun ganda)
 *  - Buka banyak app sekaligus (per space atau semua)
 */
internal object MultiApp {
    private const val BG = 0xFF050507.toInt()
    private const val TEXT = 0xFFF5F8FF.toInt()
    private const val MUTED = 0xFF8D93A3.toInt()

    private val exec = Executors.newSingleThreadExecutor()

    /** Ikon space = gambar vektor bawaan Ic (tanpa emoji): kode -> label. */
    private val ICON_KINDS = arrayOf("phone", "person", "star", "heart", "flame", "moon", "bolt", "home")
    private val ICON_LABELS_ID = arrayOf("Ponsel", "Orang", "Bintang", "Hati", "Api", "Bulan", "Petir", "Rumah")
    private val ICON_LABELS_EN = arrayOf("Phone", "Person", "Star", "Heart", "Flame", "Moon", "Bolt", "Home")

    private fun spaceName(act: MainActivity, uid: Int): String {
        val custom = act.pref.getString("multi:name:$uid", null)
        if (!custom.isNullOrBlank()) return custom
        return if (uid == 0) act.t("Space Utama", "Main Space") else "Space $uid"
    }

    private fun spaceIcon(act: MainActivity, uid: Int): String {
        val k = act.pref.getString("multi:icon:$uid", null)
        return if (k != null && k in ICON_KINDS) k else ICON_KINDS[uid % ICON_KINDS.size]
    }

    private fun renameSpace(act: MainActivity, uid: Int, again: () -> Unit) {
        val et = EditText(act)
        et.inputType = InputType.TYPE_CLASS_TEXT
        et.setSingleLine(true)
        et.setText(act.pref.getString("multi:name:$uid", "") ?: "")
        et.hint = spaceName(act, uid)
        val d = AlertDialog.Builder(act)
            .setTitle(act.t("Nama space", "Space name"))
            .setView(et)
            .setPositiveButton(act.t("Simpan", "Save")) { _, _ ->
                val v = et.text.toString().trim().take(24)
                act.pref.edit().apply { if (v.isEmpty()) remove("multi:name:$uid") else putString("multi:name:$uid", v) }.apply()
                again()
            }
            .setNegativeButton(act.t("Batal", "Cancel"), null)
            .create()
        act.round(d)
        d.show()
    }

    private fun pickIcon(act: MainActivity, uid: Int, again: () -> Unit) {
        val labels = if (act.pref.getInt("lang", 1) == 1) ICON_LABELS_EN else ICON_LABELS_ID
        act.ios(act.t("Ikon space", "Space icon"), null, labels) { idx ->
            act.pref.edit().putString("multi:icon:$uid", ICON_KINDS[idx]).apply()
            again()
        }
    }

    private fun toggleGms(act: MainActivity, uid: Int, again: () -> Unit) {
        val has = VBox.isGmsInstalledIn(uid)
        act.toast(if (has) act.t("Menghapus Google Services...", "Removing Google Services...")
                  else act.t("Memasang Google Services, tunggu sebentar...", "Installing Google Services, please wait..."))
        exec.execute {
            val ok = if (has) VBox.uninstallGmsIn(uid) else VBox.installGmsIn(uid)
            act.runOnUiThread {
                act.toast(
                    if (ok) act.t("Selesai", "Done")
                    else if (!has && !VBox.isGmsSupported()) act.t("GMS tidak didukung di perangkat ini", "GMS is not supported on this device")
                    else (VBox.lastError ?: act.t("Gagal", "Failed"))
                )
                again()
            }
        }
    }

    fun show(act: MainActivity) {
        if (!VBox.isAvailable()) {
            act.toast(act.t("Engine virtual belum aktif (Bcore tidak terpasang)", "Virtual engine is not active (Bcore not linked)"))
            return
        }
        val dlg = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dlg.window?.apply {
            attributes?.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setBackgroundDrawable(ColorDrawable(BG))
        }
        val root = FrameLayout(act).apply { setBackgroundColor(BG) }
        root.addView(GamerBackdrop(act, null), FrameLayout.LayoutParams(-1, -1))

        val body = act.box(LinearLayout.VERTICAL)
        val ph = if (act.isPort()) 16 else 40
        body.setPadding(act.dp(ph), act.dp(16), act.dp(ph), 0)

        // Header
        val top = act.box(LinearLayout.HORIZONTAL)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(0, act.dp(2), 0, act.dp(12))
        top.addView(act.icon("back") { Sfx.back(); dlg.dismiss() })
        val title = act.text("Multi App", 23, TEXT)
        title.typeface = act.font(2)
        title.setPadding(act.dp(6), 0, 0, 0)
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(top)

        // Actions
        val listBox = act.box(LinearLayout.VERTICAL)
        val actions = act.box(LinearLayout.HORIZONTAL)
        val bAdd = act.pillButton(act.t("+ Tambah App", "+ Add App"), true) {
            Sfx.click()
            pickApp(act) { pkg -> addApp(act, pkg, 0) { render(act, listBox) } }
        }
        val bSpace = act.pillButton(act.t("+ Space Baru", "+ New Space"), false) {
            Sfx.click()
            exec.execute {
                val id = VBox.createSpace()
                act.runOnUiThread {
                    act.toast(if (id >= 0) act.t("Space $id dibuat", "Space $id created") else act.t("Gagal membuat space", "Failed to create space"))
                    render(act, listBox)
                }
            }
        }
        actions.addView(bAdd, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = act.dp(8) })
        actions.addView(bSpace, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(12) })

        val sv = ScrollView(act)
        sv.isVerticalScrollBarEnabled = false
        sv.clipToPadding = false
        listBox.setPadding(0, act.dp(2), 0, act.dp(30))
        sv.addView(listBox)
        body.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(body)

        dlg.setContentView(root)
        dlg.window?.setLayout(-1, -1)
        dlg.setOnKeyListener { _, k, e ->
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) && e.action == KeyEvent.ACTION_UP) {
                Sfx.back()
                dlg.dismiss()
                true
            } else false
        }
        dlg.show()
        act.immerse(dlg.window)
        render(act, listBox)
    }

    /** Gambar ulang daftar space + app. Query engine di thread background. */
    private fun render(act: MainActivity, listBox: LinearLayout) {
        exec.execute {
            val spaces = VBox.userIds()
            val inst = VBox.instances()
            act.runOnUiThread {
                listBox.removeAllViews()
                for (uid in spaces) {
                    val apps = inst.filter { it.userId == uid }
                    listBox.addView(spaceCard(act, uid, apps) { render(act, listBox) })
                }
            }
        }
    }

    private fun spaceCard(act: MainActivity, uid: Int, apps: List<VBox.Instance>, again: () -> Unit): View {
        val card = act.box(LinearLayout.VERTICAL)
        card.background = act.liquid(18, 0, Lq.T_ROW)
        card.setPadding(act.dp(14), act.dp(12), act.dp(14), act.dp(12))
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = act.dp(12)
        card.layoutParams = lp

        val head = act.box(LinearLayout.HORIZONTAL)
        head.gravity = Gravity.CENTER_VERTICAL
        val name = spaceName(act, uid)
        val badge = ImageView(act)
        badge.setImageDrawable(Ic(spaceIcon(act, uid)))
        badge.setColorFilter(TEXT)
        badge.setPadding(act.dp(6), act.dp(6), act.dp(6), act.dp(6))
        badge.background = act.liquid(12, 1)
        head.addView(badge, LinearLayout.LayoutParams(act.dp(34), act.dp(34)).apply { rightMargin = act.dp(10) })
        val tv = act.text("$name  -  ${apps.size} app", 15, TEXT)
        tv.typeface = act.font(2)
        head.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))

        if (apps.isNotEmpty()) {
            val all = act.text(act.t("Buka semua", "Open all"), 13, 0xFF35E08A.toInt())
            all.typeface = act.font(2)
            all.setPadding(act.dp(10), act.dp(6), act.dp(10), act.dp(6))
            all.setOnClickListener {
                Sfx.click()
                openAll(act, apps)
            }
            head.addView(all)
        }
        val more = ImageView(act)
        more.setImageDrawable(Ic("more"))
        more.setColorFilter(MUTED)
        more.setPadding(act.dp(8), act.dp(8), act.dp(8), act.dp(8))
        more.setOnClickListener {
            Sfx.click()
            val gmsOn = VBox.isGmsInstalledIn(uid)
            val labels = ArrayList<String>()
            val acts = ArrayList<() -> Unit>()
            labels.add(act.t("Tambah app ke space ini", "Add app to this space"))
            acts.add { pickApp(act) { pkg -> addApp(act, pkg, uid, again) } }
            labels.add(act.t("Ubah nama", "Rename"))
            acts.add { renameSpace(act, uid, again) }
            labels.add(act.t("Ganti ikon", "Change icon"))
            acts.add { pickIcon(act, uid, again) }
            labels.add(if (gmsOn) act.t("Hapus Google Services", "Remove Google Services") else act.t("Pasang Google Services (GMS)", "Install Google Services (GMS)"))
            acts.add { toggleGms(act, uid, again) }
            if (uid > 0) {
                labels.add(act.t("Hapus space", "Delete space"))
                acts.add {
                    exec.execute {
                        val ok = VBox.deleteSpace(uid)
                        act.runOnUiThread {
                            if (ok) act.pref.edit().remove("multi:name:$uid").remove("multi:icon:$uid").apply()
                            act.toast(if (ok) act.t("Space dihapus", "Space deleted") else act.t("Gagal menghapus", "Delete failed"))
                            again()
                        }
                    }
                }
            }
            act.ios(name, null, labels.toTypedArray()) { idx -> acts[idx]() }
        }
        head.addView(more, LinearLayout.LayoutParams(act.dp(40), act.dp(40)))
        card.addView(head)

        if (apps.isEmpty()) {
            val e = act.text(act.t("Belum ada app di space ini", "No apps in this space yet"), 12, MUTED)
            e.setPadding(0, act.dp(10), 0, 0)
            card.addView(e)
        }
        for (i in apps) card.addView(appRow(act, i, again))
        return card
    }

    private fun appRow(act: MainActivity, i: VBox.Instance, again: () -> Unit): View {
        val pm = act.packageManager
        val row = act.box(LinearLayout.HORIZONTAL)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, act.dp(10), 0, 0)

        val icon = ImageView(act)
        try { icon.setImageDrawable(pm.getApplicationIcon(i.pkg)) } catch (_: Throwable) {}
        row.addView(icon, LinearLayout.LayoutParams(act.dp(40), act.dp(40)))

        val label = try { pm.getApplicationLabel(pm.getApplicationInfo(i.pkg, 0)).toString() } catch (_: Throwable) { i.pkg }
        val col = act.box(LinearLayout.VERTICAL)
        col.setPadding(act.dp(12), 0, 0, 0)
        val n = act.text(label, 14, TEXT)
        n.typeface = act.font(1)
        n.maxLines = 1
        col.addView(n)
        val s = act.text(i.pkg, 11, MUTED)
        s.maxLines = 1
        col.addView(s)
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

        row.setOnClickListener {
            Sfx.click()
            act.ios(label, "Space ${i.userId}", arrayOf(
                act.t("Buka", "Open"),
                act.t("Duplikat ke space baru (akun ganda)", "Duplicate to new space (second account)"),
                act.t("Hentikan", "Stop"),
                act.t("Hapus data", "Clear data"),
                act.t("Hapus dari space", "Remove from space")
            )) { idx ->
                when (idx) {
                    0 -> openOne(act, i)
                    1 -> exec.execute {
                        val id = VBox.duplicate(i.pkg)
                        act.runOnUiThread {
                            act.toast(if (id >= 0) act.t("Diduplikat ke Space $id", "Duplicated to Space $id") else act.t("Gagal menduplikat", "Duplicate failed"))
                            again()
                        }
                    }
                    2 -> exec.execute { VBox.stopIn(i.pkg, i.userId) }
                    3 -> exec.execute {
                        VBox.clearDataIn(i.pkg, i.userId)
                        act.runOnUiThread { act.toast(act.t("Data dihapus", "Data cleared")) }
                    }
                    4 -> exec.execute {
                        VBox.removeFrom(i.pkg, i.userId)
                        act.runOnUiThread { again() }
                    }
                }
            }
        }
        Fx.press(row)
        return row
    }

    private fun openOne(act: MainActivity, i: VBox.Instance) {
        exec.execute {
            val ok = VBox.launchIn(i.pkg, i.userId)
            if (!ok) act.runOnUiThread { act.toast(VBox.lastError ?: act.t("Gagal membuka app", "Failed to open app")) }
        }
    }

    /** Buka banyak app berurutan; BlackBox menjalankan tiap app di proses terpisah. */
    private fun openAll(act: MainActivity, apps: List<VBox.Instance>) {
        exec.execute {
            var fail = 0
            for (i in apps) {
                if (!VBox.launchIn(i.pkg, i.userId)) fail++
                try { Thread.sleep(600) } catch (_: InterruptedException) {}
            }
            if (fail > 0) act.runOnUiThread {
                act.toast(act.t("$fail app gagal dibuka", "$fail app(s) failed to open"))
            }
        }
    }

    private fun addApp(act: MainActivity, pkg: String, uid: Int, again: () -> Unit) {
        act.toast(act.t("Memasang ke virtual...", "Installing into virtual..."))
        exec.execute {
            val ok = VBox.installIn(pkg, uid)
            act.runOnUiThread {
                act.toast(if (ok) act.t("Ditambahkan", "Added") else (VBox.lastError ?: act.t("Gagal menambahkan", "Failed to add")))
                again()
            }
        }
    }

    /** Pemilih app terpasang di HP (yang punya launcher), selain app ini. */
    private fun pickApp(act: MainActivity, onPick: (String) -> Unit) {
        val pm = act.packageManager
        val apps = pm.getInstalledApplications(0)
            .filter { it.packageName != act.packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }

        val d = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        d.window?.setBackgroundDrawable(ColorDrawable(BG))
        val r = act.box(LinearLayout.VERTICAL)
        r.setBackgroundColor(BG)
        r.setPadding(act.dp(16), act.dp(16), act.dp(16), 0)
        val h = act.text(act.t("Pilih app", "Choose app"), 20, TEXT)
        h.typeface = act.font(2)
        h.setPadding(0, 0, 0, act.dp(10))
        r.addView(h)
        val sv = ScrollView(act)
        sv.isVerticalScrollBarEnabled = false
        val list = act.box(LinearLayout.VERTICAL)
        for (a: ApplicationInfo in apps) {
            val row = act.box(LinearLayout.HORIZONTAL)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, act.dp(8), 0, act.dp(8))
            val ic = ImageView(act)
            ic.setImageDrawable(pm.getApplicationIcon(a))
            row.addView(ic, LinearLayout.LayoutParams(act.dp(38), act.dp(38)))
            val tv = act.text(pm.getApplicationLabel(a).toString(), 14, TEXT)
            tv.setPadding(act.dp(12), 0, 0, 0)
            row.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
            row.setOnClickListener {
                Sfx.click()
                d.dismiss()
                onPick(a.packageName)
            }
            list.addView(row)
        }
        sv.addView(list)
        r.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        r.addView(act.pillButton(act.t("Batal", "Cancel"), false) { d.dismiss() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(8); bottomMargin = act.dp(16) })
        d.setContentView(r)
        d.window?.setLayout(-1, -1)
        d.show()
    }
}
