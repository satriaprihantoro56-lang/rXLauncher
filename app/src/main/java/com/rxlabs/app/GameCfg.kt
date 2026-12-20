package com.rxlabs.app

import android.content.SharedPreferences
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.regex.Pattern
import rikka.shizuku.Shizuku

/**
 * Konfigurasi per game (layar, refresh rate, FPS, CPU/GPU, booster).
 */
internal object GameCfg {
    @JvmField val SCALE = intArrayOf(100, 90, 80, 70, 60)
    @JvmField val HZ = intArrayOf(0, 60, 90, 120)
    @JvmField val FPS = intArrayOf(0, 30, 45, 60, 90)
    @JvmField val MODE = arrayOf("standard", "performance", "battery")
    private const val APPLIED = "gc:applied"
    private const val PREV = "gc:prev"
    private const val PKG = "gc:pkg"

    @JvmStatic
    fun key(pkg: String, k: String): String = "cfg:$pkg:$k"

    @JvmStatic
    fun custom(p: SharedPreferences, pkg: String): Boolean {
        for (k in arrayOf("res", "hz", "fps", "mode")) if (p.getInt(key(pkg, k), 0) != 0) return true
        for (k in arrayOf("noanim", "perf", "thermal", "ram", "prio", "dnd")) if (p.getBoolean(key(pkg, k), false)) return true
        if (pxEnabled(p, pkg)) return true
        return false
    }

    /** Lingkungan eksekusi: "shizuku" (default) atau "root". ADB masih coming soon. */
    @Volatile
    var env: String = "shizuku"

    @JvmStatic
    fun loadEnv(p: SharedPreferences) {
        env = p.getString("env", "shizuku") ?: "shizuku"
        if (env != "root" && env != "shizuku") env = "shizuku"
    }

    @JvmStatic
    fun envReady(p: SharedPreferences): Boolean {
        loadEnv(p)
        return if (env == "root") rootOk() else Shiz.state() == Shiz.READY
    }

    @JvmStatic
    fun rootOk(): Boolean = try {
        val pr = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        val o = pr.inputStream.bufferedReader().readText()
        pr.waitFor() == 0 && o.contains("uid=0")
    } catch (_: Throwable) {
        false
    }

    /** Jalankan command di lingkungan terpilih (blocking, panggil dari thread background). */
    @JvmStatic
    @Throws(Exception::class)
    fun sh(cmd: String): String {
        if (env == "root") {
            val pr = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            val out = pr.inputStream.bufferedReader().readText()
            pr.waitFor()
            return out.trim()
        }
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val pr = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        Thread {
            try {
                pr.errorStream.use { e -> while (e.read() >= 0) { } }
            } catch (_: IOException) {
            }
        }.start()
        val out = StringBuilder()
        BufferedReader(InputStreamReader(pr.inputStream)).use { r ->
            var l: String?
            while (r.readLine().also { l = it } != null) out.append(l).append('\n')
        }
        pr.waitFor()
        return out.toString().trim()
    }

    /** Jalankan satu command dari UI; hasilnya null jika sukses, atau pesan galat. */
    @JvmStatic
    fun run(pref: SharedPreferences, cmd: String): String? {
        if (!envReady(pref)) return "env"
        return try {
            sh(cmd)
            null
        } catch (e: Throwable) {
            (e.message ?: e).toString()
        }
    }

    // ===== Memory Bloat: pilih app yang dibersihkan / dihentikan =====
    private const val BLOAT_CLEAN = "bloat:clean"
    private const val BLOAT_STOP = "bloat:stop"
    private val PKG_OK = Regex("^[A-Za-z0-9_.]+$")

    private fun bloatGet(p: SharedPreferences, k: String): MutableSet<String> =
        HashSet(p.getStringSet(k, emptySet()) ?: emptySet())

