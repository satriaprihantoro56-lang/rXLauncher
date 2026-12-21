package nsun5.port

import android.app.Application
import nsun5.port.data.ActivityLog
import nsun5.port.data.GamePaths

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                ActivityLog.init(GamePaths(this))
                ActivityLog.fail("crash", "Uncaught exception on ${thread.name}", throwable)
            }
            prev?.uncaughtException(thread, throwable)
        }
    }
}
