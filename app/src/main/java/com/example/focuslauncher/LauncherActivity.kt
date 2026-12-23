package com.example.focuslauncher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

data class AppEntry(val label: String, val pkg: String, val icon: Drawable)

class LauncherActivity : Activity() {

    private lateinit var grid: GridView
    private lateinit var chip: TextView
    private val adapter = AppAdapter()

    // ฟิลเตอร์ขาวดำ: ตัวทำให้ไอคอนดูไม่น่ากด
    private val grayFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = loadApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_launcher)
        grid = findViewById(R.id.grid)
        chip = findViewById(R.id.focusChip)
        grid.adapter = adapter

        chip.setOnClickListener {
            FocusPrefs.setFocusOn(this, !FocusPrefs.isFocusOn(this))
            refresh()
        }
        findViewById<View>(R.id.settingsBtn).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        grid.setOnItemClickListener { _, _, pos, _ -> onAppTapped(adapter.getItem(pos)) }
        grid.setOnItemLongClickListener { _, _, pos, _ ->
            val app = adapter.getItem(pos)
            val nowSelected = app.pkg !in FocusPrefs.distracting(this)
            FocusPrefs.setDistracting(this, app.pkg, nowSelected)
            Toast.makeText(
                this,
                if (nowSelected) "เพิ่ม ${app.label} เป็นแอปที่ทำให้เสียสมาธิ"
                else "นำ ${app.label} ออกจากรายการ",
                Toast.LENGTH_SHORT
            ).show()
            refresh()
            true
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(packageReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(packageReceiver, filter)
        }
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        super.onDestroy()
    }

    // ปุ่มย้อนกลับบนหน้าโฮมไม่ต้องทำอะไร
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}

    private fun onAppTapped(app: AppEntry) {
        if (!FocusPrefs.isBlocked(this, app.pkg)) {
            launch(app.pkg)
            return
        }
        // ไม่หักดิบ: เตือนก่อน แต่ยังให้เลือกเล่นต่อได้อีก 5 นาที
        FocusDialog.show(
            this, app.label,
            timeUp = false,
            pkg = app.pkg,
            onUseFiveMinutes = {
                FocusPrefs.grantGrace(this, app.pkg)
                launch(app.pkg)
            },
            onOk = {}
        )
    }

    private fun launch(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(it)
        }
    }

    private fun loadApps() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .map {
                AppEntry(
                    it.loadLabel(pm).toString(),
                    it.activityInfo.packageName,
                    it.loadIcon(pm)
                )
            }
            .sortedBy { it.label.lowercase() }
        adapter.setApps(apps)
    }

    private fun refresh() {
        val on = FocusPrefs.isFocusOn(this)
        chip.text = if (on) "◉ โฟกัส: เปิด" else "○ โฟกัส: ปิด"
        chip.background = GradientDrawable().apply {
            cornerRadius = 100f
            setColor(if (on) 0xFF3F51B5.toInt() else 0x66000000)
        }
        adapter.notifyDataSetChanged()
    }

    inner class AppAdapter : BaseAdapter() {
        private var apps: List<AppEntry> = emptyList()

        fun setApps(list: List<AppEntry>) {
            apps = list
            notifyDataSetChanged()
        }

        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app, parent, false)
            val app = apps[position]
            val icon = v.findViewById<ImageView>(R.id.icon)
            val label = v.findViewById<TextView>(R.id.label)
            icon.setImageDrawable(app.icon)
            label.text = app.label

            if (FocusPrefs.isDimmed(this@LauncherActivity, app.pkg)) {
                icon.colorFilter = IconStyle.grayFilter()
                icon.alpha = 1f
                label.alpha = 1f
            } else {
                icon.clearColorFilter()
                icon.alpha = 1f
                label.alpha = 1f
            }
            return v
        }
    }
}
