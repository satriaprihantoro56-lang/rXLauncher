package com.rxlabs.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.fake.frameworks.BActivityManager
import top.niunaijun.blackbox.fake.frameworks.BPackageManager
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

internal object VBox {
    fun interface ProgressCb {
        fun onProgress(msg: String, fraction: Float)
    }

    private var attached = false
    private var appCtx: Context? = null
    private var created = false

    @JvmField
    @Volatile
    var lastMissingAssets = false



    @JvmStatic
    fun isAvailable(): Boolean = attached

    @JvmStatic
    @Synchronized
    fun attach(base: Context?) {
        if (base != null) appCtx = base.applicationContext
        if (attached || base == null) return
        try {
            BlackBoxCore.get().doAttachBaseContext(
                base,
                object : ClientConfiguration() {
                    override fun getHostPackageName(): String = base.packageName
                    override fun isHideRoot(): Boolean = false
                    override fun isEnableDaemonService(): Boolean = true
                    override fun isEnableLauncherActivity(): Boolean = false
                }
            )
            relocateVirtualRoot()
            cleanLegacyVirtualRoot(base)
            attached = true
        } catch (_: Throwable) {
            attached = false
        }
    }

    /** "sdcard" virtual game = /sdcard/rXLauncher, jadi data game ada di rXLauncher/Android/data/<pkg game>/. */
    @JvmStatic
    fun virtualRoot(): File {
        val c = appCtx
        return if (c != null) (c.getExternalFilesDir(null) ?: c.filesDir)
        else File(Environment.getExternalStorageDirectory(), "rXLauncher")
    }

    private fun legacyVirtualRoot(base: Context): File =
        File(Environment.getExternalStorageDirectory(), "Android/data/${base.packageName}/blackbox")

    /** Arahkan root eksternal BlackBox ke virtualRoot() (default bawaan: Android/data/<paket>/blackbox). */
    private fun relocateVirtualRoot() {
        try {
            val neu = virtualRoot()
            neu.mkdirs()
            val f = BEnvironment::class.java.getDeclaredField("sExternalVirtualRoot")
            f.isAccessible = true
            f.set(null, neu)
        } catch (_: Throwable) {
        }
    }


    /** Gabung 'from' ke 'to'. Kalau file bentrok, yang lebih baru dipakai, yang lama disimpan sebagai .bak. */
    private fun moveKeepNewest(from: File, to: File) {
        if (Files.isSymbolicLink(from.toPath())) return
        if (from.isDirectory) {
            if (!to.exists() && from.renameTo(to)) return
            to.mkdirs()
            from.listFiles()?.forEach { k -> moveKeepNewest(k, File(to, k.name)) }
            from.delete()
            return
        }
        if (to.exists()) {
            var bak = File("${to.path}.bak")
            var i = 1
            while (bak.exists()) {
                bak = File("${to.path}.bak$i")
                i++
            }
            if (from.lastModified() > to.lastModified()) {
                if (to.renameTo(bak)) from.renameTo(to)
            } else {
                from.renameTo(bak)
            }
            return
        }
        from.renameTo(to)
    }

    /** Sisa folder lama yang tinggal kosong ikut dihapus. Kalau masih ada file, dibiarkan sampai berhasil dipindah. */
    private fun cleanLegacyVirtualRoot(base: Context) {
        try {
            val old = legacyVirtualRoot(base)
            if (old.exists() && !hasAnyFileDeep(old)) deleteTree(old)
        } catch (_: Throwable) {
        }
    }

    private fun hasAnyFileDeep(f: File): Boolean {
        if (f.isFile) return true
        f.listFiles()?.forEach { k -> if (hasAnyFileDeep(k)) return true }
        return false
    }

    private fun deleteTree(f: File?) {
        if (f == null || !f.exists()) return
        if (!Files.isSymbolicLink(f.toPath())) {
            f.listFiles()?.forEach { k -> deleteTree(k) }
        }
        f.delete()
    }

    /** Penanda instalasi baru: selama .rxinst belum ada di internal storage, data lama wajib dibersihkan. */
    @JvmStatic
    fun isFreshInstall(ctx: Context): Boolean = try {
        !File(ctx.filesDir, ".rxinst").exists()
    } catch (_: Throwable) {
        false
    }

