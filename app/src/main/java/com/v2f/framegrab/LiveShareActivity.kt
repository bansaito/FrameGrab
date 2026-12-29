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
open class LiveShareActivity : Activity() {
    companion object {
        /** หน้าจอโปร่งใสนี้ยังอยู่ พร้อมเปิด Kiwi ให้ */
        @Volatile var waiting = false; private set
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
    override fun onDestroy() { waiting = false; super.onDestroy() }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { go() }

    protected open fun input(): String? = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { !TikTokLive.isPack(it) }

    private fun go() {
        val t = input()
        var started = false
        val msg = when {
            !TikTokLive.isPack(t) && TikTokLive.linkIn(t) == null -> "ตอนนี้อัดได้เฉพาะไลฟ์ TikTok"
            LiveRecService.recording >= LiveRecService.MAX -> "อัดครบ ${LiveRecService.MAX} ห้องแล้ว หยุดสักห้องก่อน"
            LiveRecService.recording > 0 && !Prefs.liveMulti(this) -> "กำลังอัดไลฟ์อื่นอยู่ หยุดก่อนแล้วแชร์ใหม่"
            else -> { LiveRecService.start(this, LiveRecService.ACTION_START, t); started = true; "เริ่มอัดไลฟ์ หยุดได้ที่แถบแจ้งเตือน" }
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        // ลิงก์ที่แชร์มา: อยู่ต่ออีกครู่จนรู้ว่าอัดได้เลยหรือต้องเปิด Kiwi (จำกัดอายุ) — โปร่งใสและกดทะลุได้
        if (!started || TikTokLive.isPack(t) || !Prefs.liveKiwi(this) || !KiwiBridge.installed(this)) { finish(); return }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        waiting = true
        val h = android.os.Handler(mainLooper); val t0 = System.currentTimeMillis()
        fun step() {
            if (isFinishing || isDestroyed) return
            val u = KiwiBridge.want; val ms = System.currentTimeMillis() - t0
            if (u != null) { KiwiBridge.want = null; try { startActivity(KiwiBridge.intent(u)) } catch (e: Exception) { }; waiting = false; finish() }
            else if (ms > 12_000 || ms > 800 && !LiveRecService.probing) { waiting = false; finish() }
            else h.postDelayed({ step() }, 200)
        }
        step()
    }
}

/** ปลายทางของปุ่ม "อัดด้วย FrameGrab" ในหน้าไลฟ์บน Kiwi: framegrab://live?d=<base64url ของ JSON> */
class LiveOpenActivity : LiveShareActivity() {
    override fun input(): String? = try {
        intent.data?.takeIf { it.scheme == "framegrab" && it.host == "live" }?.getQueryParameter("d")?.takeIf { it.length < 60_000 }
            ?.let { TikTokLive.PACK + String(android.util.Base64.decode(it, android.util.Base64.URL_SAFE), Charsets.UTF_8) }
    } catch (e: Exception) { null }
}