    /** 0 = tidak dipilih, 1 = bersihkan (kill + cache), 2 = hentikan paksa. */
    @JvmStatic
    fun bloatMode(p: SharedPreferences, pkg: String): Int = when {
        bloatGet(p, BLOAT_STOP).contains(pkg) -> 2
        bloatGet(p, BLOAT_CLEAN).contains(pkg) -> 1
        else -> 0
    }

    @JvmStatic
    fun bloatSetMode(p: SharedPreferences, pkg: String, mode: Int) {
        val c = bloatGet(p, BLOAT_CLEAN)
        val s = bloatGet(p, BLOAT_STOP)
        c.remove(pkg)
        s.remove(pkg)
        if (mode == 1) c.add(pkg)
        if (mode == 2) s.add(pkg)
        p.edit().putStringSet(BLOAT_CLEAN, c).putStringSet(BLOAT_STOP, s).apply()
    }

    @JvmStatic
    fun bloatClear(p: SharedPreferences) {
        p.edit().remove(BLOAT_CLEAN).remove(BLOAT_STOP).apply()
    }

    /** Hitungan (bersihkan, hentikan). */
    @JvmStatic
    fun bloatCounts(p: SharedPreferences): Pair<Int, Int> =
        bloatGet(p, BLOAT_CLEAN).size to bloatGet(p, BLOAT_STOP).size

    /** Command shell untuk semua app terpilih; string kosong bila tidak ada pilihan. */
    @JvmStatic
    fun bloatCmd(p: SharedPreferences, skip: Set<String>): String {
        val c = StringBuilder()
        for (k in bloatGet(p, BLOAT_CLEAN)) {
            if (k in skip || !PKG_OK.matches(k)) continue
            c.append("am kill ").append(k).append(" 2>/dev/null;")
            c.append("pm clear --cache-only ").append(k).append(" 2>/dev/null;")
        }
        for (k in bloatGet(p, BLOAT_STOP)) {
            if (k in skip || !PKG_OK.matches(k)) continue
            c.append("am force-stop ").append(k).append(" 2>/dev/null;")
        }
        return c.toString()
    }

    // ===== Pixel Labs (ANGLE feature override) =====
    /** Nama level slider; indeks level = nilai forceTextureLodOffset (0..4). */
    @JvmField val PX_LEVELS = arrayOf("Original", "Light", "Retro", "Blocky", "Extreme")
    @JvmField val PX_PRESETS = arrayOf("Original", "Smooth", "Retro", "Full Blocky", "Custom")
    const val PX_CUSTOM = 4

    /** Nilai tiap preset (selain Custom): level, sharp pixel, hard distance steps. */
    private val PX_VALUES = arrayOf(
        Triple(0, false, false),
        Triple(1, false, false),
        Triple(2, true, false),
        Triple(3, true, true)
    )

    @JvmStatic
    fun pxKey(pkg: String, k: String): String = "px:$k:$pkg"

    @JvmStatic
    fun pxEnabled(p: SharedPreferences, pkg: String): Boolean = p.getBoolean(pxKey(pkg, "enabled"), false)

    @JvmStatic
    fun pxPreset(p: SharedPreferences, pkg: String): Int = p.getInt(pxKey(pkg, "preset"), 0).coerceIn(0, PX_CUSTOM)

    @JvmStatic
    fun pxLevel(p: SharedPreferences, pkg: String): Int = p.getInt(pxKey(pkg, "level"), 0).coerceIn(0, PX_LEVELS.lastIndex)

    @JvmStatic
    fun pxSharp(p: SharedPreferences, pkg: String): Boolean = p.getBoolean(pxKey(pkg, "sharp"), false)

    @JvmStatic
    fun pxHard(p: SharedPreferences, pkg: String): Boolean = p.getBoolean(pxKey(pkg, "hard"), false)

