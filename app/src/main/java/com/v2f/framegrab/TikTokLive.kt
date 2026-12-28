package com.v2f.framegrab

import org.json.JSONObject
import java.io.InputStream
import java.net.CookieHandler
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URL

/** หาลิงก์สตรีมของไลฟ์ TikTok สาธารณะจากลิงก์ที่แชร์มา (ไม่ใช้บัญชี ไม่ข้ามการจำกัดใด ๆ) */
object TikTokLive {
    class Live(val user: String?, val urls: List<String>)
    class Fail(msg: String, val ended: Boolean = false, val retry: Boolean = false) : Exception(msg)

    class Res(val code: Int, val location: String?, val body: InputStream, private val close: () -> Unit) { fun close() = close.invoke() }
    /** เปลี่ยนได้ตอนทดสอบ */
    @Volatile var open: (String) -> Res = ::http

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    private val QUALITY = listOf("origin", "uhd_60", "uhd", "hd_60", "hd", "sd", "ld")
    private val LEGACY = listOf("FULL_HD1", "HD1", "SD2", "SD1")

    private fun http(u: String): Res {
        if (CookieHandler.getDefault() == null) CookieHandler.setDefault(CookieManager())
        val c = URL(u.replaceFirst(Regex("^http://"), "https://")).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Referer", "https://www.tiktok.com/")
        c.setRequestProperty("Accept-Language", "th,en;q=0.8")
        val code = c.responseCode
        return Res(code, c.getHeaderField("Location"), (if (code >= 400) c.errorStream else c.inputStream) ?: "".byteInputStream()) { c.disconnect() }
    }

    private fun text(u: String): String {
        var url = u
        repeat(5) {
            val r = open(url)
            try {
                val loc = r.location
                if (r.code in 300..399 && loc != null) { url = URL(URL(url), loc).toString(); return@repeat }
                return r.body.readBytes().toString(Charsets.UTF_8)
            } finally { r.close() }
        }
        return ""
    }

    private val USER_LIVE = Regex("""tiktok\.com/@([\w.\-]+)/live""")
    private val USER = Regex("""tiktok\.com/@([\w.\-]+)/?(?:[?#]|$)""")
    private val ROOM = Regex("""(?:/share/live/|room_id=|/live/)(\d{8,})""")
    private val CLIP = Regex("""tiktok\.com/@[\w.\-]+/(?:video|photo)/\d+""")

    fun linkIn(s: String?): String? = Regex("""https?://[^\s"'<>]+""").findAll(s ?: "").map { it.value }.firstOrNull { "tiktok.com" in it }

    /** คืน (ชื่อบัญชี, รหัสห้อง) */
    private fun target(link: String): Pair<String?, String?> {
        var url = link
        for (i in 0..6) {
            val dec = try { java.net.URLDecoder.decode(url, "UTF-8") } catch (e: Exception) { url }
            val room = ROOM.find(dec)?.groupValues?.get(1)
            USER_LIVE.find(dec)?.let { return it.groupValues[1] to room }
            if (room != null) return null to room
            if (CLIP.containsMatchIn(dec)) throw Fail("ลิงก์นี้เป็นคลิป ไม่ใช่ไลฟ์")
            USER.find(dec)?.let { return it.groupValues[1] to null }
            val r = open(url)
            val loc = r.location; r.close()
            if (r.code !in 300..399 || loc == null) break
            url = URL(URL(url), loc).toString()
        }
        throw Fail("ไม่พบไลฟ์ในลิงก์นี้")
    }

    fun resolve(shared: String): Live {
        val link = linkIn(shared) ?: throw Fail("ตอนนี้อัดได้เฉพาะไลฟ์ TikTok")
        val (user, room0) = target(link)
        var room = room0
        var blocked = false
        if (user != null) {
            for (step in 0..1) {
                val j = try {
                    if (step == 0) JSONObject(text("https://www.tiktok.com/api-live/user/room/?aid=1988&sourceType=54&staleTime=600000&uniqueId=${user.lowercase()}")).optJSONObject("data")
                    else sigi(text("https://www.tiktok.com/@$user/live"))
                } catch (e: org.json.JSONException) { blocked = true; null } ?: continue
                room = j.optJSONObject("user")?.optString("roomId")?.takeIf { it.length > 5 } ?: room
                val lr = j.optJSONObject("liveRoom") ?: continue
                if (lr.optInt("status") == 4) throw Fail("@$user ไม่ได้ไลฟ์อยู่", ended = true)
                val urls = streams(lr.optJSONObject("streamData")) + streams(lr.optJSONObject("hevcStreamData"))
                if (urls.isNotEmpty()) return Live(user, urls.distinct())
            }
        }
        if (room != null) {
            val o = try { JSONObject(text("https://webcast.tiktok.com/webcast/room/info/?aid=1988&room_id=$room")) } catch (e: org.json.JSONException) { null }
            val d = o?.optJSONObject("data")
            if (o == null) blocked = true
            if (o?.optInt("status_code") == 4003110) throw Fail("ไลฟ์นี้จำกัดอายุ ต้องล็อกอิน อัดไม่ได้")
            if (d != null && d.optInt("status") == 4) throw Fail("ไลฟ์จบแล้ว", ended = true)
            val su = d?.optJSONObject("stream_url")
            if (su != null) {
                val urls = streams(su.optJSONObject("live_core_sdk_data")) + (su.optJSONObject("flv_pull_url")?.let { f -> LEGACY.mapNotNull { k -> f.optString(k).takeIf { it.startsWith("http") } } } ?: emptyList())
                if (urls.isNotEmpty()) return Live(user ?: d.optJSONObject("owner")?.optString("display_id")?.takeIf { it.isNotEmpty() }, urls.distinct())
            }
        }
        if (blocked) throw Fail("TikTok ไม่ยอมให้ข้อมูลไลฟ์นี้", retry = true)
        throw Fail("ไลฟ์นี้ไม่เปิดให้ดูแบบไม่ล็อกอิน หรือไม่ได้ไลฟ์อยู่", retry = true)
    }

    private fun sigi(html: String): JSONObject? {
        val m = Regex("""<script[^>]*id="SIGI_STATE"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        return JSONObject(m.groupValues[1]).optJSONObject("LiveRoom")?.optJSONObject("liveRoomUserInfo")
    }

    /** { pull_data: { stream_data: "json" } } → ลิงก์ FLV คมสุดก่อน */
    private fun streams(o: JSONObject?): List<String> {
        val s = o?.optJSONObject("pull_data")?.optString("stream_data").orEmpty()
        if (s.isEmpty()) return emptyList()
        val d = try { JSONObject(s).optJSONObject("data") } catch (e: Exception) { null } ?: return emptyList()
        return QUALITY.mapNotNull { q -> d.optJSONObject(q)?.optJSONObject("main")?.optString("flv")?.takeIf { it.startsWith("http") } }
    }
}
