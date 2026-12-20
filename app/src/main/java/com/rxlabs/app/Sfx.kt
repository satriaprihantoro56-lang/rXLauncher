package com.rxlabs.app

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Audio 100% Kotlin murni (tanpa file mp3/wav):
 *
 * - Click / Back / Tick : ketukan kaca lembut, SATU nada tetap (tanpa glide turun, tanpa gema),
 *   attack halus, decay pendek, low-pass. Tidak ada "bloop" gelembung.
 * - Game : arpeggio chime tiga nada yang hangat dengan reverb tipis.
 * - Ambient : file ogg yang ditanam di AmbientData.kt (fallback: synth lama) / dulu: pad tenang register tengah-tinggi (tidak ada nada di bawah ~290 Hz, jadi tidak
 *   ada dengung radiator) + petikan pentatonik jarang yang jatuh pelan dalam ruang reverb.
 *   Tanpa noise sama sekali (tidak ada desis TV). Loop 40 detik mulus (ekor reverb dibungkus).
 */
internal object Sfx {
    private const val SR = 32000      // sample rate efek
    private const val AR = 24000      // sample rate ambient
    private const val AMB_SECS = 40

    private class Bank(val tracks: Array<AudioTrack>, val gain: Float) {
        var next = 0
    }

    private var clickB: Bank? = null
    private var backB: Bank? = null
    private var tickB: Bank? = null
    private var gameB: Bank? = null

    @Volatile private var ambientTrack: AudioTrack? = null
    @Volatile private var ambientBuilding = false
    @Volatile private var wantAmbient = false
    private var ambientPlaying = false
    private var ambientVol = 0f

    private var pref: SharedPreferences? = null
    private var muteUntil: Long = 0
    private var lastClick = 0L
    private val ui = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------------------------------
    //  Init
    // ---------------------------------------------------------------------------------------

    @JvmStatic
    fun init(ctx: Context, p: SharedPreferences) {
        init(p)
    }

    @JvmStatic
    fun init(p: SharedPreferences) {
        pref = p
        if (clickB != null) return
        try {
            clickB = bank(2, 1f, stereoOf(tap(698.46, 150, 0.026, 0.0045, 0.34), 0.0))      // F5
            backB = bank(2, 1f, stereoOf(tap(466.16, 190, 0.034, 0.0065, 0.32), 0.0))       // Bb4, lebih rendah & sedikit lebih lembut
            tickB = bank(3, 1f, stereoOf(tap(932.33, 90, 0.016, 0.0035, 0.16), 0.0))        // Bb5 sangat halus
            gameB = bank(2, 1f, buildGameChime())
        } catch (_: Throwable) {
            clickB = null
        }
        buildAmbientAsync()
    }

    // ---------------------------------------------------------------------------------------
    //  Synth dasar
    // ---------------------------------------------------------------------------------------

    private val TAB = FloatArray(8193).also {
        for (i in it.indices) it[i] = sin(2.0 * PI * i / 8192.0).toFloat()
    }

    /** sin dengan fase dalam siklus (0..1), tabel + interpolasi linear. */
    private fun fsin(cycles: Double): Float {
        var c = cycles - Math.floor(cycles)
        c *= 8192.0
        val i = c.toInt()
        val f = (c - i).toFloat()
        return TAB[i] + (TAB[i + 1] - TAB[i]) * f
    }

