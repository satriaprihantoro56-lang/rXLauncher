package com.rxlabs.app

import android.content.Context
import android.content.SharedPreferences
import java.io.*
import java.util.*

/** Pengelola library/plugin native (.so) bergaya AML per game. */
object Libs {
    class Lib {
        @JvmField var name: String = ""
        @JvmField var abi: String? = null
        @JvmField var file: File? = null
        @JvmField var size: Long = 0L
    }

    @JvmStatic
    fun dir(root: File, pkg: String): File = File(File(File(File(root, "Android"), "data"), pkg), "mods")

    @JvmStatic
    fun list(root: File, pkg: String): List<Lib> {
        val out = ArrayList<Lib>()
        val fs = dir(root, pkg).listFiles { f ->
            f.isFile && (f.name.endsWith(".so") || f.name.endsWith(".so.disabled"))
        } ?: return out
        Arrays.sort(fs)
        for (f in fs) {
            val l = Lib()
            l.file = f
            val fn = f.name
            l.name = if (fn.endsWith(".so.disabled")) fn.substring(0, fn.length - ".disabled".length) else fn
            l.size = f.length()
            l.abi = elfAbi(f)
            out.add(l)
        }
        return out
    }

    @JvmStatic
    fun elfAbi(f: File): String? {
        val h = ByteArray(20)
        try {
            FileInputStream(f).use { inp ->
                if (inp.read(h) < 20) return null
            }
        } catch (_: IOException) {
            return null
        }
        if (h[0] != 0x7F.toByte() || h[1] != 'E'.code.toByte() || h[2] != 'L'.code.toByte() || h[3] != 'F'.code.toByte()) return null
        val mach = (h[18].toInt() and 0xFF) or ((h[19].toInt() and 0xFF) shl 8)
        return when (mach) {
            183 -> "arm64-v8a (64-bit)"
            40 -> "armeabi-v7a (32-bit)"
            62 -> "x86_64 (64-bit)"
            3 -> "x86 (32-bit)"
            else -> if (h[4].toInt() == 2) "64-bit ELF" else "32-bit ELF"
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun install(root: File, pkg: String, src: File): Lib {
        val abi = elfAbi(src) ?: throw IOException("bukan file library ELF (.so) yang valid")
        val d = dir(root, pkg)
        d.mkdirs()
        var name = src.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (!name.endsWith(".so")) name += ".so"
        val dst = File(d, name)
        val dis = File(d, "$name.disabled")
        if (dis.exists()) dis.delete()
        if (src.canonicalPath != dst.canonicalPath) {
            if (dst.exists()) dst.delete()
            if (!src.renameTo(dst)) {
                FileInputStream(src).use { inp ->
                    FileOutputStream(dst).use { out ->
                        MainActivity.copy(inp, out)
                    }
                }
                src.delete()
            }
        }
        return Lib().apply {
            file = dst
            this.name = name
            size = dst.length()
            this.abi = abi
        }
    }

    @JvmStatic
    fun remove(pref: SharedPreferences, l: Lib, pkg: String) {
        l.file?.delete()
        pref.edit().remove("lib:$pkg:${l.name}").apply()
    }

    @JvmStatic
    fun enabled(p: SharedPreferences, l: Lib, pkg: String): Boolean {
        val fileOn = l.file?.name?.endsWith(".so") == true
        return fileOn && p.getBoolean("lib:$pkg:${l.name}", true)
    }

    @JvmStatic
    fun setEnabled(p: SharedPreferences, l: Lib, pkg: String, on: Boolean) {
        p.edit().putBoolean("lib:$pkg:${l.name}", on).apply()
        val cur = l.file ?: return
        val target = File(cur.parentFile, if (on) l.name else "${l.name}.disabled")
        if (cur != target && cur.exists()) {
            if (target.exists()) target.delete()
            if (cur.renameTo(target)) l.file = target
        }
    }

    @JvmStatic
    fun loadNow(c: Context, l: Lib): String? = try {
        val priv = File(c.filesDir, "rxlibs")
        priv.mkdirs()
        val dst = File(priv, l.name)
        FileInputStream(l.file).use { inp ->
            FileOutputStream(dst).use { out ->
                MainActivity.copy(inp, out)
            }
        }
        dst.setReadable(true, false)
        dst.setExecutable(true, false)
        System.load(dst.absolutePath)
        null
    } catch (e: Throwable) {
        (e.message ?: e).toString()
    }

    @JvmStatic
    fun hasRoot(): Boolean = try {
        ProcessBuilder("su", "-c", "id").start().waitFor() == 0
    } catch (_: Exception) {
        false
    }

    @JvmStatic
    @Throws(Exception::class)
    fun runPrivileged(cmd: String): String {
        if (hasRoot()) {
            ProcessBuilder("su", "-c", cmd).start().waitFor()
            return ""
        }
        if (Shiz.state() == Shiz.READY) return GameCfg.sh(cmd)
        throw Exception("butuh Root (su) atau Shizuku")
    }

    @JvmStatic
    fun apply(root: File, pref: SharedPreferences, pkg: String) {
        val on = list(root, pkg).filter { enabled(pref, it, pkg) }
        if (on.isEmpty()) return
        try {
            val preload = on.mapNotNull { it.file?.absolutePath }.joinToString(":")
            val prop = "wrap.$pkg"
            if (prop.length <= 31) {
                runPrivileged("setprop $prop ${Mods.q("LD_PRELOAD=$preload")}")
                pref.edit().putString("lib:applied", pkg).apply()
            }
        } catch (_: Exception) {
        }
    }

    @JvmStatic
    fun restore(pref: SharedPreferences) {
        val pkg = pref.getString("lib:applied", "") ?: ""
        if (pkg.isEmpty()) return
        try {
            val prop = "wrap.$pkg"
            if (prop.length <= 31) runPrivileged("setprop $prop ''")
            pref.edit().remove("lib:applied").apply()
        } catch (_: Exception) {
        }
    }
}
