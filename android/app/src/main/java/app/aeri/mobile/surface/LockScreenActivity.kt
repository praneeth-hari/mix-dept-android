package app.aeri.mobile.surface

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.MainActivity
import app.aeri.mobile.cast.CastStatus
import app.aeri.mobile.cast.Casting
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.mixDept
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.glassScene
import app.aeri.mobile.ui.theme.liquidGlass
import app.aeri.mobile.ui.theme.rememberArtworkMood
import app.aeri.mobile.ui.theme.rememberGlassScene
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import java.util.Date
import kotlin.math.roundToInt

/**
 * The player over the lock screen. It never unlocks anything by itself: a swipe up asks Android
 * for the usual fingerprint or PIN.
 */
class LockScreenActivity : ComponentActivity() {
    private var battery by mutableIntStateOf(-1)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> finish()
                // Paused music needs no player the next time the phone wakes up.
                Intent.ACTION_SCREEN_OFF -> if (NowPlayingHub.state.value?.isActive != true) finish()
                Intent.ACTION_BATTERY_CHANGED -> {
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    battery = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        enableEdgeToEdge()
        ContextCompat.registerReceiver(this, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val settings by application.mixDept.settings.settings.collectAsStateWithLifecycle(null)
            val now by NowPlayingHub.state.collectAsStateWithLifecycle()
            LaunchedEffect(now == null) { if (now == null) finish() }
            val playing = now ?: return@setContent
            LockScreen(playing, settings ?: return@setContent, battery, { unlock() }, {
                unlock {
                    NowPlayingHub.castAsked.value = true
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        NowPlayingHub.visibleScreens.update { it + 1 }
    }

    override fun onPause() {
        NowPlayingHub.visibleScreens.update { it - 1 }
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    private fun unlock(then: () -> Unit = {}) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            then()
            return finish()
        }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                then()
                finish()
            }
        })
    }
}

@Composable
private fun LockScreen(now: NowPlaying, settings: AppSettings, battery: Int, unlock: () -> Unit, cast: () -> Unit) {
    val mood = rememberArtworkMood(now.track.thumbUrl)
    SurfaceTheme(settings, mood) {
        val scene = rememberGlassScene(settings.glassEffects)
        var lift by remember { mutableFloatStateOf(0f) }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .semantics { onClick("Unlock") { unlock(); true } }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (lift < -90.dp.toPx()) unlock(); lift = 0f },
                        onDragCancel = { lift = 0f }
                    ) { change, amount ->
                        change.consume()
                        lift = (lift + amount).coerceAtMost(0f)
                    }
                }
        ) {
            // The cover fills the screen like a wallpaper, so every song looks different.
            Box(Modifier.fillMaxSize().glassScene(scene)) {
                Crossfade(now.track.thumbUrl, animationSpec = tween(if (Mix.reducedMotion) 0 else 600), label = "wallpaper") { url ->
                    Artwork(url, Modifier.fillMaxSize(), px = 1080, shape = RectangleShape)
                }
                val shade = mood.deepColor()
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f), 0.35f to Color.Black.copy(alpha = 0.10f),
                            0.6f to shade.copy(alpha = 0.25f), 1f to shade.copy(alpha = 0.92f)
                        )
                    )
                )
            }
            Column(
                Modifier.fillMaxSize().offset { IntOffset(0, (lift * 0.4f).roundToInt()) }.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Clock(battery)
                Spacer(Modifier.weight(1f))
                Card(now, cast, Modifier.widthIn(max = 460.dp).liquidGlass(scene, RoundedCornerShape(28.dp), 28.dp, tint = 0.26f))
                Text("Swipe up to unlock", Modifier.padding(top = 28.dp, bottom = 20.dp), color = Color.White.copy(alpha = 0.75f), style = Mix.type.bodySmall)
            }
        }
    }
}

@Composable
private fun Clock(battery: Int) {
    val context = LocalContext.current
    var time by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val date = Date(time)
    val day = remember { DateFormat.getBestDateTimePattern(context.resources.configuration.locales[0], "EEEdMMM") }
    Text(
        listOfNotNull(DateFormat.format(day, date).toString(), if (battery >= 0) "$battery%" else null).joinToString("  ·  "),
        Modifier.padding(top = 36.dp), color = Color.White.copy(alpha = 0.9f), style = Mix.type.titleMedium
    )
    Text(
        DateFormat.format(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", date).toString(), color = Color.White, maxLines = 1,
        style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Light, fontSize = 104.sp, lineHeight = 112.sp)
    )
}

@Composable
private fun Card(now: NowPlaying, cast: () -> Unit, modifier: Modifier) {
    val commands = NowPlayingHub.commands
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(now.track.thumbUrl, Modifier.size(64.dp), px = 226, shape = RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(now.track.title, style = Mix.type.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.track.artist, style = Mix.type.bodyMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SoundBars(now.isPlaying, Mix.colors.accent, Modifier.size(24.dp, 20.dp))
        }
        SurfaceSeek(now, Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            MixIconButton(
                if (now.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (now.liked) "Remove from Liked" else "Add to Liked",
                { commands?.toggleLike() }, size = 24.dp, tint = if (now.liked) Mix.colors.accent else Color.White
            )
            MixIconButton(Icons.Rounded.FastRewind, "Previous song", { commands?.previous() }, size = 36.dp, tint = Color.White)
            MixIconButton(
                if (now.isActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.isActive) "Pause" else "Play",
                { commands?.togglePlay() }, size = 46.dp, tint = Color.White
            )
            MixIconButton(Icons.Rounded.FastForward, "Next song", { commands?.next() }, enabled = now.hasNext, size = 36.dp, tint = Color.White)
            val casting by Casting.status.collectAsStateWithLifecycle()
            val away = casting !is CastStatus.Off
            MixIconButton(if (away) Icons.Rounded.CastConnected else Icons.Rounded.Cast, "Play on a TV or speaker", cast, size = 24.dp, tint = if (away) Mix.colors.accent else Color.White)
        }
    }
}
