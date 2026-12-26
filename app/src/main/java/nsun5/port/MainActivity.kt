package nsun5.port

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

/** Langsung ke game. Layar pilih ISO hanya muncul kalau ISO belum ada. */
class MainActivity : Activity() {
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

    // Layar hitam polos sampai inti game tersambung.
    private fun showGame() = setContentView(View(this).apply { setBackgroundColor(Color.BLACK) })

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        @Suppress("DEPRECATION")
        if (focus) window.decorView.systemUiVisibility = 0x1706 // imersif penuh
    }
}
