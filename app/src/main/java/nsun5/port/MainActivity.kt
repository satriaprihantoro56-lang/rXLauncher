package nsun5.port

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

/** Langsung ke game. Layar pilih ISO hanya muncul kalau ISO belum ada. */
class MainActivity : Activity(), SurfaceHolder.Callback {
    private val iso by lazy { File(filesDir, "game.iso") }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (iso.exists()) showGame() else showSetup()
    }

    private fun showSetup() {
        val status = TextView(this).apply {
            text = "Pilih file ISO NSUN5 (SLES-55605)"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val pick = Button(this).apply {
            text = "Pilih ISO"
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1)
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(status)
            addView(pick, LinearLayout.LayoutParams(-2, -2))
        })
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (request != 1 || result != RESULT_OK) return
        setContentView(TextView(this).apply { text = "Menyalin ISO..."; gravity = Gravity.CENTER })
        thread {
            val part = File(filesDir, "game.iso.part")
            val ok = runCatching {
                contentResolver.openInputStream(uri)!!.use { input -> part.outputStream().use { input.copyTo(it) } }
                check(part.renameTo(iso))
            }.isSuccess
            if (!ok) part.delete()
            runOnUiThread { if (ok) showGame() else showSetup() }
        }
    }

    private fun showGame() {
        val root = FrameLayout(this)
        root.addView(SurfaceView(this).also { it.holder.addCallback(this) })
        val d = resources.displayMetrics.density
        fun button(res: Int, size: Int, gravity: Int, x: Int, y: Int) {
            val view = ImageView(this).apply { setImageResource(res); alpha = 0.8f }
            val lp = FrameLayout.LayoutParams((size * d).toInt(), (size * d).toInt(), gravity)
            val dx = (x * d).toInt()
            if (gravity and Gravity.RIGHT == Gravity.RIGHT) lp.rightMargin = dx else lp.leftMargin = dx
            if (gravity and Gravity.TOP == Gravity.TOP) lp.topMargin = (y * d).toInt() else lp.bottomMargin = (y * d).toInt()
            root.addView(view, lp)
        }
        val bl = Gravity.BOTTOM or Gravity.LEFT
        val br = Gravity.BOTTOM or Gravity.RIGHT
        button(R.drawable.skin_dpad, 140, bl, 24, 24)
        button(R.drawable.skin_attack, 80, br, 24, 70)
        button(R.drawable.skin_jump, 64, br, 112, 24)
        button(R.drawable.skin_chakra, 64, br, 112, 116)
        button(R.drawable.skin_jutsu, 64, br, 24, 160)
        button(R.drawable.skin_item, 56, br, 192, 70)
        button(R.drawable.skin_guard, 56, br, 192, 140)
        button(R.drawable.skin_l1, 56, Gravity.TOP or Gravity.LEFT, 24, 16)
        button(R.drawable.skin_r1, 56, Gravity.TOP or Gravity.RIGHT, 24, 16)
        button(R.drawable.skin_start, 40, Gravity.TOP or Gravity.RIGHT, 100, 16)
        button(R.drawable.skin_menu, 40, Gravity.TOP or Gravity.LEFT, 100, 16)
        setContentView(root)
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        @Suppress("DEPRECATION")
        if (focus) window.decorView.systemUiVisibility = 0x1706 // imersif penuh
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Engine.start(holder.surface, true)
    override fun surfaceDestroyed(holder: SurfaceHolder) = Engine.stop()
}
