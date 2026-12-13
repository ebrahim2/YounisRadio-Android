package com.younis.radio

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class MediaAutoResumeListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var resumeRunnable: Runnable? = null
    private val socialMediaPkgs = setOf(
        "com.facebook.katana",
        "com.facebook.lite",
        "com.instagram.android",
        "com.twitter.android",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.google.android.youtube"
    )
    private val chatPkgs = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

        // Forward incoming WhatsApp/Telegram alerts briefly to Floating Dynamic Island if active
        if (chatPkgs.contains(pkg) && title.isNotEmpty() && text.isNotEmpty()) {
            DynamicIslandService.activeInstance?.showTempNotification(title, text)
        }

        // Cancel pending resume if another social video notification appears
        if (socialMediaPkgs.contains(pkg)) {
            resumeRunnable?.let { handler.removeCallbacks(it) }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (!socialMediaPkgs.contains(pkg)) return

        val prefs = getSharedPreferences("younis_car_prefs", Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("auto_resume_social", false)
        if (!enabled || RadioAudioService.currentUrl.isBlank() || RadioAudioService.isPlayingNow) return

        resumeRunnable?.let { handler.removeCallbacks(it) }
        val job = Runnable {
            if (!RadioAudioService.isPlayingNow && RadioAudioService.currentUrl.isNotBlank()) {
                try {
                    startService(Intent(this, RadioAudioService::class.java).setAction(RadioAudioService.ACT_RESUME))
                } catch (_: Exception) {}
            }
        }
        resumeRunnable = job
        handler.postDelayed(job, 2400L)
    }
}
