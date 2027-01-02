package com.wshuai.liyue.player

import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.tr
import kotlinx.coroutines.launch
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.wshuai.liyue.MainActivity

/**
 * Plays downloaded MP3s in the background. Media3 provides the media notification,
 * lock-screen / Bluetooth controls, audio focus and "pause when headphones unplug".
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val failures = PlaybackFailureGuard()
    private var errorSeq = System.currentTimeMillis()
    private var plays: PlayRecorder? = null

    override fun onCreate() {
        super.onCreate()
        // Local files are read as before; a streamed item's placeholder address is swapped for the
        // real audio address (and the headers its site requires) when the player starts loading it.
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000).setAllowCrossProtocolRedirects(false)
        val resolving = androidx.media3.datasource.ResolvingDataSource.Factory(http) { spec ->
            val page = spec.uri.takeIf(::isStreamUri)?.let(::pageOf) ?: return@Factory spec
            // Once YouTube has refused, the next songs go elsewhere at once, see playElsewhere.
            if ((isYouTube(page) || com.wshuai.liyue.isNamed(page)) && StreamResolver.instead(page) != null)
                throw java.io.IOException(SecondSource.REMEMBERED)
            val stream = StreamResolver.resolve(page)
            // Some hosts (Bilibili's overseas mirrors answer 567) refuse a request without a
            // Range header, which the HTTP source leaves out when reading from the start.
            val headers = if (spec.position == 0L && spec.length == C.LENGTH_UNSET.toLong())
                stream.headers + ("Range" to "bytes=0-") else stream.headers
            spec.buildUpon().setUri(android.net.Uri.parse(stream.url)).setHttpRequestHeaders(headers).build()
        }
        // Streamed audio goes through the playback cache, so the address is only looked up for
        // what is not on the phone yet; local files are read directly.
        val sources = StreamCache.factory(this, androidx.media3.datasource.DefaultDataSource.Factory(this), resolving)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(sources).setLoadErrorHandlingPolicy(
                // A refusal stays one when asked again at once; the other source gets its turn without that.
                object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                    override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                        if (SecondSource.refused(info.exception)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
                },
            ))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        exo = player
        live = this
        player.skipSilenceEnabled = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("skip_silence", false)
        // The equalizer follows the player's audio session, which already exists here and can change later.
        AudioEffects.attach(this, player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = AudioEffects.attach(this@PlaybackService, audioSessionId)
        })
        // The screens save the position only while they are visible; with the app in the
        // background this keeps it fresh, so being killed loses at most a few seconds.
        timerScope.launch {
            while (true) {
                kotlinx.coroutines.delay(15_000)
                if (player.isPlaying) persist(player)
            }
        }
        attachErrorRecovery(player)
        plays = PlayRecorder(this, player).also { player.addListener(it) }
        restoreLastSession(player)
        // Request code differs from DownloadService's (0) so the extras aren't overwritten.
        val openApp = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(ResolveLocalUris)
            .build()
    }

    /** Goes on with the next item after one that cannot be played, or stops when none can. */
    private fun skipBroken(player: ExoPlayer, wasPlaying: Boolean) {
        val stop = failures.record(player.mediaItemCount)
        val title = player.currentMediaItem?.mediaMetadata?.title?.toString()?.ifBlank { null }
            ?: tr("这个文件", "This file")
        publishError(title, skipped = !stop && player.nextMediaItemIndex != C.INDEX_UNSET)
        if (stop) {
            player.pause()
            return
        }
        val next = player.nextMediaItemIndex
        if (next == C.INDEX_UNSET) {
            player.pause()
        } else {
            player.seekTo(next, 0L)
            player.prepare()
            if (wasPlaying) player.play()
        }
    }

    /**
     * YouTube refused this network: puts the same song from another site in the place of the item.
     * A new item keeps the two recordings apart in the playback cache.
     */
    private fun playElsewhere(player: ExoPlayer, id: String, wasPlaying: Boolean) {
        val at = player.currentPosition
        timerScope.launch {
            val other = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { SecondSource.find(streamPage(id)) }
                    .onFailure { android.util.Log.w("LiyueStream", "no second source: ${it.toString().take(300)}") }.getOrNull()
            }
            val item = player.currentMediaItem
            if (item?.mediaId != id) return@launch   // the listener moved on meanwhile
            if (other == null) return@launch skipBroken(player, wasPlaying)
            android.util.Log.i("LiyueStream", "playing $other instead of the YouTube page")
            com.wshuai.liyue.ListenRadio.moved(id, streamMediaId(other))
            player.replaceMediaItem(player.currentMediaItemIndex, StreamItem(
                item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), other).toMediaItem())
            player.prepare()
            player.seekTo(at)
            if (wasPlaying) player.play()
        }
    }

    /**
     * One missing or corrupt file is skipped; a whole queue of them stops instead of
     * looping. This lives in the service so it also works with the app UI closed.
     */
    private fun attachErrorRecovery(player: ExoPlayer) {

        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                // Keeps the home-screen widget current even when the app's screens are closed.
                com.wshuai.liyue.widget.PlayerWidget.update(this@PlaybackService,
                    player.mediaMetadata.title?.toString(), player.mediaMetadata.artist?.toString(), player.isPlaying)
                if (player.isPlaying && events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    player.currentMediaItem?.mediaId?.toLongOrNull()?.let { id ->
                        val prefs = getSharedPreferences("local_music", 0)
                        val recent = prefs.getString("recent", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
                        if (recent.firstOrNull() != id) prefs.edit().putString("recent",
                            (listOf(id) + recent).distinct().take(50).joinToString(",")).apply()
                    }
                }
                if (!player.playWhenReady && events.containsAny(
                        Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_POSITION_DISCONTINUITY
                    )) persist(player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // "Stop after this track" has done its job once the player pauses at the item's end.
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    exo?.pauseAtEndOfMediaItems = false
                    PlayerConnection.sleepAt.value = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Only carry on playing if music was playing: a broken file found while restoring
                // the last session must not make the app start sounding by itself.
                val wasPlaying = player.playWhenReady
                // A stream address can expire or be tied to the previous network: look it up
                // again once before giving up on the item.
                val id = player.currentMediaItem?.mediaId.orEmpty()
                android.util.Log.w("LiyueStream", "playback error on ${id.take(60)}: ${error.cause?.message ?: error.message}")
                if (isStreamId(id) && streamPage(id).let { isYouTube(it) || com.wshuai.liyue.isNamed(it) } && SecondSource.refused(error)) {
                    playElsewhere(player, id, wasPlaying)
                    return
                }
                if (isStreamId(id) && streamRetried != id) {
                    streamRetried = id
                    StreamResolver.invalidate(streamPage(id))
                    val at = player.currentPosition
                    player.prepare()
                    player.seekTo(at)
                    if (wasPlaying) player.play()
                    return
                }
                skipBroken(player, wasPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && player.isPlaying) failures.reset()
            }
        })
    }

    /** Controllers send items by id; point each one back at its file in MediaStore. */
    private object ResolveLocalUris : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.mapNotNull { item ->
                when {
                    item.localConfiguration != null -> item
                    item.mediaId.toLongOrNull() != null || isStreamId(item.mediaId) ->
                        item.buildUpon().setUri(mediaUri(item.mediaId)).setMimeType(streamType(item.mediaId)).build()
                    else -> null
                }
            }.toMutableList()
        )

        /** Headset play after the app was killed resumes where the listener left off. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val player = mediaSession.player
            val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    items,
                    player.currentMediaItemIndex.coerceAtLeast(0),
                    player.currentPosition.coerceAtLeast(0L),
                ),
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Media id of the streamed item whose address was already refreshed once after an error. */
    private var streamRetried: String? = null

    // ---- Sleep timer. It runs here, not in the UI, so it still fires with the screen off.
    private var exo: ExoPlayer? = null
    private val timerScope = kotlinx.coroutines.MainScope()
    private var sleepJob: kotlinx.coroutines.Job? = null

    fun setSkipSilence(on: Boolean) { exo?.skipSilenceEnabled = on }

    /** Stops playback after [minutes] with a short fade; 0 cancels any timer. */
    fun sleepIn(minutes: Int) {
        sleepJob?.cancel()
        exo?.pauseAtEndOfMediaItems = false
        PlayerConnection.sleepAt.value = null
        val player = exo ?: return
        if (minutes <= 0) return
        val end = System.currentTimeMillis() + minutes * 60_000L
        PlayerConnection.sleepAt.value = end
        sleepJob = timerScope.launch {
            kotlinx.coroutines.delay((end - System.currentTimeMillis() - 5_000).coerceAtLeast(0))
            val before = player.volume
            try {
                for (step in 9 downTo 1) { player.volume = before * step / 10f; kotlinx.coroutines.delay(500) }
                player.pause()
            } finally {
                player.volume = before   // the fade must never become the saved volume
                PlayerConnection.sleepAt.value = null
            }
        }
    }

    /** Stops exactly when the current track ends, wherever the user seeks meanwhile. */
    fun sleepAfterTrack() {
        sleepJob?.cancel()
        val player = exo ?: return
        player.pauseAtEndOfMediaItems = true
        PlayerConnection.sleepAt.value = PlayerConnection.SLEEP_AFTER_TRACK
    }

    /** Bring back the queue and position from last time, paused — no surprise audio on launch. */
    private fun restoreLastSession(player: ExoPlayer) {
        val saved = PlayerPrefs.load(this) ?: return
        player.setMediaItems(saved.queue.map { it.toMediaItem() }, saved.index, saved.positionMs)
        player.shuffleModeEnabled = saved.shuffle
        player.repeatMode = saved.repeatMode
        player.volume = saved.volume
        player.prepare()
    }

    /** Save where we were, so reopening the app resumes the same song. */
    private fun persist(player: Player?) {
        if (player == null || player.mediaItemCount == 0) return
        val queue = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            SavedTrack(
                mediaId = item.mediaId,
                title = item.mediaMetadata.title?.toString().orEmpty(),
                artist = item.mediaMetadata.artist?.toString().orEmpty(),
            )
        }
        PlayerPrefs.save(
            this,
            SavedPlayback(
                queue = queue,
                index = player.currentMediaItemIndex.coerceAtLeast(0),
                positionMs = player.currentPosition.coerceAtLeast(0L),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                volume = player.volume,
            ),
        )
    }

    /** The UI reads these extras; controllers never see [PlaybackException] directly. */
    private fun publishError(title: String, skipped: Boolean) {
        errorSeq++
        session?.setSessionExtras(
            Bundle().apply {
                putLong(PlayerExtras.ERROR_SEQ, errorSeq)
                putString(PlayerExtras.ERROR_TITLE, title)
                putBoolean(PlayerExtras.ERROR_SKIPPED, skipped)
            },
        )
    }

    /**
     * Swiping the app away from recents ends playback: the user expects music to continue in the
     * background but not after the app has been closed. The position is saved for next time.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        com.wshuai.liyue.ListenRadio.stop()
        val player = session?.player
        player?.pause()
        persist(player)
        stopSelf()
    }

    override fun onDestroy() {
        sleepJob?.cancel()
        timerScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        PlayerConnection.sleepAt.value = null
        if (live === this) live = null
        AudioEffects.release()
        plays?.finish()
        session?.run {
            com.wshuai.liyue.widget.PlayerWidget.update(this@PlaybackService,
                player.mediaMetadata.title?.toString(), player.mediaMetadata.artist?.toString(), false)
            persist(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        /** The running service, for same-process calls such as the sleep timer. */
        internal var live: PlaybackService? = null
    }
}
