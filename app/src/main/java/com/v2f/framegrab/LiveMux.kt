package com.v2f.framegrab

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.nio.ByteBuffer

/**
 * รวมไฟล์ดิบของไลฟ์ (.flv หลายท่อน) เป็น MP4 ในแกลเลอรี (Movies/FrameGrab) — ไม่บีบอัดใหม่ คุณภาพเท่าสตรีม
 * TikTok ปรับการเข้ารหัส/ความชัดระหว่างไลฟ์ได้หลายสิบครั้ง (ตามเน็ตของเจ้าของไลฟ์) → ยังเป็นไฟล์เดียว:
 *   แนบค่าตั้งต้นของภาพ (SPS/PPS) ไว้หน้าภาพเต็มทุกภาพ ตัวเล่นจึงสลับตามได้ และเลื่อนไปตรงไหนก็ได้
 *   ค่าของเสียงเปลี่ยน → แปลงเสียงทั้งคลิปให้เป็นแบบเดียว (AacJoin)
 * ขึ้นไฟล์ใหม่เฉพาะเมื่อสัดส่วนภาพเปลี่ยนจริง (ตั้ง ↔ นอน), เปลี่ยนชนิดการเข้ารหัส หรือไฟล์ใหญ่เกิน ~3.5GB
 */
class LiveMux(private val c: Context, private val owner: String?, private val onProgress: (Int) -> Unit = {}) {
    class Out(val uri: Uri, val ms: Long)
    private val done = ArrayList<Out>()

    private var mux: MediaMuxer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var vTrack = -1; private var aTrack = -1
    private var baseUs = -1L; private var lastA = -1L; private var lastV = 0L; private var frames = 0; private var written = 0L

    // สรุปจากการกวาดหัวไฟล์ก่อนรวม
    private var configs: List<VideoConfig> = emptyList()   // ค่าตั้งต้นของภาพทุกแบบที่เจอ
    private var manyAudio = false
    private var join: AacJoin? = null
    private var opened: VideoConfig? = null

    private fun same(a: VideoConfig, b: VideoConfig): Boolean {
        val x = a.width.toDouble() / a.height; val y = b.width.toDouble() / b.height
        return a.hevc == b.hevc && maxOf(x, y) / minOf(x, y) < 1.06      // 320x576 กับ 640x1136 = สัดส่วนเดียวกัน (ปัดตามบล็อก)
    }
    private fun scan(files: List<File>) {
        val v = LinkedHashMap<Int, VideoConfig>(); val a = HashSet<Int>()
        for (f in files) FlvReader.headers(f) { t ->
            if (t.kind == FlvReader.Kind.AUDIO_CONFIG) a.add(t.data.contentHashCode())
            else try { v.getOrPut(t.data.contentHashCode()) { VideoConfig(t.data, t.hevc) } } catch (e: Exception) { }
        }
        configs = v.values.toList(); manyAudio = a.size > 1
    }

