package com.v2f.framegrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * อัดไลฟ์เบื้องหลัง: แชร์ลิงก์ไลฟ์ TikTok มาที่ FrameGrab → เก็บสตรีมตรง ๆ (ไม่ใช่อัดหน้าจอ) ปิดจอ/ปิดเสียง/ใช้แอปอื่นได้
 * อัดพร้อมกันได้หลายห้อง (MAX) ห้องละเธรด ดู/สั่งงานทุกห้องจากแจ้งเตือนอันเดียว
 * ระหว่างอัดเขียนไฟล์ดิบลงเครื่องตลอด (แอปถูกปิดกลางคัน = เปิดแอปอีกครั้งแล้วรวมไฟล์ให้) → หยุดแล้วรวมเป็น MP4 ลงแกลเลอรี
 */
class LiveRecService : Service() {
    companion object {
        const val ACTION_START = "live_start"; const val ACTION_STOP = "live_stop"; const val ACTION_RECOVER = "live_recover"
        const val ACTION_PICK = "live_pick"; const val ACTION_LEVEL = "live_level"
        const val EXTRA_TEXT = "text"; const val EXTRA_ROOM = "room"; const val EXTRA_LEVEL = "level"; const val EXTRA_AUTO = "auto"
        /** อัดพร้อมกันได้กี่ห้อง (3 แถวเกือบเต็มความสูงที่ระบบให้แจ้งเตือน) */
        const val MAX = 3
        private const val CH = "live"; private const val CH_DONE = "live_done"
        private const val ID = 41
        private const val PICK_MS = 8000L
        // เลขห้องไม่ซ้ำแม้แอปถูกเปิดใหม่ (ใช้เป็นเลขแจ้งเตือน "เสร็จ" ของห้องนั้นด้วย)
        private val ids = AtomicInteger((System.currentTimeMillis() / 1000 % 1_000_000).toInt() * 10 + 100)

        private val rooms = CopyOnWriteArrayList<Room>()
        val active get() = rooms.isNotEmpty()
        /** จำนวนห้องที่กำลังอัด (ไม่นับที่กำลังรวมไฟล์) */
        val recording get() = rooms.count { it.live }
        /** ผลครั้งล่าสุด (ใช้ตอนทดสอบ) */
        @Volatile var lastResult: List<LiveMux.Out>? = null
        @Volatile var lastError: String? = null
        /** สรุปสถานะห้อง (ใช้ตอนทดสอบ) */
        fun state() = rooms.map { "${it.id}|${it.user}|${it.res}|${it.level}|${it.levels}|thumb=${it.thumb != null}|${it.shown}|${it.line}" }
        fun roomIds() = rooms.map { it.id }
        /** กำลังหาไลฟ์อยู่ (ยังไม่รู้ว่าอัดได้ไหม) */
        val probing get() = rooms.any { it.live && it.beganUp == 0L }
        fun has(user: String) = rooms.any { !it.recover && it.user.equals(user, true) }

        fun root(c: Context) = File(c.filesDir, "live")
        fun hasLeftover(c: Context) = !active && root(c).listFiles()?.any { d -> d.listFiles()?.any { it.name.endsWith(".flv") && it.length() > 100_000 } == true } == true
        fun start(c: Context, action: String, text: String? = null, auto: Boolean = false) =
            c.startForegroundService(Intent(c, LiveRecService::class.java).setAction(action).putExtra(EXTRA_TEXT, text).putExtra(EXTRA_AUTO, auto))
    }

