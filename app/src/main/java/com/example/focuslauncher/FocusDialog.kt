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
        return AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setIcon(R.drawable.ic_focus)
            .setTitle("โหมดโฟกัสเปิดอยู่")
            .setMessage(message)
            .setCancelable(false)
            .setNegativeButton("ใช้แอป 5 นาที") { _, _ -> onUseFiveMinutes() }
            .setPositiveButton("ตกลง") { _, _ -> onOk() }
            .show()
    }
}