    fun run(files: List<File>): List<Out> {
        scan(files)
        val total = files.sumOf { it.length() }.coerceAtLeast(1)
        var before = 0L
        val clock = Clock()
        var vcfg: VideoConfig? = null; var vraw: ByteArray? = null; var araw: ByteArray? = null
        try {
            for (f in files) {
                val audioAhead = firstAudioConfig(f)
                clock.newFile()
                f.inputStream().buffered(1 shl 18).use { inp ->
                    val r = FlvReader(inp)
                    if (!r.start()) return@use
                    var tick = 0
                    while (true) {
                        val t = r.next() ?: break
                        when (t.kind) {
                            FlvReader.Kind.VIDEO_CONFIG -> if (vraw == null || !vraw!!.contentEquals(t.data)) {
                                val v = try { VideoConfig(t.data, t.hevc) } catch (e: Exception) { null }
                                if (v != null) { if (opened?.let { same(it, v) } != true) close(); vraw = t.data; vcfg = v }
                            }
                            FlvReader.Kind.AUDIO_CONFIG -> araw = t.data
                            FlvReader.Kind.VIDEO -> {
                                val v = vcfg ?: continue
                                val ms = clock.at(t.dtsMs)
                                if (mux != null && t.key && written > MAX_BYTES) close()
                                if (mux == null) { if (!t.key) continue; open(v, araw ?: audioAhead) }
                                val us = (ms + t.ctsMs) * 1000
                                if (baseUs < 0) baseUs = us
                                var b = v.annexB(t.data)
                                if (t.key && configs.size > 1 && b.isNotEmpty()) b = v.csd0 + (v.csd1 ?: FlvReader.EMPTY) + b
                                if (b.isNotEmpty()) write(vTrack, b, maxOf(0, us - baseUs), if (t.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                                lastV = maxOf(lastV, us - baseUs); frames++
                            }
                            FlvReader.Kind.AUDIO -> {
                                val ms = clock.at(t.dtsMs)
                                if (mux != null && aTrack >= 0 && baseUs >= 0) {
                                    val us = ms * 1000 - baseUs
                                    if (us < 0) continue
                                    val j = join
                                    if (j != null) araw?.let { j.feed(it, t.data, us) } else sound(t.data, us)
                                }
                            }
                            else -> {}
                        }
                        if (++tick % 500 == 0) onProgress(((before + r.bytes) * 100 / total).toInt())
                    }
                }
                before += f.length()
            }
        } finally { close() }
        return done
    }

    // เสียงอาจมาหลังภาพแรก แต่ MediaMuxer ต้องรู้ทุกแทร็กก่อนเริ่ม → ดูล่วงหน้า
    private fun firstAudioConfig(f: File): ByteArray? = f.inputStream().buffered(1 shl 16).use { i ->
        val r = FlvReader(i)
        if (!r.start()) return null
        repeat(600) { val t = r.next() ?: return null; if (t.kind == FlvReader.Kind.AUDIO_CONFIG) return t.data }
        null
    }

    private val info = MediaCodec.BufferInfo()
    private fun sound(b: ByteArray, at: Long) { val us = if (at <= lastA) lastA + 1 else at; lastA = us; write(aTrack, b, us, MediaCodec.BUFFER_FLAG_KEY_FRAME) }
    private fun write(track: Int, b: ByteArray, us: Long, flags: Int) {
        info.set(0, b.size, us, flags)
        mux!!.writeSampleData(track, ByteBuffer.wrap(b), info)
        written += b.size
    }

    private fun open(v: VideoConfig, asc: ByteArray?) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, FrameStore.galleryName(c, owner, System.currentTimeMillis(), "mp4"))
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FrameGrab")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val u = c.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("สร้างไฟล์ในแกลเลอรีไม่ได้")
        uri = u
        val p = c.contentResolver.openFileDescriptor(u, "rw") ?: throw IllegalStateException("เปิดไฟล์ในแกลเลอรีไม่ได้")
        pfd = p
        val m = MediaMuxer(p.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        // ขนาดของคลิป = แบบที่ชัดสุดในไลฟ์นี้ (ช่วงที่ชัดน้อยกว่าขยายให้เท่ากันตอนเล่น)
        val big = (configs.filter { same(it, v) } + v).maxByOrNull { it.width * it.height }!!
        opened = v
        vTrack = m.addTrack(MediaFormat.createVideoFormat(if (v.hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC, big.width, big.height).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(v.csd0))
            v.csd1?.let { setByteBuffer("csd-1", ByteBuffer.wrap(it)) }
        })
        join = null
        aTrack = if (asc != null && manyAudio) {
            join = AacJoin { b, us -> if (mux != null) sound(b, us) }
            m.addTrack(AacJoin.format())
        } else if (asc != null && asc.size >= 2) {
            val bits = FlvReader.u16(asc, 0)
            val rate = RATES.getOrElse((bits shr 7) and 0xf) { 44100 }; val ch = ((bits shr 3) and 0xf).coerceIn(1, 2)
            m.addTrack(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, ch).apply { setByteBuffer("csd-0", ByteBuffer.wrap(asc)) })
        } else -1
        m.start()
        mux = m; baseUs = -1; lastA = -1; lastV = 0; frames = 0; written = 0
    }

    private fun close() {
        opened = null
        val m = mux ?: run { discard(); return }
        try { join?.finish() } catch (e: Exception) { }
        join = null
        mux = null
        val ok = try { m.stop(); frames > 0 } catch (e: Exception) { false }
        try { m.release() } catch (e: Exception) { }
        try { pfd?.close() } catch (e: Exception) { }
        pfd = null
        val u = uri; uri = null
        if (u == null) return
        if (!ok) { c.contentResolver.delete(u, null, null); return }
        c.contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        done.add(Out(u, lastV / 1000))
    }
    private fun discard() {
        try { pfd?.close() } catch (e: Exception) { }
        pfd = null
        uri?.let { c.contentResolver.delete(it, null, null) }; uri = null
    }

    companion object {
        private const val MAX_BYTES = 3_500_000_000L
        private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    }
}
