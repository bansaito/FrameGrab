package com.v2f.framegrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.os.StatFs
import java.io.File
import java.util.Locale

/**
 * อัดไลฟ์เบื้องหลัง: แชร์ลิงก์ไลฟ์ TikTok มาที่ FrameGrab → เก็บสตรีมตรง ๆ (ไม่ใช่อัดหน้าจอ) ปิดจอ/ปิดเสียง/ใช้แอปอื่นได้
 * ระหว่างอัดเขียนไฟล์ดิบลงเครื่องตลอด (แอปถูกปิดกลางคัน = เปิดแอปอีกครั้งแล้วรวมไฟล์ให้) → หยุดแล้วรวมเป็น MP4 ลงแกลเลอรี
 */
class LiveRecService : Service() {
    companion object {
        const val ACTION_START = "live_start"; const val ACTION_STOP = "live_stop"; const val ACTION_RECOVER = "live_recover"
        const val EXTRA_TEXT = "text"
        private const val CH = "live"; private const val CH_DONE = "live_done"
        private const val ID = 41; private const val ID_DONE = 42
        @Volatile var active = false; private set
        /** ผลครั้งล่าสุด (ใช้ตอนทดสอบ) */
        @Volatile var lastResult: List<LiveMux.Out>? = null
        @Volatile var lastError: String? = null

        fun root(c: Context) = File(c.filesDir, "live")
        fun hasLeftover(c: Context) = !active && root(c).listFiles()?.any { d -> d.listFiles()?.any { it.name.endsWith(".flv") && it.length() > 100_000 } == true } == true
        fun start(c: Context, action: String, text: String? = null) =
            c.startForegroundService(Intent(c, LiveRecService::class.java).setAction(action).putExtra(EXTRA_TEXT, text))
    }

