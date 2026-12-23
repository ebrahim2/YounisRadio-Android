package com.younis.radio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Base64
import android.view.WindowManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {
    companion object {
        @Volatile var activeWebView: WebView? = null
        fun evalJs(script: String) {
            activeWebView?.post { activeWebView?.evaluateJavascript(script, null) }
        }
        fun dispatchCarBluetoothEvent(connected: Boolean, name: String) {
            val safe = JSONObject.quote(name)
            evalJs("window.v112OnCarBluetoothEvent && window.v112OnCarBluetoothEvent($connected, $safe);")
        }
    }

    private lateinit var webView: WebView
    private var sensorManager: SensorManager? = null
    private var locationManager: LocationManager? = null
    private var gpsListener: LocationListener? = null
    private val rotMatrix = FloatArray(9)
    private val orientVals = FloatArray(3)

    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val hits = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = hits?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                evalJs("window.v143OnVoiceTranscript && window.v143OnVoiceTranscript(${JSONObject.quote(spoken)});")
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this)
        setContentView(webView)
        activeWebView = webView

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            allowFileAccess = true
            setGeolocationEnabled(true)
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url.toString()
                if (u.startsWith("https://appassets.androidplatform.net/")) return false
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                    return true
                } catch (_: Exception) {}
                return false
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                callback.invoke(origin, true, false)
            }
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    try { request.grant(request.resources) } catch (_: Exception) {}
                }
            }
        }

        RadioAudioService.onStateCallback = { playing, buf, posMs, durMs ->
            evalJs("window.v10OnNativeAudioState && window.v10OnNativeAudioState($playing, $buf, $posMs, $durMs);")
        }
        RadioAudioService.onErrorCallback = { failedUrl ->
            evalJs("window.v10OnNativeAudioError && window.v10OnNativeAudioError(${JSONObject.quote(failedUrl)});")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript("(function(){ return (typeof window.v142HandleAndroidBack==='function') ? window.v142HandleAndroidBack() : false; })()") { res ->
                    if (res != "true") {
                        if (webView.canGoBack()) webView.goBack() else moveTaskToBack(true)
                    }
                }
            }
        })

        requestInitialPermissions()
        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    private fun requestInitialPermissions() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 31) perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 901)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientVals)
            val deg = ((Math.toDegrees(orientVals[0].toDouble()) + 360.0) % 360.0)
            evalJs("window.v10OnNativeCompassHeading && window.v10OnNativeCompassHeading(${String.format(Locale.US, "%.1f", deg)});")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        sensorManager?.unregisterListener(this)
        gpsListener?.let { try { locationManager?.removeUpdates(it) } catch (_: Exception) {} }
        if (activeWebView === webView) activeWebView = null
        super.onDestroy()
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun exoPlay(url: String, title: String, sub: String, isLive: Boolean, resumeMs: Long) {
            exoPlayWithVol(url, title, sub, isLive, resumeMs, 0.9f)
        }

        @JavascriptInterface
        fun exoPlayWithVol(url: String, title: String, sub: String, isLive: Boolean, resumeMs: Long, volume: Float) {
            val i = Intent(this@MainActivity, RadioAudioService::class.java).apply {
                action = RadioAudioService.ACT_PLAY
                putExtra("url", url)
                putExtra("title", title)
                putExtra("sub", sub)
                putExtra("isLive", isLive)
                putExtra("resumeMs", resumeMs)
                putExtra("volume", volume)
            }
            ContextCompat.startForegroundService(this@MainActivity, i)
            DynamicIslandService.activeInstance?.updateState(title, sub, true)
        }

        @JavascriptInterface
        fun exoPause() {
            startService(Intent(this@MainActivity, RadioAudioService::class.java).setAction(RadioAudioService.ACT_PAUSE))
        }

        @JavascriptInterface
        fun exoResume() {
            startService(Intent(this@MainActivity, RadioAudioService::class.java).setAction(RadioAudioService.ACT_RESUME))
        }

        @JavascriptInterface
        fun exoSetVolume(vol: Float) {
            val i = Intent(this@MainActivity, RadioAudioService::class.java).apply {
                action = RadioAudioService.ACT_VOLUME
                putExtra("volume", vol)
            }
            startService(i)
        }

        @JavascriptInterface
        fun onStateUpdate(jsonStr: String) {
            try {
                val obj = JSONObject(jsonStr)
                val name = obj.optString("name", "يونس راديو")
                val status = obj.optString("status", "")
                val playing = obj.optBoolean("isPlaying", RadioAudioService.isPlayingNow)
                DynamicIslandService.activeInstance?.updateState(name, status, playing)
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun updatePrayerNotification(jsonStr: String) {
            PrayerNotificationHelper.updatePrayerNotification(this@MainActivity, jsonStr)
        }

        @JavascriptInterface
        fun postFridayNotification(title: String, body: String) {
            PrayerNotificationHelper.postFridayNotification(this@MainActivity, title, body)
        }

        @JavascriptInterface
        fun notifyIslandEvent(kind: String, title: String, message: String, extra: String) {
            DynamicIslandService.activeInstance?.showTempNotification(title, message)
        }

        @JavascriptInterface
        fun updateIslandTheme(bgHex: String, cardHex: String, accHex: String, goldHex: String, textHex: String, isLight: Boolean) {
            try {
                val bg = Color.parseColor(cardHex.ifBlank { bgHex })
                val acc = Color.parseColor(accHex)
                val txt = Color.parseColor(textHex)
                DynamicIslandService.bgColor = bg
                DynamicIslandService.accentColor = acc
                DynamicIslandService.textColor = txt
                DynamicIslandService.isLightTheme = isLight
                getSharedPreferences("younis_island_theme", Context.MODE_PRIVATE).edit()
                    .putInt("bgColor", bg)
                    .putInt("accentColor", acc)
                    .putInt("textColor", txt)
                    .putBoolean("isLight", isLight)
                    .apply()
                DynamicIslandService.activeInstance?.let { svc ->
                    runOnUiThread { svc.applyStyle() }
                }
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun toggleFloatingBubble() {
            if (DynamicIslandService.isRunning) {
                stopService(Intent(this@MainActivity, DynamicIslandService::class.java))
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity)) {
                    openOverlaySettings()
                    return
                }
                startService(Intent(this@MainActivity, DynamicIslandService::class.java))
            }
        }

        @JavascriptInterface
        fun isIslandRunning(): Boolean = DynamicIslandService.isRunning

        @JavascriptInterface
        fun cycleIslandDock() {
            DynamicIslandService.activeInstance?.cycleDock()
        }

        @JavascriptInterface
        fun setIslandOpacity(pct: Int) {
            DynamicIslandService.islandAlpha = (pct.coerceIn(35, 100) / 100f)
            DynamicIslandService.activeInstance?.let { svc -> runOnUiThread { svc.applyStyle() } }
        }

        @JavascriptInterface
        fun setKeepScreenOn(enable: Boolean) {
            runOnUiThread {
                if (enable) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        @JavascriptInterface
        fun startNativeVoiceCommand() {
            runOnUiThread {
                try {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "تكلّم الآن (مثال: شغل القاهرة، سورة الكهف، أقرب مسجد)")
                    }
                    voiceLauncher.launch(intent)
                } catch (_: Exception) {
                    evalJs("typeof showToast==='function' && showToast('خدمة الأوامر الصوتية غير متوفرة على هذا الجهاز');")
                }
            }
        }

        @JavascriptInterface
        fun saveBackupFile(filename: String, jsonContent: String) {
            try {
                val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(cacheDir, safeName.ifBlank { "younis-radio-backup.json" })
                FileOutputStream(outFile).use { it.write(jsonContent.toByteArray(Charsets.UTF_8)) }
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", outFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, safeName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "حفظ أو مشاركة النسخة الاحتياطية"))
            } catch (_: Exception) {
                evalJs("typeof showToast==='function' && showToast('تعذر حفظ ملف النسخة الاحتياطية');")
            }
        }

        @JavascriptInterface
        fun shareText(text: String) {
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(i, "مشاركة عبر يونس راديو"))
        }

        @JavascriptInterface
        fun shareImageBase64(base64Png: String, caption: String) {
            try {
                val bytes = Base64.decode(base64Png, Base64.DEFAULT)
                val f = File(cacheDir, "younis-share-card.png")
                FileOutputStream(f).use { it.write(bytes) }
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", f)
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, caption)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(i, "مشاركة بطاقة يونس راديو"))
            } catch (_: Exception) {
                shareText(caption)
            }
        }

        @JavascriptInterface
        fun startCompass(): Boolean {
            val s = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return false
            sensorManager?.registerListener(this@MainActivity, s, SensorManager.SENSOR_DELAY_UI)
            return true
        }

        @JavascriptInterface
        fun stopCompass() {
            sensorManager?.unregisterListener(this@MainActivity)
        }

        @JavascriptInterface
        fun vibrateQiblaAlign() {
            try {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION") v.vibrate(60)
                }
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun startNativeGpsSpeed(): Boolean {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
            runOnUiThread {
                try {
                    gpsListener?.let { locationManager?.removeUpdates(it) }
                    gpsListener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            val kmh = if (location.hasSpeed()) (location.speed * 3.6f) else 0f
                            val heading = if (location.hasBearing()) location.bearing else -1f
                            val acc = if (location.hasAccuracy()) location.accuracy else 15f
                            val call = String.format(
                                Locale.US,
                                "window.v143OnNativeGpsFull && window.v143OnNativeGpsFull(%.6f, %.6f, %.1f, %.1f, %.1f);",
                                location.latitude, location.longitude, kmh, heading, acc
                            )
                            evalJs(call)
                        }
                    }
                    // Single unified GPS stream (every 1.5s) — zero dual WebView watchPosition lag!
                    locationManager?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 2f, gpsListener!!)
                    // Immediate last-known fix so map centers on exact city instantaneously
                    val last = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                        ?: locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                    if (last != null) gpsListener?.onLocationChanged(last)
                } catch (_: Exception) {}
            }
            return true
        }

        @JavascriptInterface
        fun stopNativeGpsSpeed() {
            runOnUiThread {
                gpsListener?.let { try { locationManager?.removeUpdates(it) } catch (_: Exception) {} }
                gpsListener = null
            }
        }

        @JavascriptInterface
        fun getPairedBluetoothDevices(): String {
            val arr = JSONArray()
            try {
                val bm = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                val adapter = bm.adapter
                if (adapter != null && (Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) {
                    adapter.bondedDevices?.forEach { d ->
                        val nm = d.name
                        if (!nm.isNullOrBlank()) arr.put(nm)
                    }
                }
            } catch (_: Exception) {}
            return arr.toString()
        }

        @JavascriptInterface
        fun setCarBluetoothDevice(name: String) {
            getSharedPreferences("younis_car_prefs", Context.MODE_PRIVATE).edit().putString("car_bt_name", name).apply()
        }

        @JavascriptInterface
        fun setAutoResumeAfterVideo(enabled: Boolean) {
            getSharedPreferences("younis_car_prefs", Context.MODE_PRIVATE).edit().putBoolean("auto_resume_social", enabled).apply()
        }

        @JavascriptInterface
        fun openAppInfoSettings() {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            startActivity(i)
        }

        @JavascriptInterface
        fun openOverlaySettings() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }

        @JavascriptInterface
        fun openNotificationListenerSettings() {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        @JavascriptInterface
        fun checkUpdateNow() {
            Thread {
                try {
                    val conn = (URL("https://api.github.com/repos/ebrahim2/YounisRadio-Android/releases/latest").openConnection() as HttpURLConnection).apply {
                        setRequestProperty("Accept", "application/vnd.github+json")
                        connectTimeout = 8000
                    }
                    if (conn.responseCode == 200) {
                        val txt = conn.inputStream.bufferedReader().readText()
                        val j = JSONObject(txt)
                        val tag = j.optString("tag_name", "").trim()
                        val lat = tag.removePrefix("v").removePrefix("V").toDoubleOrNull() ?: 0.0
                        val cur = BuildConfig.VERSION_NAME.toDoubleOrNull() ?: 14.6
                        if (lat > cur) {
                            val dl = "https://github.com/ebrahim2/YounisRadio-Android/releases/latest/download/Younis-Radio-Android.apk"
                            evalJs("window.v10ShowUpdateBanner && window.v10ShowUpdateBanner(${JSONObject.quote(tag)}, ${JSONObject.quote(dl)}, 'تحديث جديد متاح ($tag)!');")
                        } else {
                            evalJs("typeof showToast==='function' && showToast('✅ أنت تستخدم أحدث إصدار v${BuildConfig.VERSION_NAME}');")
                        }
                    }
                } catch (_: Exception) {
                    evalJs("typeof showToast==='function' && showToast('تعذّر التحقق من التحديثات حالياً');")
                }
            }.start()
        }

        @JavascriptInterface
        fun downloadAndInstallUpdate(url: String, tag: String) {
            ApkUpdateInstaller.downloadAndInstall(this@MainActivity, url, tag) { pct, msg ->
                evalJs("window.v10OnUpdateProgress && window.v10OnUpdateProgress($pct, ${JSONObject.quote(msg)});")
            }
        }
    }
}
