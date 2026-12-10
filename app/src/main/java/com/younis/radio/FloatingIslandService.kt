package com.younis.radio

import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import kotlin.math.abs
import kotlin.random.Random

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

    private data class ZikrItem(val tag: String, val ref: String, val text: String)

    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var rootView: LinearLayout? = null
    private var compactPill: LinearLayout? = null
    private var expandedBox: LinearLayout? = null
    private var spiritualBox: LinearLayout? = null

    private var txtStation: TextView? = null
    private var txtSub: TextView? = null
    private var txtPrayer: TextView? = null
    private var btnPlayImg: ImageView? = null
    private var eqBar1: View? = null
    private var eqBar2: View? = null
    private var eqBar3: View? = null

    // Inline Quick Tasbih inside Expanded Island
    private var tasbihPanel: LinearLayout? = null
    private var tasbihBtn: TextView? = null
    private var intervalChip: TextView? = null
    private var tasbihCount = 0
    private var tasbihOpen = false

    // Spiritual / Alert Card Views
    private var spTagTv: TextView? = null
    private var spRefTv: TextView? = null
    private var spBodyTv: TextView? = null
    private var spReadBtn: TextView? = null
    private var activeEventUrl: String = ""
    private var currentZikrText: String = ""

    private var isExpanded = false
    private var isPlaying = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val reminders = mutableListOf<ZikrItem>()
    private val intervalOptionsMin = intArrayOf(15, 30, 60, 5, 0)
    private var intervalIdx = 0

    private val prefs by lazy { getSharedPreferences("younis_island_v104", Context.MODE_PRIVATE) }

    private val waveRunnable = object : Runnable {
        override fun run() {
            if (compactPill?.visibility == View.VISIBLE) {
                val h1 = if (isPlaying) dp(Random.nextInt(5, 14)) else dp(4)
                val h2 = if (isPlaying) dp(Random.nextInt(7, 17)) else dp(6)
                val h3 = if (isPlaying) dp(Random.nextInt(5, 13)) else dp(4)
                setBarHeight(eqBar1, h1)
                setBarHeight(eqBar2, h2)
                setBarHeight(eqBar3, h3)
            }
            mainHandler.postDelayed(this, 240L)
        }
    }

    private val autoReminderRunnable = object : Runnable {
        override fun run() {
            val mins = intervalOptionsMin[intervalIdx]
            if (mins > 0 && reminders.isNotEmpty() && !isExpanded) {
                showRandomZikrCard()
            }
            scheduleNextReminder()
        }
    }

    private val autoHideCardRunnable = Runnable {
        spiritualBox?.visibility = View.GONE
        activeEventUrl = ""
        if (!isExpanded) compactPill?.visibility = View.VISIBLE
        safeUpdateLayout()
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tasbihCount = prefs.getInt("tasbih_count", 0)
        intervalIdx = prefs.getInt("interval_idx", 0).coerceIn(0, intervalOptionsMin.lastIndex)
        loadRemindersFromAssets()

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
            x = dp(6)
            y = dp(110)
        }

        buildViews()
        try {
            wm.addView(rootView, params)
            mainHandler.post(waveRunnable)
            scheduleNextReminder()
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun loadRemindersFromAssets() {
        try {
            val raw = assets.open("reminders.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val txt = obj.optString("text", "").trim()
                if (txt.isNotEmpty()) {
                    reminders.add(
                        ZikrItem(
                            tag = obj.optString("tag", "ذكر الله"),
                            ref = obj.optString("ref", "يونس راديو"),
                            text = txt
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        if (reminders.isEmpty()) {
            reminders.add(ZikrItem("آية قرآنية", "سورة الرعد • 28", "﴿ أَلَا بِذِكْرِ اللَّهِ تَطْمَئِنُّ الْقُلُوبُ ﴾"))
            reminders.add(ZikrItem("الصلاة على النبي ﷺ", "كفاية الهم ومغفرة الذنب", "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ"))
        }
    }

    private fun scheduleNextReminder() {
        mainHandler.removeCallbacks(autoReminderRunnable)
        val mins = intervalOptionsMin[intervalIdx]
        if (mins > 0) {
            mainHandler.postDelayed(autoReminderRunnable, mins * 60_000L)
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun setBarHeight(view: View?, hPx: Int) {
        val lp = view?.layoutParams ?: return
        if (lp.height != hPx) {
            lp.height = hPx
            view.layoutParams = lp
        }
    }

    private fun safeUpdateLayout() {
        rootView?.let { try { wm.updateViewLayout(it, params) } catch (_: Exception) {} }
    }

    private fun sendCmd(cmd: String) {
        val i = Intent(MainActivity.BROADCAST_CMD).setPackage(packageName)
        i.putExtra(RadioForegroundService.EXTRA_CMD, cmd)
        sendBroadcast(i)
    }

    private fun glassBg(radiusDp: Int, fillHex: String = "#EE051A18", strokeHex: String = "#7734D399"): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun makeVectorBtn(resId: Int, bgHex: String, sizeDp: Int = 38, onClick: () -> Unit): ImageView {
        return ImageView(this).apply {
            setImageResource(resId)
            val pad = dp(9)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(bgHex))
                setStroke(dp(1), Color.parseColor("#2AFFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeChip(label: String, fillHex: String = "#22FFFFFF", textHex: String = "#F8FAFC", onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textHex))
            gravity = Gravity.CENTER
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(fillHex))
                cornerRadius = dp(99).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildViews() {
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        // ==================== 1. SLEEK COMPACT GLASS PILL ====================
        compactPill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(9), dp(8), dp(9))
            background = glassBg(22, "#E8041A18", "#8834D399")
            elevation = dp(10).toFloat()
        }

        val logoImg = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_round)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        }

        val eqRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(18)).apply {
                topMargin = dp(5)
            }
        }
        fun makeBar(hex: String): View = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor(hex))
                cornerRadius = dp(2).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(3), dp(6)).apply { setMargins(dp(2), 0, dp(2), 0) }
        }
        eqBar1 = makeBar("#34D399")
        eqBar2 = makeBar("#F59E0B")
        eqBar3 = makeBar("#34D399")
        eqRow.addView(eqBar1); eqRow.addView(eqBar2); eqRow.addView(eqBar3)

        txtPrayer = TextView(this).apply {
            text = "راديو"
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FDE68A"))
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(dp(50), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            }
        }
        compactPill?.addView(logoImg)
        compactPill?.addView(eqRow)
        compactPill?.addView(txtPrayer)

        // Smooth drag + tap to expand + quick horizontal swipe for next/prev
        var initX = 0; var initY = 0; var downX = 0f; var downY = 0f; var dragged = false
        compactPill?.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y; downX = ev.rawX; downY = ev.rawY; dragged = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        dragged = true
                        params.x = (initX + dx).coerceAtLeast(0)
                        params.y = (initY + dy).coerceAtLeast(dp(24))
                        safeUpdateLayout()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (!dragged) {
                        toggleExpand(true)
                    } else if (abs(dx) > dp(60) && abs(dy) < dp(35)) {
                        sendCmd(if (dx > 0) "next" else "prev")
                        params.x = initX; params.y = initY
                        safeUpdateLayout()
                    }
                    true
                }
                else -> false
            }
        }

        // ==================== 2. EXPANDED INTERACTIVE GLASS ISLAND PRO ====================
        expandedBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = glassBg(24, "#F5051A18", "#8834D399")
            elevation = dp(14).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(306), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        // Header row: Logo + Station/Status + Close btn
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        val expLogo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_round)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        txtStation = TextView(this).apply {
            text = "يونس راديو"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        txtSub = TextView(this).apply {
            text = "الجزيرة الذكية التفاعلية"
            textSize = 10.5f
            setTextColor(Color.parseColor("#A7F3D0"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(txtStation); titleCol.addView(txtSub)

        val closeExpandBtn = makeVectorBtn(R.drawable.ic_island_close, "#28EF4444", 32) { toggleExpand(false) }
        headRow.addView(expLogo); headRow.addView(titleCol); headRow.addView(closeExpandBtn)
        expandedBox?.addView(headRow)

        // Crisp Vector Controls Row (ZERO EMOJIS!)
        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        ctrlRow.addView(makeVectorBtn(R.drawable.ic_island_prev, "#1EFFFFFF", 38) { sendCmd("prev") })
        btnPlayImg = makeVectorBtn(R.drawable.ic_island_play, "#34D399", 46) { sendCmd("toggle") }
        ctrlRow.addView(btnPlayImg)
        ctrlRow.addView(makeVectorBtn(R.drawable.ic_island_next, "#1EFFFFFF", 38) { sendCmd("next") })
        ctrlRow.addView(makeVectorBtn(R.drawable.ic_island_tasbih, "#26F59E0B", 38) {
            tasbihOpen = !tasbihOpen
            tasbihPanel?.visibility = if (tasbihOpen) View.VISIBLE else View.GONE
            safeUpdateLayout()
        })
        ctrlRow.addView(makeVectorBtn(R.drawable.ic_island_sparkles, "#2610B981", 38) {
            toggleExpand(false)
            showRandomZikrCard()
        })
        ctrlRow.addView(makeVectorBtn(R.drawable.ic_island_open, "#1EFFFFFF", 38) {
            toggleExpand(false)
            openMainApp()
        })
        expandedBox?.addView(ctrlRow)

        // Inline Quick Tasbih Drawer (Interactive Counter right inside the Island!)
        tasbihPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = glassBg(14, "#CC0A2825", "#66F59E0B")
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        tasbihBtn = TextView(this).apply {
            text = "سبحان الله وبحمده  •  $tasbihCount"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FEF08A"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                tasbihCount++
                prefs.edit().putInt("tasbih_count", tasbihCount).apply()
                text = "سبحان الله وبحمده  •  $tasbihCount"
            }
        }
        val resetT = makeChip("تصفير", "#26EF4444", "#FECACA") {
            tasbihCount = 0
            prefs.edit().putInt("tasbih_count", 0).apply()
            tasbihBtn?.text = "سبحان الله وبحمده  •  0"
        }
        tasbihPanel?.addView(tasbihBtn); tasbihPanel?.addView(resetT)
        expandedBox?.addView(tasbihPanel)

        // Bottom Utility Strip: Reminder Frequency + Hide Island
        val footRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        intervalChip = makeChip(formatIntervalLabel(), "#2210B981", "#A7F3D0") {
            intervalIdx = (intervalIdx + 1) % intervalOptionsMin.size
            prefs.edit().putInt("interval_idx", intervalIdx).apply()
            intervalChip?.text = formatIntervalLabel()
            scheduleNextReminder()
            Toast.makeText(this, "تم ضبط تذكير الأذكار: ${formatIntervalLabel()}", Toast.LENGTH_SHORT).show()
        }
        val hideChip = makeChip("إخفاء الجزيرة", "#24EF4444", "#FECACA") { stopSelf() }
        footRow.addView(intervalChip); footRow.addView(hideChip)
        expandedBox?.addView(footRow)

        // ==================== 3. SPIRITUAL REMINDER & ALERT CARD (PRAYER / AZKAR / FRIDAY / UPDATE) ====================
        spiritualBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = glassBg(22, "#F6061F1D", "#BBF59E0B")
            elevation = dp(16).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(316), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val spHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        spTagTv = TextView(this).apply {
            text = "آية وذِكر"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FDE68A"))
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#33F59E0B"))
                cornerRadius = dp(99).toFloat()
            }
        }
        spRefTv = TextView(this).apply {
            text = ""
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        spHead.addView(spTagTv); spHead.addView(spRefTv)

        spBodyTv = TextView(this).apply {
            text = ""
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FEFCE8"))
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(4), dp(4), dp(4), dp(10))
            setOnClickListener {
                if (activeEventUrl.startsWith("http")) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeEventUrl)).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK })
                    } catch (_: Exception) {}
                    dismissSpiritualCard()
                }
            }
        }

        val spBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        spReadBtn = makeChip("✓ قرأتها", "#0F9B6E", "#FFFFFF") {
            dismissSpiritualCard()
        }
        val spNextBtn = makeChip("التالي", "#22FFFFFF", "#F8FAFC") { showRandomZikrCard() }
        val spCopyBtn = makeChip("نسخ", "#22FFFFFF", "#F8FAFC") {
            if (currentZikrText.isNotEmpty()) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("YounisRadioZikr", currentZikrText))
                Toast.makeText(this, "تم نسخ الذِكر إلى الحافظة", Toast.LENGTH_SHORT).show()
            }
        }
        val spCloseBtn = makeChip("✕", "#2CEf4444", "#FECACA") { dismissSpiritualCard() }
        spBtns.addView(spReadBtn); spBtns.addView(spNextBtn); spBtns.addView(spCopyBtn); spBtns.addView(spCloseBtn)

        spiritualBox?.addView(spHead)
        spiritualBox?.addView(spBodyTv)
        spiritualBox?.addView(spBtns)

        rootView?.addView(compactPill)
        rootView?.addView(expandedBox)
        rootView?.addView(spiritualBox)
    }

    private fun formatIntervalLabel(): String {
        val m = intervalOptionsMin[intervalIdx]
        return if (m == 0) "الأذكار: متوقفة" else "ذِكر كل $m د"
    }

    private fun toggleExpand(expand: Boolean) {
        isExpanded = expand
        mainHandler.removeCallbacks(autoHideCardRunnable)
        spiritualBox?.visibility = View.GONE
        compactPill?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedBox?.visibility = if (expand) View.VISIBLE else View.GONE
        safeUpdateLayout()
    }

    private fun dismissSpiritualCard() {
        mainHandler.removeCallbacks(autoHideCardRunnable)
        spiritualBox?.visibility = View.GONE
        activeEventUrl = ""
        if (!isExpanded) compactPill?.visibility = View.VISIBLE
        safeUpdateLayout()
    }

    private fun showRandomZikrCard() {
        if (reminders.isEmpty()) return
        val item = reminders[Random.nextInt(reminders.size)]
        showCard(item.tag, item.ref, item.text, "#BBF59E0B", "", 11_000L)
    }

    private fun showCard(tag: String, ref: String, body: String, borderHex: String, url: String, autoHideMs: Long) {
        activeEventUrl = url
        currentZikrText = body
        spTagTv?.text = tag
        spRefTv?.text = ref
        spBodyTv?.text = body
        spReadBtn?.text = if (url.startsWith("http")) "فتح التحديث" else "✓ قرأتها"
        spReadBtn?.setOnClickListener {
            if (activeEventUrl.startsWith("http")) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeEventUrl)).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }) } catch (_: Exception) {}
            }
            dismissSpiritualCard()
        }
        spiritualBox?.background = glassBg(22, "#F6061F1D", borderHex)
        isExpanded = false
        compactPill?.visibility = View.GONE
        expandedBox?.visibility = View.GONE
        spiritualBox?.visibility = View.VISIBLE
        safeUpdateLayout()

        mainHandler.removeCallbacks(autoHideCardRunnable)
        mainHandler.postDelayed(autoHideCardRunnable, autoHideMs)
    }

    private fun openMainApp() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STATE -> {
                intent.getStringExtra(EXTRA_STATION)?.takeIf { it.isNotBlank() }?.let { txtStation?.text = it }
                intent.getStringExtra(EXTRA_PRAYER)?.takeIf { it.isNotBlank() }?.let { txtPrayer?.text = it }
                isPlaying = intent.getBooleanExtra(EXTRA_PLAYING, false)
                txtSub?.text = if (isPlaying) "بث مباشر شغال الآن" else "متوقف مؤقتاً"
                btnPlayImg?.setImageResource(if (isPlaying) R.drawable.ic_island_pause else R.drawable.ic_island_play)
            }
            ACTION_EVENT -> {
                val kind = intent.getStringExtra(EXTRA_EVENT_KIND) ?: "info"
                val title = intent.getStringExtra(EXTRA_EVENT_TITLE) ?: "يونس راديو"
                val body = intent.getStringExtra(EXTRA_EVENT_BODY) ?: ""
                val url = intent.getStringExtra(EXTRA_EVENT_URL) ?: ""
                val border = when (kind) {
                    "update" -> "#34D399"
                    "friday" -> "#FBBF24"
                    "prayer" -> "#F59E0B"
                    else -> "#38BDF8"
                }
                showCard(title, "يونس راديو", if (body.isNotBlank()) body else title, border, url, 11_000L)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
        rootView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
