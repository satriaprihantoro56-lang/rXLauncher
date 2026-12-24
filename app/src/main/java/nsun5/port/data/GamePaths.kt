package nsun5.port.data

import android.content.Context
import java.io.File

class GamePaths(context: Context) {
    val root: File = (context.getExternalFilesDir(null) ?: context.filesDir).also { it.mkdirs() }
    val runtime = File(root, "runtime")
    val boot = File(runtime, "data")
    val isoUri = File(root, "iso_uri.txt")
    val installedMarker = File(root, ".installed")
    val textures = File(root, "textures")
    val texturesOff = File(root, "textures_off")
    val saves = File(root, "saves")
    val settings = File(root, "nsun5_settings.txt")
    val modLibrary = File(root, "modlib")
    val activeMods = File(root, "nsun5_mods.txt")
    val temp = File(context.cacheDir, "import")

    fun ensure() {
        listOf(boot, textures, texturesOff, saves, modLibrary, temp).forEach { it.mkdirs() }
    }
}
