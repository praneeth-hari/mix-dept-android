package app.aeri.mobile

import java.net.URI

sealed class DeepLinkTarget {
    data object OpenSearch : DeepLinkTarget()
    data object OpenLibrary : DeepLinkTarget()
    data class PlayTrack(val videoId: String) : DeepLinkTarget()
    data class OpenBrowse(val browseId: String) : DeepLinkTarget()
}

object DeepLinkParser {
    private val VALID_ID = Regex("^[A-Za-z0-9_-]{2,64}$")

    fun parse(rawUri: String?): DeepLinkTarget? {
        if (rawUri.isNullOrBlank()) return null
        val uri = try {
            URI(rawUri.trim())
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: ""
        val path = uri.path ?: ""

        if (scheme == "mixdept" || scheme == "aeri") {
            return when {
                host == "app" && path == "/search" -> DeepLinkTarget.OpenSearch
                host == "app" && path == "/library" -> DeepLinkTarget.OpenLibrary
                host == "track" -> {
                    val id = path.trimStart('/')
                    if (VALID_ID.matches(id)) DeepLinkTarget.PlayTrack(id) else null
                }
                host == "browse" -> {
                    val id = path.trimStart('/')
                    if (VALID_ID.matches(id)) DeepLinkTarget.OpenBrowse(id) else null
                }
                else -> null
            }
        }

        if (scheme == "https" && host == "music.youtube.com") {
            val queryParams = parseQuery(uri.rawQuery)
            return when {
                path == "/watch" -> {
                    val v = queryParams["v"] ?: return null
                    if (VALID_ID.matches(v)) DeepLinkTarget.PlayTrack(v) else null
                }
                path == "/playlist" -> {
                    val list = queryParams["list"] ?: return null
                    if (!VALID_ID.matches(list)) return null
                    val browseId = if (list.startsWith("VL") || list.startsWith("OL")) list else "VL$list"
                    DeepLinkTarget.OpenBrowse(browseId)
                }
                path.startsWith("/browse/") -> {
                    val id = path.removePrefix("/browse/").substringBefore('/')
                    if (VALID_ID.matches(id)) DeepLinkTarget.OpenBrowse(id) else null
                }
                else -> null
            }
        }

        return null
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&')
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx) to part.substring(idx + 1)
            }
            .toMap()
    }
}
