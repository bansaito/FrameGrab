package com.v2f.framegrab

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** ดูภาพแบบสตอรี่: แถบความคืบหน้าด้านบน, ภาพเต็มจอ ซูมด้วยนิ้วได้, แถบภาพย่อด้านล่าง */
class ViewerActivity : Activity() {

    private lateinit var image: ZoomImageView
    private lateinit var bars: SegmentBar
    private lateinit var count: TextView
    private lateinit var time: TextView
    private lateinit var playBtn: TextView
    private lateinit var top: LinearLayout
    private lateinit var bottom: HorizontalScrollView
    private lateinit var strip: LinearLayout
    private lateinit var empty: TextView
    private lateinit var prevBtn: TextView
    private lateinit var nextBtn: TextView

    private var frames: List<FrameStore.Frame> = emptyList()
    private val video by lazy { intent.getBooleanExtra(EXTRA_VIDEO, false) }
    private var idx = 0
    private var uiVisible = true
    private var playing = false
    private var loadToken = 0

    private val exec = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { // ขนาดเป็นไบต์
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val slide = object : Runnable {
        override fun run() {
            if (!playing) return
            if (idx < frames.size - 1) { show(idx + 1); main.postDelayed(this, 1200) } else setPlaying(false)
        }
    }

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).roundToInt()

