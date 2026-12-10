package com.younis.radio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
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
import androidx.webkit.WebViewAssetLoader

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == Activity.RESULT_OK && result.data?.data != null) {
            arrayOf(result.data!!.data!!)
        } else {
            null
        }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                RadioForegroundService.ACTION_STATE_CHANGED -> {
                    val playing = intent.getBooleanExtra(RadioForegroundService.EXTRA_PLAYING, false)
                    val buffering = intent.getBooleanExtra(RadioForegroundService.EXTRA_BUFFERING, false)
                    val posMs = intent.getLongExtra(RadioForegroundService.EXTRA_POS_MS, 0L)
                    val durMs = intent.getLongExtra(RadioForegroundService.EXTRA_DUR_MS, 0L)
                    webView.post {
                        webView.evaluateJavascript(
                            "window.YounisNativeSync && window.YounisNativeSync($playing,$buffering,$posMs,$durMs);",
                            null
                        )
                    }
                }
                RadioForegroundService.ACTION_HOST_CMD -> {
                    val cmd = intent.getStringExtra(RadioForegroundService.EXTRA_CMD) ?: return
                    val safeCmd = cmd.replace("'", "")
                    webView.post {
                        webView.evaluateJavascript(
                            "window.YounisHostCommand && window.YounisHostCommand('$safeCmd');",
                            null
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestRuntimePermissionsIfNeeded()

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.setGeolocationEnabled(true)
            settings.allowFileAccess = true

            addJavascriptInterface(YounisBridge(), "YounisAndroid")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, true, false)
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }
                    fileChooserLauncher.launch(Intent.createChooser(intent, "اختر صورة خلفية"))
                    return true
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")

        val filter = IntentFilter().apply {
            addAction(RadioForegroundService.ACTION_STATE_CHANGED)
            addAction(RadioForegroundService.ACTION_HOST_CMD)
        }
        ContextCompat.registerReceiver(this, serviceReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    moveTaskToBack(true)
                }
            }
        })
    }

    private fun requestRuntimePermissionsIfNeeded() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (perms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }
    }

    inner class YounisBridge {

        @JavascriptInterface
        fun playAudio(url: String, title: String, subtitle: String, isLive: Boolean, startMs: Long) {
            val intent = Intent(this@MainActivity, RadioForegroundService::class.java).apply {
                action = RadioForegroundService.ACTION_PLAY_URL
                putExtra(RadioForegroundService.EXTRA_URL, url)
                putExtra(RadioForegroundService.EXTRA_TITLE, title)
                putExtra(RadioForegroundService.EXTRA_SUBTITLE, subtitle)
                putExtra(RadioForegroundService.EXTRA_IS_LIVE, isLive)
                putExtra(RadioForegroundService.EXTRA_START_MS, startMs)
            }
            ContextCompat.startForegroundService(this@MainActivity, intent)
        }

        @JavascriptInterface
        fun pauseAudio() {
            startService(Intent(this@MainActivity, RadioForegroundService::class.java).setAction(RadioForegroundService.ACTION_PAUSE))
        }

        @JavascriptInterface
        fun resumeAudio() {
            ContextCompat.startForegroundService(
                this@MainActivity,
                Intent(this@MainActivity, RadioForegroundService::class.java).setAction(RadioForegroundService.ACTION_RESUME)
            )
        }

        @JavascriptInterface
        fun stopAudio() {
            startService(Intent(this@MainActivity, RadioForegroundService::class.java).setAction(RadioForegroundService.ACTION_STOP))
        }

        @JavascriptInterface
        fun setVolume(vol: Float) {
            val intent = Intent(this@MainActivity, RadioForegroundService::class.java).apply {
                action = RadioForegroundService.ACTION_VOLUME
                putExtra(RadioForegroundService.EXTRA_VOLUME, vol)
            }
            startService(intent)
        }

        @JavascriptInterface
        fun seekTo(ms: Long) {
            val intent = Intent(this@MainActivity, RadioForegroundService::class.java).apply {
                action = RadioForegroundService.ACTION_SEEK
                putExtra(RadioForegroundService.EXTRA_SEEK_MS, ms)
            }
            startService(intent)
        }

        @JavascriptInterface
        fun hasOverlayPermission(): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(this@MainActivity)
            } else true
        }

        @JavascriptInterface
        fun toggleIsland() {
            if (!hasOverlayPermission()) return
            val intent = Intent(this@MainActivity, FloatingIslandService::class.java).apply {
                action = if (FloatingIslandService.isRunning) FloatingIslandService.ACTION_HIDE else FloatingIslandService.ACTION_SHOW
            }
            startService(intent)
        }

        @JavascriptInterface
        fun notifyIsland(kind: String, title: String, body: String, actionUrl: String) {
            if (!hasOverlayPermission()) return
            val intent = Intent(this@MainActivity, FloatingIslandService::class.java).apply {
                action = FloatingIslandService.ACTION_EVENT
                putExtra(FloatingIslandService.EXTRA_EVENT_KIND, kind)
                putExtra(FloatingIslandService.EXTRA_EVENT_TITLE, title)
                putExtra(FloatingIslandService.EXTRA_EVENT_BODY, body)
                putExtra(FloatingIslandService.EXTRA_EVENT_URL, actionUrl)
            }
            startService(intent)
        }

        @JavascriptInterface
        fun openAppInfoSettings() {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
        }

        @JavascriptInterface
        fun openOverlaySettings() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                startActivity(intent)
            }
        }

        @JavascriptInterface
        fun openExternalUrl(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                })
            } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(serviceReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }
}
