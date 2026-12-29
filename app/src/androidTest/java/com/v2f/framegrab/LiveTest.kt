package com.v2f.framegrab

import android.app.NotificationManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** ทดสอบอัดไลฟ์ด้วยสตรีมจำลอง (ไฟล์สร้างจาก ffmpeg ใน CI) */
@RunWith(AndroidJUnit4::class)
class LiveTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val c: Context get() = ins.targetContext
    // ไม่ปิดบริการช่วยเหลือพิเศษของแอประหว่างทดสอบ
    private val ui get() = ins.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private fun asset(n: String): ByteArray = ins.context.assets.open(n).readBytes()
    private fun file(n: String, cut: Double = 1.0): File { val b = asset(n); return File(c.cacheDir, "t_${System.nanoTime()}.flv").apply { writeBytes(b.copyOf((b.size * cut).toInt())) } }
    private fun sh(cmd: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd)).readBytes().decodeToString()

    @Before fun clean() {
        TikTokLive.open = { throw IOException("no net") }; LiveRecService.root(c).deleteRecursively(); LiveRecService.lastResult = null; LiveRecService.lastError = null
        sh("pm grant com.v2f.framegrab android.permission.POST_NOTIFICATIONS")
    }

    private class Info(val w: Int, val h: Int, val ms: Long, val tracks: List<String>, val v: Int, val a: Int, val keyFirst: Boolean)
    private fun check(u: Uri): Info {
        val r = MediaMetadataRetriever(); r.setDataSource(c, u)
        val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        val f = r.getFrameAtTime(ms * 500, MediaMetadataRetriever.OPTION_CLOSEST); assertNotNull("ถอดภาพกลางคลิปได้", f)
        val e = MediaExtractor(); e.setDataSource(c, u, null)
        val t = (0 until e.trackCount).map { e.getTrackFormat(it).getString("mime")!! }
        val n = IntArray(e.trackCount); for (i in 0 until e.trackCount) e.selectTrack(i)
        var key: Boolean? = null
        while (e.sampleTrackIndex >= 0) { n[e.sampleTrackIndex]++; if (key == null && t[e.sampleTrackIndex].startsWith("video")) key = e.sampleFlags and 1 != 0; e.advance() }
        e.release(); r.release()
        val vi = t.indexOfFirst { it.startsWith("video") }; val ai = t.indexOfFirst { it.startsWith("audio") }
        return Info(f!!.width, f.height, ms, t, n[vi], if (ai >= 0) n[ai] else 0, key == true)
    }

    @Test fun h264_twoConnections_oneFile() {
        val out = LiveMux(c, "tester").run(listOf(file("a.flv"), file("a.flv")))
        assertEquals(1, out.size)
        val i = check(out[0].uri)
        println("h264 ${i.w}x${i.h} ${i.ms}ms ${i.tracks} v=${i.v} a=${i.a}")
        assertEquals(listOf("video/avc", "audio/mp4a-latm"), i.tracks)
        assertEquals(406, i.w); assertEquals(720, i.h); assertTrue("ยาว ${i.ms}", i.ms in 11_500..12_800); assertEquals(360, i.v); assertTrue(i.a > 400); assertTrue(i.keyFirst)
    }
    @Test fun hevc() {
        val i = check(LiveMux(c, null).run(listOf(file("h.flv")))[0].uri)
        assertEquals("video/hevc", i.tracks[0]); assertEquals(406, i.w); assertEquals(720, i.h); assertTrue(i.ms in 5_500..6_500)
    }
    @Test fun sizeChange_newFile() {
        val out = LiveMux(c, "t").run(listOf(file("a.flv"), file("b.flv")))
        assertEquals(2, out.size); assertEquals(406, check(out[0].uri).w); assertEquals(640, check(out[1].uri).w)
    }
    /** ต่อหลายสตรีมเป็นไฟล์เดียวแบบที่ TikTok ส่ง: หัวชุดใหม่โผล่กลางสตรีม */
    private fun glue(vararg n: String) = File(c.cacheDir, "g_${System.nanoTime()}.flv").apply { outputStream().use { o -> n.forEachIndexed { i, x -> val b = asset(x); o.write(b, if (i == 0) 0 else 13, b.size - if (i == 0) 0 else 13) } } }
    private fun frames(u: Uri, at: List<Long>): List<android.graphics.Bitmap> { val l = ArrayList<android.graphics.Bitmap>(); FastExtractor(c, u).run(at) { b, _ -> l.add(b); true }; return l }
    @Test fun adaptive_oneFile() {
        // 406x720 → 320x568 → 406x720 (ตั้งค่าอื่น) → 640x1136 → 406x720
        val out = LiveMux(c, "t").run(listOf(glue("a.flv", "c.flv", "e.flv", "d.flv"), file("a.flv")))
        assertEquals("ต้องเป็นไฟล์เดียว", 1, out.size)
        val i = check(out[0].uri); println("adaptive ${i.w}x${i.h} ${i.ms}ms v=${i.v} a=${i.a} ${i.tracks}")
        assertTrue("ยาว ${i.ms}", i.ms in 28_000..32_000); assertTrue(i.v in 880..900)
        val e = MediaExtractor(); e.setDataSource(c, out[0].uri, null); assertEquals(640, e.getTrackFormat(0).getInteger("width")); e.release()
        // ดูทีละช่วง: ภาพต้องถอดได้และตรงกับช่วงนั้น (สุ่มเลื่อนด้วยตัวอ่านของระบบ + ตัวแตกเฟรมของแอป)
        val r = MediaMetadataRetriever(); r.setDataSource(c, out[0].uri)
        for (s in listOf(26_500L, 3_000, 20_500, 9_000, 15_000)) { val b = r.getFrameAtTime(s * 1000, MediaMetadataRetriever.OPTION_CLOSEST); assertNotNull("เลื่อนไป $s", b); assertTrue("ภาพว่าง $s", spread(b!!) > 60) }
        r.release()
        val f = frames(out[0].uri, (0 until 29).map { it * 1000L + 500 }); assertEquals(29, f.size)
        f.forEachIndexed { k, b -> assertEquals(640, b.width); assertTrue("ภาพว่าง $k", spread(b) > 60) }
    }
    private fun spread(b: android.graphics.Bitmap): Int { var lo = 255; var hi = 0; for (y in 1..9) for (x in 1..9) { val g = android.graphics.Color.green(b.copy(android.graphics.Bitmap.Config.ARGB_8888, false).getPixel(b.width * x / 10, b.height * y / 10)); lo = minOf(lo, g); hi = maxOf(hi, g) }; return hi - lo }
    @Test fun audioChanges_oneFile() {
        // เสียงสเตอริโอ 44.1 → โมโน 48 → สเตอริโอ 44.1 + ความชัดเปลี่ยน
        val out = LiveMux(c, "t").run(listOf(glue("a.flv", "m.flv", "a.flv")))
        assertEquals(1, out.size); val i = check(out[0].uri); println("audio ${i.ms}ms v=${i.v} a=${i.a}")
        assertTrue(i.ms in 17_000..19_000); assertTrue("เสียงครบ ${i.a}", i.a in 740..800)
        // ทุกช่วงต้องมีเสียงจริง
        val e = MediaExtractor(); e.setDataSource(c, out[0].uri, null); val k = (0 until e.trackCount).first { e.getTrackFormat(it).getString("mime")!!.startsWith("audio") }; e.selectTrack(k)
        val d = android.media.MediaCodec.createDecoderByType("audio/mp4a-latm"); d.configure(e.getTrackFormat(k), null, null, 0); d.start()
        val loud = IntArray(20); val inf = android.media.MediaCodec.BufferInfo(); var end = false
        while (true) {
            if (!end) { val x = d.dequeueInputBuffer(5000); if (x >= 0) { val n = e.readSampleData(d.getInputBuffer(x)!!, 0); if (n < 0) { d.queueInputBuffer(x, 0, 0, 0, 4); end = true } else { d.queueInputBuffer(x, 0, n, e.sampleTime, 0); e.advance() } } }
            val o = d.dequeueOutputBuffer(inf, 5000); if (o < 0) continue
            val sb = d.getOutputBuffer(o)!!.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); val s = (inf.presentationTimeUs / 1_000_000).toInt().coerceIn(0, 19)
            while (sb.hasRemaining()) loud[s] = maxOf(loud[s], Math.abs(sb.get().toInt())); d.releaseOutputBuffer(o, false); if (inf.flags and 4 != 0) break
        }
        d.release(); e.release(); println("loud ${loud.toList()}"); for (s in 0..16) assertTrue("เงียบที่ $s", loud[s] > 1000)
    }
    @Test fun truncated() {
        val i = check(LiveMux(c, "t").run(listOf(file("a.flv", 0.55), file("a.flv")))[0].uri)
        assertTrue("ยาว ${i.ms}", i.ms in 7_000..11_000)
    }

    // ---------- ทั้งเส้นทาง: แชร์ลิงก์ → หาไลฟ์ → อัดเบื้องหลัง ปิดจอ → หลุดแล้วต่อใหม่ → หยุด → MP4 ----------
    /** ปล่อยข้อมูลช้า ๆ แบบไลฟ์จริง แล้วค้างรอ (หรือหลุด) */
    private class Slow(private val b: ByteArray, private val secs: Double, private val drop: Boolean) : InputStream() {
        private var o = 0; private val t0 = System.currentTimeMillis(); @Volatile var closed = false
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(d: ByteArray, off: Int, len: Int): Int {
            while (true) {
                if (closed) throw IOException("closed")
                val can = minOf(b.size, (b.size * (System.currentTimeMillis() - t0) / 1000.0 / secs).toInt()) - o
                if (can > 0) { val n = minOf(can, len); System.arraycopy(b, o, d, off, n); o += n; return n }
                if (o >= b.size && drop) throw IOException("reset")
                Thread.sleep(20)
            }
        }
    }
    private var opened = 0
    private var ended = false
    private fun fake(u: String): TikTokLive.Res {
        fun str(s: String) = TikTokLive.Res(200, null, ByteArrayInputStream(s.toByteArray())) {}
        return when {
            u.startsWith("https://vt.tiktok.com/") -> TikTokLive.Res(301, "https://www.tiktok.com/@Some.User/live?x=1", ByteArrayInputStream(ByteArray(0))) {}
            "/api-live/user/room" in u -> {
                assertTrue(u.contains("uniqueId=some.user"))
                val inner = """{"data":{"hd":{"main":{"flv":"https://pull.test/hd.flv"}},"origin":{"main":{"flv":"https://pull.test/bad.flv"}}}}"""
                str(org.json.JSONObject().put("data", org.json.JSONObject().put("user", org.json.JSONObject().put("roomId", "7123456789012345678"))
                    .put("liveRoom", org.json.JSONObject().put("status", if (ended) 4 else 2).put("streamData", org.json.JSONObject().put("pull_data", org.json.JSONObject().put("stream_data", inner))))).toString())
            }
            u.endsWith("bad.flv") -> TikTokLive.Res(403, null, ByteArrayInputStream(ByteArray(0))) {}
            u.endsWith("hd.flv") -> { opened++; val s = Slow(asset("a.flv"), 6.0, drop = opened == 1); TikTokLive.Res(200, null, s) { s.closed = true } }
            else -> TikTokLive.Res(404, null, ByteArrayInputStream(ByteArray(0))) {}
        }
    }
    private fun wait(what: String, sec: Int, f: () -> Boolean) { val t = System.currentTimeMillis(); while (!f()) { if (System.currentTimeMillis() - t > sec * 1000) fail("รอ $what นานเกิน ($sec วิ) err=${LiveRecService.lastError}"); Thread.sleep(100) } }
    private fun share(text: String) = c.startActivity(Intent(Intent.ACTION_SEND).setClassName(c, "com.v2f.framegrab.LiveShareActivity").setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    private fun notes() = c.getSystemService(NotificationManager::class.java).activeNotifications.map { it.notification.extras.getString("android.title") + " | " + it.notification.extras.getString("android.text") }

    @Test fun endToEnd_background_screenOff_reconnect_stop() {
        TikTokLive.open = ::fake
        share("ดูไลฟ์ของ Some User https://vt.tiktok.com/ZSabc123/ บน TikTok")
        wait("เริ่มอัด", 20) { LiveRecService.active && opened >= 1 }
        sh("input keyevent KEYCODE_HOME"); Thread.sleep(500); sh("input keyevent KEYCODE_SLEEP")
        wait("ต่อใหม่หลังหลุด", 40) { opened >= 2 }
        Thread.sleep(5000)
        println("notes(rec): ${notes()}")
        assertTrue(notes().any { it.startsWith("กำลังอัดไลฟ์ @") })
        c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP))
        wait("รวมไฟล์", 30) { !LiveRecService.active }
        sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard")
        val out = LiveRecService.lastResult; assertNotNull(LiveRecService.lastError, out)
        val i = check(out!![0].uri)
        println("e2e ${i.w}x${i.h} ${i.ms}ms v=${i.v} a=${i.a} notes=${notes()}")
        assertTrue("ยาว ${i.ms}", i.ms in 9_000..12_800)
        assertTrue(notes().any { it.startsWith("อัดไลฟ์เสร็จ") })
        assertFalse(LiveRecService.hasLeftover(c))
        val name = c.contentResolver.query(out[0].uri, arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null, null)!!.use { it.moveToFirst(); it.getString(0) }
        println("name $name"); assertTrue(name.contains("ome.") || name.contains("ome_") || name.contains("ome"))
        // ไฟล์เปิดในหน้าแตกเฟรมได้ ไม่แตกเองทันที
        ins.startActivitySync(Intent(c, VideoFramesActivity::class.java).setAction(Intent.ACTION_VIEW).setData(out[0].uri).putExtra(VideoFramesActivity.EXTRA_WAIT, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(5000); shot("frames")
    }
    @Test fun liveEnds_byItself() {
        TikTokLive.open = ::fake
        LiveRecService.start(c, LiveRecService.ACTION_START, "https://www.tiktok.com/@some.user/live")
        wait("เริ่มอัด", 20) { opened >= 1 }; ended = true
        wait("จบเอง", 40) { !LiveRecService.active }
        assertNotNull(LiveRecService.lastError, LiveRecService.lastResult)
    }
    @Test fun killed_thenRecover() {
        val d = File(LiveRecService.root(c), "1").apply { mkdirs() }
        File(d, "owner.txt").writeText("lost"); File(d, "0000.flv").writeBytes(asset("a.flv").let { it.copyOf(it.size * 8 / 10) })
        assertTrue(LiveRecService.hasLeftover(c))
        LiveRecService.start(c, LiveRecService.ACTION_RECOVER)
        wait("กู้ไฟล์", 30) { LiveRecService.lastResult != null && !LiveRecService.active }
        assertFalse(LiveRecService.hasLeftover(c)); assertTrue(check(LiveRecService.lastResult!![0].uri).ms > 3000)
    }
    // ---------- หลายห้อง + เปลี่ยนคุณภาพ + กดจากแถบแจ้งเตือนจริง ----------
    /** ทุกห้อง: origin/hd = a.flv (406x720), sd/ld = b.flv (640x360) */
    private fun many(u: String): TikTokLive.Res {
        fun flv(n: String) = Slow(asset(n), 25.0, false).let { s -> TikTokLive.Res(200, null, s) { s.closed = true } }
        return when {
            "/api-live/user/room" in u -> {
                val inner = """{"data":{"origin":{"main":{"flv":"https://p.test/a.flv"}},"hd":{"main":{"flv":"https://p.test/a.flv?hd"}},"sd":{"main":{"flv":"https://p.test/b.flv"}},"ld":{"main":{"flv":"https://p.test/b.flv?ld"}}}}"""
                val j = org.json.JSONObject().put("data", org.json.JSONObject().put("liveRoom", org.json.JSONObject().put("status", 2).put("streamData", org.json.JSONObject().put("pull_data", org.json.JSONObject().put("stream_data", inner)))))
                TikTokLive.Res(200, null, ByteArrayInputStream(j.toString().toByteArray())) {}
            }
            "a.flv" in u -> flv("a.flv")
            "b.flv" in u -> flv("b.flv")
            else -> TikTokLive.Res(404, null, ByteArrayInputStream(ByteArray(0))) {}
        }
    }
    private fun nodes(): List<android.view.accessibility.AccessibilityNodeInfo> {
        val out = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) { if (n == null) return; out.add(n); for (i in 0 until n.childCount) walk(n.getChild(i)) }
        ui.windows.forEach { walk(it.root) }
        return out
    }
    private fun texts() = nodes().mapNotNull { (it.text ?: it.contentDescription)?.toString() }
    private fun tap(what: String, nth: Int = 0) {
        val l = nodes().filter { (it.text ?: it.contentDescription)?.toString()?.contains(what) == true }
        assertTrue("ไม่เจอ '$what' ใน ${texts()}", l.size > nth)
        val r = android.graphics.Rect(); l[nth].getBoundsInScreen(r)
        println("tap $what $r"); sh("input tap ${minOf(r.centerX(), r.left + 60)} ${r.centerY()}"); Thread.sleep(1200)
    }
    private fun go(n: String) = LiveRecService.start(c, LiveRecService.ACTION_START, "https://www.tiktok.com/@$n/live")

    @Test fun manyRooms_fromShade() {
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        c.getSystemService(NotificationManager::class.java).cancelAll()
        TikTokLive.open = ::many
        sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); sh("input keyevent KEYCODE_HOME")
        go("room.one"); wait("ห้อง 1", 15) { LiveRecService.state().any { "thumb=true" in it } }
        sh("cmd statusbar expand-notifications"); Thread.sleep(2500); shot("note1")
        go("room.two"); go("room.three"); wait("3 ห้อง", 20) { LiveRecService.state().count { "thumb=true" in it } == 3 }
        go("room.four"); Thread.sleep(1500); assertEquals("เกิน 3 ไม่รับ", 3, LiveRecService.recording)
        println("state ${LiveRecService.state()}"); println("notes ${notes()}")
        Thread.sleep(6000); shot("note3"); println("shade ${texts()}")
        for (t in listOf("กำลังอัด 3 ไลฟ์", "@room.one", "@room.two", "@room.three", "หยุดทั้งหมด", "สัญญาณปกติ")) assertTrue("ต้องเห็น $t", texts().any { t in it })
        // แตะตัวเลขความชัดของห้องที่สอง → เลือกประหยัด
        tap("406p", 1); shot("note_pick"); assertTrue(texts().containsAll(listOf("คมสุด", "กลาง", "ประหยัด")))
        tap("ประหยัด"); wait("เปลี่ยนคุณภาพ", 15) { LiveRecService.state().any { "room.two|360|2" in it } }
        Thread.sleep(2500); shot("note_after")
        sh("cmd uimode night yes"); Thread.sleep(3000); shot("note_dark"); sh("cmd uimode night no"); Thread.sleep(2000)
        // หยุดห้องแรกห้องเดียว
        tap("หยุดห้องนี้", 0); wait("เหลือ 2", 30) { LiveRecService.roomIds().size == 2 }
        assertTrue(LiveRecService.state().none { "room.one" in it }); assertNotNull(LiveRecService.lastResult)
        go("room.two"); Thread.sleep(2500); assertEquals("ห้องซ้ำไม่อัดเพิ่ม", 2, LiveRecService.recording)
        // หยุดทั้งหมด
        sh("cmd statusbar expand-notifications"); Thread.sleep(1500); if (texts().none { it == "หยุดทั้งหมด" }) tap("Expand"); shot("note_two"); tap("หยุดทั้งหมด"); wait("จบหมด", 40) { !LiveRecService.active }
        Thread.sleep(1500); val n = notes(); println("done $n"); shot("note_done")
        assertEquals(3, n.count { it.startsWith("อัดไลฟ์เสร็จ") }); assertTrue("ห้องที่เปลี่ยนคุณภาพได้ 2 ไฟล์", n.any { "@room.two · 2 ไฟล์" in it })
        assertFalse(n.any { it.startsWith("กำลังอัด") }); assertNull(LiveRecService.lastError); assertFalse(LiveRecService.hasLeftover(c))
        sh("cmd statusbar collapse")
    }
    @Test fun oneAtATime_whenMultiOff() {
        TikTokLive.open = ::many; Prefs.setLiveMulti(c, false); Prefs.setLiveLevel(c, 2)
        try {
            go("room.a"); wait("อัด", 15) { LiveRecService.state().any { "|360|2" in it } }
            go("room.b"); Thread.sleep(1500); assertEquals(1, LiveRecService.recording)
            c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 30) { !LiveRecService.active }
        } finally { Prefs.setLiveMulti(c, true); Prefs.setLiveLevel(c, 0) }
    }
    @Test fun levels() {
        fun live(vararg t: Int) = TikTokLive.Live("x", t.map { TikTokLive.Stream(it, "u$it") })
        assertEquals(listOf(0), live(0).levels); assertEquals(listOf(0, 2), live(0, 3).levels); assertEquals(listOf(0, 1, 2), live(0, 1, 2, 3, 4).levels)
        val l = live(0, 1, 2, 3, 4)
        assertEquals(listOf("u0", "u1", "u2", "u3", "u4"), l.urls(0)); assertEquals(listOf("u2", "u3", "u4", "u1", "u0"), l.urls(1)); assertEquals("u4", l.urls(2)[0]); assertEquals("u3", live(0, 3).urls(2)[0])
    }
    // ---------- ไลฟ์จำกัดอายุ: ส่งจากเบราว์เซอร์ ----------
    private var gone = false
    private fun restricted(u: String): TikTokLive.Res {
        fun js(s: String) = TikTokLive.Res(200, null, ByteArrayInputStream(s.toByteArray())) {}
        return when {
            "/api-live/user/room" in u -> js("""{"data":{"user":{"roomId":"7300000000000000001"},"liveRoom":{"status":${if (gone) 4 else 2}}}}""")
            "/room/info" in u -> js("""{"status_code":4003110,"data":{}}""")
            "a.flv" in u -> { val s = Slow(asset("a.flv"), 25.0, false); TikTokLive.Res(200, null, s) { s.closed = true } }
            "b.flv" in u -> { val s = Slow(asset("b.flv"), 25.0, false); TikTokLive.Res(200, null, s) { s.closed = true } }
            else -> TikTokLive.Res(404, null, ByteArrayInputStream(ByteArray(0))) {}
        }
    }
    private fun openWeb(json: String) {
        val d = android.util.Base64.encodeToString(json.toByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        // ผ่านระบบจริงแบบที่เบราว์เซอร์ทำ (parseUri + BROWSABLE)
        val i = Intent.parseUri("intent://live?d=$d#Intent;scheme=framegrab;package=com.v2f.framegrab;end", Intent.URI_INTENT_SCHEME).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        assertEquals("com.v2f.framegrab.LiveOpenActivity", c.packageManager.resolveActivity(i, 0)?.activityInfo?.name)
        c.startActivity(i)
    }
    @Test fun restricted_shareThenSendFromBrowser() {
        val nm = c.getSystemService(NotificationManager::class.java); nm.cancelAll(); TikTokLive.open = ::restricted; gone = false
        go("some.user"); wait("แจ้งว่าจำกัดอายุ", 15) { LiveRecService.lastError != null && !LiveRecService.active }
        Thread.sleep(800); val n = nm.activeNotifications.map { it.notification }.first { "อัดไลฟ์ไม่ได้" in it.extras.getString("android.title").orEmpty() }
        assertTrue(n.extras.getString("android.text")!!.contains("Kiwi")); assertEquals("เปิดใน Kiwi", n.actions[0].title)
        openWeb("""{"user":"some.user","s":[{"t":0,"u":"https://pull-f5-sg01.tiktokcdn.com/stage/a.flv?sign=1&x=2"},{"t":3,"u":"https://pull-f5-sg01.tiktokcdn.com/b.flv"}]}""")
        wait("อัด", 20) { LiveRecService.state().any { "some.user|406|0|[0, 2]" in it } }
        Thread.sleep(5000); println("restricted ${LiveRecService.state()}")
        c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 30) { !LiveRecService.active }
        assertNull(LiveRecService.lastError); val i = check(LiveRecService.lastResult!![0].uri); assertEquals(406, i.w); assertTrue("ยาว ${i.ms}", i.ms > 700)
    }
    @Test fun pack_reconnectAndEnd() {
        TikTokLive.open = ::restricted; gone = false
        val p = TikTokLive.PACK + """{"user":"x.y","s":[{"t":0,"u":"https://a.tiktokcdn-us.com/a.flv"}]}"""
        assertEquals("https://a.tiktokcdn-us.com/a.flv", TikTokLive.resolve(p, true).urls(0)[0])
        gone = true; try { TikTokLive.resolve(p, true); fail() } catch (e: TikTokLive.Fail) { assertTrue(e.ended) }
        for (bad in listOf("https://evil.test/a.flv", "https://tiktokcdn.com.evil.test/a.flv", "file:///data/a.flv", "https://tiktokcdn.com@evil.test/a.flv", "https://eviltiktok.com/a.flv"))
            try { TikTokLive.resolve(TikTokLive.PACK + """{"user":"x","s":[{"t":0,"u":"$bad"}]}"""); fail(bad) } catch (e: TikTokLive.Fail) { }
        try { TikTokLive.resolve(TikTokLive.PACK + "zzz"); fail() } catch (e: TikTokLive.Fail) { }
    }
    // ---------- ส่งผ่าน Kiwi เอง ----------
    private fun post(port: Int, body: String): Int = java.net.Socket("127.0.0.1", port).use { k -> val b = body.toByteArray(); k.getOutputStream().apply { write("POST /live HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Type: text/plain\r\nContent-Length: ${b.size}\r\n\r\n".toByteArray()); write(b); flush() }; k.getInputStream().bufferedReader().readLine().split(' ')[1].toInt() }
    @Test fun restricted_autoViaKiwi() {
        TikTokLive.open = ::restricted; gone = false; val codes = ArrayList<Int>(); var url = ""
        sh("cmd network_policy list restrict-background")
        KiwiBridge.opener = { u -> url = u; Thread {
            val (port, key) = Regex("""\?fgrab=(\d+)\.([0-9a-f]{32})$""").find(u)!!.destructured
            val j = """{"user":"some.user","s":[{"t":0,"u":"https://pull-f5-sg01.tiktokcdn.com/a.flv"}]}"""
            Thread.sleep(500); codes.add(post(port.toInt(), "0".repeat(32) + "\n" + j)); codes.add(post(port.toInt(), "$key\n$j")) }.start() }
        try {
            c.startActivity(Intent(Intent.ACTION_SEND).setClassName(c, "com.v2f.framegrab.LiveShareActivity").setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://www.tiktok.com/@some.user/live").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            wait("อัดผ่าน Kiwi", 20) { LiveRecService.state().any { "some.user|406" in it } }
            println("kiwi $url $codes"); assertTrue(url.startsWith("https://www.tiktok.com/@some.user/live?fgrab=")); assertEquals(listOf(403, 200), codes)
            Thread.sleep(1500); assertFalse("หน้าโปร่งใสต้องปิดแล้ว", LiveShareActivity.waiting)
            Thread.sleep(3000); c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 30) { !LiveRecService.active }
            // เฝ้าคนโปรดเจอห้องจำกัดอายุ: ไม่เด้ง Kiwi เอง
            url = ""; LiveRecService.lastError = null; LiveRecService.start(c, LiveRecService.ACTION_START, "https://www.tiktok.com/@some.user/live", auto = true)
            wait("แจ้ง", 15) { LiveRecService.lastError != null && !LiveRecService.active }; assertEquals("", url)
            // กดหยุดระหว่างรอ Kiwi
            LiveRecService.lastError = null; KiwiBridge.opener = { url = it }; go("some.user"); wait("รอ Kiwi", 10) { url != "" }; Thread.sleep(500); println("wait ${LiveRecService.state()}")
            c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("เลิกรอ", 5) { !LiveRecService.active }; assertNull(LiveRecService.lastError)
        } finally { KiwiBridge.opener = null }
    }
    // ---------- เฝ้าคนโปรด ----------
    @Test fun watch_favourites() {
        val on = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        TikTokLive.open = { u -> val who = Regex("uniqueId=([\\w.]+)").find(u)?.groupValues?.get(1)
            if (who != null && on[who] != true) TikTokLive.Res(200, null, ByteArrayInputStream("""{"data":{"liveRoom":{"status":4}}}""".toByteArray())) {} else many(u) }
        LiveHelperService.gapMs = 1200; Prefs.setLiveFavs(c, listOf("Fav.One", "fav.two")); LiveHelperService.sync(c)
        try {
            wait("เริ่มเฝ้า", 8) { LiveHelperService.running }; Thread.sleep(3000); assertEquals(0, LiveRecService.recording); println("watch ${notes()}")
            wait("แจ้งเตือนเฝ้า", 15) { notes().any { "เฝ้าคนโปรด 2 คน" in it } }   // ระบบหน่วงแจ้งเตือนเงียบได้ ~10 วิ
            on["fav.one"] = true; wait("อัดเอง", 15) { LiveRecService.state().any { "|406" in it } }; assertEquals(1, LiveRecService.recording)
            Thread.sleep(3500); assertEquals("ไม่อัดซ้ำ", 1, LiveRecService.recording)
            c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 30) { !LiveRecService.active }
            Thread.sleep(4500); assertEquals("กดหยุดเองแล้วไม่เริ่มใหม่", 0, LiveRecService.recording)
            on["fav.one"] = false; Thread.sleep(3500); on["fav.one"] = true; wait("ไลฟ์รอบใหม่อัดอีก", 15) { LiveRecService.recording == 1 }
            c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 30) { !LiveRecService.active }
        } finally { Prefs.setLiveFavs(c, emptyList()); LiveHelperService.sync(c); LiveHelperService.gapMs = 75_000 }
        wait("เลิกเฝ้า", 8) { !LiveHelperService.running }
    }
    // ---------- ปุ่มอัดลอย ----------
    private fun fake(act: String, user: String = "x", mode: String = "") = sh("am start -W --activity-clear-task -f 0x10008000 -n com.v2f.framegrab.test/com.v2f.fake.$act --es user $user" + (if (mode != "") " --es mode $mode" else ""))
    private fun hasBubble() = nodes().any { it.contentDescription?.toString()?.startsWith("อัดไลฟ์นี้") == true }
    private fun tapBubble() { val n = nodes().first { it.contentDescription?.toString()?.startsWith("อัดไลฟ์นี้") == true }; val r = android.graphics.Rect(); n.getBoundsInScreen(r); sh("input tap ${r.centerX()} ${r.centerY()}") }
    private fun see() { ui.serviceInfo = ui.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS } }
    @Test fun macro_oneTap() {
        TikTokLive.open = ::many; LiveMacro.PKGS.add("com.v2f.framegrab.test"); see(); sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard")
        sh("settings put secure enabled_accessibility_services com.v2f.framegrab/com.v2f.framegrab.HoldService"); sh("settings put secure accessibility_enabled 1")
        try {
            wait("เปิดบริการช่วยเหลือพิเศษ", 15) { HoldService.instance != null }
            fake("FeedActivity"); Thread.sleep(2500); assertFalse("ฟีดธรรมดาไม่มีปุ่ม", hasBubble())
            for ((k, m) in listOf("", "nolabel").withIndex()) {
                fake("LivePlayActivity", "macro.$k", m); wait("ปุ่มโผล่", 10) { hasBubble() }; shot("bubble$k")
                tapBubble(); wait("อัดจากปุ่มเดียว ($m) ${LiveMacro.last}", 20) { LiveRecService.state().any { "macro.$k|" in it && "|406" in it || "macro.$k|360" in it } }
                assertEquals("ok", LiveMacro.last); assertTrue("ต้องไม่กดโดนของขวัญ", texts().none { it == "BAD" })
            }
            Thread.sleep(3000)
            fake("LivePlayActivity", "macro.9", "nocopy"); wait("ปุ่มโผล่", 10) { hasBubble() }; tapBubble(); wait("บอกว่าคัดลอกไม่ได้", 15) { "คัดลอก" in LiveMacro.last }; println("macro fail: ${LiveMacro.last}")
            sh("input keyevent KEYCODE_HOME"); wait("ออกจากไลฟ์ ปุ่มหาย", 8) { !hasBubble() }
            println("macro home1 ${fake("LivePlayActivity", "macro.8").replace('\n', ' ')}"); Thread.sleep(3000); shot("back"); println("macro home2 bubble=${hasBubble()} ${HoldService.instance?.macroState()} act=${sh("dumpsys activity activities").lines().filter { "ResumedActivity" in it }} ${texts().take(12)}")
            wait("กลับเข้าไลฟ์ ปุ่มโผล่", 10) { hasBubble() }; Prefs.setLiveMacro(c, false); HoldService.instance!!.macroLook(); Thread.sleep(2500); println("macro off ${HoldService.instance?.macroState()} ${hasBubble()}"); wait("ปิดแล้วหาย", 8) { !hasBubble() }
        } finally {
            Prefs.setLiveMacro(c, true); sh("settings put secure enabled_accessibility_services null"); LiveMacro.PKGS.remove("com.v2f.framegrab.test")
            c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 40) { !LiveRecService.active }; sh("input keyevent KEYCODE_HOME")
        }
    }
    @Test fun copyBubble_noAccessibility() {
        TikTokLive.open = ::many; see(); sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); sh("appops set com.v2f.framegrab SYSTEM_ALERT_WINDOW allow"); assertFalse("ค่าเริ่มต้นปิด", Prefs.liveCopy(c))
        Prefs.setLiveCopy(c, true); fake("LivePlayActivity", "copy.one"); LiveHelperService.sync(c)
        try {
            wait("ปุ่มโผล่", 10) { hasBubble() }
            val s = nodes().first { it.contentDescription?.toString() == "แชร์ 3" }; s.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); Thread.sleep(1200)
            nodes().first { it.text?.toString() == "คัดลอกลิงก์" }.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); Thread.sleep(800)
            tapBubble(); wait("อัดจากลิงก์ที่คัดลอก", 15) { LiveRecService.state().any { "copy.one|406" in it } }
        } finally { Prefs.setLiveCopy(c, false); LiveHelperService.sync(c); c.startService(Intent(c, LiveRecService::class.java).setAction(LiveRecService.ACTION_STOP)); wait("หยุด", 30) { !LiveRecService.active }; sh("input keyevent KEYCODE_HOME") }
        wait("ปุ่มหาย", 8) { !hasBubble() }
    }
    @Test fun links() {
        TikTokLive.open = ::fake
        fun err(s: String) = try { TikTokLive.resolve(s); "ok" } catch (e: TikTokLive.Fail) { e.message!! }
        assertEquals("ok", err("https://www.tiktok.com/@some.user/live"))
        assertEquals("ลิงก์นี้เป็นคลิป ไม่ใช่ไลฟ์", err("https://www.tiktok.com/@some.user/video/7123456789012345678"))
        assertEquals("ตอนนี้อัดได้เฉพาะไลฟ์ TikTok", err("https://www.instagram.com/x/live"))
        ended = true; assertEquals("@some.user ไม่ได้ไลฟ์อยู่", err("https://www.tiktok.com/@some.user/live"))
    }
    @Test fun shareToggle_and_screens() {
        assertTrue(LiveShareActivity.isOn(c)); LiveShareActivity.setOn(c, false); assertFalse(LiveShareActivity.isOn(c)); LiveShareActivity.setOn(c, true); assertTrue(LiveShareActivity.isOn(c))
        c.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("open_อัดไลฟ์ TikTok", true).commit()
        ins.startActivitySync(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(1500)
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS }
        for (k in 0..14) { if (texts().any { "เพิ่มคนโปรด" in it }) break; sh("input swipe 160 500 160 300 300"); Thread.sleep(500) }
        shot("main"); println("main ${texts()}"); assertTrue(texts().any { "คุณภาพตอนเริ่มอัด: คมสุด" in it })
    }
    private fun shot(n: String) { sh("mkdir -p /sdcard/Download/shots"); sh("screencap -p /sdcard/Download/shots/$n.png") }
}
