package com.younis.radio

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.util.Base64
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    companion object {
        const val BROADCAST_CMD = "com.younis.radio.HOST_CMD"
        const val PRAYER_CHANNEL_ID = "younis_prayer_persistent_v8"
        const val PRAYER_NOTIF_ID = 5102
        private const val REQ_PERMS = 5110
    }

    private lateinit var webView: WebView
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var serviceStarted = false
    private var customVideoView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runJsCommand("duckForSystem", null)
            }
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                runJsCommand("pauseForSystem", "📞 توقف مؤقتاً لمكالمة أو فيديو خارجي")
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                runJsCommand("unduckFromSystem", null)
                runJsCommand("resumeFromSystem", null)
            }
        }
    }

    private val cmdReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val cmd = intent?.getStringExtra(RadioForegroundService.EXTRA_CMD) ?: return
            runJsCommand(cmd, null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createPrayerNotificationChannel()
        requestRuntimePermissions()

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#061314"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = true
            settings.databaseEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.setGeolocationEnabled(true)

            addJavascriptInterface(AndroidJsBridge(), "AndroidBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest
                ): Boolean {
                    val url = request.url.toString()
                    if (url.startsWith("https://appassets.androidplatform.net/")) return false
                    if (url.contains("youtube.com/embed/")) return false
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            return true
                        } catch (_: Exception) {}
                    }
                    return false
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, true, false)
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (customVideoView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customVideoView = view
                    customViewCallback = callback
                    val decor = window.decorView as FrameLayout
                    decor.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }

                override fun onHideCustomView() {
                    val decor = window.decorView as FrameLayout
                    customVideoView?.let { decor.removeView(it) }
                    customVideoView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                }
            }
        }

        setContentView(webView)

        val filter = IntentFilter(BROADCAST_CMD)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(cmdReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(cmdReceiver, filter)
        }

        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    private fun createPrayerNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                PRAYER_CHANNEL_ID,
                "مواقيت الصلاة الدائمة (العداد التنازلي)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                description = "إشعار دائم يعرض الصلاة القادمة والعداد التنازلي والتاريخ الهجري والميلادي"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    private fun postPersistentPrayerNotification(
        city: String,
        hijri: String,
        greg: String,
        prayerName: String,
        prayerTime: String,
        nextEpochMs: Long
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 10, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshLocIntent = Intent(this, RadioForegroundService::class.java).apply {
            action = RadioForegroundService.ACTION_CMD
            putExtra(RadioForegroundService.EXTRA_CMD, "refreshLocation")
        }
        val refreshLocPi = PendingIntent.getService(
            this, 11, refreshLocIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val datePart = listOf(hijri, greg).filter { it.isNotBlank() }.joinToString(" • ")
        val titleLine = if (datePart.isNotBlank()) "$city | $datePart" else city
        val contentLine = "$prayerName، $prayerTime"

        val builder = NotificationCompat.Builder(this, PRAYER_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setSubText("يونس راديو")
            .setContentTitle(titleLine)
            .setContentText(contentLine)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "افتح يونس راديو", openPi)
            .addAction(0, "تحديث الموقع", refreshLocPi)

        if (nextEpochMs > System.currentTimeMillis()) {
            builder.setWhen(nextEpochMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(PRAYER_NOTIF_ID, builder.build())
    }

    private fun requestRuntimePermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), REQ_PERMS)
        }
    }

    private fun requestAudioFocusNow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun runJsCommand(cmd: String, value: String?) {
        runOnUiThread {
            val arg = if (value == null) "null" else JSONObject.quote(value)
            webView.evaluateJavascript(
                "if (window.younisHostCommand) window.younisHostCommand(${JSONObject.quote(cmd)}, $arg);",
                null
            )
        }
    }

    inner class AndroidJsBridge {
        @JavascriptInterface
        fun onStateUpdate(jsonStr: String) {
            try {
                val obj = JSONObject(jsonStr)
                val name = obj.optString("name", "يونس راديو")
                val status = obj.optString("status", "بث مباشر")
                val playing = obj.optBoolean("isPlaying", false)
                val prayerShort = obj.optString("nextPrayerShort", "")

                if (playing) {
                    requestAudioFocusNow()
                }
                if (playing || serviceStarted) {
                    serviceStarted = true
                    val svc = Intent(this@MainActivity, RadioForegroundService::class.java).apply {
                        action = RadioForegroundService.ACTION_UPDATE
                        putExtra(RadioForegroundService.EXTRA_STATION, name)
                        putExtra(RadioForegroundService.EXTRA_STATUS, status)
                        putExtra(RadioForegroundService.EXTRA_PLAYING, playing)
                    }
                    ContextCompat.startForegroundService(this@MainActivity, svc)
                }

                if (FloatingIslandService.isRunning) {
                    val bSvc = Intent(this@MainActivity, FloatingIslandService::class.java).apply {
                        action = FloatingIslandService.ACTION_STATE
                        putExtra(FloatingIslandService.EXTRA_STATION, name)
                        putExtra(FloatingIslandService.EXTRA_PRAYER, prayerShort)
                        putExtra(FloatingIslandService.EXTRA_PLAYING, playing)
                    }
                    startService(bSvc)
                }
            } catch (_: Exception) { }
        }

        @JavascriptInterface
        fun updatePrayerNotification(jsonStr: String) {
            try {
                val obj = JSONObject(jsonStr)
                postPersistentPrayerNotification(
                    city = obj.optString("city", "أبها"),
                    hijri = obj.optString("hijri", ""),
                    greg = obj.optString("greg", ""),
                    prayerName = obj.optString("prayerName", "الصلاة"),
                    prayerTime = obj.optString("prayerTime", ""),
                    nextEpochMs = obj.optLong("nextEpochMs", 0L)
                )
            } catch (_: Exception) { }
        }

        @JavascriptInterface
        fun shareText(text: String) {
            runOnUiThread {
                try {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    startActivity(Intent.createChooser(sendIntent, "مشاركة عبر"))
                } catch (_: Exception) { }
            }
        }

        @JavascriptInterface
        fun shareImageBase64(base64Png: String, caption: String) {
            runOnUiThread {
                try {
                    val bytes = Base64.decode(base64Png, Base64.DEFAULT)
                    val dir = File(cacheDir, "shared_cards")
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, "younis_share_card.png")
                    FileOutputStream(file).use { it.write(bytes) }
                    val uri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        file
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, "مشاركة البطاقة عبر"))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "تعذر مشاركة البطاقة حالياً", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun toggleFloatingBubble() {
            runOnUiThread {
                if (FloatingIslandService.isRunning) {
                    stopService(Intent(this@MainActivity, FloatingIslandService::class.java))
                    Toast.makeText(this@MainActivity, "تم إخفاء الفقاعة العائمة", Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "اسمح لـ يونس راديو بالظهور فوق التطبيقات الأخرى ثم اضغط الزر مرة أخرى",
                        Toast.LENGTH_LONG
                    ).show()
                    val i = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(i)
                    return@runOnUiThread
                }
                startService(Intent(this@MainActivity, FloatingIslandService::class.java))
                Toast.makeText(this@MainActivity, "تم تفعيل الجزيرة العائمة فوق كل التطبيقات 🫧", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        webView.evaluateJavascript("window.v8HandleAndroidBack ? window.v8HandleAndroidBack() : false;") { result ->
            if (result != "true") {
                moveTaskToBack(true)
            }
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(cmdReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }
}
