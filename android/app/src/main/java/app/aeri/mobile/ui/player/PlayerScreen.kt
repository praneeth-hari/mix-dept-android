package app.aeri.mobile.ui.player

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.aeri.mobile.ArtistRef
import app.aeri.mobile.cast.CastStatus
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.PlayerLayout
import app.aeri.mobile.playback.PlaybackControls
import app.aeri.mobile.state.PlayerState
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MixSlider
import app.aeri.mobile.ui.components.formatTime
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.screens.ArtistLinks
import app.aeri.mobile.ui.theme.ArtworkBackdrop
import app.aeri.mobile.ui.theme.ArtworkMood
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Motion
import app.aeri.mobile.ui.theme.Radius
import kotlinx.coroutines.launch

private val Pages = listOf("Song", "Lyrics", "Up next", "Related")

/** The full-screen player. [dragHandle] goes on the parts that pull the player down. */
@Composable
fun PlayerScreen(
    state: PlayerState,
    settings: AppSettings,
    mood: ArtworkMood?,
    fullyOpen: Boolean,
    onClose: () -> Unit,
    dragHandle: Modifier
) {
    val track = state.track ?: return
    val actions = LocalActions.current
    val pager = rememberPagerState { Pages.size }
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val immersive = settings.playerLayout == PlayerLayout.IMMERSIVE
    var lyricsOnly by remember { mutableStateOf(false) }
    var pictureOnly by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pager.currentPage, state.isVideo) {
        if (pager.currentPage != 1) lyricsOnly = false
        if (pager.currentPage != 0 || !state.isVideo) pictureOnly = false
    }
    val alone = lyricsOnly || pictureOnly
    BackHandler(alone) { lyricsOnly = false; pictureOnly = false }
    // Videos play on this phone only.
    val onPhone = actions.player.castStatus.collectAsStateWithLifecycle().value !is CastStatus.On
    LaunchedEffect(track.id, track.title, fullyOpen, onPhone) { if (fullyOpen && onPhone) actions.player.findVideo(track) }

    Box(Modifier.fillMaxSize().background(Mix.colors.background)) {
        if (settings.artworkBackdrop) {
            ArtworkBackdrop(mood, if (immersive) 0.95f else 0.75f, alive = fullyOpen && settings.animatedBackdrop && state.isPlaying)
        }
        Column(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding()) {
            AnimatedVisibility(!alone) {
                Row(dragHandle.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    MixIconButton(Icons.Rounded.KeyboardArrowDown, "Close player", onClose, size = 30.dp)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        // On the Song page the title is already large below the cover.
                        if (pager.currentPage == 0) { if (onPhone) VideoSwitch(state) } else {
                            Text(track.title, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    MixIconButton(Icons.Rounded.MoreVert, "Song options", { actions.showTrackMenu(track, null) })
                }
            }
            val pages: @Composable (Modifier) -> Unit = { modifier ->
                HorizontalPager(pager, modifier, beyondViewportPageCount = 0, userScrollEnabled = !pictureOnly) { page ->
                    when (page) {
                        0 -> SongPage(state, dragHandle, immersive, showTitle = !landscape && !pictureOnly, pictureOnly) { pictureOnly = !pictureOnly }
                        1 -> LyricsPage(track, settings, lyricsOnly) { lyricsOnly = !lyricsOnly }
                        2 -> UpNextPage(state, settings)
                        else -> RelatedPage(track)
                    }
                }
            }
            val controls: @Composable () -> Unit = {
                SeekBar(state)
                Transport(state, settings.hapticFeedback)
                Extras(settings)
            }
            if (landscape) Row(Modifier.weight(1f).fillMaxWidth()) {
                pages(Modifier.weight(1f).fillMaxHeight())
                if (!alone) Column(Modifier.weight(1f).fillMaxHeight().padding(end = 16.dp), verticalArrangement = Arrangement.Center) {
                    TitleBlock(state)
                    controls()
                    PageTabs(pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } }
                }
            } else {
                PageTabsVisible(!alone) { PageTabs(pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } } }
                pages(Modifier.weight(1f).fillMaxWidth())
                AnimatedVisibility(!alone) { Column(Modifier.padding(bottom = 8.dp)) { controls() } }
            }
        }
    }
}

