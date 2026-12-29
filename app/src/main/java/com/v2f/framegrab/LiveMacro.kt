package com.v2f.framegrab

import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import android.widget.Toast

/** ปุ่มกลม "อัด" ลอยบนไลฟ์: แตะ = อัด, ลากย้ายได้ (จำตำแหน่ง) */
class LiveBubble(private val c: Context, private val type: Int, private val onTap: () -> Unit) {
    private val wm = c.getSystemService(WindowManager::class.java)
    private val d = c.resources.displayMetrics.density
    private var v: TextView? = null
    private val size = (48 * d).toInt()
    val shown get() = v != null
    var text: String
        get() = v?.text?.toString().orEmpty()
        set(x) { v?.text = x }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (v != null) return
        val lp = WindowManager.LayoutParams(size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        val b = wm.currentWindowMetrics30(c)
        val (fx, fy) = Prefs.liveBubble(c)
        lp.x = (b.first * fx).toInt().coerceIn(0, maxOf(0, b.first - size)); lp.y = (b.second * fy).toInt().coerceIn(0, maxOf(0, b.second - size))
        val t = TextView(c).apply {
            text = "อัด"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
            contentDescription = "อัดไลฟ์นี้ด้วย FrameGrab"
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE6E11D48.toInt()); setStroke((1.5f * d).toInt(), 0x99FFFFFF.toInt()) }
        }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var drag = false
        t.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; drag = false }
                MotionEvent.ACTION_MOVE -> {
                    if (!drag && Math.hypot((e.rawX - sx).toDouble(), (e.rawY - sy).toDouble()) > 10 * d) drag = true
                    if (drag) { lp.x = (ox + e.rawX - sx).toInt().coerceIn(0, maxOf(0, b.first - size)); lp.y = (oy + e.rawY - sy).toInt().coerceIn(0, maxOf(0, b.second - size)); try { wm.updateViewLayout(t, lp) } catch (x: Exception) { } }
                }
                MotionEvent.ACTION_UP -> if (drag) Prefs.setLiveBubble(c, lp.x.toFloat() / b.first, lp.y.toFloat() / b.second) else onTap()
            }
            true
        }
        try { wm.addView(t, lp); v = t } catch (e: Exception) { }
    }
    fun hide() { v?.let { try { wm.removeView(it) } catch (e: Exception) { } }; v = null }

    private fun WindowManager.currentWindowMetrics30(c: Context): Pair<Int, Int> =
        if (android.os.Build.VERSION.SDK_INT >= 30) maximumWindowMetrics.bounds.let { it.width() to it.height() }
        else c.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
}

/** อ่านลิงก์ TikTok จากคลิปบอร์ด: ระบบให้อ่านเฉพาะตอนหน้าต่างของเราได้โฟกัส → วางหน้าต่างจิ๋วชั่วครู่ */
object ClipGrab {
    fun read(c: Context, type: Int, since: Long, waitMs: Long, done: (String?) -> Unit) {
        val wm = c.getSystemService(WindowManager::class.java); val h = Handler(Looper.getMainLooper())
        val end = System.currentTimeMillis() + waitMs
        val v = View(c)
        val lp = WindowManager.LayoutParams(1, 1, type, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, PixelFormat.TRANSLUCENT)
        try { wm.addView(v, lp) } catch (e: Exception) { done(null); return }
        fun finish(s: String?) { try { wm.removeView(v) } catch (e: Exception) { }; done(s) }
        fun poll() {
            if (v.hasWindowFocus()) try {
                val cb = c.getSystemService(ClipboardManager::class.java)
                if ((cb.primaryClipDescription?.timestamp ?: 0L) >= since) {
                    val t = cb.primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()
                    if (TikTokLive.linkIn(t) != null) { finish(t); return }
                }
            } catch (e: Exception) { }
            if (System.currentTimeMillis() > end) finish(null) else h.postDelayed({ poll() }, 150)
        }
        h.postDelayed({ poll() }, 100)
    }
}