    /** Simpan nilai preset (bukan Custom) ke pref. */
    @JvmStatic
    fun pxSelectPreset(p: SharedPreferences, pkg: String, preset: Int) {
        val ed = p.edit().putInt(pxKey(pkg, "preset"), preset)
        if (preset != PX_CUSTOM) {
            val v = PX_VALUES[preset]
            ed.putInt(pxKey(pkg, "level"), v.first)
                .putBoolean(pxKey(pkg, "sharp"), v.second)
                .putBoolean(pxKey(pkg, "hard"), v.third)
        }
        ed.apply()
    }

    @JvmStatic
    fun pxClear(p: SharedPreferences, pkg: String) {
        val ed = p.edit()
        for (k in arrayOf("enabled", "preset", "level", "sharp", "hard")) ed.remove(pxKey(pkg, k))
        ed.apply()
    }

    /** String untuk debug.angle.feature_overrides_enabled, atau null jika Pixel Labs mati. */
    @JvmStatic
    fun angleOverrides(p: SharedPreferences, pkg: String): String? {
        if (!pxEnabled(p, pkg)) return null
        return (if (pxSharp(p, pkg)) "forceNearestFiltering:" else "") +
            "disableAnisotropicFiltering:forceTextureLodOffset" + pxLevel(p, pkg) +
            (if (pxHard(p, pkg)) ":hardDistanceSteps" else "")
    }

    private fun angleSet(pkg: String, ov: String): String =
        "settings put global angle_gl_driver_selection_pkgs $pkg;" +
            "settings put global angle_gl_driver_selection_values angle;" +
            "setprop debug.angle.feature_overrides_enabled \"$ov\";" +
            "am force-stop $pkg;"

    private fun angleReset(): String =
        "settings delete global angle_gl_driver_selection_values;" +
            "settings delete global angle_gl_driver_selection_pkgs;" +
            "setprop debug.angle.feature_overrides_enabled \"\";"

    private fun even(v: Int): Int = v - (v % 2)

    private fun put(ns: String, name: String, value: String?): String =
        if (value.isNullOrEmpty() || value == "null") "settings delete $ns $name;"
        else "settings put $ns $name $value;"

    private fun at(a: Array<String>, i: Int): String = if (i < a.size) a[i].trim() else ""

    @JvmStatic
    @Synchronized
    fun apply(pref: SharedPreferences, pkg: String): String? {
        if (!custom(pref, pkg)) return null
        if (!envReady(pref)) return "env"
        return try {
            restore(pref)
            val res = pref.getInt(key(pkg, "res"), 0)
            val hz = pref.getInt(key(pkg, "hz"), 0)
            val fps = pref.getInt(key(pkg, "fps"), 0)
            val mode = pref.getInt(key(pkg, "mode"), 0)
            val noanim = pref.getBoolean(key(pkg, "noanim"), false)
            val perf = pref.getBoolean(key(pkg, "perf"), false)
            val thermal = pref.getBoolean(key(pkg, "thermal"), false)
            val ram = pref.getBoolean(key(pkg, "ram"), false)
            val prio = pref.getBoolean(key(pkg, "prio"), false)
            val dnd = pref.getBoolean(key(pkg, "dnd"), false)

            val prev = sh(
                "settings get system min_refresh_rate; settings get system peak_refresh_rate;" +
                    "settings get global window_animation_scale; settings get global transition_animation_scale;" +
                    "settings get global animator_duration_scale; settings get global zen_mode"
            )
            val done = ArrayList<String>()
            val c = StringBuilder()

            if (res > 0 && res < SCALE.size) {
                val m = Pattern.compile("Physical size: (\\d+)x(\\d+)").matcher(sh("wm size"))
                if (m.find()) {
                    val w = even(m.group(1)!!.toInt() * SCALE[res] / 100)
                    val h = even(m.group(2)!!.toInt() * SCALE[res] / 100)
                    c.append("wm size ").append(w).append('x').append(h).append(';')
                    done.add("res")
                }
            }
            if (hz > 0) {
                c.append("settings put system min_refresh_rate ").append(HZ[hz]).append(';')
                c.append("settings put system peak_refresh_rate ").append(HZ[hz]).append(';')
                done.add("hz")
            }
            if (noanim) {
                c.append("settings put global window_animation_scale 0;settings put global transition_animation_scale 0;settings put global animator_duration_scale 0;")
                done.add("anim")
            }
            if (mode > 0 || fps > 0) {
                c.append("cmd game set --mode ").append(MODE[mode])
                if (fps > 0) c.append(" --fps ").append(FPS[fps])
                c.append(' ').append(pkg).append(';')
                done.add("game")
            }
            if (perf) {
                c.append("cmd power set-fixed-performance-mode-enabled true;")
                done.add("perf")
            }
            if (thermal) {
                c.append("cmd thermalservice override-status 0;")
                done.add("thermal")
            }
            if (dnd) {
                c.append("cmd notification set_dnd priority;")
                done.add("dnd")
            }
            val ov = angleOverrides(pref, pkg)
            if (ov != null) {
                c.append(angleSet(pkg, ov))
                done.add("angle")
            }
            if (ram) {
                val bc = bloatCmd(pref, setOf(pkg, "com.rxlabs.app"))
                c.append(if (bc.isNotEmpty()) bc else "am kill-all;")
            }
            if (prio) c.append("cmd deviceidle whitelist +").append(pkg).append(";am set-standby-bucket ").append(pkg).append(" active;")

            pref.edit().putString(PREV, prev).putString(PKG, pkg).putString(APPLIED, done.joinToString(",")).apply()
            if (c.isNotEmpty()) sh(c.toString())
            null
        } catch (e: Throwable) {
            (e.message ?: e).toString()
        }
    }

