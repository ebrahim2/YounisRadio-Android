package com.younis.radio

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.abs

class FloatingIslandService : Service() {

    companion object {
        const val ACTION_SHOW = "com.younis.radio.ISLAND_SHOW"
        const val ACTION_HIDE = "com.younis.radio.ISLAND_HIDE"
        const val ACTION_EVENT = "com.younis.radio.ISLAND_EVENT"

        const val EXTRA_EVENT_KIND = "event_kind"
        const val EXTRA_EVENT_TITLE = "event_title"
        const val EXTRA_EVENT_BODY = "event_body"
        const val EXTRA_EVENT_URL = "event_url"

        @Volatile
        var isRunning: Boolean = false
    }

    private lateinit var wm: WindowManager
    private var rootView: LinearLayout? = null
    private lateinit var layoutParams: WindowManager.LayoutParams

    private var titleView: TextView? = null
    private var subView: TextView? = null
    private var playBtn: ImageView? = null
    private var expandedControls: LinearLayout? = null
    private var eventBanner: LinearLayout? = null
    private var eventTitleView: TextView? = null
    private var eventBodyView: TextView? = null
    private var pillBg: GradientDrawable? = null

    private var isExpanded = false
    private var isPlaying = false
    private var currentTitle = "يونس راديو"
    private var currentSubtitle = "بث مباشر"
    private var activeEventUrl = ""
    private val mainHandler = Handler(Looper.getMainLooper())

