package com.younis.radio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media.app.NotificationCompat as MediaNotifCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

class RadioForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "younis_radio_playback_v10"
        const val NOTIF_ID = 1001

        const val ACTION_PLAY_URL = "com.younis.radio.ACTION_PLAY_URL"
        const val ACTION_PAUSE = "com.younis.radio.ACTION_PAUSE"
        const val ACTION_RESUME = "com.younis.radio.ACTION_RESUME"
        const val ACTION_TOGGLE = "com.younis.radio.ACTION_TOGGLE"
        const val ACTION_STOP = "com.younis.radio.ACTION_STOP"
        const val ACTION_NEXT = "com.younis.radio.ACTION_NEXT"
        const val ACTION_PREV = "com.younis.radio.ACTION_PREV"
        const val ACTION_SEEK = "com.younis.radio.ACTION_SEEK"
        const val ACTION_VOLUME = "com.younis.radio.ACTION_VOLUME"

        const val ACTION_STATE_CHANGED = "com.younis.radio.STATE_CHANGED"
        const val ACTION_HOST_CMD = "com.younis.radio.HOST_CMD"

        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SUBTITLE = "subtitle"
        const val EXTRA_IS_LIVE = "is_live"
        const val EXTRA_START_MS = "start_ms"
        const val EXTRA_SEEK_MS = "seek_ms"
        const val EXTRA_VOLUME = "volume"
        const val EXTRA_PLAYING = "playing"
        const val EXTRA_BUFFERING = "buffering"
        const val EXTRA_POS_MS = "pos_ms"
        const val EXTRA_DUR_MS = "dur_ms"
        const val EXTRA_CMD = "cmd"
    }

    private var player: ExoPlayer? = null
    private var currentTitle: String = "يونس راديو"
    private var currentSubtitle: String = "بث مباشر"
    private var isLiveStream: Boolean = true
    private val mainHandler = Handler(Looper.getMainLooper())

    private val progressTicker = object : Runnable {
        override fun run() {
            broadcastState()
            if (player?.isPlaying == true) {
                mainHandler.postDelayed(this, 2000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this).build().apply {
            // Native AudioFocus management: auto-pauses on phone calls & resumes cleanly after!
            setAudioAttributes(audioAttrs, true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    updateNotification()
                    broadcastState()
                    mainHandler.removeCallbacks(progressTicker)
                    if (isPlaying) {
                        mainHandler.postDelayed(progressTicker, 2000L)
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    updateNotification()
                    broadcastState()
                }

                override fun onPlayerError(error: PlaybackException) {
                    updateNotification()
                    broadcastState()
                }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_STICKY
        when (action) {
            ACTION_PLAY_URL -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                currentTitle = intent.getStringExtra(EXTRA_TITLE) ?: "يونس راديو"
                currentSubtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: "بث مباشر"
                isLiveStream = intent.getBooleanExtra(EXTRA_IS_LIVE, true)
                val startMs = intent.getLongExtra(EXTRA_START_MS, 0L)

                startForegroundSafe()
                player?.apply {
                    stop()
                    clearMediaItems()
                    setMediaItem(MediaItem.fromUri(url))
                    prepare()
                    if (!isLiveStream && startMs > 0L) {
                        seekTo(startMs)
                    }
                    playWhenReady = true
                }
                updateNotification()
                broadcastState()
            }
            ACTION_PAUSE -> {
                player?.pause()
                updateNotification()
                broadcastState()
            }
            ACTION_RESUME -> {
                startForegroundSafe()
                player?.play()
                updateNotification()
                broadcastState()
            }
            ACTION_TOGGLE -> {
                val p = player
                if (p != null) {
                    if (p.isPlaying) {
                        p.pause()
                    } else if (p.mediaItemCount > 0) {
                        startForegroundSafe()
                        p.play()
                    } else {
                        sendHostCommand("toggle")
                    }
                }
                updateNotification()
                broadcastState()
            }
            ACTION_NEXT -> sendHostCommand("next")
            ACTION_PREV -> sendHostCommand("prev")
            ACTION_SEEK -> {
                val pos = intent.getLongExtra(EXTRA_SEEK_MS, 0L)
                player?.seekTo(pos)
                broadcastState()
            }
            ACTION_VOLUME -> {
                val vol = intent.getFloatExtra(EXTRA_VOLUME, 1f).coerceIn(0f, 1f)
                player?.volume = vol
            }
            ACTION_STOP -> {
                player?.stop()
                broadcastState()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val notif = buildNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notif, fgsType)
    }

    private fun updateNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val isPlaying = player?.isPlaying == true
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevPending = servicePendingIntent(1, ACTION_PREV)
        val togglePending = servicePendingIntent(2, ACTION_TOGGLE)
        val nextPending = servicePendingIntent(3, ACTION_NEXT)
        val stopPending = servicePendingIntent(4, ACTION_STOP)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_radio)
            .setContentTitle(currentTitle)
            .setContentText(if (isPlaying) currentSubtitle else "متوقف مؤقتاً")
            .setContentIntent(openIntent)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_prev, "السابق", prevPending)
            .addAction(
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                togglePending
            )
            .addAction(R.drawable.ic_next, "التالي", nextPending)
            .addAction(R.drawable.ic_close, "إغلاق", stopPending)
            .setStyle(MediaNotifCompat.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun servicePendingIntent(reqCode: Int, action: String): PendingIntent {
        val intent = Intent(this, RadioForegroundService::class.java).setAction(action)
        return PendingIntent.getService(
            this, reqCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastState() {
        val p = player
        val intent = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_TITLE, currentTitle)
            putExtra(EXTRA_SUBTITLE, currentSubtitle)
            putExtra(EXTRA_PLAYING, p?.isPlaying == true)
            putExtra(EXTRA_BUFFERING, p?.playbackState == Player.STATE_BUFFERING)
            putExtra(EXTRA_POS_MS, p?.currentPosition ?: 0L)
            putExtra(EXTRA_DUR_MS, if ((p?.duration ?: C.TIME_UNSET) > 0L) p!!.duration else 0L)
        }
        sendBroadcast(intent)
    }

    private fun sendHostCommand(cmd: String) {
        val intent = Intent(ACTION_HOST_CMD).apply {
            setPackage(packageName)
            putExtra(EXTRA_CMD, cmd)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "تشغيل يونس راديو",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "التحكم في تشغيل الإذاعات والتلاوات في الخلفية"
                setShowBadge(false)
            }
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(progressTicker)
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
