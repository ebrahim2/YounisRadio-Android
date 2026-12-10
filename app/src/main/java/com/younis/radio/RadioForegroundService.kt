@file:OptIn(androidx.media3.common.util.UnstableApi::class)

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

class RadioForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "younis_radio_playback_v10"
        const val NOTIF_ID = 5101
        const val ACTION_UPDATE = "com.younis.radio.UPDATE"
        const val ACTION_CMD = "com.younis.radio.CMD"
        const val ACTION_EXO_PLAY = "com.younis.radio.EXO_PLAY"
        const val ACTION_EXO_PAUSE = "com.younis.radio.EXO_PAUSE"
        const val ACTION_EXO_RESUME = "com.younis.radio.EXO_RESUME"
        const val ACTION_EXO_SEEK = "com.younis.radio.EXO_SEEK"
        const val ACTION_EXO_VOL = "com.younis.radio.EXO_VOL"
        const val ACTION_EXO_STOP = "com.younis.radio.EXO_STOP"
        const val ACTION_STATE_BROADCAST = "com.younis.radio.NATIVE_STATE"
        const val ACTION_ERROR_BROADCAST = "com.younis.radio.NATIVE_ERROR"

        const val EXTRA_STATION = "station"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PLAYING = "playing"
        const val EXTRA_BUFFERING = "buffering"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_URL = "url"
        const val EXTRA_IS_LIVE = "is_live"
        const val EXTRA_START_MS = "start_ms"
        const val EXTRA_SEEK_MS = "seek_ms"
        const val EXTRA_VOL = "vol"
        const val EXTRA_POS_MS = "pos_ms"
        const val EXTRA_DUR_MS = "dur_ms"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var exoPlayer: ExoPlayer? = null
    private var currentStation: String = "يونس راديو"
    private var currentStatus: String = "بث مباشر"
    private var currentUrl: String = ""
    private var isLiveStream: Boolean = true
    private val mainHandler = Handler(Looper.getMainLooper())

    private val progressRunnable = object : Runnable {
        override fun run() {
            broadcastNativeState()
            if (exoPlayer?.isPlaying == true) {
                mainHandler.postDelayed(this, 2000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YounisRadio::PlaybackLock")

        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Critical v10.3 fix: Enable Cross-Protocol Redirects + Standard Browser User-Agent + 15s timeouts
        // so Radiojar, Qurango, mp3quran, HLS, and Archive.org streams NEVER get rejected!
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")

        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setAudioAttributes(attrs, true)
                setHandleAudioBecomingNoisy(true)
                setWakeMode(C.WAKE_MODE_NETWORK)
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        manageWakeLock(isPlaying)
                        updateNotification(isPlaying)
                        broadcastNativeState()
                        mainHandler.removeCallbacks(progressRunnable)
                        if (isPlaying) mainHandler.postDelayed(progressRunnable, 2000L)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        updateNotification(exoPlayer?.isPlaying == true)
                        broadcastNativeState()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        manageWakeLock(false)
                        currentStatus = "جاري التحويل للمشغّل البديل..."
                        updateNotification(false)
                        // Notify MainActivity -> WebView to seamlessly fall back to HTML5/HLS.js!
                        val errIntent = Intent(ACTION_ERROR_BROADCAST).setPackage(packageName).apply {
                            putExtra(EXTRA_URL, currentUrl)
                        }
                        sendBroadcast(errIntent)
                    }
                })
            }
    }

    private fun manageWakeLock(playing: Boolean) {
        try {
            if (playing) {
                if (wakeLock?.isHeld != true) wakeLock?.acquire(6 * 60 * 60 * 1000L)
            } else {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            }
        } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CMD -> {
                val cmd = intent.getStringExtra(EXTRA_CMD) ?: return START_STICKY
                if (cmd == "toggle" && exoPlayer != null && exoPlayer!!.mediaItemCount > 0) {
                    if (exoPlayer!!.isPlaying) exoPlayer!!.pause() else exoPlayer!!.play()
                    return START_STICKY
                }
                val b = Intent(MainActivity.BROADCAST_CMD).setPackage(packageName)
                b.putExtra(EXTRA_CMD, cmd)
                sendBroadcast(b)
                return START_STICKY
            }
            ACTION_EXO_PLAY -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                currentUrl = url
                currentStation = intent.getStringExtra(EXTRA_STATION) ?: "يونس راديو"
                currentStatus = intent.getStringExtra(EXTRA_STATUS) ?: "بث مباشر"
                isLiveStream = intent.getBooleanExtra(EXTRA_IS_LIVE, true)
                val startMs = intent.getLongExtra(EXTRA_START_MS, 0L)
                val vol = intent.getFloatExtra(EXTRA_VOL, 0.9f).coerceIn(0f, 1f)

                startForegroundSafe(true)
                exoPlayer?.apply {
                    stop()
                    clearMediaItems()
                    volume = vol
                    setMediaItem(MediaItem.fromUri(url))
                    prepare()
                    if (!isLiveStream && startMs > 0L) seekTo(startMs)
                    playWhenReady = true
                }
                broadcastNativeState()
                return START_STICKY
            }
            ACTION_EXO_PAUSE -> { exoPlayer?.pause(); broadcastNativeState(); return START_STICKY }
            ACTION_EXO_RESUME -> { startForegroundSafe(true); exoPlayer?.play(); broadcastNativeState(); return START_STICKY }
            ACTION_EXO_SEEK -> { exoPlayer?.seekTo(intent.getLongExtra(EXTRA_SEEK_MS, 0L)); broadcastNativeState(); return START_STICKY }
            ACTION_EXO_VOL -> { exoPlayer?.volume = intent.getFloatExtra(EXTRA_VOL, 0.9f).coerceIn(0f, 1f); return START_STICKY }
            ACTION_EXO_STOP -> {
                exoPlayer?.stop(); manageWakeLock(false); broadcastNativeState()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                currentStation = intent?.getStringExtra(EXTRA_STATION) ?: currentStation
                currentStatus = intent?.getStringExtra(EXTRA_STATUS) ?: currentStatus
                val playing = intent?.getBooleanExtra(EXTRA_PLAYING, exoPlayer?.isPlaying == true) ?: false
                manageWakeLock(playing)
                startForegroundSafe(playing)
                return START_STICKY
            }
        }
    }

    private fun startForegroundSafe(playing: Boolean) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(currentStation, currentStatus, playing), fgsType)
        } catch (_: Exception) {}
    }

    private fun updateNotification(playing: Boolean) {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(currentStation, if (playing) currentStatus else "متوقف مؤقتاً", playing))
        } catch (_: Exception) {}
    }

    private fun broadcastNativeState() {
        val p = exoPlayer
        val playing = p?.isPlaying == true
        val buffering = p?.playbackState == Player.STATE_BUFFERING
        val posMs = p?.currentPosition ?: 0L
        val durMs = if ((p?.duration ?: C.TIME_UNSET) > 0L) p!!.duration else 0L

        val b = Intent(ACTION_STATE_BROADCAST).setPackage(packageName).apply {
            putExtra(EXTRA_STATION, currentStation)
            putExtra(EXTRA_STATUS, currentStatus)
            putExtra(EXTRA_PLAYING, playing)
            putExtra(EXTRA_BUFFERING, buffering)
            putExtra(EXTRA_POS_MS, posMs)
            putExtra(EXTRA_DUR_MS, durMs)
        }
        sendBroadcast(b)

        if (FloatingIslandService.isRunning) {
            val bSvc = Intent(this, FloatingIslandService::class.java).apply {
                action = FloatingIslandService.ACTION_STATE
                putExtra(FloatingIslandService.EXTRA_STATION, currentStation)
                putExtra(FloatingIslandService.EXTRA_PLAYING, playing)
            }
            try { startService(bSvc) } catch (_: Exception) {}
        }
    }

    private fun buildNotification(station: String, status: String, playing: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun cmdPi(req: Int, cmd: String): PendingIntent {
            val i = Intent(this, RadioForegroundService::class.java).apply {
                action = ACTION_CMD; putExtra(EXTRA_CMD, cmd)
            }
            return PendingIntent.getService(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(station)
            .setContentText(status)
            .setContentIntent(openPi)
            .setOngoing(playing)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "السابقة", cmdPi(1, "prev"))
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (playing) "إيقاف" else "تشغيل", cmdPi(2, "toggle"))
            .addAction(android.R.drawable.ic_media_next, "التالية", cmdPi(3, "next"))
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "تشغيل يونس راديو في الخلفية", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                description = "إشعار التحكم في بث يونس راديو أثناء عمله في الخلفية"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(progressRunnable)
        manageWakeLock(false)
        exoPlayer?.release(); exoPlayer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