    private fun iconBtn(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OwnActivities.add(this)
        Crash.install(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this).apply { setBackgroundColor(0xFF121212.toInt()) }

        image = ZoomImageView(this).apply {
            onSwipe = { d -> setPlaying(false); show(idx + d) }
            onTap = { _ -> if (wokeByTouch) setUiVisible(true) else setUiVisible(!uiVisible) }   // แตะตรงไหนก็ได้ = ซ่อน/แสดงปุ่ม (แถบจางอยู่ = แสดงก่อน)
            onLongPress = null // กดค้าง = บันทึก จัดการที่ dispatchTouchEvent (ได้ทั้งจอ)
            onZoomChanged = { z -> setUiVisible(!z); if (z) setPlaying(false) }
        }
        root.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // แสงวาบตอนบันทึก (แอนิเมชัน เปิดได้ในตั้งค่า)
        flash = View(this).apply { setBackgroundColor(Color.WHITE); alpha = 0f; isClickable = false }
        root.addView(flash, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // ป้าย ✓ ภาพนี้บันทึกแล้ว (มุมขวาบน ใต้แถบปุ่ม)
        // วงกลมเล็ก: เขียวมีเครื่องหมายถูก = บันทึกแล้ว, ฟ้า = กำลังบันทึก
        badge = CheckBadge(this).apply { elevation = dp(4f).toFloat(); visibility = View.GONE }
        root.addView(badge, FrameLayout.LayoutParams(dp(48f), dp(48f),
            Gravity.TOP or Gravity.END).apply { topMargin = dp(100f); marginEnd = dp(2f) })

        // ---------- ปุ่มซ้าย/ขวา (แบบในส่วนเสริม) ----------
        fun arrow(t: String, onClick: () -> Unit) = TextView(this).apply {
            text = t
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, dp(4f))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE63C4043.toInt()) }   // เทาทึบแบบส่วนเสริม
            setOnClickListener { onClick() }
        }
        prevBtn = arrow("‹") { setPlaying(false); show(idx - 1) }
        nextBtn = arrow("›") { setPlaying(false); show(idx + 1) }
        holdable(prevBtn, -1); holdable(nextBtn, 1)
        spd = TextView(this).apply {
            setTextColor(0xFF111111.toInt()); textSize = 14f; paint.isFakeBoldText = true; setPadding(dp(12f), dp(7f), dp(12f), dp(7f)); visibility = View.GONE
            background = GradientDrawable().apply { setColor(0xFFFBBF24.toInt()); cornerRadius = dp(15f).toFloat() }
        }
        val asz = dp(48f)
        root.addView(prevBtn, FrameLayout.LayoutParams(asz, asz, Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(10f) })
        root.addView(nextBtn, FrameLayout.LayoutParams(asz, asz, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(10f) })
        root.addView(spd, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END))

        // ---------- แถบบน ----------
        top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(28f), dp(8f), dp(18f))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB3000000.toInt(), 0x00000000)
            )
        }
        bars = SegmentBar(this)
        top.addView(bars, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3f)).apply { bottomMargin = dp(10f) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        count = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; paint.isFakeBoldText = true }
        time = TextView(this).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 12f; typeface = android.graphics.Typeface.MONOSPACE }
        titles.addView(count); titles.addView(time)
        row.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        playBtn = iconBtn("▶") { setPlaying(!playing) }
        // ภาพที่แตกจากวิดีโอ: แถบบนเหลือ ⋮ กับ ✕ (ปุ่มอื่นอยู่ในเมนู) แบบเดียวกับส่วนเสริม
        if (!video) {
            row.addView(playBtn)
            row.addView(iconBtn("📤") { shareAll() })
            row.addView(iconBtn("↗") { openWith() })
        }
        // แตะ = บันทึกภาพนี้, กดค้าง = บันทึกทั้งหมด
        // ตัวเลขบนปุ่ม = จำนวนภาพที่ยังบันทึกไม่เสร็จ
        val saveBtn = iconBtn("💾") { saveCurrent() }.apply {
            setOnLongClickListener { saveAll(); true }
        }
        saveCount = TextView(this).apply {
            textSize = 10f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; paint.isFakeBoldText = true
            minWidth = dp(16f); setPadding(dp(4f), 0, dp(4f), 0); includeFontPadding = false
            background = GradientDrawable().apply { setColor(0xFF4285F4.toInt()); cornerRadius = dp(8f).toFloat() }
            visibility = View.GONE
        }
        saveIcon = saveBtn
        // สถานะบนปุ่ม: หมุนฟ้า = กำลังบันทึก, วงกลมเขียว ✓ = เสร็จ (1 วิ), แดง ! = ไม่ผ่าน
        saveSpin = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate = true; visibility = View.GONE
            indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFF4285F4.toInt())
        }
        saveDone = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; paint.isFakeBoldText = true; gravity = Gravity.CENTER; includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF34A853.toInt()) }
            visibility = View.GONE
        }
        val saveWrap = FrameLayout(this)
        saveWrap.addView(saveBtn)
        saveWrap.addView(saveSpin, FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER))
        saveWrap.addView(saveDone, FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER))
        saveWrap.addView(saveCount, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(16f), Gravity.TOP or Gravity.END))
        if (!video) row.addView(saveWrap)
        // แตะ = ลบภาพนี้, กดค้าง = ล้างทั้งหมด
        if (video) row.addView(iconBtn("⋮") { openMenu() }.apply { textSize = 24f; contentDescription = "เมนู"; minWidth = dp(48f) })
        else row.addView(iconBtn("🗑") { deleteCurrent() }.apply {
            setOnLongClickListener {
                setPlaying(false)
                clearAll()
                true
            }
        })
        row.addView(iconBtn("✕") { finish() })
        top.addView(row)
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // ---------- แถบภาพย่อด้านล่าง (เห็นภาพถัดไป) ----------
        bottom = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(8f), dp(10f), dp(8f), dp(20f))
            clipToPadding = false
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xB3000000.toInt(), 0x00000000)
            )
        }
        strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(strip)
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        // ---------- แถบเลื่อน (แทนภาพย่อ): ลากไปภาพไหนก็ได้เร็ว ๆ ----------
        scrubNum = TextView(this).apply { setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.END; fontFeatureSettings = "tnum"; minWidth = dp(70f) }
        scrubBar = ScrubBar(this).apply {
            contentDescription = "เลื่อนดูภาพ"
            still = { Prefs.vScrubStill(this@ViewerActivity) }
            onGrab = { on -> grab = on; if (on) setPlaying(false) else { syncScrub(); show(idx); wake() } }
            onPick = { p -> val k = p.coerceIn(0, maxOf(0, frames.size - 1)); if (k != idx) show(k, fast = true); scrubNum.text = "${k + 1} / ${frames.size}" }
        }
        scrub = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setOnClickListener { }
            background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply { setColor(0x99000000.toInt()); cornerRadius = dp(16f).toFloat() }, 0, dp(13f), 0, dp(13f))   // เห็นบาง 32dp แต่แตะได้สูง 58dp
            setPadding(dp(14f), dp(4f), dp(14f), dp(4f))   // หลังตั้งพื้นหลัง (InsetDrawable เขียนทับระยะขอบ)
            addView(scrubBar, LinearLayout.LayoutParams(0, dp(50f), 1f)); addView(scrubNum)
            visibility = View.GONE
        }
        root.addView(scrub, FrameLayout.LayoutParams(minOf(dp(640f), resources.displayMetrics.widthPixels * 8 / 10), -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(34f) })
        // ไม่ให้แถบปุ่มระบบ (■ ● ◀) บังแถบเลื่อน/ภาพย่อ
        root.setOnApplyWindowInsetsListener { _, w ->
            val nav = if (Build.VERSION.SDK_INT >= 30) maxOf(w.getInsets(WindowInsets.Type.navigationBars()).bottom, w.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom) else   // โซนปัดของระบบ = ลากบาร์แล้วหลุด
                @Suppress("DEPRECATION") w.systemWindowInsetBottom
            // บางเครื่องแจ้ง 0 ทั้งที่ยังปัดขอบล่างได้ (ซ่อนขีดบอกท่าทาง) → เว้นอย่างน้อย 32dp ไม่ให้ลากบาร์แล้วหลุด
            val m = maxOf(nav, dp(32f)) + dp(2f)
            (scrub.layoutParams as FrameLayout.LayoutParams).let { if (it.bottomMargin != m) { it.bottomMargin = m; scrub.layoutParams = it } }
            bottom.setPadding(dp(8f), dp(10f), dp(8f), nav + dp(14f))
            w
        }

        empty = TextView(this).apply {
            text = "ยังไม่มีภาพ\nเปิดปุ่มลอยแล้วแตะ 📸 หรือ ⏺ เพื่อจับภาพ"
            setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        setContentView(root)
        // ต้องเรียกหลัง setContentView ไม่งั้น Android 11 บางเครื่องแอปเด้ง
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.hide(WindowInsets.Type.statusBars())
            } else {
                @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
        } catch (e: Exception) { }
    }

    companion object {
        /** เปิดหลังอัดเสร็จ: เริ่มที่ภาพแรก */
        const val EXTRA_FROM_START = "fromStart"
        /** เปิดชุดภาพที่แตกจากวิดีโอ (เก็บแยกจากภาพที่จับจากจอ) */
        const val EXTRA_VIDEO = "videoSet"
    }

    override fun onResume() {
        super.onResume()
        CaptureService.setOwnUiHidden(this, true) // ไม่ให้ปุ่มลอย/กรอบทับหน้านี้
        frames = FrameStore.list(this, video)
        // กลับมาที่ภาพที่ดูค้างไว้ (ยกเว้นเพิ่งอัดเสร็จ)
        val fromStart = intent.getBooleanExtra(EXTRA_FROM_START, false)
        intent.removeExtra(EXTRA_FROM_START)
        val last = if (fromStart) null else Prefs.viewerLast(this, video)
        idx = frames.indexOfFirst { it.file.name == last }.coerceAtLeast(0)
        reload(keepIndex = true)
        if (video) VideoRun.onChange = { refreshLive() }
        wake()
    }

    override fun onPause() {
        holdStop()
        if (video) VideoRun.onChange = null
        CaptureService.setOwnUiHidden(this, false)
        setPlaying(false)
        super.onPause()
    }

    override fun onDestroy() {
        OwnActivities.remove(this)
        exec.shutdownNow()
        super.onDestroy()
    }

    private fun reload(keepIndex: Boolean) {
        frames = FrameStore.list(this, video)
        savedSet = FrameStore.savedNames(this, video)
        if (!keepIndex) idx = 0
        empty.visibility = if (frames.isEmpty()) View.VISIBLE else View.GONE
        top.visibility = if (frames.isEmpty()) View.GONE else View.VISIBLE
        prevBtn.visibility = if (frames.isEmpty() || !uiVisible) View.INVISIBLE else View.VISIBLE
        nextBtn.visibility = prevBtn.visibility
        layoutBars()
        if (!scrubOn) buildStrip()
        if (frames.isNotEmpty()) show(idx.coerceIn(0, frames.size - 1)) else image.setImageBitmap(null)
    }

    private fun buildStrip() {
        strip.removeAllViews()
        for ((i, f) in frames.withIndex()) addThumb(i, f)
    }
    private fun addThumb(i: Int, f: FrameStore.Frame) {
        val w = dp(48f); val h = dp(85f)
        run {
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { setColor(0xFF222222.toInt()); cornerRadius = dp(6f).toFloat() }
                clipToOutline = true
                setOnClickListener { setPlaying(false); show(i) }
            }
            strip.addView(iv, LinearLayout.LayoutParams(w, h).apply { marginEnd = dp(6f) })
            val key = f.file.name
            val cached = thumbs.get(key)
            if (cached != null) iv.setImageBitmap(cached)
            else exec.execute {
                val b = BitmapFactory.decodeFile(f.file.path, BitmapFactory.Options().apply { inSampleSize = 8 })
                if (b != null) {
                    thumbs.put(key, b)
                    main.post { iv.setImageBitmap(b) }
                }
            }
        }
    }

    // ---------- ภาพเพิ่มเข้ามาระหว่างแตก / สัดส่วนเปลี่ยน ----------
    private fun refreshLive() {
        if (isDestroyed || exec.isShutdown) return
        exec.execute {
            val l = FrameStore.list(this, video)
            main.post {
                if (isDestroyed) return@post
                val was = frames; val cur = was.getOrNull(idx)?.file?.name
                frames = l
                syncMenu()
                if (l.isEmpty() || was.isEmpty()) { reload(keepIndex = true); return@post }
                val at = l.indexOfFirst { it.file.name == cur }
                val grew = l.size >= was.size && l[was.size - 1].file.name == was.last().file.name
                if (!scrubOn) { if (grew) for (k in was.size until l.size) addThumb(k, l[k]) else buildStrip() }
                if (at < 0) show(idx.coerceIn(0, l.size - 1))                       // ภาพที่ดูอยู่ถูกตัดออก
                else { idx = at; updateSavedUi(); bars.set(l.size, idx); syncArrows() }
                layoutBars()   // เปิดมาตอนมีภาพเดียว แล้วภาพเพิ่ม = แถบเลื่อนต้องโผล่
            }
        }
    }
    private fun syncArrows() {
        val hot = holdBtn != null
        if (Prefs.vArrowTouch(this)) {
            // โผล่เฉพาะฝั่งที่แตะ (0.01 = มองไม่เห็นแต่ยังแตะได้ และ TalkBack ยังเจอ)
            prevBtn.alpha = if (side == -1 && idx > 0) 1f else 0.01f
            nextBtn.alpha = if (side == 1 && idx < frames.size - 1) 1f else 0.01f
        } else {
            prevBtn.alpha = if (idx > 0) arrowA else if (hot) 1f else 0.3f * arrowA
            nextBtn.alpha = if (idx < frames.size - 1) arrowA else if (hot) 1f else 0.3f * arrowA
        }
        holdBtn?.alpha = 1f
    }

    // ---------- แถบเลื่อน ----------
    private lateinit var scrub: LinearLayout
    private lateinit var scrubBar: ScrubBar
    private lateinit var scrubNum: TextView
    private var grab = false
    private val scrubOn get() = Prefs.vScrub(this)   // ทั้งภาพที่จับและภาพที่แตกจากวิดีโอ
    private fun syncScrub() {
        // นิ้วจับอยู่ = ไม่ขยับ/ไม่เปลี่ยนความยาวแถบ (ภาพเพิ่มระหว่างแตก)
        if (!grab) { scrubBar.max = maxOf(0, frames.size - 1); scrubBar.progress = idx }
        scrubNum.text = "${idx + 1} / ${frames.size}"
    }
    private fun layoutBars() {
        val on = uiVisible && frames.isNotEmpty()
        scrub.visibility = if (on && scrubOn && frames.size > 1) View.VISIBLE else View.GONE
        bottom.visibility = if (scrubOn) View.GONE else if (uiVisible) View.VISIBLE else View.INVISIBLE
        bars.visibility = if (scrubOn) View.GONE else View.VISIBLE
        syncScrub()
    }

    // ---------- แถบจางเอง (เฉพาะภาพที่แตกจากวิดีโอ) ----------
    private var faded = false
    private var wokeByTouch = false
    private var arrowA = 1f
    private var side = 0          // ฝั่งที่แตะล่าสุด: -1 ซ้าย, 1 ขวา, 0 กลางภาพ
    private fun touchSide(x: Float, y: Float) {
        val w = window.decorView.width; val z = maxOf(dp(90f), w * 18 / 100)
        val inside = y > dp(72f) && !(scrub.visibility == View.VISIBLE && y >= scrub.top)
        side = if (!inside) side else if (x < z) -1 else if (x > w - z) 1 else 0
        syncArrows()
    }
    private val fade = Runnable { if (video && Prefs.vFade(this) && uiVisible && menu?.visibility != View.VISIBLE && !grab && holdBtn == null && frames.isNotEmpty()) fadeTo(true) }
    private fun fadeTo(off: Boolean) {
        faded = off; val a = if (off) 0f else 1f
        top.animate().alpha(a).setDuration(220).start(); scrub.animate().alpha(a).setDuration(220).start(); bottom.animate().alpha(a).setDuration(220).start()
        arrowA = if (off) 0.4f else 1f; syncArrows()
    }
    private fun wake() {
        if (!video) return
        main.removeCallbacks(fade)
        if (faded) fadeTo(false)
        main.postDelayed(fade, 2500)
    }

    // ---------- กดปุ่ม ‹ › ค้าง = เลื่อนต่อเนื่อง · ลากขึ้น = เร็ว 2/4 เท่า · ลากลง = ถอย 1/2 เท่า ----------
    private lateinit var spd: TextView
    private var holdBtn: TextView? = null
    private var holdDir = 1; private var holdY = 0f; private var holdDy = 0f; private var holdAcc = 0.0; private var holdAt = 0L
    private var loading = false
    private fun holdRate(): Int {
        val y = if (Prefs.vHoldDrag(this)) holdDy / resources.displayMetrics.density else 0f
        val x = if (y < -85) 4 else if (y < -35) 2 else if (y > 85) -2 else if (y > 35) -1 else 1
        return Integer.signum(x) * minOf(40, Prefs.vHoldSpeed(this) * kotlin.math.abs(x))
    }
    private val holdTick = object : Runnable {
        override fun run() {
            val b = holdBtn ?: return
            main.postDelayed(this, 16)
            val now = android.os.SystemClock.uptimeMillis(); val r = holdRate(); val d = holdDir * Integer.signum(r)
            holdAcc += minOf(250L, now - holdAt) / 1000.0 * kotlin.math.abs(r); holdAt = now
            val end = if (d > 0) idx >= frames.size - 1 else idx <= 0
            val n = kotlin.math.abs(r)
            if (Prefs.vHoldNum(this@ViewerActivity)) b.text = if (end) "สุด" else (if (r < 0) "−" else "") + n
            else spd.text = if (end) (if (d > 0) "ภาพสุดท้าย" else "ภาพแรก") else (if (r < 0) "ถอย " else "") + "$n ภาพ/วิ"
            wake()
            if (end) { holdAcc = 0.0; return }
            if (holdAcc < 1 || loading) return            // แสดงไม่ทัน = รอบหน้าข้ามภาพให้ทันเวลา ไม่หน่วงสะสม
            val k = holdAcc.toInt(); holdAcc -= k
            show((idx + d * k * Prefs.vHoldStep(this@ViewerActivity)).coerceIn(0, frames.size - 1), fast = true)
        }
    }
    private fun holdStart(b: TextView, dir: Int) {
        if (frames.size < 2) return
        setPlaying(false); holdBtn = b; holdDir = dir; holdAcc = 1.0; holdAt = android.os.SystemClock.uptimeMillis()
        b.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        (b.background as GradientDrawable).setColor(0xFF8AB4F8.toInt()); b.setTextColor(0xFF111111.toInt())
        if (Prefs.vHoldNum(this)) { b.textSize = 19f; b.paint.isFakeBoldText = true; b.setPadding(0, 0, 0, 0) }
        else {
            (spd.layoutParams as FrameLayout.LayoutParams).apply { gravity = Gravity.CENTER_VERTICAL or (if (dir > 0) Gravity.END else Gravity.START); marginStart = dp(70f); marginEnd = dp(70f) }
            spd.visibility = View.VISIBLE; spd.requestLayout()
        }
        main.post(holdTick)
    }
    private fun holdStop() {
        val b = holdBtn ?: return
        holdBtn = null; main.removeCallbacks(holdTick); spd.visibility = View.GONE
        (b.background as GradientDrawable).setColor(0x66000000); b.setTextColor(Color.WHITE)
        b.text = if (b === prevBtn) "‹" else "›"; b.textSize = 30f; b.paint.isFakeBoldText = false; b.setPadding(0, 0, 0, dp(4f))
        if (frames.isNotEmpty()) show(idx)       // หยุดแล้ว: ภาพเต็มความละเอียด
        wake()
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun holdable(b: TextView, dir: Int) {
        var x0 = 0f; var armed = false
        val go = Runnable { armed = false; holdStart(b, dir) }
        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; holdY = e.rawY; holdDy = 0f; armed = true; if (Prefs.vHold(this)) main.postDelayed(go, 350) }
                MotionEvent.ACTION_MOVE -> { holdDy = e.rawY - holdY; if (armed && Math.hypot((e.rawX - x0).toDouble(), holdDy.toDouble()) > dp(12f)) { armed = false; main.removeCallbacks(go) } }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> { armed = false; main.removeCallbacks(go); holdStop() }
                MotionEvent.ACTION_UP -> { main.removeCallbacks(go); if (holdBtn != null) holdStop() else if (armed) v.performClick(); armed = false }
            }
            true
        }
    }

    // ---------- เมนู ⋮ ----------
    private var menu: FrameLayout? = null
    private var menuParts: LinearLayout? = null
    private var menuPartHead: TextView? = null
    private var menuProg: TextView? = null
    private lateinit var menuUi: ViewerMenu
    private fun openMenu() {
        setPlaying(false)
        val m = menu ?: buildMenu().also { menu = it }
        menuUi.fold(); syncMenu(); m.visibility = View.VISIBLE; m.bringToFront()
    }
    private fun closeMenu() { menu?.visibility = View.GONE; wake() }
    private fun syncMenu() {
        val row = menuParts ?: return
        val can = VideoRun.canPart()
        row.visibility = if (can) View.VISIBLE else View.GONE; menuPartHead?.visibility = row.visibility
        menuUi.syncParts(row)
        menuProg?.apply { visibility = if (VideoRun.busy) View.VISIBLE else View.GONE; text = "กำลังแตก ${frames.size}/${VideoRun.goal} · แตะเพื่อหยุด" }
    }
    private fun buildMenu(): FrameLayout {
        val ui = ViewerMenu(this) { layoutBars(); if (!scrubOn) buildStrip(); if (frames.isNotEmpty()) show(idx) }.also { menuUi = it }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16f), dp(8f), dp(16f), dp(10f)) }
        menuPartHead = ui.head("แตกต่อ").also { box.addView(it) }
        menuParts = ui.partRow { f, name ->
            closeMenu()
            if (f == VideoRun.frac && VideoRun.pos >= VideoRun.goal) notice("แตกถึง $name แล้ว")
            else { VideoRun.setPart(this, f); notice(if (VideoRun.busy || VideoRun.pos < VideoRun.goal) "แตกถึง $name" else "เหลือ ${FrameStore.count(this, true)} ภาพ ($name)") }
        }.also { box.addView(it) }
        menuProg = ui.item("", 0xFFFBBF24.toInt()) { VideoRun.stop?.invoke(); closeMenu(); notice("หยุดแตกแล้ว") }.also { box.addView(it) }
        ui.category(box, "บันทึก · แชร์ · ลบ") { s ->
            fun act(t: String, col: Int = Color.WHITE, f: () -> Unit) = s.addView(ui.item(t, col) { closeMenu(); f() })
            act("บันทึกทั้งหมด") { saveAll() }
            act("แชร์ทั้งหมด") { shareAll() }
            act("เปิดภาพนี้ด้วยแอปอื่น") { openWith() }
            act("เล่นสไลด์อัตโนมัติ") { setPlaying(true) }
            act("ลบภาพนี้", 0xFFF28B82.toInt()) { deleteCurrent() }
            act("ล้างภาพทั้งหมด", 0xFFF28B82.toInt()) { clearAll() }
        }
        ui.category(box, "กดปุ่ม ‹ › ค้าง") { ui.hold(it) }
        ui.category(box, "การแสดงผล") { ui.look(it) }
        val sc = object : android.widget.ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec((resources.displayMetrics.heightPixels * 0.78f).toInt(), MeasureSpec.AT_MOST))
        }.apply { addView(box); setOnClickListener { }; elevation = dp(10f).toFloat(); background = GradientDrawable().apply { setColor(0xF0282A2D.toInt()); cornerRadius = dp(16f).toFloat() } }
        val f = FrameLayout(this).apply { setOnClickListener { closeMenu() }; addView(sc, FrameLayout.LayoutParams(dp(300f), -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(84f); marginEnd = dp(10f) }) }
        (image.parent as FrameLayout).addView(f, FrameLayout.LayoutParams(-1, -1))
        return f
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (menu?.visibility == View.VISIBLE) closeMenu() else @Suppress("DEPRECATION") super.onBackPressed() }
    private fun clearAll() = FrameStore.confirmClear(this, video) { if (video) VideoRun.forget(this); thumbs.evictAll(); reload(keepIndex = false) }

    /** ใช้ตอนทดสอบ */
    fun state() = "$idx/${frames.size}"

    private fun show(i: Int, fast: Boolean = false) {
        if (frames.isEmpty() || i !in frames.indices) return
        idx = i
        val f = frames[i]
        if (!fast) Prefs.setViewerLast(this, f.file.name, video)
        updateSavedUi()
        time.text = f.label
        bars.set(frames.size, i)
        syncArrows(); syncScrub()
        if (!scrubOn && !fast) {
        for (k in 0 until strip.childCount) {
            val v = strip.getChildAt(k)
            v.alpha = if (k == i) 1f else 0.55f
            v.scaleY = if (k == i) 1.08f else 1f
            v.scaleX = v.scaleY
        }
        strip.getChildAt(i)?.let { c ->
            bottom.post { bottom.smoothScrollTo((c.left - bottom.width / 2 + c.width / 2).coerceAtLeast(0), 0) }
        }
        }
        val token = ++loadToken
        loading = true
        exec.execute {
            // เลื่อนต่อเนื่อง: ถอดภาพครึ่งขนาดให้ทัน หยุดแล้วค่อยเต็มความละเอียด
            val b = BitmapFactory.decodeFile(f.file.path, BitmapFactory.Options().apply { inSampleSize = if (fast) 2 else 1 })
            main.post { if (token == loadToken) { loading = false; if (b != null) image.setImageBitmap(b) } }
        }
    }

    // ---------- กดค้างตรงไหนก็ได้ = บันทึกภาพนี้ (เว้นรอบปุ่ม/ภาพย่อ 12dp) ----------
    private var lpX = 0f
    private var lpY = 0f
    private var lpFired = false
    private val lpSlop by lazy { android.view.ViewConfiguration.get(this).scaledTouchSlop }
    private val lpRun = Runnable {
        lpFired = true
        image.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        // ยกเลิกท่าที่ค้างอยู่ในปุ่ม/แถบเลื่อน ไม่ให้กลายเป็นแตะหรือเลื่อนตอนปล่อยนิ้ว
        val now = android.os.SystemClock.uptimeMillis()
        val c = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, lpX, lpY, 0)
        try { window.superDispatchTouchEvent(c) } catch (e: Exception) { }
        c.recycle()
        saveCurrent()
    }

    private fun nearButton(x: Float, y: Float): Boolean {
        val pad = dp(12f)
        val loc = IntArray(2)
        fun walk(v: View): Boolean {
            if (v.visibility != View.VISIBLE || v.alpha < 0.05f) return false
            if (v !== image && (v.hasOnClickListeners() || v.isLongClickable)) {
                v.getLocationOnScreen(loc)
                if (x >= loc[0] - pad && x <= loc[0] + v.width + pad && y >= loc[1] - pad && y <= loc[1] + v.height + pad) return true
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) if (walk(v.getChildAt(i))) return true
            return false
        }
        return walk(window.decorView)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lpFired = false; wokeByTouch = faded; wake()
                main.removeCallbacks(lpRun)
                lpX = ev.rawX; lpY = ev.rawY
                if (menu?.visibility != View.VISIBLE && frames.isNotEmpty()) touchSide(ev.x, ev.y)
                if (frames.isNotEmpty() && menu?.visibility != View.VISIBLE && !nearButton(ev.rawX, ev.rawY)) main.postDelayed(lpRun, 350)
            }
            MotionEvent.ACTION_MOVE ->
                if (kotlin.math.abs(ev.rawX - lpX) > lpSlop || kotlin.math.abs(ev.rawY - lpY) > lpSlop) main.removeCallbacks(lpRun)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> main.removeCallbacks(lpRun)
        }
        if (lpFired) {
            // กดค้างบันทึกไปแล้ว: กินท่าที่เหลือจนปล่อยนิ้ว
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) lpFired = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun setUiVisible(v: Boolean) {
        uiVisible = v
        val a = if (v) 1f else 0f
        top.animate().alpha(a).setDuration(180).start()
        bottom.animate().alpha(a).setDuration(180).start()
        top.isClickable = v
        prevBtn.visibility = if (v && frames.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        nextBtn.visibility = if (v && frames.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        faded = false; arrowA = 1f; scrub.alpha = a
        layoutBars(); syncArrows(); wake()
    }

    private fun setPlaying(p: Boolean) {
        playing = p
        playBtn.text = if (p) "⏸" else "▶"
        main.removeCallbacks(slide)
        if (p) {
            if (idx >= frames.size - 1) show(0)
            main.postDelayed(slide, 1200)
        }
    }

    // ---------- ป้ายแจ้งในหน้าดูภาพ (แทน Toast ที่ต้องรอคิวทีละอัน) ----------
    private var noticeView: TextView? = null
    private val hideNotice = Runnable { noticeView?.animate()?.alpha(0f)?.setDuration(200)?.start() }
    private fun notice(text: String, long: Boolean = false) {
        val root = window.decorView as ViewGroup
        val v = noticeView ?: TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xD9202020.toInt()); cornerRadius = dp(20f).toFloat() }
            elevation = dp(6f).toFloat()
            root.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(120f) })
        }.also { noticeView = it }
        v.text = text
        v.animate().cancel(); v.alpha = 1f; v.bringToFront()
        main.removeCallbacks(hideNotice)
        main.postDelayed(hideNotice, if (long) 2500 else 1200)
    }

    // ---------- จำภาพที่บันทึกแล้ว / กันบันทึกซ้ำ / สั่น / แอนิเมชัน ----------
    private lateinit var flash: View
    private lateinit var badge: CheckBadge
    private var savedSet: MutableSet<String> = mutableSetOf()
    private val pendingSet = HashSet<String>()
    private var dupAskName: String? = null
    private var dupAskAt = 0L

    private fun isSavedNow(i: Int) = Prefs.saveMarks(this) && frames.getOrNull(i)?.file?.name in savedSet

    private fun updateSavedUi() {
        if (frames.isEmpty()) return
        val saved = isSavedNow(idx)
        // แบบ "ไม่มีแอนิเมชัน" = ไม่มีวงหมุนตอนกำลังบันทึกด้วย (✓ โผล่ทีเดียวตอนเสร็จ)
        val busy = !saved && frames.getOrNull(idx)?.file?.name in pendingSet && Prefs.checkAnim(this) != "none"
        count.text = "${idx + 1} / ${frames.size}"
        badge.busy = busy
        badge.visibility = if (saved || busy) View.VISIBLE else View.GONE
    }

    /** ok = บันทึกสำเร็จ (สั่นครั้งเดียว), ไม่ ok = ซ้ำ/พลาด (สั่นสองครั้ง) */
    private fun buzz(ok: Boolean) {
        if (!Prefs.saveHaptic(this)) return
        val v = window.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            v.performHapticFeedback(if (ok) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.REJECT)
        } else {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            if (!ok) v.postDelayed({ v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) }, 120)
        }
    }

    private fun animateSaved() {
        badge.play(Prefs.checkAnim(this))
        if (!Prefs.saveAnim(this)) return
        flash.animate().cancel(); flash.alpha = 0.6f
        flash.animate().alpha(0f).setDuration(260).start()
    }

    private fun saveCurrent() {
        if (frames.isEmpty()) return
        val f = frames[idx]
        val n = idx + 1
        if (f.file.name in pendingSet) { buzz(false); notice("ภาพที่ $n กำลังบันทึกอยู่"); return }
        // บันทึกไปแล้ว: เตือนก่อน กดอีกครั้งภายใน 3 วิ ถึงจะบันทึกซ้ำจริง
        if (isSavedNow(idx)) {
            val now = android.os.SystemClock.uptimeMillis()
            if (dupAskName != f.file.name || now - dupAskAt > 3000) {
                dupAskName = f.file.name; dupAskAt = now
                buzz(false)
                notice("ภาพที่ $n บันทึกไปแล้ว · กดอีกครั้งเพื่อบันทึกซ้ำ")
                return
            }
        }
        dupAskName = null
        qBegin(listOf(f), "ภาพที่ $n")
        saveOne(f)
    }

    private fun saveOne(f: FrameStore.Frame) {
        pendingSet.add(f.file.name); updateSavedUi()
        exec.execute {
            val ok = FrameStore.saveOneToGallery(this, f)
            main.post {
                if (ok) savedSet.add(f.file.name)
                pendingSet.remove(f.file.name)
                buzz(ok)
                qStep(f, ok)
                if (frames.getOrNull(idx)?.file == f.file) { updateSavedUi(); if (ok) animateSaved() }
            }
        }
    }

    private fun saveAll() {
        if (frames.isEmpty()) return
        val list = frames
        qBegin(list, "")
        for (fr in list) pendingSet.add(fr.file.name)
        updateSavedUi()
        exec.execute {
            val n = FrameStore.saveAllToGallery(this, list) { fr, ok ->
                main.post {
                    pendingSet.remove(fr.file.name)
                    if (ok) savedSet.add(fr.file.name)
                    qStep(fr, ok)
                    if (frames.getOrNull(idx)?.file == fr.file) updateSavedUi()
                }
            }
            main.post {
                savedSet = FrameStore.savedNames(this, video)
                updateSavedUi()
                buzz(n > 0)
            }
        }
    }

    // ---------- สถานะการบันทึกบนปุ่ม (ไม่มีกล่อง ไม่บังภาพ) ----------
    // กำลังบันทึก = ปุ่มหมุนฟ้า + ตัวเลขจำนวนที่ค้าง, เสร็จ = วงกลมเขียว ✓ 1 วิ, ไม่ผ่าน = แดง ! + ป้ายสั้น ๆ
    private lateinit var saveCount: TextView
    private lateinit var saveIcon: TextView
    private lateinit var saveSpin: android.widget.ProgressBar
    private lateinit var saveDone: TextView
    private var qBusy = 0
    private var qFail = 0
    private var qTotal = 0
    private var qLabel = ""
    private val restoreBtn = Runnable { saveDone.visibility = View.GONE; saveIcon.alpha = 1f }

    private fun qBegin(list: List<FrameStore.Frame>, label: String) {
        if (qBusy == 0) { qFail = 0; qTotal = 0; qLabel = label } else qLabel = ""
        qBusy += list.size
        qTotal += list.size
        qRender()
    }

    private fun qStep(f: FrameStore.Frame, ok: Boolean) {
        qBusy = (qBusy - 1).coerceAtLeast(0)
        if (!ok) qFail++
        qRender()
    }

    private fun qRender() {
        // ปุ่มบันทึกไม่มีแอนิเมชันหรือเปลี่ยนหน้าตาเลย — สถานะดูที่ ✓ มุมภาพ / ตัวเลขบนปุ่ม / ป้ายกลางล่าง
        main.removeCallbacks(restoreBtn)
        saveSpin.visibility = View.GONE; saveDone.visibility = View.GONE; saveIcon.alpha = 1f
        saveCount.text = qBusy.toString()
        saveCount.visibility = if (qBusy > 1) View.VISIBLE else View.GONE
        val pill = Prefs.saveNotice(this)   // ป้ายเล็กกลางล่าง (ปิดได้ในตั้งค่า)
        if (qBusy > 0) {
            if (pill && qTotal > 1) notice("กำลังบันทึก ${qTotal - qBusy}/$qTotal", long = true)
            return
        }
        if (qFail > 0) notice("บันทึกไม่สำเร็จ $qFail ภาพ · กดบันทึกอีกครั้ง", long = true)
        else if (pill) notice(if (qTotal == 1 && qLabel.isNotEmpty()) "บันทึก${qLabel}แล้ว" else "บันทึกแล้ว $qTotal ภาพ")
    }

    /** เปิดภาพนี้ด้วยแอปอื่น เช่น Chrome, แกลเลอรี, Google Lens */
    private fun openWith() {
        if (frames.isEmpty()) return
        val uri = FrameProvider.uriFor(frames[idx].file)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "image/jpeg")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        view.clipData = ClipData.newRawUri("frame", uri)
        try {
            startActivity(Intent.createChooser(view, "เปิดภาพด้วย…"))
        } catch (e: Exception) {
            notice("ไม่พบแอปที่เปิดภาพได้")
        }
    }

    /** แชร์ทุกภาพไปแอปอื่น (ไลน์, ไดรฟ์, แกลเลอรี ฯลฯ) */
    private fun shareAll() {
        if (frames.isEmpty()) return
        val uris = ArrayList(frames.map { FrameProvider.uriFor(it.file) })
        val clip = ClipData.newRawUri("frames", uris[0])
        for (u in uris.drop(1)) clip.addItem(ClipData.Item(u))
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/jpeg")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = clip
        try {
            startActivity(Intent.createChooser(send, "แชร์ ${uris.size} ภาพ…"))
        } catch (e: Exception) {
            notice("ไม่พบแอปที่รับภาพได้")
        }
    }

    private fun deleteCurrent() {
        if (frames.isEmpty()) return
        FrameStore.unmark(this, frames[idx].file)
        frames[idx].file.delete()
        val keep = idx
        reload(keepIndex = true)
        if (frames.isNotEmpty()) show(keep.coerceAtMost(frames.size - 1))
    }

    /** แถบความคืบหน้าแบบสตอรี่ (แยกเป็นขีด ถ้าภาพไม่เกิน 60 ภาพ) */
    private class SegmentBar(ctx: Context) : View(ctx) {
        private var n = 0
        private var cur = 0
        private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }
        private val r = RectF()

        fun set(total: Int, current: Int) { n = total; cur = current; invalidate() }

        override fun onDraw(canvas: Canvas) {
            if (n <= 0) return
            val h = height.toFloat(); val rad = h / 2
            if (n > 60) {
                r.set(0f, 0f, width.toFloat(), h); canvas.drawRoundRect(r, rad, rad, off)
                r.set(0f, 0f, width * (cur + 1f) / n, h); canvas.drawRoundRect(r, rad, rad, on)
                return
            }
            val gap = h
            val segW = (width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val x = i * (segW + gap)
                r.set(x, 0f, x + segW, h)
                canvas.drawRoundRect(r, rad, rad, if (i <= cur) on else off)
            }
        }
    }
}