/**
 * แตะปุ่มเดียว: กดแชร์ → คัดลอกลิงก์ ในแอป TikTok ให้เอง แล้วเริ่มอัด
 * ทำงานเฉพาะเมื่อผู้ใช้แตะปุ่ม และเฉพาะในหน้าไลฟ์ของ TikTok
 */
class LiveMacro(private val s: HoldService) {
    companion object {
        val PKGS = hashSetOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.ss.android.ugc.aweme", "com.zhiliaoapp.musically.go", "com.ss.android.ugc.tiktok.lite")
        private val LIVE_CLASS = Regex("""(?i)live(?!data)""")
        private val COPY = Regex("""(?i)^(คัดลอกลิงก์|คัดลอกลิงค์|copy link)$""")
        private val SHARE = Regex("""(?i)^(แชร์|share)(\s.{0,14}|[\d.,KMk]*)?$""")
        private val BOX = Regex("""(?i)^(พิมพ์|type|เพิ่มความคิดเห็นในไลฟ์).{0,12}$""")
        /** ผลครั้งล่าสุด (ใช้ตอนทดสอบ) */
        @Volatile var last: String = ""
    }
    private val h = Handler(Looper.getMainLooper())
    private val type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    private val bubble = LiveBubble(s, type) { run() }
    private var liveClass = false; private var lookAt = 0L; private var busy = false
    private var trace = ""
    fun state() = "shown=${bubble.shown} live=$liveClass busy=$busy active=${try { s.rootInActiveWindow?.packageName } catch (e: Exception) { e }} $trace"

    fun onEvent(e: AccessibilityEvent, p: String) {
        if (!Prefs.liveMacro(s)) { bubble.hide(); return }
        val state = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (state) { look() }
        if (p !in PKGS) { if (state && !busy) { liveClass = false; bubble.hide() }; return }
        val cls = e.className?.toString().orEmpty()
        if (state) trace = (trace + " " + cls.substringAfterLast('.')).takeLast(200)
        if (state && cls.endsWith("Activity")) liveClass = LIVE_CLASS.containsMatchIn(cls)
        if (busy) return
        if (liveClass) { bubble.show(); return }
        // ชื่อหน้าจอไม่บอกว่าเป็นไลฟ์: ดูช่องพิมพ์ล่างจอแทน (ไม่เกินวินาทีละครั้ง)
        val now = System.currentTimeMillis()
        if (now - lookAt < 1000) return
        lookAt = now
        if (box() != null) bubble.show() else bubble.hide()
    }
    fun close() { h.removeCallbacksAndMessages(null); bubble.hide() }
    /** เหตุการณ์เปลี่ยนหน้าจออาจมาไม่ครบ/สลับลำดับ → ดูหน้าจอจริงซ้ำหลังเปลี่ยนหน้า */
    fun look() { h.removeCallbacks(recheck); for (ms in longArrayOf(300, 900, 2000, 4500)) h.postDelayed(recheck, ms) }
    private val recheck = Runnable {
        if (!Prefs.liveMacro(s)) { bubble.hide(); return@Runnable }
        if (busy) return@Runnable
        val p = try { s.rootInActiveWindow?.packageName?.toString() } catch (e: Exception) { null } ?: return@Runnable
        if (p in PKGS) { if (liveClass || box() != null) bubble.show() else bubble.hide() }
        else if (p != s.packageName && p != "com.android.systemui" && !p.contains("inputmethod")) { liveClass = false; bubble.hide() }
    }