    /** งานหนึ่งห้อง (recover = งานรวมไฟล์ค้าง ไม่นับเป็นห้อง) */
    private class Room(val id: Int, val recover: Boolean, @Volatile var level: Int) {
        lateinit var thread: Thread
        @Volatile var quiet = false              // เฝ้าคนโปรดเริ่มให้: พลาดแล้วไม่ต้องเด้งแจ้ง (จะลองใหม่เอง)
        @Volatile var user: String? = null
        @Volatile var stopping = false
        @Volatile var finishing = false
        @Volatile var conn: TikTokLive.Res? = null
        @Volatile var bytes = 0L                 // รวมทุกไฟล์ดิบของห้องนี้
        @Volatile var beganUp = 0L               // เวลาเริ่ม (elapsedRealtime) 0 = ยังไม่เริ่ม
        @Volatile var line = if (recover) "กำลังรวมไฟล์ที่ค้างจากครั้งก่อน…" else "กำลังหาไลฟ์…"
        @Volatile var levels: List<Int> = listOf(0)
        @Volatile var switching = false
        @Volatile var pickAt = 0L                // กำลังเปิดตัวเลือกคุณภาพ
        @Volatile var res = 0
        @Volatile var thumb: Bitmap? = null
        @Volatile var tail: FlvTail? = null
        val live get() = !recover && !finishing && !stopping
        val shown get() = bytes
        fun cut() { val c = conn; Thread { try { c?.close() } catch (e: Exception) { } }.start() }
    }

    private val main = Handler(Looper.getMainLooper())
    private var lastStart = 0
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var lockedAt = 0L
    private var rate = 0.0; private var rateBytes = 0L; private var rateAt = 0L
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val look = Executors.newSingleThreadScheduledExecutor()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
        nm.createNotificationChannel(NotificationChannel(CH, "กำลังอัดไลฟ์", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "อัดไลฟ์เสร็จ", NotificationManager.IMPORTANCE_DEFAULT))
        look.scheduleWithFixedDelay({ try { tick() } catch (e: Throwable) { } }, 2, 2, java.util.concurrent.TimeUnit.SECONDS)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        lastStart = id
        val room = rooms.firstOrNull { it.id == i?.getIntExtra(EXTRA_ROOM, 0) }
        when (i?.action) {
            ACTION_STOP -> {
                if (i.hasExtra(EXTRA_ROOM)) room?.let { LiveHelperService.skip(it.user); stop(it) } else rooms.forEach { LiveHelperService.skip(it.user); stop(it) }
                if (rooms.isEmpty()) stopSelf(id)
                return START_NOT_STICKY
            }
            ACTION_PICK -> { room?.let { it.pickAt = if (it.pickAt == 0L) SystemClock.elapsedRealtime() else 0; show() }; if (rooms.isEmpty()) stopSelf(id); return START_NOT_STICKY }
            ACTION_LEVEL -> { room?.let { change(it, i.getIntExtra(EXTRA_LEVEL, 0)) }; if (rooms.isEmpty()) stopSelf(id); return START_NOT_STICKY }
        }
        try { startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
        catch (e: Exception) { if (rooms.isEmpty()) stopSelf(); return START_NOT_STICKY }
        val text = i?.getStringExtra(EXTRA_TEXT)
        val start = i?.action == ACTION_START && text != null
        val was = recording
        val full = start && (was >= MAX || was > 0 && !Prefs.liveMulti(this))
        if (rooms.isEmpty()) {
            lastResult = null; lastError = null
            // ไฟล์ค้างจากครั้งก่อน: รวมให้ข้าง ๆ ไม่ให้ไลฟ์ใหม่ต้องรอ
            val old = root(this).listFiles()?.sortedBy { it.name } ?: emptyList()
            if (old.isNotEmpty()) run(Room(ids.incrementAndGet(), true, 0)) { recover(it, old, quiet = start) }
        }
        val auto = i?.getBooleanExtra(EXTRA_AUTO, false) == true
        if (full) { if (!auto) toast("อัดครบแล้ว หยุดสักห้องก่อน") }
        else if (start) { lock(); run(Room(ids.incrementAndGet(), false, Prefs.liveLevel(this))) { it.quiet = auto; record(it, text!!, auto) } }
        if (rooms.isEmpty()) end() else show()
        return START_NOT_STICKY
    }

