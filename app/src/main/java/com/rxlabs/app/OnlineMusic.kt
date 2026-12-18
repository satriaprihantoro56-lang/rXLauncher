package com.rxlabs.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Pencarian, resolver stream audio penuh (paralel + verifikasi HTTP Range), dan lirik tersinkron (lrclib.net). */
object OnlineMusic {
    class Track {
        @JvmField
        var id: String? = null

        @JvmField
        var title: String? = null

        @JvmField
        var artist: String? = null

        @JvmField
        var thumbUrl: String? = null

        @JvmField
        var durationMs: Long = 0L
    }

    class StreamResult(
        @JvmField val url: String,
        @JvmField val userAgent: String
    )

    class LyricLine(
        @JvmField val timeMs: Int,
        @JvmField val text: String
    )

    @JvmField
    val THUMB_CACHE = LruCache<String, Bitmap>(96)

    @JvmField
    val STREAM_CACHE = LruCache<String, StreamResult>(24)

    private val PIPED_HOSTS = arrayOf(
        "https://pipedapi.kavin.rocks",
        "https://api.piped.private.coffee",
        "https://pipedapi.adminforge.de"
    )
    private val INVIDIOUS_HOSTS = arrayOf(
        "https://inv.nadeko.net",
        "https://yewtu.be",
        "https://invidious.fdn.fr",
        "https://invidious.nerdvpn.de",
        "https://invidious.jing.rocks"
    )

    @Volatile
    private var cachedVisitorData = ""

    @JvmStatic
    fun warmVisitorData() {
        if (cachedVisitorData.isEmpty()) Thread { getVisitorData() }.start()
    }

