package com.rxlabs.app

import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Color
import android.net.Uri
import android.view.KeyEvent
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * WebUI modul: halaman HTML milik modul (webroot/index.html) tampil layar penuh.
 * Halaman dilayani dari https://rx.mod/ (hanya dari folder modul); jaringan lain diblokir.
 * Objek `rx` (assets/rxweb/rx.js) menjadi jembatan ke launcher: setelan per modul & per game, dan jalankan skrip modul.
 */
internal class ModWebUi private constructor(
    private val a: MainActivity,
    private val m: Mods.Mod,
    private val pkg: String
) {
    companion object {
        const val HOST = "rx.mod"

        @JvmStatic
        fun open(a: MainActivity, m: Mods.Mod, pkg: String) {
            if (m.webRoot() == null) {
                a.toast(a.t("Modul ini tidak punya WebUI", "This mod has no WebUI"))
                return
            }
            ModWebUi(a, m, pkg)
        }
    }

    private val web: File = m.webRoot()!!
    private var dialog: Dialog? = null
    private var wv: WebView? = null
    private val builtin = HashMap<String, ByteArray>()

    init {
        build()
    }

    private fun asset(name: String): ByteArray? = try {
        a.assets.open(name).use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun build() {
        val dlg = Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        dialog = dlg
        dlg.window?.attributes?.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS

        val col = a.box(LinearLayout.VERTICAL)
        val bar = a.box(LinearLayout.HORIZONTAL).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(6))
        }
        bar.addView(a.circleButton("back") {
            Sfx.back()
            close()
        })
        val names = a.box(LinearLayout.VERTICAL).apply { setPadding(a.dp(8), 0, 0, 0) }
        names.addView(a.text(m.name, 18, MainActivity.TEXT).apply {
            typeface = a.font(2)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        names.addView(a.text("WebUI", 11, MainActivity.DIM))
        bar.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(bar, LinearLayout.LayoutParams(-1, -2))

        val w = WebView(a)
        wv = w
        w.setBackgroundColor(Color.TRANSPARENT)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.setGeolocationEnabled(false)
        s.mediaPlaybackRequiresUserGesture = true
        w.addJavascriptInterface(Bridge(), "__rx")
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean =
                !(r.url.scheme == "https" && r.url.host == HOST)

            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse = serve(r)
        }
        col.addView(w, LinearLayout.LayoutParams(-1, 0, 1f))

        val holder = FrameLayout(a)
        holder.setBackgroundColor(a.themeBgColor())
        holder.addView(a.lqBackdrop(), FrameLayout.LayoutParams(-1, -1))
        holder.addView(col, FrameLayout.LayoutParams(-1, -1))
        holder.setOnApplyWindowInsetsListener { v, ins ->
            val c = ins.getInsets(WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars())
            v.setPadding(c.left, ins.safeTop(v), c.right, c.bottom)
            ins
        }
        dlg.setContentView(holder)
        dlg.setOnKeyListener { _, key, e ->
            if (key == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP) {
                    val v = wv
                    if (v != null && v.canGoBack()) v.goBack() else {
                        Sfx.back()
                        close()
                    }
                }
                true
            } else {
                false
            }
        }
        dlg.show()
        a.immerse(dlg.window)
        Fx.sheetIn(col)
        w.loadUrl("https://$HOST/")
    }

    private fun close() {
        val w = wv
        wv = null
        if (w != null) {
            try {
                w.stopLoading()
                w.removeJavascriptInterface("__rx")
                (w.parent as? android.view.ViewGroup)?.removeView(w)
                w.destroy()
            } catch (_: Throwable) {
            }
        }
        try {
            dialog?.dismiss()
        } catch (_: Throwable) {
        }
        dialog = null
    }

    // ---------- pelayan file ----------

    private fun resp(mime: String, code: Int, reason: String, data: ByteArray, html: Boolean): WebResourceResponse {
        val h = HashMap<String, String>()
        h["Cache-Control"] = "no-store"
        if (html) {
            h["Content-Security-Policy"] =
                "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; connect-src 'self'; frame-src 'none'; object-src 'none'"
        }
        val enc = if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") || mime.contains("svg")) "UTF-8" else null
        return WebResourceResponse(mime, enc, code, reason, h, ByteArrayInputStream(data))
    }

    private fun deny(): WebResourceResponse = resp("text/plain", 403, "Forbidden", ByteArray(0), false)
    private fun missing(): WebResourceResponse = resp("text/plain", 404, "Not Found", ByteArray(0), false)

    private fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "text/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "wasm" -> "application/wasm"
            "otf" -> "font/otf"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "ttf" -> "font/ttf"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    private fun serve(r: WebResourceRequest): WebResourceResponse {
        val u: Uri = r.url
        if (u.scheme != "https" || u.host != HOST || r.method != "GET") return deny()
        var path = u.path ?: "/"
        if (path.startsWith("/_rx/")) return serveBuiltin(path.removePrefix("/_rx/"))
        if (path == "/" || path.isEmpty()) path = "/index.html"
        return try {
            val f = File(web, path.trimStart('/'))
            val base = web.canonicalPath + File.separator
            if (!f.canonicalPath.startsWith(base)) return deny()
            if (!f.isFile) return missing()
            val mime = mimeOf(f.name)
            if (mime == "text/html") {
                val html = inject(f.readText(Charsets.UTF_8))
                resp(mime, 200, "OK", html.toByteArray(Charsets.UTF_8), true)
            } else {
                resp(mime, 200, "OK", f.readBytes(), false)
            }
        } catch (_: Throwable) {
            missing()
        }
    }

    private fun serveBuiltin(name: String): WebResourceResponse {
        val key = when {
            name == "rx.js" || name == "rx.css" || name == "base.css" -> "rxweb/$name"
            Regex("fonts/InterDisplay-(Regular|SemiBold|Bold)\\.otf").matches(name) -> name
            else -> return missing()
        }
        val data = builtin.getOrPut(name) { asset(key) ?: return missing() }
        return resp(mimeOf(name), 200, "OK", data, false)
    }

    /** Sisipkan viewport, gaya dasar, dan jembatan rx.js ke <head>. */
    private fun inject(html: String): String {
        val tag = "<meta name=\"color-scheme\" content=\"dark\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\">" +
            "<link rel=\"stylesheet\" href=\"/_rx/base.css\">" +
            "<script src=\"/_rx/rx.js\"></script>"
        val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
        if (head != null) {
            val i = head.range.last + 1
            return html.substring(0, i) + tag + html.substring(i)
        }
        val body = Regex("<body[^>]*>", RegexOption.IGNORE_CASE).find(html)
        if (body != null) {
            val i = body.range.first
            return html.substring(0, i) + "<head>" + tag + "</head>" + html.substring(i)
        }
        return "<head>$tag</head>$html"
    }

    // ---------- jembatan JS ----------

    private inner class Bridge {
        @JavascriptInterface
        fun get(k: String): String? = Mods.getVal(a.pref, m, pkg, k)

        @JavascriptInterface
        fun set(k: String, v: String) {
            Mods.setVal(a.pref, m, pkg, k, v)
        }

        @JavascriptInterface
        fun getAll(): String {
            val o = JSONObject()
            for ((k, v) in Mods.allVals(a.pref, m, pkg)) o.put(k, v)
            return o.toString()
        }

        @JavascriptInterface
        fun info(): String = JSONObject()
            .put("pkg", pkg)
            .put("mod", m.id)
            .put("name", m.name)
            .put("version", m.version)
            .put("lang", if (a.pref.getInt("lang", 1) == 1) "en" else "id")
            .put("env", GameCfg.env)
            .put("envReady", GameCfg.envReady(a.pref))
            .toString()

        @JavascriptInterface
        fun toast(s: String) {
            a.toast(s)
        }

        @JavascriptInterface
        fun close() {
            a.runOnUiThread { this@ModWebUi.close() }
        }

        @JavascriptInterface
        fun run(id: Int, script: String, argsJson: String) {
            Thread {
                var ok = true
                var out: String
                try {
                    if (Mods.scriptFile(m, script) == null) throw IOException(a.t("Skrip tidak valid: ", "Invalid script: ") + script)
                    if (!GameCfg.envReady(a.pref)) {
                        throw IOException(a.t("Lingkungan (Shizuku/Root) belum aktif", "Environment (Shizuku/Root) is not active"))
                    }
                    val env = LinkedHashMap<String, String>(Mods.allVals(a.pref, m, pkg))
                    val j = JSONObject(argsJson)
                    for (k in j.keys()) env[k] = j.get(k).toString()
                    out = Mods.run(m, script, pkg, 60, env)
                } catch (e: Throwable) {
                    ok = false
                    out = e.message ?: e.toString()
                }
                val js = "window.__rxDone($id,$ok,${JSONObject.quote(out)})"
                a.runOnUiThread { wv?.evaluateJavascript(js, null) }
            }.start()
        }
    }
}
