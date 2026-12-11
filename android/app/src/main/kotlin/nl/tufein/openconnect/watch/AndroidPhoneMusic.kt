package nl.tufein.openconnect.watch

import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import nl.tufein.openconnect.core.watch.ble.MusicCommand
import nl.tufein.openconnect.core.watch.ble.NowPlaying
import nl.tufein.openconnect.core.watch.ble.PhoneMusic
import nl.tufein.openconnect.notify.PhoneNotificationListener

/**
 * v1.45.0 (B6): the phone's music for the watch's music controls.
 *
 * - **Buttons** need no permission: play, pause, next and previous go to the player that last played as media keys
 *   (the same as a headset button), the volume buttons move the media volume. With notification access the app talks to
 *   that player's media session directly instead, which also knows whether it plays.
 * - **What plays** (title, artist, album, length, playing or paused, where it is) needs notification access, the same
 *   one *Notifications on the watch* uses: Android only shows other apps' media sessions to a notification listener.
 *   Without it the watch still gets the volume.
 *
 * Every callback runs on the main thread; nothing is stored.
 */
class AndroidPhoneMusic(private val context: Context) : PhoneMusic {
    private val main = Handler(Looper.getMainLooper())
    private val audio: AudioManager? get() = context.getSystemService(AudioManager::class.java)

    /** App labels by package name, so the name is looked up once per player (main thread only). */
    private val labels = HashMap<String, String?>()

    /** Each open [watch] gets a nudge after a volume button, so the watch sees the new volume at once. */
    private val refreshers = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    override fun perform(command: MusicCommand): Boolean {
        val audio = audio ?: return false
        when (command) {
            MusicCommand.VOLUME_UP, MusicCommand.VOLUME_DOWN -> {
                val direction = if (command == MusicCommand.VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
                main.post { refreshers.forEach { it() } }
                return true
            }
            else -> Unit
        }
        val controller = controller()
        if (controller != null) {
            val controls = controller.transportControls
            val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
            when (command) {
                MusicCommand.TOGGLE_PLAY_PAUSE -> if (playing) controls.pause() else controls.play()
                MusicCommand.PLAY -> controls.play()
                MusicCommand.PAUSE -> controls.pause()
                MusicCommand.NEXT -> controls.skipToNext()
                MusicCommand.PREVIOUS -> controls.skipToPrevious()
                MusicCommand.SKIP_FORWARD -> controls.fastForward()
                MusicCommand.SKIP_BACKWARD -> controls.rewind()
                MusicCommand.VOLUME_UP, MusicCommand.VOLUME_DOWN -> Unit
            }
            return true
        }
        val key = mediaKey(command) ?: return false
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return true
    }

    override fun watch(onChange: (NowPlaying) -> Unit): AutoCloseable {
        var current: MediaController? = null
        var last: NowPlaying? = null
        fun emit() {
            val now = read(current)
            if (now != last) {
                last = now
                onChange(now)
            }
        }
        val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = emit()
            override fun onMetadataChanged(metadata: MediaMetadata?) = emit()
            override fun onSessionDestroyed() {
                current = null
                emit()
            }
        }
        fun follow(controllers: List<MediaController>?) {
            val next = pick(controllers)
            if (next?.sessionToken != current?.sessionToken) {
                current?.unregisterCallback(callback)
                current = next
                next?.registerCallback(callback, main)
            }
            emit()
        }
        val sessions = context.getSystemService(MediaSessionManager::class.java)
        val listener = MediaSessionManager.OnActiveSessionsChangedListener { follow(it) }
        val canSeeSessions = hasAccess() && sessions != null && runCatching {
            sessions.addOnActiveSessionsChangedListener(listener, listenerComponent(), main)
            true
        }.getOrDefault(false)
        val volumeObserver = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = emit()
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        val refresh = { emit() }
        refreshers += refresh
        main.post { if (canSeeSessions) follow(activeSessions()) else emit() }
        return AutoCloseable {
            main.post {
                refreshers -= refresh
                context.contentResolver.unregisterContentObserver(volumeObserver)
                if (canSeeSessions) runCatching { sessions.removeOnActiveSessionsChangedListener(listener) }.onFailure { }
                current?.unregisterCallback(callback)
                current = null
            }
        }
    }

    /** What [controller] plays, and the media volume; [NowPlaying.NOTHING] with the volume when nothing does. */
    private fun read(controller: MediaController?): NowPlaying {
        val volume = volumePercent()
        val metadata = controller?.metadata
        val state = controller?.playbackState
        if (controller == null || (metadata == null && state == null)) return NowPlaying(volumePercent = volume)
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val position = state?.let { positionMs(it, playing) }?.div(1000.0) ?: 0.0
        val durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
        return NowPlaying(
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
            durationSec = durationMs?.let { (it / 1000).toInt() },
            playing = playing,
            positionSec = position,
            volumePercent = volume,
            player = playerName(controller.packageName),
        )
    }

    /**
     * v1.52.0: the label of the app behind [packageName] ("Spotify"), or null when Android does not let this app see it.
     * The launcher query in the manifest is what makes media apps visible.
     */
    internal fun playerName(packageName: String?): String? {
        if (packageName.isNullOrEmpty()) return null
        return labels.getOrPut(packageName) {
            runCatching {
                val packages = context.packageManager
                packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString().trim().takeIf { it.isNotEmpty() }
            }.getOrNull()
        }
    }

    /** Where the track is now: the reported position, moved on by the time since it was reported while it plays. */
    private fun positionMs(state: PlaybackState, playing: Boolean): Long {
        if (state.position < 0) return 0
        if (!playing || state.lastPositionUpdateTime <= 0) return state.position
        val since = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
        return state.position + (since * state.playbackSpeed).toLong()
    }

    private fun volumePercent(): Int? {
        val audio = audio ?: return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).takeIf { it > 0 } ?: return null
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    /** The session that plays, or else the one Android lists first (the one that played last). */
    private fun pick(controllers: List<MediaController>?): MediaController? =
        controllers?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: controllers?.firstOrNull()

    private fun controller(): MediaController? = if (hasAccess()) pick(activeSessions()) else null

    private fun activeSessions(): List<MediaController>? = runCatching {
        context.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(listenerComponent())
    }.getOrNull()

    private fun listenerComponent() = ComponentName(context, PhoneNotificationListener::class.java)

    private fun hasAccess(): Boolean = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    companion object {
        /** The media key for a command without a media session; null for the volume, which goes through the volume. */
        fun mediaKey(command: MusicCommand): Int? = when (command) {
            MusicCommand.TOGGLE_PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MusicCommand.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MusicCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MusicCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MusicCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MusicCommand.SKIP_FORWARD -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            MusicCommand.SKIP_BACKWARD -> KeyEvent.KEYCODE_MEDIA_REWIND
            MusicCommand.VOLUME_UP, MusicCommand.VOLUME_DOWN -> null
        }
    }
}
