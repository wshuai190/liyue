package com.wshuai.liyue.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.wshuai.liyue.MainActivity
import com.wshuai.liyue.R
import com.wshuai.liyue.player.PlaybackService
import com.wshuai.liyue.player.PlayerPrefs

/** Home-screen player: current song, previous, play/pause, next. */
object PlayerWidget {

    private const val FILE = "player_widget"
    private const val K_TITLE = "title"
    private const val K_ARTIST = "artist"
    private const val K_PLAYING = "playing"

    /** Shows this state on every widget and remembers it. Cheap to call when nothing changed. */
    fun update(ctx: Context, title: String?, artist: String?, playing: Boolean) {
        val app = ctx.applicationContext
        val name = title?.takeIf { it.isNotBlank() }
        val singer = artist?.takeIf { it.isNotBlank() }
        val on = playing && name != null
        val prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (prefs.getString(K_TITLE, null) == name && prefs.getString(K_ARTIST, null) == singer &&
            prefs.getBoolean(K_PLAYING, false) == on) return
        prefs.edit().putString(K_TITLE, name).putString(K_ARTIST, singer).putBoolean(K_PLAYING, on).apply()
        redraw(app)
    }

    /** Draws the remembered state again, e.g. after a reboot. */
    internal fun redraw(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(ctx, PlayerWidgetProvider::class.java))
        if (ids.isEmpty()) return
        manager.updateAppWidget(ids, views(ctx))
    }

    private fun views(ctx: Context): RemoteViews {
        val prefs = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val title = prefs.getString(K_TITLE, null)
        val playing = prefs.getBoolean(K_PLAYING, false)
        val open = openApp(ctx, showPlayer = title != null)
        // Starting the service with nothing to play would never go to the foreground, and Android
        // stops the app for that. So without a saved queue the button just opens the app.
        val canPlay = title != null && (playing || PlayerPrefs.load(ctx) != null)
        return RemoteViews(ctx.packageName, R.layout.widget_player).apply {
            setTextViewText(R.id.widget_title, title ?: ctx.getString(R.string.widget_idle_title))
            setTextViewText(
                R.id.widget_artist,
                if (title == null) ctx.getString(R.string.widget_idle_text) else prefs.getString(K_ARTIST, null).orEmpty(),
            )
            setImageViewResource(R.id.widget_play, if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
            setContentDescription(R.id.widget_play, ctx.getString(if (playing) R.string.widget_pause else R.string.widget_play))
            setOnClickPendingIntent(R.id.widget_text, open)
            setOnClickPendingIntent(R.id.widget_play, if (canPlay) playPause(ctx, playing) else open)
            setOnClickPendingIntent(R.id.widget_previous, skip(ctx, PlayerWidgetProvider.ACTION_PREVIOUS))
            setOnClickPendingIntent(R.id.widget_next, skip(ctx, PlayerWidgetProvider.ACTION_NEXT))
        }
    }

    private fun openApp(ctx: Context, showPlayer: Boolean) = PendingIntent.getActivity(
        ctx, 20,
        Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_PLAYER, showPlayer),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * A media key sent straight to the service. While paused it is PLAY, which always leads to
     * playback; while playing it toggles, so a widget left on "playing" by a killed app still works.
     */
    private fun playPause(ctx: Context, playing: Boolean): PendingIntent {
        val key = if (playing) KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        return PendingIntent.getForegroundService(
            ctx, key,
            Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(ctx, PlaybackService::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, key)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun skip(ctx: Context, action: String) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, PlayerWidgetProvider::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class PlayerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        PlayerWidget.redraw(context)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREVIOUS -> control(context) { it.seekToPrevious() }
            ACTION_NEXT -> control(context) { it.seekToNext() }
            else -> super.onReceive(context, intent)
        }
    }

    /**
     * Skipping while paused does not start playback, so the service may not be started for it from
     * the background. Binding a short-lived controller is allowed and works in every state.
     */
    private fun control(context: Context, action: (MediaController) -> Unit) {
        val app = context.applicationContext
        val broadcast = goAsync()
        val main = Handler(Looper.getMainLooper())
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
            .buildAsync()
        var finished = false
        fun finish() {
            if (finished) return
            finished = true
            MediaController.releaseFuture(future)
            broadcast.finish()
        }
        future.addListener({
            val c = runCatching { future.get() }.getOrNull()
            if (c == null || finished || c.mediaItemCount == 0) {
                finish()
            } else {
                action(c)
                // Give the service time to handle the command before letting go of it.
                main.postDelayed({
                    if (!finished) {
                        PlayerWidget.update(app, c.mediaMetadata.title?.toString(),
                            c.mediaMetadata.artist?.toString(), c.playWhenReady)
                        finish()
                    }
                }, 700)
            }
        }, ContextCompat.getMainExecutor(app))
        main.postDelayed({ finish() }, 8_000)
    }

    companion object {
        const val ACTION_PREVIOUS = "com.wshuai.liyue.widget.PREVIOUS"
        const val ACTION_NEXT = "com.wshuai.liyue.widget.NEXT"
    }
}
