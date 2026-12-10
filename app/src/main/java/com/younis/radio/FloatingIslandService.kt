package com.younis.radio

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class FloatingIslandService : Service() {

    companion object {
        @Volatile
        var isRunning = false
        const val ACTION_STATE = "com.younis.radio.BUBBLE_STATE"
        const val ACTION_EVENT = "com.younis.radio.BUBBLE_EVENT"
        const val EXTRA_STATION = "station"
        const val EXTRA_PRAYER = "prayer"
        const val EXTRA_PLAYING = "playing"
        const val EXTRA_EVENT_KIND = "event_kind"
        const val EXTRA_EVENT_TITLE = "event_title"
        const val EXTRA_EVENT_BODY = "event_body"
        const val EXTRA_EVENT_URL = "event_url"
    }

    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var rootView: LinearLayout? = null
    private var compactPill: LinearLayout? = null
    private var expandedBox: LinearLayout? = null
    private var eventCard: LinearLayout? = null
    private var txtStation: TextView? = null
    private var txtPrayer: TextView? = null
    private var btnPlay: TextView? = null
    private var txtEventTitle: TextView? = null
    private var txtEventBody: TextView? = null
    private var activeEventUrl: String = ""
    private var isExpanded = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val hideEventRunnable = Runnable {
        eventCard?.visibility = View.GONE
        activeEventUrl = ""
        if (!isExpanded) compactPill?.visibility = View.VISIBLE
        try { wm.updateViewLayout(rootView, params) } catch (_: Exception) {}
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0; y = 260
        }

        buildViews()
        try { wm.addView(rootView, params) } catch (_: Exception) { stopSelf() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun sendCmd(cmd: String) {
        val i = Intent(MainActivity.BROADCAST_CMD).setPackage(packageName)
        i.putExtra(RadioForegroundService.EXTRA_CMD, cmd)
        sendBroadcast(i)
    }

    private fun makeGlassBg(radiusDp: Int, alphaHex: String = "EA", strokeHex: String = "#8810B981"): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor("#${alphaHex}061C1B"))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun makeCircleBtn(label: String, bgHex: String = "#123432", onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Color.parseColor(bgHex)); cornerRadius = dp(20).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(4), 0, dp(4), 0) }
            setOnClickListener { onClick() }
        }
    }

    private fun buildViews() {
        rootView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }

        compactPill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(9), dp(10), dp(9), dp(10)); background = makeGlassBg(20, "D6"); alpha = 0.85f
        }
        compactPill?.addView(TextView(this).apply { text = "🕌"; textSize = 17f; gravity = Gravity.CENTER })
        txtPrayer = TextView(this).apply { text = "راديو"; textSize = 9.5f; setTextColor(Color.parseColor("#FDE68A")); gravity = Gravity.CENTER; maxLines = 1 }
        compactPill?.addView(txtPrayer)

        var initialY = 0; var initialTouchX = 0f; var initialTouchY = 0f; var moved = false
        compactPill?.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { initialY = params.y; initialTouchX = ev.rawX; initialTouchY = ev.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.rawY - initialTouchY).toInt()
                    if (abs(dy) > 10) moved = true
                    params.y = (initialY + dy).coerceAtLeast(dp(24))
                    try { wm.updateViewLayout(rootView, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.rawX - initialTouchX
                    if (abs(dx) > dp(55) && !moved) sendCmd(if (dx > 0) "next" else "prev")
                    else if (!moved) toggleExpand(true)
                    true
                }
                else -> false
            }
        }

        eventCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
            background = makeGlassBg(18, "F4", "#F59E0B"); visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(270), LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                if (activeEventUrl.startsWith("http")) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeEventUrl)).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }) } catch (_: Exception) {}
                } else {
                    startActivity(Intent(this@FloatingIslandService, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP })
                }
                mainHandler.removeCallbacks(hideEventRunnable); hideEventRunnable.run()
            }
        }
        txtEventTitle = TextView(this).apply { textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#FDE68A")); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        txtEventBody = TextView(this).apply { textSize = 11.5f; setTextColor(Color.WHITE); maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) }
        eventCard?.addView(txtEventTitle); eventCard?.addView(txtEventBody)

        expandedBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); background = makeGlassBg(22, "F2"); visibility = View.GONE }
        txtStation = TextView(this).apply { text = "يونس راديو"; textSize = 13.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, 0, 0, dp(8)) }
        expandedBox?.addView(txtStation)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(makeCircleBtn("⏮") { sendCmd("prev") })
        btnPlay = makeCircleBtn("▶", "#10B981") { sendCmd("toggle") }
        row.addView(btnPlay)
        row.addView(makeCircleBtn("⏭") { sendCmd("next") })
        row.addView(makeCircleBtn("📻") {
            toggleExpand(false)
            startActivity(Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP })
        })
        row.addView(makeCircleBtn("✕", "#451A22") { toggleExpand(false) })
        expandedBox?.addView(row)
        expandedBox?.addView(TextView(this).apply { text = "إخفاء الجزيرة العائمة"; textSize = 11f; setTextColor(Color.parseColor("#94A3B8")); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0); setOnClickListener { stopSelf() } })

        rootView?.addView(compactPill); rootView?.addView(eventCard); rootView?.addView(expandedBox)
    }

    private fun toggleExpand(expand: Boolean) {
        isExpanded = expand
        eventCard?.visibility = View.GONE
        compactPill?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedBox?.visibility = if (expand) View.VISIBLE else View.GONE
        try { wm.updateViewLayout(rootView, params) } catch (_: Exception) {}
    }

    private fun showEventBanner(kind: String, title: String, body: String, url: String) {
        activeEventUrl = url
        txtEventTitle?.text = title; txtEventBody?.text = body
        txtEventBody?.visibility = if (body.isNotBlank()) View.VISIBLE else View.GONE
        val stroke = when (kind) { "update" -> "#34D399"; "prayer" -> "#F59E0B"; "zikr" -> "#38BDF8"; else -> "#10B981" }
        eventCard?.background = makeGlassBg(18, "F4", stroke)
        compactPill?.visibility = View.GONE; expandedBox?.visibility = View.GONE; eventCard?.visibility = View.VISIBLE
        try { wm.updateViewLayout(rootView, params) } catch (_: Exception) {}
        mainHandler.removeCallbacks(hideEventRunnable); mainHandler.postDelayed(hideEventRunnable, 7500L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STATE -> {
                intent.getStringExtra(EXTRA_STATION)?.takeIf { it.isNotBlank() }?.let { txtStation?.text = it }
                intent.getStringExtra(EXTRA_PRAYER)?.takeIf { it.isNotBlank() }?.let { txtPrayer?.text = it }
                btnPlay?.text = if (intent.getBooleanExtra(EXTRA_PLAYING, false)) "⏸" else "▶"
            }
            ACTION_EVENT -> showEventBanner(
                intent.getStringExtra(EXTRA_EVENT_KIND) ?: "info",
                intent.getStringExtra(EXTRA_EVENT_TITLE) ?: "يونس راديو",
                intent.getStringExtra(EXTRA_EVENT_BODY) ?: "",
                intent.getStringExtra(EXTRA_EVENT_URL) ?: ""
            )
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false; mainHandler.removeCallbacks(hideEventRunnable)
        rootView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
