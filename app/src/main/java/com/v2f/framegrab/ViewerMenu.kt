package com.v2f.framegrab

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** แถวตั้งค่าของหน้าดูภาพ ใช้ทั้งในเมนู ⋮ และหน้าตั้งค่าหลัก (ค่าเดียวกัน) */
class ViewerMenu(private val c: Context, private val changed: () -> Unit = {}) {
    private fun dp(v: Float) = (v * c.resources.displayMetrics.density).roundToInt()
    private fun bg(col: Int, r: Float = 10f) = GradientDrawable().apply { setColor(col); cornerRadius = dp(r).toFloat() }

    fun item(text: String, color: Int = Color.WHITE, onClick: () -> Unit) = TextView(c).apply {
        this.text = text; textSize = 15f; setTextColor(color); gravity = Gravity.CENTER_VERTICAL; minHeight = dp(46f); setOnClickListener { onClick() }
    }
    fun head(text: String) = TextView(c).apply { this.text = text; textSize = 13f; setTextColor(0xFF9AA0A6.toInt()); setPadding(0, dp(6f), 0, dp(6f)) }

    fun switch(text: String, get: () -> Boolean, set: (Boolean) -> Unit): View = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(46f)
        val s = Toggle(c).apply { on = get() }
        addView(TextView(c).apply { this.text = text; textSize = 14f; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(s, LinearLayout.LayoutParams(dp(42f), dp(24f)))
        contentDescription = text
        setOnClickListener { s.on = !s.on; set(s.on); changed() }
    }
    private fun stepper(text: String, get: () -> Int, set: (Int) -> Unit): View = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48f)
        val n = TextView(c).apply { this.text = get().toString(); textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; paint.isFakeBoldText = true }
        fun b(t: String, d: Int) = TextView(c).apply { this.text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = bg(0xFF3C4043.toInt()); contentDescription = (if (d < 0) "ลด" else "เพิ่ม") + text
            setOnClickListener { set(get() + d); n.text = get().toString(); changed() } }
        addView(TextView(c).apply { this.text = text; textSize = 14f; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(b("−", -1), LinearLayout.LayoutParams(dp(42f), dp(40f)))
        addView(n, LinearLayout.LayoutParams(dp(36f), -2))
        addView(b("+", 1), LinearLayout.LayoutParams(dp(42f), dp(40f)))
    }

    /** หมวดที่พับไว้ แตะหัวข้อถึงกาง (กางทีละหมวด) */
    private val cats = ArrayList<Pair<TextView, LinearLayout>>()
    fun category(box: LinearLayout, title: String, fill: (LinearLayout) -> Unit) {
        val sub = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(10f), 0, 0, dp(6f)) }
        fill(sub)
        val h = item("$title  ›") { }
        h.setOnClickListener { val open = sub.visibility != View.VISIBLE; fold(); if (open) { sub.visibility = View.VISIBLE; h.text = "$title  ⌄" } }
        h.tag = title
        cats.add(h to sub); box.addView(h); box.addView(sub)
    }
    fun fold() { for ((h, s) in cats) { s.visibility = View.GONE; h.text = "${h.tag}  ›" } }

    fun hold(box: LinearLayout) {
        box.addView(switch("ค้าง = เลื่อนต่อเนื่อง", { Prefs.vHold(c) }) { Prefs.setVHold(c, it) })
        box.addView(switch("ลากขึ้น = เร็ว · ลากลง = ถอย", { Prefs.vHoldDrag(c) }) { Prefs.setVHoldDrag(c, it) })
        box.addView(switch("เลขความเร็วอยู่ในปุ่ม", { Prefs.vHoldNum(c) }) { Prefs.setVHoldNum(c, it) })
        box.addView(stepper("ความเร็ว (ภาพ/วิ)", { Prefs.vHoldSpeed(c) }) { Prefs.setVHoldSpeed(c, it) })
        box.addView(stepper("ข้ามทีละ (ภาพ)", { Prefs.vHoldStep(c) }) { Prefs.setVHoldStep(c, it) })
    }
    fun look(box: LinearLayout) {
        box.addView(switch("เปิดดูตั้งแต่ภาพแรก ไม่รอแตกเสร็จ", { Prefs.vLive(c) }) { Prefs.setVLive(c, it) })
        box.addView(switch("แถบเลื่อนแทนภาพย่อ", { Prefs.vScrub(c) }) { Prefs.setVScrub(c, it) })
        box.addView(switch("แตะบาร์ = ภาพนิ่ง ลากถึงเลื่อน", { Prefs.vScrubStill(c) }) { Prefs.setVScrubStill(c, it) })
        box.addView(switch("ปุ่ม ‹ › โผล่เฉพาะฝั่งที่แตะ", { Prefs.vArrowTouch(c) }) { Prefs.setVArrowTouch(c, it) })
        box.addView(switch("แถบจางเองเมื่อไม่แตะ (ภาพจากวิดีโอ)", { Prefs.vFade(c) }) { Prefs.setVFade(c, it) })
    }

    private val parts = listOf("⅓" to 1 / 3.0, "½" to 0.5, "¾" to 0.75, "ทั้งคลิป" to 1.0)
    fun partRow(pick: (Double, String) -> Unit) = LinearLayout(c).apply {
        for ((k, p) in parts.withIndex()) addView(TextView(c).apply {
            text = p.first; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); background = bg(0xFF3C4043.toInt()); tag = p.second
            setOnClickListener { pick(p.second, p.first) }
        }, LinearLayout.LayoutParams(0, dp(42f), if (k == 3) 1.6f else 1f).apply { if (k > 0) marginStart = dp(6f) })
    }
    fun syncParts(row: LinearLayout) { for (i in 0 until row.childCount) (row.getChildAt(i) as TextView).let { val on = it.tag == VideoRun.frac; (it.background as GradientDrawable).setColor(if (on) 0xFFFBBF24.toInt() else 0xFF3C4043.toInt()); it.setTextColor(if (on) 0xFF111111.toInt() else Color.WHITE) } }
}

/** สวิตช์วาดเอง (หน้าตาเหมือนกันทุกยี่ห้อ/ทุกธีม) */
private class Toggle(c: Context) : View(c) {
    var on = false; set(v) { field = v; invalidate() }
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(k: android.graphics.Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        p.color = if (on) 0xFF6366F1.toInt() else 0xFF5F6368.toInt(); k.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        p.color = Color.WHITE; k.drawCircle(if (on) w - h / 2 else h / 2, h / 2, h / 2 - h * 0.12f, p)
    }
}
