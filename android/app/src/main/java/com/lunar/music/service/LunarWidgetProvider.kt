package com.lunar.music.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import com.lunar.music.LunarApp
import com.lunar.music.MainActivity
import com.lunar.music.R

/**
 * Home-screen "now playing" card: artwork, title, artist and prev/play-pause/next.
 *
 * Deliberately RemoteViews only — no Glance, no extra dependency — so the widget costs the
 * system a few KB and never keeps the app process alive on its own. State is pushed from
 * [LunarPlaybackService.pushSessionAndNotification] whenever playback changes, and pulled from
 * the coordinator when the launcher asks for a refresh (boot / re-add / resize).
 */
class LunarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val state = (context.applicationContext as? LunarApp)?.coordinator?.playbackState?.value
        val track = state?.currentTrack
        val views = buildViews(
            context = context,
            title = track?.title ?: context.getString(R.string.app_name),
            artist = track?.artist ?: context.getString(R.string.widget_idle),
            isPlaying = state?.isPlaying == true,
            artwork = null,
        )
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
        // Ask the service (if it is alive) to re-push the real artwork and transport state.
        if (track != null) LunarPlaybackService.notifyStateChanged(context)
    }

    companion object {
        fun updateAll(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            artwork: Bitmap?,
        ) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = try {
                manager.getAppWidgetIds(ComponentName(context, LunarWidgetProvider::class.java))
            } catch (_: Throwable) {
                return
            }
            if (ids == null || ids.isEmpty()) return
            val views = buildViews(context, title, artist, isPlaying, artwork)
            for (id in ids) {
                try {
                    manager.updateAppWidget(id, views)
                } catch (_: Throwable) {
                }
            }
        }

        private fun buildViews(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            artwork: Bitmap?,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.lunar_widget)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_toggle,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            )
            if (artwork != null) {
                views.setImageViewBitmap(R.id.widget_art, artwork)
            } else {
                views.setImageViewResource(R.id.widget_art, R.drawable.ic_lunar_note)
            }

            views.setOnClickPendingIntent(R.id.widget_prev, serviceIntent(context, LunarPlaybackService.ACTION_PREV, 11))
            views.setOnClickPendingIntent(R.id.widget_toggle, serviceIntent(context, LunarPlaybackService.ACTION_TOGGLE, 12))
            views.setOnClickPendingIntent(R.id.widget_next, serviceIntent(context, LunarPlaybackService.ACTION_NEXT, 13))
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            return views
        }

        private fun serviceIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, LunarPlaybackService::class.java).setAction(action)
            return PendingIntent.getService(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        private fun openAppIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                10,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
