package app.aeri.mobile.data

import android.content.Context
import android.webkit.CookieManager
import app.aeri.mobile.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray

class LibraryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dao = AeriDatabase.getInstance(appContext).libraryDao()
    private val cookieStore = SecureCookieStore(appContext)
    private val legacyPrefs = appContext.getSharedPreferences("aeri_prefs", Context.MODE_PRIVATE)

    val favorites: Flow<List<Track>> = dao.observeFavorites().map { entities ->
        entities.map { it.toTrack() }
    }

    suspend fun migrateLegacyFavoritesIfNeeded() = withContext(Dispatchers.IO) {
        val raw = legacyPrefs.getString("favorites_json", null) ?: return@withContext
        val parsed = try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        Track(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            artist = o.optString("artist", ""),
                            album = o.optString("album", "").ifEmpty { null },
                            durationSec = if (o.has("durationSec") && !o.isNull("durationSec")) {
                                o.optInt("durationSec")
                            } else {
                                null
                            },
                            thumbUrl = o.optString("thumbUrl", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }

        if (parsed.isNotEmpty()) {
            val now = System.currentTimeMillis()
            dao.upsertTracks(parsed.map { it.toEntity(now) })
            dao.insertFavorites(
                parsed.mapIndexed { index, track ->
                    FavoriteEntity(trackId = track.id, addedAtMs = now - index)
                }
            )
        }
        legacyPrefs.edit().remove("favorites_json").apply()
    }

    suspend fun toggleFavorite(track: Track) = withContext(Dispatchers.IO) {
        dao.toggleFavorite(track.toEntity(System.currentTimeMillis()))
    }

    fun getSessionCookie(): String? = cookieStore.getCookie()

    fun saveSessionCookie(cookie: String) {
        cookieStore.saveCookie(cookie)
    }

    fun clearSessionCookie() {
        cookieStore.clear()
        try {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun TrackEntity.toTrack() = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        thumbUrl = thumbUrl
    )

    private fun Track.toEntity(now: Long) = TrackEntity(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        thumbUrl = thumbUrl,
        updatedAtMs = now
    )
}
