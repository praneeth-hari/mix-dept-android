package app.aeri.mobile.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.aeri.mobile.MainActivity
import app.aeri.mobile.R

class AeriWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        val cmd = when (intent.action) {
            ACTION_WIDGET_TOGGLE -> MediaCommand.TOGGLE
            ACTION_WIDGET_NEXT -> MediaCommand.NEXT
            ACTION_WIDGET_PREV -> MediaCommand.PREV
            else -> null
        }
        if (cmd != null) {
            val pendingResult = goAsync()
            MediaControllerCommandHelper.dispatch(context, cmd) {
                pendingResult.finish()
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId, lastTitle, lastArtist, lastIsPlaying)
        }
    }

    companion object {
        private const val ACTION_WIDGET_TOGGLE = "app.aeri.mobile.WIDGET_TOGGLE"
        private const val ACTION_WIDGET_NEXT = "app.aeri.mobile.WIDGET_NEXT"
        private const val ACTION_WIDGET_PREV = "app.aeri.mobile.WIDGET_PREV"

        @Volatile private var lastTitle: String = "MIX DEPT"
        @Volatile private var lastArtist: String = "Tap to open"
        @Volatile private var lastIsPlaying: Boolean = false

        fun pushState(context: Context, title: String?, artist: String?, isPlaying: Boolean) {
            lastTitle = title?.takeIf { it.isNotBlank() } ?: "MIX DEPT"
            lastArtist = artist?.takeIf { it.isNotBlank() } ?: "Ready to play"
            lastIsPlaying = isPlaying

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, AeriWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id, lastTitle, lastArtist, lastIsPlaying)
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            title: String,
            artist: String,
            isPlaying: Boolean
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_aeri_player)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )

            val openIntent = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)

            views.setOnClickPendingIntent(R.id.widget_prev, broadcastActionIntent(context, ACTION_WIDGET_PREV, 1))
            views.setOnClickPendingIntent(R.id.widget_play_pause, broadcastActionIntent(context, ACTION_WIDGET_TOGGLE, 2))
            views.setOnClickPendingIntent(R.id.widget_next, broadcastActionIntent(context, ACTION_WIDGET_NEXT, 3))

            manager.updateAppWidget(widgetId, views)
        }

        private fun broadcastActionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, AeriWidgetProvider::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
