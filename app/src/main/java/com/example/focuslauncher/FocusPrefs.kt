package com.example.focuslauncher

import android.content.Context
import android.content.SharedPreferences

/** เก็บสถานะโหมดโฟกัส, รายการแอปที่ทำให้เสียสมาธิ และเวลาผ่อนผัน 5 นาทีของแต่ละแอป */
object FocusPrefs {
    const val GRACE_MS = 5 * 60 * 1000L

    private const val KEY_ON = "focus_on"
    private const val KEY_APPS = "distracting_apps"
    private const val GRACE_PREFIX = "grace_"

    private fun sp(c: Context): SharedPreferences {
        val p = c.applicationContext.getSharedPreferences("focus", Context.MODE_PRIVATE)
        if (!p.getBoolean("seeded", false)) seedDefaults(p)
        return p
    }

    // ติดตั้งครั้งแรก: เลือก Facebook, TikTok, X ไว้ให้ และ TikTok รอ 10 วิ + 7 ครั้ง/วัน
    private val TIKTOK = listOf("com.ss.android.ugc.trill", "com.zhiliaoapp.musically")
    private fun seedDefaults(p: SharedPreferences) {
        val e = p.edit().putBoolean("seeded", true)
        if (!p.contains(KEY_APPS)) {
            e.putStringSet(KEY_APPS, setOf("com.facebook.katana", "com.twitter.android") + TIKTOK)
            for (t in TIKTOK) e.putBoolean("wait_on_$t", true).putInt("wait_sec_$t", 10)
                .putBoolean("limit_on_$t", true).putInt("limit_day_$t", 7)
        }
        e.commit()
    }

    // ---------- แรงต้านก่อนเปิดแอป (ตั้งแยกรายแอป ค่าเริ่มต้นปิดทุกแอป) ----------
    fun waitOn(c: Context, pkg: String) = sp(c).getBoolean("wait_on_$pkg", false)
    fun setWaitOn(c: Context, pkg: String, v: Boolean) { sp(c).edit().putBoolean("wait_on_$pkg", v).apply() }
    fun waitSeconds(c: Context, pkg: String) = sp(c).getInt("wait_sec_$pkg", 10)
    fun setWaitSeconds(c: Context, pkg: String, v: Int) { sp(c).edit().putInt("wait_sec_$pkg", v).apply() }

    fun limitOn(c: Context, pkg: String) = sp(c).getBoolean("limit_on_$pkg", false)
    fun setLimitOn(c: Context, pkg: String, v: Boolean) { sp(c).edit().putBoolean("limit_on_$pkg", v).apply() }
    fun limitPerDay(c: Context, pkg: String) = sp(c).getInt("limit_day_$pkg", 7)
    fun setLimitPerDay(c: Context, pkg: String, v: Int) { sp(c).edit().putInt("limit_day_$pkg", v).apply() }

    // ช่วงเวลาที่จำกัดครั้ง (ปิด = ทั้งวัน)
    fun limitWinOn(c: Context, pkg: String) =
        sp(c).getBoolean("limit_win_$pkg", false) && limitStart(c, pkg) != limitEnd(c, pkg)
    fun limitStart(c: Context, pkg: String) = sp(c).getInt("limit_from_$pkg", 8 * 60 + 30)
    fun limitEnd(c: Context, pkg: String) = sp(c).getInt("limit_to_$pkg", 16 * 60)
    fun setLimitWinOn(c: Context, pkg: String, v: Boolean) { sp(c).edit().putBoolean("limit_win_$pkg", v).apply() }
    fun setLimitRange(c: Context, pkg: String, from: Int, to: Int) {
        sp(c).edit().putInt("limit_from_$pkg", from).putInt("limit_to_$pkg", to).apply()
    }
    fun limitRangeText(c: Context, pkg: String) =
        GrayMode.fmt(limitStart(c, pkg)) + "–" + GrayMode.fmt(limitEnd(c, pkg))

