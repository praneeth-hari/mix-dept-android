package app.aeri.mobile.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine

/**
 * A TV or speaker on the same network. With a [description] it speaks DLNA and that is the address
 * of its details, without one it is a Chromecast.
 */
data class CastDevice(val name: String, val host: String, val port: Int = DEFAULT_PORT, val description: String? = null) {
    companion object {
        const val DEFAULT_PORT = 8009

        /** Reads an address the listener typed, like "192.168.1.20" or "192.168.1.20:8009". */
        fun fromAddress(text: String): CastDevice? {
            val clean = text.trim()
            val host = clean.substringBefore(':')
            val port = if (':' in clean) clean.substringAfter(':').toIntOrNull() ?: return null else DEFAULT_PORT
            val parts = host.split('.')
            val valid = parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it in '0'..'9' } && p.toInt() <= 255 }
            return if (valid && port in 1..65535) CastDevice(host, host, port) else null
        }
    }
}

sealed interface CastStatus {
    data object Off : CastStatus
    data class Connecting(val device: CastDevice) : CastStatus
    data class On(val device: CastDevice) : CastStatus
}

/** The UI asks for a device here, and the playback service, which does the work, reports back. */
object Casting {
    /** The device to play on, or null for this phone. */
    val target = MutableStateFlow<CastDevice?>(null)
    val status = MutableStateFlow<CastStatus>(CastStatus.Off)
}

/** Devices found on this network, for as long as the flow is collected. */
fun findDevices(context: Context): Flow<List<CastDevice>> = combine(findCastDevices(context), Dlna.devices()) { chromecasts, others ->
    // Some TVs can do both. Chromecast is the better way then.
    chromecasts + others.filter { o -> chromecasts.none { it.host == o.host } }
}

@Suppress("DEPRECATION") // The replacements need Android 14.
internal fun findCastDevices(context: Context): Flow<List<CastDevice>> = callbackFlow {
    val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    val found = LinkedHashMap<String, CastDevice>()
    val waiting = ArrayDeque<NsdServiceInfo>()
    var resolving = false
    trySend(emptyList())

    // Android looks up only one device at a time.
    fun resolveNext() {
        val service = synchronized(found) {
            if (resolving) return
            (waiting.removeFirstOrNull() ?: return).also { resolving = true }
        }
        fun done() {
            synchronized(found) { resolving = false }
            resolveNext()
        }
        try {
            nsd?.resolveService(service, object : NsdManager.ResolveListener {
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress
                    if (host != null) {
                        val name = info.attributes["fn"]?.let { String(it) }?.takeIf { it.isNotBlank() } ?: service.serviceName
                        trySend(synchronized(found) { found[service.serviceName] = CastDevice(name, host, info.port); found.values.toList() })
                    }
                    done()
                }

                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()
            })
        } catch (_: IllegalArgumentException) {
            done()
        }
    }

    val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(service: NsdServiceInfo) {
            synchronized(found) { waiting += service }
            resolveNext()
        }

        override fun onServiceLost(service: NsdServiceInfo) {
            trySend(synchronized(found) { found -= service.serviceName; found.values.toList() })
        }

        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, errorCode: Int) = Unit
        override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
    }
    nsd?.discoverServices("_googlecast._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose { runCatching { nsd?.stopServiceDiscovery(listener) } }
}
