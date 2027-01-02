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
    private lateinit var grayBox: LinearLayout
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
        renderGraySlots()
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

        root.addView(Switch(this).apply {
            text = "ป้าย \"หมดเวลา\" 1 วิ ตอนครบ 5 นาที"; textSize = 15f
            isChecked = FocusPrefs.timeUpToast(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> FocusPrefs.setTimeUpToast(this@SettingsActivity, on) }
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
        val selected = FocusPrefs.chosen(this)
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
            selectedCard.addView(TextView(this).apply {
                text = "แตะ = ตั้งค่า · กดค้าง = พักไว้หรือเอาออก"; textSize = 12f
            })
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
        val paused = isSelected && FocusPrefs.isPaused(this, app.pkg)
        row.addView(ImageView(this).apply {
            setImageDrawable(app.icon)
            if (paused) {
                colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
                imageAlpha = 110
            }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(TextView(this@SettingsActivity).apply { text = app.label; textSize = 17f; maxLines = 1 })
            usage[app.pkg]?.takeIf { it >= 60_000 }?.let { ms ->
                addView(TextView(this@SettingsActivity).apply { text = "วันนี้ " + formatDuration(ms); textSize = 12f })
            }
            if (isSelected) (if (paused) pauseText(app.pkg) else FocusPrefs.frictionSummary(this@SettingsActivity, app.pkg)).takeIf { it.isNotEmpty() }?.let { t ->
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
            row.addView(iconBtn(R.drawable.ic_widget_drag, "วางวิดเจ็ต ${app.label}").apply {
                setOnClickListener {
                    if (!FocusWidget.requestPin(this@SettingsActivity, app.pkg)) {
                        startActivity(Intent(this@SettingsActivity, WidgetConfigActivity::class.java)
                            .putExtra(WidgetConfigActivity.EXTRA_PREPIN_PKG, app.pkg))
                    }
                }
            }, lp())
            // แตะแถว = ตั้งค่า, กดค้าง = เมนูพัก/เอาออก (ไม่มีจุดไหนที่แตะแล้วแอปหายทันที)
            row.background = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).let { a ->
                val d = a.getDrawable(0); a.recycle(); d
            }
            row.setOnClickListener { showAppFriction(app) }
            row.setOnLongClickListener { showAppMenu(row, app); true }
            return row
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

    private fun pauseText(pkg: String) =
        if (FocusPrefs.pauseUntil(this, pkg) == Long.MAX_VALUE) "พักไว้ จนกว่าจะเปิดเอง" else "พักไว้ถึง 08:30"

    /** เมนูกดค้างที่แถวแอป */
    private fun showAppMenu(anchor: View, app: AppEntry, done: () -> Unit = {}) {
        fun pause(until: Long) { FocusPrefs.setPause(this, app.pkg, until); done(); renderLists(); renderGrayCard() }
        android.widget.PopupMenu(this, anchor, Gravity.END).apply {
            if (FocusPrefs.isPaused(this@SettingsActivity, app.pkg)) {
                menu.add("เลิกพัก กลับมาใช้งาน").setOnMenuItemClickListener { pause(0L); true }
            } else {
                menu.add("พักไว้ถึง 08:30").setOnMenuItemClickListener { pause(FocusPrefs.nextDayStart()); true }
                menu.add("พักจนกว่าจะเปิดเอง").setOnMenuItemClickListener { pause(Long.MAX_VALUE); true }
            }
            menu.add("เอาออกจากรายการ").setOnMenuItemClickListener {
                FocusPrefs.setDistracting(this@SettingsActivity, app.pkg, false)
                Toast.makeText(this@SettingsActivity, "เอา ${app.label} ออกแล้ว ค่าที่ตั้งไว้ยังอยู่", Toast.LENGTH_SHORT).show()
                done(); renderLists(); renderGrayCard(); true
            }
            show()
        }
    }

    /** ปุ่มเล็กแสดงค่าปัจจุบัน แตะเพื่อเลือกค่าใหม่ */
    private fun valueChip(unit: String, title: String, choices: List<Int>, get: () -> Int, set: (Int) -> Unit) = TextView(this).apply {
        fun paint() { text = "${get()} $unit ▾" }
        paint()
        textSize = 14f; gravity = Gravity.CENTER; setTextColor(0xFF3C3489.toInt())
        background = roundBg(0xFFEEEDFE.toInt(), 18); setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener {
            val all = (choices + get()).distinct().sorted()
            android.app.AlertDialog.Builder(this@SettingsActivity).setTitle(title)
                .setSingleChoiceItems(all.map { "$it $unit" }.toTypedArray(), all.indexOf(get())) { d, i ->
                    set(all[i]); paint(); d.dismiss()
                }.show()
        }
    }

    private val COUNT_CHOICES = listOf(1, 2, 3, 5, 7, 10, 15, 20)

    /** จำกัดครั้ง: ทั้งวัน หรือหลายช่วงเวลา แต่ละช่วงมีจำนวนครั้งของตัวเอง */
    private fun limitBox(pkg: String): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun paint() {
            box.removeAllViews()
            box.addView(Switch(this).apply {
                text = "จำกัดจำนวนครั้ง"; textSize = 15f
                isChecked = FocusPrefs.limitOn(this@SettingsActivity, pkg)
                setOnCheckedChangeListener { _, v -> FocusPrefs.setLimitOn(this@SettingsActivity, pkg, v); post { paint() } }
                setPadding(0, dp(8), 0, dp(8))
            })
            if (!FocusPrefs.limitOn(this, pkg)) return
            val win = FocusPrefs.limitWinOn(this, pkg)
            val chips = LinearLayout(this)
            fun chip(t: String, on: Boolean, click: () -> Unit) = chips.addView(TextView(this).apply {
                text = t; textSize = 13f; gravity = Gravity.CENTER
                setTextColor(if (on) 0xFF3C3489.toInt() else 0xFF757575.toInt())
                background = roundBg(if (on) 0xFFE3E0FB.toInt() else 0xFFF3F3F8.toInt(), 18)
                contentDescription = t + if (on) " เลือกอยู่" else ""
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(4)) })
            fun addSlot() = pickTime(20 * 60, "เริ่มจำกัดตอน") { from ->
                pickTime(23 * 60, "ถึงเวลา") { to ->
                    FocusPrefs.setLimitSlots(this, pkg, FocusPrefs.limitSlots(this, pkg) + FocusPrefs.LimitSlot(from, to, 3))
                    FocusPrefs.setLimitWinOn(this, pkg, true); paint()
                }
            }
            chip("ทั้งวัน", !win) { FocusPrefs.setLimitWinOn(this, pkg, false); paint() }
            chip("ตามช่วงเวลา", win) {
                if (FocusPrefs.limitSlots(this, pkg).isEmpty()) addSlot()
                else { FocusPrefs.setLimitWinOn(this, pkg, true); paint() }
            }
            box.addView(chips)
            if (!win) {
                box.addView(valueChip("ครั้ง/วัน", "จำกัดกี่ครั้งต่อวัน", COUNT_CHOICES,
                    { FocusPrefs.limitPerDay(this, pkg) }, { FocusPrefs.setLimitPerDay(this, pkg, it) }),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)).apply { setMargins(dp(3), dp(2), 0, dp(6)) })
                return
            }
            val slots = FocusPrefs.limitSlots(this, pkg)
            fun save(i: Int, sl: FocusPrefs.LimitSlot?) {
                val l = slots.toMutableList(); if (sl == null) l.removeAt(i) else l[i] = sl
                FocusPrefs.setLimitSlots(this, pkg, l)
                if (l.isEmpty()) FocusPrefs.setLimitWinOn(this, pkg, false)
                paint()
            }
            slots.forEachIndexed { i, sl ->
                box.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(3), dp(2), 0, dp(2))
                    addView(TextView(this@SettingsActivity).apply {
                        text = sl.text; textSize = 15f; gravity = Gravity.CENTER_VERTICAL
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setOnClickListener {
                            pickTime(sl.from, "เริ่มจำกัดตอน") { f -> pickTime(sl.to, "ถึงเวลา") { t -> save(i, sl.copy(from = f, to = t)) } }
                        }
                    }, LinearLayout.LayoutParams(0, dp(44), 1f))
                    addView(valueChip("ครั้ง", "ช่วง ${sl.text} กี่ครั้ง", COUNT_CHOICES, { sl.max }, { save(i, sl.copy(max = it)) }),
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)))
                    addView(TextView(this@SettingsActivity).apply {
                        text = "✕"; textSize = 16f; gravity = Gravity.CENTER; contentDescription = "ลบช่วง ${sl.text}"
                        setOnClickListener { save(i, null) }
                    }, LinearLayout.LayoutParams(dp(44), dp(44)))
                })
            }
            box.addView(TextView(this).apply {
                text = "+ เพิ่มช่วงเวลา"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(0xFF3F51B5.toInt())
                setOnClickListener { addSlot() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)))
        }
        paint()
        return box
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
    /** หน้าต่างตั้งเงื่อนไขเฉพาะแอปนี้ (รอก่อนกด / จำกัดครั้ง / เลือกเหตุผล) */
    private fun showAppFriction(app: AppEntry) {
        val pkg = app.pkg
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        box.addView(TextView(this).apply {
            text = "ปิดทั้งหมด = แบบปกติ (กด \"ใช้แอป 5 นาที\" ได้ทันที)"; textSize = 12f; setPadding(0, 0, 0, dp(8))
        })
        box.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val value = valueChip("วินาที", "รอกี่วินาที", listOf(5, 10, 15, 20, 30),
                { FocusPrefs.waitSeconds(this@SettingsActivity, pkg) }, { FocusPrefs.setWaitSeconds(this@SettingsActivity, pkg, it) })
            value.visibility = if (FocusPrefs.waitOn(this@SettingsActivity, pkg)) View.VISIBLE else View.GONE
            addView(TextView(this@SettingsActivity).apply { text = "รอก่อนใช้"; textSize = 15f; setTextColor(0xFF1B1B1F.toInt()) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(value, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)).apply { marginEnd = dp(8) })
            addView(Switch(this@SettingsActivity).apply {
                contentDescription = "รอก่อนใช้"
                isChecked = FocusPrefs.waitOn(this@SettingsActivity, pkg)
                setOnCheckedChangeListener { _, v ->
                    FocusPrefs.setWaitOn(this@SettingsActivity, pkg, v); value.visibility = if (v) View.VISIBLE else View.GONE
                }
            })
        })
        box.addView(limitBox(pkg))
        box.addView(Switch(this).apply {
            text = "เลือกเหตุผลก่อนเปิด"; textSize = 15f
            isChecked = FocusPrefs.reasonOn(this@SettingsActivity, pkg)
            setOnCheckedChangeListener { _, on -> FocusPrefs.setReasonOn(this@SettingsActivity, pkg, on) }
            setPadding(0, dp(8), 0, dp(8))
        })
        box.addView(Switch(this).apply {
            text = "จอเทาตอนใช้แอปนี้"; textSize = 15f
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
                "\nยอดวันนี้นับใหม่ตอน 08:30 น."
        })
        android.app.AlertDialog.Builder(this)
            .setTitle("เงื่อนไขของ ${app.label}")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("เสร็จ", null)
            .setNeutralButton("พัก / เอาออก", null)
            .setOnDismissListener { renderLists(); renderGrayCard() }
            .show().apply {
                getButton(android.app.AlertDialog.BUTTON_NEUTRAL).let { b ->
                    b.setOnClickListener { showAppMenu(b, app) { dismiss() } }
                }
            }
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
                GrayMode.setOn(this@SettingsActivity, on)
                renderGrayCard()
            }
            setPadding(0, dp(4), 0, dp(4))
        })
        root.addView(Switch(this).apply {
            text = "ป้ายแจ้งเตือนตอนจอเทา"; textSize = 15f
            isChecked = GrayMode.notifOn(this@SettingsActivity)
            setOnCheckedChangeListener { _, on ->
                if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
                }
                GrayMode.setNotifOn(this@SettingsActivity, on)
            }
            setPadding(0, dp(4), 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "ในช่วงเวลาที่ตั้ง แอปที่เลือกเป็นขาวดำ นอกช่วงเป็นสีปกติ " +
                "เลือกแอปได้โดยแตะแอปในรายการ → \"จอเทาตอนใช้แอปนี้\""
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

        grayBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(grayBox)
        renderGraySlots()
        buildGrayTail()
    }

    /** นอกช่วงเวลา: เทาช่วงท้ายของรอบ 5 นาที + เข้าซ้ำเร็วเทาทั้งรอบ */
    private fun buildGrayTail() {
        root.addView(TextView(this).apply {
            text = "นอกช่วงเวลา (ใช้ตอนเปิดโฟกัส)"; textSize = 13f; setPadding(0, dp(12), 0, dp(2))
        })
        val chips = LinearLayout(this)
        fun paint() {
            chips.removeAllViews()
            chips.visibility = if (GrayMode.tailOn(this)) View.VISIBLE else View.GONE
            listOf(30 to "30 วิ", 60 to "1 นาที", 120 to "2 นาที").forEach { (sec, name) ->
                val on = GrayMode.tailSeconds(this) == sec
                chips.addView(TextView(this).apply {
                    text = name; textSize = 13f; gravity = Gravity.CENTER
                    setTextColor(if (on) 0xFF3C3489.toInt() else 0xFF757575.toInt())
                    background = roundBg(if (on) 0xFFE3E0FB.toInt() else 0xFFF3F3F8.toInt(), 18)
                    contentDescription = name + if (on) " เลือกอยู่" else ""
                    setOnClickListener { GrayMode.setTailSeconds(this@SettingsActivity, sec); paint() }
                }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(4)) })
            }
        }
        root.addView(Switch(this).apply {
            text = "เทาช่วงท้ายก่อนครบ 5 นาที"; textSize = 15f
            isChecked = GrayMode.tailOn(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> GrayMode.setTailOn(this@SettingsActivity, on); paint() }
            setPadding(0, dp(4), 0, dp(4))
        })
        root.addView(chips)
        paint()
        root.addView(Switch(this).apply {
            text = "เข้าซ้ำใน 10 นาที = เทาทั้งรอบ"; textSize = 15f
            isChecked = GrayMode.repeatOn(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> GrayMode.setRepeatOn(this@SettingsActivity, on) }
            setPadding(0, dp(4), 0, dp(4))
        })
    }

    private val DAY_NAMES = listOf(2 to "จ", 3 to "อ", 4 to "พ", 5 to "พฤ", 6 to "ศ", 7 to "ส", 1 to "อา")

    private fun pickTime(cur: Int, title: String, done: (Int) -> Unit) {
        android.app.TimePickerDialog(this, { _, h, m -> done(h * 60 + m) }, cur / 60, cur % 60, true)
            .apply { setTitle(title) }.show()
    }

    private fun roundBg(color: Int, radius: Int = 14) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat(); setColor(color)
    }

    /** ส่วนช่วงเวลา: โหมดวันหยุด + รายการช่วงเวลาแบบบรรทัดเดียว */
    private fun renderGraySlots() {
        val box = grayBox; box.removeAllViews()
        val hol = GrayMode.holidayActive(this)

        // ---- โหมดวันหยุด ----
        if (hol) {
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(0xFFFAEEDA.toInt())
                setPadding(dp(14), dp(10), dp(14), dp(8))
                addView(TextView(this@SettingsActivity).apply {
                    text = "🏖 วันหยุด · ${GrayMode.fmt(GrayMode.holStart(this@SettingsActivity))}–${GrayMode.fmt(GrayMode.holEnd(this@SettingsActivity))}" +
                        " · เหลือ ${GrayMode.holDaysLeft(this@SettingsActivity)} วัน"
                    textSize = 15f; setTextColor(0xFF633806.toInt())
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = "ช่วงปกติพักไว้ให้ ครบแล้วกลับมาเอง"; textSize = 12f; setTextColor(0xFF854F0B.toInt())
                })
                addView(LinearLayout(this@SettingsActivity).apply {
                    gravity = Gravity.END
                    addView(Button(this@SettingsActivity).apply {
                        text = "แก้ไข"; textSize = 12f; setOnClickListener { holidayDialog() }
                    })
                    addView(Button(this@SettingsActivity).apply {
                        text = "จบวันหยุด"; textSize = 12f
                        setOnClickListener { GrayMode.stopHoliday(this@SettingsActivity); renderGraySlots(); renderGrayCard() }
                    })
                })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(6)) })
        } else {
            box.addView(Button(this).apply {
                text = "🏖  โหมดวันหยุด (1–4 วัน)"; textSize = 14f
                setOnClickListener { holidayDialog() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(4)) })
        }

        // ---- รายการช่วงเวลา ----
        val list = GrayMode.slots(this).toMutableList()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(0xFFF3F3F8.toInt())
            setPadding(dp(10), dp(2), dp(4), dp(2))
            alpha = if (hol) 0.45f else 1f
        }
        if (hol) card.addView(TextView(this).apply { text = "พักไว้ระหว่างวันหยุด"; textSize = 11f; setPadding(dp(2), dp(6), 0, 0) })
        list.forEachIndexed { i, sl ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            row.addView(TextView(this).apply {
                text = "${GrayMode.fmt(sl.start)}–${GrayMode.fmt(sl.end)}"; textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(4), dp(10), dp(6), dp(10))
                setOnClickListener {
                    pickTime(sl.start, "เวลาเริ่ม") { s0 ->
                        pickTime(sl.end, "เวลาสิ้นสุด") { e0 ->
                            list[i] = sl.copy(start = s0, end = e0); GrayMode.saveSlots(this@SettingsActivity, list)
                            renderGraySlots(); renderGrayCard()
                        }
                    }
                }
            })
            val days = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            DAY_NAMES.forEach { (k, n) ->
                val on = k in sl.days
                days.addView(TextView(this).apply {
                    text = n; textSize = 12f; gravity = Gravity.CENTER
                    setTextColor(if (on) 0xFF3C3489.toInt() else 0xFF9E9E9E.toInt())
                    if (on) typeface = android.graphics.Typeface.DEFAULT_BOLD
                    background = if (on) roundBg(0xFFE3E0FB.toInt(), 13) else null
                    contentDescription = n + if (on) " เลือกอยู่" else " ไม่ได้เลือก"
                    setOnClickListener {
                        val d = sl.days.toMutableSet(); if (k in d) d.remove(k) else d.add(k)
                        list[i] = sl.copy(days = d); GrayMode.saveSlots(this@SettingsActivity, list)
                        renderGraySlots(); renderGrayCard()
                    }
                }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { setMargins(dp(1), 0, dp(1), 0) })
            }
            row.addView(days, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "✕"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(0xFF9E9E9E.toInt())
                contentDescription = "ลบช่วงเวลานี้"
                setOnClickListener {
                    android.app.AlertDialog.Builder(this@SettingsActivity)
                        .setMessage("ลบช่วง ${GrayMode.fmt(sl.start)}–${GrayMode.fmt(sl.end)} ?")
                        .setPositiveButton("ลบ") { _, _ ->
                            list.removeAt(i); GrayMode.saveSlots(this@SettingsActivity, list); renderGraySlots(); renderGrayCard()
                        }.setNegativeButton("ยกเลิก", null).show()
                }
            }, LinearLayout.LayoutParams(dp(36), dp(40)))
            card.addView(row)
        }
        card.addView(TextView(this).apply {
            text = "+ เพิ่มช่วงเวลา"; textSize = 14f; setTextColor(0xFF3F51B5.toInt()); gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener {
                list.add(GrayMode.Slot(21 * 60, 23 * 60, (1..7).toSet()))
                GrayMode.saveSlots(this@SettingsActivity, list); renderGraySlots(); renderGrayCard()
            }
        })
        box.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, 0) })
        box.addView(TextView(this).apply {
            text = "แตะเวลาเพื่อแก้ · แตะตัวอักษรวันเพื่อเลือก · เริ่มเท่ากับสิ้นสุด = ทั้งวัน · ข้ามเที่ยงคืนได้"
            textSize = 12f; setPadding(dp(2), dp(4), 0, dp(4))
        })
    }

    /** ตั้งโหมดวันหยุด: จำนวนวัน 1–4 + ช่วงเวลา */
    private fun holidayDialog() {
        var n = 1
        var s0 = GrayMode.holStart(this); var e0 = GrayMode.holEnd(this)
        if (GrayMode.holidayActive(this)) n = GrayMode.holDaysLeft(this).coerceIn(1, 4)
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        v.addView(TextView(this).apply { text = "จำนวนวัน (นับวันนี้เป็นวันแรก · สูงสุด 4)"; textSize = 13f })
        val dayRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(10)) }
        fun stepBtn(t: String) = TextView(this).apply {
            text = t; textSize = 22f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(1), 0xFFC5C6D0.toInt()) }
        }
        val minus = stepBtn("−"); val plus = stepBtn("+")
        val num = TextView(this).apply { textSize = 22f; gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD }
        dayRow.addView(minus, LinearLayout.LayoutParams(dp(48), dp(48)))
        dayRow.addView(num, LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.WRAP_CONTENT))
        dayRow.addView(plus, LinearLayout.LayoutParams(dp(48), dp(48)))
        val endInfo = TextView(this).apply { textSize = 12f }
        fun paint() {
            num.text = "$n วัน"
            minus.alpha = if (n > 1) 1f else 0.3f; plus.alpha = if (n < 4) 1f else 0.3f
            val nowC = java.util.Calendar.getInstance()
            val early = nowC.get(java.util.Calendar.HOUR_OF_DAY) * 60 + nowC.get(java.util.Calendar.MINUTE) < 510
            val endDay = nowC.apply { add(java.util.Calendar.DAY_OF_MONTH, n - (if (early) 1 else 0)) }
            endInfo.text = "ปิดเองตอน 08:30 " + java.text.SimpleDateFormat("EEE d MMM", java.util.Locale("th", "TH")).format(endDay.time) +
                " แล้วกลับเป็นช่วงปกติ"
        }
        minus.setOnClickListener { if (n > 1) { n--; paint() } }
        plus.setOnClickListener { if (n < 4) { n++; paint() } }
        v.addView(dayRow)
        v.addView(TextView(this).apply { text = "ช่วงเวลาจอเทาในวันหยุด"; textSize = 13f })
        val tRow = LinearLayout(this)
        val sb = Button(this); val eb = Button(this)
        fun lab() { sb.text = "เริ่ม " + GrayMode.fmt(s0); eb.text = "ถึง " + GrayMode.fmt(e0) }
        sb.setOnClickListener { pickTime(s0, "เวลาเริ่ม") { s0 = it; lab() } }
        eb.setOnClickListener { pickTime(e0, "เวลาสิ้นสุด") { e0 = it; lab() } }
        tRow.addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        tRow.addView(eb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        v.addView(tRow); v.addView(endInfo)
        lab(); paint()
        android.app.AlertDialog.Builder(this).setTitle("🏖 โหมดวันหยุด").setView(v)
            .setPositiveButton("เริ่มวันหยุด") { _, _ ->
                GrayMode.startHoliday(this, n, s0, e0); renderGraySlots(); renderGrayCard()
            }
            .setNegativeButton("ยกเลิก", null).show()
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
            val active = FocusPrefs.distracting(this)
            val grayApps = apps.filter { it.pkg in active && GrayMode.appOn(this, it.pkg) }
            if (grayApps.isEmpty()) {
                grayCard.addView(TextView(this).apply {
                    text = "ยังไม่มีแอปที่ตั้งจอเทาไว้"; textSize = 12f
                })
            }
            grayApps.forEach { app ->
                val excepted = app.pkg in ex
                grayCard.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@SettingsActivity).apply { text = app.label; textSize = 15f; maxLines = 1 },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(Button(this@SettingsActivity).apply {
                        text = if (excepted) "กลับเป็นเทา" else "คืนสีรอบนี้"; textSize = 12f
                        setOnClickListener {
                            if (excepted) GrayMode.removeTempException(this@SettingsActivity, app.pkg)
                            else GrayMode.addTempException(this@SettingsActivity, app.pkg)
                            renderGrayCard()
                        }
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
