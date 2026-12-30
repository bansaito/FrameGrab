package com.example.focuslauncher

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.util.Calendar
import java.util.Locale

/**
 * โหมดจอเทาเฉพาะแอป: เปิดแอปที่เลือกในช่วงเวลาที่ตั้งไว้ ทั้งจอเป็นขาวดำ ออกจากแอปแล้วกลับเป็นสีปกติ
 * ใช้ตัวปรับสีของระบบ (โหมดขาวดำ) ต้องให้สิทธิ์ WRITE_SECURE_SETTINGS ผ่าน ADB ครั้งเดียว:
 *   adb shell pm grant com.example.focuslauncher android.permission.WRITE_SECURE_SETTINGS
 *
 * ยกเว้นรอบนี้: คืนสีแอปเฉพาะช่วงเวลารอบนี้ ไม่บันทึก ล้างเองเมื่อหมดรอบ / กด "ปิดจอเทาเดี๋ยวนี้" / เริ่มรอบใหม่
 */
object GrayMode {
    const val ADB_COMMAND = "adb shell pm grant com.example.focuslauncher android.permission.WRITE_SECURE_SETTINGS"
    private const val CHANNEL = "gray"
    private const val NOTIF_ID = 4201
    const val ACTION_EXCEPT = "com.example.focuslauncher.GRAY_EXCEPT"
    const val ACTION_OFF_NOW = "com.example.focuslauncher.GRAY_OFF_NOW"

    private const val K_DALTON_ON = "accessibility_display_daltonizer_enabled"
    private const val K_DALTON_MODE = "accessibility_display_daltonizer"
    private const val MONOCHROMACY = 0

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("focus", Context.MODE_PRIVATE)