    /** Hapus semua sisa daftar game, cover, config, dan modul di internal maupun sdcard saat fresh install. */
    @JvmStatic
    fun resetIfFresh(ctx: Context, internalDump: File?, rxRoot: File?) {
        try {
            val mark = File(ctx.filesDir, ".rxinst")
            if (mark.exists()) return
            if (internalDump != null) deleteTree(internalDump)
            if (rxRoot != null && Environment.isExternalStorageManager()) {
                deleteTree(File(rxRoot, ".dump"))
                deleteTree(File(rxRoot, "apk"))
                deleteTree(File(rxRoot, "covers"))
                deleteTree(File(rxRoot, "modules"))
                deleteTree(File(rxRoot, "libs"))
                deleteTree(File(rxRoot, "background.img"))
                mark.createNewFile()
            }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    @Synchronized
    fun create() {
        if (created || !attached) return
        try {
            BlackBoxCore.get().doCreate()
            created = true
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun init(ctx: Context?) {
        if (!attached && ctx != null) attach(ctx.applicationContext)
        if (!created) create()
    }

    private fun ensureServices() {
        try {
            val pm = BPackageManager.get()
            if (!pm.isServiceHealthy) {
                pm.forceReinitialize()
            }
            val am = BActivityManager.get()
            if (!am.isServiceHealthy) {
                am.getService()
            }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun isGmsSupported(): Boolean {
        if (!isAvailable()) return false
        return try {
            BlackBoxCore.get().isSupportGms
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    fun isGmsInstalled(): Boolean {
        if (!isAvailable()) return false
        return try {
            BlackBoxCore.get().isInstallGms(0)
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    fun installGms(cb: ProgressCb?): Boolean {
        if (!isAvailable()) return false
        return try {
            ensureServices()
            if (!isGmsSupported()) return false
            if (isGmsInstalled()) return true
            report(cb, "Menyiapkan Google Play Services...", 0.12f)
            val res = BlackBoxCore.get().installGms(0)
            res != null && res.success
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    fun uninstallGms(): Boolean {
        if (!isAvailable()) return false
        return try {
            BlackBoxCore.get().uninstallGms(0)
        } catch (_: Throwable) {
            false
        }
    }

    private fun ensureGmsOnce(ctx: Context?, cb: ProgressCb?) {
        if (ctx == null || !isAvailable()) return
        try {
            if (isGmsInstalled() || !isGmsSupported()) return
            val sp = ctx.getSharedPreferences("rx_vbox_gms", Context.MODE_PRIVATE)
            if (sp.getBoolean("attempted_v1", false)) return
            val ok = installGms(cb)
            if (ok) sp.edit().putBoolean("attempted_v1", true).apply()
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun ensureInstalled(pkg: String): Boolean {
        if (!isAvailable()) return false
        return try {
            ensureServices()
            val core = BlackBoxCore.get()
            if (!core.isInstalled(pkg, 0)) {
                val res = core.installPackageAsUser(pkg, 0)
                res != null && res.success
            } else {
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    fun hasEnabledSoMods(pref: SharedPreferences, root: File, pkg: String): Boolean {
        for (l in Libs.list(root, pkg)) {
            if (Libs.enabled(pref, l, pkg)) return true
        }
        return false
    }

    @JvmStatic
    fun shouldUseVirtual(pref: SharedPreferences, root: File, pkg: String): Boolean {
        if (!isAvailable()) return false
        if (pref.getBoolean("vbox:disable:$pkg", false)) return false
        return pref.getBoolean("vbox:force:$pkg", false) || hasEnabledSoMods(pref, root, pkg)
    }

    private fun report(cb: ProgressCb?, msg: String, pct: Float) {
        cb?.onProgress(msg, Math.max(0f, Math.min(1f, pct)))
    }



    /** Siapkan APK di BlackBox & ekstrak Split lib (.so). Data & OBB langsung dibaca dari /sdcard/rXLauncher/Android/ tanpa duplikasi. */
    @JvmStatic
    fun prepare(ctx: Context?, pkg: String, cb: ProgressCb?): Boolean {
        lastMissingAssets = false
        if (!isAvailable()) return false
        ensureGmsOnce(ctx, cb)
        report(cb, "Menginstal ke ruang virtual...", 0.20f)
        virtualRoot().mkdirs()
        if (!ensureInstalled(pkg)) return false

        try {
            syncSplitLibs(ctx, pkg, cb)
        } catch (_: Throwable) {
        }

        // Mode Virtual langsung menjalankan APK yang terinstal di HP tanpa copy Data/OBB
        // sehingga hemat memori & penyimpanan.
        lastMissingAssets = false

        report(cb, "Membuka game...", 0.96f)
        return true
    }



    @Throws(Exception::class)
    private fun syncSplitLibs(ctx: Context?, pkg: String, cb: ProgressCb?) {
        if (ctx == null) return
        val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
        val splits = ai.splitSourceDirs ?: return
        if (splits.isEmpty()) return

        val appLib = BEnvironment.getAppLibDir(pkg) ?: return
        val arm64Dir = File(appLib, "arm64")
        val arm32Dir = File(appLib, "arm")

        val total = splits.size
        for (idx in 0 until total) {
            val splitPath = splits[idx] ?: continue
            val splitFile = File(splitPath)
            if (!splitFile.isFile) continue
            report(cb, "Memeriksa Split APK (${idx + 1}/$total)...", 0.40f + 0.45f * idx / Math.max(1, total))
            ZipInputStream(BufferedInputStream(FileInputStream(splitFile))).use { zis ->
                var e: ZipEntry?
                val buf = ByteArray(65536)
                while (zis.nextEntry.also { e = it } != null) {
                    val entry = e ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name
                    val outDir: File = when {
                        name.startsWith("lib/arm64-v8a/") && name.endsWith(".so") -> arm64Dir
                        name.startsWith("lib/armeabi-v7a/") && name.endsWith(".so") -> arm32Dir
                        else -> continue
                    }
                    val soName = name.substring(name.lastIndexOf('/') + 1)
                    if (soName.contains("..")) continue
                    outDir.mkdirs()
                    val dst = File(outDir, soName)
                    val entrySize = entry.size
                    if (dst.isFile && entrySize > 0 && dst.length() == entrySize) continue
                    report(cb, "Menyalin Split lib: $soName", 0.65f)
                    BufferedOutputStream(FileOutputStream(dst)).use { out ->
                        var n: Int
                        while (zis.read(buf).also { n = it } > 0) out.write(buf, 0, n)
                    }
                    dst.setReadable(true, false)
                    dst.setExecutable(true, false)
                }
            }
        }
    }





    @JvmStatic
    fun launch(pkg: String): Boolean {
        if (!isAvailable()) return false
        return try {
            if (!ensureInstalled(pkg)) return false
            val core = BlackBoxCore.get()
            var ok = core.launchApk(pkg, 0)
            if (!ok) {
                ensureServices()
                ok = core.launchApk(pkg, 0)
            }
            ok
        } catch (_: Throwable) {
            false
        }
    }
}
