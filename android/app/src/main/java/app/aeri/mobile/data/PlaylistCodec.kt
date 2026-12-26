package app.aeri.mobile.data

import app.aeri.mobile.Track
import app.aeri.mobile.textOrNull
import org.json.JSONArray
import org.json.JSONObject

object PlaylistCodec {
    fun exportM3u8(playlistName: String, tracks: List<Track>): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:$playlistName")
        for (t in tracks) {
            val dur = t.durationSec ?: -1
            appendLine("#EXTINF:$dur,${t.artist} - ${t.title}")
            if (t.isLocal && !t.localUri.isNullOrBlank()) {
                appendLine(t.localUri)
            } else {
                appendLine("https://music.youtube.com/watch?v=${t.id}")
            }
        }
    }

    fun exportJson(playlistName: String, description: String, tracks: List<Track>): String {
        val arr = JSONArray()
        tracks.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("artist", t.artist)
                put("album", t.album ?: "")
                if (t.durationSec != null) put("durationSec", t.durationSec)
                put("thumbUrl", t.thumbUrl)
            })
        }
        return JSONObject().apply {
            put("name", playlistName)
            put("description", description)
            put("tracks", arr)
        }.toString(2)
    }

    fun importM3u8OrJson(raw: String, fallbackName: String = "Imported Playlist"): Pair<String, List<Track>> {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            val root = JSONObject(trimmed)
            val name = root.optString("name", fallbackName).ifBlank { fallbackName }
            val arr = root.optJSONArray("tracks") ?: JSONArray()
            val tracks = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("id", "")
                    val title = o.optString("title", "")
                    if (id.isNotBlank() && title.isNotBlank()) {
                        add(
                            Track(
                                id = id,
                                title = title,
                                artist = o.optString("artist", ""),
                                album = o.textOrNull("album"),
                                durationSec = if (o.has("durationSec") && !o.isNull("durationSec")) o.optInt("durationSec") else null,
                                thumbUrl = o.optString("thumbUrl", "")
                            )
                        )
                    }
                }
            }
            return name to tracks
        }

        var name = fallbackName
        var pendingTitle: String? = null
        var pendingArtist = ""
        var pendingDur: Int? = null
        val tracks = mutableListOf<Track>()

        for (line in trimmed.lines()) {
            val l = line.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#PLAYLIST:") -> {
                    name = l.removePrefix("#PLAYLIST:").trim().ifBlank { fallbackName }
                }
                l.startsWith("#EXTINF:") -> {
                    val body = l.removePrefix("#EXTINF:")
                    val commaIdx = body.indexOf(',')
                    if (commaIdx >= 0) {
                        pendingDur = body.substring(0, commaIdx).trim().toIntOrNull()?.takeIf { it > 0 }
                        val meta = body.substring(commaIdx + 1).trim()
                        val dashIdx = meta.indexOf(" - ")
                        if (dashIdx > 0) {
                            pendingArtist = meta.substring(0, dashIdx).trim()
                            pendingTitle = meta.substring(dashIdx + 3).trim()
                        } else {
                            pendingArtist = ""
                            pendingTitle = meta
                        }
                    }
                }
                !l.startsWith("#") -> {
                    val videoId = extractYouTubeVideoId(l)
                    if (videoId != null) {
                        tracks.add(
                            Track(
                                id = videoId,
                                title = pendingTitle ?: videoId,
                                artist = pendingArtist,
                                durationSec = pendingDur
                            )
                        )
                    }
                    pendingTitle = null
                    pendingArtist = ""
                    pendingDur = null
                }
            }
        }
        return name to tracks
    }

    private fun extractYouTubeVideoId(url: String): String? {
        val vMatch = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(url)
        if (vMatch != null) return vMatch.groupValues[1]
        val shortMatch = Regex("youtu\\.be/([A-Za-z0-9_-]{6,})").find(url)
        return shortMatch?.groupValues?.get(1)
    }
}
