package nsun5.port.launcher.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executors

class MusicService : Service() {
    private var player: MediaPlayer? = null
    private var eq: Equalizer? = null

    @Volatile
    private var proxySocket: ServerSocket? = null
    private var index = 0
    private var errors = 0
    private var playGen = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        eqPreset = getSharedPreferences("nsun5_launcher_prefs", MODE_PRIVATE).getInt("music:eq", 0)
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        val a = if (intent == null) "stop" else intent.action.toString()
        if (a == "stop" || queue.isEmpty()) {
            stopAndClear()
            return START_NOT_STICKY
        }
        notifyNow()
        when (a) {
            "seek" -> {
                seekTo(intent?.getIntExtra("i", 0) ?: 0)
                return START_NOT_STICKY
            }
            "play" -> {
                errors = 0
                play(intent?.getIntExtra("i", 0) ?: 0)
            }
            "shuffle" -> {
                errors = 0
                play(Random().nextInt(queue.size))
            }
            "next" -> play(index + 1)
            "prev" -> play(index - 1)
            else -> {
                val p = player
                if (p == null) play(index)
                else if (p.isPlaying) {
                    p.pause()
                    isPlaying = false
                } else {
                    p.start()
                    isPlaying = true
                }
            }
        }
        notifyNow()
        notifyUi()
        return START_NOT_STICKY
    }

    private fun applyEqualizer() {
        val p = player ?: return
        try {
            if (eq == null) {
                eq = Equalizer(0, p.audioSessionId)
            }
            val curEq = eq ?: return
            if (eqPreset == 0) {
                curEq.enabled = false
                return
            }
            curEq.enabled = true
            val bands = curEq.numberOfBands
            val range = curEq.bandLevelRange
            val maxLvl: Short = if (range != null && range.size > 1) range[1] else 1500
            val minLvl: Short = if (range != null && range.isNotEmpty()) range[0] else -1500
            for (b in 0 until bands) {
                val bs = b.toShort()
                val freq = curEq.getCenterFreq(bs) / 1000
                var level: Short = 0
                if (eqPreset == 1) {
                    if (freq <= 150) level = (maxLvl * 0.65f).toInt().toShort()
                    else if (freq <= 400) level = (maxLvl * 0.30f).toInt().toShort()
                    else if (freq >= 4000) level = (maxLvl * 0.12f).toInt().toShort()
                } else if (eqPreset == 2) {
                    if (freq <= 150) level = (minLvl * 0.25f).toInt().toShort()
                    else if (freq in 800..3500) level = (maxLvl * 0.48f).toInt().toShort()
                    else if (freq >= 6000) level = (maxLvl * 0.22f).toInt().toShort()
                }
                curEq.setBandLevel(bs, level)
            }
        } catch (_: Throwable) {
        }
    }

    private fun play(i: Int) {
        if (queue.isEmpty()) return
        index = Math.floorMod(i, queue.size)
        val tr = queue[index]
        currentIndex = index
        currentId = tr.id ?: ""
        isPlaying = false
        isLoading = true
        lastError = ""
        lastPosMs = 0
        lastDurMs = tr.durationMs.toInt()
        val gen = ++playGen
        release()
        notifyNow()
        notifyUi()

        Thread {
            val res = OnlineMusic.resolveStream(tr)
            if (gen != playGen) return@Thread
            if (res == null || res.url.isEmpty()) {
                MAIN.post {
                    if (gen != playGen) return@post
                    isLoading = false
                    lastError = "Stream tidak tersedia / unavailable"
                    android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(this, "Gagal memutar / Failed: ${tr.title}", android.widget.Toast.LENGTH_SHORT).show() }
                    notifyNow()
                    notifyUi()
                }
                return@Thread
            }
            MAIN.post {
                if (gen != playGen) return@post
                startMediaPlayer(tr, res, gen)
            }
        }.start()
    }

    private fun startMediaPlayer(tr: OnlineMusic.Track, res: OnlineMusic.StreamResult, gen: Int) {
        release()
        val p = MediaPlayer()
        player = p
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        p.setVolume(1.0f, 1.0f)
        try {
            val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
            if (am != null && android.os.Build.VERSION.SDK_INT >= 26) {
                val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(true)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener {  }
                    .build()
                am.requestAudioFocus(req)
            }
        } catch (_: Exception) {
        }
        try {
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
        } catch (_: Throwable) {
        }
        p.setOnPreparedListener { mp ->
            if (gen != playGen) return@setOnPreparedListener
            errors = 0
            isLoading = false
            lastError = ""
            lastDurMs = Math.max(0, mp.duration)
            applyEqualizer()
            try {
                mp.start()
            } catch (e: Throwable) {
                isLoading = false
                isPlaying = false
                lastError = "Gagal memulai pemutaran: ${e.message}"
                notifyNow()
                notifyUi()
                return@setOnPreparedListener
            }
            isPlaying = true
            val sp = getSharedPreferences("nsun5_launcher_prefs", MODE_PRIVATE)
            sp.edit().putInt("music:plays", sp.getInt("music:plays", 0) + 1).apply()
            notifyNow()
            notifyUi()
            if (queue.size > 1) OnlineMusic.prefetch(queue[Math.floorMod(index + 1, queue.size)])
        }
        p.setOnCompletionListener {
            if (gen == playGen) play(if (repeatOne) index else index + 1)
        }
        p.setOnErrorListener { _, w, _ ->
            if (gen != playGen) return@setOnErrorListener true
            OnlineMusic.evictStreamCache(tr.id)
            isLoading = false
            isPlaying = false
            lastError = "Lagu tidak dapat diputar ($w)"
            notifyNow()
            notifyUi()
            true
        }
        try {
            val localUrl = startProxy(res.url, res.userAgent, gen)
            p.setDataSource(localUrl)
            p.prepareAsync()
            MAIN.postDelayed({
                if (gen == playGen && isLoading) {
                    OnlineMusic.evictStreamCache(tr.id)
                    isLoading = false
                    isPlaying = false
                    lastError = "Timeout memuat stream / Stream timeout"
                    release()
                    notifyUi()
                }
            }, 20000)
        } catch (e: Exception) {
            isLoading = false
            isPlaying = false
            lastError = e.message.toString()
            notifyUi()
            android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(this, "Gagal / Failed: ${tr.title}", android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    private fun action(label: String, cmd: String, code: Int): Notification.Action {
        val intent = Intent(this, MusicService::class.java).setAction(cmd)
        val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE
        } else {
            0
        }
        val p = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, code, intent, flags)
        } else {
            PendingIntent.getService(this, code, intent, flags)
        }
        return Notification.Action.Builder(null, label, p).build()
    }

    private fun notifyNow() {
        val nm = getSystemService(NotificationManager::class.java)
        val nb = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            nm?.createNotificationChannel(
                NotificationChannel("music", "NSUN5 Music", NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, "music")
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val tr = currentTrack()
        val title = tr?.title ?: "NSUN5 Music"
        val sub = tr?.artist ?: ""
        nb.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .addAction(action("Prev", "prev", 1))
            .addAction(action(if (isPlaying) "Pause" else "Play", "toggle", 2))
            .addAction(action("Next", "next", 3))
            .addAction(action("Stop", "stop", 4))
            .setOngoing(true)
        if (sub.isNotEmpty()) nb.setContentText(sub)
        startForeground(1, nb.build())
    }

    private fun release() {
        val oldEq = eq
        eq = null
        if (oldEq != null) try {
            oldEq.release()
        } catch (_: Exception) {
        }
        val old = player
        player = null
        val ss = proxySocket
        proxySocket = null
        if (old != null || ss != null) {
            Thread {
                if (old != null) try {
                    old.release()
                } catch (_: Exception) {
                }
                if (ss != null) try {
                    ss.close()
                } catch (_: Exception) {
                }
            }.start()
        }
    }

    @Throws(IOException::class)
    private fun startProxy(remoteUrl: String, ua: String?, gen: Int): String {
        val ss = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        proxySocket = ss
        val port = ss.localPort
        Thread {
            while (gen == playGen && proxySocket === ss && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    Thread { handleProxyClient(client, remoteUrl, ua) }.start()
                } catch (_: Exception) {
                    break
                }
            }
        }.start()
        return "http://127.0.0.1:$port/audio"
    }

    private fun handleProxyClient(client: Socket, remoteUrl: String, ua: String?) {
        var conn: HttpURLConnection? = null
        try {
            val br = BufferedReader(InputStreamReader(client.getInputStream()))
            var line: String?
            var range: String? = null
            while (br.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                if (line!!.lowercase(Locale.US).startsWith("range:")) {
                    range = line!!.substring(6).trim()
                }
            }
            conn = (URL(remoteUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 10000
                instanceFollowRedirects = true
                if (!ua.isNullOrEmpty()) setRequestProperty("User-Agent", ua)
                if (range != null) setRequestProperty("Range", range)
            }
            val code = conn.responseCode
            val statusLine = if (code == 206) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"
            var ct = conn.contentType
            if (ct.isNullOrEmpty()) ct = "audio/mp4"
            val hdr = StringBuilder(statusLine)
            hdr.append("Content-Type: ").append(ct).append("\r\n")
            hdr.append("Accept-Ranges: bytes\r\n")
            val cr = conn.getHeaderField("Content-Range")
            if (cr != null) hdr.append("Content-Range: ").append(cr).append("\r\n")
            val cl = conn.contentLengthLong
            if (cl > 0) hdr.append("Content-Length: ").append(cl).append("\r\n")
            hdr.append("Connection: close\r\n\r\n")

            val out = client.getOutputStream()
            out.write(hdr.toString().toByteArray(Charsets.US_ASCII))
            val `in` = if (code >= 400) conn.errorStream else conn.inputStream
            if (`in` != null) {
                val buf = ByteArray(32768)
                var n: Int
                while (`in`.read(buf).also { n = it } > 0) out.write(buf, 0, n)
                `in`.close()
            }
            out.flush()
        } catch (_: Exception) {
        } finally {
            conn?.disconnect()
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun stopAndClear() {
        playGen++
        isPlaying = false
        isLoading = false
        currentId = ""
        currentIndex = -1
        lastPosMs = 0
        lastDurMs = 0
        release()
        notifyUi()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopAndClear()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        playGen++
        isPlaying = false
        isLoading = false
        notifyUi()
        release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        @JvmField
        val queue: MutableList<OnlineMusic.Track> = ArrayList()

        @JvmField
        @Volatile
        var currentIndex = -1

        @JvmField
        @Volatile
        var currentId = ""

        @JvmField
        @Volatile
        var isPlaying = false

        @JvmField
        @Volatile
        var isLoading = false

        @JvmField
        @Volatile
        var repeatOne = false

        @JvmField
        @Volatile
        var lastPosMs = 0

        @JvmField
        @Volatile
        var lastDurMs = 0

        @JvmField
        @Volatile
        var lastError = ""

        @JvmField
        @Volatile
        var onUpdate: Runnable? = null

        @JvmField
        @Volatile
        var onIslandUpdate: Runnable? = null

        @JvmField
        @Volatile
        var onOverlayUpdate: Runnable? = null

        private val MAIN = Handler(Looper.getMainLooper())
        private var instance: MusicService? = null

        @JvmField
        @Volatile
        var eqPreset = 0

        @JvmField
        @Volatile
        var sleepEndMs = 0L
        private var sleepTask: Runnable? = null

        @Volatile
        private var lastPosSyncMs = 0L
        private val POS_EXEC = Executors.newSingleThreadExecutor()

        @JvmStatic
        fun toggleRepeatOne() {
            repeatOne = !repeatOne
            notifyUi()
        }

        @JvmStatic
        fun setSleepTimerMinutes(ctx: Context, minutes: Int) {
            sleepTask?.let {
                MAIN.removeCallbacks(it)
                sleepTask = null
            }
            if (minutes <= 0) {
                sleepEndMs = 0L
                notifyUi()
                return
            }
            sleepEndMs = System.currentTimeMillis() + minutes * 60_000L
            val app = ctx.applicationContext
            val task = Runnable {
                sleepEndMs = 0L
                sleepTask = null
                val s = instance
                if (s != null) s.stopAndClear()
                else {
                    try {
                        app.startForegroundService(Intent(app, MusicService::class.java).setAction("stop"))
                    } catch (_: Exception) {
                    }
                }
            }
            sleepTask = task
            MAIN.postDelayed(task, minutes * 60_000L)
            notifyUi()
        }

        @JvmStatic
        fun getSleepRemainingMin(): Int {
            val rem = sleepEndMs - System.currentTimeMillis()
            if (rem <= 0L) return 0
            return Math.ceil(rem / 60_000.0).toInt()
        }

        @JvmStatic
        fun send(c: Context, action: String, i: Int) {
            val intent = Intent(c, MusicService::class.java).setAction(action).putExtra("i", i)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                c.startForegroundService(intent)
            } else {
                c.startService(intent)
            }
        }

        @JvmStatic
        fun seekTo(ms: Int) {
            val p = instance?.player ?: return
            try {
                p.seekTo(ms)
                lastPosMs = ms
                notifyUi()
            } catch (_: Exception) {
            }
        }

        @JvmStatic
        fun currentPosMs(): Int {
            val s = instance
            val now = System.currentTimeMillis()
            val p = s?.player
            if (p != null && isPlaying && !isLoading && now - lastPosSyncMs > 100) {
                lastPosSyncMs = now
                POS_EXEC.execute {
                    try {
                        if (isPlaying && !isLoading && p === instance?.player) {
                            lastPosMs = p.currentPosition
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            return lastPosMs
        }

        @JvmStatic
        fun currentDurMs(): Int = lastDurMs

        @JvmStatic
        fun currentTrack(): OnlineMusic.Track? {
            val i = currentIndex
            return if (i in 0 until queue.size) queue[i] else null
        }

        @JvmStatic
        @Synchronized
        fun addToQueue(tr: OnlineMusic.Track?) {
            if (tr == null) return
            queue.add(tr)
            notifyUi()
        }

        @JvmStatic
        @Synchronized
        fun removeFromQueue(idx: Int) {
            if (idx < 0 || idx >= queue.size || idx == currentIndex) return
            queue.removeAt(idx)
            if (idx < currentIndex) {
                currentIndex--
                instance?.index = currentIndex
            }
            notifyUi()
        }

        @JvmStatic
        fun notifyUi() {
            onUpdate?.let { MAIN.post(it) }
            onIslandUpdate?.let { MAIN.post(it) }
            onOverlayUpdate?.let { MAIN.post(it) }
        }
    }
}
