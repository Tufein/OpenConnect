package nl.tufein.openconnect.watch

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.media.AudioManager
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.ble.MusicCommand
import nl.tufein.openconnect.core.watch.ble.NowPlaying
import nl.tufein.openconnect.data.SettingsStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.45.0 (B6) on Android: the switch is off by default and remembered, the watch's buttons become media keys and the
 * media volume, and without notification access the watch only gets the volume. No Compose rule here:
 * [nl.tufein.openconnect.WatchCalendarSwitchScreenTest] has the switch on the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class MusicToWatchTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
    private val audio = app.getSystemService(AudioManager::class.java)

    @Test
    fun theSwitchIsOffByDefaultAndRemembered() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("ble_music").commit()
        val settings = SettingsStore(app)
        assertFalse(settings.garminBle.music, "off until the person switches it on")
        settings.garminBle.music = true
        assertTrue(SettingsStore(app).garminBle.music)
        settings.garminBle.music = false

        val options = InMemoryGarminBleOptions()
        val watch = WatchController(
            repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
            scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Brussels") },
            garminOptions = options,
        )
        assertFalse(watch.state.value.garmin.music)
        watch.setGarminMusic(true)
        assertTrue(options.music)
        assertTrue(watch.state.value.garmin.music)
    }

    @Test
    fun withoutNotificationAccessTheButtonsAreMediaKeys() {
        val music = AndroidPhoneMusic(app)
        shadowOf(audio).clearDispatchedMediaKeyEvents()
        assertTrue(music.perform(MusicCommand.NEXT))
        assertTrue(music.perform(MusicCommand.TOGGLE_PLAY_PAUSE))
        val keys = shadowOf(audio).dispatchedMediaKeyEvents
        assertEquals(
            listOf(
                KeyEvent.KEYCODE_MEDIA_NEXT to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT to KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to KeyEvent.ACTION_UP,
            ),
            keys.map { it.keyCode to it.action },
            "a press and a release, as a headset button",
        )
        // every command but the volume has a key
        for (command in MusicCommand.entries) {
            val volume = command == MusicCommand.VOLUME_UP || command == MusicCommand.VOLUME_DOWN
            assertEquals(volume, AndroidPhoneMusic.mediaKey(command) == null, command.name)
        }
    }

    @Test
    fun theWatchGetsTheNameOfTheAppThatPlays() {
        val info = ApplicationInfo().apply {
            packageName = "com.example.pocketplayer"
            nonLocalizedLabel = "Pocket Player"
        }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = info.packageName; applicationInfo = info })
        val music = AndroidPhoneMusic(app)
        assertEquals("Pocket Player", music.playerName("com.example.pocketplayer"), "the label of the app, as the launcher shows it")
        assertNull(music.playerName("com.example.not.installed"), "an app Android does not show us has no name; the watch gets none")
        assertNull(music.playerName(null))
        assertNull(music.playerName(""))
    }

    @Test
    fun theVolumeButtonsMoveTheMediaVolumeAndTheWatchHearsIt() {
        shadowOf(audio).setStreamMaxVolume(10)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 4, 0)
        val music = AndroidPhoneMusic(app)
        val heard = mutableListOf<NowPlaying>()
        val watching = music.watch { heard += it }
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(NowPlaying(volumePercent = 40)), heard, "no notification access: nothing about a track, only the volume")

        assertTrue(music.perform(MusicCommand.VOLUME_UP))
        ShadowLooper.idleMainLooper()
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(50, heard.last().volumePercent, "the watch sees the new volume at once")
        assertNull(heard.last().title)

        watching.close()
        ShadowLooper.idleMainLooper()
        val before = heard.size
        music.perform(MusicCommand.VOLUME_DOWN)
        ShadowLooper.idleMainLooper()
        assertEquals(before, heard.size, "after closing, nothing more is reported")
    }
}
