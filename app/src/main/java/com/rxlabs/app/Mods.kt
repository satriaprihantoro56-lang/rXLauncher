package com.rxlabs.app

import android.content.SharedPreferences
import java.io.*
import java.util.*
import java.util.zip.ZipFile

/**
 * Modul bergaya AXManager: file ZIP berisi module.prop dan script.
 */
object Mods {
    class Mod {
        @JvmField var id: String = ""
        @JvmField var name: String = ""
        @JvmField var version: String = ""
        @JvmField var author: String = ""
        @JvmField var desc: String = ""
        @JvmField var dir: File = File("")
        fun has(script: String): Boolean = File(dir, script).isFile
        /** Folder WebUI (webroot/ ala Magisk/KernelSU, atau webui/) bila ada index.html. */
        fun webRoot(): File? = Mods.webRoot(this)
        fun hasWebUi(): Boolean = webRoot() != null
    }

    @JvmField
    val SCRIPTS = arrayOf("customize.sh", "action.sh", "service.sh", "restore.sh", "uninstall.sh")

    @JvmStatic
    fun root(dump: File): File = File(dump, "modules")

    @JvmStatic
    fun list(dump: File): List<Mod> = list(dump, null)

    @JvmStatic
    fun list(dump: File, pkg: String?): List<Mod> {
        val out = ArrayList<Mod>()
        val ds = root(dump).listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return out
        Arrays.sort(ds)
        for (d in ds) {
            if (pkg != null && !belongsTo(d, pkg)) continue
            out.add(read(d))
        }
        return out
    }

    @JvmStatic
    fun belongsTo(d: File, pkg: String): Boolean {
        val pf = File(d, ".rxpkg")
        if (pf.isFile) {
            return try {
                BufferedReader(InputStreamReader(FileInputStream(pf), "UTF-8")).use { r ->
                    val line = r.readLine()
                    line != null && pkg == line.trim()
                }
            } catch (_: IOException) {
                false
            }
        }
        val propPkg = props(File(d, "module.prop"))["package"]
        return propPkg != null && pkg == propPkg.trim()
    }

    @JvmStatic
    fun props(f: File): Map<String, String> {
        val m = HashMap<String, String>()
        if (!f.isFile) return m
        try {
            BufferedReader(InputStreamReader(FileInputStream(f), "UTF-8")).use { r ->
                var l: String?
                while (r.readLine().also { l = it } != null) {
                    val line = l ?: break
                    val i = line.indexOf('=')
                    if (i <= 0 || line.startsWith("#")) continue
                    m[line.substring(0, i).trim()] = line.substring(i + 1).trim()
                }
            }
        } catch (_: IOException) {
        }
        return m
    }

    @JvmStatic
    fun read(d: File): Mod {
        val m = Mod()
        m.dir = d
        m.id = d.name
        val p = props(File(d, "module.prop"))
        val n = p["name"]
        m.name = if (n.isNullOrEmpty()) m.id else n
        p["version"]?.let { m.version = it }
        p["author"]?.let { m.author = it }
        p["description"]?.let { m.desc = it }
        return m
    }

    @JvmStatic
    fun clean(id: String): String {
        var s = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        while (s.startsWith(".")) s = s.substring(1)
        return if (s.isEmpty()) "modul" else s
    }

    @JvmStatic
    fun wipe(f: File) {
        f.listFiles()?.forEach { wipe(it) }
        f.delete()
    }

    @JvmStatic
    @Throws(IOException::class)
    fun install(dump: File, zip: File): Mod = install(dump, zip, null)

