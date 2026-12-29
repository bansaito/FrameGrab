package com.v2f.framegrab

import org.json.JSONObject
import java.io.InputStream
import java.net.CookieHandler
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URL

/** หาลิงก์สตรีมของไลฟ์ TikTok สาธารณะจากลิงก์ที่แชร์มา (ไม่ใช้บัญชี ไม่ข้ามการจำกัดใด ๆ)
 * ไลฟ์ที่ต้องล็อกอิน: ผู้ใช้เปิดดูในเบราว์เซอร์ด้วยบัญชีตัวเอง แล้วส่งลิงก์สตรีมที่กำลังดูอยู่มาให้ (PACK) */
object TikTokLive {
    class Stream(val tier: Int, val url: String)
    /** ความคมที่ไลฟ์นี้มีจริง */
    class Live(val user: String?, val streams: List<Stream>) {
        private val tiers = streams.map { it.tier }.distinct().sorted()
        /** 0 คมสุด · 1 กลาง · 2 ประหยัด — เฉพาะที่มีให้เลือกจริง */
        val levels: List<Int> = when (tiers.size) { 0, 1 -> listOf(0); 2 -> listOf(0, 2); else -> listOf(0, 1, 2) }
        /** ลำดับลิงก์ที่จะลอง: ความคมที่เลือกก่อน แล้วไล่ลง แล้วค่อยไล่ขึ้น */
        fun urls(level: Int): List<String> {
            val want = when { level <= 0 || tiers.size < 2 -> tiers.first(); level == 2 -> tiers.last(); tiers.size == 2 -> tiers.first()
                HD in tiers.drop(1).dropLast(1) -> HD; else -> tiers[tiers.size / 2] }
            return (streams.filter { it.tier >= want }.sortedBy { it.tier } + streams.filter { it.tier < want }.sortedByDescending { it.tier }).map { it.url }.distinct()
        }
    }
    class Fail(msg: String, val ended: Boolean = false, val retry: Boolean = false, val openWeb: String? = null) : Exception(msg)

    class Res(val code: Int, val location: String?, val body: InputStream, private val close: () -> Unit) { fun close() = close.invoke() }
    /** เปลี่ยนได้ตอนทดสอบ */
    @Volatile var open: (String) -> Res = ::http

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    private const val HD = 2
    private val QUALITY = listOf("origin" to 0, "uhd_60" to 1, "uhd" to 1, "hd_60" to HD, "hd" to HD, "sd" to 3, "ld" to 4)
    private val LEGACY = listOf("FULL_HD1" to 1, "HD1" to HD, "SD2" to 3, "SD1" to 4)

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

    // ---------- ลิงก์สตรีมที่เบราว์เซอร์ส่งมา: PACK + {"user":"..","s":[{"t":0,"u":"https://..flv"}]} ----------
    const val PACK = "fglive:"
    /** รับเฉพาะเซิร์ฟเวอร์วิดีโอของ TikTok (หน้าเว็บอื่นสั่งให้โหลดอย่างอื่นไม่ได้) */
    private val CDN = Regex("""(?:^|\.)(?:tiktokcdn[\w\-]*|tiktokv[\w\-]*|tiktok|byteoversea|bytefcdn[\w\-]*|ibytedtos)\.(?:com|us|eu)$""")
    private fun cdn(u: String) = try { val x = URL(u); x.protocol in listOf("http", "https") && x.userInfo == null && CDN.containsMatchIn(x.host.lowercase()) } catch (e: Exception) { false }
    fun isPack(s: String?) = s?.startsWith(PACK) == true
    private fun unpack(s: String): Live {
        val o = try { JSONObject(s.removePrefix(PACK)) } catch (e: org.json.JSONException) { throw Fail("ข้อมูลไลฟ์ที่ส่งมาไม่ครบ ลองกดส่งใหม่") }
        val a = o.optJSONArray("s")
        val l = (0 until minOf(a?.length() ?: 0, 20)).mapNotNull { i -> a!!.optJSONObject(i)?.let { Stream(it.optInt("t").coerceIn(0, 4), it.optString("u")) } }
        val ok = l.filter { cdn(it.url) }
        if (ok.isEmpty()) throw Fail(if (l.isEmpty()) "ไม่มีลิงก์ไลฟ์ที่ส่งมา ลองกดส่งใหม่" else "ไม่รู้จักเซิร์ฟเวอร์ของไลฟ์นี้ (${try { URL(l[0].url).host } catch (e: Exception) { "?" }})")
        return Live(o.optString("user").takeIf { Regex("""[\w.\-]{1,40}""").matches(it) }, ok)
    }