    /**
     * Ketukan kaca lembut. Satu nada tetap (tidak ada pitch glide).
     * atk = detik attack (raised-cosine, bebas klik), tau = konstanta decay detik.
     */
    private fun tap(f: Double, ms: Int, tau: Double, atk: Double, amp: Double): FloatArray {
        val n = SR * ms / 1000
        val out = FloatArray(n)
        val ratios = doubleArrayOf(1.0, 2.0, 3.0)
        val amps = doubleArrayOf(1.0, 0.20, 0.05)
        val taus = doubleArrayOf(1.0, 0.55, 0.30)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val a = if (t < atk) 0.5 - 0.5 * Math.cos(PI * t / atk) else 1.0
            var s = 0.0
            for (k in ratios.indices) {
                s += fsin(f * ratios[k] * t) * amps[k] * exp(-t / (tau * taus[k]))
            }
            out[i] = (s * a * amp).toFloat()
        }
        lowpass(out, 3200.0, SR)
        fadeTail(out, 0.012, SR)
        return out
    }

    /** Lonceng/kalimba lembut untuk chime & petikan. */
    private fun bellInto(
        l: FloatArray, r: FloatArray, rate: Int, f: Double, startSec: Double, lenSec: Double,
        tau: Double, atk: Double, amp: Double, pan: Double, circular: Boolean
    ) {
        val n = l.size
        val s0 = (startSec * rate).toInt()
        val cnt = (lenSec * rate).toInt()
        val gl = amp * Math.cos((pan + 1.0) * PI / 4.0)
        val gr = amp * Math.sin((pan + 1.0) * PI / 4.0)
        for (i in 0 until cnt) {
            var idx = s0 + i
            if (idx >= n) {
                if (!circular) break
                idx %= n
            }
            val t = i.toDouble() / rate
            val a = if (t < atk) 0.5 - 0.5 * Math.cos(PI * t / atk) else 1.0
            val body = fsin(f * t) * exp(-t / tau) +
                0.14f * fsin(f * 2.0 * t) * exp(-t / (tau * 0.55)) +
                0.04f * fsin(f * 3.0 * t) * exp(-t / (tau * 0.30))
            val e = if (t > lenSec - 0.25) ((lenSec - t) / 0.25).coerceIn(0.0, 1.0) else 1.0
            val s = body * a * e
            l[idx] += (s * gl).toFloat()
            r[idx] += (s * gr).toFloat()
        }
    }

    private fun lowpass(x: FloatArray, fc: Double, rate: Int) {
        val a = (1.0 - exp(-2.0 * PI * fc / rate)).toFloat()
        var y = 0f
        for (i in x.indices) {
            y += a * (x[i] - y)
            x[i] = y
        }
    }

    private fun fadeTail(x: FloatArray, sec: Double, rate: Int) {
        val m = min(x.size, (sec * rate).toInt())
        for (i in 0 until m) {
            val g = i.toFloat() / m
            x[x.size - 1 - i] *= g * g * (3f - 2f * g)
        }
    }

    private fun stereoOf(mono: FloatArray, pan: Double): Pair<FloatArray, FloatArray> {
        val gl = Math.cos((pan + 1.0) * PI / 4.0).toFloat() * 1.4142f
        val gr = Math.sin((pan + 1.0) * PI / 4.0).toFloat() * 1.4142f
        val l = FloatArray(mono.size)
        val r = FloatArray(mono.size)
        for (i in mono.indices) {
            l[i] = mono[i] * gl
            r[i] = mono[i] * gr
        }
        return l to r
    }

    // ---------------------------------------------------------------------------------------
    //  Reverb stereo ringan (4 comb + 2 allpass per kanal)
    // ---------------------------------------------------------------------------------------

    private class Comb(val d: Int, val fb: Float, val damp: Float) {
        val buf = FloatArray(d)
        var p = 0
        var lp = 0f
        fun proc(x: Float): Float {
            val y = buf[p]
            lp = y * (1f - damp) + lp * damp
            buf[p] = x + lp * fb
            if (++p >= d) p = 0
            return y
        }
    }

    private class Allpass(val d: Int, val g: Float) {
        val buf = FloatArray(d)
        var p = 0
        fun proc(x: Float): Float {
            val b = buf[p]
            val y = b - g * x
            buf[p] = x + g * b
            if (++p >= d) p = 0
            return y
        }
    }

    /** Mengembalikan (wet) saja, panjang sama dengan input. */
    private fun reverbWet(inL: FloatArray, inR: FloatArray, rate: Int, fb: Float, damp: Float): Pair<FloatArray, FloatArray> {
        val sc = rate / 44100.0
        fun mk(spread: Int): Pair<Array<Comb>, Array<Allpass>> {
            val c = arrayOf(1557, 1617, 1491, 1422).map { Comb(((it + spread) * sc).toInt(), fb, damp) }.toTypedArray()
            val a = arrayOf(556, 441).map { Allpass(((it + spread) * sc).toInt(), 0.5f) }.toTypedArray()
            return c to a
        }
        val (cl, al) = mk(0)
        val (cr, ar) = mk(23)
        val n = inL.size
        val oL = FloatArray(n)
        val oR = FloatArray(n)
        for (i in 0 until n) {
            val xl = inL[i] * 0.25f
            val xr = inR[i] * 0.25f
            var sl = 0f
            var sr = 0f
            for (k in 0 until 4) {
                sl += cl[k].proc(xl)
                sr += cr[k].proc(xr)
            }
            for (k in 0 until 2) {
                sl = al[k].proc(sl)
                sr = ar[k].proc(sr)
            }
            oL[i] = sl
            oR[i] = sr
        }
        return oL to oR
    }

    // ---------------------------------------------------------------------------------------
    //  Game chime
    // ---------------------------------------------------------------------------------------

    private fun buildGameChime(): Pair<FloatArray, FloatArray> {
        val secs = 1.9
        val n = (SR * secs).toInt()
        val l = FloatArray(n)
        val r = FloatArray(n)
        // D5 - F#5 - A5 - D6, lembut dan naik pelan
        bellInto(l, r, SR, 587.33, 0.000, 1.2, 0.38, 0.006, 0.26, -0.25, false)
        bellInto(l, r, SR, 739.99, 0.085, 1.2, 0.38, 0.006, 0.22, 0.10, false)
        bellInto(l, r, SR, 880.00, 0.170, 1.3, 0.42, 0.006, 0.22, -0.10, false)
        bellInto(l, r, SR, 1174.66, 0.255, 1.4, 0.50, 0.008, 0.16, 0.30, false)
        val (wl, wr) = reverbWet(l, r, SR, 0.80f, 0.45f)
        for (i in 0 until n) {
            l[i] = l[i] * 0.85f + wl[i] * 0.55f
            r[i] = r[i] * 0.85f + wr[i] * 0.55f
        }
        normalize(l, r, 0.42f)
        fadeTail(l, 0.08, SR)
        fadeTail(r, 0.08, SR)
        return l to r
    }

    private fun normalize(l: FloatArray, r: FloatArray, peak: Float) {
        var m = 1e-6f
        for (i in l.indices) {
            m = max(m, max(abs(l[i]), abs(r[i])))
        }
        val g = peak / m
        for (i in l.indices) {
            l[i] *= g
            r[i] *= g
        }
    }

    // ---------------------------------------------------------------------------------------
    //  Ambient (pad tenang + petikan jarang, loop mulus)
    // ---------------------------------------------------------------------------------------

    private fun buildAmbientAsync() {
        if (ambientTrack != null || ambientBuilding) return
        ambientBuilding = true
        Thread {
            try {
                val t = buildAmbient()
                ambientTrack = t
                ui.post {
                    if (wantAmbient) startAmbient()
                }
            } catch (_: Throwable) {
            } finally {
                ambientBuilding = false
            }
        }.also {
            it.priority = Thread.MIN_PRIORITY
            it.name = "rx-ambient-synth"
        }.start()
    }

    /** Ambient = file ogg yang ditanam di AmbientData.kt (didecode ke PCM, loop mulus). Gagal -> synth lama. */
    private fun buildAmbient(): AudioTrack {
        return try {
            buildAmbientFromOgg()
        } catch (_: Throwable) {
            buildAmbientSynth()
        }
    }

    private fun buildAmbientFromOgg(): AudioTrack {
        val ex = MediaExtractor()
        ex.setDataSource(AmbientData.MemSource(AmbientData.bytes()))
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                ex.selectTrack(i); fmt = f; break
            }
        }
        if (fmt == null) { ex.release(); throw IllegalStateException("no audio track") }
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val out = java.io.ByteArrayOutputStream(8 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        try {
            while (!outDone) {
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val sz = ex.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi >= 0) {
                    if (info.size > 0) {
                        val ob = codec.getOutputBuffer(oi)!!
                        val chunk = ByteArray(info.size)
                        ob.position(info.offset); ob.get(chunk, 0, info.size)
                        out.write(chunk)
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = codec.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        } finally {
            try { codec.stop() } catch (_: Throwable) {}
            codec.release()
            ex.release()
        }

        val raw = out.toByteArray()
        val bb = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val src = ShortArray(bb.remaining()); bb.get(src)
        // paksa stereo
        val pcm: ShortArray = if (ch == 2) src else if (ch == 1) {
            ShortArray(src.size * 2).also { for (i in src.indices) { it[2 * i] = src[i]; it[2 * i + 1] = src[i] } }
        } else {
            val frames = src.size / ch
            ShortArray(frames * 2).also { for (i in 0 until frames) { it[2 * i] = src[i * ch]; it[2 * i + 1] = src[i * ch + 1] } }
        }
        val frames = pcm.size / 2
        if (frames < rate) throw IllegalStateException("decoded too short")
        AmbientData.release()

        // Naikkan level ambient: normalisasi puncak ke ~92% (maks +9.5 dB), tanpa clipping.
        var peak = 1
        for (v in pcm) {
            val a = if (v < 0) -v.toInt() else v.toInt()
            if (a > peak) peak = a
        }
        val boost = min(3.0f, 0.92f * 32767f / peak)
        if (boost > 1.05f) {
            for (i in pcm.indices) {
                val x = (pcm[i] * boost).toInt()
                pcm[i] = (if (x > 32767) 32767 else if (x < -32768) -32768 else x).toShort()
            }
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setLoopPoints(0, frames, -1)
        track.setVolume(0f)
        return track
    }

    private fun buildAmbientSynth(): AudioTrack {
        val n = AR * AMB_SECS
        val l = FloatArray(n)
        val r = FloatArray(n)
        val rnd = Random(20260)

        // Pad: swell sin^2 yang saling menimpa. Semua nada >= D4 (tanpa dengung rendah).
        // (freq, mulai, durasi, pan, amp)
        // 9 nada berjarak sama (40/9 dtk) dengan durasi 4x jarak: jendela sin^2 yang saling menimpa
        // menjumlah ke nilai konstan, jadi volume pad stabil, tidak ada lembah/denyut.
        val sp = AMB_SECS / 9.0
        val padNotes = doubleArrayOf(293.66, 440.00, 739.99, 329.63, 493.88, 880.00, 293.66, 369.99, 587.33)
        val padAmps = doubleArrayOf(0.46, 0.40, 0.27, 0.44, 0.38, 0.25, 0.44, 0.38, 0.30)
        val padPans = doubleArrayOf(-0.35, 0.35, 0.05, 0.30, -0.30, -0.05, -0.30, 0.30, 0.00)
        val pads = Array(9) { k -> doubleArrayOf(padNotes[k], k * sp, 4.0 * sp, padPans[k], padAmps[k]) }
        for ((pi, p) in pads.withIndex()) {
            val f = p[0]
            val start = (p[1] * AR).toInt()
            val cnt = (p[2] * AR).toInt()
            val gl = p[4] * Math.cos((p[3] + 1.0) * PI / 4.0)
            val gr = p[4] * Math.sin((p[3] + 1.0) * PI / 4.0)
            val trPh = pi * 1.7
            val det = f * 1.0034 // chorus sangat halus (partner lemah), bukan tremolo
            for (i in 0 until cnt) {
                val u = i.toDouble() / cnt
                val s0 = sin(PI * u)
                val env = s0 * s0
                val t = i.toDouble() / AR
                val trem = 1.0 + 0.07 * sin(2.0 * PI * 0.11 * t + trPh)
                val v = (fsin(f * t) * 0.80 + fsin(det * t) * 0.14 +
                    0.16 * fsin(2.0 * f * t) + 0.05 * fsin(3.0 * f * t)) * env * trem
                val idx = (start + i) % n
                l[idx] += (v * gl).toFloat()
                r[idx] += (v * gr).toFloat()
            }
        }

        // Petikan pentatonik jarang
        val scale = doubleArrayOf(587.33, 659.25, 739.99, 880.00, 987.77, 1108.73, 1174.66)
        var t0 = 1.6
        var last = -1
        while (t0 < AMB_SECS - 2.0) {
            var k = rnd.nextInt(scale.size)
            if (k == last) k = (k + 2) % scale.size
            last = k
            bellInto(
                l, r, AR, scale[k], t0, 4.6, 1.15, 0.010,
                0.075 + rnd.nextDouble() * 0.07, rnd.nextDouble() * 1.4 - 0.7, true
            )
            t0 += 2.8 + rnd.nextDouble() * 2.2
        }

        // Normalisasi dry, lalu reverb dua putaran supaya ekornya membungkus mulus ke awal loop
        normalize(l, r, 0.55f)
        val dl = FloatArray(n * 2)
        val dr = FloatArray(n * 2)
        System.arraycopy(l, 0, dl, 0, n); System.arraycopy(l, 0, dl, n, n)
        System.arraycopy(r, 0, dr, 0, n); System.arraycopy(r, 0, dr, n, n)
        val (wl, wr) = reverbWet(dl, dr, AR, 0.86f, 0.42f)
        for (i in 0 until n) {
            l[i] = l[i] * 0.62f + wl[n + i] * 0.95f
            r[i] = r[i] * 0.62f + wr[n + i] * 0.95f
        }
        normalize(l, r, 0.40f)

        val pcm = ShortArray(n * 2)
        for (i in 0 until n) {
            pcm[2 * i] = (l[i] * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            pcm[2 * i + 1] = (r[i] * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(AR)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setLoopPoints(0, n, -1)
        track.setVolume(0f)
        return track
    }

    // ---------------------------------------------------------------------------------------
    //  Pemutaran
    // ---------------------------------------------------------------------------------------

    private fun bank(count: Int, gain: Float, st: Pair<FloatArray, FloatArray>): Bank {
        val l = st.first
        val r = st.second
        val pcm = ShortArray(l.size * 2)
        for (i in l.indices) {
            pcm[2 * i] = (l[i] * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            pcm[2 * i + 1] = (r[i] * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
        val tracks = Array(count) {
            val b = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
            try {
                b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            } catch (_: Throwable) {
            }
            val t = b.build()
            t.write(pcm, 0, pcm.size)
            t
        }
        return Bank(tracks, gain)
    }

    private fun play(b: Bank?, vol: Float) {
        val p = pref ?: return
        if (b == null || !p.getBoolean("sfx", true)) return
        // Bergilir antar track: suara sebelumnya selesai alami, tidak terpotong (tanpa klik/pop).
        val t = b.tracks[b.next]
        b.next = (b.next + 1) % b.tracks.size
        try {
            if (t.playState != AudioTrack.PLAYSTATE_STOPPED) t.stop()
            t.reloadStaticData()
            t.setVolume(vol * b.gain)
            t.play()
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun mute(ms: Long) {
        muteUntil = max(muteUntil, System.currentTimeMillis() + ms)
    }

    @JvmStatic
    fun tick() {
        if (System.currentTimeMillis() >= muteUntil) {
            play(tickB, 0.55f)
            mute(55)
        }
    }

    @JvmStatic
    fun click() {
        // Fx.press sudah membunyikan klik saat jari dilepas; panggilan kedua dari onClick diabaikan.
        val now = System.currentTimeMillis()
        if (now - lastClick < 90) return
        lastClick = now
        play(clickB, 0.80f)
        mute(70)
    }

    @JvmStatic
    fun back() {
        play(backB, 0.80f)
        mute(75)
    }

    @JvmStatic
    fun game() {
        play(gameB, 0.85f)
        mute(120)
    }

    @JvmStatic
    fun startup() {
        startAmbient()
    }

    private const val AMB_TARGET = 1.0f

    private val fadeStep = object : Runnable {
        private var goal = 0f
        fun go(g: Float) {
            goal = g
            ui.removeCallbacks(this)
            ui.post(this)
        }

        override fun run() {
            val a = ambientTrack ?: return
            val up = goal > ambientVol
            // naik pelan (~2.5 dtk), turun lebih cepat (~0.7 dtk)
            val step = if (up) AMB_TARGET / 62f else AMB_TARGET / 18f
            ambientVol = if (up) min(goal, ambientVol + step) else max(goal, ambientVol - step)
            try {
                a.setVolume(ambientVol)
            } catch (_: Throwable) {
            }
            if (ambientVol != goal) {
                ui.postDelayed(this, 40)
            } else if (goal == 0f && ambientPlaying) {
                try {
                    if (a.playState == AudioTrack.PLAYSTATE_PLAYING) a.pause()
                } catch (_: Throwable) {
                }
                ambientPlaying = false
            }
        }
    }

    @JvmStatic
    fun startAmbient() {
        val p = pref ?: return
        if (!p.getBoolean("sfx", true)) return
        wantAmbient = true
        val a = ambientTrack
        if (a == null) {
            buildAmbientAsync()
            return
        }
        try {
            if (!ambientPlaying || a.playState != AudioTrack.PLAYSTATE_PLAYING) {
                a.setVolume(ambientVol)
                a.play()
                ambientPlaying = true
            }
            fadeStep.go(AMB_TARGET)
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun stopAmbient() {
        wantAmbient = false
        if (ambientTrack == null) return
        fadeStep.go(0f)
    }
}