    @JvmStatic
    @Throws(IOException::class)
    fun install(dump: File, zip: File, pkg: String?): Mod {
        val root = root(dump)
        val tmp = File(root, ".tmp")
        wipe(tmp)
        tmp.mkdirs()
        try {
            ZipFile(zip).use { z ->
                var base = ""
                if (z.getEntry("module.prop") == null) {
                    for (e in Collections.list(z.entries())) {
                        val n = e.name
                        if (!e.isDirectory && n.endsWith("/module.prop") && n.indexOf('/') == n.lastIndexOf('/')) {
                            base = n.substring(0, n.length - "module.prop".length)
                            break
                        }
                    }
                }
                val canon = tmp.canonicalPath + File.separator
                for (e in Collections.list(z.entries())) {
                    var n = e.name
                    if (!n.startsWith(base)) continue
                    n = n.substring(base.length)
                    if (n.isEmpty()) continue
                    val f = File(tmp, n)
                    if (!f.canonicalPath.startsWith(canon)) throw IOException("isi ZIP tidak aman")
                    if (e.isDirectory) {
                        f.mkdirs()
                        continue
                    }
                    f.parentFile?.mkdirs()
                    z.getInputStream(e).use { inp ->
                        FileOutputStream(f).use { out ->
                            MainActivity.copy(inp, out)
                        }
                    }
                }
            }
        } catch (e: IOException) {
            wipe(tmp)
            throw e
        } catch (e: RuntimeException) {
            wipe(tmp)
            throw IOException(e.message)
        }
        var ok = File(tmp, "module.prop").isFile
        for (s in SCRIPTS) if (File(tmp, s).isFile) ok = true
        if (!ok) {
            wipe(tmp)
            throw IOException("bukan modul (tidak ada module.prop / script)")
        }
        var id = props(File(tmp, "module.prop"))["id"]
        id = clean(if (id.isNullOrEmpty()) zip.name.replace(Regex("(?i)\\.zip$"), "") else id)
        val dest = File(root, id)
        wipe(dest)
        if (!pkg.isNullOrEmpty()) {
            FileOutputStream(File(tmp, ".rxpkg")).use { it.write(pkg.toByteArray(Charsets.UTF_8)) }
        }
        if (!tmp.renameTo(dest)) {
            wipe(tmp)
            throw IOException("gagal menyimpan modul")
        }
        return read(dest)
    }

    /** Folder WebUI modul: webroot/ (kompatibel Magisk/KernelSU) atau webui/, harus punya index.html. */
    @JvmStatic
    fun webRoot(m: Mod): File? {
        for (n in arrayOf("webroot", "webui")) {
            val f = File(m.dir, n)
            if (File(f, "index.html").isFile) return f
        }
        return null
    }

    // ---- nilai setelan modul (dari WebUI), per modul dan per game ----
    private fun vPrefix(id: String, pkg: String): String = "modv:$id:$pkg:"

    @JvmStatic
    fun getVal(p: SharedPreferences, m: Mod, pkg: String, key: String): String? =
        p.getString(vPrefix(m.id, pkg) + key, null)

    @JvmStatic
    fun setVal(p: SharedPreferences, m: Mod, pkg: String, key: String, value: String) {
        if (key.isEmpty() || key.length > 64) return
        p.edit().putString(vPrefix(m.id, pkg) + key, value.take(2000)).apply()
    }

    @JvmStatic
    fun allVals(p: SharedPreferences, m: Mod, pkg: String): Map<String, String> {
        val pre = vPrefix(m.id, pkg)
        val out = LinkedHashMap<String, String>()
        for ((k, v) in p.all) {
            if (k.startsWith(pre) && v is String) out[k.substring(pre.length)] = v
        }
        return out
    }

    /** Skrip relatif di dalam folder modul (tanpa keluar folder), atau null. */
    @JvmStatic
    fun scriptFile(m: Mod, rel: String): File? {
        if (rel.isEmpty() || rel.startsWith("/") || rel.contains("\\")) return null
        return try {
            val f = File(m.dir, rel)
            val base = m.dir.canonicalPath + File.separator
            if (f.isFile && f.canonicalPath.startsWith(base)) f else null
        } catch (_: IOException) {
            null
        }
    }

    private fun envPart(env: Map<String, String>): String {
        val sb = StringBuilder()
        for ((k, v) in env) {
            val n = k.replace(Regex("[^A-Za-z0-9_]"), "_")
            if (n.isEmpty()) continue
            sb.append("RX_").append(n).append('=').append(q(v)).append(' ')
        }
        return sb.toString()
    }

    @JvmStatic
    fun remove(dump: File, pref: SharedPreferences, m: Mod, runUninstall: Boolean) {
        if (runUninstall && m.has("uninstall.sh")) {
            try {
                run(m, "uninstall.sh", null, 30)
            } catch (_: Exception) {
            }
        }
        wipe(m.dir)
        val ed = pref.edit()
        for (k in ArrayList(pref.all.keys)) {
            if (k.startsWith("mod:${m.id}:") || k.startsWith("modv:${m.id}:")) ed.remove(k)
        }
        ed.apply()
    }

    @JvmStatic
    fun enabled(p: SharedPreferences, m: Mod, pkg: String): Boolean =
        p.getBoolean("mod:${m.id}:$pkg", false)

    @JvmStatic
    fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    @JvmStatic
    @Throws(Exception::class)
    fun run(m: Mod, script: String, pkg: String?, secs: Int, env: Map<String, String> = emptyMap()): String {
        val d = m.dir.path
        val cmd = "cd ${q(d)} && MODDIR=${q(d)} MODPATH=${q(d)} GAME_PKG=${q(pkg ?: "")} ${envPart(env)}timeout $secs sh ${q(script)} 2>&1"
        return GameCfg.sh(cmd)
    }
}
