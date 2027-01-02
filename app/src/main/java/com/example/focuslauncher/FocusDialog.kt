package com.example.focuslauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * หน้าต่างแบบเดียวกับ Xiaomi: "โหมดโฟกัสเปิดอยู่" + ปุ่ม "ใช้แอป 5 นาที" / "ตกลง"
 * เพิ่มแรงต้าน (ตั้งแยกรายแอปในตั้งค่า ค่าเริ่มต้นปิด):
 *  - รอ 10 วินาทีก่อนกด "ใช้แอป 5 นาที" ได้
 *  - จำกัดครั้งต่อวัน (ค่าเริ่มต้น 7 ครั้งต่อแอป)
 *  - เลือกเหตุผลก่อนเปิด
 */
object FocusDialog {
    private const val ACCENT = 0xFF3F51B5.toInt()

    fun show(
        activity: Activity,
        appLabel: String,
        timeUp: Boolean,
        pkg: String,
        onUseFiveMinutes: () -> Unit,
        onOk: () -> Unit,
    ): AlertDialog {
        val c = activity
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

        val limitOn = FocusPrefs.limitActive(c, pkg)
        val limit = FocusPrefs.limitPerDay(c, pkg)
        val used = FocusPrefs.limitUsed(c, pkg)
        val winOn = FocusPrefs.limitWinOn(c, pkg)
        val limitWhen = if (winOn) "ช่วง ${FocusPrefs.limitRangeText(c, pkg)}" else "วันนี้"
        val freeAt = if (winOn) GrayMode.fmt(FocusPrefs.limitEnd(c, pkg)) else "08:30"
        val left = limit - used
        val outOfOpens = limitOn && left <= 0
        val needReason = FocusPrefs.reasonOn(c, pkg) && !outOfOpens
        var waitLeft = if (FocusPrefs.waitOn(c, pkg) && !outOfOpens) FocusPrefs.waitSeconds(c, pkg) else 0
        var reason: String? = null

        val message = when {
            outOfOpens -> "${limitWhen}ใช้ $appLabel ครบ $limit ครั้งแล้ว\nใช้ได้อีกครั้งหลัง $freeAt น."
            timeUp -> "ครบ 5 นาทีแล้ว ได้เวลากลับไปโฟกัส\nหยุดแอป $appLabel ไว้ชั่วคราวในขณะนี้"
            else -> "หยุดแอป $appLabel และแอปอื่นๆ ที่ทำให้คุณเสียสมาธิไว้ชั่วคราวในขณะนี้"
        }

        // ---------- เนื้อหา ----------
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(4))
        }
        body.addView(TextView(c).apply { text = message; textSize = 15f; setTextColor(0xFF44464F.toInt()) })

        if (limitOn && !outOfOpens) {
            body.addView(TextView(c).apply {
                text = "${limitWhen}ใช้ไปแล้ว $used/$limit ครั้ง · เหลืออีก $left ครั้ง"
                textSize = 13f
                setTextColor(if (left <= 2) 0xFFD85A30.toInt() else 0xFF5D5E67.toInt())
                setPadding(0, dp(10), 0, 0)
            })
        }

        val chips = mutableListOf<Button>()
        var updateUse: () -> Unit = {}
        if (needReason) {
            body.addView(TextView(c).apply {
                text = "เปิด $appLabel เพื่ออะไร?"; textSize = 14f; setTextColor(0xFF1B1B1F.toInt())
                setPadding(0, dp(14), 0, dp(6))
            })
            fun style(b: Button, on: Boolean) {
                b.background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(if (on) ACCENT else 0xFFFFFFFF.toInt())
                    setStroke(dp(1), if (on) ACCENT else 0xFFC5C6D0.toInt())
                }
                b.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xFF1B1B1F.toInt())
            }
            FocusPrefs.REASONS.chunked(2).forEach { pair ->
                val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEach { r ->
                    val b = Button(c).apply {
                        text = r; textSize = 14f; isAllCaps = false
                        minHeight = 0; minimumHeight = 0
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        stateListAnimator = null
                    }
                    style(b, false)
                    b.setOnClickListener {
                        reason = r
                        chips.forEach { x -> style(x, x === b) }
                        updateUse()
                    }
                    chips.add(b)
                    row.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
                body.addView(row)
            }
        }

        // ---------- หน้าต่าง ----------
        val builder = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setIcon(R.drawable.ic_focus)
            .setTitle("โหมดโฟกัสเปิดอยู่")
            .setView(body)
            .setCancelable(true) // แตะที่ว่างหรือกดย้อนกลับ = ไม่เปิดแอป
            .setOnCancelListener { onOk() }
            .setPositiveButton("ตกลง") { _, _ -> onOk() }
        if (!outOfOpens) {
            builder.setNegativeButton("ใช้แอป 5 นาที") { _, _ ->
                FocusPrefs.recordOpen(c, pkg, reason)
                onUseFiveMinutes()
            }
        }
        val dialog = builder.create()
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()

        // ปุ่ม "ใช้แอป 5 นาที" กดได้เมื่อรอครบ และเลือกเหตุผลแล้ว
        val use: Button? = dialog.getButton(DialogInterface.BUTTON_NEGATIVE)
        val handler = Handler(Looper.getMainLooper())
        updateUse = {
            use?.let { b ->
                val ready = waitLeft <= 0 && (!needReason || reason != null)
                b.isEnabled = ready
                b.alpha = if (ready) 1f else 0.4f
                b.text = when {
                    waitLeft > 0 -> "ใช้แอป 5 นาที ($waitLeft)"
                    needReason && reason == null -> "เลือกเหตุผลก่อน"
                    else -> "ใช้แอป 5 นาที"
                }
            }
        }
        val tick = object : Runnable {
            override fun run() {
                if (waitLeft > 0) {
                    waitLeft--
                    updateUse()
                    if (waitLeft > 0) handler.postDelayed(this, 1000)
                }
            }
        }
        updateUse()
        if (waitLeft > 0) handler.postDelayed(tick, 1000)
        dialog.setOnDismissListener { handler.removeCallbacks(tick) }

        // ตำแหน่ง: กลางจอแบบ Xiaomi (เปลี่ยนเป็นล่างจอได้ในหน้าตั้งค่า)
        dialog.window?.let { w ->
            val attrs = w.attributes
            attrs.gravity = if (FocusPrefs.dialogAtBottom(activity)) Gravity.BOTTOM else Gravity.CENTER
            attrs.y = 0
            w.attributes = attrs
            // พื้นหลังมืดขึ้นแบบ Xiaomi
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.6f)
        }
        return dialog
    }
}