@Composable
private fun PageTabsVisible(visible: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(visible) { content() }

@Composable
private fun PageTabs(current: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Pages.forEachIndexed { i, label ->
            val selected = i == current
            Column(
                Modifier.semantics { stateDescription = if (selected) "Selected" else "" }
                    .pressable({ onSelect(i) }, shape = Radius.pill, scale = 0.96f)
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(label, style = Mix.type.titleSmall, color = if (selected) Mix.colors.text else Mix.colors.secondary, maxLines = 1, softWrap = false)
                Box(Modifier.padding(top = 4.dp).size(16.dp, 3.dp).clip(CircleShape).background(if (selected) Mix.colors.accent else Mix.colors.text.copy(alpha = 0f)))
            }
        }
    }
}

@Composable
private fun SongPage(state: PlayerState, dragHandle: Modifier, immersive: Boolean, showTitle: Boolean, pictureOnly: Boolean, onTogglePictureOnly: () -> Unit) {
    val track = state.track ?: return
    // The cover settles back a little when paused.
    val scale by animateFloatAsState(if (state.isPlaying || Mix.reducedMotion) 1f else 0.94f, tween(320), label = "cover")
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(dragHandle.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val margin = if (immersive) 0.dp else 28.dp
            val side = minOf(maxWidth - margin * 2, maxHeight - 16.dp)
            if (state.isVideo) VideoPicture(state, pictureOnly, onTogglePictureOnly)
            else AnimatedContent(
                track.thumbUrl,
                transitionSpec = { fadeIn(tween(Motion.STANDARD)) togetherWith fadeOut(tween(Motion.STANDARD)) },
                label = "cover"
            ) { url ->
                Artwork(
                    url,
                    Modifier.size(side).graphicsLayer { scaleX = scale; scaleY = scale }.shadow(if (immersive) 0.dp else 24.dp, Radius.panel),
                    px = 1080,
                    shape = Radius.panel,
                    description = "Cover art"
                )
            }
        }
        if (showTitle) TitleBlock(state)
    }
}

@Composable
private fun TitleBlock(state: PlayerState) {
    val track = state.track ?: return
    val actions = LocalActions.current
    val liked = track.id in actions.library.favoriteIds.collectAsStateWithLifecycle().value
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track.title, style = Mix.type.headlineSmall, color = Mix.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val artists = track.artists.ifEmpty { listOf(ArtistRef(track.artist)).filter { it.name.isNotBlank() } }
            if (artists.isNotEmpty()) ArtistLinks(artists, Modifier.graphicsLayer { translationX = -4.dp.toPx() })
        }
        val disliked = actions.library.settings.collectAsStateWithLifecycle().value?.dislikedSongs.orEmpty().any { it.id == track.id }
        MixIconButton(if (disliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt, if (disliked) "Remove dislike" else "Dislike", { actions.dislike(track, !disliked) }, active = disliked, size = 22.dp)
        MixIconButton(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Remove from Liked" else "Add to Liked",
            { actions.library.toggleFavorite(track) },
            active = liked,
            size = 28.dp
        )
    }
}

@Composable
private fun SeekBar(state: PlayerState) {
    val actions = LocalActions.current
    val player = actions.player
    val progress by player.progress.collectAsStateWithLifecycle()
    val loop by PlaybackControls.abLoop.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = progress.durationMs
    val shown = dragging ?: progress.fraction
    val shownSeconds = (shown * duration / 1000).toInt()
    val colors = Mix.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        MixSlider(
            shown, { dragging = it },
            {
                dragging?.let { player.seekTo((it * duration).toLong()) }
                dragging = null
            },
            Modifier.semantics {
                contentDescription = "Song position"
                stateDescription = "${formatTime(shownSeconds)} of ${formatTime((duration / 1000).toInt())}"
            },
            enabled = duration > 0
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(shownSeconds), style = Mix.type.labelMedium, color = colors.secondary)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val sound = state.sound
                val l = loop
                if (l != null) Text(
                    "Loop ${formatTime((l.startMs / 1000).toInt())} – ${l.endMs?.let { formatTime((it / 1000).toInt()) } ?: "…"}",
                    style = Mix.type.labelMedium, color = colors.accent, textAlign = TextAlign.Center
                ) else if (sound != null) Text(
                    sound.label,
                    style = Mix.type.labelMedium, color = colors.secondary,
                    modifier = Modifier.semantics { contentDescription = "Sound quality ${sound.label}. Song info" }
                        .pressable({ state.track?.let(actions.showSongInfo) }, shape = Radius.pill)
                        .background(colors.text.copy(alpha = 0.08f)).padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            Text(formatTime((duration / 1000).toInt()), style = Mix.type.labelMedium, color = colors.secondary)
        }
    }
}

