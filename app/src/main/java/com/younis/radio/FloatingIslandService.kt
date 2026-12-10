package com.younis.radio

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class FloatingIslandService : Service() {

    companion object {
        var isRunning = false
        const val ACTION_STATE = "com.younis.radio.BUBBLE_STATE"
        const val EXTRA_STATION = "station"
        const val EXTRA_PRAYER = "prayer"
        const val EXTRA_PLAYING = "playing"
    }

    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var rootView: LinearLayout? = null
    private var compactPill: LinearLayout? = null
    private var expandedBox: LinearLayout? = null
    private var txtStation: TextView? = null
    private var txtPrayer: TextView? = null
    private var btnPlay: TextView? = null
    private var isExpanded = false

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
            x = 0
            y = 320
        }

        buildViews()
        wm.addView(rootView, params)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun sendCmd(cmd: String) {
        val i = Intent(MainActivity.BROADCAST_CMD).setPackage(packageName)
        i.putExtra(RadioForegroundService.EXTRA_CMD, cmd)
        sendBroadcast(i)
    }

    private fun makeGlassBg(radiusDp: Int, alphaHex: String = "EA"): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor("#${alphaHex}081120"))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor("#8810B981"))
        }
    }

    private fun makeCircleBtn(label: String, bgHex: String = "#16243B", onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(20).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildViews() {
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        // Compact edge pill
        compactPill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = makeGlassBg(18, "CC")
            alpha = 0.72f
        }
        val iconTv = TextView(this).apply {
            text = "🕌"
            textSize = 18f
            gravity = Gravity.CENTER
        }
        txtPrayer = TextView(this).apply {
            text = "راديو"
            textSize = 9.5f
            setTextColor(Color.parseColor("#FBBF24"))
            gravity = Gravity.CENTER
            maxLines = 1
        }
        compactPill?.addView(iconTv)
        compactPill?.addView(txtPrayer)

        // Drag + tap handler on compact pill
        var initialY = 0
        var initialTouchY = 0f
        var moved = false
        compactPill?.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.rawY - initialTouchY).toInt()
                    if (abs(dy) > 10) moved = true
                    params.y = initialY + dy
                    wm.updateViewLayout(rootView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) toggleExpand(true)
                    true
                }
                else -> false
            }
        }

        // Expanded floating card
        expandedBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = makeGlassBg(20, "F2")
            visibility = View.GONE
        }

        txtStation = TextView(this).apply {
            text = "يونس راديو"
            textSize = 13.5f
            setTextColor(Color.WHITE)
            maxLines = 1
            setPadding(0, 0, 0, dp(8))
        }
        expandedBox?.addView(txtStation)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        row.addView(makeCircleBtn("⏮") { sendCmd("prev") })
        btnPlay = makeCircleBtn("▶", "#10B981") { sendCmd("toggle") }
        row.addView(btnPlay)
        row.addView(makeCircleBtn("⏭") { sendCmd("next") })
        row.addView(makeCircleBtn("📻") {
            toggleExpand(false)
            val i = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(i)
        })
        row.addView(makeCircleBtn("✕", "#3B1A22") { toggleExpand(false) })
        expandedBox?.addView(row)

        val closeBubble = TextView(this).apply {
            text = "إخفاء الفقاعة نهائياً"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { stopSelf() }
        }
        expandedBox?.addView(closeBubble)

        rootView?.addView(compactPill)
        rootView?.addView(expandedBox)
    }

    private fun toggleExpand(expand: Boolean) {
        isExpanded = expand
        compactPill?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedBox?.visibility = if (expand) View.VISIBLE else View.GONE
        try { wm.updateViewLayout(rootView, params) } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STATE) {
            val st = intent.getStringExtra(EXTRA_STATION)
            val pr = intent.getStringExtra(EXTRA_PRAYER)
            val pl = intent.getBooleanExtra(EXTRA_PLAYING, false)
            if (!st.isNullOrBlank()) txtStation?.text = st
            if (!pr.isNullOrBlank()) txtPrayer?.text = pr
            btnPlay?.text = if (pl) "⏸" else "▶"
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        rootView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