    private var worker: Thread? = null
    @Volatile private var stopping = false
    @Volatile private var conn: TikTokLive.Res? = null
    @Volatile private var bytes = 0L
    @Volatile private var began = 0L
    @Volatile private var line = "กำลังหาไลฟ์…"
    private var user: String? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
        nm.createNotificationChannel(NotificationChannel(CH, "กำลังอัดไลฟ์", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "อัดไลฟ์เสร็จ", NotificationManager.IMPORTANCE_DEFAULT))
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == ACTION_STOP) { if (worker == null) stopSelf() else stop(); return START_NOT_STICKY }
        try { startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
        catch (e: Exception) { if (worker == null) stopSelf(); return START_NOT_STICKY }
        if (worker != null) return START_NOT_STICKY            // อัดอยู่แล้ว: ทีละไลฟ์
        val text = i?.getStringExtra(EXTRA_TEXT)
        if (i?.action == ACTION_START && text == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        active = true; stopping = false; lastResult = null; lastError = null
        nm.cancel(ID_DONE)
        lock()
        worker = Thread {
            try {
                if (i?.action != ACTION_RECOVER) { recover(quiet = true); record(text!!) } else recover(quiet = false)
            } catch (e: Throwable) {
                lastError = e.message ?: e.javaClass.simpleName
                doneNote("อัดไลฟ์ไม่ได้", lastError!!, null, 0)
            } finally {
                active = false; worker = null; unlock()
                stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            }
        }.apply { name = "live-rec"; start() }
        return START_NOT_STICKY
    }

    private fun stop() {
        if (stopping) return
        stopping = true; line = "กำลังหยุด…"; show()
        Thread { try { conn?.close() } catch (e: Exception) { } }.start()
        worker?.interrupt()
    }

    private fun nap(ms: Long) { try { Thread.sleep(ms) } catch (e: InterruptedException) { } }

    // ---------- อัด ----------
    private fun record(text: String) {
        var live = TikTokLive.resolve(text)
        user = FrameStore.cleanName(live.user)
        val dir = File(root(this), System.currentTimeMillis().toString()).apply { mkdirs() }
        File(dir, "owner.txt").writeText(user ?: "")
        var n = 0; var q = 0; var fails = 0
        began = System.currentTimeMillis()
        line = ""; show()
        var note = ""
        while (!stopping) {
            val f = File(dir, String.format(Locale.US, "%04d.flv", n))
            val before = bytes
            val full = try { pull(live.urls[q % live.urls.size], f) } catch (e: Exception) { false }
            if (f.length() < 1000) f.delete() else n++
            if (full) { note = " · หยุดเองเพราะพื้นที่ใกล้เต็ม"; break }
            if (stopping) break
            // หลุด: ได้ภาพมาพอควร = นับใหม่ / ไม่ได้เลย = ลองความคมถัดไป
            if (bytes - before > 500_000) fails = 0 else { fails++; q++ }
            if (fails > 12) break
            line = "สัญญาณหลุด กำลังต่อใหม่…"; show()
            nap(minOf(1500L * (fails + 1), 15_000L))
            if (stopping) break
            try { live = TikTokLive.resolve(text) }
            catch (e: TikTokLive.Fail) { if (e.ended) break }
            catch (e: Exception) { }                                          // เน็ตหลุด: ใช้ลิงก์เดิมลองต่อ
            line = ""; show()
        }
        if (stopping && bytes < 100_000) { dir.deleteRecursively(); return }
        if (bytes < 100_000) { dir.deleteRecursively(); throw IllegalStateException("เปิดสตรีมไม่ได้ ไลฟ์อาจจบแล้วหรือถูกจำกัด") }
        finish(dir, user, note)
    }

    /** ดึงสตรีมลงไฟล์จนหลุดหรือสั่งหยุด — คืน true = พื้นที่ใกล้เต็ม */
    private fun pull(url: String, f: File): Boolean {
        var u = url
        for (hop in 0..4) {
            val r = TikTokLive.open(u); conn = r
            try {
                val loc = r.location
                if (r.code in 300..399 && loc != null) { u = java.net.URL(java.net.URL(u), loc).toString(); continue }
                if (r.code != 200) return false
                f.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var tick = System.currentTimeMillis()
                    while (!stopping) {
                        val k = r.body.read(buf); if (k < 0) return false
                        o.write(buf, 0, k); bytes += k
                        val now = System.currentTimeMillis()
                        if (now - tick > 5000) {
                            tick = now; show()
                            // ต้องเหลือที่ไว้รวมเป็น MP4 อีกเท่าตัว
                            if (StatFs(filesDir.path).availableBytes < bytes + 300_000_000L) return true
                        }
                    }
                }
                return false
            } finally { conn = null; try { r.close() } catch (e: Exception) { } }
        }
        return false
    }

    private fun finish(dir: File, who: String?, note: String) {
        Thread.interrupted()
        val files = dir.listFiles()?.filter { it.name.endsWith(".flv") }?.sortedBy { it.name } ?: emptyList()
        line = "กำลังรวมไฟล์…"; began = 0; show()
        var p = -1
        val out = LiveMux(this, who) { if (it / 5 != p) { p = it / 5; line = "กำลังรวมไฟล์… $it%"; show() } }.run(files)
        if (out.isEmpty()) throw IllegalStateException("รวมไฟล์ไม่สำเร็จ ไฟล์ดิบยังอยู่ เปิดแอปอีกครั้งเพื่อลองใหม่")
        dir.deleteRecursively()
        lastResult = out
        val ms = out.sumOf { it.ms }
        doneNote("อัดไลฟ์เสร็จ ${clock(ms)}", (who?.let { "@$it" } ?: "TikTok") + (if (out.size > 1) " · ${out.size} ไฟล์" else "") + " · อยู่ในแกลเลอรีแล้ว" + note, out.maxByOrNull { it.ms }!!, ms)
    }

    /** ไฟล์ดิบที่ค้างจากครั้งก่อน (แอปถูกปิดระหว่างอัด) → รวมเป็น MP4 */
    private fun recover(quiet: Boolean) {
        for (d in root(this).listFiles()?.sortedBy { it.name } ?: return) {
            val ok = d.listFiles()?.any { it.name.endsWith(".flv") && it.length() > 100_000 } == true
            if (!ok) { d.deleteRecursively(); continue }
            val who = try { File(d, "owner.txt").readText().ifEmpty { null } } catch (e: Exception) { null }
            // ลองครบ 3 ครั้งแล้วยังรวมไม่ได้ = ไฟล์เสียจริง ปล่อยทิ้ง
            val tries = File(d, "tries").let { t -> ((if (t.isFile) t.readText().toIntOrNull() else null) ?: 0).also { k -> t.writeText("${k + 1}") } }
            if (tries >= 3) { d.deleteRecursively(); continue }
            try { finish(d, who, " · กู้จากครั้งก่อน") } catch (e: Exception) { if (!quiet) throw e }
        }
    }

    // ---------- แถบแจ้งเตือน ----------
    private fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%02d:%02d", s / 60, s % 60) }

    private fun note(): Notification {
        val b = Notification.Builder(this, CH).setSmallIcon(android.R.drawable.presence_video_online).setOngoing(true).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior2()
        val rec = began > 0
        b.setContentTitle(if (rec) "กำลังอัดไลฟ์" + (user?.let { " @$it" } ?: "") else "อัดไลฟ์")
            .setContentText(line.ifEmpty { "${bytes / 1_048_576} MB · ปิดจอหรือใช้แอปอื่นได้" })
        if (rec) b.setUsesChronometer(true).setWhen(began).setShowWhen(true)
        if (!stopping && (rec || line.startsWith("กำลังหา"))) b.addAction(Notification.Action.Builder(null, "หยุด",
            PendingIntent.getService(this, 1, Intent(this, LiveRecService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)).build())
        return b.build()
    }
    private fun Notification.Builder.setForegroundServiceBehavior2() = apply { if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
    private fun show() { try { nm.notify(ID, note()) } catch (e: Exception) { } }

    private fun doneNote(title: String, text: String, out: LiveMux.Out?, ms: Long) {
        val b = Notification.Builder(this, CH_DONE).setSmallIcon(android.R.drawable.presence_video_online).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        if (out != null) {
            fun pi(code: Int, i: Intent) = PendingIntent.getActivity(this, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // ไลฟ์ยาว: เปิดหน้าแตกเฟรมให้เลือกช่วงเอง ไม่แตกทั้งคลิปทันที
            val frames = pi(2, Intent(this, VideoFramesActivity::class.java).setAction(Intent.ACTION_VIEW).setDataAndType(out.uri, "video/mp4").putExtra(VideoFramesActivity.EXTRA_WAIT, ms > 60_000))
            b.setContentIntent(frames)
                .addAction(Notification.Action.Builder(null, "แตกเฟรม", frames).build())
                .addAction(Notification.Action.Builder(null, "เปิดดู", pi(3, Intent(Intent.ACTION_VIEW).setDataAndType(out.uri, "video/mp4"))).build())
        }
        try { nm.notify(ID_DONE, b.build()) } catch (e: Exception) { }
    }

    // ---------- กันเครื่องหลับ ----------
    @Suppress("DEPRECATION")
    private fun lock() {
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "framegrab:live").apply { setReferenceCounted(false); acquire(12 * 3600_000L) }
        wifi = applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "framegrab:live")?.apply { setReferenceCounted(false); try { acquire() } catch (e: Exception) { } }
    }
    private fun unlock() { try { wake?.release() } catch (e: Exception) { }; try { wifi?.release() } catch (e: Exception) { } }

    override fun onDestroy() { stopping = true; try { conn?.close() } catch (e: Exception) { }; super.onDestroy() }
}
