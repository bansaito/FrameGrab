package com.v2f.ankirounds

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ขั้นตอนกดแทนใน AnkiDroid (ทำงานบนเธรดแยก ห้ามเรียกจาก main thread)
 *   1. เปิดหน้ารายการ deck
 *   2. กดค้างที่ชื่อ deck → เลือกเมนู Deck options
 *   3. หาช่องถัดจากข้อความ "Maximum reviews/day" → ใส่ตัวเลข
 *   4. กด Save
 * หาทุกอย่างจากข้อความบนจอ (ไม่ใช้ตำแหน่งตายตัว) และบันทึก log ทุกขั้น
 */
class Automator(private val svc: AccessibilityService, private val prefs: Prefs) {

    class StepFailed(msg: String) : Exception(msg)

    private val log = StringBuilder()
    val diag = Diag()
    private var lastLogAt = 0L

    fun log(s: String) {
        val now = System.currentTimeMillis()
        val t = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(now))
        val d = if (lastLogAt == 0L) "" else String.format(" +%5d", now - lastLogAt)
        lastLogAt = now
        log.append(t).append(d).append("  ").append(s).append('\n')
    }

    fun logText(): String = log.toString()

    /** ตั้งค่า Maximum reviews/day ของแต่ละ deck  คืนข้อความผลลัพธ์ */
    /**
     * @param shortcutDeck deck ที่กำลังเปิดหน้า Congratulations อยู่ (ถ้ามี) — ใช้ไอคอน ⚙ มุมขวาบนเป็นทางลัด
     */
    fun apply(targets: List<Pair<String, Int>>, shortcutDeck: String? = null) {
        if (prefs.featDiag) try { log.append(Diag.device(svc, prefs)) } catch (_: Exception) {}
        log("เริ่ม: " + targets.joinToString { "${it.first}=${it.second}" })
        try {
            for ((name, value) in targets) {
                if (shortcutDeck != null && name == shortcutDeck && tryShortcut(name, value)) continue
                setDeckLimit(name, value)
            }
            openDeckList()
            diag.stage("กลับหน้ารายการ deck (จบ)")
            log("เสร็จ ✓")
        } finally {
            if (prefs.featDiag) log.append(diag.summary())
        }
    }

    private val congratsWords = listOf("congratulations", "ยินดีด้วย", "custom study", "เรียนแบบกำหนดเอง")

    /** อยู่หน้า Congratulations ของ deck นี้ → แตะ ⚙ (Deck options) แล้วแก้ค่าเลย ไม่ต้องหาในรายการ */
    private fun tryShortcut(deckName: String, value: Int): Boolean {
        if (findNode { containsAny(it, congratsWords) } == null) return false
        val menuLabels = split(prefs.menuLabels)
        val gear = findNode { n ->
            n.packageName?.toString() == Prefs.ANKI_PKG && (exactAny(n, menuLabels) ||
                (n.viewIdResourceName ?: "").contains("deck_options", ignoreCase = true))
        }
        if (gear == null) {
            log("หน้า Congratulations: ไม่เจอไอคอน ⚙ → ใช้ทางปกติ")
            return false
        }
        log("— deck \"$deckName\" → $value (ทางลัด ⚙ จากหน้า Congratulations)")
        click(gear)
        return try {
            editOpenOptions(value)
            true
        } catch (e: StepFailed) {
            log("ทางลัดไม่สำเร็จ → ใช้ทางปกติ")
            false
        }
    }

    // ------------------------------------------------------------------ steps

    private fun setDeckLimit(deckName: String, value: Int) {
        log("— deck \"$deckName\" → $value")
        diag.stage("ก่อนเริ่ม deck $deckName")
        openDeckList(deckName)
        diag.stage("[$deckName] เปิดหน้ารายการ deck")

        val deck = findDeckInList(deckName)
            ?: fail("ไม่เจอ deck \"$deckName\" ในรายการ (ถ้าเป็น deck ย่อย ให้กางกลุ่มใน AnkiDroid ก่อน)")
        diag.stage("[$deckName] หาชื่อ deck ในรายการ")
        longPress(deck)
        log("กดค้างที่ deck แล้ว")
        diag.stage("[$deckName] กดค้างที่ deck")

        val menuLabels = split(prefs.menuLabels)
        val menu = waitFor(4000, menuLabels) { n -> exactAny(n, menuLabels) }
            ?: fail("ไม่เจอเมนู ${menuLabels.joinToString(" / ")} หลังกดค้าง")
        log("เจอเมนู \"${label(menu)}\"")
        diag.stage("[$deckName] รอเมนู Deck options ขึ้น")
        click(menu)
        diag.stage("[$deckName] กดเมนู Deck options")
        editOpenOptions(value)
    }

    /** อยู่ในหน้าตั้งค่า deck แล้ว: แก้ Maximum reviews/day แล้วกด Save */
    private fun editOpenOptions(value: Int) {
        val fieldLabels = split(prefs.fieldLabels)
        val saveLabels = split(prefs.saveLabels)
        // รอหน้าโหลด และหาข้อความ + ช่องตัวเลข + ปุ่ม Save ในรอบอ่านเดียวกัน
        // อ่านเฉพาะส่วนที่เห็นบนจอ (หน้าเว็บนี้ยาวมาก) · ถ้า 6 วิแล้วยังไม่เจอ ค่อยอ่านทั้งหน้า
        val t0 = System.currentTimeMillis()
        var fieldLabel: AccessibilityNodeInfo? = null
        var input: AccessibilityNodeInfo? = null
        var save: AccessibilityNodeInfo? = null
        var probe = 0
        while (System.currentTimeMillis() - t0 < 15000) {
            val full = System.currentTimeMillis() - t0 > 6000
            // โหมดเร็ว: ถามระบบก่อนว่ามีข้อความนี้หรือยัง (ถูกกว่าไล่อ่านทั้งหน้ามาก) · ยังไม่มี = รอต่อ
            // (ทุกรอบที่ 3 อ่านทั้งหน้าอยู่ดี เผื่อหน้าเว็บนี้ระบบค้นข้อความให้ไม่ได้)
            if (fastMode && !full && ++probe % 3 != 0 &&
                byText(fieldLabels) { containsAny(it, fieldLabels) } == null) { sleep(60, fast = 60); continue }
            val page = snapshot(visibleOnly = !full)
            val i = page.indexOfFirst { it.isVisibleToUser && containsAny(it, fieldLabels) }
            if (i >= 0) {
                fieldLabel = page[i]
                input = inputAfter(page, fieldLabels)
                save = page.firstOrNull { it.isVisibleToUser && exactAny(it, saveLabels) }
                    ?: byText(saveLabels) { exactAny(it, saveLabels) }
                if (input != null && save != null) break
            }
            sleep(150, fast = 60)
        }
        if (fieldLabel == null) fail("ไม่เจอข้อความ ${fieldLabels.joinToString(" / ")} ในหน้าตั้งค่า")
        log("เจอ \"${label(fieldLabel)}\"")
        diag.stage("รอหน้าตั้งค่า (เว็บ) โหลด + หาช่อง")
        if (input == null) fail("ไม่เจอช่องตัวเลขถัดจาก \"${label(fieldLabel)}\"")
        if (save == null) fail("ไม่เจอปุ่ม ${saveLabels.joinToString(" / ")}")
        sleep(150, fast = 0)
        val before = label(input)
        val want = value.toString()

        var ok = setText(input, want)
        sleep(300, fast = 80)
        // เช็กค่าจากช่องเดิมโดยตรง (เร็ว ไม่ต้องอ่านทั้งหน้าใหม่)
        var after = if (input.refresh()) label(input) else "?"
        if (!ok || (after != "?" && after.trim() != want)) {
            log("⚠ ค่าในช่องยังไม่ตรง (\"$after\") ลองพิมพ์ทับอีกครั้ง")
            val again = inputAfter(snapshot(), fieldLabels) ?: input
            ok = setText(again, want)
            sleep(400, fast = 150)
            after = if (again.refresh()) label(again) else "?"
        }
        log("ช่องตัวเลข: \"$before\" → \"$after\"")
        diag.stage("ใส่ตัวเลข")

        click(save)
        log("กด \"${label(save)}\" แล้ว")
        diag.stage("กด Save")

        // รอให้กลับออกจากหน้าตั้งค่า: ถ้าข้อความเดิมหายไปจากระบบ = ออกแล้ว (เช็กเร็ว)
        val end = System.currentTimeMillis() + 6000
        var k = 0
        var left = false
        while (System.currentTimeMillis() < end) {
            if (!fieldLabel.refresh() || !fieldLabel.isVisibleToUser) { left = true; break }
            if (++k % 4 == 0 && findNode { n -> containsAny(n, fieldLabels) } == null) { left = true; break }
            sleep(250, fast = 80)
        }
        if (!left) fail("กด Save แล้วยังอยู่หน้าตั้งค่า (อาจบันทึกไม่สำเร็จ)")
        diag.stage("รอออกจากหน้าตั้งค่า")
    }

    private fun openDeckList(expect: String? = null) {
        val i = Intent().apply {
            component = ComponentName(Prefs.ANKI_PKG, "com.ichi2.anki.DeckPicker")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            svc.startActivity(i)
        } catch (e: Exception) {
            val launch = svc.packageManager.getLaunchIntentForPackage(Prefs.ANKI_PKG)
                ?: fail("ไม่พบแอป AnkiDroid ในเครื่อง")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            svc.startActivity(launch)
        }
        waitFor(6000) { n -> n.packageName?.toString() == Prefs.ANKI_PKG }
            ?: fail("เปิด AnkiDroid ไม่ขึ้น")
        if (fastMode) {
            if (expect == null) return                 // จบงาน: ไม่ต้องรอหน้าโหลดเสร็จ
            // รอจนเห็นชื่อ deck ที่จะกด (ระบบค้นให้ เร็ว) · ไม่เจอใน 2 วิ → ไปทางเดิม
            val want = norm(expect.substringAfterLast("::"))
            val end = System.currentTimeMillis() + 2000
            while (System.currentTimeMillis() < end) {
                if (byText(listOf(want)) { norm(label(it)) == want } != null) return
                sleep(60, fast = 60)
            }
            return
        }
        sleep(900)
    }

    private fun findDeckInList(name: String): AccessibilityNodeInfo? {
        val want = norm(name.substringAfterLast("::"))   // ในรายการ AnkiDroid แสดงแค่ชื่อสั้น
        val match: (AccessibilityNodeInfo) -> Boolean = { n ->
            n.packageName?.toString() == Prefs.ANKI_PKG && norm(label(n)) == want
        }
        val find = { byText(listOf(want), match) ?: findNode(match) }
        find()?.let { return it }
        // เลื่อนขึ้นบนสุดก่อน แล้วค่อยเลื่อนลงหา
        repeat(15) { if (!scroll(false)) return@repeat; sleep(250) }
        find()?.let { return it }
        repeat(25) {
            if (!scroll(true)) return null
            sleep(350)
            find()?.let { return it }
        }
        return null
    }

    /** ทุกชิ้นบนจอของ AnkiDroid เรียงตามลำดับ (อ่านครั้งเดียว) */
    private fun snapshot(visibleOnly: Boolean = false): List<AccessibilityNodeInfo> {
        val rs = roots()
        return diag.walk {
            val all = ArrayList<AccessibilityNodeInfo>()
            for (root in rs) collect(root, all, visibleOnly)
            all to all.size
        }
    }

    /** ช่องกรอก (editable) ตัวแรกที่อยู่ถัดจากข้อความ label ตามลำดับบนจอ */
    private fun inputAfter(all: List<AccessibilityNodeInfo>, labels: List<String>): AccessibilityNodeInfo? {
        val i = all.indexOfFirst { containsAny(it, labels) }
        if (i < 0) return null
        all.drop(i + 1).firstOrNull { isInput(it) }?.let { return it }
        // สำรอง: ช่องกรอกที่อยู่ใต้ label ใกล้ที่สุด
        val lb = Rect().also { all[i].getBoundsInScreen(it) }
        return all.filter { isInput(it) }
            .map { n -> n to Rect().also { n.getBoundsInScreen(it) } }
            .filter { it.second.top >= lb.top - 10 }
            .minByOrNull { it.second.top - lb.top }?.first
    }

    /** ให้ระบบ Android ค้นข้อความให้ (เร็วกว่าไล่อ่านทีละชิ้นมาก) — บางหน้าไม่รองรับ จะได้ null */
    private fun byText(texts: List<String>, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (root in roots()) for (t in texts) {
            val s0 = System.currentTimeMillis()
            val hits = try { root.findAccessibilityNodeInfosByText(t) } catch (_: Exception) { null }
            diag.tFind += System.currentTimeMillis() - s0; diag.nFind++
            if (hits == null) continue
            hits.firstOrNull { it.isVisibleToUser && pred(it) }?.let { return it }
        }
        return null
    }

    // ------------------------------------------------------------------ actions

    private fun setText(n: AccessibilityNodeInfo, text: String): Boolean {
        act(n, AccessibilityNodeInfo.ACTION_FOCUS)
        act(n, AccessibilityNodeInfo.ACTION_CLICK)
        sleep(200, fast = 60)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = act(n, AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        log("ใส่ \"$text\" (${if (ok) "สำเร็จ" else "ไม่ตอบสนอง"})")
        sleep(200, fast = 60)
        if (Build.VERSION.SDK_INT >= 30) {
            act(n, AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        act(n, AccessibilityNodeInfo.ACTION_CLEAR_FOCUS)
        return ok
    }

    private fun click(n: AccessibilityNodeInfo) {
        var c: AccessibilityNodeInfo? = n
        while (c != null && !c.isClickable) c = c.parent
        if (c != null && act(c, AccessibilityNodeInfo.ACTION_CLICK)) {
            sleep(500, fast = 100); return
        }
        tap(n, 60)
        sleep(500, fast = 100)
    }

    private fun longPress(n: AccessibilityNodeInfo) {
        var c: AccessibilityNodeInfo? = n
        while (c != null && !c.isLongClickable) c = c.parent
        if (c != null && act(c, AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
            sleep(700, fast = 0); return
        }
        tap(n, 900)
        sleep(700, fast = 0)
    }

    private fun tap(n: AccessibilityNodeInfo, durationMs: Long) {
        val r = Rect().also { n.getBoundsInScreen(it) }
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        val latch = CountDownLatch(1)
        svc.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { latch.countDown() }
            override fun onCancelled(gestureDescription: GestureDescription?) { latch.countDown() }
        }, null)
        val s0 = System.currentTimeMillis()
        latch.await(durationMs + 2000, TimeUnit.MILLISECONDS)
        diag.tGesture += System.currentTimeMillis() - s0; diag.nGesture++
    }

    private fun scroll(forward: Boolean): Boolean {
        val s = findNode { it.isScrollable && it.packageName?.toString() == Prefs.ANKI_PKG } ?: return false
        return s.performAction(
            if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        )
    }

    // ------------------------------------------------------------------ tree helpers

    /** หน้าต่างของ AnkiDroid เท่านั้น (ข้ามคีย์บอร์ด/แถบระบบ ซึ่งมีชิ้นส่วนเยอะและทำให้ช้า) */
    private fun roots(): List<AccessibilityNodeInfo> {
        val all = allRoots()
        return all.filter { it.packageName?.toString() == Prefs.ANKI_PKG }.ifEmpty { all }
    }

    private fun allRoots(): List<AccessibilityNodeInfo> {
        val s0 = System.currentTimeMillis()
        try { return allRoots0() } finally { diag.tRoots += System.currentTimeMillis() - s0; diag.nRoots++ }
    }

    private fun allRoots0(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in svc.windows) w.root?.let { out.add(it) }
        } catch (_: Exception) {
        }
        svc.rootInActiveWindow?.let { r -> if (out.none { it == r }) out.add(0, r) }
        return out
    }

    /** visibleOnly = ข้ามส่วนที่อยู่นอกจอทั้งก้อน (เร็วขึ้นมากกับหน้าเว็บยาว ๆ) */
    private fun collect(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>,
                        visibleOnly: Boolean = false) {
        if (n == null) return
        if (visibleOnly && !n.isVisibleToUser) return
        out.add(n)
        for (i in 0 until n.childCount) collect(n.getChild(i), out, visibleOnly)
    }

    private fun findNode(pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (root in roots()) {
            val all = diag.walk { ArrayList<AccessibilityNodeInfo>().also { collect(root, it) }.let { it to it.size } }
            all.firstOrNull { n -> n.isVisibleToUser && pred(n) }?.let { return it }
        }
        return null
    }

    private fun waitFor(ms: Long, texts: List<String>? = null,
                        pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (texts != null) byText(texts, pred)?.let { return it }
            findNode(pred)?.let { return it }
            sleep(250, fast = 60)
        }
        return null
    }

    private fun waitGone(ms: Long, pred: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (findNode(pred) == null) return true
            sleep(250, fast = 60)
        }
        return false
    }

    private fun isInput(n: AccessibilityNodeInfo): Boolean =
        n.isEditable || (n.className?.toString()?.contains("EditText") == true)

    fun dump(): String {
        val sb = StringBuilder()
        for ((wi, root) in allRoots().withIndex()) {
            sb.append("=== window $wi  pkg=${root.packageName}\n")
            dumpNode(root, 0, sb)
        }
        return sb.toString()
    }

    private fun dumpNode(n: AccessibilityNodeInfo?, depth: Int, sb: StringBuilder) {
        if (n == null || depth > 60) return
        val r = Rect().also { n.getBoundsInScreen(it) }
        val flags = buildString {
            if (n.isClickable) append(" CLICK")
            if (n.isLongClickable) append(" LONG")
            if (n.isEditable) append(" EDIT")
            if (n.isScrollable) append(" SCROLL")
            if (!n.isVisibleToUser) append(" hidden")
        }
        val cls = n.className?.toString()?.substringAfterLast('.') ?: "?"
        val txt = n.text?.toString()?.replace('\n', ' ')?.take(60) ?: ""
        val desc = n.contentDescription?.toString()?.replace('\n', ' ')?.take(40) ?: ""
        val id = n.viewIdResourceName?.substringAfterLast('/') ?: ""
        sb.append("  ".repeat(depth)).append(cls)
        if (txt.isNotEmpty()) sb.append(" \"").append(txt).append('"')
        if (desc.isNotEmpty()) sb.append(" desc=\"").append(desc).append('"')
        if (id.isNotEmpty()) sb.append(" #").append(id)
        sb.append(flags).append(" [").append(r.left).append(',').append(r.top).append(']').append('\n')
        for (i in 0 until n.childCount) dumpNode(n.getChild(i), depth + 1, sb)
    }

    // ------------------------------------------------------------------ text helpers

    private fun label(n: AccessibilityNodeInfo): String =
        n.text?.toString()?.takeIf { it.isNotBlank() } ?: n.contentDescription?.toString() ?: ""

    private fun norm(s: String) = s.replace(' ', ' ').trim().lowercase(Locale.ROOT)

    private fun split(s: String) = s.split('|').map { norm(it) }.filter { it.isNotEmpty() }

    private fun exactAny(n: AccessibilityNodeInfo, labels: List<String>): Boolean {
        val t = norm(n.text?.toString() ?: "")
        val d = norm(n.contentDescription?.toString() ?: "")
        return labels.any { it == t || it == d }
    }

    private fun containsAny(n: AccessibilityNodeInfo, labels: List<String>): Boolean {
        val t = norm(label(n))
        return t.isNotEmpty() && t.length < 80 && labels.any { t.contains(it) }
    }

    /** ความเร็ว: ช่วงรอแบบตายตัวคูณด้วยค่านี้ (การรอหน้าโหลดยังรอจนเจอเหมือนเดิม) */
    var speed: Float = prefs.speedFactor

    /** โหมดเร็ว: รอสั้น ๆ ตามค่า fast (ไม่คูณความเร็ว) แล้วไปเช็กของจริงบนจอแทนการรอเผื่อ */
    private val fastMode = prefs.featFast

    private fun sleep(ms: Long, fast: Long = -1) {
        if (fastMode && fast >= 0) {
            if (fast == 0L) return
            Thread.sleep(fast); diag.tSleep += fast; diag.nSleep++; return
        }
        val d = (ms * speed).toLong().coerceAtLeast(60)
        Thread.sleep(d)
        diag.tSleep += d; diag.nSleep++
    }

    /** performAction + จับเวลา */
    private fun act(n: AccessibilityNodeInfo, action: Int, args: Bundle? = null): Boolean {
        val s0 = System.currentTimeMillis()
        try { return if (args == null) n.performAction(action) else n.performAction(action, args) }
        finally { diag.tAct += System.currentTimeMillis() - s0; diag.nAct++ }
    }

    private fun fail(msg: String): Nothing {
        log("✗ $msg")
        log("---- โครงหน้าจอตอนที่หาไม่เจอ ----")
        log(dump())
        throw StepFailed(msg)
    }
}
