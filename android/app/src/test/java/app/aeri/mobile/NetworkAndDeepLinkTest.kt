package app.aeri.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAndDeepLinkTest {

    @Test
    fun `wifi only blocks cellular and allows wifi`() {
        val cellular = NetworkState(hasInternet = true, isWifi = false)
        val wifi = NetworkState(hasInternet = true, isWifi = true)
        val offline = NetworkState(hasInternet = false, isWifi = false)

        assertFalse(NetworkPolicy.isRemoteStreamingAllowed(wifiOnlyEnabled = true, network = cellular))
        assertTrue(NetworkPolicy.isRemoteStreamingAllowed(wifiOnlyEnabled = true, network = wifi))
        assertTrue(NetworkPolicy.isRemoteStreamingAllowed(wifiOnlyEnabled = false, network = cellular))
        assertFalse(NetworkPolicy.isRemoteStreamingAllowed(wifiOnlyEnabled = false, network = offline))
    }

    @Test
    fun `wifi only blocked error is classified as fatal without retry`() {
        val action = PlaybackPolicy.classifyPlaybackError(
            isHlsCached = false,
            alreadyHls = false,
            httpStatusCode = null,
            isNetworkIo = true,
            attempt = 0,
            isWifiOnlyBlocked = true
        )
        assertEquals(PlaybackFailureAction.FATAL, action)
    }

    @Test
    fun `deep link parser handles mixdept, legacy aeri, and youtube music urls`() {
        assertEquals(DeepLinkTarget.OpenSearch, DeepLinkParser.parse("mixdept://app/search"))
        assertEquals(DeepLinkTarget.OpenLibrary, DeepLinkParser.parse("aeri://app/library"))
        assertEquals(DeepLinkTarget.PlayTrack("dQw4w9WgXcQ"), DeepLinkParser.parse("mixdept://track/dQw4w9WgXcQ"))
        assertEquals(DeepLinkTarget.OpenBrowse("MPREb_123"), DeepLinkParser.parse("aeri://browse/MPREb_123"))
        assertEquals(DeepLinkTarget.PlayTrack("abc123XYZ"), DeepLinkParser.parse("https://music.youtube.com/watch?v=abc123XYZ"))
        assertEquals(DeepLinkTarget.OpenBrowse("VLPL12345"), DeepLinkParser.parse("https://music.youtube.com/playlist?list=PL12345"))
        assertEquals(DeepLinkTarget.OpenBrowse("UC_artist1"), DeepLinkParser.parse("https://music.youtube.com/browse/UC_artist1"))
        assertNull(DeepLinkParser.parse("https://evil.example.com/watch?v=abc"))
        assertNull(DeepLinkParser.parse("mixdept://track/bad/path/with/slashes"))
    }
}