    private fun run(r: Room, job: (Room) -> Unit) {
        rooms.add(r)
        r.thread = Thread {
            try { job(r) } catch (e: Throwable) {
                if (r.stopping && !r.finishing) return@Thread          // สั่งหยุดก่อนเริ่มอัดได้: ไม่ใช่ความผิดพลาด
                lastError = e.message ?: e.javaClass.simpleName
                if (!r.quiet || r.finishing || (e as? TikTokLive.Fail)?.openWeb != null) doneNote(r.id, "อัดไลฟ์ไม่ได้" + (r.user?.let { " @$it" } ?: ""), lastError!!, null, 0, (e as? TikTokLive.Fail)?.openWeb)
            } finally { main.post { rooms.remove(r); if (rooms.isEmpty()) end() else show() } }
        }.apply { name = "live-${r.id}"; start() }
    }
    private fun end() { unlock(); synchronized(ids) { stopForeground(STOP_FOREGROUND_REMOVE) }; stopSelf(lastStart) }

    private fun stop(r: Room) {
        if (r.stopping || r.recover) return
        r.stopping = true; r.pickAt = 0
        if (!r.finishing) r.line = "กำลังหยุด…"
        show(); r.cut()
        if (!r.finishing) r.thread.interrupt()
    }

    private fun change(r: Room, level: Int) {
        r.pickAt = 0
        if (r.live && level != r.level && level in r.levels) { r.level = level; r.switching = true; r.line = "กำลังเปลี่ยนเป็น${Prefs.LIVE_LEVELS[level]}…"; r.cut(); r.thread.interrupt() }
        show()
    }

    private fun nap(ms: Long) { try { Thread.sleep(ms) } catch (e: InterruptedException) { } }
    private fun toast(s: String) = main.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    // ---------- อัด ----------
    private enum class End { FULL, REFUSED, DROPPED }

    private fun record(r: Room, shared: String, auto: Boolean) {
        var text = shared
        var live = try { TikTokLive.resolve(text) } catch (e: TikTokLive.Fail) {
            val page = e.openWeb ?: throw e
            LiveHelperService.skip(page.substringAfter("/@").substringBefore('/'))
            // ไลฟ์จำกัดอายุที่ผู้ใช้แชร์มาเอง: เปิด Kiwi แล้วรับลิงก์กลับมา (เฝ้าคนโปรด = ไม่เด้งแอปขึ้นมาเอง แค่แจ้ง)
            if (auto || !Prefs.liveKiwi(this) || !KiwiBridge.installed(this)) throw e
            r.user = FrameStore.cleanName(page.substringAfter("/@").substringBefore('/'))
            r.line = "จำกัดอายุ กำลังรับลิงก์จาก Kiwi…"; show()
            text = KiwiBridge.fetch(this, page) { r.stopping } ?: if (r.stopping) return else throw e
            TikTokLive.resolve(text)
        }
        val who = FrameStore.cleanName(live.user)
        if (r.stopping) return
        synchronized(rooms) {
            if (who != null && rooms.any { it !== r && it.live && it.user.equals(who, true) }) { toast("@$who อัดอยู่แล้ว"); return }
            r.user = who
        }
        if (who != null && !auto) { Prefs.addLiveRecent(this, who); LiveHelperService.forget(who) }
        fun levels() { r.levels = live.levels; if (r.level !in r.levels) r.level = if (r.level == 1) 0 else r.levels.last() }
        levels()
        val dir = File(root(this), "${System.currentTimeMillis()}-${r.id}").apply { mkdirs() }
        File(dir, "owner.txt").writeText(who ?: "")
        var n = 0; var q = 0; var fails = 0
        r.beganUp = SystemClock.elapsedRealtime()
        r.line = ""; show()
        var note = ""
        while (!r.stopping) {
            if (r.switching) { r.switching = false; Thread.interrupted(); q = 0; r.res = 0; r.line = ""; show() }
            val f = File(dir, String.format(Locale.US, "%04d.flv", n))
            val before = r.bytes
            r.tail = FlvTail(f)
            val urls = live.urls(r.level)
            val why = try { pull(r, urls[q % urls.size], f) } catch (e: Exception) { End.DROPPED }
            if (f.length() < 1000) f.delete() else n++
            if (why == End.FULL) { note = " · หยุดเองเพราะพื้นที่ใกล้เต็ม"; break }
            if (r.stopping) break
            if (r.switching) continue
            if (r.bytes - before > 500_000) fails = 0 else {
                fails++
                // เซิร์ฟเวอร์ไม่ให้ความคมนี้ = ลองตัวถัดไป / แค่เน็ตหลุด = ลองตัวเดิมก่อน ไม่ลดความคมโดยไม่จำเป็น
                if (why == End.REFUSED || fails % 3 == 0) q++
            }
            if (fails > 12) { if (TikTokLive.isPack(text)) note = " · สัญญาณหลุดนาน ถ้ายังไลฟ์อยู่ ให้ส่งจาก Kiwi ใหม่"; break }
            r.line = "สัญญาณหลุด กำลังต่อใหม่…"; show()
            nap(minOf(1500L * (fails + 1), 15_000L))
            if (r.stopping) break
            if (r.switching) continue
            try { live = TikTokLive.resolve(text, again = true); levels() }
            catch (e: TikTokLive.Fail) { if (e.ended) break }
            catch (e: Exception) { }                                          // เน็ตหลุด: ใช้ลิงก์เดิมลองต่อ
            r.line = ""; show()
        }
        r.tail = null
        if (r.bytes < 100_000) { dir.deleteRecursively(); if (r.stopping) return; throw IllegalStateException("เปิดสตรีมไม่ได้ ไลฟ์อาจจบแล้วหรือถูกจำกัด") }
        finish(r, dir, who, note)
    }

