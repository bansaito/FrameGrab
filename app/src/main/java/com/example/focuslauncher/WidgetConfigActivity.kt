package com.example.focuslauncher

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * ตั้งค่าวิดเจ็ต 2 ขั้น
 * 1) เลือกแอป (มีช่องค้นหา)
 * 2) ปรับแต่งไอคอนแบบ Shortcut Maker: ขนาด, ชื่อ, รูปทรง, ไอคอนข้อความ/อิโมจิ
 */
class WidgetConfigActivity : Activity() {

    companion object {
        const val EXTRA_PREPIN_PKG = "prepin_pkg"
        const val EXTRA_AFTER_PIN_PKG = "after_pin_pkg"
    }

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var prePin = false
    private lateinit var all: List<AppEntry>
    private var shown: List<AppEntry> = emptyList()

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        all = AppList.load(this)

        // โหมดปรับแต่งก่อนวาง (เปิดจากปุ่ม "วางวิดเจ็ต" ในแอป)
        intent.getStringExtra(EXTRA_PREPIN_PKG)?.let { pkg ->
            prePin = true
            val app = all.firstOrNull { it.pkg == pkg }
            if (app != null) showEditor(app) else showPicker()
            return
        }

        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        // เพิ่งวางวิดเจ็ตเสร็จ (กด "เพิ่มโดยอัตโนมัติ"): ผูกแอปแล้วเข้าหน้าปรับแต่งทันที
        intent.getStringExtra(EXTRA_AFTER_PIN_PKG)?.let { pkg ->
            if (FocusWidget.pkgOf(this, widgetId) == null) {
                FocusWidget.takePending(this)
                FocusWidget.assign(this, widgetId, pkg)
            }
            val app = all.firstOrNull { it.pkg == pkg }
            if (app != null) showEditor(app) else showPicker()
            return
        }

