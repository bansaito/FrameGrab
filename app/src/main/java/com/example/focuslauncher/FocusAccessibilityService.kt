package com.example.focuslauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * รู้ว่าแอปไหนอยู่หน้าจอ (ไม่อ่านเนื้อหา) เพื่อ
 * 1) ถามก่อน เมื่อเปิดแอปที่ทำให้เสียสมาธิจากช่องทางอื่น (เฉพาะตอนเปิดแอปจริง)
 * 2) พากลับหน้าโฮมเมื่อครบ 5 นาที (ตัวจับเวลาทำได้แค่นี้ ไม่เด้งถามเอง)
 */
class FocusAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null
    private var quietUntil = 0L
    private var homePackages: Set<String> = emptySet()

    private val ticker = object : Runnable {
        override fun run() {
            FocusPrefs.clearExpiredPauses(this@FocusAccessibilityService)
            val timeUp = currentPkg?.let { checkTimeUp(it) } ?: false
            // เพิ่งหมดเวลา: รอให้ถึงหน้าโฮมก่อนค่อยคืนสี ภาพสุดท้ายในแอปจะได้เป็นขาวดำ
            if (!timeUp) GrayMode.refresh(this@FocusAccessibilityService) // เข้า/ออกช่วงเวลาจอเทา
            handler.postDelayed(this, GrayMode.nextCheckMs(this@FocusAccessibilityService, currentPkg))
        }
    }

    override fun onServiceConnected() {
        homePackages = loadHomePackages()
        handler.post(ticker)
    }

    /** หน้าโฮมทุกตัวที่ติดตั้งในเครื่อง (Microsoft Launcher, One UI, Xiaomi ฯลฯ) */
    private fun loadHomePackages(): Set<String> =
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        ).map { it.activityInfo.packageName }.toSet()

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        if (pkg in homePackages) { currentPkg = null; GrayMode.onForeground(this, null); return } // กลับหน้าโฮมแล้ว = เลิกใช้
        if (pkg == packageName) { currentPkg = pkg; return }
        // ข้ามแผงแจ้งเตือน/คีย์บอร์ด และหน้าต่างระบบที่ไม่มีไอคอนแอป
        if (packageManager.getLaunchIntentForPackage(pkg) == null) return

        val changed = pkg != currentPkg
        currentPkg = pkg
        if (pkg != GrayMode.currentPkg(this)) GrayMode.onForeground(this, pkg) // จอเทาเฉพาะแอป
        if (changed) onAppOpened(pkg)
    }

    /** เปิดแอปจริง: ถามก่อนถ้าอยู่ในโหมดโฟกัส */
    private fun onAppOpened(pkg: String) {
        if (System.currentTimeMillis() < quietUntil || BlockActivity.showing) return
        if (!FocusPrefs.isBlocked(this, pkg)) return
        if (checkTimeUp(pkg)) return
        if (FocusPrefs.graceUntil(this, pkg) > 0) FocusPrefs.clearGrace(this, pkg)
        startActivity(Intent(this, BlockActivity::class.java).apply {
            putExtra(BlockActivity.EXTRA_PKG, pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        })
    }

    /** เพิ่งครบ 5 นาทีขณะใช้อยู่ → พากลับหน้าโฮม (คืนค่า true ถ้าพากลับแล้ว) */
    private fun checkTimeUp(pkg: String): Boolean {
        if (pkg == packageName || pkg in homePackages) return false
        if (!FocusPrefs.isBlocked(this, pkg)) return false
        val until = FocusPrefs.graceUntil(this, pkg)
        if (until <= 0) return false
        FocusPrefs.clearGrace(this, pkg) // ไอคอนกลับเป็นสีเทา
        if (System.currentTimeMillis() - until > 60_000) return false // หมดเวลานานแล้ว ไม่ได้ใช้อยู่

        currentPkg = null
        // พัก 3 วินาที กันเด้งช่วงเปลี่ยนหน้าจอ (ปิดได้ในหน้าตั้งค่า)
        quietUntil = if (FocusPrefs.quietAfterHome(this)) System.currentTimeMillis() + 3_000 else 0L
        performGlobalAction(GLOBAL_ACTION_HOME)
        if (FocusPrefs.timeUpToast(this)) {
            val t = Toast.makeText(this, "หมดเวลา", Toast.LENGTH_SHORT)
            t.show(); handler.postDelayed({ t.cancel() }, 1_000)
        }
        return true
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        GrayMode.applyGray(this, false) // ปิดการตรวจจับแล้ว อย่าให้จอค้างเป็นสีเทา
        super.onDestroy()
    }
}
