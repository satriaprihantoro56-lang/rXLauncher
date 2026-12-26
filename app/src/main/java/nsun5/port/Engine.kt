package nsun5.port

import android.view.Surface

object Engine {
    init { System.loadLibrary("nsun5engine") }
    external fun start(surface: Surface, vsync: Boolean)
    external fun stop()
}
