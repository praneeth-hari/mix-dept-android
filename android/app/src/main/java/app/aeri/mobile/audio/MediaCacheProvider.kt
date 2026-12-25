package app.aeri.mobile.audio

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

@OptIn(UnstableApi::class)
object MediaCacheProvider {
    private const val PREFS_NAME = "aeri_cache_prefs"
    private const val KEY_LIMIT_MB = "cache_limit_mb"
    private const val DEFAULT_LIMIT_MB = 256

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var activeLimitMb: Int = DEFAULT_LIMIT_MB

    fun getConfiguredLimitMb(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LIMIT_MB, DEFAULT_LIMIT_MB)
            .coerceIn(64, 2048)
    }

    fun persistLimitMb(context: Context, limitMb: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LIMIT_MB, limitMb.coerceIn(64, 2048))
            .apply()
    }

    fun getCache(context: Context): SimpleCache {
        return cache ?: synchronized(this) {
            cache ?: run {
                val limitMb = getConfiguredLimitMb(context)
                activeLimitMb = limitMb
                val maxBytes = limitMb.toLong() * 1024L * 1024L
                val dir = File(context.applicationContext.cacheDir, "aeri_media_cache")
                SimpleCache(
                    dir,
                    LeastRecentlyUsedCacheEvictor(maxBytes),
                    StandaloneDatabaseProvider(context.applicationContext)
                ).also { cache = it }
            }
        }
    }

    fun getActiveLimitMb(): Int = activeLimitMb

    fun getCacheUsageBytes(context: Context): Long {
        val dir = File(context.applicationContext.cacheDir, "aeri_media_cache")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearCache(context: Context) {
        synchronized(this) {
            try {
                cache?.release()
            } catch (_: Exception) {
            }
            cache = null
            val dir = File(context.applicationContext.cacheDir, "aeri_media_cache")
            dir.deleteRecursively()
        }
    }
}
