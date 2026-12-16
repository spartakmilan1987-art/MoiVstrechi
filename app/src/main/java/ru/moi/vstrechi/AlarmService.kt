package ru.moi.vstrechi

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator

class AlarmService : Service() {
    private var player: MediaPlayer? = null
    private var meetingExtras: Intent? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var vibrator: Vibrator? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopAlarm(); return START_NOT_STICKY }
            ACTION_SNOOZE -> {
                intent?.let { scheduleSnooze(this, it) }
                stopAlarm()
                return START_NOT_STICKY
            }
        }
        releaseAlarmResources()
        meetingExtras = intent
        ensureChannel()
        try {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MoiVstrechi:Alarm").apply { acquire(10 * 60 * 1000L) }
        } catch (_: Exception) { }
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, buildNotification(intent), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification(intent))
        }
        startAlarmSound()
        startAlarmVibration()
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(CHANNEL_ID, "Будильник встреч", NotificationManager.IMPORTANCE_HIGH)
                channel.setSound(null, null)
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(source: Intent?): Notification {
        val screenIntent = Intent(this, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            source?.let { putExtras(it) }
        }
        val screenPending = PendingIntent.getActivity(this, 7001, screenIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopIntent = Intent(this, AlarmService::class.java).setAction(ACTION_STOP)
        val snoozeIntent = Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE).apply { source?.let { putExtras(it) } }
        val stopPending = PendingIntent.getService(this, 7002, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val snoozePending = PendingIntent.getService(this, 7003, snoozeIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val client = source?.getStringExtra("client") ?: "Встреча"
        val details = listOf(source?.getStringExtra("time")?.let { "Время: $it" } ?: "", source?.getStringExtra("cemetery") ?: "", source?.getStringExtra("task") ?: "").filter { it.isNotBlank() }.joinToString(" · ")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Встреча: $client")
            .setContentText(details.ifBlank { "Пора на встречу" })
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(screenPending)
            .setFullScreenIntent(screenPending, true)
            .addAction(android.R.drawable.ic_media_pause, "Отключить", stopPending)
            .addAction(android.R.drawable.ic_lock_idle_alarm, "Отложить на 5 минут", snoozePending)
            .build()
    }

    private fun startAlarmVibration() {
        if (!getSharedPreferences("meetings", MODE_PRIVATE).getBoolean("alarm_vibration", true)) return
        try {
            vibrator = getSystemService(Vibrator::class.java)
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 400, 900, 400, 1200), 0))
        } catch (_: Exception) { }
    }

    private fun startAlarmSound() {
        try {
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            audioManager = getSystemService(AudioManager::class.java)
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            audioManager?.requestAudioFocus(audioFocusRequest!!)
            val saved = getSharedPreferences("meetings", MODE_PRIVATE).getString("alarm_sound", null)
            val uri = saved?.let { Uri.parse(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val selected = uri ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                isLooping = true
                val volume = this@AlarmService.getSharedPreferences("meetings", MODE_PRIVATE).getFloat("alarm_volume", 1f)
                setVolume(volume, volume)
                setWakeMode(this@AlarmService, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@AlarmService, selected)
                prepare()
                start()
            }
        } catch (_: Exception) {
            try {
                val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                if (fallback != null) player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    isLooping = true
                    val volume = this@AlarmService.getSharedPreferences("meetings", MODE_PRIVATE).getFloat("alarm_volume", 1f)
                    setVolume(volume, volume)
                    setWakeMode(this@AlarmService, PowerManager.PARTIAL_WAKE_LOCK)
                    setDataSource(this@AlarmService, fallback)
                    prepare()
                    start()
                }
            } catch (_: Exception) { }
        }
    }

    private fun releaseAlarmResources() {
        try { player?.stop() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
        player = null
        try { vibrator?.cancel() } catch (_: Exception) { }
        vibrator = null
        try { audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) } } catch (_: Exception) { }
        audioFocusRequest = null
        audioManager = null
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) { }
        wakeLock = null
    }

    private fun stopAlarm() {
        releaseAlarmResources()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        releaseAlarmResources()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "meetings_alarm_v2"
        const val NOTIFICATION_ID = 7001
        const val ACTION_STOP = "ru.moi.vstrechi.action.STOP_ALARM"
        const val ACTION_SNOOZE = "ru.moi.vstrechi.action.SNOOZE_ALARM"

        fun scheduleSnooze(context: Context, source: Intent) {
            val id = source.getLongExtra("meetingId", System.currentTimeMillis())
            val receiverIntent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("meetingId", id)
                putExtra("client", source.getStringExtra("client"))
                putExtra("cemetery", source.getStringExtra("cemetery"))
                putExtra("time", source.getStringExtra("time"))
                putExtra("task", source.getStringExtra("task"))
            }
            val pending = PendingIntent.getBroadcast(context, id.toInt(), receiverIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alarm = context.getSystemService(AlarmManager::class.java)
            val at = System.currentTimeMillis() + 5 * 60 * 1000L
            if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }
}
