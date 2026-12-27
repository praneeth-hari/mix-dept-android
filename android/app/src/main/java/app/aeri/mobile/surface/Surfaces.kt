package app.aeri.mobile.surface

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.aeri.mobile.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Decides when the lock screen player and the island show. Lives as long as the playback service. */
internal class Surfaces(private val context: Context, scope: CoroutineScope, settings: Flow<AppSettings>) {
    private var current = AppSettings()
    private val island = Island(context) { current }
    private val screenOn = MutableStateFlow(context.getSystemService(PowerManager::class.java).isInteractive)
    private val unlocked = MutableStateFlow(0)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> screenOn.value = true
                Intent.ACTION_USER_PRESENT -> unlocked.value++
                Intent.ACTION_CONFIGURATION_CHANGED -> unlocked.value++
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn.value = false
                    if (current.lockScreenPlayer && NowPlayingHub.state.value?.isActive == true) openLockScreen()
                }
            }
        }
    }

    init {
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            combine(settings, NowPlayingHub.state, NowPlayingHub.visibleScreens, screenOn, unlocked) { s, now, screens, on, tick ->
                current = s
                // Unlocking and turning the phone are reasons to look again.
                Wish(s.musicIsland && now != null && screens == 0 && on, now?.isActive == true, tick)
            }.distinctUntilChanged().collectLatest { wish ->
                if (!wish.show || !Settings.canDrawOverlays(context)) return@collectLatest island.hide()
                if (wish.playing) return@collectLatest island.show()
                // Stays a moment after a pause, so that the music can go on from there.
                delay(PAUSED_MS)
                island.hide()
            }
        }
    }

    private data class Wish(val show: Boolean, val playing: Boolean, val tick: Int)

    private fun openLockScreen() {
        // Android only lets apps open a screen from the background with this permission.
        if (!Settings.canDrawOverlays(context)) return
        context.startActivity(Intent(context, LockScreenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
    }

    fun close() {
        context.unregisterReceiver(receiver)
        island.hide()
    }

    private companion object {
        const val PAUSED_MS = 15_000L
    }
}
