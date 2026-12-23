package com.example.focuslauncher

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

/** หน้าตั้งค่า: เปิด/ปิดโฟกัส + เลือก "แอปที่ทำให้คุณเสียสมาธิ" */
class SettingsActivity : Activity() {

    companion object {
        /** แอปที่คนมักเสียสมาธิ (แสดงเฉพาะที่มีในเครื่อง) */
        val POPULAR = listOf(
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", // TikTok
            "com.facebook.katana", "com.facebook.lite", "com.instagram.android",
            "com.google.android.youtube", "com.twitter.android", "com.instagram.barcelona",
            "com.shopee.th", "com.lazada.android", "com.snapchat.android",
            "com.reddit.frontpage", "com.netflix.mediaclient", "com.discord",
            "tv.twitch.android.app", "com.facebook.orca", "com.mobile.legends",
        )
    }

    private lateinit var root: LinearLayout
    private lateinit var a11yStatus: TextView
    private lateinit var usageRow: LinearLayout
    private lateinit var selectedCard: LinearLayout
    private lateinit var popularBox: LinearLayout
    private lateinit var popularScroll: HorizontalScrollView
    private lateinit var otherBox: LinearLayout

    private var apps: List<AppEntry> = emptyList()
    private var usage: Map<String, Long> = emptyMap()
    private var query = ""

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root); fitsSystemWindows = true })
        apps = AppList.load(this)
        build()
    }

    override fun onResume() {
        super.onResume()
        a11yStatus.text = if (isA11yEnabled())
            "✅ การตรวจจับแอปเปิดอยู่ (เตือนได้แม้เปิดจากการแจ้งเตือน และพากลับหน้าโฮมเมื่อครบ 5 นาที)"
        else
            "⚠️ ยังไม่ได้เปิดการตรวจจับแอป: ตอนนี้จะเตือนเฉพาะเมื่อแตะไอคอนโฟกัส และจะไม่พากลับหน้าโฮมเมื่อครบ 5 นาที"
        usage = loadUsageToday()
        usageRow.visibility = if (hasUsageAccess()) View.GONE else View.VISIBLE
        renderLists()
    }

    private fun build() {
        root.addView(TextView(this).apply { text = "โฟกัส"; textSize = 32f })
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
        root.addView(Switch(this).apply {
            text = "หน้าต่างเตือนอยู่ล่างจอ (ปิด = กลางจอ)"; textSize = 15f
            isChecked = FocusPrefs.dialogAtBottom(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> FocusPrefs.setDialogAtBottom(this@SettingsActivity, on) }
            setPadding(0, dp(4), 0, dp(8))
        })

        root.addView(Switch(this).apply {
            text = "พัก 3 วินาทีหลังพากลับหน้าโฮม"; textSize = 15f
            isChecked = FocusPrefs.quietAfterHome(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> FocusPrefs.setQuietAfterHome(this@SettingsActivity, on) }
            setPadding(0, dp(4), 0, dp(8))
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
                val name = labelOf(pkg)
                root.addView(Button(this).apply {
                    text = "ปรับแต่งไอคอน $name"
                    setOnClickListener {
                        startActivity(Intent(this@SettingsActivity, WidgetConfigActivity::class.java)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    }
                })
            }
        }

        // ---------- แอปที่ทำให้เสียสมาธิ ----------
        root.addView(TextView(this).apply {
            text = "แอปที่ทำให้คุณเสียสมาธิ"; textSize = 14f
            setPadding(0, dp(24), 0, dp(8))
        })

        // การ์ด "เลือกแล้ว" อยู่บนสุดเสมอ
        selectedCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat(); setColor(0xFFEEEEFB.toInt())
            }
        }
        root.addView(selectedCard)

        root.addView(EditText(this).apply {
            hint = "ค้นหาแอป"; setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s.toString().trim().lowercase(); renderLists() }
            })
            setPadding(dp(4), dp(20), dp(4), dp(12))
        })

        // แถวแอปที่คนมักเสียสมาธิ
        root.addView(TextView(this).apply {
            text = "แอปที่คนมักเสียสมาธิ (แตะเพื่อเลือก)"; textSize = 13f; setPadding(0, dp(12), 0, dp(6))
        })
        popularBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        popularScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(popularBox)
        }
        root.addView(popularScroll)

        // ขอสิทธิ์เพื่อเรียงตามเวลาใช้งาน
        usageRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, 0)
            addView(TextView(this@SettingsActivity).apply {
                text = "อยากให้เรียงแอปตามเวลาที่ใช้วันนี้? ให้สิทธิ์ \"เข้าถึงการใช้งาน\" กับแอปโฟกัส"
                textSize = 13f
            })
            addView(Button(this@SettingsActivity).apply {
                text = "เรียงตามเวลาที่ใช้วันนี้"
                setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            })
        }
        root.addView(usageRow)

        root.addView(TextView(this).apply {
            text = "เลือกแอปเพิ่มเติม"; textSize = 13f; setPadding(0, dp(16), 0, dp(2))
        })
        otherBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(otherBox)
    }

    /** วาดรายการใหม่ทั้งหมดตามสถานะล่าสุด (เลือก/ค้นหา/เวลาใช้งาน) */
    private fun renderLists() {
        val selected = FocusPrefs.distracting(this)
        val matches = { a: AppEntry -> query.isEmpty() || a.label.lowercase().contains(query) || a.pkg.lowercase().contains(query) }
        val order = compareByDescending<AppEntry> { usage[it.pkg] ?: 0L }.thenBy { it.label.lowercase() }

        // การ์ดเลือกแล้ว
        selectedCard.removeAllViews()
        selectedCard.addView(TextView(this).apply {
            text = "เลือกแล้ว (${selected.size})"; textSize = 14f; setTextColor(0xFF3F51B5.toInt())
            setPadding(0, 0, 0, dp(4))
        })
        val chosen = apps.filter { it.pkg in selected }.sortedWith(order)
        if (chosen.isEmpty()) {
            selectedCard.addView(TextView(this).apply {
                text = "ยังไม่มีแอป แตะแอปจากแถวยอดฮิต หรือติ๊กจากรายการด้านล่าง"
                textSize = 13f; setPadding(0, dp(6), 0, dp(6))
            })
        } else {
            chosen.forEach { selectedCard.addView(appRow(it, true)) }
        }

        // แถวยอดฮิต
        popularBox.removeAllViews()
        val popular = apps.filter { it.pkg in POPULAR && it.pkg !in selected && matches(it) }.sortedWith(order)
        popular.forEach { app ->
            popularBox.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(4), dp(6), dp(4))
                addView(ImageView(this@SettingsActivity).apply { setImageDrawable(app.icon) },
                    LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(TextView(this@SettingsActivity).apply {
                    text = "+ " + app.label; textSize = 12f; maxLines = 1
                    maxWidth = dp(76); ellipsize = android.text.TextUtils.TruncateAt.END
                })
                setOnClickListener { FocusPrefs.setDistracting(this@SettingsActivity, app.pkg, true); renderLists() }
            })
        }
        popularScroll.visibility = if (popular.isEmpty()) View.GONE else View.VISIBLE

        // รายการแอปอื่นๆ
        otherBox.removeAllViews()
        apps.filter { it.pkg !in selected && matches(it) }.sortedWith(order)
            .forEach { otherBox.addView(appRow(it, false)) }
    }

    private fun appRow(app: AppEntry, isSelected: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row.addView(ImageView(this).apply { setImageDrawable(app.icon) }, LinearLayout.LayoutParams(dp(40), dp(40)))
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(TextView(this@SettingsActivity).apply { text = app.label; textSize = 17f; maxLines = 1 })
            usage[app.pkg]?.takeIf { it >= 60_000 }?.let { ms ->
                addView(TextView(this@SettingsActivity).apply { text = "วันนี้ " + formatDuration(ms); textSize = 12f })
            }
            if (isSelected) FocusPrefs.frictionSummary(this@SettingsActivity, app.pkg).takeIf { it.isNotEmpty() }?.let { t ->
                addView(TextView(this@SettingsActivity).apply { text = "⚙ $t"; textSize = 12f; setTextColor(0xFF3F51B5.toInt()) })
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (isSelected) {
            row.addView(Button(this).apply {
                text = "⚙"; textSize = 16f; contentDescription = "เงื่อนไขของ ${app.label}"
                minWidth = 0; minimumWidth = dp(44)
                setOnClickListener { showAppFriction(app) }
            })
            row.addView(Button(this).apply {
                text = "วางวิดเจ็ต"; textSize = 12f
                setOnClickListener {
                    if (!FocusWidget.requestPin(this@SettingsActivity, app.pkg)) {
                        startActivity(Intent(this@SettingsActivity, WidgetConfigActivity::class.java)
                            .putExtra(WidgetConfigActivity.EXTRA_PREPIN_PKG, app.pkg))
                    }
                }
            })
        }
        val cb = CheckBox(this).apply {
            isChecked = isSelected
            setOnCheckedChangeListener { _, c ->
                FocusPrefs.setDistracting(this@SettingsActivity, app.pkg, c)
                post { renderLists() }
            }
        }
        row.addView(cb)
        row.setOnClickListener { cb.toggle() }
        return row
    }

    private fun formatDuration(ms: Long): String {
        val min = ms / 60_000
        return if (min >= 60) "${min / 60} ชม. ${min % 60} นาที" else "$min นาที"
    }

    // ---------- เวลาใช้งานวันนี้ ----------
    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        else
            @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun loadUsageToday(): Map<String, Long> {
        if (!hasUsageAccess()) return emptyMap()
        val usm = getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return try {
            usm.queryAndAggregateUsageStats(start, System.currentTimeMillis())
                .mapValues { it.value.totalTimeInForeground }
        } catch (_: Exception) { emptyMap() }
    }

    private fun labelOf(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun requestTile() {
        if (Build.VERSION.SDK_INT < 33) {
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

    /** แถว: สวิตช์ + ตัวเลือกจำนวน (เช่น รอ 10 วินาที / จำกัด 7 ครั้ง) */
    private fun frictionRow(
        title: String, unit: String, choices: List<Int>, on: Boolean, value: Int,
        setOn: (Boolean) -> Unit, setValue: (Int) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val all = (choices + value).distinct().sorted()
        val spinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@SettingsActivity,
                android.R.layout.simple_spinner_dropdown_item, all.map { "$it $unit" })
            setSelection(all.indexOf(value))
            isEnabled = on
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) = setValue(all[pos])
                override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
            }
        }
        val sw = Switch(this).apply {
            text = title; textSize = 15f; isChecked = on
            setOnCheckedChangeListener { _, v -> setOn(v); spinner.isEnabled = v }
        }
        row.addView(sw, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(spinner)
        return row
    }

    /** หน้าต่างตั้งเงื่อนไขเฉพาะแอปนี้ (รอก่อนกด / จำกัดครั้ง / เลือกเหตุผล) */
    private fun showAppFriction(app: AppEntry) {
        val pkg = app.pkg
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        box.addView(TextView(this).apply {
            text = "ปิดทั้งหมด = แบบปกติ (กด \"ใช้แอป 5 นาที\" ได้ทันที)"; textSize = 12f; setPadding(0, 0, 0, dp(8))
        })
        box.addView(frictionRow("รอก่อนกดใช้แอป", "วินาที", listOf(5, 10, 15, 20, 30),
            FocusPrefs.waitOn(this, pkg), FocusPrefs.waitSeconds(this, pkg),
            { FocusPrefs.setWaitOn(this, pkg, it) }, { FocusPrefs.setWaitSeconds(this, pkg, it) }))
        box.addView(frictionRow("จำกัดครั้งต่อวัน", "ครั้ง", listOf(3, 5, 7, 10, 15, 20),
            FocusPrefs.limitOn(this, pkg), FocusPrefs.limitPerDay(this, pkg),
            { FocusPrefs.setLimitOn(this, pkg, it) }, { FocusPrefs.setLimitPerDay(this, pkg, it) }))
        box.addView(Switch(this).apply {
            text = "เลือกเหตุผลก่อนเปิด"; textSize = 15f
            isChecked = FocusPrefs.reasonOn(this@SettingsActivity, pkg)
            setOnCheckedChangeListener { _, on -> FocusPrefs.setReasonOn(this@SettingsActivity, pkg, on) }
            setPadding(0, dp(8), 0, dp(8))
        })
        val opens = FocusPrefs.opensToday(this, pkg)
        val reasons = FocusPrefs.reasonsToday(this, pkg)
        box.addView(TextView(this).apply {
            textSize = 12f; setPadding(0, dp(6), 0, 0)
            text = "วันนี้กดใช้แล้ว $opens ครั้ง" +
                (if (reasons.isNotEmpty()) "\nเหตุผล: " + reasons.entries.joinToString(" · ") { "${it.key} ${it.value}" } else "") +
                "\nนับใหม่ทุกวันตอน 08:30 น."
        })
        android.app.AlertDialog.Builder(this)
            .setTitle("เงื่อนไขของ ${app.label}")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("เสร็จ") { _, _ -> renderLists() }
            .setOnDismissListener { renderLists() }
            .show()
    }
}
