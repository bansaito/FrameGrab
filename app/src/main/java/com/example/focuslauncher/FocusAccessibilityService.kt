package com.example.focuslauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * รู้ว่าแอปไหนอยู่หน้าจอ (ไม่อ่านเนื้อหา) เพื่อ
 * 1) เตือนเมื่อเปิดแอปที่ทำให้เสียสมาธิจากช่องทางอื่นที่ไม่ใช่หน้าโฮม
 * 2) เตือนอีกครั้งเมื่อครบ 5 นาที
 */
class FocusAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            currentPkg?.let { checkAndBlock(it) }
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onServiceConnected() {
        handler.post(ticker)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        // ข้ามแผงแจ้งเตือน/คีย์บอร์ด และหน้าต่างระบบอื่นๆ ที่ไม่มีไอคอนแอป
        if (pkg != packageName && packageManager.getLaunchIntentForPackage(pkg) == null) return

        currentPkg = pkg
        checkAndBlock(pkg)
    }

    private fun checkAndBlock(pkg: String) {
        if (pkg == packageName || BlockActivity.showing) return
        if (!FocusPrefs.isBlocked(this, pkg)) return

        val until = FocusPrefs.graceUntil(this, pkg)
        if (until > 0) {
            FocusPrefs.clearGrace(this, pkg) // ไอคอนกลับเป็นสีเทา
            if (System.currentTimeMillis() - until < 60_000) {
                // เพิ่งครบ 5 นาทีขณะใช้งานอยู่: พากลับหน้าโฮมเลย
                performGlobalAction(GLOBAL_ACTION_HOME)
                android.widget.Toast.makeText(this, "ครบ 5 นาทีแล้ว กลับไปโฟกัสกัน", android.widget.Toast.LENGTH_LONG).show()
                return
            }
        }
        startActivity(Intent(this, BlockActivity::class.java).apply {
            putExtra(BlockActivity.EXTRA_PKG, pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        })
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }
}
