package com.v2f.framegrab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** ตามอ่านไฟล์ดิบที่กำลังเขียนอยู่ (อ่านแค่หัวของแต่ละชิ้น) → รู้ความชัดจริงและตำแหน่งภาพเต็มล่าสุด */
class FlvTail(private val f: File) {
    private var pos = -1L
    private var keyAt = -1L; private var keyLen = 0
    var config: VideoConfig? = null; private set

    fun scan() {
        if (!f.isFile) return
        RandomAccessFile(f, "r").use { r ->
            val len = r.length()
            if (pos < 0) {
                if (len < 13) return
                val h = ByteArray(9); r.readFully(h)
                if (h[0] != 'F'.code.toByte() || h[1] != 'L'.code.toByte() || h[2] != 'V'.code.toByte()) return
                pos = FlvReader.u32(h, 5) + 4
            }
            val h = ByteArray(16)
            while (pos + 16 <= len) {
                r.seek(pos); r.readFully(h)
                val size = FlvReader.u24(h, 1); val all = 11 + size + 4
                if (pos + all > len) return
                if (h[0].toInt() and 0x1f == 9 && size >= 5) {
                    val b0 = h[11].toInt() and 0xff
                    val ext = b0 and 0x80 != 0
                    val type = if (ext) b0 and 0x0f else h[12].toInt()
                    if (type == 0) tag(r, pos, all)?.takeIf { it.kind == FlvReader.Kind.VIDEO_CONFIG }?.let { t ->
                        config = try { VideoConfig(t.data, t.hevc) } catch (e: Exception) { config }; keyAt = -1
                    }
                    else if ((if (ext) (b0 shr 4) and 7 else b0 shr 4) == 1 && (type == 1 || ext && type == 3)) { keyAt = pos; keyLen = all }
                }
                pos += all
            }
        }
    }
    private fun tag(r: RandomAccessFile, at: Long, n: Int): FlvReader.Tag? { val b = ByteArray(n); r.seek(at); r.readFully(b); return FlvReader(b.inputStream()).next() }

    /** ภาพเต็มล่าสุด → รูปย่อมุมมน (ให้ระบบถอดผ่าน MP4 ภาพเดียว ไม่ต้องยุ่งกับรูปแบบสีของแต่ละเครื่อง) */
    fun thumb(c: Context, w: Int, h: Int, radius: Float): Bitmap? {
        val v = config ?: return null
        if (keyAt < 0) return null
        val t = RandomAccessFile(f, "r").use { tag(it, keyAt, keyLen) } ?: return null
        val b = v.annexB(t.data)
        if (b.isEmpty()) return null
        val tmp = File.createTempFile("live", ".mp4", c.cacheDir)
        try {
            val m = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val k = m.addTrack(MediaFormat.createVideoFormat(if (v.hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC, v.width, v.height).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(v.csd0)); v.csd1?.let { setByteBuffer("csd-1", ByteBuffer.wrap(it)) }
                })
                m.start()
                for (i in 0..1) m.writeSampleData(k, ByteBuffer.wrap(b), MediaCodec.BufferInfo().apply { set(0, b.size, i * 100_000L, MediaCodec.BUFFER_FLAG_KEY_FRAME) })
                m.stop()
            } finally { m.release() }
            val r = MediaMetadataRetriever()
            val src = try { r.setDataSource(tmp.path); r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w * 3, h * 3) } finally { r.release() } ?: return null
            return round(src, w, h, radius)
        } finally { tmp.delete() }
    }

    private fun round(s: Bitmap, w: Int, h: Int, radius: Float): Bitmap {
        val k = maxOf(w.toFloat() / s.width, h.toFloat() / s.height)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(s, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((w - s.width * k) / 2, (h - s.height * k) / 2) })
        }
        Canvas(out).drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, p)
        return out
    }
}
