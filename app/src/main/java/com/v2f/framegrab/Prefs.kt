package com.v2f.framegrab

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private fun sp(c: Context): SharedPreferences = c.getSharedPreferences("framegrab", Context.MODE_PRIVATE)

    val INTERVALS = floatArrayOf(0.1f, 0.2f, 0.25f, 0.5f, 1f)
    val MAX_SECONDS = intArrayOf(15, 30, 60, 0) // 0 = ไม่จำกัด (สูงสุด 5 นาที)

    fun interval(c: Context): Float = sp(c).getFloat("interval", 0.25f)
    fun setInterval(c: Context, v: Float) = sp(c).edit().putFloat("interval", v).apply()

    fun maxSeconds(c: Context): Int = sp(c).getInt("maxSec", 30)
    fun setMaxSeconds(c: Context, v: Int) = sp(c).edit().putInt("maxSec", v).apply()

    /** แสดงปุ่มหยุดระหว่างอัด (ใช้เมื่ออนุญาตแบบ "แอปเดียว" ปุ่มจะไม่ติดในภาพ) */
    fun keepStopButton(c: Context): Boolean = sp(c).getBoolean("keepStop2", true)
    fun setKeepStopButton(c: Context, v: Boolean) = sp(c).edit().putBoolean("keepStop2", v).apply()

    /** หยุดอัดเองเมื่อคลิปวนกลับมาต้น */
    fun autoStop(c: Context): Boolean = sp(c).getBoolean("autoStop", true)
    fun setAutoStop(c: Context, v: Boolean) = sp(c).edit().putBoolean("autoStop", v).apply()
    /** ใส่ชื่อบัญชีจากหน้าจอในชื่อไฟล์ (ปิดได้ถ้าได้ชื่อผิด) */
    fun nameFromScreen(c: Context): Boolean = sp(c).getBoolean("nameFromScreen", true)
    // อ่านชื่อจากภาพ (OCR) เมื่อการช่วยเหลือพิเศษไม่ทำงาน — ปิดเป็นค่าเริ่มต้น
    fun nameOcr(c: Context): Boolean = sp(c).getBoolean("nameOcr", false)
    fun setNameOcr(c: Context, v: Boolean) = sp(c).edit().putBoolean("nameOcr", v).apply()
    // ผลอ่านชื่อจากภาพครั้งล่าสุด (แสดงในหน้าตั้งค่า ไว้ดูว่าทำไมได้/ไม่ได้ชื่อ)
    // แตกเฟรมจากวิดีโอ: ทุกกี่วินาที
    fun extractEvery(c: Context): Double = sp(c).getFloat("extractEvery", 0.1f).toDouble().let { Math.round(it * 10) / 10.0 }
    fun setExtractEvery(c: Context, v: Double) = sp(c).edit().putFloat("extractEvery", v.toFloat()).apply()
    fun lastOcr(c: Context): String? = sp(c).getString("lastOcr", null)
    fun setLastOcr(c: Context, v: String) = sp(c).edit().putString("lastOcr", v).apply()
    fun setNameFromScreen(c: Context, v: Boolean) = sp(c).edit().putBoolean("nameFromScreen", v).apply()
    /** ⟲ บันทึกย้อนหลังกี่วินาที */
    val REPLAY_SECS = intArrayOf(15, 30, 60, 120)
    fun replaySec(c: Context): Int = sp(c).getInt("replaySec", 30)
    fun setReplaySec(c: Context, v: Int) = sp(c).edit().putInt("replaySec", v).apply()
    /** 🎥 หยุดอัดวิดีโอเองเมื่อภาพนิ่ง 10 วิ (ไลฟ์จบ) */
    fun videoAutoStop(c: Context): Boolean = sp(c).getBoolean("videoAutoStop", true)
    fun setVideoAutoStop(c: Context, v: Boolean) = sp(c).edit().putBoolean("videoAutoStop", v).apply()
    /** เมนู "คัดลอกข้อความบนจอ" (ปิดเป็นค่าเริ่มต้น) */
    fun copyText(c: Context): Boolean = sp(c).getBoolean("copyText", false)
    fun setCopyText(c: Context, v: Boolean) = sp(c).edit().putBoolean("copyText", v).apply()
    /** ป้าย ✓ ภาพที่บันทึกแล้ว + กันบันทึกซ้ำ (เปิดเป็นค่าเริ่มต้น) */
    fun saveMarks(c: Context): Boolean = sp(c).getBoolean("saveMarks", true)
    fun setSaveMarks(c: Context, v: Boolean) = sp(c).edit().putBoolean("saveMarks", v).apply()
    /** สั่นต่างกันตามผลการบันทึก (ปิดเป็นค่าเริ่มต้น) */
    /** หลังลากกรอบเอง (โหมดอัตโนมัติ/สัดส่วน): true = แบบเก่า ค้างกรอบจนเปลี่ยนคลิป + ตัดขอบดำให้, false = กลับไปตามวิดีโอใน 5 วิ */
    fun dragHold(c: Context): Boolean = sp(c).getBoolean("dragHold", true)
    fun setDragHold(c: Context, v: Boolean) = sp(c).edit().putBoolean("dragHold", v).apply()

    /** แบบใหม่: กรอบย้ายเงียบ ๆ (ไม่สว่างขึ้น + เลื่อนนุ่ม) */
    fun guideQuiet(c: Context): Boolean = sp(c).getBoolean("guideQuiet", true)
    fun setGuideQuiet(c: Context, v: Boolean) = sp(c).edit().putBoolean("guideQuiet", v).apply()
    /** แบบใหม่: รอให้ตำแหน่งนิ่ง ~0.5 วิ ก่อนย้ายกรอบ และไม่ย้ายถ้าต่างกันไม่ถึง 5% */
    fun guideSteady(c: Context): Boolean = sp(c).getBoolean("guideSteady2", true)
    fun setGuideSteady(c: Context, v: Boolean) = sp(c).edit().putBoolean("guideSteady2", v).apply()

    /** ป้ายเล็กกลางล่าง "บันทึกภาพที่ N แล้ว" (1 วิ) */
    fun saveNotice(c: Context): Boolean = sp(c).getBoolean("saveNotice", true)
    fun setSaveNotice(c: Context, v: Boolean) = sp(c).edit().putBoolean("saveNotice", v).apply()

    fun saveHaptic(c: Context): Boolean = sp(c).getBoolean("saveHaptic", false)
    fun setSaveHaptic(c: Context, v: Boolean) = sp(c).edit().putBoolean("saveHaptic", v).apply()
    /** แอนิเมชันตอนบันทึก (ปิดเป็นค่าเริ่มต้น) */
    /** แอนิเมชัน ✓ มุมภาพตอนบันทึกเสร็จ (ดู CheckBadge.STYLES) */
    fun checkAnim(c: Context): String = sp(c).getString("checkAnim3", "none") ?: "none"
    fun setCheckAnim(c: Context, v: String) = sp(c).edit().putString("checkAnim3", v).apply()
    fun saveAnim(c: Context): Boolean = sp(c).getBoolean("saveAnim", false)
    fun setSaveAnim(c: Context, v: Boolean) = sp(c).edit().putBoolean("saveAnim", v).apply()
    /** ข้ามภาพที่ซ้ำกับภาพก่อนหน้า (วิดีโอค้าง/รูปนิ่ง) */
    fun skipDuplicates(c: Context): Boolean = sp(c).getBoolean("skipDup", true)
    fun setSkipDuplicates(c: Context, v: Boolean) = sp(c).edit().putBoolean("skipDup", v).apply()
    /** กดค้างหน้าจอให้เองตอนจับภาพ/อัด (ซ่อนชื่อโปรไฟล์ของสตอรี่) */
    fun holdShot(c: Context): Boolean = sp(c).getBoolean("holdShot", false)
    fun setHoldShot(c: Context, v: Boolean) = sp(c).edit().putBoolean("holdShot", v).apply()
    fun holdRec(c: Context): Boolean = sp(c).getBoolean("holdRec", false)
    fun setHoldRec(c: Context, v: Boolean) = sp(c).edit().putBoolean("holdRec", v).apply()
    /** หยุดอัดเองเมื่อขึ้นสตอรี่ใหม่ */
    fun stopOnNewStory(c: Context): Boolean = sp(c).getBoolean("stopNewStory", true)
    fun setStopOnNewStory(c: Context, v: Boolean) = sp(c).edit().putBoolean("stopNewStory", v).apply()

    /** ส่วนที่จะเก็บ: 0 ทั้งจอ, 1 ตัดขอบอัตโนมัติ, 2 กรอบที่ตั้งเอง */
    fun cropMode(c: Context): Int = sp(c).getInt("cropMode", 0)
    fun setCropMode(c: Context, v: Int) = sp(c).edit().putInt("cropMode", v).apply()
    /** กรอบที่เลือก: "full", "auto", "custom" หรือสัดส่วนเช่น "9:16" */
    // ยังไม่เคยเลือก (ติดตั้งใหม่ / ล้างข้อมูลแอป) = อัตโนมัติ (เดิมเป็นทั้งจอ ทำให้ดูเหมือนหากรอบไม่เจอ)
    fun cropPreset(c: Context): String = sp(c).getString("cropPreset", null) ?: when (sp(c).getInt("cropMode", 1)) {
        0 -> "full"; 2 -> "custom"; else -> "auto"
    }
    fun setCropPreset(c: Context, v: String) = sp(c).edit().putString("cropPreset", v).apply()

    /** v3.3: เวอร์ชันก่อนลากกรอบแล้วกลายเป็น "custom" ถาวร (กรอบหยุดตามวิดีโอ) → คืนเป็นอัตโนมัติครั้งเดียว */
    fun migrateCustomOnce(c: Context) {
        val p = sp(c)
        if (p.getBoolean("mig33", false)) return
        p.edit().putBoolean("mig33", true).apply {
            if (p.getString("cropPreset", null) == "custom") putString("cropPreset", "auto")
        }.apply()
    }

    /** แสดงกรอบบนจอ (ซ่อนเองตอนจับภาพ จึงไม่ติดในภาพ) */
    fun showGuide(c: Context): Boolean = sp(c).getBoolean("showGuide", true)
    fun setShowGuide(c: Context, v: Boolean) = sp(c).edit().putBoolean("showGuide", v).apply()

    /** 📸 จับภาพนี้ แล้วบันทึกลงแกลเลอรีให้เลย */
    fun autoSaveSingle(c: Context): Boolean = sp(c).getBoolean("autoSaveSingle", true)
    fun setAutoSaveSingle(c: Context, v: Boolean) = sp(c).edit().putBoolean("autoSaveSingle", v).apply()

    /** แสดงปุ่มลอยเฉพาะใน TikTok / Instagram / Facebook */
    fun onlyInVideoApps(c: Context): Boolean = sp(c).getBoolean("onlyInApps", true)
    fun setOnlyInVideoApps(c: Context, v: Boolean) = sp(c).edit().putBoolean("onlyInApps", v).apply()

    /** ภาพที่ดูค้างไว้ในหน้าดูภาพ (ชื่อไฟล์) */
    /** ภาพที่ดูค้างไว้ แยกตามชุด (จับจากจอ / แตกจากวิดีโอ) */
    fun viewerLast(c: Context, video: Boolean = false): String? = sp(c).getString(if (video) "viewerLastV" else "viewerLast", null)
    fun setViewerLast(c: Context, v: String?, video: Boolean = false) = sp(c).edit().putString(if (video) "viewerLastV" else "viewerLast", v).apply()

    /** แสดงปุ่มลอยและกรอบเฉพาะตอนดูสตอรี่ (TikTok / IG / FB) */
    fun storyOnly(c: Context): Boolean = sp(c).getBoolean("storyOnly", true)
    fun setStoryOnly(c: Context, v: Boolean) = sp(c).edit().putBoolean("storyOnly", v).apply()

    fun hasCustomCrop(c: Context): Boolean = sp(c).contains("cropL")
    fun cropRect(c: Context): FloatArray = sp(c).let {
        floatArrayOf(it.getFloat("cropL", 0f), it.getFloat("cropT", 0f), it.getFloat("cropR", 1f), it.getFloat("cropB", 1f))
    }
    fun setCropRect(c: Context, l: Float, t: Float, r: Float, b: Float) =
        sp(c).edit().putFloat("cropL", l).putFloat("cropT", t).putFloat("cropR", r).putFloat("cropB", b).apply()

    fun bubbleX(c: Context): Int = sp(c).getInt("bx", -1)
    fun bubbleY(c: Context): Int = sp(c).getInt("by", -1)
    fun setBubble(c: Context, x: Int, y: Int) = sp(c).edit().putInt("bx", x).putInt("by", y).apply()

    fun intervalLabel(v: Float): String = if (v == 1f) "1" else v.toString()
    fun maxLabel(v: Int): String = if (v == 0) "ไม่จำกัด" else "$v วิ"

    // อัดไลฟ์
    val LIVE_LEVELS = listOf("คมสุด", "กลาง", "ประหยัด")
    fun liveLevel(c: Context) = sp(c).getInt("live_level", 0).coerceIn(0, 2)
    fun setLiveLevel(c: Context, v: Int) = sp(c).edit().putInt("live_level", v).apply()
    fun liveThumb(c: Context) = sp(c).getBoolean("live_thumb", true)
    fun setLiveThumb(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_thumb", v).apply()
    fun liveMulti(c: Context) = sp(c).getBoolean("live_multi", true)
    fun setLiveMulti(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_multi", v).apply()
    /** ปุ่มอัดลอยในไลฟ์: แตะทีเดียว แอปกดแชร์/คัดลอกลิงก์ให้ (ต้องเปิดการช่วยเหลือพิเศษ) */
    fun liveMacro(c: Context) = sp(c).getBoolean("live_macro", true)
    fun setLiveMacro(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_macro", v).apply()
    /** ปุ่มอัดลอยแบบคัดลอกลิงก์เอง */
    fun liveCopy(c: Context) = sp(c).getBoolean("live_copy", false)
    fun setLiveCopy(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_copy", v).apply()
    /** ไลฟ์จำกัดอายุ: เปิด Kiwi แล้วรับลิงก์กลับมาอัดเอง */
    fun liveKiwi(c: Context) = sp(c).getBoolean("live_kiwi", true)
    fun setLiveKiwi(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_kiwi", v).apply()
    /** แตะภาพในแถบแจ้งเตือน = เปิดไลฟ์ */
    fun liveJump(c: Context) = sp(c).getBoolean("live_jump", true)
    fun setLiveJump(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_jump", v).apply()
    /** เฝ้าคนโปรด */
    fun liveWatch(c: Context) = sp(c).getBoolean("live_watch", true)
    fun setLiveWatch(c: Context, v: Boolean) = sp(c).edit().putBoolean("live_watch", v).apply()
    const val FAV_MAX = 10
    private fun list(c: Context, k: String) = (sp(c).getString(k, "") ?: "").split(' ').filter { it.isNotEmpty() }
    fun liveFavs(c: Context): List<String> = list(c, "live_favs")
    fun setLiveFavs(c: Context, v: List<String>) = sp(c).edit().putString("live_favs", v.distinctBy { it.lowercase() }.take(FAV_MAX).joinToString(" ")).apply()
    fun liveRecent(c: Context): List<String> = list(c, "live_recent")
    fun addLiveRecent(c: Context, v: String) = sp(c).edit().putString("live_recent", (listOf(v) + liveRecent(c)).distinctBy { it.lowercase() }.take(12).joinToString(" ")).apply()
    fun liveBubble(c: Context) = sp(c).getFloat("live_bx", 0.86f) to sp(c).getFloat("live_by", 0.42f)
    fun setLiveBubble(c: Context, x: Float, y: Float) = sp(c).edit().putFloat("live_bx", x).putFloat("live_by", y).apply()
    // ---------- หน้าดูภาพ (แบบเดียวกับส่วนเสริม Video to Frames มือถือ) ----------
    private fun b(c: Context, k: String) = sp(c).getBoolean(k, true)
    private fun sb(c: Context, k: String, v: Boolean) = sp(c).edit().putBoolean(k, v).apply()
    /** กดปุ่ม ‹ › ค้าง = เลื่อนต่อเนื่อง */
    fun vHold(c: Context) = b(c, "v_hold"); fun setVHold(c: Context, v: Boolean) = sb(c, "v_hold", v)
    /** ค้างแล้วลากขึ้น = เร็วขึ้น ลากลง = ถอย */
    fun vHoldDrag(c: Context) = b(c, "v_hold_drag"); fun setVHoldDrag(c: Context, v: Boolean) = sb(c, "v_hold_drag", v)
    /** เลขความเร็วอยู่ในปุ่ม (ปิด = ป้ายข้างปุ่ม) */
    fun vHoldNum(c: Context) = b(c, "v_hold_num"); fun setVHoldNum(c: Context, v: Boolean) = sb(c, "v_hold_num", v)
    fun vHoldSpeed(c: Context) = sp(c).getInt("v_hold_speed", 7).coerceIn(1, 40)
    fun setVHoldSpeed(c: Context, v: Int) = sp(c).edit().putInt("v_hold_speed", v.coerceIn(1, 40)).apply()
    fun vHoldStep(c: Context) = sp(c).getInt("v_hold_step", 1).coerceIn(1, 10)
    fun setVHoldStep(c: Context, v: Int) = sp(c).edit().putInt("v_hold_step", v.coerceIn(1, 10)).apply()
    /** เปิดดูตั้งแต่ภาพแรก ไม่ต้องรอแตกเสร็จ */
    fun vLive(c: Context) = b(c, "v_live"); fun setVLive(c: Context, v: Boolean) = sb(c, "v_live", v)
    /** แถบเลื่อนแทนแถบภาพย่อ */
    fun vScrub(c: Context) = b(c, "v_scrub"); fun setVScrub(c: Context, v: Boolean) = sb(c, "v_scrub", v)
    /** แตะบาร์ = ภาพนิ่ง ลากแล้วค่อยเลื่อน */
    fun vScrubStill(c: Context) = b(c, "v_scrub_still"); fun setVScrubStill(c: Context, v: Boolean) = sb(c, "v_scrub_still", v)
    /** ปุ่ม ‹ › โผล่เฉพาะฝั่งที่แตะ (ปิด = เห็นทั้งสองข้างตลอด) */
    fun vArrowTouch(c: Context) = b(c, "v_arrow_touch"); fun setVArrowTouch(c: Context, v: Boolean) = sb(c, "v_arrow_touch", v)
    /** แถบบน/แถบเลื่อนจางเองเมื่อไม่แตะ */
    fun vFade(c: Context) = b(c, "v_fade"); fun setVFade(c: Context, v: Boolean) = sb(c, "v_fade", v)
    /** ค่าเริ่มต้นใหม่: แตกทุก 0.1 วิ (เปลี่ยนให้ครั้งเดียว หลังจากนั้นเลือกเองได้) */
    fun migrate(c: Context) { if (!sp(c).getBoolean("every01", false)) sp(c).edit().putBoolean("every01", true).putFloat("extractEvery", 0.1f).apply() }
}
