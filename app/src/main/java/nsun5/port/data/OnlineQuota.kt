package nsun5.port.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object OnlineQuota {
    private const val KEY = "quota_at"
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS

    @Volatile private var prefs: SharedPreferences? = null
    private val _since = MutableStateFlow(0L)
    
    val since: StateFlow<Long> = _since.asStateFlow()

    
    fun attach(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("online", Context.MODE_PRIVATE)
        prefs = p
        val at = maxOf(p.getLong(KEY, 0L), _since.value)
        set(if (active(at, System.currentTimeMillis())) at else 0L)
    }

    
    fun exhausted(nowMs: Long = System.currentTimeMillis()) {
        if (active(_since.value, nowMs)) return
        set(nowMs)
    }

    
    fun working() {
        if (_since.value != 0L) set(0L)
    }

    private fun set(at: Long) {
        _since.value = at
        prefs?.edit()?.putLong(KEY, at)?.apply()
    }

    
    fun resetAt(atMs: Long): Long = (atMs / DAY_MS + 1) * DAY_MS

    fun active(atMs: Long, nowMs: Long): Boolean = atMs > 0L && nowMs < resetAt(atMs)

    
    fun hoursLeft(atMs: Long, nowMs: Long): Int = ((resetAt(atMs) - nowMs + HOUR_MS - 1) / HOUR_MS).toInt().coerceIn(1, 24)

    
    fun isQuotaAnswer(code: Int, body: String): Boolean {
        if (body.trimStart().startsWith("{")) return Regex(""""error"\s*:\s*"quota"""").containsMatchIn(body)
        return code == 429 || body.contains("1027")
    }
}
