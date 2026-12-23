package nsun5.port

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import nsun5.port.engine.GameActivity

/**
 * Trampoline activity in the launcher process used when restarting the :game
 * process into an online match.
 */
class OnlineRestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching {
                startActivity(
                    Intent(this, GameActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            }
            finish()
        }, 600)
    }
}
