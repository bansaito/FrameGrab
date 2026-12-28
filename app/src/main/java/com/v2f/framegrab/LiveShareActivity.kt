package com.v2f.framegrab

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/** ปลายทางของปุ่มแชร์: TikTok Live → แชร์ → "อัดไลฟ์ (FrameGrab)" → เริ่มอัดทันที ไม่มีหน้าจอมาบัง */
class LiveShareActivity : Activity() {
    companion object {
        private fun comp(c: Context) = ComponentName(c, "com.v2f.framegrab.LiveShareActivity")
        fun isOn(c: Context) = c.packageManager.getComponentEnabledSetting(comp(c)) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        /** ปิด = หายไปจากรายการแชร์ */
        fun setOn(c: Context, on: Boolean) = c.packageManager.setComponentEnabledSetting(comp(c),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // ขอสิทธิ์แจ้งเตือนก่อน (ต้องใช้ปุ่มหยุดในแถบแจ้งเตือน) — ไม่ให้ก็ยังอัดได้ หยุดได้ในแอป
        if (b == null && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        else if (b == null) go()
    }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { go() }

    private fun go() {
        val t = intent.getStringExtra(Intent.EXTRA_TEXT)
        val msg = when {
            TikTokLive.linkIn(t) == null -> "ตอนนี้อัดได้เฉพาะไลฟ์ TikTok"
            LiveRecService.recording >= LiveRecService.MAX -> "อัดครบ ${LiveRecService.MAX} ห้องแล้ว หยุดสักห้องก่อน"
            LiveRecService.recording > 0 && !Prefs.liveMulti(this) -> "กำลังอัดไลฟ์อื่นอยู่ หยุดก่อนแล้วแชร์ใหม่"
            else -> { LiveRecService.start(this, LiveRecService.ACTION_START, t); "เริ่มอัดไลฟ์ หยุดได้ที่แถบแจ้งเตือน" }
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        finish()
    }
}
