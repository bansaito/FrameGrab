package com.v2f.framegrab

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** หน้าแตกเฟรม/ดูภาพแบบส่วนเสริม: ดูตั้งแต่ภาพแรก, กดค้างเลื่อน, แถบเลื่อน, แตกต่อ ⅓ ½ ¾ */
@RunWith(AndroidJUnit4::class)
class ViewTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val c: Context get() = ins.targetContext
    private val ui get() = ins.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private fun sh(s: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(s)).use { it.readBytes().decodeToString() }
    private fun shot(n: String) { sh("mkdir -p /sdcard/Download/shots"); sh("screencap -p /sdcard/Download/shots/$n.png") }
    private fun wait(what: String, sec: Int, f: () -> Boolean) { val e = System.currentTimeMillis() + sec * 1000; while (System.currentTimeMillis() < e) { if (f()) return; Thread.sleep(50) }; fail("รอ $what นานเกิน (${st()} busy=${VideoRun.busy} pos=${VideoRun.pos})") }
    private fun resumed(): android.app.Activity? { var a: android.app.Activity? = null; ins.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).firstOrNull() }; return a }
    private fun viewer() = resumed() as? ViewerActivity
    private fun st() = viewer()?.state()
    private fun idx() = st()!!.substringBefore('/').toInt()
    private fun size() = st()!!.substringAfter('/').toInt()
    private fun nodes(): List<android.view.accessibility.AccessibilityNodeInfo> { val o = ArrayList<android.view.accessibility.AccessibilityNodeInfo>(); fun w(n: android.view.accessibility.AccessibilityNodeInfo?) { if (n == null) return; o.add(n); for (i in 0 until n.childCount) w(n.getChild(i)) }; w(ui.rootInActiveWindow); return o }
    private fun find(t: String) = nodes().firstOrNull { it.isVisibleToUser && ((it.text?.toString() ?: "") == t || it.contentDescription?.toString() == t || it.text?.toString()?.startsWith("$t  ") == true) }
    private fun box(t: String): android.graphics.Rect { val e = System.currentTimeMillis() + 4000; while (true) { find(t)?.let { n -> return android.graphics.Rect().also { n.getBoundsInScreen(it) } }; if (System.currentTimeMillis() > e) throw AssertionError("ไม่เจอ '$t' ใน ${nodes().mapNotNull { it.text ?: it.contentDescription }}"); Thread.sleep(150) } }
    private fun tap(t: String) { val r = box(t); sh("input tap ${r.centerX()} ${r.centerY()}"); Thread.sleep(500) }
    private fun hold(t: String, ms: Int) { val r = box(t); sh("input swipe ${r.centerX()} ${r.centerY()} ${r.centerX()} ${r.centerY()} $ms"); Thread.sleep(400) }
    private fun android.view.View.findArrow(d: Int): android.view.View { val o = ArrayList<android.view.View>(); findViewsWithText(o, if (d < 0) "‹" else "›", android.view.View.FIND_VIEWS_WITH_TEXT); return o.first() }
    private fun files() = FrameStore.list(c, true)

    @Before fun ready() {
        sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); sh("input keyevent KEYCODE_HOME")
        c.getSharedPreferences("framegrab", Context.MODE_PRIVATE)
        Prefs.setVHoldDrag(c, true); Prefs.setVFade(c, false); Prefs.setVLive(c, true); Prefs.setVScrub(c, true); Prefs.setVScrubStill(c, true); Prefs.setVArrowTouch(c, true); Prefs.setVHoldNum(c, true); Prefs.setVHoldSpeed(c, 7); Prefs.setVHoldStep(c, 1); Prefs.setExtractEvery(c, 0.1); Prefs.setNameFromScreen(c, false)
    }
    private fun start(): Int {
        val f = File(c.cacheDir, "v.mp4"); ins.context.assets.open("v.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        c.startActivity(Intent(Intent.ACTION_VIEW).setClass(c, VideoFramesActivity::class.java).setDataAndType(Uri.fromFile(f), "video/mp4").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        wait("หน้าดูภาพ", 25) { viewer() != null && (st()?.substringAfter('/')?.toInt() ?: 0) > 0 }
        return VideoRun.targets.size
    }
    private fun ordered(n: Int) { val l = files(); assertEquals(n, l.size); assertEquals(l.map { it.tMs }, l.map { it.tMs }.sorted().distinct()); l.forEachIndexed { k, f -> assertTrue("ภาพ $k เวลา ${f.tMs} เป้า ${VideoRun.targets[k]}", Math.abs(f.tMs - VideoRun.targets[k]) <= 40) } }

    @Test fun live_hold_scrub() {
        val n = start(); println("view open ${st()} busy=${VideoRun.busy} n=$n"); assertTrue(n in 195..205)
        assertTrue("ต้องเปิดก่อนแตกเสร็จ", VideoRun.busy); assertEquals(0, idx())
        val s0 = size(); wait("ภาพเพิ่มเอง", 20) { size() > s0 + 3 }; assertEquals("ยังอยู่ภาพแรก", 0, idx()); box("เลื่อนดูภาพ"); shot("v_live")
        wait("เสร็จ", 120) { !VideoRun.busy }; wait("ครบ", 5) { size() == files().size }; println("view done ${st()}"); ordered(files().size); assertTrue(files().size >= n - 2)
        // แตะ = ทีละภาพ
        tap("›"); assertEquals(1, idx()); tap("›"); assertEquals(2, idx()); tap("‹"); assertEquals(1, idx())
        // กดค้าง 7 ภาพ/วิ
        val t0 = System.currentTimeMillis(); val a = idx(); hold("›", 2350); val b = idx(); println("view hold $a → $b (${System.currentTimeMillis() - t0} ms)"); assertTrue("ค้าง ~2 วิ ได้ ${b - a}", b - a in 8..19)
        Thread.sleep(600); assertEquals("ปล่อยแล้วหยุด", b, idx())
        // ลากขึ้น = เร็ว 4 เท่า, ลากลง = ถอย
        val r = box("›"); val x = r.centerX(); val y = r.centerY(); val d = c.resources.displayMetrics.density
        sh("input motionevent DOWN $x $y"); Thread.sleep(700); sh("input motionevent MOVE $x ${(y - 100 * d).toInt()}"); val p = idx(); Thread.sleep(1200); shot("v_hold"); val q = idx(); println("view fast $p → $q"); assertTrue("เร็วขึ้น ${q - p}", q - p >= 14)
        sh("input motionevent MOVE $x ${(y + 50 * d).toInt()}"); Thread.sleep(200); val u = idx(); Thread.sleep(1500); val v = idx(); println("view back $u → $v"); assertTrue("ถอย ${v - u}", v < u - 3); sh("input motionevent UP $x ${(y + 50 * d).toInt()}"); Thread.sleep(500)
        assertNotNull("ปุ่มกลับเป็นลูกศร", find("›"))
        // แถบเลื่อน
        viewer()!!.window.decorView.rootWindowInsets.let { w -> println("view insets nav=${w.getInsets(android.view.WindowInsets.Type.navigationBars())} gest=${w.getInsets(android.view.WindowInsets.Type.mandatorySystemGestures())} sys=${w.getInsets(android.view.WindowInsets.Type.systemGestures())}") }
        val s = box("เลื่อนดูภาพ"); println("view bar $s from ${st()}"); sh("input swipe ${s.left + 4} ${s.centerY()} ${s.right - 4} ${s.centerY()} 700"); Thread.sleep(600); println("view scrub ${st()}"); assertTrue(idx() > size() * 0.85)
        // กดค้างที่ภาพ = บันทึก
        sh("input swipe 160 300 160 300 700"); wait("ติ๊กบันทึก", 8) { FrameStore.savedNames(c, true).size == 1 }; Thread.sleep(1)
        // แถบภาพย่อแบบเดิม
        ins.runOnMainSync { Prefs.setVScrub(c, false) }; sh("input keyevent KEYCODE_HOME"); Thread.sleep(800)
        c.startActivity(Intent(c, ViewerActivity::class.java).putExtra(ViewerActivity.EXTRA_VIDEO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); wait("เปิด", 8) { viewer() != null }; Thread.sleep(1200); assertNull(find("เลื่อนดูภาพ"))
    }
    /** ภาพที่จับจากหน้าจอ: แถบเลื่อนแทนภาพย่อ + ปิดแล้วกลับเป็นภาพย่อ */
    @Test fun captured_scrub() {
        FrameStore.clear(c); val bmp = android.graphics.Bitmap.createBitmap(270, 480, android.graphics.Bitmap.Config.ARGB_8888)
        for (k in 0 until 40) { bmp.eraseColor(android.graphics.Color.HSVToColor(floatArrayOf(k * 9f, 0.6f, 0.8f))); FrameStore.save(c, bmp, 's', k * 100L) }
        fun open() { c.startActivity(Intent(c, ViewerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); wait("เปิด", 8) { viewer() != null && st()!!.endsWith("/40") }; Thread.sleep(900) }
        open(); val dv = viewer()!!.window.decorView; val nav = (48 * c.resources.displayMetrics.density).toInt()
        // จำลองแถบปุ่มระบบ ■ ● ◀ สูง 48dp (เครื่องจำลองไม่มี)
        ins.runOnMainSync { dv.dispatchApplyWindowInsets(android.view.WindowInsets.Builder(dv.rootWindowInsets).setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, nav)).build()) }; Thread.sleep(500)
        val s = box("เลื่อนดูภาพ"); println("view nav=$nav full=${dv.height} bar=$s"); assertTrue("แถบปุ่มระบบบังบาร์", s.bottom <= dv.height - nav && s.bottom > dv.height - nav * 2)
        shot("v_saved")
        val y = s.centerY(); val mid = s.left + s.width() * 7 / 10; val dp = c.resources.displayMetrics.density
        fun ev(a: String, x: Int) { sh("input motionevent $a $x $y"); Thread.sleep(120) }
        val ab = dv.findArrow(1); fun al() = dv.findArrow(-1).alpha to ab.alpha
        assertEquals("เปิดมา ไม่เห็นปุ่ม", 0.01f to 0.01f, al()); tap("›"); assertEquals(1, idx()); assertEquals("เห็นฝั่งขวา", 0.01f to 1f, al()); tap("›"); assertEquals(2, idx())
        shot("v_saved"); repeat(2) { sh("input tap ${dv.width / 2} ${dv.height / 3}"); Thread.sleep(900) }; assertEquals("แตะกลาง = หาย", 0.01f to 0.01f, al())
        tap("‹"); assertEquals(1, idx()); assertEquals("เห็นฝั่งซ้าย", 1f to 0.01f, al()); tap("›"); assertEquals(2, idx())
        ev("DOWN", mid); Thread.sleep(900); assertEquals("แตะค้างต้องนิ่ง", 2, idx()); ev("MOVE", (mid + 4 * dp).toInt()); assertEquals("นิ้วสั่น", 2, idx())
        ev("MOVE", (mid + 40 * dp).toInt()); Thread.sleep(300); val r1 = idx(); Thread.sleep(700); assertEquals("หยุดนิ้ว ภาพหยุด", r1, idx()); println("view cap drag 2 → $r1"); assertTrue(r1 in 6..20)
        ev("MOVE", s.left + 2); assertEquals(0, idx()); ev("MOVE", (s.left + 40 * dp).toInt()); Thread.sleep(200); assertTrue("ลากกลับ ${idx()}", idx() > 3); ev("UP", (s.left + 40 * dp).toInt()); val r2 = idx(); Thread.sleep(500); assertEquals(r2, idx())
        assertTrue("ไม่บันทึกเอง", FrameStore.savedNames(c).isEmpty())
        ins.runOnMainSync { Prefs.setVScrubStill(c, false) }; ev("DOWN", s.right - 6); Thread.sleep(200); assertEquals("แบบเดิม แตะ = ไปภาพนั้น", 39, idx()); ev("UP", s.right - 6)
        tap("‹"); val i = idx(); tap("‹"); assertEquals(i - 1, idx())
        ins.runOnMainSync { Prefs.setVScrub(c, false) }; sh("input keyevent KEYCODE_HOME"); Thread.sleep(800)
        open(); assertNull(find("เลื่อนดูภาพ")); shot("v_strip"); FrameStore.clear(c)
    }
    @Test fun parts() {
        val n = start(); tap("เมนู"); shot("v_menu"); tap("⅓"); val third = VideoRun.goal; println("view third goal=$third of $n"); assertTrue(third in n / 3 - 1..n / 3 + 2)
        wait("หยุดที่ ⅓", 60) { !VideoRun.busy }; Thread.sleep(500); ordered(third); assertEquals(third, size())
        tap("เมนู"); tap("½"); wait("เพิ่มถึง ½", 60) { !VideoRun.busy && files().size == VideoRun.goal }; val half = VideoRun.goal; ordered(half); println("view half $half")
        tap("เมนู"); tap("⅓"); Thread.sleep(700); assertFalse("ลดแล้วไม่ต้องแตกใหม่", VideoRun.busy); ordered(third); assertEquals(third, size())
        val p = VideoRun.pos; tap("เมนู"); tap("½"); Thread.sleep(700); assertEquals("เอากลับมา ไม่แตกใหม่", p, VideoRun.pos); ordered(half)
        tap("เมนู"); tap("ทั้งคลิป"); wait("ครบคลิป", 120) { !VideoRun.busy }; Thread.sleep(500); println("view full ${files().size}"); assertTrue(files().size >= n - 2); ordered(files().size)
        // เมนูหมวดย่อย + ตั้งค่า
        tap("เมนู"); tap("กดปุ่ม ‹ › ค้าง"); tap("ลากขึ้น = เร็ว · ลากลง = ถอย"); assertFalse(Prefs.vHoldDrag(c)); shot("v_menu_hold"); Prefs.setVHoldDrag(c, true); tap("เพิ่มความเร็ว (ภาพ/วิ)"); assertEquals(8, Prefs.vHoldSpeed(c)); sh("input keyevent KEYCODE_BACK"); Thread.sleep(400); assertNotNull(viewer())
        tap("เมนู"); tap("บันทึก · แชร์ · ลบ"); val k = files().size; tap("ลบภาพนี้"); assertEquals(k - 1, files().size); assertEquals(k - 1, size())
    }
    @Test fun waitForAll_whenLiveOff_andFade() {
        Prefs.setVLive(c, false); Prefs.setExtractEvery(c, 0.5); Prefs.setVFade(c, true)
        start(); assertFalse("ต้องรอแตกเสร็จ", VideoRun.busy); wait("จาง", 6) { Thread.sleep(300); find("เมนู") == null }; shot("v_faded")
        sh("input tap 160 300"); Thread.sleep(500); assertNotNull("แตะแล้วแถบกลับมา", find("เมนู"))
        sh("input keyevent KEYCODE_BACK"); Thread.sleep(1500); assertTrue(resumed() is VideoFramesActivity)
    }
}