    @JvmStatic
    fun prefetch(tr: Track?) {
        val id = tr?.id
        if (tr == null || id.isNullOrEmpty() || STREAM_CACHE.get(id) != null) return
        Thread {
            try {
                resolveStream(tr)
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun getVisitorData(): String {
        if (cachedVisitorData.isNotEmpty()) return cachedVisitorData
        try {
            val body = JSONObject()
            val ctx = JSONObject()
            val cli = JSONObject()
            cli.put("clientName", "WEB_REMIX")
            cli.put("clientVersion", "1.20241127.01.00")
            cli.put("hl", "id")
            cli.put("gl", "ID")
            ctx.put("client", cli)
            body.put("context", ctx)
            val raw = httpPost(
                "https://music.youtube.com/youtubei/v1/visitor_id?prettyPrint=false",
                body.toString(),
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
            )
            if (raw != null) {
                val rc = JSONObject(raw).optJSONObject("responseContext")
                if (rc != null) {
                    val vd = rc.optString("visitorData", "")
                    if (vd.isNotEmpty()) {
                        cachedVisitorData = vd
                        return vd
                    }
                }
            }
        } catch (_: Exception) {
        }
        return ""
    }

    @JvmStatic
    fun search(query: String?): MutableList<Track> {
        var q = query?.trim() ?: ""
        if (q.isEmpty()) q = "top hits indonesia pop"

        var res = searchYtMusic(q, true)
        if (res.size < 18) {
            val more = searchYtMusic(q, false)
            val seen = HashSet<String>()
            for (t in res) t.id?.let { seen.add(it) }
            for (t in more) {
                val id = t.id
                if (id != null && seen.add(id)) res.add(t)
                if (res.size >= 30) break
            }
        }
        if (res.isNotEmpty()) return res

        for (host in PIPED_HOSTS) {
            res = searchPiped(host, q)
            if (res.isNotEmpty()) return res
        }
        for (host in INVIDIOUS_HOSTS) {
            res = searchInvidious(host, q)
            if (res.isNotEmpty()) return res
        }
        return res
    }

    @JvmStatic
    fun evictStreamCache(id: String?) {
        if (!id.isNullOrEmpty()) STREAM_CACHE.remove(id)
    }

    /** Race paralel beberapa sumber sekaligus dan verifikasi HTTP Range 200/206 agar MediaPlayer tidak macet. */
    @JvmStatic
    fun resolveStream(tr: Track?): StreamResult? {
        val trId = tr?.id
        if (tr == null || trId.isNullOrEmpty()) return null
        val cached = STREAM_CACHE.get(trId)
        if (cached != null && probeStream(cached.url, cached.userAgent)) return cached

        val pool = Executors.newFixedThreadPool(8)
        val ecs = ExecutorCompletionService<StreamResult?>(pool)
        val tasks = ArrayList<Callable<StreamResult?>>()

        val vd = getVisitorData()
        tasks.add(Callable {
            val ua = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            val u = playerYt(trId, "IOS_PRODUCER", "0.147.945", "102", ua, vd, "Apple", "iPhone16,2", "iPhone", "18.3.2", 0, false)
            if (u != null) StreamResult(u, ua) else null
        })
        tasks.add(Callable {
            val ua = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            val u = playerYt(trId, "ANDROID_VR", "1.61.48", "28", ua, vd, "Oculus", "Quest 3", "Android", "12L", 32, false)
            if (u != null) StreamResult(u, ua) else null
        })
        tasks.add(Callable {
            val ua = "com.google.ios.youtube/20.03.2 (iPhone16,2; U; CPU iOS 18_2_0 like Mac OS X;)"
            val u = playerYt(trId, "IOS", "20.03.2", "5", ua, vd, "Apple", "iPhone16,2", "iPhone", "18.2.0", 0, false)
            if (u != null) StreamResult(u, ua) else null
        })
        tasks.add(Callable {
            val ua = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip"
            val u = playerYt(trId, "ANDROID_MUSIC", "7.29.52", "21", ua, vd, "Google", "Pixel 8", "Android", "14", 34, false)
            if (u != null) StreamResult(u, ua) else null
        })
        tasks.add(Callable {
            val ua = "com.google.android.youtube/19.29.37 (Linux; U; Android 14) gzip"
            val u = playerYt(trId, "ANDROID_TESTSUITE", "1.9", "30", ua, vd, "Google", "Pixel 8", "Android", "14", 34, false)
            if (u != null) StreamResult(u, ua) else null
        })
        tasks.add(Callable {
            val ua = "com.google.android.apps.youtube.creator/24.10.100 (Linux; U; Android 14) gzip"
            val u = playerYt(trId, "ANDROID_CREATOR", "24.10.100", "66", ua, vd, "Google", "Pixel 8", "Android", "14", 34, false)
            if (u != null) StreamResult(u, ua) else null
        })
        tasks.add(Callable {
            val ua = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            val u = playerYt(trId, "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "85", ua, vd, null, null, null, null, 0, true)
            if (u != null) StreamResult(u, ua) else null
        })
        for (host in PIPED_HOSTS) {
            tasks.add(Callable {
                val u = streamPiped(host, trId)
                if (u != null && probeStream(u, "Mozilla/5.0")) StreamResult(u, "Mozilla/5.0") else null
            })
        }
        for (host in INVIDIOUS_HOSTS) {
            tasks.add(Callable {
                val u = streamInvidious(host, trId)
                if (u != null && probeStream(u, "Mozilla/5.0")) StreamResult(u, "Mozilla/5.0") else null
            })
        }
        tasks.add(Callable {
            val u = streamSaavn(tr.title, tr.artist)
            if (u != null && probeStream(u, "Mozilla/5.0")) StreamResult(u, "Mozilla/5.0") else null
        })
        tasks.add(Callable {
            val u = streamAudius(tr.title, tr.artist)
            if (u != null && probeStream(u, "Mozilla/5.0")) StreamResult(u, "Mozilla/5.0") else null
        })

        val futures = ArrayList<Future<StreamResult?>>()
        for (c in tasks) futures.add(ecs.submit(c))

        var winner: StreamResult? = null
        val deadline = System.currentTimeMillis() + 12000
        for (i in futures.indices) {
            val rem = deadline - System.currentTimeMillis()
            if (rem <= 0) break
            try {
                val f = ecs.poll(rem, TimeUnit.MILLISECONDS) ?: break
                val r = f.get()
                if (r != null && r.url.isNotEmpty()) {
                    winner = r
                    break
                }
            } catch (_: Exception) {
            }
        }
        for (f in futures) f.cancel(true)
        pool.shutdownNow()

        if (winner != null) STREAM_CACHE.put(trId, winner)
        return winner
    }

    /** Pastikan URL audio benar-benar bisa diakses (HTTP 200/206, bukan HTML) sebelum diberikan ke MediaPlayer. */
    private fun probeStream(url: String, ua: String?): Boolean {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 1800
                readTimeout = 1800
                instanceFollowRedirects = true
                setRequestProperty("Range", "bytes=0-1023")
                if (!ua.isNullOrEmpty()) setRequestProperty("User-Agent", ua)
            }
            val code = c.responseCode
            if (code != 200 && code != 206) return false
            val ct = c.contentType
            if (ct != null && ct.lowercase(Locale.US).contains("text/html")) return false
            c.inputStream.use { `in` -> `in`.read() != -1 }
        } catch (_: Exception) {
            false
        } finally {
            c?.disconnect()
        }
    }

    @JvmStatic
    fun fetchLyrics(title: String?, artist: String?): MutableList<LyricLine> {
        val out = ArrayList<LyricLine>()
        if (title.isNullOrEmpty()) return out
        try {
            val cleanTitle = title.replace(Regex("\\s*\\([^)]*\\)"), "").trim()
            var url = "https://lrclib.net/api/get?track_name=${URLEncoder.encode(cleanTitle, "UTF-8")}&artist_name=${URLEncoder.encode(artist ?: "", "UTF-8")}"
            var raw = httpGet(url)
            if (raw == null) {
                url = "https://lrclib.net/api/search?q=${URLEncoder.encode("$cleanTitle ${artist ?: ""}", "UTF-8")}"
                val arrRaw = httpGet(url) ?: return out
                val arr = JSONArray(arrRaw)
                if (arr.length() == 0) return out
                raw = arr.getJSONObject(0).toString()
            }
            val o = JSONObject(raw)
            val synced = o.optString("syncedLyrics", "")
            if (synced.isNotEmpty()) {
                for (line in synced.split("\n")) {
                    val rb = line.indexOf(']')
                    if (line.startsWith("[") && rb > 1) {
                        val ts = line.substring(1, rb)
                        val txt = line.substring(rb + 1).trim()
                        val ms = parseLrcTime(ts)
                        if (ms >= 0 && txt.isNotEmpty()) out.add(LyricLine(ms, txt))
                    }
                }
            }
            if (out.isEmpty()) {
                val plain = o.optString("plainLyrics", "")
                for (line in plain.split("\n")) {
                    val s = line.trim()
                    if (s.isNotEmpty()) out.add(LyricLine(-1, s))
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    @JvmStatic
    fun translateLinesToId(lines: List<LyricLine>?): MutableList<String> {
        val out = ArrayList<String>()
        if (lines.isNullOrEmpty()) return out
        try {
            // Split into chunks to stay safely within GET URL limits
            val chunks = ArrayList<String>()
            val cur = StringBuilder()
            for (l in lines) {
                val txt = l.text.replace("\n", " ").trim()
                if (cur.isNotEmpty() && cur.length + txt.length + 1 > 900) {
                    chunks.add(cur.toString())
                    cur.setLength(0)
                }
                if (cur.isNotEmpty()) cur.append("\n")
                cur.append(txt)
            }
            if (cur.isNotEmpty()) chunks.add(cur.toString())

            for (ch in chunks) {
                val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=id&dt=t&q=${URLEncoder.encode(ch, "UTF-8")}"
                val raw = httpGet(url)
                if (raw.isNullOrEmpty()) return ArrayList()
                val root = JSONArray(raw)
                val segs = root.getJSONArray(0)
                val tr = StringBuilder()
                for (i in 0 until segs.length()) {
                    val seg = segs.getJSONArray(i)
                    if (!seg.isNull(0)) tr.append(seg.getString(0))
                }
                for (pt in tr.toString().split("\n")) out.add(pt.trim())
            }
        } catch (_: Throwable) {
            return ArrayList()
        }
        return out
    }

    private fun parseLrcTime(ts: String): Int = try {
        val p = ts.split(":")
        if (p.size != 2) -1
        else {
            val min = p[0].trim().toInt()
            val sec = p[1].trim().toDouble()
            (min * 60_000 + sec * 1000).toInt()
        }
    } catch (_: Exception) {
        -1
    }

    private fun searchYtMusic(q: String, songsOnly: Boolean): MutableList<Track> {
        val out = ArrayList<Track>()
        try {
            val body = JSONObject()
            val ctx = JSONObject()
            val cli = JSONObject()
            cli.put("clientName", "WEB_REMIX")
            cli.put("clientVersion", "1.20241127.01.00")
            cli.put("hl", "id")
            cli.put("gl", "ID")
            ctx.put("client", cli)
            body.put("context", ctx)
            body.put("query", q)
            if (songsOnly) body.put("params", "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D")

            val raw = httpPost(
                "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
                body.toString(),
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
            ) ?: return out
            collectMusicItems(JSONObject(raw), out, HashSet())
        } catch (_: Exception) {
        }
        return out
    }

    private fun collectMusicItems(node: Any?, out: MutableList<Track>, seen: MutableSet<String>) {
        if (out.size >= 30 || node == null) return
        if (node is JSONObject) {
            val renderer = node.optJSONObject("musicResponsiveListItemRenderer")
            if (renderer != null) {
                val tr = parseMusicRenderer(renderer)
                val id = tr?.id
                if (tr != null && id != null && seen.add(id)) out.add(tr)
            }
            val keys = node.keys()
            while (keys.hasNext()) collectMusicItems(node.opt(keys.next()), out, seen)
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) collectMusicItems(node.opt(i), out, seen)
        }
    }

    private fun parseMusicRenderer(r: JSONObject): Track? {
        return try {
        var videoId: String? = null
        val playlistItem = r.optJSONObject("playlistItemData")
        if (playlistItem != null) videoId = playlistItem.optString("videoId", "")
        if (videoId.isNullOrEmpty()) {
            videoId = r.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId", "")
        }
        if (videoId.isNullOrEmpty()) return null

        val flex = r.optJSONArray("flexColumns")
        if (flex == null || flex.length() == 0) return null
        val title = extractRunsText(flex.optJSONObject(0))
        if (title.isEmpty()) return null
        var artist = if (flex.length() > 1) extractRunsText(flex.optJSONObject(1)) else "YouTube Music"
        val dot = artist.indexOf(" • ")
        if (dot > 0) artist = artist.substring(0, dot).trim()

        var thumb = ""
        val ts = r.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        if (ts != null && ts.length() > 0) {
            thumb = ts.getJSONObject(ts.length() - 1).optString("url", "")
        }
        if (thumb.isEmpty()) thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        Track().apply {
            id = videoId
            this.title = title
            this.artist = if (artist.isEmpty()) "Music" else artist
            thumbUrl = thumb
        }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractRunsText(col: JSONObject?): String {
        val t = col?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text") ?: return ""
        val runs = t.optJSONArray("runs") ?: return t.optString("simpleText", "")
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            runs.optJSONObject(i)?.let { sb.append(it.optString("text", "")) }
        }
        return sb.toString().trim()
    }

    private fun playerYt(
        videoId: String,
        clientName: String,
        clientVer: String,
        clientId: String,
        ua: String,
        visitorData: String?,
        make: String?,
        model: String?,
        osName: String?,
        osVer: String?,
        sdk: Int,
        thirdParty: Boolean
    ): String? {
        return try {
        val body = JSONObject()
        val ctx = JSONObject()
        val cli = JSONObject()
        cli.put("clientName", clientName)
        cli.put("clientVersion", clientVer)
        cli.put("hl", "id")
        cli.put("gl", "ID")
        if (!visitorData.isNullOrEmpty()) cli.put("visitorData", visitorData)
        if (make != null) cli.put("deviceMake", make)
        if (model != null) cli.put("deviceModel", model)
        if (osName != null) cli.put("osName", osName)
        if (osVer != null) cli.put("osVersion", osVer)
        if (sdk > 0) cli.put("androidSdkVersion", sdk)
        ctx.put("client", cli)
        if (thirdParty) {
            val tp = JSONObject()
            tp.put("embedUrl", "https://www.youtube.com/")
            ctx.put("thirdParty", tp)
        }
        body.put("context", ctx)
        body.put("videoId", videoId)
        body.put("contentCheckOk", true)
        body.put("racyCheckOk", true)

        val apiUrl = if (clientName == "ANDROID_MUSIC") {
            "https://music.youtube.com/youtubei/v1/player?prettyPrint=false"
        } else {
            "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        }
        val raw = httpPostYt(apiUrl, body.toString(), ua, clientId, clientVer, visitorData, thirdParty) ?: return null
        val sd = JSONObject(raw).optJSONObject("streamingData") ?: return null
        var bestUrl: String? = null
        var bestBitrate = -1
        val af = sd.optJSONArray("adaptiveFormats")
        if (af != null) {
            for (i in 0 until af.length()) {
                val f = af.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType", "")
                val u = f.optString("url", "")
                if (u.isEmpty() || !mime.startsWith("audio/")) continue
                val br = f.optInt("bitrate", 0)
                val score = (if (mime.contains("audio/mp4")) 1_000_000 else 0) + br
                if (score > bestBitrate) {
                    bestBitrate = score
                    bestUrl = u
                }
            }
        }
        if (bestUrl != null && probeStream(bestUrl, ua)) return bestUrl
        val fmts = sd.optJSONArray("formats")
        if (fmts != null) {
            for (i in 0 until fmts.length()) {
                val f = fmts.optJSONObject(i) ?: continue
                val u = f.optString("url", "")
                if (u.isNotEmpty() && probeStream(u, ua)) return u
            }
        }
        null
        } catch (_: Exception) {
            null
        }
    }

    private fun searchPiped(host: String, q: String): MutableList<Track> {
        val out = ArrayList<Track>()
        try {
            val raw = httpGet("$host/search?q=${URLEncoder.encode(q, "UTF-8")}&filter=music_songs") ?: return out
            val items = JSONObject(raw).optJSONArray("items") ?: return out
            var i = 0
            while (i < items.length() && out.size < 25) {
                val o = items.optJSONObject(i)
                i++
                if (o == null) continue
                val url = o.optString("url", "")
                var vid = if (url.contains("v=")) url.substring(url.indexOf("v=") + 2) else ""
                if (vid.contains("&")) vid = vid.substring(0, vid.indexOf('&'))
                if (vid.isEmpty()) continue
                out.add(Track().apply {
                    id = vid
                    title = o.optString("title", "Unknown")
                    artist = o.optString("uploaderName", "Music")
                    thumbUrl = o.optString("thumbnail", "https://i.ytimg.com/vi/$vid/hqdefault.jpg")
                    durationMs = o.optLong("duration", 0) * 1000L
                })
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun streamPiped(host: String, videoId: String): String? = try {
        val raw = httpGet("$host/streams/${URLEncoder.encode(videoId, "UTF-8")}") ?: return null
        val arr = JSONObject(raw).optJSONArray("audioStreams") ?: return null
        var bestUrl: String? = null
        var bestScore = -1
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            var u = o.optString("url", "")
            val mime = o.optString("mimeType", "")
            if (u.isEmpty()) continue
            if (u.startsWith("/")) u = host + u
            val br = o.optInt("bitrate", 0)
            val score = (if (mime.contains("mp4") || mime.contains("m4a")) 1_000_000 else 0) + br
            if (score > bestScore) {
                bestScore = score
                bestUrl = u
            }
        }
        bestUrl
    } catch (_: Exception) {
        null
    }

    private fun searchInvidious(host: String, q: String): MutableList<Track> {
        val out = ArrayList<Track>()
        try {
            val raw = httpGet("$host/api/v1/search?q=${URLEncoder.encode(q, "UTF-8")}&type=video") ?: return out
            val arr = JSONArray(raw)
            var i = 0
            while (i < arr.length() && out.size < 25) {
                val o = arr.optJSONObject(i)
                i++
                if (o == null) continue
                val vid = o.optString("videoId", "")
                if (vid.isEmpty()) continue
                out.add(Track().apply {
                    id = vid
                    title = o.optString("title", "Unknown")
                    artist = o.optString("author", "Music")
                    thumbUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                    durationMs = o.optLong("lengthSeconds", 0) * 1000L
                })
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun streamInvidious(host: String, videoId: String): String? = try {
        val raw = httpGet("$host/api/v1/videos/${URLEncoder.encode(videoId, "UTF-8")}") ?: return null
        val af = JSONObject(raw).optJSONArray("adaptiveFormats") ?: return null
        var bestUrl: String? = null
        var bestScore = -1
        for (i in 0 until af.length()) {
            val f = af.optJSONObject(i) ?: continue
            val type = f.optString("type", "")
            var u = f.optString("url", "")
            if (u.isEmpty() || !type.startsWith("audio/")) continue
            if (u.startsWith("/")) u = host + u
            val br = f.optInt("bitrate", 0)
            val score = (if (type.contains("audio/mp4")) 1_000_000 else 0) + br
            if (score > bestScore) {
                bestScore = score
                bestUrl = u
            }
        }
        bestUrl
    } catch (_: Exception) {
        null
    }

    private fun streamSaavn(title: String?, artist: String?): String? {
        if (title.isNullOrEmpty()) return null
        val clean = title.replace(Regex("\\s*\\([^)]*\\)"), "").trim()
        val q = clean + if (!artist.isNullOrEmpty()) " $artist" else ""
        val hosts = arrayOf(
            "https://saavn.dev/api/search/songs?query=",
            "https://jiosaavn-api-privatecvc2.vercel.app/search/songs?query="
        )
        for (h in hosts) {
            try {
                val raw = httpGet("$h${URLEncoder.encode(q, "UTF-8")}&limit=3") ?: continue
                val root = JSONObject(raw)
                val data = root.optJSONObject("data")
                val results = data?.optJSONArray("results") ?: root.optJSONArray("results")
                if (results == null || results.length() == 0) continue
                val first = results.optJSONObject(0) ?: continue
                val rName = first.optString("name", first.optString("title", ""))
                if (!titleMatches(clean, rName)) continue
                val dl = first.optJSONArray("downloadUrl")
                if (dl != null && dl.length() > 0) {
                    val last = dl.getJSONObject(dl.length() - 1)
                    var u = last.optString("url", "")
                    if (u.isEmpty()) u = last.optString("link", "")
                    if (u.isNotEmpty()) return u
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun streamAudius(title: String?, artist: String?): String? {
        if (title.isNullOrEmpty()) return null
        return try {
            val clean = title.replace(Regex("\\s*\\([^)]*\\)"), "").trim()
            val q = clean + if (!artist.isNullOrEmpty()) " $artist" else ""
            val raw = httpGet("https://api.audius.co/v1/tracks/search?query=${URLEncoder.encode(q, "UTF-8")}&app_name=rXLauncher") ?: return null
            val data = JSONObject(raw).optJSONArray("data")
            if (data == null || data.length() == 0) return null
            val first = data.getJSONObject(0)
            val rTitle = first.optString("title", "")
            if (!titleMatches(clean, rTitle)) return null
            val id = first.optString("id", "")
            if (id.isEmpty()) return null
            "https://api.audius.co/v1/tracks/${URLEncoder.encode(id, "UTF-8")}/stream?app_name=rXLauncher"
        } catch (_: Exception) {
            null
        }
    }

    private fun titleMatches(expected: String?, actual: String?): Boolean {
        if (expected == null || actual == null) return false
        val e = expected.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), " ").trim()
        val a = actual.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), " ").trim()
        if (e.isEmpty() || a.isEmpty()) return false
        val words = e.split(Regex("\\s+"))
        var hits = 0
        var total = 0
        for (w in words) {
            if (w.length < 3) continue
            total++
            if (a.contains(w)) hits++
        }
        return total > 0 && hits * 2 >= total
    }

    @JvmStatic
    fun fetchThumb(url: String?): Bitmap? {
        if (url.isNullOrEmpty()) return null
        val cached = THUMB_CACHE.get(url)
        if (cached != null) return cached
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (c.responseCode != 200) return null
            c.inputStream.use { `in` ->
                val raw = BitmapFactory.decodeStream(`in`) ?: return null
                val w = raw.width
                val h = raw.height
                var bmp = raw
                if (w > 240 || h > 240) {
                    val sc = Math.min(240f / w, 240f / h)
                    bmp = Bitmap.createScaledBitmap(raw, Math.max(1, Math.round(w * sc)), Math.max(1, Math.round(h * sc)), true)
                    if (bmp !== raw) raw.recycle()
                }
                THUMB_CACHE.put(url, bmp)
                bmp
            }
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    private fun httpGet(url: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 4500
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            }
            if (c.responseCode != 200) return null
            readAll(c.inputStream)
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    private fun httpPostYt(
        url: String,
        json: String,
        ua: String,
        clientId: String?,
        clientVer: String?,
        visitorData: String?,
        sendOrigin: Boolean
    ): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 3500
                readTimeout = 4500
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", ua)
                if (sendOrigin) setRequestProperty("Origin", "https://www.youtube.com")
                if (clientId != null) setRequestProperty("X-YouTube-Client-Name", clientId)
                if (clientVer != null) setRequestProperty("X-YouTube-Client-Version", clientVer)
                if (!visitorData.isNullOrEmpty()) setRequestProperty("X-Goog-Visitor-Id", visitorData)
            }
            c.outputStream.use { os -> os.write(json.toByteArray(StandardCharsets.UTF_8)) }
            if (c.responseCode != 200) return null
            readAll(c.inputStream)
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    private fun httpPost(url: String, json: String, ua: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 3500
                readTimeout = 4500
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", ua)
            }
            c.outputStream.use { os -> os.write(json.toByteArray(StandardCharsets.UTF_8)) }
            if (c.responseCode != 200) return null
            readAll(c.inputStream)
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    @Throws(IOException::class)
    private fun readAll(`in`: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var n: Int
        while (`in`.read(buf).also { n = it } > 0) out.write(buf, 0, n)
        return out.toString("UTF-8")
    }
}
