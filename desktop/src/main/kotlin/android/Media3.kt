@file:Suppress("PackageDirectoryMismatch", "unused")

package androidx.media3.common

/** The part of Media3's player interface that the play history and the saved queue rely on. */
interface Player {
    val currentMediaItem: MediaItem?
    val isPlaying: Boolean
    val duration: Long

    class Events
    interface Listener {
        fun onIsPlayingChanged(isPlaying: Boolean) = Unit
        fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = Unit
        fun onPlaybackStateChanged(playbackState: Int) = Unit
        fun onEvents(player: Player, events: Events) = Unit
    }

    companion object {
        const val REPEAT_MODE_OFF = 0
        const val REPEAT_MODE_ONE = 1
        const val REPEAT_MODE_ALL = 2
        const val STATE_ENDED = 4
        const val MEDIA_ITEM_TRANSITION_REASON_REPEAT = 0
        const val MEDIA_ITEM_TRANSITION_REASON_AUTO = 1
        const val MEDIA_ITEM_TRANSITION_REASON_SEEK = 2
    }
}

class MediaMetadata(val title: CharSequence?, val artist: CharSequence?)
class MediaItem(val mediaId: String, val mediaMetadata: MediaMetadata)
