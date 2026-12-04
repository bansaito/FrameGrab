package com.example.focuslauncher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews

/**
 * วิดเจ็ตขนาด 1x1 ที่หน้าตาเหมือนไอคอนแอป
 * - เป็นสีเทาเฉพาะตอนเปิดโฟกัส
 * - แตะแล้วเข้า ShortcutActivity เพื่อถามก่อนเปิดแอปจริง
 * - ไม่มีไอคอนเล็กของแอปเราติดที่มุม (ต่างจากทางลัด)
 */
class FocusWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_PINNED = "com.example.focuslauncher.WIDGET_PINNED"
        const val ACTION_REFRESH = "com.example.focuslauncher.WIDGET_REFRESH"

        /** ตั้งเวลาให้ไอคอนกลับเป็นสีเทาเมื่อหมด 5 นาที (เผื่อไม่ได้เปิดการตรวจจับแอป) */
        fun scheduleRefresh(c: Context, atMillis: Long) {
            val am = c.getSystemService(android.app.AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                c, 9001,
                Intent(c, FocusWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAndAllowWhileIdle(android.app.AlarmManager.RTC, atMillis, pi)
        }
        const val EXTRA_PKG = "pkg"

        private fun sp(c: Context) =
            c.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

        fun setPkg(c: Context, id: Int, pkg: String) {
            sp(c).edit().putString("w_$id", pkg).commit()
        }

        fun pkgOf(c: Context, id: Int): String? = sp(c).getString("w_$id", null)

        /** เก็บแอป+การปรับแต่งไว้ก่อนขอวางวิดเจ็ต แล้วค่อยผูกกับวิดเจ็ตที่ถูกวางจริง */
        fun setPending(c: Context, pkg: String, style: IconStyle) {
            IconStyle.save(c, -1, style)
            sp(c).edit().putString("pending_pkg", pkg).putLong("pending_time", System.currentTimeMillis()).commit()
        }

        fun takePending(c: Context): String? {
            val p = sp(c)
            val pkg = p.getString("pending_pkg", null) ?: return null
            val fresh = System.currentTimeMillis() - p.getLong("pending_time", 0) < 3 * 60 * 1000
            p.edit().remove("pending_pkg").remove("pending_time").commit()
            return if (fresh) pkg else null
        }

        fun assign(c: Context, id: Int, pkg: String) {
            setPkg(c, id, pkg)
            IconStyle.save(c, id, IconStyle.load(c, -1))
            FocusPrefs.setDistracting(c, pkg, true)
            update(c, AppWidgetManager.getInstance(c), id)
        }

        /** ขนาดช่องวิดเจ็ตจริง (dp) ตามที่หน้าโฮมแจ้ง: แนวตั้งใช้ความกว้างต่ำสุด/ความสูงสูงสุด */
        fun cellSizeDp(c: Context, m: AppWidgetManager, id: Int): Pair<Float, Float> {
            val o = m.getAppWidgetOptions(id)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            return Pair(if (w > 20) w.toFloat() else 90f, if (h > 20) h.toFloat() else 90f)
        }

        fun allIds(c: Context): IntArray =
            AppWidgetManager.getInstance(c)?.getAppWidgetIds(ComponentName(c, FocusWidget::class.java)) ?: IntArray(0)

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            m.getAppWidgetIds(ComponentName(c, FocusWidget::class.java)).forEach { update(c, m, it) }
        }

        fun update(c: Context, m: AppWidgetManager, id: Int) {
            val rv = RemoteViews(c.packageName, R.layout.widget_app)
            val pkg = pkgOf(c, id)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val label = pkg?.let {
                try {
                    c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(it, 0)).toString()
                } catch (_: Exception) { null }
            }

            val pi = if (pkg == null || label == null) {
                rv.setImageViewResource(R.id.widgetIcon, R.drawable.ic_focus)
                PendingIntent.getActivity(c, id,
                    Intent(c, WidgetConfigActivity::class.java)
                        .setData(Uri.parse("focus://config/$id"))
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), flags)
            } else {
                val gray = FocusPrefs.isDimmed(c, pkg)
                val style = IconStyle.load(c, id)
                val (wDp, hDp) = cellSizeDp(c, m, id)
                val name = style.label?.takeIf { it.isNotBlank() } ?: label
                rv.setImageViewBitmap(R.id.widgetIcon, IconStyle.renderCell(c, pkg, name, style, gray, wDp, hDp))
                PendingIntent.getActivity(c, id,
                    Intent(c, ShortcutActivity::class.java)
                        .setData(Uri.parse("focus://widget/$id"))
                        .putExtra(ShortcutActivity.EXTRA_PKG, pkg), flags)
            }
            rv.setOnClickPendingIntent(R.id.widgetRoot, pi)
            m.updateAppWidget(id, rv)
        }

        /**
         * ขอวางวิดเจ็ตของแอปนี้ (ระบบจะถามยืนยัน)
         * วางเสร็จแล้วหน้าโฮมจะเปิดหน้าปรับแต่งไอคอนของวิดเจ็ตตัวนั้นให้ทันที
         */
        fun requestPin(c: Context, pkg: String): Boolean {
            val m = AppWidgetManager.getInstance(c) ?: return false
            if (!m.isRequestPinAppWidgetSupported) return false
            setPending(c, pkg, IconStyle())
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val callback = PendingIntent.getActivity(
                c, pkg.hashCode(),
                Intent(c, WidgetConfigActivity::class.java)
                    .setData(Uri.parse("focus://afterpin/$pkg"))
                    .putExtra(WidgetConfigActivity.EXTRA_AFTER_PIN_PKG, pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable
            )
            return m.requestPinAppWidget(ComponentName(c, FocusWidget::class.java), null, callback)
        }
    }

    override fun onReceive(c: Context, i: Intent) {
        if (i.action == ACTION_REFRESH) { updateAll(c); return }
        if (i.action == ACTION_PINNED) {
            val id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            val pkg = i.getStringExtra(EXTRA_PKG)
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID && pkg != null && pkgOf(c, id) == null) {
                takePending(c)
                assign(c, id, pkg)
            }
            return
        }
        super.onReceive(c, i)
    }

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        // บางหน้าโฮมไม่ส่งสัญญาณยืนยันการวาง: ผูกกับแอปที่รอวางอยู่แทน
        ids.filter { pkgOf(c, it) == null }.forEach { id -> takePending(c)?.let { assign(c, id, it) } }
        ids.forEach { update(c, m, it) }
    }

    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        update(c, m, id)
    }

    override fun onDeleted(c: Context, ids: IntArray) {
        val e = sp(c).edit()
        ids.forEach { e.remove("w_$it") }
        e.apply()
        ids.forEach { IconStyle.delete(c, it) }
    }
}