    /** again = ต่อใหม่ระหว่างอัด */
    fun resolve(shared: String, again: Boolean = false): Live {
        if (isPack(shared)) {
            val p = unpack(shared)
            // ต่อใหม่: ถามแค่ว่าไลฟ์จบหรือยัง ถ้าถามไม่ได้ (จำกัดอายุ) ใช้ลิงก์เดิมต่อ
            if (again && p.user != null) try { return find("https://www.tiktok.com/@${p.user}/live") } catch (e: Fail) { if (e.ended) throw e }
            return p
        }
        return find(shared)
    }

    private fun find(shared: String): Live {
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
                if (urls.isNotEmpty()) return Live(user, urls)
            }
        }
        if (room != null) {
            val o = try { JSONObject(text("https://webcast.tiktok.com/webcast/room/info/?aid=1988&room_id=$room")) } catch (e: org.json.JSONException) { null }
            val d = o?.optJSONObject("data")
            if (o == null) blocked = true
            if (o?.optInt("status_code") == 4003110) throw Fail("ไลฟ์นี้จำกัดอายุ ต้องเปิดใน Kiwi ที่ล็อกอิน TikTok ไว้ แล้วกดปุ่ม \"อัดด้วย FrameGrab\"", openWeb = user?.let { "https://www.tiktok.com/@$it/live" })
            if (d != null && d.optInt("status") == 4) throw Fail("ไลฟ์จบแล้ว", ended = true)
            val su = d?.optJSONObject("stream_url")
            if (su != null) {
                val urls = streams(su.optJSONObject("live_core_sdk_data")) + (su.optJSONObject("flv_pull_url")?.let { f -> LEGACY.mapNotNull { (k, t) -> f.optString(k).takeIf { it.startsWith("http") }?.let { Stream(t, it) } } } ?: emptyList())
                if (urls.isNotEmpty()) return Live(user ?: d.optJSONObject("owner")?.optString("display_id")?.takeIf { it.isNotEmpty() }, urls)
            }
        }
        if (blocked) throw Fail("TikTok ไม่ยอมให้ข้อมูลไลฟ์นี้", retry = true)
        throw Fail("ไลฟ์นี้ไม่เปิดให้ดูแบบไม่ล็อกอิน หรือไม่ได้ไลฟ์อยู่", retry = true)
    }

    /** ใช้เฝ้าคนโปรด: true = ไลฟ์อยู่, false = ไม่ได้ไลฟ์, null = ไม่รู้ (ถามไม่ได้) */
    fun isLive(user: String): Boolean? = try {
        JSONObject(text("https://www.tiktok.com/api-live/user/room/?aid=1988&sourceType=54&staleTime=600000&uniqueId=${user.lowercase()}")).optJSONObject("data")?.optJSONObject("liveRoom")
            ?.let { when (it.optInt("status")) { 2 -> true; 4 -> false; else -> null } }
    } catch (e: Exception) { null }

    /** ชื่อบัญชีจากที่ผู้ใช้พิมพ์/วาง: ชื่อ, @ชื่อ หรือลิงก์ (เรียกนอกเธรดหลัก) */
    fun userIn(s: String): String? {
        val t = s.trim()
        Regex("""^@?([\w.\-]{2,30})$""").find(t)?.let { return it.groupValues[1] }
        return linkIn(t)?.let { try { target(it).first } catch (e: Exception) { null } }
    }

    private fun sigi(html: String): JSONObject? {
        val m = Regex("""<script[^>]*id="SIGI_STATE"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        return JSONObject(m.groupValues[1]).optJSONObject("LiveRoom")?.optJSONObject("liveRoomUserInfo")
    }

    /** { pull_data: { stream_data: "json" } } → ลิงก์ FLV คมสุดก่อน */
    private fun streams(o: JSONObject?): List<Stream> {
        val s = o?.optJSONObject("pull_data")?.optString("stream_data").orEmpty()
        if (s.isEmpty()) return emptyList()
        val d = try { JSONObject(s).optJSONObject("data") } catch (e: Exception) { null } ?: return emptyList()
        return QUALITY.mapNotNull { (q, t) -> d.optJSONObject(q)?.optJSONObject("main")?.optString("flv")?.takeIf { it.startsWith("http") }?.let { Stream(t, it) } }
    }
}
