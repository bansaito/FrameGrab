package com.v2f.framegrab

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * อ่านไฟล์ FLV (สตรีมไลฟ์) — ไม่พึ่ง Android เพื่อทดสอบบนคอมได้
 * รองรับ H.264, HEVC (แบบเดิม codec 12 และแบบใหม่ hvc1) และ AAC
 * ไฟล์ขาดกลางคัน (แอปถูกปิด/เน็ตหลุด) = อ่านได้ถึงชิ้นสุดท้ายที่ครบ
 */
class FlvReader(private val inp: InputStream) {
    enum class Kind { VIDEO_CONFIG, VIDEO, AUDIO_CONFIG, AUDIO, OTHER }
    class Tag(val kind: Kind, val dtsMs: Long, val ctsMs: Int, val key: Boolean, val hevc: Boolean, val data: ByteArray)

    var bytes = 0L; private set
    private val head = ByteArray(11)

    private fun full(b: ByteArray, n: Int): Boolean {
        var o = 0
        while (o < n) { val r = inp.read(b, o, n - o); if (r <= 0) return false; o += r }
        bytes += n
        return true
    }

    /** false = ไม่ใช่ FLV */
    fun start(): Boolean {
        val h = ByteArray(9)
        if (!full(h, 9) || h[0] != 'F'.code.toByte() || h[1] != 'L'.code.toByte() || h[2] != 'V'.code.toByte()) return false
        val skip = u32(h, 5).toInt() - 9 + 4
        return skip in 4..1024 && full(ByteArray(skip), skip)
    }

    fun next(): Tag? {
        if (!full(head, 11)) return null
        val type = head[0].toInt() and 0x1f
        val size = u24(head, 1)
        val ts = (u24(head, 4).toLong() or ((head[7].toLong() and 0xff) shl 24))
        val d = ByteArray(size)
        if (!full(d, size) || !full(head, 4)) return null
        return when (type) {
            9 -> video(d, ts)
            8 -> audio(d, ts)
            else -> Tag(Kind.OTHER, ts, 0, false, false, EMPTY)
        }
    }

    private fun video(d: ByteArray, ts: Long): Tag {
        val other = Tag(Kind.OTHER, ts, 0, false, false, EMPTY)
        if (d.size < 5) return other
        val b0 = d[0].toInt() and 0xff
        if (b0 and 0x80 != 0) {   // enhanced FLV
            val key = (b0 shr 4) and 7 == 1
            val hevc = when (String(d, 1, 4, Charsets.ISO_8859_1)) { "hvc1" -> true; "avc1" -> false; else -> return other }
            return when (b0 and 0x0f) {
                0 -> Tag(Kind.VIDEO_CONFIG, ts, 0, true, hevc, d.copyOfRange(5, d.size))
                1 -> if (d.size < 8) other else Tag(Kind.VIDEO, ts, s24(d, 5), key, hevc, d.copyOfRange(8, d.size))
                3 -> Tag(Kind.VIDEO, ts, 0, key, hevc, d.copyOfRange(5, d.size))
                else -> other
            }
        }
        val codec = b0 and 0x0f
        if (codec != 7 && codec != 12) return other
        val body = d.copyOfRange(5, d.size)
        return when (d[1].toInt()) {
            0 -> Tag(Kind.VIDEO_CONFIG, ts, 0, true, codec == 12, body)
            1 -> Tag(Kind.VIDEO, ts, s24(d, 2), b0 shr 4 == 1, codec == 12, body)
            else -> other
        }
    }

    private fun audio(d: ByteArray, ts: Long): Tag {
        if (d.size < 3 || (d[0].toInt() and 0xff) shr 4 != 10) return Tag(Kind.OTHER, ts, 0, false, false, EMPTY)
        return Tag(if (d[1].toInt() == 0) Kind.AUDIO_CONFIG else Kind.AUDIO, ts, 0, true, false, d.copyOfRange(2, d.size))
    }

