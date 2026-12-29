package com.v2f.framegrab

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest

/**
 * ไลฟ์จำกัดอายุ: เปิดหน้าไลฟ์ใน Kiwi (ที่ผู้ใช้ล็อกอินไว้เอง) แล้วรอส่วนเสริม Saver ส่งลิงก์สตรีมกลับมา
 * รับทาง 127.0.0.1 ในเครื่องเท่านั้น ใช้ครั้งเดียว ต้องมีรหัสสุ่มที่แนบไปกับลิงก์ที่เราเปิดเอง
 */
object KiwiBridge {
    const val PKG = "com.kiwibrowser.browser"
    private const val WAIT_MS = 45_000L
    /** ลิงก์ที่รอหน้าจอแชร์เปิดให้ (หน้าจอที่ผู้ใช้เห็นอยู่เปิดแอปอื่นได้แน่นอนกว่าบริการเบื้องหลัง) */
    @Volatile var want: String? = null
    /** เปลี่ยนได้ตอนทดสอบ */
    @Volatile var opener: ((String) -> Unit)? = null

    fun installed(c: Context) = opener != null || try { c.packageManager.getPackageInfo(PKG, 0); true } catch (e: Exception) { false }
    fun intent(url: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun open(c: Context, url: String) {
        opener?.let { it(url); return }
        if (LiveShareActivity.waiting) { want = url; return }
        try { (HoldService.instance ?: c).startActivity(intent(url)) } catch (e: Exception) { }
    }

    /** คืนข้อมูลไลฟ์ (PACK...) หรือ null ถ้ารอไม่ไหว/ถูกสั่งหยุด */
    fun fetch(c: Context, page: String, stopped: () -> Boolean): String? {
        val key = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { srv ->
            srv.soTimeout = 500
            open(c, "$page?fgrab=${srv.localPort}.$key")
            val end = System.currentTimeMillis() + WAIT_MS
            try {
                while (!stopped() && System.currentTimeMillis() < end) {
                    val s = try { srv.accept() } catch (e: SocketTimeoutException) { continue }
                    try {
                        s.use {
                            it.soTimeout = 3000
                            val body = post(it.getInputStream())
                            val ok = body != null && MessageDigest.isEqual(body.substringBefore('\n').toByteArray(), key.toByteArray())
                            it.getOutputStream().apply { write("HTTP/1.1 ${if (ok) "200 OK" else "403 Forbidden"}\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\n${if (ok) "ok" else "no"}".toByteArray()); flush() }
                            if (ok) return TikTokLive.PACK + body!!.substringAfter('\n')
                        }
                    } catch (e: java.io.IOException) { }
                }
            } finally { want = null }
        }
        return null
    }

    private fun post(i: InputStream): String? {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val b = i.read(); if (b < 0 || head.length > 8000) return null; head.append(b.toChar()) }
        if (!head.startsWith("POST /live ")) return null
        val n = Regex("""(?i)\r\ncontent-length: *(\d{1,6})\r""").find(head)?.groupValues?.get(1)?.toInt() ?: return null
        if (n > 60_000) return null
        val b = ByteArray(n); var o = 0
        while (o < n) { val k = i.read(b, o, n - o); if (k <= 0) return null; o += k }
        return b.toString(Charsets.UTF_8)
    }
}
