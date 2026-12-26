package app.aeri.mobile.system

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.aeri.mobile.PlaybackService

enum class MediaCommand {
    TOGGLE,
    NEXT,
    PREV
}

@androidx.annotation.OptIn(UnstableApi::class)
object MediaControllerCommandHelper {
    fun dispatch(
        context: Context,
        command: MediaCommand,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        val token = SessionToken(appCtx, ComponentName(appCtx, PlaybackService::class.java))
        val future = MediaController.Builder(appCtx, token).buildAsync()
        future.addListener({
            var mc: MediaController? = null
            var handled = false
            try {
                mc = future.get()
                if (mc.mediaItemCount > 0) {
                    when (command) {
                        MediaCommand.TOGGLE -> Util.handlePlayPauseButtonAction(mc)
                        MediaCommand.NEXT -> if (mc.hasNextMediaItem()) mc.seekToNextMediaItem()
                        MediaCommand.PREV -> {
                            if (mc.currentPosition > 3000L) mc.seekTo(0L)
                            else if (mc.hasPreviousMediaItem()) mc.seekToPreviousMediaItem()
                            else mc.seekTo(0L)
                        }
                    }
                    handled = true
                }
            } catch (_: Exception) {
                handled = false
            } finally {
                try {
                    mc?.release()
                } catch (_: Exception) {
                }
                onComplete?.invoke(handled)
            }
        }, ContextCompat.getMainExecutor(appCtx))
    }
}
