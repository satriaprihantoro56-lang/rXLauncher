package nsun5.port.engine

object OnlineBridge {
    
    @JvmStatic external fun nativeStatus(): String

    
    @JvmStatic external fun nativeLeave()

    
    @JvmStatic external fun nativeRelayIn(data: ByteArray)

    
    @JvmStatic external fun nativeRelayOut(timeoutMs: Int): ByteArray?

    
    fun status(): String = try { nativeStatus() } catch (e: UnsatisfiedLinkError) { "" }

    fun leave() {
        try { nativeLeave() } catch (e: UnsatisfiedLinkError) { }
    }

    
    fun parse(status: String): Map<String, String> =
        status.split(';').mapNotNull { f -> f.indexOf('=').takeIf { it > 0 }?.let { f.substring(0, it) to f.substring(it + 1) } }.toMap()
}
