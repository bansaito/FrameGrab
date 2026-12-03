package com.example.focuslauncher

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** เลือกแอปให้วิดเจ็ต พร้อมช่องค้นหา */
class WidgetConfigActivity : Activity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var all: List<AppEntry>
    private var shown: List<AppEntry> = emptyList()

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        all = AppList.load(this)
        shown = all

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), 0)
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply { text = "เลือกแอปสำหรับไอคอนโฟกัส"; textSize = 22f })
        val search = EditText(this).apply { hint = "ค้นหาแอป"; setSingleLine() }
        root.addView(search)

        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup): View =
                AppList.row(this@WidgetConfigActivity, shown[p], cv)
        }
        val list = ListView(this).apply { this.adapter = adapter }
        root.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                shown = AppList.filter(all, s.toString())
                adapter.notifyDataSetChanged()
            }
        })

        list.setOnItemClickListener { _, _, pos, _ ->
            val app = shown[pos]
            FocusWidget.setPkg(this, widgetId, app.pkg)
            FocusPrefs.setDistracting(this, app.pkg, true)
            FocusWidget.update(this, AppWidgetManager.getInstance(this), widgetId)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }
    }
}

/** ตัวช่วยโหลด/กรอง/แสดงรายการแอป ใช้ร่วมกันหลายหน้า */
object AppList {
    fun load(a: Activity): List<AppEntry> {
        val pm = a.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != a.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
            .sortedBy { it.label.lowercase() }
    }

    fun filter(list: List<AppEntry>, q: String): List<AppEntry> {
        val query = q.trim().lowercase()
        if (query.isEmpty()) return list
        return list.filter { it.label.lowercase().contains(query) || it.pkg.lowercase().contains(query) }
    }

    fun row(a: Activity, app: AppEntry, convertView: View?): View {
        val d = a.resources.displayMetrics.density
        val row = (convertView as? LinearLayout) ?: LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * d).toInt(), 0, (10 * d).toInt())
            addView(ImageView(a), LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
            addView(TextView(a).apply { textSize = 17f; setPadding((16 * d).toInt(), 0, 0, 0) })
        }
        (row.getChildAt(0) as ImageView).setImageDrawable(app.icon)
        (row.getChildAt(1) as TextView).text = app.label
        return row
    }
}
