package nsun5.port.engine

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout

/**
 * Clean empty host stub for rebuilding online menu UI from scratch.
 * Online backend (OnlineBridge, OnlineGame, RelaySocket, data/Online*) stays intact.
 */
class OnlineMenuHost(
    context: Context,
    private val lobby: OnlineLobby,
    private val fp: String,
    private val close: () -> Unit,
    private val start: () -> Unit,
) : FrameLayout(context) {
    init {
        setBackgroundColor(Color.argb(200, 0, 0, 0))
        isClickable = true
        isFocusable = true
        setOnClickListener { back() }
    }

    fun focus() {
        if (!hasFocus()) requestFocus()
    }

    fun back() {
        lobby.cancel()
        close()
    }

    fun startMatch() = start()
}