    private val clearEventRunnable = Runnable {
        eventBanner?.visibility = View.GONE
        activeEventUrl = ""
        setBorderColor("#5510B981")
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == RadioForegroundService.ACTION_STATE_CHANGED) {
                currentTitle = intent.getStringExtra(RadioForegroundService.EXTRA_TITLE) ?: currentTitle
                currentSubtitle = intent.getStringExtra(RadioForegroundService.EXTRA_SUBTITLE) ?: currentSubtitle
                isPlaying = intent.getBooleanExtra(RadioForegroundService.EXTRA_PLAYING, false)
                refreshUI()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter(RadioForegroundService.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_HIDE -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_EVENT -> {
                ensureOverlayAttached()
                val kind = intent.getStringExtra(EXTRA_EVENT_KIND) ?: "info"
                val title = intent.getStringExtra(EXTRA_EVENT_TITLE) ?: "تنبيه يونس راديو"
                val body = intent.getStringExtra(EXTRA_EVENT_BODY) ?: ""
                val url = intent.getStringExtra(EXTRA_EVENT_URL) ?: ""
                showEventBanner(kind, title, body, url)
            }
            else -> {
                ensureOverlayAttached()
            }
        }
        return START_STICKY
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun setBorderColor(hex: String) {
        pillBg?.setStroke(dp(1), Color.parseColor(hex))
    }

    private fun ensureOverlayAttached() {
        if (rootView != null) return

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(Color.parseColor("#EB06201E"))
            setStroke(dp(1), Color.parseColor("#5510B981"))
        }
        pillBg = bg

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(12), dp(8), dp(12), dp(8))
            elevation = dp(10).toFloat()
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        // Top compact pill row
        val compactRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                marginEnd = dp(8)
            }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        titleView = TextView(this).apply {
            text = currentTitle
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        subView = TextView(this).apply {
            text = currentSubtitle
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        textCol.addView(titleView)
        textCol.addView(subView)

        playBtn = makeVectorBtn(R.drawable.ic_play, "#10B981") {
            sendRadioAction(RadioForegroundService.ACTION_TOGGLE)
        }

        compactRow.addView(logo)
        compactRow.addView(textCol)
        compactRow.addView(playBtn)
        container.addView(compactRow)

        // Event notification banner (Prayer / Adhkar / GitHub Updates / Downloads / Recording)
        eventBanner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(6), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#26F59E0B"))
            }
            setOnClickListener {
                if (activeEventUrl.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeEventUrl)).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        })
                    } catch (_: Exception) {}
                } else {
                    openMainApp()
                }
                mainHandler.removeCallbacks(clearEventRunnable)
                clearEventRunnable.run()
            }
        }
        eventTitleView = TextView(this).apply {
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
        }
        eventBodyView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        eventBanner?.addView(eventTitleView)
        eventBanner?.addView(eventBodyView)
        container.addView(eventBanner)

        // Expanded vector controls row (revealed on tap)
        expandedControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        expandedControls?.addView(makeVectorBtn(R.drawable.ic_prev, "#22FFFFFF") {
            sendRadioAction(RadioForegroundService.ACTION_PREV)
        })
        expandedControls?.addView(makeVectorBtn(R.drawable.ic_next, "#22FFFFFF") {
            sendRadioAction(RadioForegroundService.ACTION_NEXT)
        })
        expandedControls?.addView(makeVectorBtn(R.drawable.ic_stat_radio, "#2210B981") {
            openMainApp()
        })
        expandedControls?.addView(makeVectorBtn(R.drawable.ic_close, "#33EF4444") {
            stopSelf()
        })
        container.addView(expandedControls)

        val typeFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            dp(265),
            WindowManager.LayoutParams.WRAP_CONTENT,
            typeFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }

        // Gestures: Drag, Tap to Expand, Quick Horizontal Swipe = Next/Prev, Quick Upward Swipe = Hide
        var startX = 0f
        var startY = 0f
        var initX = 0
        var initY = 0
        var downTime = 0L

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    initX = layoutParams.x
                    initY = layoutParams.y
                    downTime = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startX).toInt()
                    val dy = (event.rawY - startY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        layoutParams.x = initX + dx
                        layoutParams.y = (initY + dy).coerceAtLeast(dp(16))
                        try { wm.updateViewLayout(container, layoutParams) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    val dt = System.currentTimeMillis() - downTime
                    if (abs(dx) < dp(10) && abs(dy) < dp(10)) {
                        isExpanded = !isExpanded
                        expandedControls?.visibility = if (isExpanded) View.VISIBLE else View.GONE
                    } else if (dt < 360 && abs(dx) > dp(65) && abs(dx) > abs(dy) * 1.4f) {
                        sendRadioAction(if (dx > 0) RadioForegroundService.ACTION_NEXT else RadioForegroundService.ACTION_PREV)
                        layoutParams.x = initX
                        layoutParams.y = initY
                        try { wm.updateViewLayout(container, layoutParams) } catch (_: Exception) {}
                    } else if (dt < 340 && dy < -dp(60) && abs(dy) > abs(dx) * 1.4f) {
                        stopSelf()
                    }
                    true
                }
                else -> false
            }
        }

        rootView = container
        try {
            wm.addView(container, layoutParams)
            refreshUI()
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun makeVectorBtn(resId: Int, bgHex: String, onClick: () -> Unit): ImageView {
        return ImageView(this).apply {
            setImageResource(resId)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(bgHex))
            }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun showEventBanner(kind: String, title: String, body: String, url: String) {
        activeEventUrl = url
        eventTitleView?.text = title
        eventBodyView?.text = body
        eventBodyView?.visibility = if (body.isNotEmpty()) View.VISIBLE else View.GONE
        eventBanner?.visibility = View.VISIBLE

        val borderHex = when (kind) {
            "prayer" -> "#F59E0B"
            "update" -> "#34D399"
            "record" -> "#EF4444"
            "download" -> "#14B8A6"
            else -> "#60A5FA"
        }
        setBorderColor(borderHex)
        mainHandler.removeCallbacks(clearEventRunnable)
        mainHandler.postDelayed(clearEventRunnable, 6500L)
    }

    private fun refreshUI() {
        titleView?.text = currentTitle
        subView?.text = if (isPlaying) currentSubtitle else "متوقف مؤقتاً"
        playBtn?.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun sendRadioAction(action: String) {
        val intent = Intent(this, RadioForegroundService::class.java).setAction(action)
        startService(intent)
    }

    private fun openMainApp() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacks(clearEventRunnable)
        try { unregisterReceiver(stateReceiver) } catch (_: Exception) {}
        rootView?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        rootView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