    companion object {
        val EMPTY = ByteArray(0)
        /** กวาดเฉพาะค่าตั้งต้นภาพ/เสียงทั้งไฟล์ (ข้ามเนื้อภาพ จึงเร็ว) */
        fun headers(f: java.io.File, on: (Tag) -> Unit) = java.io.RandomAccessFile(f, "r").use { r ->
            val len = r.length(); if (len < 13) return@use
            val h = ByteArray(17); r.readFully(h, 0, 9)
            if (h[0] != 'F'.code.toByte() || h[1] != 'L'.code.toByte() || h[2] != 'V'.code.toByte()) return@use
            var pos = u32(h, 5) + 4
            while (pos + 17 <= len) {
                r.seek(pos); r.readFully(h)
                val size = u24(h, 1); val all = 11 + size + 4
                if (pos + all > len) return@use
                val type = h[0].toInt() and 0x1f; val b0 = h[11].toInt() and 0xff
                val cfg = if (type == 9) (if (b0 and 0x80 != 0) b0 and 0x0f == 0 else h[12].toInt() == 0) else type == 8 && b0 shr 4 == 10 && h[12].toInt() == 0
                if (cfg && size in 2..100_000) {
                    val b = ByteArray(all); r.seek(pos); r.readFully(b)
                    FlvReader(b.inputStream()).next()?.takeIf { it.kind == Kind.VIDEO_CONFIG || it.kind == Kind.AUDIO_CONFIG }?.let(on)
                }
                pos += all
            }
        }
        fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xff) shl 8) or (b[o + 1].toInt() and 0xff)
        fun u24(b: ByteArray, o: Int) = ((b[o].toInt() and 0xff) shl 16) or u16(b, o + 1)
        fun s24(b: ByteArray, o: Int) = (u24(b, o) shl 8) shr 8
        fun u32(b: ByteArray, o: Int) = (u16(b, o).toLong() shl 16) or u16(b, o + 2).toLong()
    }
}

/** ค่าตั้งต้นของภาพ (avcC / hvcC) → ชุดพารามิเตอร์แบบ Annex-B + ขนาดภาพ */
class VideoConfig(raw: ByteArray, val hevc: Boolean) {
    val csd0: ByteArray
    val csd1: ByteArray?      // H.264 เท่านั้น (PPS)
    val width: Int
    val height: Int
    private val lenSize: Int

    init {
        if (!hevc) {
            lenSize = (raw[4].toInt() and 3) + 1
            val sps = ByteArrayOutputStream(); val pps = ByteArrayOutputStream()
            var o = 6; var first: ByteArray? = null
            repeat(raw[5].toInt() and 0x1f) { val n = FlvReader.u16(raw, o); val x = raw.copyOfRange(o + 2, o + 2 + n); if (first == null) first = x; sps.write(SC); sps.write(x); o += 2 + n }
            repeat(raw[o++].toInt() and 0xff) { val n = FlvReader.u16(raw, o); pps.write(SC); pps.write(raw, o + 2, n); o += 2 + n }
            csd0 = sps.toByteArray(); csd1 = pps.toByteArray()
            val (w, h) = avcSize(first ?: throw IllegalArgumentException("no SPS"))
            width = w; height = h
        } else {
            lenSize = (raw[21].toInt() and 3) + 1
            val all = ByteArrayOutputStream()
            var o = 23; var sps: ByteArray? = null
            repeat(raw[22].toInt() and 0xff) {
                val type = raw[o].toInt() and 0x3f; val cnt = FlvReader.u16(raw, o + 1); o += 3
                repeat(cnt) {
                    val n = FlvReader.u16(raw, o); val x = raw.copyOfRange(o + 2, o + 2 + n); o += 2 + n
                    if (type == 33 && sps == null) sps = x
                    if (type in 32..34) { all.write(SC); all.write(x) }
                }
            }
            csd0 = all.toByteArray(); csd1 = null
            val (w, h) = hevcSize(sps ?: throw IllegalArgumentException("no SPS"))
            width = w; height = h
        }
    }

    /** ชิ้นภาพแบบ "ความยาวนำหน้า" → แบบ start code (MediaMuxer ต้องการแบบนี้) */
    fun annexB(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(d.size + 32)
        var o = 0
        while (o + lenSize <= d.size) {
            var n = 0
            repeat(lenSize) { n = (n shl 8) or (d[o++].toInt() and 0xff) }
            if (n <= 0) continue
            if (n > d.size - o) break
            out.write(SC); out.write(d, o, n); o += n
        }
        return out.toByteArray()
    }