    // ---------- ตั้งค่า ----------
    fun isOn(c: Context) = sp(c).getBoolean("gray_on", false)
    fun setOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("gray_on", v).apply(); refresh(c) }

    fun appOn(c: Context, pkg: String) = sp(c).getBoolean("gray_app_$pkg", false)
    fun setAppOn(c: Context, pkg: String, v: Boolean) { sp(c).edit().putBoolean("gray_app_$pkg", v).apply(); refresh(c) }

    /** วันในสัปดาห์แบบ Calendar (1 = อาทิตย์ … 7 = เสาร์) ค่าเริ่มต้นทุกวัน */
    fun days(c: Context): Set<Int> =
        (sp(c).getString("gray_days", "1,2,3,4,5,6,7") ?: "").split(",").mapNotNull { it.toIntOrNull() }.toSet()
    fun setDays(c: Context, d: Set<Int>) { sp(c).edit().putString("gray_days", d.sorted().joinToString(",")).apply(); refresh(c) }

    /** เวลาเริ่ม/สิ้นสุด (นาทีนับจากเที่ยงคืน) เริ่ม = สิ้นสุด แปลว่าทั้งวัน */
    fun start(c: Context) = sp(c).getInt("gray_start", 0)
    fun end(c: Context) = sp(c).getInt("gray_end", 0)
    fun setTimes(c: Context, s: Int, e: Int) { sp(c).edit().putInt("gray_start", s).putInt("gray_end", e).apply(); refresh(c) }

    fun fmt(min: Int) = String.format(Locale.US, "%02d:%02d", min / 60, min % 60)

    fun hasPermission(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    // ---------- รอบ (ช่วงเวลาที่กำลังทำงาน) ----------
    /** รหัสรอบปัจจุบัน (วันเวลาเริ่มของรอบ) หรือ null ถ้าตอนนี้อยู่นอกช่วงเวลา */
    fun roundId(c: Context, now: Calendar = Calendar.getInstance()): String? {
        val s = start(c); val e = end(c); val d = days(c)
        val t = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val day = now.get(Calendar.DAY_OF_WEEK)
        fun id(cal: Calendar) = String.format(Locale.US, "%04d%02d%02d-%04d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), s)
        if (s == e) return if (day in d) id(now) else null            // ทั้งวัน
        if (s < e) return if (day in d && t >= s && t < e) id(now) else null
        // ข้ามเที่ยงคืน เช่น 22:00–06:00
        if (day in d && t >= s) return id(now)
        val prev = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
        return if (prev.get(Calendar.DAY_OF_WEEK) in d && t < e) id(prev) else null
    }

    /** เวลาสิ้นสุดของรอบนี้ (ข้อความ) */
    fun endText(c: Context) = if (start(c) == end(c)) "เที่ยงคืน" else fmt(end(c)) + " น."

    // ---------- ยกเว้นรอบนี้ (ไม่บันทึกข้ามรอบ) ----------
    fun tempExceptions(c: Context): Set<String> {
        val round = roundId(c)
        val p = sp(c)
        if (round == null || p.getString("gray_ex_round", null) != round) {
            if (p.contains("gray_ex")) p.edit().remove("gray_ex").remove("gray_ex_round").apply()
            return emptySet()
        }
        return p.getStringSet("gray_ex", emptySet())?.toSet() ?: emptySet()
    }

    fun addTempException(c: Context, pkg: String) {
        val round = roundId(c) ?: return
        val set = tempExceptions(c).toMutableSet().apply { add(pkg) }
        sp(c).edit().putStringSet("gray_ex", set).putString("gray_ex_round", round).apply()
        refresh(c)
    }

    fun removeTempException(c: Context, pkg: String) {
        val set = tempExceptions(c).toMutableSet().apply { remove(pkg) }
        sp(c).edit().putStringSet("gray_ex", set).apply()
        refresh(c)
    }

    /** ปิดจอเทาเดี๋ยวนี้: ปิดทั้งรอบนี้ และล้างรายการยกเว้นรอบนี้ (รอบหน้าเปิดเอง) */
    fun offThisRound(c: Context) {
        val round = roundId(c) ?: return
        sp(c).edit().putString("gray_off_round", round).remove("gray_ex").remove("gray_ex_round").apply()
        refresh(c)
    }

    fun resumeThisRound(c: Context) { sp(c).edit().remove("gray_off_round").apply(); refresh(c) }

    fun isOffThisRound(c: Context): Boolean {
        val round = roundId(c) ?: return false
        return sp(c).getString("gray_off_round", null) == round
    }

    /** โหมดกำลังทำงานรอบนี้ไหม (เปิดอยู่ + ในช่วงเวลา + ไม่ได้กดปิดรอบนี้) */
    fun roundActive(c: Context) = isOn(c) && roundId(c) != null && !isOffThisRound(c)

    // ---------- แอปที่อยู่หน้าจอ ----------
    fun currentPkg(c: Context): String? = sp(c).getString("gray_current", null)

    /** เรียกจากตัวตรวจจับแอปทุกครั้งที่เปลี่ยนแอป (null = หน้าโฮม) */
    fun onForeground(c: Context, pkg: String?) {
        sp(c).edit().putString("gray_current", pkg).apply()
        refresh(c)
    }

    fun shouldGray(c: Context, pkg: String?): Boolean =
        pkg != null && roundActive(c) && hasPermission(c) && appOn(c, pkg) && pkg !in tempExceptions(c)

    /** ปรับสีจอให้ตรงสถานะ แล้วอัปเดตการแจ้งเตือน */
    fun refresh(c: Context) {
        val pkg = currentPkg(c)
        val gray = shouldGray(c, pkg)
        applyGray(c, gray)
        updateNotification(c, pkg, gray)
    }

    // ---------- เปลี่ยนสีจอ (เก็บค่าเดิมไว้คืน) ----------
    fun applyGray(c: Context, on: Boolean) {
        if (!hasPermission(c)) return
        val p = sp(c)
        val active = p.getBoolean("gray_applied", false)
        val cr = c.contentResolver
        try {
            if (on && !active) {
                p.edit()
                    .putInt("gray_prev_on", Settings.Secure.getInt(cr, K_DALTON_ON, 0))
                    .putInt("gray_prev_mode", Settings.Secure.getInt(cr, K_DALTON_MODE, -1))
                    .putBoolean("gray_applied", true).commit()
                Settings.Secure.putInt(cr, K_DALTON_MODE, MONOCHROMACY)
                Settings.Secure.putInt(cr, K_DALTON_ON, 1)
            } else if (!on && active) {
                val prevOn = p.getInt("gray_prev_on", 0)
                val prevMode = p.getInt("gray_prev_mode", -1)
                if (prevMode >= 0) Settings.Secure.putInt(cr, K_DALTON_MODE, prevMode)
                Settings.Secure.putInt(cr, K_DALTON_ON, prevOn)
                p.edit().putBoolean("gray_applied", false).commit()
            }
        } catch (e: Exception) {}
    }

    // ---------- การแจ้งเตือนระหว่างรอบ ----------
    private fun label(c: Context, pkg: String) = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun updateNotification(c: Context, pkg: String?, gray: Boolean) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (!roundActive(c) || !hasPermission(c)) { nm.cancel(NOTIF_ID); return }
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "จอเทาเฉพาะแอป", NotificationManager.IMPORTANCE_LOW))

        fun action(act: String, code: Int) = PendingIntent.getBroadcast(
            c, code, Intent(c, GrayReceiver::class.java).setAction(act),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val b = android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_focus_tile)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, SettingsActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        if (gray && pkg != null) {
            val name = label(c, pkg)
            b.setContentTitle("จอเทา: $name").setContentText("ถึง ${endText(c)} · คืนสีได้เฉพาะรอบนี้")
            b.addAction(android.app.Notification.Action.Builder(null, "คืนสี $name รอบนี้", action(ACTION_EXCEPT, 1)).build())
        } else {
            b.setContentTitle("โหมดจอเทาทำงานอยู่").setContentText("แอปที่เลือกจะเป็นขาวดำถึง ${endText(c)}")
        }
        b.addAction(android.app.Notification.Action.Builder(null, "ปิดจอเทาเดี๋ยวนี้", action(ACTION_OFF_NOW, 2)).build())
        try { nm.notify(NOTIF_ID, b.build()) } catch (e: Exception) {}
    }
}

/** ปุ่มบนการแจ้งเตือน: คืนสีแอปนี้รอบนี้ / ปิดจอเทาเดี๋ยวนี้ */
class GrayReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            GrayMode.ACTION_EXCEPT -> GrayMode.currentPkg(c)?.let { GrayMode.addTempException(c, it) }
            GrayMode.ACTION_OFF_NOW -> GrayMode.offThisRound(c)
        }
    }
}
