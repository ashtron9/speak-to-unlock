package com.example.speaktounlock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/** Watches which app just came to the front. If it is a locked app, shows the read-aloud screen. */
class BlockerService : AccessibilityService() {
    private var lastLaunch = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val prefs = Prefs(this)
        if (pkg !in prefs.lockedApps) return
        if (prefs.isUnlocked()) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunch < 1500) return
        lastLaunch = now

        val intent = Intent(this, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(LockActivity.EXTRA_TARGET, pkg)
        startActivity(intent)
    }

    override fun onInterrupt() {}
}
