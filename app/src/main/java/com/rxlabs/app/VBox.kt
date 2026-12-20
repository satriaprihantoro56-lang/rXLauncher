package com.rxlabs.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Environment
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.fake.frameworks.BActivityManager
import top.niunaijun.blackbox.fake.frameworks.BPackageManager
import top.niunaijun.blackbox.fake.frameworks.BUserManager
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

internal object VBox {
    fun interface ProgressCb {
        fun onProgress(msg: String, fraction: Float)
    }

    private const val TAG = "VBox"
    private const val LOG_MAX_BYTES = 256 * 1024L

    private var attached = false
    private var appCtx: Context? = null
    private var created = false

    @JvmField
    @Volatile
    var lastMissingAssets = false

    @JvmField
    @Volatile
    var lastError: String? = null

    private fun log(msg: String, err: Throwable? = null) {
        if (err != null) {
            lastError = "${err.javaClass.simpleName}: ${err.message}"
            Log.e(TAG, msg, err)
        } else {
            Log.i(TAG, msg)
        }
        try {
            val base = appCtx?.getExternalFilesDir(null) ?: appCtx?.filesDir ?: return
            val dir = File(base, "logs")
            dir.mkdirs()
            val f = File(dir, "vbox.log")
            if (f.exists() && f.length() > LOG_MAX_BYTES) {
                f.writeText("")
            }
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            FileWriter(f, true).use { fw ->
                fw.append("[$ts] $msg\n")
                if (err != null) {
                    val sw = StringWriter()
                    err.printStackTrace(PrintWriter(sw))
                    fw.append(sw.toString()).append('\n')
                }
            }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun isAvailable(): Boolean = attached

    /** Engine Bcore yang dibundel baru teruji sampai Android 14 (API 34). */
    @JvmStatic
    fun isHostTested(): Boolean = Build.VERSION.SDK_INT <= 34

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
            if (BlackBoxCore.get().isMainProcess) {
                relocateVirtualRoot()
                cleanLegacyVirtualRoot(base)
            }
            attached = true
            log("attach OK (host=${base.packageName}, root=${virtualRoot().absolutePath})")
            if (!isHostTested()) {
                log("WARNING: Android API ${Build.VERSION.SDK_INT} belum teruji untuk engine virtual; jika game crash, matikan mode virtual untuk game itu")
            }
        } catch (t: Throwable) {
            attached = false
            log("attach FAILED", t)
        }
    }

    /** "sdcard" virtual game = /sdcard/rXLauncher, jadi data game ada di rXLauncher/Android/data/<pkg game>/. */
    private fun safeStorageRoot(): File = try {
        Environment.getExternalStorageDirectory()
    } catch (_: Throwable) {
        File("/storage/emulated/0")
    }

    @JvmStatic
    fun virtualRoot(): File {
        val c = appCtx
        if (c != null) {
            val ext = try { c.getExternalFilesDir(null) } catch (_: Throwable) { null }
            return ext ?: c.filesDir
        }
        return File(safeStorageRoot(), "rXLauncher")
    }

    private fun legacyVirtualRoot(base: Context): File =
        File(safeStorageRoot(), "Android/data/${base.packageName}/blackbox")

    /** Arahkan root eksternal BlackBox ke virtualRoot() (default bawaan: Android/data/<paket>/blackbox). */
    private fun relocateVirtualRoot() {
        try {
            val neu = virtualRoot()
            try { neu.mkdirs() } catch (_: Throwable) {}
            val f = BEnvironment::class.java.getDeclaredField("sExternalVirtualRoot")
            f.isAccessible = true
            f.set(null, neu)
            log("relocateVirtualRoot -> ${neu.absolutePath}")
        } catch (t: Throwable) {
            log("relocateVirtualRoot FAILED", t)
        }
    }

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

    private fun cleanLegacyVirtualRoot(base: Context) {
        try {
            val old = legacyVirtualRoot(base)
            if (old.exists() && !hasAnyFileDeep(old)) deleteTree(old)
        } catch (t: Throwable) {
            log("cleanLegacyVirtualRoot FAILED", t)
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

    @JvmStatic
    fun isFreshInstall(ctx: Context): Boolean = try {
        !File(ctx.filesDir, ".rxinst").exists()
    } catch (_: Throwable) {
        false
    }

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
        } catch (t: Throwable) {
            log("resetIfFresh FAILED", t)
        }
    }

