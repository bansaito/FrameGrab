package com.v2f.framegrab

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ค่าของเสียงเปลี่ยนกลางไลฟ์ (เช่น โมโน ↔ สเตอริโอ, 44.1 ↔ 48 kHz) → แปลงเป็น AAC-LC 44.1 kHz สเตอริโอแบบเดียวทั้งคลิป
 * ช่องว่างเติมเสียงเงียบ เพื่อให้เสียงตรงกับภาพ
 */
class AacJoin(private val out: (ByteArray, Long) -> Unit) {
    companion object {
        const val RATE = 44100
        fun format(): MediaFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply { setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0x12, 0x10))) }
        private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
        private const val MAX_FILL = 10L * RATE
    }
    private var dec: MediaCodec? = null; private var cfg: ByteArray? = null; private var bad: ByteArray? = null
    private var inRate = RATE; private var inCh = 2
    private val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start()
    }
    private val info = MediaCodec.BufferInfo()
    private var written = -1L          // จำนวนตัวอย่างเสียงที่ส่งเข้าตัวเข้ารหัสแล้ว (นับจาก 0 ของคลิป)

    fun feed(asc: ByteArray, data: ByteArray, us: Long) {
        if (bad?.contentEquals(asc) == true) return
        try {
            if (cfg?.contentEquals(asc) != true) { closeDec(); openDec(asc) }
            val d = dec!!
            var tries = 0
            while (true) {
                val i = d.dequeueInputBuffer(10_000)
                if (i >= 0) { d.getInputBuffer(i)!!.put(data); d.queueInputBuffer(i, 0, data.size, us, 0); break }
                drainDec(0); if (++tries > 300) throw IllegalStateException("audio decoder")
            }
            drainDec(0)
        } catch (e: Exception) { bad = asc; try { dec?.release() } catch (x: Exception) { }; dec = null; cfg = null }   // ช่วงนี้ถอดไม่ได้ = เงียบ ภาพยังครบ
    }

    private fun openDec(asc: ByteArray) {
        val b = FlvReader.u16(asc, 0)
        inRate = RATES.getOrElse((b shr 7) and 0xf) { 44100 }; inCh = ((b shr 3) and 0xf).coerceIn(1, 2)
        dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, inRate, inCh).apply { setByteBuffer("csd-0", ByteBuffer.wrap(asc)) }, null, null, 0); start()
        }
        cfg = asc
    }
    private fun closeDec() {
        val d = dec ?: return
        try {
            val i = d.dequeueInputBuffer(100_000)
            if (i >= 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); drainDec(20_000, true) }
        } catch (e: Exception) { }
        try { d.release() } catch (e: Exception) { }
        dec = null; cfg = null
    }
    private fun drainDec(wait: Long, eos: Boolean = false) {
        val d = dec ?: return
        var idle = 0
        while (true) {
            val o = d.dequeueOutputBuffer(info, wait)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { d.outputFormat.let { inRate = it.getInteger(MediaFormat.KEY_SAMPLE_RATE); inCh = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) }; continue }
            if (o < 0) { if (eos && ++idle < 10) continue; return }
            val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            val s = ShortArray(info.size / 2); val at = info.presentationTimeUs
            if (s.isNotEmpty()) d.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder()).asShortBuffer().get(s)
            d.releaseOutputBuffer(o, false)
            if (s.isNotEmpty()) pcm(s, at)
            if (end) return
        }
    }

    private fun pcm(s: ShortArray, us: Long) {
        val n = s.size / inCh; if (n == 0) return
        val m = maxOf(1, (n.toLong() * RATE / inRate).toInt())
        val o = ShortArray(m * 2)
        for (i in 0 until m) {
            val x = i.toDouble() * inRate / RATE; val k = x.toInt().coerceAtMost(n - 1); val k2 = minOf(k + 1, n - 1); val f = x - k
            for (c in 0..1) { val cc = minOf(c, inCh - 1); o[i * 2 + c] = (s[k * inCh + cc] * (1 - f) + s[k2 * inCh + cc] * f).toInt().toShort() }
        }
        val want = us * RATE / 1_000_000
        if (written < 0) written = want
        val gap = want - written
        if (gap > RATE / 10) { var left = minOf(gap, MAX_FILL); written = want - left; while (left > 0) { val k = minOf(left, 4096L).toInt(); encode(ShortArray(k * 2)); left -= k } }
        else if (gap < -RATE / 5) return            // เสียงล้ำหน้าเกิน 0.2 วิ: ข้ามจนกลับมาตรงกับภาพ
        encode(o)
    }
    private fun encode(s: ShortArray) {
        var o = 0
        while (o < s.size) {
            var i = enc.dequeueInputBuffer(10_000); var tries = 0
            while (i < 0) { drainEnc(false); i = enc.dequeueInputBuffer(10_000); if (++tries > 300) throw IllegalStateException("audio encoder") }
            val b = enc.getInputBuffer(i)!!; b.clear()
            val k = minOf(s.size - o, b.capacity() / 2 / 2 * 2)
            b.order(ByteOrder.nativeOrder()).asShortBuffer().put(s, o, k)
            enc.queueInputBuffer(i, 0, k * 2, written * 1_000_000 / RATE, 0)
            written += k / 2; o += k
            drainEnc(false)
        }
    }
    private fun drainEnc(end: Boolean) {
        var idle = 0
        while (true) {
            val o = enc.dequeueOutputBuffer(info, if (end) 20_000 else 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (o < 0) { if (end && ++idle < 25) continue; return }
            val last = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val b = ByteArray(info.size); enc.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.get(b)
                out(b, maxOf(0, info.presentationTimeUs))
            }
            enc.releaseOutputBuffer(o, false)
            if (last) return
        }
    }
    fun finish() {
        try {
            closeDec()
            val i = enc.dequeueInputBuffer(500_000)
            if (i >= 0) { enc.queueInputBuffer(i, 0, 0, maxOf(0, written) * 1_000_000 / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM); drainEnc(true) }
        } finally { try { enc.release() } catch (e: Exception) { } }
    }
}
