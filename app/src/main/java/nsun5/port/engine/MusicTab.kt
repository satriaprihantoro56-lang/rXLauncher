package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import nsun5.port.MusicService
import nsun5.port.Sfx

/** Tab "Musik" in the game menu: plain views, no glass or blur. Playback stays in MusicService. */
object MusicTab {
    private const val ORANGE = 0xFFFF8A1E.toInt()

    fun build(c: Context, into: LinearLayout, openPlayer: () -> Unit, refresh: () -> Unit) {
        val d = c.resources.displayMetrics.density
        fun row(label: String, on: Boolean = false, click: () -> Unit) {
            val v = TextView(c).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                maxLines = 1
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
                background = GradientDrawable().apply { setColor(if (on) 0x66FF8A1E else 0x22000000); setStroke(1, 0x33FFFFFF) }
                isClickable = true
                isFocusable = true
                setOnClickListener { Sfx.click(); click() }
            }
            into.addView(v, LinearLayout.LayoutParams(-1, (44 * d).toInt()))
        }
        fun send(action: String, i: Int = 0) {
            MusicService.send(c, action, i)
            into.postDelayed({ if (into.isAttachedToWindow) refresh() }, 300)
        }
        val now = MusicService.currentTrack()
        into.addView(TextView(c).apply {
            text = now?.let { "${it.title}  ·  ${it.artist}" } ?: "Belum ada lagu"
            textSize = 15f
            setTextColor(ORANGE)
            setPadding(0, 0, 0, (8 * d).toInt())
        })
        if (now != null) {
            row(if (MusicService.isPlaying) "Jeda" else "Putar") { send("toggle") }
            row("‹  Sebelumnya") { send("prev") }
            row("Berikutnya  ›") { send("next") }
            row("Acak") { send("shuffle") }
        }
        row("Cari / tambah lagu") { openPlayer() }
        MusicService.queue.forEachIndexed { i, t ->
            row("${i + 1}.  ${t.title}", i == MusicService.currentIndex) { send("play", i) }
        }
    }
}
