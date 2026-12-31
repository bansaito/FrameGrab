package com.v2f.framegrab

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * รอบแตกเฟรมปัจจุบันของชุดวิดีโอ ใช้ร่วมกันระหว่างหน้าแตกเฟรม (คนแตก) กับหน้าดูภาพ (ดูไปพร้อมกัน / แตกต่อ ⅓ ½ ¾)
 * ลดสัดส่วน = ย้ายภาพที่เกินไปพักไว้ (ไม่ลบ) · เพิ่ม = เอาที่พักไว้กลับมาก่อน แล้วแตกเพิ่มเฉพาะช่วงที่ยังไม่เคยแตก
 */
object VideoRun {
    @Volatile var busy = false
    @Volatile var frac = 1.0; private set
    /** เวลาเป้าหมายทั้งคลิป (ms) และแตกไปถึงเป้าหมายที่เท่าไหร่แล้ว */
    @Volatile var targets: List<Long> = emptyList(); private set
    @Volatile var pos = 0
    /** หน้าแตกเฟรมที่ยังเปิดคลิปอยู่ (ใช้สั่งแตกต่อ) */
    @Volatile var more: (() -> Unit)? = null
    @Volatile var stop: (() -> Unit)? = null
    /** หน้าดูภาพ: มีภาพเพิ่ม/ลด */
    @Volatile var onChange: (() -> Unit)? = null
    private var next = 1
    private val main = Handler(Looper.getMainLooper())

    private fun stash(c: Context) = File(c.filesDir, "vstash").apply { mkdirs() }

    @Synchronized fun begin(c: Context, t: List<Long>, owner: String?) {
        FrameStore.clear(c, video = true); stash(c).deleteRecursively()
        targets = t; pos = 0; next = 1; frac = 1.0
        // ชื่อบัญชีของทั้งชุด: เก็บครั้งเดียว ("-" = ไม่มีชื่อ ไม่ไปใช้ชื่อของชุดก่อนหน้า)
        FrameStore.setOwner(c, File(FrameStore.dir(c, true), "*c"), owner ?: "-")
    }
    private fun keep(): Int = if (frac >= 1 || targets.isEmpty()) targets.size else {
        val a = targets.first(); val cut = a + (targets.last() - a) * frac + 0.001
        targets.count { it <= cut }.coerceAtLeast(1)
    }
    /** จำนวนภาพที่จะได้ตามสัดส่วนที่เลือก */
    val goal get() = keep()
    /** เวลาตัด = กึ่งกลางระหว่างเป้าหมายสุดท้ายที่เก็บกับตัวถัดไป (เวลาเฟรมจริงคลาดได้ครึ่งเฟรม) */
    fun edge(): Long { val k = keep(); return if (k >= targets.size) Long.MAX_VALUE else (targets[k - 1] + targets[k]) / 2 }

    @Synchronized fun save(c: Context, b: Bitmap, ms: Long): File {
        val f = File(FrameStore.dir(c, true), String.format(Locale.US, "f_%06d_c_%09d.jpg", next++, ms))
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return f
    }
    /** ทำให้ภาพในชุดตรงกับสัดส่วนที่เลือก */
    @Synchronized fun cut(c: Context) {
        val e = edge(); val d = FrameStore.dir(c, true); val s = stash(c)
        for (f in FrameStore.list(c, true)) if (f.tMs > e) f.file.renameTo(File(s, f.file.name))
        for (f in s.listFiles() ?: emptyArray()) if ((f.name.removeSuffix(".jpg").substringAfterLast('_').toLongOrNull() ?: 0) <= e) f.renameTo(File(d, f.name))
    }
    fun canPart() = targets.size > 1 && more != null
    fun setPart(c: Context, f: Double) {
        frac = f; cut(c); changed(true)
        if (!busy && pos < goal) more?.invoke()
    }
    /** ชุดภาพถูกล้างจากที่อื่น: แตกต่อไม่ได้แล้ว */
    fun forget(c: Context) { stop?.invoke(); targets = emptyList(); pos = 0; stash(c).deleteRecursively() }

    private var lastAt = 0L; private var waiting = false
    /** บอกหน้าดูภาพ ไม่ถี่กว่า 5 ครั้ง/วิ */
    fun changed(now: Boolean = false) = main.post {
        val t = android.os.SystemClock.uptimeMillis()
        if (now || t - lastAt >= 200) { lastAt = t; onChange?.invoke() }
        else if (!waiting) { waiting = true; main.postDelayed({ waiting = false; lastAt = android.os.SystemClock.uptimeMillis(); onChange?.invoke() }, 200 - (t - lastAt)) }
    }
}
