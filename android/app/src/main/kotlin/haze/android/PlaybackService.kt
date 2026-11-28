package haze.android

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import haze.app.AppModel
import haze.model.Track
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps music playing with the screen off, and gives the notification and lock screen their controls. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = (application as HazeApplication).app()
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, SessionPlayer(app, mainLooper)).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away from recent apps while paused: nothing to keep going for.
        val player = session?.player
        if (player == null || !player.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/**
 * Shows Haze's player to Android: what's playing (with the cover), play and pause, next and
 * previous, and seeking. The song before and after are listed so the skip buttons appear.
 */
@OptIn(UnstableApi::class)
private class SessionPlayer(private val app: AppModel, looper: Looper) : SimpleBasePlayer(looper) {
    private val scope = MainScope()

    init {
        scope.launch { app.player.state.collect { invalidateState() } }
    }

    private fun item(id: String, track: Track): MediaItemData {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.name)
            .setArtist(track.artistLine)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.imageUrl?.takeIf { it.startsWith("http") }?.let { Uri.parse(spotifySized(it, 640)) })
            .build()
        return MediaItemData.Builder(id)
            .setMediaItem(MediaItem.Builder().setMediaId(track.id).setMediaMetadata(metadata).build())
            .setDurationUs(track.durationMs * 1000)
            .build()
    }

    override fun getState(): State {
        val s = app.player.state.value
        val commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TIMELINE,
        ).build()
        val builder = State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(s.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        val track = s.track ?: return builder.setPlaybackState(Player.STATE_IDLE).build()
        val items = buildList {
            if (s.canGoBack) add(item("before:${track.id}", track))
            add(item("now:${track.id}", track))
            (s.queue.firstOrNull() ?: s.upcoming.firstOrNull())?.let { add(item("after:${it.id}", it)) }
        }
        return builder
            .setPlaybackState(if (s.buffering) Player.STATE_BUFFERING else Player.STATE_READY)
            .setPlaylist(items)
            .setCurrentMediaItemIndex(if (s.canGoBack) 1 else 0)
            .setContentPositionMs { app.player.position() }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) app.player.play() else app.player.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val current = if (app.player.state.value.canGoBack) 1 else 0
        when {
            mediaItemIndex > current -> app.player.next()
            mediaItemIndex < current -> app.player.previous()
            else -> app.player.seek(positionMs.coerceAtLeast(0))
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        app.player.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        scope.cancel()
        return Futures.immediateVoidFuture()
    }
}
