package app.aeri.mobile.playback

import okhttp3.Dns
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * A stream address only works from the network address it was issued to. On networks with both IPv4 and
 * IPv6 the player could connect over the other one and be refused, so this puts the matching kind first.
 */
class StreamDns(private val system: Dns = Dns.SYSTEM) : Dns {
    private val wantsIpv6 = ConcurrentHashMap<String, Boolean>()

    /** Call before opening a stream. [issuedTo] is the address named in the stream's URL. */
    fun expect(host: String?, issuedTo: String?) {
        if (host != null && !issuedTo.isNullOrBlank()) wantsIpv6[host] = ':' in issuedTo
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val all = system.lookup(hostname)
        val ipv6 = wantsIpv6[hostname] ?: return all
        return all.sortedBy { (it is Inet6Address) != ipv6 }
    }
}
