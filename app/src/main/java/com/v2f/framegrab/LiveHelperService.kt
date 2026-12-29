package com.v2f.framegrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import java.util.concurrent.ConcurrentHashMap

/**
 * งานประจำของไลฟ์ (เปิดเฉพาะเมื่อมีอะไรให้ทำ)
 *  - เฝ้าคนโปรด: ถาม TikTok เป็นรอบ ๆ ว่าเริ่มไลฟ์หรือยัง → เริ่มอัดให้
 *  - ปุ่มอัดลอยแบบคัดลอกลิงก์เอง (ปิดไว้เป็นค่าเริ่มต้น)
 */
class LiveHelperService : Service() {
    companion object {
        private const val CH = "live_watch"; private const val ID = 43
        const val ACTION_FAV = "live_fav"; const val EXTRA_USER = "user"
        /** เวลาระหว่างรอบ (เปลี่ยนได้ตอนทดสอบ) */
        @Volatile var gapMs = 75_000L
        @Volatile var running = false; private set

        fun watching(c: Context) = Prefs.liveWatch(c) && Prefs.liveFavs(c).isNotEmpty()
        private fun bubbleOn(c: Context) = Prefs.liveCopy(c) && Settings.canDrawOverlays(c)
        /** เปิด/ปิดบริการตามการตั้งค่า */
        fun sync(c: Context) {
            val i = Intent(c, LiveHelperService::class.java)
            try { if (watching(c) || bubbleOn(c)) c.startForegroundService(i) else c.stopService(i) } catch (e: Exception) { }
        }

        // ---------- ไม่อัดซ้ำห้องที่ผู้ใช้กดหยุดเอง / ห้องที่อัดไม่ได้ จนกว่าจะเริ่มไลฟ์รอบใหม่ ----------
        private val tries = ConcurrentHashMap<String, Int>()
        fun skip(user: String?) { if (user != null) tries[user.lowercase()] = 99 }
        fun forget(user: String) { tries.remove(user.lowercase()) }
    }

    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    @Volatile private var stopped = false
    private var wake: PowerManager.WakeLock? = null
    private var bubble: LiveBubble? = null
    private val power by lazy { getSystemService(PowerManager::class.java) }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate(); running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, "เฝ้าคนโปรด", NotificationManager.IMPORTANCE_MIN))
    }

    private fun note(): Notification {
        val f = Prefs.liveFavs(this)
        return Notification.Builder(this, CH).setSmallIcon(android.R.drawable.presence_video_online).setOngoing(true)
            .setContentTitle(if (watching(this)) "เฝ้าคนโปรด ${f.size} คน" else "ปุ่มอัดไลฟ์พร้อมใช้")
            .setContentText(if (watching(this)) f.joinToString(" · ") { "@$it" } else "คัดลอกลิงก์ไลฟ์ แล้วแตะปุ่ม \"อัด\"")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == ACTION_FAV) i.getStringExtra(EXTRA_USER)?.let { u ->
            val f = Prefs.liveFavs(this)
            if (f.size >= Prefs.FAV_MAX) Toast.makeText(this, "เฝ้าได้สูงสุด ${Prefs.FAV_MAX} คน", Toast.LENGTH_LONG).show()
            else { Prefs.setLiveFavs(this, f + u); Prefs.setLiveWatch(this, true); skip(u); Toast.makeText(this, "จะอัดให้เองเมื่อ @$u เริ่มไลฟ์ครั้งหน้า", Toast.LENGTH_LONG).show() }
        }
        try { startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        if (!watching(this) && !bubbleOn(this)) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        if (watching(this)) watch() else { worker?.interrupt(); worker = null; try { wake?.release() } catch (e: Exception) { } }
        main.removeCallbacks(look); main.post(look)
        return START_STICKY
    }

    // ---------- เฝ้า ----------
    private fun watch() {
        val w = wake ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "framegrab:watch").apply { setReferenceCounted(false) }.also { wake = it }
        w.acquire(3600_000L)
        worker?.let { if (it.isAlive) { it.interrupt(); return } }                 // รายชื่อเปลี่ยน: เช็กรอบใหม่ทันที
        worker = Thread {
            var back = 1L
            while (!stopped && worker === Thread.currentThread()) {
                var known = 0; val favs = Prefs.liveFavs(this)
                for (u in favs) {
                    if (stopped) return@Thread
                    val k = u.lowercase()
                    val live = TikTokLive.isLive(u)
                    if (live != null) known++
                    if (live == false) tries.remove(k)
                    val n = tries[k] ?: 0
                    if (live == true && n < 3 && !LiveRecService.has(u) && LiveRecService.recording < (if (Prefs.liveMulti(this)) LiveRecService.MAX else 1)) {
                        tries[k] = n + 1
                        try { LiveRecService.start(this, LiveRecService.ACTION_START, "https://www.tiktok.com/@$u/live", auto = true) } catch (e: Exception) { }
                    }
                    try { Thread.sleep(400) } catch (e: InterruptedException) { }
                }
                // ถามไม่ได้เลยทั้งรอบ (เน็ตหลุด/TikTok ไม่ตอบ) = เว้นช่วงนานขึ้น
                back = if (known > 0 || favs.isEmpty()) 1 else minOf(back * 2, 8)
                try { wake?.acquire(3600_000L) } catch (e: Exception) { }
                try { Thread.sleep(gapMs * back) } catch (e: InterruptedException) { back = 1 }
            }
        }.apply { name = "live-watch"; start() }
    }

    // ---------- ปุ่มลอยแบบคัดลอกลิงก์เอง: โชว์เฉพาะใน TikTok (ถ้าให้สิทธิ์ดูการใช้งานไว้) ----------
    private val look = object : Runnable {
        override fun run() {
            if (stopped) return
            val macro = Prefs.liveMacro(this@LiveHelperService) && HoldService.instance != null       // มีปุ่มกดแทนให้อยู่แล้ว ไม่ซ้อนสองปุ่ม
            val want = bubbleOn(this@LiveHelperService) && !macro && power.isInteractive &&
                (!AppWatch.hasPermission(this@LiveHelperService) || AppWatch.foreground(this@LiveHelperService) in LiveMacro.PKGS)
            if (want) (bubble ?: LiveBubble(this@LiveHelperService, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) { tapped() }.also { bubble = it }).show() else bubble?.hide()
            if (bubbleOn(this@LiveHelperService)) main.postDelayed(this, if (power.isInteractive) 1500 else 5000)
        }
    }
    private fun tapped() {
        val b = bubble ?: return
        b.text = "…"
        // ลิงก์ที่คัดลอกไว้ไม่เกิน 2 นาที
        ClipGrab.read(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, System.currentTimeMillis() - 120_000, 900) { t ->
            if (t == null) { b.text = "อัด"; Toast.makeText(this, "กดแชร์ → คัดลอกลิงก์ ในไลฟ์ก่อน แล้วแตะปุ่มนี้", Toast.LENGTH_LONG).show() }
            else { LiveRecService.start(this, LiveRecService.ACTION_START, t); b.text = "✓"; main.postDelayed({ b.text = "อัด" }, 1500) }
        }
    }

    override fun onDestroy() {
        stopped = true; running = false
        main.removeCallbacksAndMessages(null); worker?.interrupt(); bubble?.hide()
        try { wake?.release() } catch (e: Exception) { }
        super.onDestroy()
    }
}

/** เปิดเครื่องใหม่ / อัปเดตแอป → เฝ้าคนโปรดต่อ */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) LiveHelperService.sync(c) }
}