    /** เวลาเริ่มของช่วงจำกัดที่กำลังอยู่ตอนนี้ (null = อยู่นอกช่วง) รองรับช่วงข้ามเที่ยงคืน */
    private fun limitWindowStart(c: Context, pkg: String): Long? {
        val from = limitStart(c, pkg); val to = limitEnd(c, pkg)
        val cal = java.util.Calendar.getInstance()
        val m = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        if (from < to) { if (m < from || m >= to) return null }
        else if (m < to) cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
        else if (m < from) return null
        cal.set(java.util.Calendar.HOUR_OF_DAY, from / 60); cal.set(java.util.Calendar.MINUTE, from % 60)
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** ตอนนี้ต้องนับ/จำกัดครั้งไหม */
    fun limitActive(c: Context, pkg: String) =
        limitOn(c, pkg) && (!limitWinOn(c, pkg) || limitWindowStart(c, pkg) != null)

    private fun openTimes(c: Context, pkg: String): List<Long> =
        (sp(c).getString("open_times_$pkg", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }

    /** ใช้ไปแล้วกี่ครั้งในช่วงที่จำกัด (หรือทั้งวันถ้าไม่ได้ตั้งช่วง) */
    fun limitUsed(c: Context, pkg: String): Int {
        if (!limitWinOn(c, pkg)) return opensToday(c, pkg)
        val start = limitWindowStart(c, pkg) ?: return 0
        return openTimes(c, pkg).count { it >= start }
    }

    fun reasonOn(c: Context, pkg: String) = sp(c).getBoolean("reason_on_$pkg", false)
    fun setReasonOn(c: Context, pkg: String, v: Boolean) { sp(c).edit().putBoolean("reason_on_$pkg", v).apply() }
    val REASONS = listOf("ตอบข้อความ", "หาข้อมูล", "พักสมอง", "เบื่อ")

    /** สรุปเงื่อนไขของแอปนี้ เช่น "รอ 10 วิ · 7 ครั้ง/วัน · เหตุผล" (ว่าง = แบบปกติ) */
    fun frictionSummary(c: Context, pkg: String): String = listOfNotNull(
        if (waitOn(c, pkg)) "รอ ${waitSeconds(c, pkg)} วิ" else null,
        if (limitOn(c, pkg)) (if (limitWinOn(c, pkg)) "${limitPerDay(c, pkg)} ครั้ง " + limitRangeText(c, pkg) else "${limitPerDay(c, pkg)} ครั้ง/วัน") else null,
        if (reasonOn(c, pkg)) "เลือกเหตุผล" else null,
        if (GrayMode.appOn(c, pkg)) "จอเทา" else null,
    ).joinToString(" · ")

    /** วันใหม่เริ่ม 08:30 (เปิดดึกๆ ยังนับเป็นวันเดิม) */
    fun dayKey(): String {
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.MINUTE, -(8 * 60 + 30))
        return String.format(java.util.Locale.US, "%04d%02d%02d",
            cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
    }

    fun opensToday(c: Context, pkg: String) = sp(c).getInt("opens_${dayKey()}_$pkg", 0)

    /** บันทึกการกด "ใช้แอป 5 นาที" + เหตุผล แล้วล้างข้อมูลของวันก่อนๆ */
    fun recordOpen(c: Context, pkg: String, reason: String?) {
        val day = dayKey()
        val p = sp(c)
        val e = p.edit()
        p.all.keys.filter { (it.startsWith("opens_") || it.startsWith("reason_")) && !it.contains("_${day}_") }.forEach { e.remove(it) }
        e.putInt("opens_${day}_$pkg", p.getInt("opens_${day}_$pkg", 0) + 1)
        val now = System.currentTimeMillis()
        e.putString("open_times_$pkg", (openTimes(c, pkg).filter { now - it < 48 * 3_600_000L } + now).joinToString(","))
        if (reason != null) e.putInt("reason_${day}_${pkg}_$reason", p.getInt("reason_${day}_${pkg}_$reason", 0) + 1)
        e.commit()
    }

    fun reasonsToday(c: Context, pkg: String): Map<String, Int> {
        val day = dayKey()
        return REASONS.associateWith { sp(c).getInt("reason_${day}_${pkg}_$it", 0) }.filterValues { it > 0 }
    }

    fun dialogAtBottom(c: Context) = sp(c).getBoolean("dialog_bottom", false)
    fun setDialogAtBottom(c: Context, v: Boolean) { sp(c).edit().putBoolean("dialog_bottom", v).apply() }

    fun quietAfterHome(c: Context) = sp(c).getBoolean("quiet_after_home", true)
    fun setQuietAfterHome(c: Context, v: Boolean) { sp(c).edit().putBoolean("quiet_after_home", v).apply() }
    /** ป้าย "หมดเวลา" สั้นๆ 1 วิ ตอนครบ 5 นาที (ค่าเริ่มต้น: ปิด = ไม่มีป้าย) */
    fun timeUpToast(c: Context) = sp(c).getBoolean("timeup_toast", false)
    fun setTimeUpToast(c: Context, v: Boolean) { sp(c).edit().putBoolean("timeup_toast", v).apply() }

    fun isFocusOn(c: Context) = sp(c).getBoolean(KEY_ON, false)

    fun setFocusOn(c: Context, on: Boolean) {
        val e = sp(c).edit().putBoolean(KEY_ON, on)
        // เปิด/ปิดใหม่ทุกครั้งให้ล้างเวลาผ่อนผันเก่า
        sp(c).all.keys.filter { it.startsWith(GRACE_PREFIX) }.forEach { e.remove(it) }
        e.apply()
        ShortcutHelper.refresh(c)
        FocusWidget.updateAll(c)
    }

    /** แอปทั้งหมดในรายการ "เลือกแล้ว" รวมแอปที่พักไว้ */
    fun chosen(c: Context): Set<String> =
        sp(c).getStringSet(KEY_APPS, emptySet())?.toSet() ?: emptySet()

    /** แอปที่โฟกัสทำงานด้วยตอนนี้ (ไม่รวมแอปที่พักไว้) */
    fun distracting(c: Context): Set<String> = chosen(c).filterNot { isPaused(c, it) }.toSet()

    // ---------- พักแอปไว้ชั่วคราว (ยังอยู่ในรายการ ค่าที่ตั้งไว้ไม่หาย) ----------
    private const val PAUSE_PREFIX = "pause_until_"
    fun pauseUntil(c: Context, pkg: String) = sp(c).getLong(PAUSE_PREFIX + pkg, 0L)
    fun isPaused(c: Context, pkg: String) = System.currentTimeMillis() < pauseUntil(c, pkg)

    /** until = Long.MAX_VALUE คือพักจนกว่าจะเปิดเอง, 0 = เลิกพัก */
    fun setPause(c: Context, pkg: String, until: Long) {
        val e = sp(c).edit()
        if (until > 0) e.putLong(PAUSE_PREFIX + pkg, until) else e.remove(PAUSE_PREFIX + pkg)
        e.commit()
        ShortcutHelper.refresh(c); FocusWidget.updateAll(c); GrayMode.refresh(c)
    }

    /** 08:30 ครั้งถัดไป */
    fun nextDayStart(): Long = java.util.Calendar.getInstance().apply {
        val past = get(java.util.Calendar.HOUR_OF_DAY) * 60 + get(java.util.Calendar.MINUTE) >= 510
        if (past) add(java.util.Calendar.DAY_OF_MONTH, 1)
        set(java.util.Calendar.HOUR_OF_DAY, 8); set(java.util.Calendar.MINUTE, 30)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** หมดเวลาพักแล้ว: ล้างค่าและให้ไอคอนกลับเป็นสีเทา */
    fun clearExpiredPauses(c: Context) {
        chosen(c).filter { val u = pauseUntil(c, it); u > 0 && u <= System.currentTimeMillis() }
            .forEach { setPause(c, it, 0L) }
    }

    fun setDistracting(c: Context, pkg: String, selected: Boolean) {
        val set = chosen(c).toMutableSet()
        if (selected) set.add(pkg) else set.remove(pkg)
        sp(c).edit().putStringSet(KEY_APPS, set).remove(PAUSE_PREFIX + pkg).commit()
        GrayMode.refresh(c)
        ShortcutHelper.refresh(c)
        FocusWidget.updateAll(c)
    }

    /** แอปนี้ควรแสดงเป็นสีเทาไหม (ระหว่างใช้ 5 นาทีจะเป็นสีปกติ) */
    fun isDimmed(c: Context, pkg: String) =
        isFocusOn(c) && pkg in distracting(c) && System.currentTimeMillis() >= graceUntil(c, pkg)

    fun graceUntil(c: Context, pkg: String) = sp(c).getLong(GRACE_PREFIX + pkg, 0L)

    fun grantGrace(c: Context, pkg: String) {
        val until = System.currentTimeMillis() + GRACE_MS
        GrayMode.onSessionStart(c, pkg, until) // ต้องมาก่อนบันทึกรอบใหม่: เช็กว่าเข้าซ้ำเร็วไหม
        sp(c).edit().putLong(GRACE_PREFIX + pkg, until).commit()
        GrayMode.refresh(c)
        FocusWidget.updateAll(c)
        FocusWidget.scheduleRefresh(c, until + 1000)
    }

    fun clearGrace(c: Context, pkg: String) {
        sp(c).edit().remove(GRACE_PREFIX + pkg).commit()
        FocusWidget.updateAll(c)
    }

    /** ใช้ช่วงผ่อนผันไปแล้วและหมดเวลา (ใช้เปลี่ยนข้อความเป็น "ครบ 5 นาทีแล้ว") */
    fun graceExpired(c: Context, pkg: String): Boolean {
        val until = graceUntil(c, pkg)
        return until > 0 && System.currentTimeMillis() >= until
    }

    /** ต้องแสดงหน้าต่างโหมดโฟกัสก่อนเปิดแอปนี้ไหม */
    fun isBlocked(c: Context, pkg: String) =
        isDimmed(c, pkg) && System.currentTimeMillis() >= graceUntil(c, pkg)
}
