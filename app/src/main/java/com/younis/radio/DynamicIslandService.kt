package com.younis.radio

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class DynamicIslandService : Service() {
    companion object {
        @Volatile var isRunning: Boolean = false
        @Volatile var bgColor: Int = Color.parseColor("#0D2338")
        @Volatile var accentColor: Int = Color.parseColor("#38BDF8")
        @Volatile var textColor: Int = Color.WHITE
        @Volatile var isLightTheme: Boolean = false
        @Volatile var islandAlpha: Float = 0.94f
        @Volatile var dockPos: Int = 0 // 0=TOP, 1=BOTTOM, 2=RIGHT, 3=LEFT
        @Volatile var activeInstance: DynamicIslandService? = null
    }

    private var wm: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var titleView: TextView? = null
    private var subView: TextView? = null
    private var prevBtn: TextView? = null
    private var playBtn: TextView? = null
    private var nextBtn: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var notifResetRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        loadSavedThemePrefs()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val d = resources.displayMetrics.density

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * d).toInt(), (9 * d).toInt(), (12 * d).toInt(), (9 * d).toInt())
            alpha = islandAlpha
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams((145 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        titleView = TextView(this).apply {
            text = RadioAudioService.currentTitle
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subView = TextView(this).apply {
            text = RadioAudioService.currentSub
            textSize = 10.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(titleView)
        textCol.addView(subView)

        prevBtn = makeCtrlPill("⏮", false, d) {
            sendRadioAction(RadioAudioService.ACT_PREV)
        }
        playBtn = makeCtrlPill(if (RadioAudioService.isPlayingNow) "⏸" else "▶", true, d) {
            sendRadioAction(if (RadioAudioService.isPlayingNow) RadioAudioService.ACT_PAUSE else RadioAudioService.ACT_RESUME)
        }
        nextBtn = makeCtrlPill("⏭", false, d) {
            sendRadioAction(RadioAudioService.ACT_NEXT)
        }

        rootView?.addView(textCol)
        rootView?.addView(prevBtn)
        rootView?.addView(playBtn)
        rootView?.addView(nextBtn)

        applyStyle()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            applyDockGravity(this, d)
        }

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        textCol.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp?.x ?: 0
                    initY = lp?.y ?: 0
                    touchX = ev.rawX
                    touchY = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    lp?.x = if ((lp?.gravity ?: 0) and Gravity.END == Gravity.END) initX - dx else initX + dx
                    lp?.y = if ((lp?.gravity ?: 0) and Gravity.BOTTOM == Gravity.BOTTOM) initY - dy else initY + dy
                    try { wm?.updateViewLayout(rootView, lp) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (kotlin.math.abs(ev.rawX - touchX) < 14 && kotlin.math.abs(ev.rawY - touchY) < 14) {
                        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(open)
                    }
                    true
                }
                else -> false
            }
        }

        try {
            wm?.addView(rootView, lp)
            isRunning = true
            activeInstance = this
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun loadSavedThemePrefs() {
        val sp = getSharedPreferences("younis_island_theme", Context.MODE_PRIVATE)
        bgColor = sp.getInt("bgColor", bgColor)
        accentColor = sp.getInt("accentColor", accentColor)
        textColor = sp.getInt("textColor", textColor)
        isLightTheme = sp.getBoolean("isLight", isLightTheme)
    }

    private fun makeCtrlPill(symbol: String, isPrimary: Boolean, d: Float, onClick: () -> Unit): TextView {
        val sz = (if (isPrimary) 34 else 29) * d
        return TextView(this).apply {
            text = symbol
            textSize = if (isPrimary) 13.5f else 12f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(sz.toInt(), sz.toInt()).apply {
                marginStart = (4 * d).toInt()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun sendRadioAction(act: String) {
        try {
            startService(Intent(this, RadioAudioService::class.java).setAction(act))
        } catch (_: Exception) {}
    }

    private fun applyDockGravity(params: WindowManager.LayoutParams, d: Float) {
        params.x = 0
        when (dockPos % 4) {
            0 -> { params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; params.y = (34 * d).toInt() }
            1 -> { params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; params.y = (76 * d).toInt() }
            2 -> { params.gravity = Gravity.END or Gravity.CENTER_VERTICAL; params.x = (6 * d).toInt(); params.y = 0 }
            else -> { params.gravity = Gravity.START or Gravity.CENTER_VERTICAL; params.x = (6 * d).toInt(); params.y = 0 }
        }
    }

    fun applyStyle() {
        val d = resources.displayMetrics.density
        val cardGd = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = 28 * d
            setStroke((1.5f * d).toInt(), accentColor)
        }
        rootView?.background = cardGd
        rootView?.alpha = islandAlpha
        titleView?.setTextColor(textColor)
        subView?.setTextColor(accentColor)

        val secBgColor = if (isLightTheme) Color.argb(26, 0, 0, 0) else Color.argb(38, 255, 255, 255)
        val secGd = {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(secBgColor)
            }
        }
        val playGd = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accentColor)
        }
        prevBtn?.background = secGd()
        prevBtn?.setTextColor(textColor)
        nextBtn?.background = secGd()
        nextBtn?.setTextColor(textColor)
        playBtn?.background = playGd
        playBtn?.setTextColor(if (isLightTheme) Color.WHITE else Color.parseColor("#041B1E"))
    }

    fun updateText(title: String, sub: String) {
        updateState(title, sub, RadioAudioService.isPlayingNow)
    }

    fun updateState(title: String, sub: String, isPlaying: Boolean) {
        rootView?.post {
            titleView?.text = title.ifBlank { "يونس راديو" }
            subView?.text = sub.ifBlank { if (isPlaying) "يبث الآن" else "متوقف مؤقتاً" }
            playBtn?.text = if (isPlaying) "⏸" else "▶"
        }
    }

    fun showTempNotification(appTitle: String, snippet: String) {
        rootView?.post {
            notifResetRunnable?.let { uiHandler.removeCallbacks(it) }
            titleView?.text = "🔔 $appTitle"
            subView?.text = snippet
            val restore = Runnable {
                updateState(RadioAudioService.currentTitle, RadioAudioService.currentSub, RadioAudioService.isPlayingNow)
            }
            notifResetRunnable = restore
            uiHandler.postDelayed(restore, 4200L)
        }
    }

    fun cycleDock() {
        dockPos = (dockPos + 1) % 4
        val d = resources.displayMetrics.density
        rootView?.post {
            lp?.let { params ->
                applyDockGravity(params, d)
                try { wm?.updateViewLayout(rootView, params) } catch (_: Exception) {}
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        activeInstance = null
        notifResetRunnable?.let { uiHandler.removeCallbacks(it) }
        try { if (rootView != null) wm?.removeView(rootView) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
