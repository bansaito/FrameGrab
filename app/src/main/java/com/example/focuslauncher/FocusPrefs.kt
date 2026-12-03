package com.example.focuslauncher

import android.content.Context
import android.content.SharedPreferences

/** เก็บสถานะโหมดโฟกัส, รายการแอปที่ทำให้เสียสมาธิ และเวลาผ่อนผัน 5 นาทีของแต่ละแอป */
object FocusPrefs {
    const val GRACE_MS = 5 * 60 * 1000L

    private const val KEY_ON = "focus_on"
    private const val KEY_APPS = "distracting_apps"
    private const val GRACE_PREFIX = "grace_"

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("focus", Context.MODE_PRIVATE)

    fun dialogAtBottom(c: Context) = sp(c).getBoolean("dialog_bottom", false)
    fun setDialogAtBottom(c: Context, v: Boolean) { sp(c).edit().putBoolean("dialog_bottom", v).apply() }

    fun quietAfterHome(c: Context) = sp(c).getBoolean("quiet_after_home", true)
    fun setQuietAfterHome(c: Context, v: Boolean) { sp(c).edit().putBoolean("quiet_after_home", v).apply() }

    fun isFocusOn(c: Context) = sp(c).getBoolean(KEY_ON, false)

    fun setFocusOn(c: Context, on: Boolean) {
        val e = sp(c).edit().putBoolean(KEY_ON, on)
        // เปิด/ปิดใหม่ทุกครั้งให้ล้างเวลาผ่อนผันเก่า
        sp(c).all.keys.filter { it.startsWith(GRACE_PREFIX) }.forEach { e.remove(it) }
        e.apply()
        ShortcutHelper.refresh(c)
        FocusWidget.updateAll(c)
    }

    fun distracting(c: Context): Set<String> =
        sp(c).getStringSet(KEY_APPS, emptySet())?.toSet() ?: emptySet()

    fun setDistracting(c: Context, pkg: String, selected: Boolean) {
        val set = distracting(c).toMutableSet()
        if (selected) set.add(pkg) else set.remove(pkg)
        sp(c).edit().putStringSet(KEY_APPS, set).commit()
        ShortcutHelper.refresh(c)
        FocusWidget.updateAll(c)
    }

    /** แอปนี้ควรแสดงเป็นสีเทาไหม (ระหว่างใช้ 5 นาทีจะเป็นสีปกติ) */
    fun isDimmed(c: Context, pkg: String) =
        isFocusOn(c) && pkg in distracting(c) && System.currentTimeMillis() >= graceUntil(c, pkg)

    fun graceUntil(c: Context, pkg: String) = sp(c).getLong(GRACE_PREFIX + pkg, 0L)

    fun grantGrace(c: Context, pkg: String) {
        val until = System.currentTimeMillis() + GRACE_MS
        sp(c).edit().putLong(GRACE_PREFIX + pkg, until).commit()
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
