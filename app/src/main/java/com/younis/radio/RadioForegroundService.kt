package com.younis.radio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class RadioForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "younis_radio_playback_v5"
        const val NOTIF_ID = 5101
        const val ACTION_UPDATE = "com.younis.radio.UPDATE"
        const val ACTION_CMD = "com.younis.radio.CMD"
        const val EXTRA_STATION = "station"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PLAYING = "playing"
        const val EXTRA_CMD = "cmd"
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YounisRadio::PlaybackLock")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CMD) {
            val cmd = intent.getStringExtra(EXTRA_CMD) ?: return START_STICKY
            val b = Intent(MainActivity.BROADCAST_CMD).setPackage(packageName)
            b.putExtra(EXTRA_CMD, cmd)
            sendBroadcast(b)
            return START_STICKY
        }

        val station = intent?.getStringExtra(EXTRA_STATION) ?: "يونس راديو"
        val status = intent?.getStringExtra(EXTRA_STATUS) ?: "بث مباشر"
        val playing = intent?.getBooleanExtra(EXTRA_PLAYING, true) ?: true

        if (playing) {
            if (wakeLock?.isHeld != true) wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } else {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }

        startForeground(NOTIF_ID, buildNotification(station, status, playing))
        return START_STICKY
    }

    private fun buildNotification(station: String, status: String, playing: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun cmdPi(req: Int, cmd: String): PendingIntent {
            val i = Intent(this, RadioForegroundService::class.java).apply {
                action = ACTION_CMD
                putExtra(EXTRA_CMD, cmd)
            }
            return PendingIntent.getService(
                this, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(station)
            .setContentText(status)
            .setContentIntent(openPi)
            .setOngoing(playing)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "السابقة", cmdPi(1, "prev"))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "إيقاف" else "تشغيل",
                cmdPi(2, "toggle")
            )
            .addAction(android.R.drawable.ic_media_next, "التالية", cmdPi(3, "next"))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "تشغيل يونس راديو في الخلفية",
                NotificationManager.IMPORTANCE_LOW
            )
            ch.setShowBadge(false)
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