        // หน้าโฮมบางตัวเปิดหน้านี้ตอนวางวิดเจ็ตที่ปรับแต่งไว้แล้ว: ผูกให้เลย
        if (FocusWidget.pkgOf(this, widgetId) == null) {
            FocusWidget.takePending(this)?.let { pkg ->
                FocusWidget.assign(this, widgetId, pkg)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                finish()
                return
            }
        }
        val existing = FocusWidget.pkgOf(this, widgetId)
        val app = existing?.let { p -> all.firstOrNull { it.pkg == p } }
        if (app != null) showEditor(app) else showPicker()
    }

    // ---------- ขั้นที่ 1: เลือกแอป ----------
    private fun showPicker() {
        shown = all
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), 0)
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply { text = "เลือกแอป"; textSize = 26f })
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

        search.addTextChangedListener(simpleWatcher {
            shown = AppList.filter(all, it)
            adapter.notifyDataSetChanged()
        })
        list.setOnItemClickListener { _, _, pos, _ -> showEditor(shown[pos]) }
    }

    // ---------- ขั้นที่ 2: ปรับแต่งไอคอน ----------
    private fun showEditor(app: AppEntry) {
        var style = if (!prePin && FocusWidget.pkgOf(this, widgetId) == app.pkg) IconStyle.load(this, widgetId) else IconStyle()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply { addView(root); fitsSystemWindows = true })

        // ตัวอย่าง
        val preview = ImageView(this)
        val previewLabel = TextView(this).apply {
            textSize = 15f; setTextColor(0xFFFFFFFF.toInt()); setShadowLayer(6f, 0f, 1f, 0xAA000000.toInt())
            gravity = Gravity.CENTER
        }
        var previewGray = false
        val previewBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xFF9EB8E8.toInt()) }
            addView(preview, LinearLayout.LayoutParams(dp(180), dp(180)))
        }
        root.addView(previewBox)

        fun refresh() {
            // ตัวอย่างในขนาดช่องจริงของวิดเจ็ต (ถ้ารู้) ไม่งั้นใช้ช่องมาตรฐาน
            val (wDp, hDp) = if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID)
                FocusWidget.cellSizeDp(this, AppWidgetManager.getInstance(this), widgetId) else Pair(90f, 90f)
            val name = style.label?.takeIf { it.isNotBlank() } ?: app.label
            preview.setImageBitmap(IconStyle.renderCell(this, app.pkg, name, style, previewGray, wDp, hDp))
        }

        root.addView(Switch(this).apply {
            text = "ดูตัวอย่างตอนเปิดโฟกัส (สีเทา)"
            setPadding(dp(4), dp(12), dp(4), dp(4))
            setOnCheckedChangeListener { _, on -> previewGray = on; refresh() }
        })

        // ขนาด
        root.addView(sectionTitle("ขนาด"))
        val sizeText = TextView(this).apply { textSize = 15f; minWidth = dp(48); gravity = Gravity.END }
        val seek = SeekBar(this).apply {
            max = 100 // 50..150
            progress = style.sizePct - 50
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    style = style.copy(sizePct = p + 50); sizeText.text = "${p + 50}%"; refresh()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        sizeText.text = "${style.sizePct}%"
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(seek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(sizeText)
        })

        // ชื่อ
        root.addView(sectionTitle("ชื่อ"))
        val nameEdit = EditText(this).apply {
            setSingleLine(); hint = app.label
            setText(style.label ?: "")
            addTextChangedListener(simpleWatcher { style = style.copy(label = it.ifBlank { null }); refresh() })
        }
        val showName = Switch(this).apply {
            isChecked = style.showLabel
            setOnCheckedChangeListener { _, on -> style = style.copy(showLabel = on); refresh() }
        }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(nameEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@WidgetConfigActivity).apply { text = "แสดง"; setPadding(dp(12), 0, dp(4), 0) })
            addView(showName)
        })

        // รูปทรง
        root.addView(sectionTitle("รูปทรง"))
        val shapeRow = LinearLayout(this)
        val shapeButtons = IconStyle.SHAPE_NAMES.mapIndexed { i, name ->
            Button(this).apply { text = name; textSize = 13f }.also {
                shapeRow.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        fun markShape() = shapeButtons.forEachIndexed { i, b -> b.alpha = if (i == style.shape) 1f else 0.45f }
        shapeButtons.forEachIndexed { i, b -> b.setOnClickListener { style = style.copy(shape = i); markShape(); refresh() } }
        markShape()
        root.addView(shapeRow)

        // ไอคอนข้อความ/อิโมจิ
        root.addView(sectionTitle("ไอคอนข้อความ/อิโมจิ (เว้นว่าง = ใช้ไอคอนแอป)"))
        root.addView(EditText(this).apply {
            setSingleLine(); hint = "เช่น 📵 หรือ TT"
            setText(style.text)
            addTextChangedListener(simpleWatcher { style = style.copy(text = it); refresh() })
        })

        // ปุ่มล่าง
        root.addView(LinearLayout(this).apply {
            setPadding(0, dp(20), 0, 0)
            addView(Button(this@WidgetConfigActivity).apply {
                text = "เปลี่ยนแอป"
                setOnClickListener { showPicker() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@WidgetConfigActivity).apply {
                text = if (prePin) "วางลงหน้าโฮม" else "เสร็จสิ้น"
                setOnClickListener {
                    if (prePin) {
                        FocusPrefs.setDistracting(this@WidgetConfigActivity, app.pkg, true)
                        FocusWidget.setPending(this@WidgetConfigActivity, app.pkg, style)
                        if (!FocusWidget.requestPin(this@WidgetConfigActivity, app.pkg)) {
                            android.widget.Toast.makeText(this@WidgetConfigActivity,
                                "หน้าโฮมนี้ไม่รองรับการวางอัตโนมัติ: กดค้างหน้าโฮม → วิดเจ็ต → ไอคอนโฟกัส (ภายใน 3 นาที จะได้ไอคอนที่ปรับแต่งไว้)",
                                android.widget.Toast.LENGTH_LONG).show()
                        }
                        finish()
                        return@setOnClickListener
                    }
                    FocusWidget.setPkg(this@WidgetConfigActivity, widgetId, app.pkg)
                    IconStyle.save(this@WidgetConfigActivity, widgetId, style)
                    FocusPrefs.setDistracting(this@WidgetConfigActivity, app.pkg, true)
                    FocusWidget.update(this@WidgetConfigActivity, AppWidgetManager.getInstance(this@WidgetConfigActivity), widgetId)
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                    finish()
                }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        })

        refresh()
    }

    private fun sectionTitle(t: String) = TextView(this).apply {
        text = t; textSize = 14f; setPadding(dp(4), dp(18), 0, dp(4))
    }

    private fun simpleWatcher(onChange: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = onChange(s?.toString() ?: "")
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