    /** ดึงสตรีมลงไฟล์จนหลุดหรือสั่งหยุด */
    private fun pull(r: Room, url: String, f: File): End {
        var u = url
        for (hop in 0..4) {
            val c = TikTokLive.open(u); r.conn = c
            try {
                if (r.stopping || r.switching) return End.DROPPED
                val loc = c.location
                if (c.code in 300..399 && loc != null) { u = java.net.URL(java.net.URL(u), loc).toString(); continue }
                if (c.code != 200) return End.REFUSED
                f.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var tick = System.currentTimeMillis()
                    while (!r.stopping && !r.switching) {
                        val k = c.body.read(buf); if (k < 0) return if (f.length() < 1000) End.REFUSED else End.DROPPED
                        o.write(buf, 0, k); r.bytes += k
                        val now = System.currentTimeMillis()
                        // ต้องเหลือที่ไว้รวมเป็น MP4 อีกเท่าตัว (ของทุกห้อง)
                        if (now - tick > 5000) { tick = now; if (room() <= 0) return End.FULL }
                    }
                }
                return End.DROPPED
            } finally { r.conn = null; try { c.close() } catch (e: Exception) { } }
        }
        return End.REFUSED
    }
    /** พื้นที่ที่ยังอัดเพิ่มได้ (ไบต์) หลังกันที่ไว้รวมไฟล์ */
    private fun room() = StatFs(filesDir.path).availableBytes - rooms.sumOf { it.bytes } - 300_000_000L

    private fun finish(r: Room, dir: File, who: String?, note: String) {
        r.finishing = true; r.pickAt = 0
        Thread.interrupted()
        val files = dir.listFiles()?.filter { it.name.endsWith(".flv") }?.sortedBy { it.name } ?: emptyList()
        r.line = "กำลังรวมไฟล์…"; show()
        var p = -1
        val out = LiveMux(this, who) { if (it / 5 != p) { p = it / 5; r.line = "กำลังรวมไฟล์… $it%"; show() } }.run(files)
        if (out.isEmpty()) throw IllegalStateException("รวมไฟล์ไม่สำเร็จ ไฟล์ดิบยังอยู่ เปิดแอปอีกครั้งเพื่อลองใหม่")
        dir.deleteRecursively()
        lastResult = out
        val ms = out.sumOf { it.ms }
        doneNote(ids.incrementAndGet(), "อัดไลฟ์เสร็จ ${clock(ms)}", (who?.let { "@$it" } ?: "TikTok") + (if (out.size > 1) " · ${out.size} ไฟล์" else "") + " · อยู่ในแกลเลอรีแล้ว" + note, out.maxByOrNull { it.ms }!!, ms, user = who)
    }

    /** ไฟล์ดิบที่ค้างจากครั้งก่อน (แอปถูกปิดระหว่างอัด) → รวมเป็น MP4 */
    private fun recover(r: Room, dirs: List<File>, quiet: Boolean) {
        for (d in dirs) {
            val ok = d.listFiles()?.any { it.name.endsWith(".flv") && it.length() > 100_000 } == true
            if (!ok) { d.deleteRecursively(); continue }
            val who = try { File(d, "owner.txt").readText().ifEmpty { null } } catch (e: Exception) { null }
            // ลองครบ 3 ครั้งแล้วยังรวมไม่ได้ = ไฟล์เสียจริง ปล่อยทิ้ง
            val tries = File(d, "tries").let { t -> ((if (t.isFile) t.readText().toIntOrNull() else null) ?: 0).also { k -> t.writeText("${k + 1}") } }
            if (tries >= 3) { d.deleteRecursively(); continue }
            r.user = who
            try { finish(r, d, who, " · กู้จากครั้งก่อน") } catch (e: Exception) { if (!quiet) throw e }
        }
    }

    // ---------- ความชัดจริง + ภาพล่าสุด + อัปเดตแจ้งเตือน (ทุก 2 วิ เบา ๆ / ภาพทุก 10 วิ เฉพาะตอนเปิดจอ) ----------
    private var ticks = 0
    private fun tick() {
        ticks++
        val now = SystemClock.elapsedRealtime(); val on = power.isInteractive
        if (rooms.any { it.live } && now - lockedAt > 3600_000L) lock()
        var dirty = false
        for (r in rooms) {
            if (r.pickAt != 0L && now - r.pickAt > PICK_MS) { r.pickAt = 0; dirty = true }
            val t = r.tail ?: continue
            val pic = on && Prefs.liveThumb(this)
            if (r.res != 0 && !(pic && r.thumb == null) && ticks % (if (on) 5 else 30) != 0) continue
            try { t.scan() } catch (e: Exception) { continue }
            t.config?.let { val p = minOf(it.width, it.height); if (p != r.res && r.tail === t) { r.res = p; dirty = true } }
            if (pic) try {
                val d = resources.displayMetrics.density
                t.thumb(this, (36 * d).toInt(), (48 * d).toInt(), 7 * d)?.let { r.thumb = it; dirty = true }
            } catch (e: Throwable) { }
        }
        // ความเร็วรวม ใช้บอกว่าอัดได้อีกกี่ชั่วโมง
        val sum = rooms.filter { it.live }.sumOf { it.bytes }
        if (rateAt == 0L || sum < rateBytes) { rateAt = now; rateBytes = sum }
        else if (now - rateAt > 9000) { val x = (sum - rateBytes) * 1000.0 / (now - rateAt); rate = if (rate == 0.0) x else rate * .7 + x * .3; rateAt = now; rateBytes = sum }
        if (dirty || on && ticks % 3 == 0) show()
    }

    // ---------- แถบแจ้งเตือน ----------
    private fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%02d:%02d", s / 60, s % 60) }
    private fun size(b: Long) = if (b < 1_048_576_000L) String.format(Locale.US, if (b < 10_485_760) "%.1f MB" else "%.0f MB", b / 1_048_576.0) else String.format(Locale.US, "%.2f GB", b / 1_073_741_824.0)

    private fun cmd(r: Room?, k: Int, action: String, level: Int = 0): PendingIntent = PendingIntent.getService(this, (r?.id ?: 0) * 10 + k,
        Intent(this, LiveRecService::class.java).setAction(action).apply { if (r != null) putExtra(EXTRA_ROOM, r.id).putExtra(EXTRA_LEVEL, level) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun note(): Notification {
        val b = Notification.Builder(this, CH).setSmallIcon(android.R.drawable.presence_video_online).setOngoing(true).setOnlyAlertOnce(true)
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        // ห้องที่กำลังอัดก่อน แล้วค่อยงานรวมไฟล์
        val all = rooms.sortedBy { if (it.recover) 2 else if (it.finishing) 1 else 0 }
        val recs = all.filter { it.live && it.beganUp > 0 }
        val one = all.singleOrNull()
        val title = if (recs.size > 1) "กำลังอัด ${recs.size} ไลฟ์" else if (recs.size == 1) "กำลังอัดไลฟ์" else "อัดไลฟ์"
        // แบบย่อ
        if (one != null || all.isEmpty()) {
            b.setContentTitle(title + (one?.user?.let { " @$it" } ?: ""))
                .setContentText(one?.line?.ifEmpty { size(one.shown) + (if (one.res > 0) " · ${one.res}p" else "") } ?: "กำลังเริ่ม…")
            if (one != null && one.live && one.beganUp > 0) b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - one.beganUp))
        } else b.setContentTitle(title).setContentText(all.mapNotNull { it.user?.let { u -> "@$u" } }.distinct().joinToString(" · ") + " · " + size(all.sumOf { it.shown }))
        if (all.isEmpty()) return b.build()
        // แบบกาง
        val v = RemoteViews(packageName, R.layout.live_note)
        v.setTextViewText(R.id.live_title, title)
        v.setViewVisibility(R.id.live_stop_all, if (all.count { it.live } > 1) View.VISIBLE else View.GONE)
        v.setOnClickPendingIntent(R.id.live_stop_all, cmd(null, 1, ACTION_STOP))
        v.removeAllViews(R.id.live_rows)
        for (r in all.take(MAX)) v.addView(R.id.live_rows, row(r))
        val lost = recs.count { it.line.startsWith("สัญญาณ") }
        val hours = if (recs.isNotEmpty() && rate > 1000) room() / (2 * rate) / 3600 else -1.0
        v.setTextViewText(R.id.live_left, when { hours < 0 -> ""; hours >= 1 -> "อัดได้อีกราว ${hours.toInt()} ชม."; else -> "อัดได้อีกราว ${(hours * 60).toInt()} นาที" })
        v.setTextViewText(R.id.live_signal, when { recs.isEmpty() -> ""; lost == 0 -> "สัญญาณปกติ"; recs.size == 1 -> "สัญญาณหลุด"; else -> "สัญญาณหลุด $lost ห้อง" })
        return b.setStyle(Notification.DecoratedCustomViewStyle()).setCustomBigContentView(v).build()
    }

    /** แตะภาพ = เปิดไลฟ์ในแอป TikTok (ไม่มีแอป = เบราว์เซอร์) */
    private val tiktok by lazy { LiveMacro.PKGS.firstOrNull { p -> try { packageManager.getPackageInfo(p, 0); true } catch (e: Exception) { false } } }
    private fun jump(id: Int, user: String): PendingIntent = PendingIntent.getActivity(this, id * 10 + 3,
        Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.tiktok.com/@$user/live")).setPackage(tiktok).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun row(r: Room): RemoteViews {
        val v = RemoteViews(packageName, R.layout.live_row)
        val img = r.thumb.takeIf { Prefs.liveThumb(this) }
        if (img != null) v.setImageViewBitmap(R.id.live_thumb, img)
        if (Prefs.liveJump(this)) r.user?.let { v.setOnClickPendingIntent(R.id.live_thumb, jump(r.id, it)) }
        v.setViewVisibility(R.id.live_thumb, if (img != null) View.VISIBLE else View.GONE)
        val pick = r.pickAt != 0L && r.live && r.levels.size > 1
        v.setViewVisibility(R.id.live_info, if (pick) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.live_pick, if (pick) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.live_stop, if (r.live && !pick) View.VISIBLE else View.GONE)
        v.setOnClickPendingIntent(R.id.live_stop, cmd(r, 2, ACTION_STOP))
        if (pick) {
            for ((k, id) in intArrayOf(R.id.live_q0, R.id.live_q1, R.id.live_q2).withIndex()) {
                v.setViewVisibility(id, if (k in r.levels) View.VISIBLE else View.GONE)
                v.setTextViewText(id, Prefs.LIVE_LEVELS[k])
                v.setInt(id, "setBackgroundResource", if (k == r.level) R.drawable.live_chip_on else R.drawable.live_chip_bg)
                if (k == r.level) v.setTextColor(id, 0xFF1F2328.toInt())
                v.setOnClickPendingIntent(id, cmd(r, 4 + k, ACTION_LEVEL, k))
            }
            return v
        }
        v.setTextViewText(R.id.live_name, r.user?.let { "@$it" } ?: "TikTok")
        val rec = r.live && r.beganUp > 0 && r.line.isEmpty()
        v.setViewVisibility(R.id.live_time, if (rec) View.VISIBLE else View.GONE)
        v.setChronometer(R.id.live_time, r.beganUp, null, rec)
        v.setTextViewText(R.id.live_size, if (rec) " · ${size(r.shown)}" else r.line)
        v.setViewVisibility(R.id.live_res, if (rec) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.live_res, " · " + if (r.res > 0) "${r.res}p" else Prefs.LIVE_LEVELS[r.level])
        if (rec && r.levels.size > 1) v.setOnClickPendingIntent(R.id.live_res, cmd(r, 3, ACTION_PICK))
        return v
    }

    private fun show() { try { synchronized(ids) { if (rooms.isNotEmpty()) nm.notify(ID, note()) } } catch (e: Exception) { } }

    private fun doneNote(id: Int, title: String, text: String, out: LiveMux.Out?, ms: Long, web: String? = null, user: String? = null) {
        val b = Notification.Builder(this, CH_DONE).setSmallIcon(android.R.drawable.presence_video_online).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        // ไลฟ์จำกัดอายุ: พาไปเปิดใน Kiwi (ไม่ใช้ลิงก์ธรรมดา เพราะเครื่องจะเด้งไปแอป TikTok)
        if (web != null) {
            val k = PendingIntent.getActivity(this, id * 10 + 7, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(web)).setPackage("com.kiwibrowser.browser").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.setContentIntent(k).addAction(Notification.Action.Builder(null, "เปิดใน Kiwi", k).build())
        }
        if (out != null) {
            fun pi(k: Int, i: Intent) = PendingIntent.getActivity(this, id * 10 + k, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // ไลฟ์ยาว: เปิดหน้าแตกเฟรมให้เลือกช่วงเอง ไม่แตกทั้งคลิปทันที
            val frames = pi(8, Intent(this, VideoFramesActivity::class.java).setAction(Intent.ACTION_VIEW).setDataAndType(out.uri, "video/mp4").putExtra(VideoFramesActivity.EXTRA_WAIT, ms > 60_000))
            b.setContentIntent(frames)
                .addAction(Notification.Action.Builder(null, "แตกเฟรม", frames).build())
                .addAction(Notification.Action.Builder(null, "เปิดดู", pi(9, Intent(Intent.ACTION_VIEW).setDataAndType(out.uri, "video/mp4"))).build())
            if (user != null && Prefs.liveFavs(this).none { it.equals(user, true) }) b.addAction(Notification.Action.Builder(null, "เฝ้าคนนี้",
                PendingIntent.getForegroundService(this, id * 10 + 6, Intent(this, LiveHelperService::class.java).setAction(LiveHelperService.ACTION_FAV).putExtra(LiveHelperService.EXTRA_USER, user), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
        }
        try { nm.notify(id, b.build()) } catch (e: Exception) { }
    }

    // ---------- กันเครื่องหลับ (ต่ออายุทุกชั่วโมงระหว่างอัด) ----------
    @Suppress("DEPRECATION")
    @Synchronized private fun lock() {
        lockedAt = SystemClock.elapsedRealtime()
        val w = wake ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "framegrab:live").apply { setReferenceCounted(false) }.also { wake = it }
        w.acquire(12 * 3600_000L)
        if (wifi == null) wifi = applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "framegrab:live")?.apply { setReferenceCounted(false) }
        try { wifi?.acquire() } catch (e: Exception) { }
    }
    @Synchronized private fun unlock() { try { wake?.release() } catch (e: Exception) { }; try { wifi?.release() } catch (e: Exception) { } }

    override fun onDestroy() {
        look.shutdownNow()
        for (r in rooms) { r.stopping = true; r.cut() }
        unlock(); super.onDestroy()
    }
}
