package com.v2f.ankirounds

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.webkit.WebView

/**
 * ตัวตรวจความเร็ว: นับเวลาแต่ละประเภทระหว่างกดแทน + ข้อมูลเครื่องที่มีผลต่อความเร็ว
 * ใช้เทียบเครื่อง 2 เครื่อง (เช่น Xiaomi กับ Samsung) ว่าช้าตรงไหน
 */
class Diag {
    var tSleep = 0L; var nSleep = 0          // รอแบบตั้งเวลา (ตั้งใจรอ)
    var tWalk = 0L; var nWalk = 0; var nNodes = 0L   // อ่านหน้าจอไล่ทีละชิ้น
    var tFind = 0L; var nFind = 0            // ให้ระบบค้นข้อความให้ (findAccessibilityNodeInfosByText)
    var tAct = 0L; var nAct = 0              // สั่งกด/พิมพ์ (performAction)
    var tGesture = 0L; var nGesture = 0      // แตะ/กดค้างด้วยนิ้วจำลอง
    var tRoots = 0L; var nRoots = 0          // ขอหน้าต่างทั้งหมด (getWindows)
    val stages = ArrayList<Pair<String, Long>>()
    private var stageAt = System.currentTimeMillis()
    val t0 = System.currentTimeMillis()

    fun stage(name: String) {
        val now = System.currentTimeMillis()
        stages.add(name to (now - stageAt))
        stageAt = now
    }

    inline fun <T> walk(block: () -> Pair<T, Int>): T {
        val s = System.nanoTime()
        val (r, n) = block()
        tWalk += (System.nanoTime() - s) / 1_000_000; nWalk++; nNodes += n
        return r
    }

    fun summary(): String {
        val total = (System.currentTimeMillis() - t0).coerceAtLeast(1)
        fun pct(x: Long) = "${x * 100 / total}%"
        val other = (total - tSleep - tWalk - tFind - tAct - tGesture - tRoots).coerceAtLeast(0)
        val perNode = if (nNodes > 0) "%.2f".format(tWalk.toDouble() / nNodes) else "-"
        return buildString {
            append("==== 🔍 สรุปความเร็ว (รวม ${total} ms) ====\n")
            append("รอแบบตั้งเวลา   ${tSleep} ms (${pct(tSleep)}) · ${nSleep} ครั้ง\n")
            append("อ่านหน้าจอ      ${tWalk} ms (${pct(tWalk)}) · ${nWalk} ครั้ง · ${nNodes} ชิ้น · ${perNode} ms/ชิ้น\n")
            append("ค้นข้อความ      ${tFind} ms (${pct(tFind)}) · ${nFind} ครั้ง\n")
            append("ขอหน้าต่าง      ${tRoots} ms (${pct(tRoots)}) · ${nRoots} ครั้ง\n")
            append("สั่งกด/พิมพ์    ${tAct} ms (${pct(tAct)}) · ${nAct} ครั้ง\n")
            append("นิ้วจำลอง      ${tGesture} ms (${pct(tGesture)}) · ${nGesture} ครั้ง\n")
            append("อื่น ๆ          ${other} ms (${pct(other)})\n")
            append("---- แต่ละขั้น ----\n")
            for ((n, ms) in stages) append(String.format("%6d ms  %s\n", ms, n))
        }
    }

    companion object {
        private fun prop(k: String): String = try {
            val c = Class.forName("android.os.SystemProperties")
            (c.getMethod("get", String::class.java).invoke(null, k) as? String).orEmpty()
        } catch (_: Exception) { "" }

        /** ข้อมูลเครื่องที่มีผลกับความเร็ว */
        fun device(ctx: Context, prefs: Prefs): String = buildString {
            append("==== 📱 เครื่อง ====\n")
            append("รุ่น: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
            val hyper = prop("ro.mi.os.version.name").ifBlank { prop("ro.miui.ui.version.name") }
            val oneui = prop("ro.build.version.oneui")
            if (hyper.isNotBlank()) append("HyperOS/MIUI: $hyper\n")
            if (oneui.isNotBlank()) append("One UI: $oneui\n")
            val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
            append("CPU: ${Runtime.getRuntime().availableProcessors()} คอร์ · $soc\n")
            try {
                val wv = if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage() else null
                append("WebView: ${wv?.packageName ?: "?"} ${wv?.versionName ?: ""}\n")
            } catch (_: Exception) {}
            try {
                val pi = ctx.packageManager.getPackageInfo(Prefs.ANKI_PKG, 0)
                append("AnkiDroid: ${pi.versionName}\n")
            } catch (_: Exception) { append("AnkiDroid: ?\n") }
            val cr = ctx.contentResolver
            fun g(k: String) = try { Settings.Global.getFloat(cr, k) } catch (_: Exception) { 1f }
            append("ภาพเคลื่อนไหว: หน้าต่าง ${g(Settings.Global.WINDOW_ANIMATION_SCALE)}x · " +
                "เปลี่ยนหน้า ${g(Settings.Global.TRANSITION_ANIMATION_SCALE)}x · " +
                "ระยะเวลา ${g(Settings.Global.ANIMATOR_DURATION_SCALE)}x\n")
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            append("โหมดประหยัดพลังงาน: ${if (pm.isPowerSaveMode) "เปิด ⚠" else "ปิด"}\n")
            append("ยกเว้นการประหยัดแบต (AnkiRounds): ${if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) "ใช่" else "ไม่ ⚠"}\n")
            try {
                append("ยกเว้นการประหยัดแบต (AnkiDroid): ${if (pm.isIgnoringBatteryOptimizations(Prefs.ANKI_PKG)) "ใช่" else "ไม่"}\n")
            } catch (_: Exception) {}
            if (Build.VERSION.SDK_INT >= 29) {
                val th = pm.currentThermalStatus
                append("ความร้อน: ${listOf("ปกติ", "อุ่น", "ปานกลาง ⚠", "ร้อน ⚠", "ร้อนมาก ⚠", "ฉุกเฉิน ⚠", "ปิดเครื่อง ⚠").getOrElse(th) { "$th" }}\n")
            }
            if (Build.VERSION.SDK_INT >= 28) try {
                val us = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
                val b = us.appStandbyBucket
                append("กลุ่มพักแอป: ${when (b) { 10 -> "ใช้งานอยู่"; 20 -> "ใช้บ่อย"; 30 -> "ทำงานบ้าง ⚠"; 40 -> "นาน ๆ ใช้ ⚠"; 45 -> "จำกัด ⚠"; else -> "$b" }}\n")
            } catch (_: Exception) {}
            val acc = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').filter { it.isNotBlank() }
            append("ผู้ช่วยการเข้าถึงที่เปิด (${acc.size}): ${acc.joinToString(", ") { it.substringBefore('/') }}\n")
            append("ความเร็วในแอป: x${prefs.speedFactor}\n")
        }
    }
}
