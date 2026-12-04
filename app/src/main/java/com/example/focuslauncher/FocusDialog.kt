package com.example.focuslauncher

import android.app.Activity
import android.app.AlertDialog

/** หน้าต่างแบบเดียวกับ Xiaomi: "โหมดโฟกัสเปิดอยู่" + ปุ่ม "ใช้แอป 5 นาที" / "ตกลง" */
object FocusDialog {
    fun show(
        activity: Activity,
        appLabel: String,
        timeUp: Boolean,
        onUseFiveMinutes: () -> Unit,
        onOk: () -> Unit,
    ): AlertDialog {
        val message = if (timeUp) {
            "ครบ 5 นาทีแล้ว ได้เวลากลับไปโฟกัส\nหยุดแอป $appLabel ไว้ชั่วคราวในขณะนี้"
        } else {
            "หยุดแอป $appLabel และแอปอื่นๆ ที่ทำให้คุณเสียสมาธิไว้ชั่วคราวในขณะนี้"
        }
        val dialog = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setIcon(R.drawable.ic_focus)
            .setTitle("โหมดโฟกัสเปิดอยู่")
            .setMessage(message)
            .setCancelable(true) // แตะที่ว่างหรือกดย้อนกลับ = ไม่เปิดแอป
            .setOnCancelListener { onOk() }
            .setNegativeButton("ใช้แอป 5 นาที") { _, _ -> onUseFiveMinutes() }
            .setPositiveButton("ตกลง") { _, _ -> onOk() }
            .create()
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        // ตำแหน่ง: กลางจอแบบ Xiaomi (เปลี่ยนเป็นล่างจอได้ในหน้าตั้งค่า)
        dialog.window?.let { w ->
            val attrs = w.attributes
            attrs.gravity = if (FocusPrefs.dialogAtBottom(activity)) android.view.Gravity.BOTTOM else android.view.Gravity.CENTER
            attrs.y = 0
            w.attributes = attrs
            // พื้นหลังมืดขึ้นแบบ Xiaomi
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.6f)
        }
        return dialog
    }
}
