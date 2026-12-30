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
    private lateinit var grayCard: LinearLayout
    private lateinit var grayPerm: TextView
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
        renderGrayCard()
        grayPerm.text = if (GrayMode.hasPermission(this)) "✅ ให้สิทธิ์ปรับสีจอแล้ว"
            else "⚠️ ยังไม่ได้ให้สิทธิ์ปรับสีจอ: เสียบสาย USB กับคอม (เปิด USB debugging) แล้วรันคำสั่งนี้ครั้งเดียว"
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

        // การ์ด "ยกเว้นรอบนี้" ของจอเทา (แสดงเฉพาะตอนโหมดจอเทากำลังทำงาน)
        grayCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(18).toFloat(); setColor(0xFFEEEEFB.toInt())
            }
        }
        root.addView(grayCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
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

        // ---------- จอเทาเฉพาะแอป ----------
        buildGraySection()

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
                addView(TextView(this@SettingsActivity).apply { text = t; textSize = 12f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(0xFF3F51B5.toInt()) })
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (isSelected) {
            fun iconBtn(res: Int, desc: String) = android.widget.ImageButton(this).apply {
                setImageResource(res); contentDescription = desc
                scaleType = ImageView.ScaleType.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat(); setColor(0x14000000)
                }
            }
            val lp = { LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(6) } }
            row.addView(iconBtn(R.drawable.ic_tune, "เงื่อนไขของ ${app.label}").apply {
                setOnClickListener { showAppFriction(app) }
            }, lp())
            row.addView(iconBtn(R.drawable.ic_widget_drag, "วางวิดเจ็ต ${app.label}").apply {
                setOnClickListener {
                    if (!FocusWidget.requestPin(this@SettingsActivity, app.pkg)) {
                        startActivity(Intent(this@SettingsActivity, WidgetConfigActivity::class.java)
                            .putExtra(WidgetConfigActivity.EXTRA_PREPIN_PKG, app.pkg))
                    }
                }
            }, lp())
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
        box.addView(Switch(this).apply {
            text = "จอเทาตอนใช้แอปนี้ (ตามช่วงเวลาที่ตั้ง)"; textSize = 15f
            isChecked = GrayMode.appOn(this@SettingsActivity, pkg)
            setOnCheckedChangeListener { _, on -> GrayMode.setAppOn(this@SettingsActivity, pkg, on) }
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

    // ---------- จอเทาเฉพาะแอป ----------
    private fun buildGraySection() {
        root.addView(TextView(this).apply {
            text = "จอเทาเฉพาะแอป"; textSize = 14f; setPadding(0, dp(24), 0, dp(4))
        })
        root.addView(Switch(this).apply {
            text = "เปิดโหมดจอเทา"; textSize = 16f
            isChecked = GrayMode.isOn(this@SettingsActivity)
            setOnCheckedChangeListener { _, on ->
                if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
                }
                GrayMode.setOn(this@SettingsActivity, on)
                renderGrayCard()
            }
            setPadding(0, dp(4), 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "เปิดแอปที่เลือกในช่วงเวลาที่ตั้ง ทั้งจอจะเป็นขาวดำ ออกจากแอปแล้วกลับเป็นสีปกติ " +
                "เลือกแอปได้ที่ปุ่มปรับค่า ข้างแต่ละแอป → \"จอเทาตอนใช้แอปนี้\""
            textSize = 12f; setPadding(0, 0, 0, dp(6))
        })

        grayPerm = TextView(this).apply { textSize = 12f; setPadding(0, dp(4), 0, dp(4)) }
        root.addView(grayPerm)
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = GrayMode.ADB_COMMAND; textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE
                setTextIsSelectable(true)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@SettingsActivity).apply {
                text = "คัดลอก"; textSize = 12f
                setOnClickListener {
                    val cm = getSystemService(android.content.ClipboardManager::class.java)
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("adb", GrayMode.ADB_COMMAND))
                    Toast.makeText(this@SettingsActivity, "คัดลอกคำสั่งแล้ว", Toast.LENGTH_SHORT).show()
                }
            })
        })

        // วัน
        val dayRow = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(4)) }
        val names = listOf(2 to "จ", 3 to "อ", 4 to "พ", 5 to "พฤ", 6 to "ศ", 7 to "ส", 1 to "อา")
        val btns = mutableMapOf<Int, Button>()
        fun paint() {
            val d = GrayMode.days(this)
            btns.forEach { (k, b) ->
                b.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (k in d) 0xFF3F51B5.toInt() else 0x00000000)
                    setStroke(dp(1), if (k in d) 0xFF3F51B5.toInt() else 0xFFC5C6D0.toInt())
                }
                b.setTextColor(if (k in d) 0xFFFFFFFF.toInt() else 0xFF1B1B1F.toInt())
            }
        }
        names.forEach { (k, n) ->
            val b = Button(this).apply {
                text = n; textSize = 12f; isAllCaps = false; minWidth = 0; minimumWidth = 0
                minHeight = 0; minimumHeight = 0; setPadding(0, dp(6), 0, dp(6)); stateListAnimator = null
                setOnClickListener {
                    val d = GrayMode.days(this@SettingsActivity).toMutableSet()
                    if (k in d) d.remove(k) else d.add(k)
                    GrayMode.setDays(this@SettingsActivity, d); paint(); renderGrayCard()
                }
            }
            btns[k] = b
            dayRow.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        paint()
        root.addView(dayRow)

        // เวลา
        val timeRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val startBtn = Button(this); val endBtn = Button(this)
        fun label() {
            startBtn.text = "เริ่ม " + GrayMode.fmt(GrayMode.start(this))
            endBtn.text = "ถึง " + GrayMode.fmt(GrayMode.end(this))
        }
        fun pick(isStart: Boolean) {
            val cur = if (isStart) GrayMode.start(this) else GrayMode.end(this)
            android.app.TimePickerDialog(this, { _, h, m ->
                val v = h * 60 + m
                if (isStart) GrayMode.setTimes(this, v, GrayMode.end(this)) else GrayMode.setTimes(this, GrayMode.start(this), v)
                label(); renderGrayCard()
            }, cur / 60, cur % 60, true).show()
        }
        startBtn.setOnClickListener { pick(true) }
        endBtn.setOnClickListener { pick(false) }
        label()
        timeRow.addView(startBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(endBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(timeRow)
        root.addView(TextView(this).apply {
            text = "เวลาเริ่มเท่ากับเวลาสิ้นสุด = ทั้งวัน · ข้ามเที่ยงคืนได้ เช่น 22:00–06:00"
            textSize = 12f; setPadding(0, dp(2), 0, dp(4))
        })
    }

    /** การ์ดบนสุด: ยกเว้นรอบนี้ (ไม่บันทึก) + ปิดจอเทาเดี๋ยวนี้ */
    private fun renderGrayCard() {
        grayCard.removeAllViews()
        val inRound = GrayMode.isOn(this) && GrayMode.roundId(this) != null
        grayCard.visibility = if (inRound) View.VISIBLE else View.GONE
        if (!inRound) return
        val off = GrayMode.isOffThisRound(this)
        grayCard.addView(TextView(this).apply {
            text = if (off) "จอเทา: ปิดรอบนี้แล้ว (รอบหน้าเปิดเอง)" else "จอเทาทำงานอยู่ ถึง ${GrayMode.endText(this@SettingsActivity)}"
            textSize = 14f; setTextColor(0xFF3F51B5.toInt())
        })
        if (!off) {
            grayCard.addView(TextView(this).apply {
                text = "ยกเว้นรอบนี้ (ไม่บันทึก)"; textSize = 13f; setPadding(0, dp(8), 0, dp(2))
            })
            val ex = GrayMode.tempExceptions(this)
            if (ex.isEmpty()) {
                grayCard.addView(TextView(this).apply {
                    text = "ยังไม่มี · กด \"คืนสีแอปนี้รอบนี้\" ที่การแจ้งเตือนระหว่างใช้แอป"; textSize = 12f
                })
            }
            ex.forEach { pkg ->
                val name = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
                grayCard.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@SettingsActivity).apply { text = name; textSize = 15f },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(Button(this@SettingsActivity).apply {
                        text = "×"; textSize = 16f; minWidth = 0; minimumWidth = dp(44)
                        setOnClickListener { GrayMode.removeTempException(this@SettingsActivity, pkg); renderGrayCard() }
                    })
                })
            }
        }
        grayCard.addView(Button(this).apply {
            text = if (off) "เปิดจอเทาอีกครั้ง" else "ปิดจอเทาเดี๋ยวนี้"
            setOnClickListener {
                if (off) GrayMode.resumeThisRound(this@SettingsActivity) else GrayMode.offThisRound(this@SettingsActivity)
                renderGrayCard()
            }
        })
    }
}
