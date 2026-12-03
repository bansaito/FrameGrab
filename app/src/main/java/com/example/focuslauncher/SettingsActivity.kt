package com.example.focuslauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** หน้าตั้งค่าแบบเดียวกับ Xiaomi: เปิด/ปิดโฟกัส + เลือก "แอปที่ทำให้คุณเสียสมาธิ" */
class SettingsActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var a11yStatus: TextView

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root); fitsSystemWindows = true })
        build()
    }

    override fun onResume() {
        super.onResume()
        a11yStatus.text = if (isA11yEnabled())
            "✅ การตรวจจับแอปเปิดอยู่ (เตือนได้แม้เปิดจากการแจ้งเตือน และเตือนเมื่อครบ 5 นาที)"
        else
            "⚠️ ยังไม่ได้เปิดการตรวจจับแอป: ตอนนี้จะเตือนเฉพาะเมื่อกดจากหน้าโฮมนี้ และจะไม่เตือนเมื่อครบ 5 นาที"
    }

    private fun build() {
        root.addView(TextView(this).apply {
            text = "โฟกัส"; textSize = 32f
        })
        root.addView(TextView(this).apply {
            text = "เมื่อต้องการที่จะมีสมาธิ คุณอาจหยุดแอปที่รบกวนสมาธิไว้ชั่วคราว " +
                "แอปเหล่านั้นจะกลายเป็นสีเทาบนหน้าโฮม และเมื่อกดเข้าไปจะมีหน้าต่างเตือน " +
                "แต่ยังเลือกใช้ต่อได้อีก 5 นาที"
            textSize = 14f; setPadding(0, dp(12), 0, dp(16))
        })

        root.addView(Switch(this).apply {
            text = "เปิดโหมดโฟกัส"; textSize = 18f
            isChecked = FocusPrefs.isFocusOn(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> FocusPrefs.setFocusOn(this@SettingsActivity, on) }
            setPadding(0, dp(8), 0, dp(8))
        })

        root.addView(Button(this).apply {
            text = "เพิ่มปุ่มโฟกัสในแผงควบคุม"
            setOnClickListener { requestTile() }
        })

        a11yStatus = TextView(this).apply { textSize = 13f; setPadding(0, dp(12), 0, dp(4)) }
        root.addView(a11yStatus)
        root.addView(Button(this).apply {
            text = "เปิดการตรวจจับแอป (การช่วยเหลือพิเศษ)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        root.addView(TextView(this).apply {
            text = "ใช้กับหน้าโฮมเดิมของเครื่อง: กด \"วางวิดเจ็ต\" ข้างแอปที่ต้องการ (หรือกดค้างหน้าโฮม → วิดเจ็ต → โฟกัส) " +
                "แล้วเอาไอคอนตัวจริงออกจากหน้าโฮม วิดเจ็ตจะเป็นสีเทาตอนเปิดโฟกัส และถามก่อนเปิดแอป"
            textSize = 13f; setPadding(0, dp(16), 0, dp(4))
        })
        root.addView(Button(this).apply {
            text = "หรือ ใช้ Focus Launcher เป็นหน้าโฮม"
            setOnClickListener { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        })

        val widgetIds = FocusWidget.allIds(this).filter { FocusWidget.pkgOf(this, it) != null }
        if (widgetIds.isNotEmpty()) {
            root.addView(TextView(this).apply {
                text = "วิดเจ็ตบนหน้าโฮม"; textSize = 14f; setPadding(0, dp(24), 0, dp(4))
            })
            widgetIds.forEach { id ->
                val pkg = FocusWidget.pkgOf(this, id)!!
                val name = try { pm0().getApplicationLabel(pm0().getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
                root.addView(Button(this).apply {
                    text = "ปรับแต่งไอคอน $name"
                    setOnClickListener {
                        startActivity(Intent(this@SettingsActivity, WidgetConfigActivity::class.java)
                            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    }
                })
            }
        }

        root.addView(TextView(this).apply {
            text = "แอปที่ทำให้คุณเสียสมาธิ"; textSize = 14f
            setPadding(0, dp(24), 0, dp(8))
        })
        val search = EditText(this).apply { hint = "ค้นหาแอป"; setSingleLine() }
        root.addView(search)
        val rows = mutableListOf<Pair<View, String>>()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                rows.forEach { (v, key) -> v.visibility = if (q.isEmpty() || key.contains(q)) View.VISIBLE else View.GONE }
            }
        })

        // แยก 2 หมวด: แอปที่เลือกแล้ว (ด้านบน) และแอปอื่นๆ
        val selectedHeader = TextView(this).apply {
            text = "เลือกแล้ว"; textSize = 13f; setTextColor(0xFF3F51B5.toInt()); setPadding(0, dp(12), 0, dp(2))
        }
        val selectedBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val otherHeader = TextView(this).apply {
            text = "เลือกแอปเพิ่มเติม"; textSize = 13f; setPadding(0, dp(20), 0, dp(2))
        }
        val otherBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(selectedHeader); root.addView(selectedBox)
        root.addView(otherHeader); root.addView(otherBox)
        val rowLabels = mutableMapOf<View, String>()

        fun placeRow(row: View, isSelected: Boolean) {
            (row.parent as? ViewGroup)?.removeView(row)
            val box = if (isSelected) selectedBox else otherBox
            val key = rowLabels[row] ?: ""
            // แทรกตามลำดับตัวอักษร
            var idx = box.childCount
            for (i in 0 until box.childCount) {
                if ((rowLabels[box.getChildAt(i)] ?: "") > key) { idx = i; break }
            }
            box.addView(row, idx)
            selectedHeader.visibility = if (selectedBox.childCount > 0) View.VISIBLE else View.GONE
        }

        val pm = packageManager
        val selected = FocusPrefs.distracting(this)
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
            // แอปที่เลือกแล้วขึ้นก่อน เหมือนของ Xiaomi
            .sortedWith(compareBy({ it.second !in selected }, { it.first.lowercase() }))
            .forEach { (label, pkg, icon) ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8), 0, dp(8))
                }
                row.addView(ImageView(this).apply { setImageDrawable(icon) },
                    LinearLayout.LayoutParams(dp(40), dp(40)))
                row.addView(TextView(this).apply {
                    text = label; textSize = 17f; setPadding(dp(16), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                val cb = CheckBox(this).apply {
                    isChecked = pkg in selected
                    setOnCheckedChangeListener { _, c ->
                        FocusPrefs.setDistracting(this@SettingsActivity, pkg, c)
                        placeRow(row, c)
                    }
                }
                row.addView(Button(this).apply {
                    text = "วางวิดเจ็ต"
                    textSize = 12f
                    setOnClickListener {
                        if (pkg !in FocusPrefs.distracting(this@SettingsActivity)) cb.isChecked = true
                        if (!FocusWidget.requestPin(this@SettingsActivity, pkg)) {
                            // หน้าโฮมไม่รองรับการวางจากแอป: ปรับแต่งก่อน แล้วไปวางจากเมนูวิดเจ็ตเอง
                            startActivity(Intent(this@SettingsActivity, WidgetConfigActivity::class.java)
                                .putExtra(WidgetConfigActivity.EXTRA_PREPIN_PKG, pkg))
                        }
                    }
                })
                row.addView(cb)
                row.setOnClickListener { cb.toggle() }
                rowLabels[row] = label.lowercase()
                placeRow(row, pkg in selected)
                rows.add(row to (label.lowercase() + " " + pkg.lowercase()))
            }
    }

    private fun pm0() = packageManager

    private fun requestTile() {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "ปัดแผงควบคุมลง → แก้ไข → ลากปุ่ม \"โฟกัส\" มาวาง", Toast.LENGTH_LONG).show()
            return
        }
        val sbm = getSystemService(android.app.StatusBarManager::class.java)
        sbm.requestAddTileService(
            ComponentName(this, FocusTileService::class.java),
            "โฟกัส",
            android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_focus_tile),
            mainExecutor
        ) { result ->
            val msg = when (result) {
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "เพิ่มปุ่มโฟกัสแล้ว"
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "มีปุ่มโฟกัสในแผงควบคุมอยู่แล้ว"
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "ยังไม่ได้เพิ่ม"
                else -> "เพิ่มอัตโนมัติไม่ได้: ปัดแผงควบคุมลง → แก้ไข → ลากปุ่ม \"โฟกัส\" มาวาง"
            }
            runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
        }
    }

    private fun isA11yEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, FocusAccessibilityService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }
}
