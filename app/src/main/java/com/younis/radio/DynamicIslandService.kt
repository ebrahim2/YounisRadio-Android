package com.younis.radio

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class DynamicIslandService : Service() {
    companion object {
        @Volatile var isRunning: Boolean = false
        @Volatile var bgColor: Int = Color.parseColor("#0D2338")
        @Volatile var accentColor: Int = Color.parseColor("#38BDF8")
        @Volatile var textColor: Int = Color.WHITE
        @Volatile var isLightTheme: Boolean = false
        @Volatile var islandAlpha: Float = 0.96f
        @Volatile var dockPos: Int = 2 // 0=TOP, 1=BOTTOM, 2=RIGHT(EDGE), 3=LEFT(EDGE)
        @Volatile var activeInstance: DynamicIslandService? = null
    }

    private var wm: WindowManager? = null
    private var container: FrameLayout? = null
    private var expandedRow: LinearLayout? = null
    private var tuckedHandle: FrameLayout? = null
    private var tuckedBar: View? = null

    private var titleView: TextView? = null
    private var subView: TextView? = null
    private var prevBtn: VectorIconButton? = null
    private var playBtn: VectorIconButton? = null
    private var nextBtn: VectorIconButton? = null
    private var lp: WindowManager.LayoutParams? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private var notifResetRunnable: Runnable? = null
    private var autoTuckRunnable: Runnable? = null
    private var isTucked: Boolean = false

    private enum class IconKind { PREV, PLAY, PAUSE, NEXT }

    private inner class VectorIconButton(
        ctx: Context,
        var kind: IconKind,
        var iconColor: Int
    ) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.color = iconColor
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w * 0.5f
            val cy = h * 0.5f
            val s = minOf(w, h) * 0.24f

            when (kind) {
                IconKind.PLAY -> {
                    val p = Path().apply {
                        moveTo(cx - s * 0.65f, cy - s)
                        lineTo(cx + s * 1.05f, cy)
                        lineTo(cx - s * 0.65f, cy + s)
                        close()
                    }
                    canvas.drawPath(p, paint)
                }
                IconKind.PAUSE -> {
                    val barW = s * 0.52f
                    val gap = s * 0.34f
                    canvas.drawRoundRect(cx - gap - barW, cy - s, cx - gap, cy + s, barW * 0.35f, barW * 0.35f, paint)
                    canvas.drawRoundRect(cx + gap, cy - s, cx + gap + barW, cy + s, barW * 0.35f, barW * 0.35f, paint)
                }
                IconKind.PREV -> {
                    val barW = s * 0.32f
                    canvas.drawRoundRect(cx - s, cy - s * 0.85f, cx - s + barW, cy + s * 0.85f, 2f, 2f, paint)
                    val p = Path().apply {
                        moveTo(cx + s, cy - s * 0.85f)
                        lineTo(cx - s * 0.35f, cy)
                        lineTo(cx + s, cy + s * 0.85f)
                        close()
                    }
                    canvas.drawPath(p, paint)
                }
                IconKind.NEXT -> {
                    val barW = s * 0.32f
                    canvas.drawRoundRect(cx + s - barW, cy - s * 0.85f, cx + s, cy + s * 0.85f, 2f, 2f, paint)
                    val p = Path().apply {
                        moveTo(cx - s, cy - s * 0.85f)
                        lineTo(cx + s * 0.35f, cy)
                        lineTo(cx - s, cy + s * 0.85f)
                        close()
                    }
                    canvas.drawPath(p, paint)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        loadSavedThemePrefs()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val d = resources.displayMetrics.density

        container = FrameLayout(this)

        // 1. EXPANDED INTERACTIVE CAPSULE
        expandedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * d).toInt(), (9 * d).toInt(), (12 * d).toInt(), (9 * d).toInt())
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams((142 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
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

        prevBtn = makeVecBtn(IconKind.PREV, false, d) {
            scheduleAutoTuck(3800L)
            sendRadioAction(RadioAudioService.ACT_PREV)
        }
        playBtn = makeVecBtn(if (RadioAudioService.isPlayingNow) IconKind.PAUSE else IconKind.PLAY, true, d) {
            scheduleAutoTuck(3800L)
            sendRadioAction(if (RadioAudioService.isPlayingNow) RadioAudioService.ACT_PAUSE else RadioAudioService.ACT_RESUME)
        }
        nextBtn = makeVecBtn(IconKind.NEXT, false, d) {
            scheduleAutoTuck(3800L)
            sendRadioAction(RadioAudioService.ACT_NEXT)
        }

        expandedRow?.addView(textCol)
        expandedRow?.addView(prevBtn)
        expandedRow?.addView(playBtn)
        expandedRow?.addView(nextBtn)

        // 2. TUCKED MINIMAL EDGE HANDLE (hides cleanly into the screen edge!)
        tuckedHandle = FrameLayout(this).apply {
            visibility = View.GONE
        }
        tuckedBar = View(this)
        tuckedHandle?.addView(tuckedBar)

        container?.addView(expandedRow)
        container?.addView(tuckedHandle)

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

        // Drag on textCol (expanded) + tap to open app + swipe toward edge to tuck immediately
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        textCol.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    cancelAutoTuck()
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
                    try { wm?.updateViewLayout(container, lp) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val absDx = kotlin.math.abs(ev.rawX - touchX)
                    val absDy = kotlin.math.abs(ev.rawY - touchY)
                    if (absDx < 14 && absDy < 14) {
                        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(open)
                        setTucked(true)
                    } else {
                        // Snap to nearest left/right edge after drag
                        val screenW = resources.displayMetrics.widthPixels
                        dockPos = if (ev.rawX >= screenW / 2f) 2 else 3
                        lp?.let { params ->
                            applyDockGravity(params, d, keepY = true)
                            try { wm?.updateViewLayout(container, params) } catch (_: Exception) {}
                        }
                        scheduleAutoTuck(3200L)
                    }
                    true
                }
                else -> false
            }
        }

        // Tap or drag tucked handle to wake & expand
        tuckedHandle?.setOnClickListener {
            setTucked(false)
            scheduleAutoTuck(4200L)
        }

        applyStyle()

        try {
            wm?.addView(container, lp)
            isRunning = true
            activeInstance = this
            scheduleAutoTuck(3500L)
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

    private fun makeVecBtn(kind: IconKind, isPrimary: Boolean, d: Float, onClick: () -> Unit): VectorIconButton {
        val sz = ((if (isPrimary) 36 else 30) * d).toInt()
        return VectorIconButton(this, kind, if (isPrimary) Color.parseColor("#041B1E") else textColor).apply {
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                marginStart = (5 * d).toInt()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun sendRadioAction(act: String) {
        try {
            startService(Intent(this, RadioAudioService::class.java).setAction(act))
        } catch (_: Exception) {}
    }

    private fun cancelAutoTuck() {
        autoTuckRunnable?.let { uiHandler.removeCallbacks(it) }
    }

    private fun scheduleAutoTuck(delayMs: Long = 3500L) {
        cancelAutoTuck()
        val r = Runnable { setTucked(true) }
        autoTuckRunnable = r
        uiHandler.postDelayed(r, delayMs)
    }

    private fun setTucked(tuck: Boolean) {
        isTucked = tuck
        val d = resources.displayMetrics.density
        container?.post {
            if (tuck) {
                expandedRow?.visibility = View.GONE
                tuckedHandle?.visibility = View.VISIBLE
                applyTuckedGeometry(d)
                container?.animate()?.alpha(0.46f)?.setDuration(220L)?.start()
            } else {
                tuckedHandle?.visibility = View.GONE
                expandedRow?.visibility = View.VISIBLE
                container?.animate()?.alpha(0.97f)?.setDuration(180L)?.start()
            }
            lp?.let { params ->
                applyDockGravity(params, d, keepY = (dockPos == 2 || dockPos == 3))
                try { wm?.updateViewLayout(container, params) } catch (_: Exception) {}
            }
        }
    }

    private fun applyTuckedGeometry(d: Float) {
        val isHorizontalEdge = (dockPos % 4 == 0 || dockPos % 4 == 1)
        val w = ((if (isHorizontalEdge) 68 else 16) * d).toInt()
        val h = ((if (isHorizontalEdge) 14 else 58) * d).toInt()
        tuckedHandle?.layoutParams = FrameLayout.LayoutParams(w, h)

        val radii = when (dockPos % 4) {
            0 -> floatArrayOf(0f, 0f, 0f, 0f, 10 * d, 10 * d, 10 * d, 10 * d) // Top flush
            1 -> floatArrayOf(10 * d, 10 * d, 10 * d, 10 * d, 0f, 0f, 0f, 0f) // Bottom flush
            2 -> floatArrayOf(12 * d, 12 * d, 0f, 0f, 0f, 0f, 12 * d, 12 * d) // Right edge flush
            else -> floatArrayOf(0f, 0f, 12 * d, 12 * d, 12 * d, 12 * d, 0f, 0f) // Left edge flush
        }
        tuckedHandle?.background = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadii = radii
            setStroke((1.2f * d).toInt(), accentColor)
        }
        val barW = ((if (isHorizontalEdge) 34 else 4) * d).toInt()
        val barH = ((if (isHorizontalEdge) 4 else 28) * d).toInt()
        tuckedBar?.layoutParams = FrameLayout.LayoutParams(barW, barH, Gravity.CENTER)
        tuckedBar?.background = GradientDrawable().apply {
            setColor(accentColor)
            cornerRadius = 4 * d
        }
    }

    private fun applyDockGravity(params: WindowManager.LayoutParams, d: Float, keepY: Boolean = false) {
        val prevY = params.y
        when (dockPos % 4) {
            0 -> {
                params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                params.x = 0
                params.y = if (isTucked) 0 else (28 * d).toInt()
            }
            1 -> {
                params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                params.x = 0
                params.y = if (isTucked) 0 else (68 * d).toInt()
            }
            2 -> {
                params.gravity = Gravity.END or Gravity.CENTER_VERTICAL
                params.x = if (isTucked) 0 else (8 * d).toInt()
                params.y = if (keepY) prevY else (-40 * d).toInt()
            }
            else -> {
                params.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                params.x = if (isTucked) 0 else (8 * d).toInt()
                params.y = if (keepY) prevY else (-40 * d).toInt()
            }
        }
    }

    fun applyStyle() {
        val d = resources.displayMetrics.density
        val opaqueBg = Color.argb(242, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor))
        val cardGd = GradientDrawable().apply {
            setColor(opaqueBg)
            cornerRadius = 28 * d
            setStroke((1.5f * d).toInt(), accentColor)
        }
        expandedRow?.background = cardGd
        titleView?.setTextColor(textColor)
        subView?.setTextColor(accentColor)

        val secBgColor = if (isLightTheme) Color.argb(28, 0, 0, 0) else Color.argb(42, 255, 255, 255)
        val makeSecGd = {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(secBgColor)
            }
        }
        val playGd = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accentColor)
        }
        prevBtn?.background = makeSecGd()
        prevBtn?.iconColor = textColor
        prevBtn?.invalidate()

        nextBtn?.background = makeSecGd()
        nextBtn?.iconColor = textColor
        nextBtn?.invalidate()

        playBtn?.background = playGd
        playBtn?.iconColor = if (isLightTheme) Color.WHITE else Color.parseColor("#041B1E")
        playBtn?.invalidate()

        applyTuckedGeometry(d)
        container?.alpha = if (isTucked) 0.46f else 0.97f
    }

    fun updateText(title: String, sub: String) {
        updateState(title, sub, RadioAudioService.isPlayingNow)
    }

    fun updateState(title: String, sub: String, isPlaying: Boolean) {
        container?.post {
            titleView?.text = title.ifBlank { "يونس راديو" }
            subView?.text = sub.ifBlank { if (isPlaying) "يبث الآن" else "متوقف مؤقتاً" }
            playBtn?.kind = if (isPlaying) IconKind.PAUSE else IconKind.PLAY
            playBtn?.invalidate()
        }
    }

    fun showTempNotification(appTitle: String, snippet: String) {
        container?.post {
            notifResetRunnable?.let { uiHandler.removeCallbacks(it) }
            setTucked(false)
            titleView?.text = "🔔 $appTitle"
            subView?.text = snippet
            val restore = Runnable {
                updateState(RadioAudioService.currentTitle, RadioAudioService.currentSub, RadioAudioService.isPlayingNow)
                scheduleAutoTuck(2200L)
            }
            notifResetRunnable = restore
            uiHandler.postDelayed(restore, 4200L)
        }
    }

    fun cycleDock() {
        dockPos = (dockPos + 1) % 4
        val d = resources.displayMetrics.density
        container?.post {
            applyTuckedGeometry(d)
            lp?.let { params ->
                applyDockGravity(params, d, keepY = false)
                try { wm?.updateViewLayout(container, params) } catch (_: Exception) {}
            }
            scheduleAutoTuck(3000L)
        }
    }

    override fun onDestroy() {
        isRunning = false
        activeInstance = null
        cancelAutoTuck()
        notifResetRunnable?.let { uiHandler.removeCallbacks(it) }
        try { if (container != null) wm?.removeView(container) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