@Composable
private fun Transport(state: PlayerState, haptics: Boolean) {
    val player = LocalActions.current.player
    val feedback = LocalHapticFeedback.current
    fun tap(action: () -> Unit): () -> Unit = {
        if (haptics) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        action()
    }
    // Media controls keep their order in right-to-left languages, like on physical players.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            MixIconButton(Icons.Rounded.Shuffle, if (state.shuffle) "Shuffle is on" else "Shuffle is off", tap(player::toggleShuffle), active = state.shuffle)
            MixIconButton(Icons.Rounded.SkipPrevious, "Previous song", tap(player::previous), size = 38.dp)
            Box(contentAlignment = Alignment.Center) {
                if (state.isBuffering) CircularProgressIndicator(Modifier.size(80.dp), color = Mix.colors.accent, strokeWidth = 2.5.dp)
                Box(
                    Modifier.semantics { contentDescription = if (state.isPlaying) "Pause" else "Play" }
                        .pressable(tap(player::togglePlay), shape = CircleShape, scale = 0.94f)
                        .size(70.dp).background(Mix.colors.text),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Mix.colors.background, modifier = Modifier.size(38.dp))
                }
            }
            MixIconButton(Icons.Rounded.SkipNext, "Next song", tap(player::next), enabled = state.upcoming.isNotEmpty() || state.repeatMode == Player.REPEAT_MODE_ALL, size = 38.dp)
            MixIconButton(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> "Repeating this song"
                    Player.REPEAT_MODE_ALL -> "Repeating the queue"
                    else -> "Repeat is off"
                },
                tap(player::cycleRepeat),
                active = state.repeatMode != Player.REPEAT_MODE_OFF
            )
        }
    }
}

@Composable
private fun Extras(settings: AppSettings) {
    val player = LocalActions.current.player
    val preference by player.trackPreference.collectAsStateWithLifecycle()
    val deadline by PlaybackControls.sleepDeadline.collectAsStateWithLifecycle()
    val atEnd by PlaybackControls.sleepAtTrackEnd.collectAsStateWithLifecycle()
    val loop by PlaybackControls.abLoop.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<PlayerSheet?>(null) }
    val speed = preference?.speed ?: settings.playbackSpeed
    // A TV plays at its own speed and with its own sound settings.
    val casting = player.castStatus.collectAsStateWithLifecycle().value !is CastStatus.Off
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        MixIconButton(Icons.Rounded.Speed, "Speed, ${speedLabel(speed)}", { sheet = PlayerSheet.SPEED }, active = speed != 1f, enabled = !casting, size = 22.dp)
        MixIconButton(Icons.Rounded.Bedtime, "Sleep timer", { sheet = PlayerSheet.SLEEP }, active = deadline != null || atEnd, size = 22.dp)
        Box(
            Modifier.size(48.dp)
                .semantics {
                    contentDescription = when {
                        loop == null -> "Loop a part: mark the start"
                        loop?.endMs == null -> "Loop a part: mark the end"
                        else -> "Stop looping"
                    }
                }
                .pressable(player::toggleAbLoop, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (loop != null && loop?.endMs == null) "A–" else "A–B",
                style = Mix.type.labelLarge,
                color = if (loop != null) Mix.colors.accent else Mix.colors.text
            )
        }
        MixIconButton(if (casting) Icons.Rounded.CastConnected else Icons.Rounded.Cast, "Play on a TV or speaker", { sheet = PlayerSheet.CAST }, active = casting, size = 22.dp)
        MixIconButton(
            Icons.Rounded.GraphicEq, "Sound", { sheet = PlayerSheet.SOUND },
            active = preference?.eqPreset != null || (preference?.gainDb ?: 0f) != 0f || settings.equalizerEnabled,
            enabled = !casting, size = 22.dp
        )
    }
    when (sheet) {
        PlayerSheet.SPEED -> SpeedSheet(settings, preference) { sheet = null }
        PlayerSheet.SLEEP -> SleepSheet { sheet = null }
        PlayerSheet.SOUND -> SoundSheet(settings, preference) { sheet = null }
        PlayerSheet.CAST -> CastSheet { sheet = null }
        null -> Unit
    }
}

private enum class PlayerSheet { SPEED, SLEEP, SOUND, CAST }