    @JvmStatic
    @Synchronized
    fun restore(pref: SharedPreferences): Boolean {
        val items = pref.getString(APPLIED, "") ?: ""
        if (items.isEmpty()) return true
        if (!envReady(pref)) return false
        val pkg = pref.getString(PKG, "") ?: ""
        val prev = (pref.getString(PREV, "") ?: "").split("\n").toTypedArray()
        val c = StringBuilder()
        for (it in items.split(",")) {
            when (it) {
                "res" -> c.append("wm size reset;")
                "hz" -> c.append(put("system", "min_refresh_rate", at(prev, 0))).append(put("system", "peak_refresh_rate", at(prev, 1)))
                "anim" -> c.append(put("global", "window_animation_scale", at(prev, 2)))
                    .append(put("global", "transition_animation_scale", at(prev, 3)))
                    .append(put("global", "animator_duration_scale", at(prev, 4)))
                "game" -> c.append("cmd game reset ").append(pkg).append(';')
                "angle" -> c.append(angleReset())
                "perf" -> c.append("cmd power set-fixed-performance-mode-enabled false;")
                "thermal" -> c.append("cmd thermalservice reset;")
                "dnd" -> {
                    val z = at(prev, 5)
                    c.append("cmd notification set_dnd ").append(
                        when (z) {
                            "1" -> "priority"
                            "2" -> "none"
                            "3" -> "alarms"
                            else -> "off"
                        }
                    ).append(';')
                }
            }
        }
        return try {
            if (c.isNotEmpty()) sh(c.toString())
            pref.edit().remove(APPLIED).remove(PREV).remove(PKG).apply()
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Dipanggil saat kembali ke launcher: pulihkan sistem dan kembalikan Pixel Labs ke default. */
    @JvmStatic
    fun restoreIfNeeded(a: MainActivity) {
        if ((a.pref.getString(APPLIED, "") ?: "").isEmpty()) return
        val pkg = a.pref.getString(PKG, "") ?: ""
        Thread {
            if (restore(a.pref)) {
                pxClear(a.pref, pkg)
                a.toast(a.t("Pengaturan game dipulihkan", "Game settings restored"))
            }
        }.start()
    }
}