    @JvmStatic
    @Synchronized
    fun create() {
        if (created || !attached) return
        try {
            BlackBoxCore.get().doCreate()
            created = true
            log("doCreate OK")
        } catch (t: Throwable) {
            log("doCreate FAILED", t)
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
                log("BPackageManager unhealthy -> forceReinitialize")
                pm.forceReinitialize()
            }
            val am = BActivityManager.get()
            if (!am.isServiceHealthy) {
                log("BActivityManager unhealthy -> getService")
                am.getService()
            }
        } catch (t: Throwable) {
            log("ensureServices FAILED", t)
        }
    }

    @JvmStatic
    fun isGmsSupported(): Boolean {
        if (!isAvailable()) return false
        return try {
            BlackBoxCore.get().isSupportGms
        } catch (t: Throwable) {
            log("isGmsSupported FAILED", t)
            false
        }
    }

    @JvmStatic
    fun isGmsInstalled(): Boolean {
        if (!isAvailable()) return false
        return try {
            BlackBoxCore.get().isInstallGms(0)
        } catch (t: Throwable) {
            log("isGmsInstalled FAILED", t)
            false
        }
    }

    @JvmStatic
    fun installGms(cb: ProgressCb?): Boolean {
        if (!isAvailable()) return false
        return try {
            ensureServices()
            if (!isGmsSupported()) {
                log("installGms: not supported on this device/host")
                return false
            }
            if (isGmsInstalled()) return true
            report(cb, "Menyiapkan Google Play Services...", 0.12f)
            val res = BlackBoxCore.get().installGms(0)
            val ok = res != null && res.success
            log("installGms result: ok=$ok msg=${res?.msg}")
            ok
        } catch (t: Throwable) {
            log("installGms FAILED", t)
            false
        }
    }

    @JvmStatic
    fun uninstallGms(): Boolean {
        if (!isAvailable()) return false
        return try {
            BlackBoxCore.get().uninstallGms(0)
        } catch (t: Throwable) {
            log("uninstallGms FAILED", t)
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
        } catch (t: Throwable) {
            log("ensureGmsOnce FAILED", t)
        }
    }

    private fun hostVersion(pkg: String): Long = try {
        appCtx?.packageManager?.getPackageInfo(pkg, 0)?.longVersionCode ?: -1L
    } catch (_: Throwable) {
        -1L
    }

    private fun virtualVersion(pkg: String): Long = try {
        BPackageManager.get().getPackageInfo(pkg, 0, 0)?.longVersionCode ?: -1L
    } catch (_: Throwable) {
        -1L
    }

    @JvmStatic
    fun ensureInstalled(pkg: String): Boolean {
        if (!isAvailable()) {
            log("ensureInstalled($pkg): VBox not attached")
            return false
        }
        return try {
            ensureServices()
            val core = BlackBoxCore.get()
            val installed = core.isInstalled(pkg, 0)
            val hostVer = hostVersion(pkg)
            val virtVer = if (installed) virtualVersion(pkg) else -1L
            val stale = installed && hostVer > 0 && virtVer > 0 && hostVer > virtVer
            if (stale) log("ensureInstalled($pkg): salinan virtual usang ($virtVer < $hostVer), perbarui")
            if (!installed || stale) {
                val res = core.installPackageAsUser(pkg, 0)
                val ok = res != null && res.success
                log("installPackageAsUser($pkg): ok=$ok msg=${res?.msg}")
                ok || (stale && core.isInstalled(pkg, 0))
            } else {
                true
            }
        } catch (t: Throwable) {
            log("ensureInstalled($pkg) FAILED", t)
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

    /** Siapkan APK di BlackBox & ekstrak Split lib (.so). Data & OBB langsung dibaca dari virtualRoot()/Android/ tanpa duplikasi. */
    @JvmStatic
    fun prepare(ctx: Context?, pkg: String, cb: ProgressCb?): Boolean {
        lastMissingAssets = false
        lastError = null
        if (!isAvailable()) {
            log("prepare($pkg): VBox not available")
            return false
        }
        ensureGmsOnce(ctx, cb)
        report(cb, "Menginstal ke ruang virtual...", 0.20f)
        virtualRoot().mkdirs()
        if (!ensureInstalled(pkg)) return false

        try {
            syncSplitLibs(ctx, pkg, cb)
        } catch (t: Throwable) {
            log("syncSplitLibs($pkg) FAILED", t)
        }

        try {
            syncObb(pkg, cb)
        } catch (t: Throwable) {
            log("syncObb($pkg) FAILED", t)
        }
        report(cb, "Membuka game...", 0.96f)
        return true
    }


    private fun obbFilesIn(dir: File): Array<File>? = try {
        dir.listFiles { f -> f.isFile && f.name.endsWith(".obb", ignoreCase = true) }
    } catch (_: Throwable) {
        null
    }

    private fun syncObb(pkg: String, cb: ProgressCb?) {
        val dstDir = BEnvironment.getExternalObbDir(pkg, 0) ?: File(virtualRoot(), "Android/obb/$pkg")
        val rootDir = safeStorageRoot()
        val candidates = listOf(
            File(rootDir, "rXLauncher/Android/obb/$pkg"),
            File(rootDir, "Android/obb/$pkg")
        )
        var srcDir: File? = null
        var obbFiles: Array<File>? = null
        for (c in candidates) {
            val files = obbFilesIn(c)
            if (files != null && files.isNotEmpty()) {
                srcDir = c
                obbFiles = files
                break
            }
        }
        if (srcDir == null || obbFiles == null) {
            log("syncObb($pkg): no external OBB found (checked rXLauncher & Android/obb)")
            return
        }
        dstDir.mkdirs()
        // Buang sisa salinan yang terputus; OBB ditulis ke .part dulu lalu di-rename.
        dstDir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
        var copied = 0
        for ((idx, obb) in obbFiles.withIndex()) {
            val dst = File(dstDir, obb.name)
            if (dst.isFile && dst.length() == obb.length()) continue
            report(cb, "Menyalin OBB (${idx + 1}/${obbFiles.size})...", 0.80f + 0.14f * idx / Math.max(1, obbFiles.size))
            val tmp = File(dstDir, obb.name + ".part")
            BufferedInputStream(FileInputStream(obb)).use { inp ->
                BufferedOutputStream(FileOutputStream(tmp)).use { out ->
                    val buf = ByteArray(1024 * 256)
                    var n: Int
                    while (inp.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                }
            }
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) throw java.io.IOException("rename OBB gagal: ${dst.name}")
            copied++
        }
        log("syncObb($pkg): copied=$copied OBB files from ${srcDir.absolutePath} -> ${dstDir.absolutePath}")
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
        var copied = 0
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
                    copied++
                }
            }
        }
        log("syncSplitLibs($pkg): checked=$total splits, copied=$copied libs -> ${appLib.absolutePath}")
    }

    @JvmStatic
    fun launch(pkg: String): Boolean {
        if (!isAvailable()) {
            log("launch($pkg): VBox not attached")
            return false
        }
        return try {
            if (!ensureInstalled(pkg)) return false
            val core = BlackBoxCore.get()
            var ok = core.launchApk(pkg, 0)
            log("launch($pkg) attempt 1: ok=$ok")
            if (!ok) {
                ensureServices()
                ok = core.launchApk(pkg, 0)
                log("launch($pkg) attempt 2: ok=$ok")
            }
            if (!ok && !isHostTested()) {
                lastError = "Android API ${Build.VERSION.SDK_INT}: engine virtual belum teruji"
            }
            ok
        } catch (t: Throwable) {
            log("launch($pkg) FAILED", t)
            false
        }
    }

    // ===================== Multi App (multi instance / space) =====================

    /** Satu salinan app di satu space. userId 0 = space utama, 1+ = clone. */
    data class Instance(val pkg: String, val userId: Int)

    private val HIDDEN_PKGS = setOf(
        "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
        "com.google.android.gms.policy_sidecar_aps"
    )

    @JvmStatic
    fun userIds(): List<Int> {
        if (!isAvailable()) return emptyList()
        return try {
            ensureServices()
            val ids = BlackBoxCore.get().getUsers().map { it.id }.toMutableSet()
            ids.add(0)
            ids.sorted()
        } catch (t: Throwable) {
            log("userIds FAILED", t)
            listOf(0)
        }
    }

    /** Buat space baru (clone). Return userId, atau -1 kalau gagal. */
    @JvmStatic
    fun createSpace(): Int {
        if (!isAvailable()) return -1
        return try {
            ensureServices()
            val core = BlackBoxCore.get()
            val used = userIds().toSet()
            var id = 1
            while (id in used) id++
            val u = core.createUser(id)
            log("createSpace -> $id (${u?.id})")
            u?.id ?: id
        } catch (t: Throwable) {
            log("createSpace FAILED", t)
            -1
        }
    }

    /** Hapus space beserta semua app di dalamnya. Space 0 tidak bisa dihapus. */
    @JvmStatic
    fun deleteSpace(userId: Int): Boolean {
        if (!isAvailable() || userId <= 0) return false
        return try {
            ensureServices()
            for (i in instances().filter { it.userId == userId }) removeFrom(i.pkg, userId)
            BUserManager.get().deleteUser(userId)
            log("deleteSpace($userId) ok")
            true
        } catch (t: Throwable) {
            log("deleteSpace($userId) FAILED", t)
            false
        }
    }

    /** Semua app virtual di semua space. */
    @JvmStatic
    fun instances(): List<Instance> {
        if (!isAvailable()) return emptyList()
        val out = ArrayList<Instance>()
        try {
            ensureServices()
            val core = BlackBoxCore.get()
            val self = appCtx?.packageName
            for (uid in userIds()) {
                val list = core.getInstalledPackages(0, uid) ?: continue
                for (pi in list) {
                    val n = pi?.packageName ?: continue
                    if (n == self || n in HIDDEN_PKGS) continue
                    out.add(Instance(n, uid))
                }
            }
        } catch (t: Throwable) {
            log("instances FAILED", t)
        }
        return out
    }

    @JvmStatic
    fun isInstalledIn(pkg: String, userId: Int): Boolean = try {
        isAvailable() && BlackBoxCore.get().isInstalled(pkg, userId)
    } catch (_: Throwable) {
        false
    }

    /** Pasang app dari host ke space tertentu (kalau belum ada). */
    @JvmStatic
    fun installIn(pkg: String, userId: Int): Boolean {
        if (!isAvailable()) return false
        return try {
            ensureServices()
            val core = BlackBoxCore.get()
            if (core.isInstalled(pkg, userId)) return true
            val res = core.installPackageAsUser(pkg, userId)
            val ok = res != null && res.success
            log("installIn($pkg, $userId): ok=$ok msg=${res?.msg}")
            if (!ok) lastError = res?.msg
            ok
        } catch (t: Throwable) {
            log("installIn($pkg, $userId) FAILED", t)
            false
        }
    }

    @JvmStatic
    fun launchIn(pkg: String, userId: Int): Boolean {
        if (!isAvailable()) return false
        return try {
            if (!installIn(pkg, userId)) return false
            val core = BlackBoxCore.get()
            var ok = core.launchApk(pkg, userId)
            if (!ok) {
                ensureServices()
                ok = core.launchApk(pkg, userId)
            }
            log("launchIn($pkg, $userId): ok=$ok")
            ok
        } catch (t: Throwable) {
            log("launchIn($pkg, $userId) FAILED", t)
            false
        }
    }

    @JvmStatic
    fun stopIn(pkg: String, userId: Int) {
        try { if (isAvailable()) BlackBoxCore.get().stopPackage(pkg, userId) } catch (t: Throwable) { log("stopIn FAILED", t) }
    }

    @JvmStatic
    fun clearDataIn(pkg: String, userId: Int) {
        try {
            if (!isAvailable()) return
            BlackBoxCore.get().stopPackage(pkg, userId)
            BlackBoxCore.get().clearPackage(pkg, userId)
        } catch (t: Throwable) { log("clearDataIn FAILED", t) }
    }

    @JvmStatic
    fun removeFrom(pkg: String, userId: Int) {
        try { if (isAvailable()) BlackBoxCore.get().uninstallPackageAsUser(pkg, userId) } catch (t: Throwable) { log("removeFrom FAILED", t) }
    }

    /** Duplikat app ke space baru (akun ganda). Return userId space baru, -1 kalau gagal. */
    @JvmStatic
    fun duplicate(pkg: String): Int {
        val uid = createSpace()
        if (uid < 0) return -1
        if (!installIn(pkg, uid)) {
            deleteSpace(uid)
            return -1
        }
        return uid
    }

    // ---- GMS per space ----

    @JvmStatic
    fun isGmsInstalledIn(userId: Int): Boolean = try {
        isAvailable() && BlackBoxCore.get().isInstallGms(userId)
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    fun installGmsIn(userId: Int): Boolean {
        if (!isAvailable()) return false
        return try {
            ensureServices()
            if (!isGmsSupported()) return false
            if (isGmsInstalledIn(userId)) return true
            val res = BlackBoxCore.get().installGms(userId)
            val ok = res != null && res.success
            log("installGmsIn($userId): ok=$ok msg=${res?.msg}")
            if (!ok) lastError = res?.msg
            ok
        } catch (t: Throwable) {
            log("installGmsIn($userId) FAILED", t)
            false
        }
    }

    @JvmStatic
    fun uninstallGmsIn(userId: Int): Boolean = try {
        isAvailable() && BlackBoxCore.get().uninstallGms(userId)
    } catch (t: Throwable) {
        log("uninstallGmsIn($userId) FAILED", t)
        false
    }
}
