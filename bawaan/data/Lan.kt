package nsun5.port.data

import android.content.Context
import android.net.wifi.WifiManager
import nsun5.port.R
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom

object Lan {
    
    const val PORT = 47655
    const val MAGIC = "HLLAN"
    const val BEACON_EVERY_MS = 1000L
    
    const val HOST_GONE_MS = 4000L
    
    const val JOIN_EVERY_MS = 400L
    const val JOIN_TIMEOUT_MS = 6000L
    
    const val ACCEPT_LINGER_MS = 2500L
    const val ACCEPT_EVERY_MS = 150L
    
    const val HOST_MAX_MS = 10 * 60_000L
    const val SEARCH_MAX_MS = 5 * 60_000L
    private const val MAX_BYTES = 1400

    sealed interface Msg

    
    data class Beacon(
        val v: Int, val game: String, val room: String, val name: String, val fp: String, val port: Int, val addrs: List<String>,
    ) : Msg

    
    data class Join(
        val v: Int, val game: String, val room: String, val name: String, val fp: String, val port: Int, val addrs: List<String>,
        val nonce: String,
    ) : Msg

    data class Accept(val room: String, val name: String, val delay: Int, val nonce: String) : Msg

    
    data class Reject(val room: String, val why: String, val nonce: String) : Msg

    
    data class Found(val beacon: Beacon, val from: String, val seen: Long) {
        
        fun candidates(): List<String> = LinkedHashSet<String>().apply {
            if (IP.matches(from)) add("$from:${beacon.port}")
            addAll(beacon.addrs)
        }.take(8)

        
        fun compatible(fp: String) = beacon.v == Online.NET_VERSION && beacon.game == Online.GAME && beacon.fp == fp
    }

    private val IP = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val ADDR = Regex("""\d{1,3}(\.\d{1,3}){3}:\d{1,5}""")
    private val ROOM = Regex("[0-9A-F]{6}")
    private val NONCE = Regex("[0-9a-f]{1,16}")
    private val random = SecureRandom()

    fun newRoom(): String = "%06X".format(random.nextInt(0x1000000))
    fun newNonce(): String = "%016x".format(random.nextLong())

    
    fun code(room: String) = "LAN$room"

    
    fun session(host: Boolean, port: Int, room: String, me: String, peer: String, addrs: List<String>, delay: Int) =
        Online.Session(host, port, code(room), me, peer, addrs.filter { ADDR.matches(it) }.distinct().take(8), delay, false, "")

    fun encode(m: Msg): ByteArray = buildString {
        append(MAGIC).append('\n')
        fun put(k: String, v: Any) { append(k).append('=').append(v).append('\n') }
        when (m) {
            is Beacon -> {
                put("t", "beacon"); put("v", m.v); put("game", m.game); put("room", m.room); put("name", Online.cleanName(m.name))
                put("fp", cleanFp(m.fp)); put("port", m.port)
                m.addrs.take(4).forEach { put("addr", it) }
            }
            is Join -> {
                put("t", "join"); put("v", m.v); put("game", m.game); put("room", m.room); put("name", Online.cleanName(m.name))
                put("fp", cleanFp(m.fp)); put("port", m.port); put("nonce", m.nonce)
                m.addrs.take(4).forEach { put("addr", it) }
            }
            is Accept -> {
                put("t", "accept"); put("room", m.room); put("name", Online.cleanName(m.name)); put("delay", m.delay.coerceIn(0, 4))
                put("nonce", m.nonce)
            }
            is Reject -> { put("t", "reject"); put("room", m.room); put("why", m.why.filter { it.isLetter() }.take(16)); put("nonce", m.nonce) }
        }
    }.toByteArray(Charsets.US_ASCII)

    
    fun decode(b: ByteArray, n: Int = b.size): Msg? {
        if (n <= MAGIC.length || n > MAX_BYTES) return null
        val lines = String(b, 0, n, Charsets.US_ASCII).split('\n')
        if (lines.first() != MAGIC) return null
        val map = lines.drop(1).mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }
            .groupBy({ it.first }, { it.second })
        fun one(k: String) = map[k]?.firstOrNull()
        val room = one("room")?.takeIf { ROOM.matches(it) } ?: return null
        val name = Online.cleanName(one("name").orEmpty())
        val nonce = one("nonce")
        return when (one("t")) {
            "beacon", "join" -> {
                val v = one("v")?.toIntOrNull() ?: return null
                val game = one("game")?.take(16) ?: return null
                val port = one("port")?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                val addrs = map["addr"].orEmpty().filter { ADDR.matches(it) }.take(4)
                val fp = cleanFp(one("fp").orEmpty())
                if (one("t") == "beacon") Beacon(v, game, room, name, fp, port, addrs)
                else Join(v, game, room, name, fp, port, addrs, nonce?.takeIf { NONCE.matches(it) } ?: return null)
            }
            "accept" -> Accept(room, name, one("delay")?.toIntOrNull()?.coerceIn(0, 4) ?: 0, nonce?.takeIf { NONCE.matches(it) } ?: return null)
            "reject" -> Reject(room, one("why").orEmpty().filter { it.isLetter() }.take(16), nonce?.takeIf { NONCE.matches(it) } ?: return null)
            else -> null
        }
    }

    private fun cleanFp(s: String) = s.replace(Regex("[^0-9A-Za-z._:+-]"), "_").take(96)

    
    fun explain(why: String): Int = when (why) {
        "different", "version", "game" -> R.string.online_err_different
        "full" -> R.string.online_err_full
        else -> R.string.lan_err_refused
    }

    
    fun broadcastTargets(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        runCatching { out += InetAddress.getByName("255.255.255.255") }
        runCatching {
            for (i in NetworkInterface.getNetworkInterfaces().toList()) {
                if (!i.isUp || i.isLoopback) continue
                for (a in i.interfaceAddresses) if (a.address is Inet4Address) a.broadcast?.let { out += it }
            }
        }
        return out.toList()
    }

    
    fun sweepTargets(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        runCatching {
            for (i in NetworkInterface.getNetworkInterfaces().toList()) {
                if (!i.isUp || i.isLoopback || !SWEEP_IFACE.containsMatchIn(i.name)) continue
                for (a in i.interfaceAddresses) {
                    val ip = a.address as? Inet4Address ?: continue
                    if (!ip.isSiteLocalAddress || a.networkPrefixLength < 16) continue
                    val b = ip.address
                    for (last in 1..254) if (last != (b[3].toInt() and 0xFF)) out += InetAddress.getByAddress(byteArrayOf(b[0], b[1], b[2], last.toByte()))
                }
            }
        }
        return out
    }
    private val SWEEP_IFACE = Regex("^(wlan|swlan|eth|ap|rndis|usb)")

    
    const val SWEEP_EVERY_MS = 3000L

    
    fun multicastLock(context: Context): WifiManager.MulticastLock? = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifi?.createMulticastLock("nsun5-lan")?.apply { setReferenceCounted(false); acquire() }
    }.getOrNull()
}
