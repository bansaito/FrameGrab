package com.example.focuslauncher

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * หน้าต่างโปร่งใสที่แสดงทับแอป เมื่อ
 *  - เปิดแอปที่ทำให้เสียสมาธิจากที่อื่น (Recent, การแจ้งเตือน, ลิงก์)
 *  - ครบ 5 นาทีแล้วแต่ยังเล่นอยู่
 */
class BlockActivity : Activity() {

    companion object {
        const val EXTRA_PKG = "pkg"
        @Volatile var showing = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showing = true
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg }

        FocusDialog.show(
            this, label,
            timeUp = FocusPrefs.graceExpired(this, pkg),
            pkg = pkg,
            onUseFiveMinutes = {
                FocusPrefs.grantGrace(this, pkg)
                finish() // กลับไปที่แอปเดิม
            },
            onOk = {
                // พาออกไปหน้าโฮม
                startActivity(Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                finish()
            }
        )
    }

    override fun onDestroy() {
        showing = false
        super.onDestroy()
    }
}
