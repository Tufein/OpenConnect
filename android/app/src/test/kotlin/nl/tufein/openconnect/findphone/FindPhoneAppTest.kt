package nl.tufein.openconnect.findphone

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.AppContainer
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.findphone.FindPhone
import nl.tufein.openconnect.core.findphone.FindPhoneStop
import nl.tufein.openconnect.core.findphone.FindPhoneTimer
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.InMemoryGarminBleOptions
import nl.tufein.openconnect.watch.WatchController
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * v1.33.0 (B5) on Android: the switch is on by default and remembered, ringing shows a notification with Stop on its
 * own channel, and Stop (or a tap on the notification) stops the sound and takes the notification away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class FindPhoneAppTest {
    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    private class CountingSound : AlarmSound {
        var playing = false
        var starts = 0
        override fun start() { playing = true; starts++ }
        override fun stop() { playing = false }
    }

    private val sound = CountingSound()
    private val timer = FindPhoneTimer { _, _ -> FindPhoneTimer.Cancel { } }

    @After
    fun clear() {
        app.containerOverride = null
    }

    private fun notifications(): List<Notification> =
        shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test
    fun theSwitchIsOnByDefaultAndRemembered() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("ble_find_phone").commit()
        val settings = SettingsStore(app)
        assertTrue(settings.garminBle.findPhone, "on by default: the watch's own menu asks for it")
        settings.garminBle.findPhone = false
        assertFalse(SettingsStore(app).garminBle.findPhone)
        settings.garminBle.findPhone = true
    }

    @Test
    fun theWatchCardSwitchChangesTheSetting() {
        val options = InMemoryGarminBleOptions()
        val watch = WatchController(
            repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
            scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Brussels") },
            garminOptions = options,
        )
        assertTrue(watch.state.value.garmin.findPhone)
        watch.setGarminFindPhone(false)
        assertFalse(options.findPhone)
        assertFalse(watch.state.value.garmin.findPhone)
    }

    @Test
    fun ringingShowsStopAndStopEndsIt() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val find = FindPhone(AndroidPhoneAlarm(app, sound), enabled = { true }, timer = timer)
        app.containerOverride = AppContainer(
            repository = SqliteRepository(app), settings = SettingsStore(app), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
            findPhone = find,
        )

        assertTrue(find.watchAsks())
        assertTrue(sound.playing)
        val shown = notifications().single()
        assertEquals(AndroidPhoneAlarm.CHANNEL, shown.channelId)
        assertEquals(Notification.CATEGORY_ALARM, shown.category)
        assertTrue(shown.flags and Notification.FLAG_ONGOING_EVENT != 0, "it cannot be swiped away while it rings")
        val stop = shown.actions.single()
        assertEquals("Stop", stop.title.toString())
        val channel = app.getSystemService(NotificationManager::class.java).getNotificationChannel(AndroidPhoneAlarm.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(null, channel.sound, "one sound: ours on the alarm stream, not the channel's as well")

        val intent = assertNotNull(shadowOf(stop.actionIntent).savedIntent)
        FindPhoneStopReceiver().onReceive(app, intent)
        assertFalse(find.ringing)
        assertFalse(sound.playing)
        assertEquals(FindPhoneStop.YOU, find.lastStop)
        assertTrue(notifications().isEmpty(), "the notification goes with the sound")
    }

    @Test
    fun aTapOnTheNotificationStopsItToo() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val find = FindPhone(AndroidPhoneAlarm(app, sound), enabled = { true }, timer = timer)
        app.containerOverride = AppContainer(
            repository = SqliteRepository(app), settings = SettingsStore(app), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
            findPhone = find,
        )
        find.watchAsks()
        val tap = assertNotNull(shadowOf(notifications().single().contentIntent).savedIntent)
        FindPhoneStopReceiver().onReceive(app, tap)
        assertFalse(sound.playing)
    }

    @Test
    fun withoutNotificationPermissionItStillRingsAndTheWatchStopsIt() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val find = FindPhone(AndroidPhoneAlarm(app, sound), enabled = { true }, timer = timer)
        assertTrue(find.watchAsks())
        assertTrue(sound.playing)
        find.stop(FindPhoneStop.WATCH)
        assertFalse(sound.playing)
    }

    @Test
    fun theDefaultContainerNeverRings() {
        val quiet = quietFindPhone()
        assertFalse(quiet.watchAsks(), "a container without a watch link never rings")
        assertFalse(quiet.ringing)
        assertTrue(notifications().isEmpty())
    }
}
