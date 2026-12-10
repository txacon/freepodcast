package com.freepodcast.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.freepodcast.MainActivity
import com.freepodcast.R
import com.freepodcast.playback.FreePodcastMediaService

/**
 * Minimalist OLED Amber Studio home screen widget updated exclusively on
 * playback state transitions (zero periodic polling).
 */
class FreePodcastWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val views = buildRemoteViews(
            context = context,
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            subtitle = prefs.getString(KEY_SUBTITLE, "").orEmpty(),
            isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
            isLiveRadio = prefs.getBoolean(KEY_IS_LIVE_RADIO, false),
        )
        appWidgetManager.updateAppWidget(appWidgetIds, views)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != ACTION_TOGGLE_PLAY &&
            action != ACTION_SEEK_BACK &&
            action != ACTION_SEEK_FORWARD
        ) {
            return
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasMedia = prefs.getBoolean(KEY_HAS_MEDIA, false)
        if (action == ACTION_TOGGLE_PLAY && !hasMedia) {
            launchMainActivity(context)
            return
        }

        val serviceIntent = Intent(context, FreePodcastMediaService::class.java).apply {
            this.action = action
        }
        runCatching {
            context.startService(serviceIntent)
        }.onFailure {
            launchMainActivity(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_PLAY = "com.freepodcast.widget.ACTION_TOGGLE_PLAY"
        const val ACTION_SEEK_BACK = "com.freepodcast.widget.ACTION_SEEK_BACK"
        const val ACTION_SEEK_FORWARD = "com.freepodcast.widget.ACTION_SEEK_FORWARD"

        private const val PREFS_NAME = "freepodcast_widget_state"
        private const val KEY_TITLE = "title"
        private const val KEY_SUBTITLE = "subtitle"
        private const val KEY_IS_PLAYING = "is_playing"
        private const val KEY_IS_LIVE_RADIO = "is_live_radio"
        private const val KEY_HAS_MEDIA = "has_media"

        private const val REQUEST_OPEN_APP = 0
        private const val REQUEST_TOGGLE_PLAY = 1
        private const val REQUEST_SEEK_BACK = 2
        private const val REQUEST_SEEK_FORWARD = 3

        fun updateAllWidgets(
            context: Context,
            title: String,
            subtitle: String,
            isPlaying: Boolean,
            isLiveRadio: Boolean,
            hasMedia: Boolean,
        ) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val ids = appWidgetManager.getAppWidgetIds(
                ComponentName(context, FreePodcastWidgetProvider::class.java),
            )

            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TITLE, title)
                .putString(KEY_SUBTITLE, subtitle)
                .putBoolean(KEY_IS_PLAYING, isPlaying)
                .putBoolean(KEY_IS_LIVE_RADIO, isLiveRadio)
                .putBoolean(KEY_HAS_MEDIA, hasMedia)
                .apply()

            if (ids.isEmpty()) return

            val views = buildRemoteViews(
                context = context,
                title = title,
                subtitle = subtitle,
                isPlaying = isPlaying,
                isLiveRadio = isLiveRadio,
            )
            appWidgetManager.updateAppWidget(ids, views)
        }

        private fun buildRemoteViews(
            context: Context,
            title: String,
            subtitle: String,
            isPlaying: Boolean,
            isLiveRadio: Boolean,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_freepodcast)
            views.setTextViewText(
                R.id.widget_title,
                title.ifBlank { context.getString(R.string.widget_empty_title) },
            )
            views.setTextViewText(
                R.id.widget_subtitle,
                subtitle.ifBlank { context.getString(R.string.widget_empty_subtitle) },
            )

            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )
            views.setContentDescription(
                R.id.widget_btn_play_pause,
                context.getString(if (isPlaying) R.string.action_pause else R.string.action_play),
            )

            val seekVisibility = if (isLiveRadio) View.GONE else View.VISIBLE
            views.setViewVisibility(R.id.widget_btn_back, seekVisibility)
            views.setViewVisibility(R.id.widget_btn_forward, seekVisibility)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_OPEN_APP,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_content_area, openAppPendingIntent)

            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                actionPendingIntent(context, REQUEST_TOGGLE_PLAY, ACTION_TOGGLE_PLAY),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_back,
                actionPendingIntent(context, REQUEST_SEEK_BACK, ACTION_SEEK_BACK),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_forward,
                actionPendingIntent(context, REQUEST_SEEK_FORWARD, ACTION_SEEK_FORWARD),
            )

            return views
        }

        private fun actionPendingIntent(
            context: Context,
            requestCode: Int,
            action: String,
        ): PendingIntent {
            val intent = Intent(context, FreePodcastWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun launchMainActivity(context: Context) {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(launchIntent)
        }
    }
}
