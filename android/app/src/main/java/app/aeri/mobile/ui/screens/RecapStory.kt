package app.aeri.mobile.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import app.aeri.mobile.R
import app.aeri.mobile.domain.RankedItem
import app.aeri.mobile.domain.Recap
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.PillButton
import app.aeri.mobile.ui.components.PillStyle
import app.aeri.mobile.ui.components.songCount
import app.aeri.mobile.ui.theme.ArtworkBackdrop
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Motion
import app.aeri.mobile.ui.theme.rememberArtworkMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private const val Slides = 4
private const val SlideMs = 6_000

/** Four slides that move on by themselves. Tap right or left to step, hold to pause. */
@Composable
fun RecapStory(recap: Recap, onClose: () -> Unit) {
    var slide by remember { mutableIntStateOf(0) }
    var held by remember { mutableStateOf(false) }
    val time = remember { Animatable(0f) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = Mix.colors.accent.toArgb()
    val still = Mix.reducedMotion
    fun step(by: Int) { slide = (slide + by).coerceIn(0, Slides - 1) }

    LaunchedEffect(slide) { time.snapTo(0f) }
    LaunchedEffect(slide, held) {
        // The last slide has a button on it, and reduced motion means nothing moves unasked.
        if (held || still || slide == Slides - 1) return@LaunchedEffect
        time.animateTo(1f, tween(((1f - time.value) * SlideMs).toInt(), easing = LinearEasing))
        step(1)
    }

    BackHandler(onBack = onClose)
    Box(
        Modifier.fillMaxSize().background(Mix.colors.background)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Next slide") { step(1); true },
                    CustomAccessibilityAction("Previous slide") { step(-1); true }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { held = true; tryAwaitRelease(); held = false },
                    onTap = { step(if (it.x < size.width * 0.35f) -1 else 1) },
                    onLongPress = {}
                )
            }
    ) {
        ArtworkBackdrop(rememberArtworkMood(recap.stats.topTracks.firstOrNull()?.thumbUrl), 0.9f, alive = false)
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(Slides) { i ->
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Mix.colors.text.copy(alpha = 0.22f))) {
                        val filled = if (i < slide || (i == slide && (still || slide == Slides - 1))) 1f else if (i == slide) time.value else 0f
                        Box(Modifier.fillMaxWidth(filled).height(3.dp).background(Mix.colors.text))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${recap.period.label()} recap", style = Mix.type.titleSmall, color = Mix.colors.text, modifier = Modifier.weight(1f))
                MixIconButton(Icons.Rounded.Close, "Close recap", onClose)
            }
            AnimatedContent(
                slide, Modifier.weight(1f),
                transitionSpec = { fadeIn(tween(Motion.STANDARD)) togetherWith fadeOut(tween(Motion.QUICK)) }, label = "slide"
            ) { index ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                    when (index) {
                        0 -> TimeSlide(recap)
                        1 -> Ranked("Your top songs", recap.stats.topTracks)
                        2 -> ArtistSlide(recap)
                        else -> HabitSlide(recap) {
                            scope.launch { shareRecap(context, recap, accent) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Big(text: String) = Text(text, style = Mix.type.displaySmall.copy(fontSize = Mix.type.displaySmall.fontSize * 1.5f, lineHeight = Mix.type.displaySmall.lineHeight * 1.5f), color = Mix.colors.text)

@Composable
private fun Small(text: String) = Text(text, style = Mix.type.bodyLarge, color = Mix.colors.secondary, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun TimeSlide(recap: Recap) {
    Text("You listened for", style = Mix.type.titleLarge, color = Mix.colors.secondary)
    Big(listeningTime(recap.stats.totalListeningMs))
    Small("${plays(recap.stats.totalPlays)} of ${songCount(recap.stats.uniqueTracks)}, on ${if (recap.activeDays == 1) "1 day" else "${recap.activeDays} days"}")
}

@Composable
private fun Ranked(title: String, rows: List<RankedItem>) {
    Text(title, style = Mix.type.headlineLarge, color = Mix.colors.text, modifier = Modifier.padding(bottom = 16.dp))
    rows.take(5).forEachIndexed { i, row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", style = Mix.type.headlineSmall, color = Mix.colors.accent, modifier = Modifier.width(32.dp))
            if (row.track != null) {
                Artwork(row.thumbUrl, Modifier.size(52.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(row.name, style = Mix.type.titleMedium, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (row.track != null) "${row.subtitle} • ${plays(row.playCount)}" else plays(row.playCount), style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ArtistSlide(recap: Recap) {
    Ranked("Your top artists", recap.stats.topArtists)
    if (recap.newArtists > 0) Small("${if (recap.newArtists == 1) "1 artist was" else "${recap.newArtists} artists were"} new to you")
}

@Composable
private fun HabitSlide(recap: Recap, onShare: () -> Unit) {
    recap.busiestWeekday?.let {
        Text("Your day was", style = Mix.type.titleLarge, color = Mix.colors.secondary)
        Big(it.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()))
    }
    recap.busiestHour?.let { Small("You listened most around ${LocalTime.of(it, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}") }
    if (recap.stats.longestStreakDays > 1) Small("Longest streak: ${recap.stats.longestStreakDays} days in a row")
    Spacer(Modifier.height(28.dp))
    PillButton("Share recap", onShare, icon = Icons.Rounded.Share, style = PillStyle.ACCENT)
}

/** Draws the recap as a picture and opens the share sheet. */
private suspend fun shareRecap(context: Context, recap: Recap, accent: Int) {
    val file = withContext(Dispatchers.IO) {
        File(context.cacheDir, "shared").apply { mkdirs() }.resolve("mix-dept-recap.png").also { f ->
            val image = drawRecap(context, recap, accent)
            f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, "Share recap"))
}

private fun drawRecap(context: Context, recap: Recap, accent: Int): Bitmap {
    val w = 1080
    val h = 1920
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(0xFF0C0A0E.toInt())
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, 0f, w * 0.6f, h * 0.6f, accent and 0x66FFFFFF, 0, Shader.TileMode.CLAMP)
    })
    val inter = ResourcesCompat.getFont(context, R.font.inter_variable) ?: Typeface.DEFAULT
    fun paint(size: Float, color: Int, weight: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = inter
        fontVariationSettings = "'wght' $weight"
    }
    val left = 88f
    fun line(text: String, y: Float, paint: TextPaint, x: Float = left) {
        canvas.drawText(TextUtils.ellipsize(text, paint, w - x - left, TextUtils.TruncateAt.END).toString(), x, y, paint)
    }
    val white = 0xFFF2F0F5.toInt()
    val grey = 0xFFB2ACBA.toInt()
    line("MIX DEPT", 190f, paint(44f, white, 700))
    line("${recap.period.label()} recap", 256f, paint(40f, grey, 500))
    line(listeningTime(recap.stats.totalListeningMs), 470f, paint(120f, white, 700))
    line("${plays(recap.stats.totalPlays)} of ${songCount(recap.stats.uniqueTracks)}", 540f, paint(42f, grey, 500))
    var y = 720f
    for ((title, rows) in listOf("Top songs" to recap.stats.topTracks, "Top artists" to recap.stats.topArtists)) {
        line(title, y, paint(46f, accent, 700))
        rows.take(5).forEachIndexed { i, row ->
            y += 82f
            line("${i + 1}", y, paint(44f, grey, 600))
            line(row.name, y, paint(44f, white, 600), left + 72f)
        }
        y += 150f
    }
    return bitmap
}
