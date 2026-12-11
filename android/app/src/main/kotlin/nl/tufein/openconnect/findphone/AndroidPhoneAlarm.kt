package nl.tufein.openconnect.findphone

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.findphone.FindPhone
import nl.tufein.openconnect.core.findphone.FindPhoneStop
import nl.tufein.openconnect.core.findphone.FindPhoneTimer
import nl.tufein.openconnect.core.findphone.PhoneAlarm
import nl.tufein.openconnect.data.SettingsStore

/** The sound itself, apart so that tests can count it: Robolectric has no speaker. */
interface AlarmSound {
    fun start()

    fun stop()
}

/**
 * v1.33.0 (B5): the phone rings for the watch. The alarm sound on the alarm stream, which plays on silent and on
 * vibrate, at full alarm volume for as long as it rings (the volume is put back afterwards), and a notification with
 * *Stop* that also stops it when tapped. Without notification permission the sound still plays; the watch's cancel or
 * the two-minute limit stops it then.
 */
class AndroidPhoneAlarm(
    private val context: Context,
    private val sound: AlarmSound = RingtoneAlarmSound(context),
) : PhoneAlarm {
    override fun start() {
        sound.start()
        notifyStop()
    }

    override fun stop() {
        sound.stop()
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun notifyStop() {
        val localized = AppLocale.wrap(context, SettingsStore(context).appLanguage)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, localized.getString(R.string.find_phone_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null) // the sound is our own, on the alarm stream; the channel's would be a second one
                },
            )
        }
        val stop = PendingIntent.getBroadcast(
            context, 0, Intent(context, FindPhoneStopReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(localized.getString(R.string.find_phone_title))
            .setContentText(localized.getString(R.string.find_phone_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(stop)
            .addAction(0, localized.getString(R.string.find_phone_stop), stop)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // no permission to show notifications: the sound plays anyway and stops by itself
        }
    }

    companion object {
        const val CHANNEL = "find_phone"
        const val NOTIFICATION_ID = 0x5039
        const val ACTION_STOP = "nl.tufein.openconnect.FIND_PHONE_STOP"
    }
}

/** The alarm sound (or the ringtone on a phone without one), looping, on the alarm stream at full volume. */
class RingtoneAlarmSound(private val context: Context) : AlarmSound {
    private var player: MediaPlayer? = null
    private var volumeBefore: Int? = null

    @Synchronized
    override fun start() {
        if (player != null) return
        val audio = context.getSystemService(AudioManager::class.java)
        volumeBefore = runCatching { audio.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrNull()
        // Do Not Disturb may forbid changing the volume: then it rings at the volume the alarm already has
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }.onFailure { }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: return
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            setDataSource(context, uri)
            isLooping = true
            prepare()
            start()
        }
    }

    @Synchronized
    override fun stop() {
        player?.let { runCatching { it.stop() }.onFailure { }; it.release() }
        player = null
        val audio = context.getSystemService(AudioManager::class.java)
        volumeBefore?.let { level -> runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0) }.onFailure { } }
        volumeBefore = null
    }
}

/** *Stop* on the notification, or a tap on it. */
class FindPhoneStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidPhoneAlarm.ACTION_STOP) return
        (context.applicationContext as? OpenConnectApp)?.container?.findPhone?.stop(FindPhoneStop.YOU)
    }
}

/** The time limit on the main thread. */
class MainThreadTimer : FindPhoneTimer {
    private val handler = Handler(Looper.getMainLooper())

    override fun after(ms: Long, action: () -> Unit): FindPhoneTimer.Cancel {
        val runnable = Runnable { action() }
        handler.postDelayed(runnable, ms)
        return FindPhoneTimer.Cancel { handler.removeCallbacks(runnable) }
    }
}

/** For tests and a container without a watch: never rings. */
fun quietFindPhone(): FindPhone = FindPhone(
    alarm = object : PhoneAlarm {
        override fun start() = Unit

        override fun stop() = Unit
    },
    enabled = { false },
    timer = { _, _ -> FindPhoneTimer.Cancel { } },
)
