package com.v2f.framegrab

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** บาร์เลื่อนภาพ หน้าตาเหมือนส่วนเสริม: แตะ = ภาพนิ่ง ลากแล้วค่อยเลื่อนต่อจากภาพเดิม (still ปิด = แตะตรงไหนไปภาพตรงนั้น) */
class ScrubBar(c: Context) : View(c) {
    var max = 0; set(v) { field = maxOf(0, v); progress = progress; invalidate() }
    var progress = 0; set(v) { field = v.coerceIn(0, max); invalidate() }
    var still: () -> Boolean = { true }
    var onGrab: (Boolean) -> Unit = {}
    var onPick: (Int) -> Unit = {}

    private val d = resources.displayMetrics.density
    private val r = 8 * d; private val kw = r * 2
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val span get() = maxOf(1f, width - kw)
    private var held = false; private var going = false; private var id = 0; private var x0 = 0f; private var v0 = 0f

    override fun onDraw(k: Canvas) {
        val y = height / 2f; val h = 4 * d; val x = r + if (max > 0) span * progress / max else 0f; val o = 0.5f * d
        // รางเทาเข้มมีขอบ + ส่วนที่ผ่านแล้วสีฟ้า + จุดกลม (หน้าตาเดียวกับแถบเลื่อนในส่วนเสริม)
        p.style = Paint.Style.FILL; p.color = 0xFF3B3B3B.toInt(); k.drawRoundRect(o, y - h + o, width - o, y + h - o, h, h, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0xFF858585.toInt(); k.drawRoundRect(o, y - h + o, width - o, y + h - o, h, h, p)
        p.style = Paint.Style.FILL; p.color = 0xFF8AB4F8.toInt(); k.drawRoundRect(0f, y - h, x + h, y + h, h, h, p); k.drawCircle(x, y, r, p)
    }
    private fun pick(v: Int) { if (v != progress) { progress = v; onPick(v) } }
    private fun jump(x: Float) = pick(((x - kw / 2) / span * max).roundToInt().coerceIn(0, max))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                held = true; going = !still(); id = e.getPointerId(0); x0 = e.x; v0 = progress.toFloat()
                onGrab(true); if (going) jump(e.x)
            }
            MotionEvent.ACTION_MOVE -> if (held) {
                val i = e.findPointerIndex(id); if (i < 0) return true
                val x = e.getX(i)
                if (!still()) jump(x) else {
                    val slop = 6 * d
                    if (!going && abs(x - x0) >= slop) { going = true; x0 += sign(x - x0) * slop }
                    if (going) {
                        val v = v0 + (x - x0) / span * max
                        if (v < 0 || v > max) { v0 = if (v < 0) 0f else max.toFloat(); x0 = x }   // สุดบาร์แล้วลากกลับ = ขยับทันที
                        pick(v.roundToInt().coerceIn(0, max))
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == id) release()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }
    private fun release() { if (held) { held = false; onGrab(false) } }
    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    // TalkBack: เลื่อนทีละภาพได้
    override fun onInitializeAccessibilityNodeInfo(n: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(n); n.className = "android.widget.SeekBar"
        @Suppress("DEPRECATION") n.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, max.toFloat(), progress.toFloat())
        n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }
    override fun performAccessibilityAction(a: Int, b: Bundle?): Boolean {
        val s = when (a) { AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1; AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1; else -> return super.performAccessibilityAction(a, b) }
        pick((progress + s).coerceIn(0, max)); return true
    }
}
