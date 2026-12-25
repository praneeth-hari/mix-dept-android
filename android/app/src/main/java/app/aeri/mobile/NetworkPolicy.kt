package app.aeri.mobile

data class NetworkState(
    val hasInternet: Boolean,
    val isWifi: Boolean
)

class WifiOnlyBlockedException(message: String) : java.io.IOException(message)

object NetworkPolicy {
    fun isRemoteStreamingAllowed(
        wifiOnlyEnabled: Boolean,
        network: NetworkState
    ): Boolean {
        if (!network.hasInternet) return false
        if (wifiOnlyEnabled && !network.isWifi) return false
        return true
    }
}
