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

    /** ป้ายแจ้งเตือนตอนจอเทา (ค่าเริ่มต้น: ปิด = ไม่มีป้าย) */
    fun notifOn(c: Context) = sp(c).getBoolean("gray_notif", false)
    fun setNotifOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("gray_notif", v).apply(); notifKey = null; refresh(c) }
    private var notifKey: String? = null   // ป้ายที่แสดงล่าสุด กันส่งซ้ำทุก 5 วินาที

    fun appOn(c: Context, pkg: String) = sp(c).getBoolean("gray_app_$pkg", false)
    fun setAppOn(c: Context, pkg: String, v: Boolean) { sp(c).edit().putBoolean("gray_app_$pkg", v).apply(); refresh(c) }

    // ---------- ช่วงเวลา (หลายช่วง) ----------
    /** ช่วงเวลาหนึ่งช่วง: เริ่ม/สิ้นสุดเป็นนาทีนับจากเที่ยงคืน (เท่ากัน = ทั้งวัน), วันแบบ Calendar (1 = อาทิตย์ … 7 = เสาร์) */
    data class Slot(val start: Int, val end: Int, val days: Set<Int>)

    fun slots(c: Context): List<Slot> {
        val p = sp(c)
        val raw = p.getString("gray_slots", null)
        if (raw == null) {
            // ย้ายค่าจากเวอร์ชันเดิม (ช่วงเดียว) มาเป็นช่วงแรก
            val d = (p.getString("gray_days", "1,2,3,4,5,6,7") ?: "").split(",").mapNotNull { it.toIntOrNull() }.toSet()
            val one = listOf(Slot(p.getInt("gray_start", 0), p.getInt("gray_end", 0), d))
            saveSlots(c, one, false); return one
        }
        return try {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val ds = o.getJSONArray("d")
                Slot(o.getInt("s"), o.getInt("e"), (0 until ds.length()).map { ds.getInt(it) }.toSet())
            }
        } catch (e: Exception) { emptyList() }
    }

    fun saveSlots(c: Context, list: List<Slot>, doRefresh: Boolean = true) {
        val arr = org.json.JSONArray()
        list.forEach { sl -> arr.put(org.json.JSONObject().put("s", sl.start).put("e", sl.end)
            .put("d", org.json.JSONArray(sl.days.sorted()))) }
        sp(c).edit().putString("gray_slots", arr.toString()).apply()
        if (doRefresh) refresh(c)
    }

    fun fmt(min: Int) = String.format(Locale.US, "%02d:%02d", min / 60, min % 60)

    fun hasPermission(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    // ---------- โหมดวันหยุด: แทนช่วงปกติชั่วคราว 1–4 วัน แล้วปิดเอง ----------
    fun holStart(c: Context) = sp(c).getInt("gray_hol_s", 10 * 60)
    fun holEnd(c: Context) = sp(c).getInt("gray_hol_e", 22 * 60)
    fun holUntil(c: Context) = sp(c).getLong("gray_hol_until", 0L)
    fun holidayActive(c: Context): Boolean {
        val u = holUntil(c)
        if (u == 0L) return false
        if (System.currentTimeMillis() >= u) { sp(c).edit().remove("gray_hol_until").apply(); return false }
        return true
    }
    /** เริ่มวันหยุด n วัน (นับวันนี้เป็นวันแรก) ปิดเองตอน 08:30 หลังวันสุดท้าย */
    fun startHoliday(c: Context, n: Int, s: Int, e: Int) {
        val end = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 30); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            // ก่อน 08:30 นับเป็นวันเดียวกับเมื่อวาน (วันใหม่เริ่ม 08:30)
            add(Calendar.DAY_OF_MONTH, n.coerceIn(1, 4) - (if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) * 60 + Calendar.getInstance().get(Calendar.MINUTE) < 510) 1 else 0))
        }
        sp(c).edit().putLong("gray_hol_until", end.timeInMillis).putInt("gray_hol_s", s).putInt("gray_hol_e", e)
            .putInt("gray_hol_n", n).apply()
        refresh(c)
    }
    fun stopHoliday(c: Context) { sp(c).edit().remove("gray_hol_until").apply(); refresh(c) }
    /** เหลืออีกกี่วัน (รวมวันนี้) */
    fun holDaysLeft(c: Context): Int {
        val ms = holUntil(c) - System.currentTimeMillis()
        return if (ms <= 0) 0 else ((ms + 86_399_999L) / 86_400_000L).toInt()
    }

    // ---------- รอบ (ช่วงเวลาที่กำลังทำงาน) ----------
    /** ช่วงที่กำลังทำงาน: รหัสรอบ + เวลาสิ้นสุด */
    private data class Active(val id: String, val slot: Slot)

    private fun match(sl: Slot, tag: String, now: Calendar): String? {
        val s = sl.start; val e = sl.end; val d = sl.days
        val t = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val day = now.get(Calendar.DAY_OF_WEEK)
        fun id(cal: Calendar) = String.format(Locale.US, "%s-%04d%02d%02d-%04d-%04d", tag,
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), s, e)
        if (s == e) return if (day in d) id(now) else null            // ทั้งวัน
        if (s < e) return if (day in d && t >= s && t < e) id(now) else null
        // ข้ามเที่ยงคืน เช่น 22:00–06:00
        if (day in d && t >= s) return id(now)
        val prev = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
        return if (prev.get(Calendar.DAY_OF_WEEK) in d && t < e) id(prev) else null
    }

    private fun active(c: Context, now: Calendar = Calendar.getInstance()): Active? {
        if (holidayActive(c)) {
            val sl = Slot(holStart(c), holEnd(c), (1..7).toSet())
            return match(sl, "hol", now)?.let { Active(it, sl) }
        }
        slots(c).forEachIndexed { i, sl -> match(sl, "s$i", now)?.let { return Active(it, sl) } }
        return null
    }

    /** รหัสรอบปัจจุบัน หรือ null ถ้าตอนนี้อยู่นอกทุกช่วง */
    fun roundId(c: Context, now: Calendar = Calendar.getInstance()): String? = active(c, now)?.id

    /** เวลาสิ้นสุดของรอบนี้ (ข้อความ) */
    fun endText(c: Context): String {
        val sl = active(c)?.slot ?: return ""
        return if (sl.start == sl.end) "เที่ยงคืน" else fmt(sl.end) + " น."
    }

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
        val round = roundId(c)
        if (round == null) { // เทาช่วงท้าย: คืนสีเฉพาะรอบ 5 นาทีนี้
            sp(c).edit().putLong("gray_sess_skip_$pkg", FocusPrefs.graceUntil(c, pkg)).apply()
            refresh(c); return
        }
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

    /** ในช่วงเวลาที่ตั้ง = เทาเต็ม · นอกช่วง = เทาเฉพาะช่วงท้ายของรอบ 5 นาที */
    fun shouldGray(c: Context, pkg: String?): Boolean {
        if (pkg == null || !isOn(c) || !hasPermission(c) || !appOn(c, pkg)) return false
        if (pkg !in FocusPrefs.distracting(c)) return false // เอาออกแล้วหรือพักไว้
        if (roundId(c) != null) return !isOffThisRound(c) && pkg !in tempExceptions(c)
        return endingGray(c, pkg)
    }

    // ---------- เทาช่วงท้าย (นอกช่วงเวลา) ----------
    const val REPEAT_MS = 10 * 60_000L
    private const val LATE_MS = 8_000L   // หมดเวลาแล้วแต่ยังไม่ทันพากลับโฮม ให้เทาค้างไว้ ไม่ให้สีแวบกลับมา

    fun tailOn(c: Context) = sp(c).getBoolean("gray_tail_on", false)
    fun setTailOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("gray_tail_on", v).apply(); refresh(c) }
    fun tailSeconds(c: Context) = sp(c).getInt("gray_tail_sec", 60)
    fun setTailSeconds(c: Context, v: Int) { sp(c).edit().putInt("gray_tail_sec", v).apply(); refresh(c) }
    fun repeatOn(c: Context) = sp(c).getBoolean("gray_repeat_on", false)
    fun setRepeatOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("gray_repeat_on", v).apply(); refresh(c) }

    /** เริ่มรอบ 5 นาที: ถ้ารอบก่อนเพิ่งหมดไม่เกิน 10 นาที ถือว่าเข้าซ้ำเร็ว */
    fun onSessionStart(c: Context, pkg: String, until: Long) {
        val p = sp(c)
        val lastEnd = p.getLong("gray_sess_end_$pkg", 0L)
        val repeat = lastEnd > 0 && System.currentTimeMillis() - lastEnd in 0..REPEAT_MS
        p.edit().putLong("gray_sess_end_$pkg", until).putBoolean("gray_sess_repeat_$pkg", repeat).commit()
    }

    private fun inSession(c: Context, pkg: String) =
        FocusPrefs.isFocusOn(c) && pkg in FocusPrefs.distracting(c) && FocusPrefs.graceUntil(c, pkg) > 0

    private fun endingGray(c: Context, pkg: String): Boolean {
        if (!inSession(c, pkg)) return false
        val until = FocusPrefs.graceUntil(c, pkg)
        val left = until - System.currentTimeMillis()
        if (left < -LATE_MS || sp(c).getLong("gray_sess_skip_$pkg", 0L) == until) return false
        if (repeatOn(c) && sp(c).getBoolean("gray_sess_repeat_$pkg", false)) return true
        return tailOn(c) && left <= tailSeconds(c) * 1000L
    }

    /** อีกกี่มิลลิวินาทีต้องเช็กใหม่ (ให้เริ่มเทาและหมดเวลาตรงเวลา ไม่เกิน 5 วินาที) */
    fun nextCheckMs(c: Context, pkg: String?): Long {
        if (pkg == null || FocusPrefs.graceUntil(c, pkg) <= 0) return 5_000L
        val left = FocusPrefs.graceUntil(c, pkg) - System.currentTimeMillis()
        return listOf(left, left - tailSeconds(c) * 1000L).filter { it > 0 }.map { it + 50 }
            .plus(5_000L).min()
    }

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
        // แสดงเฉพาะตอนจอเทาจริง และเมื่อเปิดสวิตช์ป้ายไว้
        if (!notifOn(c) || !gray || pkg == null) { nm.cancel(NOTIF_ID); notifKey = null; return }
        if (notifKey == pkg) return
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
        b.setContentTitle("${label(c, pkg)} เป็นจอเทา")
        b.addAction(android.app.Notification.Action.Builder(null, "คืนสีรอบนี้", action(ACTION_EXCEPT, 1)).build())
        notifKey = pkg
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
