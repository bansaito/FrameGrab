package com.example.focuslauncher

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Icon

/**
 * ไอคอนทางลัดบนหน้าโฮมของ Xiaomi (หรือหน้าโฮมไหนก็ได้)
 * แตะแล้วเข้า ShortcutActivity ก่อน เพื่อถามก่อนเปิดแอปจริง
 * ไอคอนเป็นสีเทาเฉพาะตอนเปิดโฟกัส
 */
object ShortcutHelper {
    private const val PREFIX = "focus_"

    private fun sm(c: Context) = c.getSystemService(ShortcutManager::class.java)

    fun isSupported(c: Context) = sm(c)?.isRequestPinShortcutSupported == true

    fun isPinned(c: Context, pkg: String) =
        sm(c)?.pinnedShortcuts?.any { it.id == PREFIX + pkg } == true

    /** ขอวางไอคอนบนหน้าโฮม (ระบบจะถามยืนยัน) */
    fun requestPin(c: Context, pkg: String): Boolean {
        val info = build(c, pkg) ?: return false
        return sm(c)?.requestPinShortcut(info, null) == true
    }

    /** อัปเดตสีไอคอนทุกตัวที่ปักไว้ ให้ตรงกับสถานะโฟกัส */
    fun refresh(c: Context) {
        val m = sm(c) ?: return
        val infos = m.pinnedShortcuts
            .filter { it.id.startsWith(PREFIX) }
            .mapNotNull { build(c, it.id.removePrefix(PREFIX)) }
        if (infos.isNotEmpty()) {
            try { m.updateShortcuts(infos) } catch (_: Exception) {}
        }
    }

    private fun build(c: Context, pkg: String): ShortcutInfo? {
        val pm = c.packageManager
        val appInfo = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { return null }
        val label = pm.getApplicationLabel(appInfo).toString()
        val gray = FocusPrefs.isFocusOn(c) && pkg in FocusPrefs.distracting(c)

        val intent = Intent(c, ShortcutActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(ShortcutActivity.EXTRA_PKG, pkg)
        }
        return ShortcutInfo.Builder(c, PREFIX + pkg)
            .setShortLabel(label)
            .setIcon(Icon.createWithBitmap(iconBitmap(c, pkg, gray)))
            .setIntent(intent)
            .build()
    }

    private fun iconBitmap(c: Context, pkg: String, gray: Boolean): Bitmap {
        val d = c.packageManager.getApplicationIcon(pkg)
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        if (gray) {
            d.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            d.alpha = 150
        }
        d.draw(canvas)
        d.colorFilter = null
        d.alpha = 255
        return bmp
    }
}