    private class Item(val n: AccessibilityNodeInfo, val label: String, val id: String, val r: Rect)
    private fun items(): List<Item> {
        if (android.os.Build.VERSION.SDK_INT >= 34) try { s.clearCache() } catch (e: Exception) { }
        val out = ArrayList<Item>()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 60 || out.size > 3000) return
            if (n.isVisibleToUser) out.add(Item(n, (n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription ?: "").toString().trim(), n.viewIdResourceName.orEmpty(), Rect().also { n.getBoundsInScreen(it) }))
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        try { s.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { it.root }.filter { it.packageName?.toString() in PKGS }.forEach { walk(it, 0) } } catch (e: Exception) { }
        return out
    }
    private val height get() = s.resources.displayMetrics.heightPixels
    private val width get() = s.resources.displayMetrics.widthPixels
    private fun box(l: List<Item> = items()) = l.filter { BOX.matches(it.label) && it.r.centerY() > height * 0.75f }.maxByOrNull { it.r.centerY() }
    private fun copy(l: List<Item>) = l.firstOrNull { COPY.matches(it.label.replace('\n', ' ')) }
    private fun share(l: List<Item>) = l.filter { it.r.centerY() > height * 0.6f && it.r.width() < width * 0.4f && !it.label.contains("แล้ว") && (SHARE.matches(it.label) || it.id.substringAfter('/').contains("share", true)) }
        .maxByOrNull { it.r.centerY() }

    private fun tap(x: Float, y: Float) = s.dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 60)).build(), null, null)
    private fun click(i: Item, finger: Boolean) {
        var n: AccessibilityNodeInfo? = i.n; var k = 0
        if (!finger) while (n != null && k++ < 5) { if (n.isClickable) { if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return; break }; n = n.parent }
        tap(i.r.exactCenterX(), i.r.exactCenterY())
    }
    /** รอจนเจอ (เช็กทุก 200ms) */
    private fun until(ms: Long, find: () -> Item?, then: (Item?) -> Unit) {
        val end = System.currentTimeMillis() + ms
        fun step() { val i = find(); if (i != null || System.currentTimeMillis() > end) then(i) else h.postDelayed({ step() }, 200) }
        step()
    }

    private fun run() {
        if (busy) return
        busy = true; bubble.text = "…"; last = ""
        val since = System.currentTimeMillis()
        val l = items()
        val open = copy(l)
        if (open != null) { grab(open, since, false); return }
        val b = share(l); val bx = box(l)
        when {
            b != null -> click(b, false)
            bx != null -> tap(width * 0.917f, bx.r.exactCenterY())       // ปุ่มแชร์ไม่มีป้ายชื่อ: อยู่ขวาสุดแถวเดียวกับช่องพิมพ์
            else -> { fail("หาปุ่มแชร์ไม่เจอ"); return }
        }
        until(2500, { copy(items()) }) { i ->
            if (i != null) { grab(i, since, false); return@until }
            // กดผ่านคำสั่งไม่ติด: แตะตำแหน่งจริงอีกครั้ง
            val b2 = share(items()); if (b2 == null) { fail("หน้าแชร์ไม่เปิด"); return@until }
            click(b2, true)
            until(2500, { copy(items()) }) { j -> if (j != null) grab(j, since, false) else fail("หา \"คัดลอกลิงก์\" ไม่เจอ") }
        }
    }
    private fun grab(i: Item, since: Long, finger: Boolean) {
        h.postDelayed({
            // รอหน้าแชร์เลื่อนขึ้นจนนิ่งก่อน แล้วหาตำแหน่งใหม่
            click(copy(items()) ?: i, finger)
            h.postDelayed({ ClipGrab.read(s, type, since, 1800) { t ->
                val again = if (t == null && !finger) copy(items()) else null
                when {
                    t != null -> start(t)
                    again != null -> grab(again, since, true)
                    else -> fail("คัดลอกลิงก์ไม่สำเร็จ")
                }
            } }, 350)
        }, 350)
    }
    private fun start(t: String) {
        last = "ok"
        try { LiveRecService.start(s, LiveRecService.ACTION_START, t); bubble.text = "✓" } catch (e: Exception) { fail("เริ่มอัดไม่ได้"); return }
        h.postDelayed({ bubble.text = "อัด"; busy = false }, 1500)
    }
    private fun fail(why: String) {
        last = why; bubble.text = "อัด"; busy = false
        Toast.makeText(s, "$why ลองใหม่ หรือแชร์ → อัดไลฟ์ (FrameGrab) เอง", Toast.LENGTH_LONG).show()
    }
}