    private class Bits(nal: ByteArray, skip: Int) {
        private val b: ByteArray
        private var p = 0
        init {   // ตัด emulation prevention (00 00 03)
            val o = ByteArrayOutputStream(); var z = 0
            for (i in skip until nal.size) { val v = nal[i].toInt() and 0xff; if (z >= 2 && v == 3) { z = 0; continue }; o.write(v); z = if (v == 0) z + 1 else 0 }
            b = o.toByteArray()
        }
        fun u(n: Int): Int { var v = 0; repeat(n) { v = (v shl 1) or (if (p shr 3 < b.size) (b[p shr 3].toInt() shr (7 - (p and 7))) and 1 else 0); p++ }; return v }
        fun skip(n: Int) { p += n }
        fun ue(): Int { var z = 0; while (u(1) == 0 && z < 31) z++; return (1 shl z) - 1 + (if (z > 0) u(z) else 0) }
        fun se(): Int { val k = ue(); return if (k and 1 == 1) (k + 1) / 2 else -(k / 2) }
    }

    companion object {
        private val SC = byteArrayOf(0, 0, 0, 1)

        private fun avcSize(sps: ByteArray): Pair<Int, Int> {
            val r = Bits(sps, 1)
            val profile = r.u(8); r.skip(16); r.ue()
            var chroma = 1; var separate = 0
            if (profile in intArrayOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)) {
                chroma = r.ue(); if (chroma == 3) separate = r.u(1)
                r.ue(); r.ue(); r.skip(1)
                if (r.u(1) == 1) for (i in 0 until if (chroma != 3) 8 else 12) if (r.u(1) == 1) {
                    var last = 8; var next = 8
                    for (j in 0 until if (i < 6) 16 else 64) { if (next != 0) next = (last + r.se() + 256) % 256; last = if (next == 0) last else next }
                }
            }
            r.ue()
            when (r.ue()) { 0 -> r.ue(); 1 -> { r.skip(1); r.se(); r.se(); repeat(r.ue()) { r.se() } } }
            r.ue(); r.skip(1)
            val wMbs = r.ue() + 1; val hMap = r.ue() + 1; val frameOnly = r.u(1)
            if (frameOnly == 0) r.skip(1)
            r.skip(1)
            var w = wMbs * 16; var h = (2 - frameOnly) * hMap * 16
            if (r.u(1) == 1) {
                val l = r.ue(); val ri = r.ue(); val t = r.ue(); val bt = r.ue()
                val arr = if (separate == 1) 0 else chroma
                val cx = if (arr == 1 || arr == 2) 2 else 1
                val cy = (if (arr == 1) 2 else 1) * (2 - frameOnly)
                w -= (l + ri) * cx; h -= (t + bt) * cy
            }
            return w to h
        }

        private fun hevcSize(sps: ByteArray): Pair<Int, Int> {
            val r = Bits(sps, 2)
            r.skip(4); val sub = r.u(3); r.skip(1)
            r.skip(88); r.skip(8)
            val pp = IntArray(8); val lp = IntArray(8)
            for (i in 0 until sub) { pp[i] = r.u(1); lp[i] = r.u(1) }
            if (sub > 0) r.skip((8 - sub) * 2)
            for (i in 0 until sub) { if (pp[i] == 1) r.skip(88); if (lp[i] == 1) r.skip(8) }
            r.ue()
            val chroma = r.ue(); if (chroma == 3) r.skip(1)
            var w = r.ue(); var h = r.ue()
            if (r.u(1) == 1) {
                val l = r.ue(); val ri = r.ue(); val t = r.ue(); val b = r.ue()
                val cx = if (chroma == 1 || chroma == 2) 2 else 1; val cy = if (chroma == 1) 2 else 1
                w -= (l + ri) * cx; h -= (t + b) * cy
            }
            return w to h
        }
    }
}

/** เวลาต่อเนื่องข้ามการต่อสตรีมใหม่: เวลาถอยหลังหรือกระโดดเกิน 10 วิ = ต่อจากของเดิม */
class Clock {
    private var off = Long.MIN_VALUE
    private var last = 0L
    fun newFile() { if (off != Long.MIN_VALUE) off = Long.MAX_VALUE }
    /** คืนเวลา (ms) เริ่มที่ 0 */
    fun at(ts: Long): Long {
        if (off == Long.MIN_VALUE) { off = -ts; last = 0 }
        else if (off == Long.MAX_VALUE) off = last + 33 - ts
        val t = ts + off
        if (t < last - 3000 || t > last + 10_000) { off = last + 33 - ts; last += 33; return last }
        if (t > last) last = t
        return maxOf(0, t)
    }
}
