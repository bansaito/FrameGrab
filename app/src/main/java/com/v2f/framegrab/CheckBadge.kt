package com.v2f.framegrab

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator

/**
 * ✓ มุมขวาบนของภาพในหน้าดูภาพ
 * busy = วงฟ้าหมุน (กำลังบันทึก), ไม่ busy = วงเขียว + ✓
 * play(style) = แอนิเมชันตอนบันทึกเสร็จ: ring วงหมุนปิดเป็นถูก, draw วาดเส้นถูก, pop เด้ง, ripple คลื่นวงรอบ, fade ค่อย ๆ ปรากฏ, none
 */
class CheckBadge(c: Context) : View(c) {
    companion object {
        val STYLES = listOf(
            "draw" to "วาดเส้นถูก", "drawRipple" to "วาดเส้นถูก + คลื่นวงรอบ", "ripple" to "คลื่นวงรอบ",
            "ring" to "วงหมุนปิดเป็นถูก", "pop" to "เด้ง",
            "ripple" to "คลื่นวงรอบ", "fade" to "ค่อย ๆ ปรากฏ", "none" to "ไม่มีแอนิเมชัน"
        )
        private const val GREEN = 0xFF34A853.toInt()
        private const val BLUE = 0xFF4285F4.toInt()
    }

    private val d = resources.displayMetrics.density
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val oval = RectF()
    private val seg = Path()

    var busy = false
        set(v) { if (field == v) return; field = v; if (v) startSpin() else stopSpin(); invalidate() }

    private var check = 1f    // ส่วนของเส้นถูกที่วาดแล้ว 0..1
    private var green = 1f    // ความทึบของวงเขียว 0..1
    private var arc = 360f    // ring: เส้นฟ้าวิ่งรอบวงก่อนเป็นเขียว
    private var ripple = -1f  // คลื่นวงรอบ 0..1
    private var spin = 0f
    private var spinA: ValueAnimator? = null
    private var playA: ValueAnimator? = null

    private fun startSpin() {
        spinA?.cancel()
        spinA = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 800; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { spin = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    private fun stopSpin() { spinA?.cancel(); spinA = null }

    private fun reset() { check = 1f; green = 1f; arc = 360f; ripple = -1f; scaleX = 1f; scaleY = 1f; alpha = 1f }

    fun play(style: String) {
        playA?.cancel(); animate().cancel(); reset()
        val start = spin
        when (style) {
            "ring" -> anim(450) { t ->
                // 0–0.45 วิ: เส้นฟ้าวิ่งครบวง → เต็มวงเขียว → วาด ✓
                arc = (t / 0.4f).coerceAtMost(1f) * 360f
                green = ((t - 0.4f) / 0.15f).coerceIn(0f, 1f)
                check = ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
                spin = start
            }
            "draw" -> anim(380) { t -> green = (t / 0.3f).coerceAtMost(1f); check = ((t - 0.25f) / 0.75f).coerceIn(0f, 1f) }
            "ripple" -> anim(600) { t -> ripple = if (t >= 1f) -1f else t }
            "drawRipple" -> anim(800) { t ->
                // วาดเส้นถูกก่อน (0–0.45) แล้วคลื่นวงรอบขยายออก
                green = (t / 0.17f).coerceAtMost(1f); check = ((t - 0.12f) / 0.36f).coerceIn(0f, 1f)
                ripple = if (t < 0.45f || t >= 1f) -1f else (t - 0.45f) / 0.55f
            }
            "fade" -> { alpha = 0f; animate().alpha(1f).setDuration(220).start() }
            "pop" -> {
                scaleX = 0.5f; scaleY = 0.5f
                animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
            }
        }
        invalidate()
    }

    private fun anim(ms: Long, f: (Float) -> Unit) {
        f(0f)
        playA = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms; interpolator = DecelerateInterpolator()
            addUpdateListener { f(it.animatedValue as Float); invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); stopSpin(); playA?.cancel() }

    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = 14f * d
        if (ripple >= 0f) {
            strokeP.color = GREEN; strokeP.strokeWidth = 3f * d
            strokeP.alpha = ((1f - ripple) * 150).toInt()
            cv.drawCircle(cx, cy, r + r * 0.6f * ripple, strokeP)
            strokeP.alpha = 255
        }
        if (busy) {
            fillP.color = BLUE; cv.drawCircle(cx, cy, r, fillP)
            strokeP.color = 0x59FFFFFF; strokeP.strokeWidth = 2.5f * d
            cv.drawCircle(cx, cy, r * 0.55f, strokeP)
            strokeP.color = 0xFFFFFFFF.toInt()
            oval.set(cx - r * 0.55f, cy - r * 0.55f, cx + r * 0.55f, cy + r * 0.55f)
            cv.drawArc(oval, spin - 90f, 100f, false, strokeP)
            return
        }
        if (arc < 360f) {
            fillP.color = 0x66000000; cv.drawCircle(cx, cy, r, fillP)
            strokeP.color = BLUE; strokeP.strokeWidth = 3f * d
            oval.set(cx - r + 1.5f * d, cy - r + 1.5f * d, cx + r - 1.5f * d, cy + r - 1.5f * d)
            cv.drawArc(oval, -90f, arc, false, strokeP)
        }
        if (green > 0f) {
            fillP.color = GREEN; fillP.alpha = (green * 255).toInt()
            cv.drawCircle(cx, cy, r, fillP)
            fillP.alpha = 255
        }
        if (check > 0f) {
            val p = Path().apply {
                moveTo(cx - r * 0.42f, cy + r * 0.02f)
                lineTo(cx - r * 0.1f, cy + r * 0.34f)
                lineTo(cx + r * 0.45f, cy - r * 0.3f)
            }
            val pm = PathMeasure(p, false)
            seg.reset()
            pm.getSegment(0f, pm.length * check, seg, true)
            strokeP.color = 0xFFFFFFFF.toInt(); strokeP.strokeWidth = 3f * d
            cv.drawPath(seg, strokeP)
        }
    }
}
