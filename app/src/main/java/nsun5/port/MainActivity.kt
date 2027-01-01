package nsun5.port

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import nsun5.port.data.ActivityLog
import nsun5.port.data.GameDataInstaller
import nsun5.port.data.GamePaths
import nsun5.port.data.InstallState
import nsun5.port.engine.GameActivity
import java.io.File

class MainActivity : Activity() {
    companion object {
        const val EXTRA_PAGE = "page"
        private const val REQ_ISO = 1001
        private const val REQ_ADDON = 1002
    }

    private lateinit var installer: GameDataInstaller
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var status: TextView? = null
    private var button: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nsun5.port.data.DiscLibrary.jpEngine = nsun5.port.data.JapanAddon.ready(this)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val paths = GamePaths(this).also { it.ensure() }
        ActivityLog.init(paths)
        installer = GameDataInstaller(this, paths, contentResolver)
        // While the Japanese game is experimental, always offer the way back: a black screen must not trap anyone.
        val library = nsun5.port.data.DiscLibrary(paths)
        val europe = library.list().firstOrNull { it.serial == nsun5.port.data.KnownVersions.BASE_SERIAL }
        val japan = nsun5.port.data.GameDataInstaller.installedSerial(paths) == nsun5.port.data.KnownVersions.JP_SERIAL
        if (japan && !nsun5.port.data.DiscLibrary.jpEngine) {
            // The Japanese disc was played last, but its addon is not there (first update, or a new engine).
            showSetup()
            if (europe == null) askAddon() else android.app.AlertDialog.Builder(this)
                .setTitle(Rxl.tr(this, "Versi Jepang butuh addon", "The Japanese version needs the addon"))
                .setPositiveButton(Rxl.tr(this, "Pasang addon", "Get the addon")) { _, _ -> askAddon() }
                .setNegativeButton(Rxl.tr(this, "Main Eropa", "Play Europe")) { _, _ -> playDisc(europe) }
                .show()
        } else if (japan && europe != null && hasEngine() && isIsoInstalled()) {
            android.app.AlertDialog.Builder(this)
                .setTitle(Rxl.tr(this, "Versi Jepang (percobaan)", "Japanese version (experimental)"))
                .setCancelable(false)
                .setPositiveButton(Rxl.tr(this, "Main Jepang", "Play Japanese")) { _, _ -> launchGame() }
                .setNegativeButton(Rxl.tr(this, "Balik ke Eropa", "Back to Europe")) { _, _ -> library.makeTop(europe); launchGame() }
                .show()
        } else if (hasEngine() && isIsoInstalled()) launchGame() else {
            showSetup()
            // A Japanese disc is already imported and waits for its addon.
            if (japanDisc() != null && !nsun5.port.data.DiscLibrary.jpEngine) askAddon()
        }
    }

    private fun japanDisc() = nsun5.port.data.DiscLibrary(GamePaths(this)).list()
        .firstOrNull { it.serial == nsun5.port.data.KnownVersions.JP_SERIAL }

    /** Makes this disc the one to play, copies its boot files and starts. */
    private fun playDisc(disc: nsun5.port.data.DiscLibrary.Disc) {
        button?.isEnabled = false
        scope.launch {
            try {
                nsun5.port.data.DiscLibrary(GamePaths(this@MainActivity)).makeTop(disc)
                installer.ensureBoot()
                launchGame()
            } catch (e: Throwable) {
                status?.text = "Gagal: ${e.message ?: "tidak diketahui"}"
                button?.isEnabled = true
            }
        }
    }

    private fun askAddon() {
        JapanAddonSheet.show(this, { picked ->
            onAddonPicked = picked
            FileBrowser(this, Rxl.tr(this, "Pilih addon", "Choose the addon"), setOf("zip"), ::systemAddonPicker, picked).show()
        }) { japanDisc()?.let { playDisc(it) } }
    }

    private var onAddonPicked: ((android.net.Uri) -> Unit)? = null

    private fun systemAddonPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, REQ_ADDON) }
    }

    private fun showSetup() {
        val density = resources.displayMetrics.density
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(24), dp(28), dp(24))
            background = Lq.glass(dp(24).toFloat(), density, 0, 0)
        }
        card.addView(text("NSUN5", 22f, "Bold"))
        status = text(Rxl.tr(this, "Pilih file ISO game (SLES-55605)", "Choose the game ISO (SLES-55605)"), 13f, "Regular").apply {
            setPadding(0, dp(8), 0, dp(18))
        }
        card.addView(status, LinearLayout.LayoutParams(dp(340), LinearLayout.LayoutParams.WRAP_CONTENT))
        button = text(Rxl.tr(this, "Pilih ISO", "Choose ISO"), 14f, "SemiBold").apply {
            setTextColor(Color.BLACK)
            setPadding(dp(28), dp(12), dp(28), dp(12))
            background = Lq.primary(dp(24).toFloat())
            setOnClickListener { openIsoPicker() }
        }
        card.addView(button, LinearLayout.LayoutParams(-2, -2))

        val root = FrameLayout(this)
        root.addView(LiquidBackdrop(this, 0xFFFF7A22.toInt()), FrameLayout.LayoutParams(-1, -1))
        root.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)
        Rxl.immerse(window)
    }

    private fun text(value: String, size: Float, weight: String): TextView = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        typeface = runCatching {
            AppRes.font(
                this@MainActivity,
                when (weight) {
                    "Bold" -> "fonts/kanit_bold.ttf"
                    "SemiBold" -> "fonts/kanit_semibold.ttf"
                    else -> "fonts/kanit_regular.ttf"
                }
            )
        }
            .getOrDefault(Typeface.DEFAULT)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun hasEngine(): Boolean = File(applicationInfo.nativeLibraryDir, "libnsun5port.so").exists()

    private fun isIsoInstalled(): Boolean =
        runCatching { installer.currentState() is InstallState.Installed }.getOrDefault(false)

    private fun launchGame() {
        startActivity(Intent(this, GameActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
    }

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(AppLang.wrap(base))

    private fun openIsoPicker() {
        FileBrowser(this, Rxl.tr(this, "Pilih ISO", "Choose ISO"), setOf("iso"), ::systemIsoPicker, ::installIso).show()
    }

    private fun systemIsoPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, REQ_ISO) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ADDON && resultCode == RESULT_OK) {
            data?.data?.let { onAddonPicked?.invoke(it) }
            return
        }
        if (requestCode != REQ_ISO || resultCode != RESULT_OK) return
        installIso(data?.data ?: return)
    }

    private fun installIso(uri: android.net.Uri) {
        button?.isEnabled = false
        status?.text = Rxl.tr(this, "Memasang ISO...", "Installing ISO...")
        scope.launch {
            try {
                val disc = installer.install(uri) { work -> runOnUiThread { status?.text = "${work.step}: ${work.detail}" } }
                askSource(uri) {
                    if (!disc.playable) {
                        status?.text = Rxl.tr(this@MainActivity, "Disc Jepang tersimpan. Pasang addon untuk memainkannya, atau pilih ISO Eropa.", "Japanese disc saved. Get the addon to play it, or choose the European ISO.")
                        button?.isEnabled = true
                        askAddon()
                    } else if (hasEngine()) launchGame() else status?.text = Rxl.tr(this@MainActivity, "libnsun5port.so tidak ditemukan", "libnsun5port.so not found")
                }
            } catch (e: Throwable) {
                status?.text = "Gagal: ${e.message ?: "tidak diketahui"}"
                button?.isEnabled = true
            }
        }
    }

    private fun askSource(uri: android.net.Uri, then: () -> Unit) {
        Rxl.sheet(
            this, Rxl.tr(this, "Import selesai", "Import finished"),
            "Disc sudah disalin ke dalam aplikasi, file di lokasi asal tidak dipakai lagi. Hapus untuk menghemat memori, atau simpan?",
            null, Rxl.tr(this, "Hapus", "Delete"), Rxl.RED, Rxl.tr(this, "Simpan", "Keep"), { then() }, false,
        ) {
            if (!nsun5.port.data.DiscLibrary.deleteSource(contentResolver, uri)) {
                android.widget.Toast.makeText(this, "Tidak bisa dihapus dari sini, hapus manual lewat File Manager", android.widget.Toast.LENGTH_LONG).show()
            }
            then()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
