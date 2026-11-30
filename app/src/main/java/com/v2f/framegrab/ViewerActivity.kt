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
            onTap = { _ -> setUiVisible(!uiVisible) }   // แตะตรงไหนก็ได้ = ซ่อน/แสดงปุ่ม
            onLongPress = null // กดค้าง = บันทึก จัดการที่ dispatchTouchEvent (ได้ทั้งจอ)
            onZoomChanged = { z -> setUiVisible(!z); if (z) setPlaying(false) }
        }
        root.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // แสงวาบตอนบันทึก (แอนิเมชัน เปิดได้ในตั้งค่า)
        flash = View(this).apply { setBackgroundColor(Color.WHITE); alpha = 0f; isClickable = false }
        root.addView(flash, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // ป้าย ✓ ภาพนี้บันทึกแล้ว (มุมขวาบน ใต้แถบปุ่ม)
        badge = TextView(this).apply {
            text = "✓ บันทึกแล้ว"; setTextColor(Color.WHITE); textSize = 13f; paint.isFakeBoldText = true
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            background = GradientDrawable().apply { setColor(0xE616A34A.toInt()); cornerRadius = dp(16f).toFloat() }
            elevation = dp(4f).toFloat(); visibility = View.GONE
        }
        root.addView(badge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END).apply { topMargin = dp(110f); marginEnd = dp(12f) })

        // ---------- ปุ่มซ้าย/ขวา (แบบในส่วนเสริม) ----------
        fun arrow(t: String, onClick: () -> Unit) = TextView(this).apply {
            text = t
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, dp(4f))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66000000) }
            setOnClickListener { onClick() }
        }
        prevBtn = arrow("‹") { setPlaying(false); show(idx - 1) }
        nextBtn = arrow("›") { setPlaying(false); show(idx + 1) }
        val asz = dp(48f)
        root.addView(prevBtn, FrameLayout.LayoutParams(asz, asz, Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(10f) })
        root.addView(nextBtn, FrameLayout.LayoutParams(asz, asz, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(10f) })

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
        row.addView(playBtn)
        row.addView(iconBtn("📤") { shareAll() })
        row.addView(iconBtn("↗") { openWith() })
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
        val saveWrap = FrameLayout(this)
        saveWrap.addView(saveBtn)
        saveWrap.addView(saveCount, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(16f), Gravity.TOP or Gravity.END))
        row.addView(saveWrap)
        // แตะ = ลบภาพนี้, กดค้าง = ล้างทั้งหมด
        row.addView(iconBtn("🗑") { deleteCurrent() }.apply {
            setOnLongClickListener {
                setPlaying(false)
                FrameStore.confirmClear(this@ViewerActivity, video) { thumbs.evictAll(); reload(keepIndex = false) }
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
    }

    override fun onPause() {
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
        buildStrip()
        if (frames.isNotEmpty()) show(idx.coerceIn(0, frames.size - 1)) else image.setImageBitmap(null)
    }

    private fun buildStrip() {
        strip.removeAllViews()
        val w = dp(48f); val h = dp(85f)
        for ((i, f) in frames.withIndex()) {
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

    private fun show(i: Int) {
        if (frames.isEmpty() || i !in frames.indices) return
        idx = i
        val f = frames[i]
        Prefs.setViewerLast(this, f.file.name, video)
        updateSavedUi()
        time.text = f.label
        bars.set(frames.size, i)
        prevBtn.alpha = if (i > 0) 1f else 0.3f
        nextBtn.alpha = if (i < frames.size - 1) 1f else 0.3f
        prevBtn.isEnabled = i > 0
        nextBtn.isEnabled = i < frames.size - 1
        for (k in 0 until strip.childCount) {
            val v = strip.getChildAt(k)
            v.alpha = if (k == i) 1f else 0.55f
            v.scaleY = if (k == i) 1.08f else 1f
            v.scaleX = v.scaleY
        }
        strip.getChildAt(i)?.let { c ->
            bottom.post { bottom.smoothScrollTo((c.left - bottom.width / 2 + c.width / 2).coerceAtLeast(0), 0) }
        }
        val token = ++loadToken
        exec.execute {
            val b = BitmapFactory.decodeFile(f.file.path)
            main.post { if (token == loadToken && b != null) image.setImageBitmap(b) }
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
                lpFired = false
                main.removeCallbacks(lpRun)
                lpX = ev.rawX; lpY = ev.rawY
                if (frames.isNotEmpty() && !nearButton(ev.rawX, ev.rawY)) main.postDelayed(lpRun, 350)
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
        bottom.visibility = if (v) View.VISIBLE else View.INVISIBLE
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
    private lateinit var badge: TextView
    private var savedSet: MutableSet<String> = mutableSetOf()
    private val pendingSet = HashSet<String>()
    private var dupAskName: String? = null
    private var dupAskAt = 0L

    private fun isSavedNow(i: Int) = Prefs.saveMarks(this) && frames.getOrNull(i)?.file?.name in savedSet

    private fun updateSavedUi() {
        if (frames.isEmpty()) return
        val saved = isSavedNow(idx)
        val busy = !saved && frames.getOrNull(idx)?.file?.name in pendingSet
        count.text = "${idx + 1} / ${frames.size}" + if (saved) "  · 💾" else ""
        // กำลังบันทึก = ป้ายฟ้า, บันทึกแล้ว = ป้ายเขียว
        badge.text = if (busy) "กำลังบันทึก…" else "✓ บันทึกแล้ว"
        (badge.background as? GradientDrawable)?.setColor(if (busy) 0xE64285F4.toInt() else 0xE616A34A.toInt())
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
        if (!Prefs.saveAnim(this)) return
        flash.animate().cancel(); flash.alpha = 0.6f
        flash.animate().alpha(0f).setDuration(260).start()
        badge.scaleX = 0.5f; badge.scaleY = 0.5f
        badge.animate().scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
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
        qBegin(1, "ภาพที่ $n")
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
        qBegin(list.size, "")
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

    // ---------- คิวบันทึก: รวมเป็นป้ายเดียว "กำลังบันทึก 3/5" + ตัวเลขบนปุ่มบันทึก ----------
    private lateinit var saveCount: TextView
    private var qTotal = 0
    private var qDone = 0
    private var qLabel = ""
    private val qFailed = ArrayList<FrameStore.Frame>()
    private var qView: LinearLayout? = null
    private var qText: TextView? = null
    private var qBar: android.widget.ProgressBar? = null
    private val hideQ = Runnable {
        qView?.animate()?.alpha(0f)?.setDuration(250)?.withEndAction { qView?.visibility = View.GONE }?.start()
    }

    private fun qBegin(n: Int, label: String) {
        if (qDone >= qTotal) { qTotal = 0; qDone = 0; qFailed.clear(); qLabel = label } else qLabel = ""
        qTotal += n
        qRender()
    }

    private fun qStep(f: FrameStore.Frame, ok: Boolean) {
        qDone = (qDone + 1).coerceAtMost(qTotal)
        if (!ok) qFailed.add(f)
        qRender()
    }

    /** แตะป้ายตอนมีภาพที่บันทึกไม่ผ่าน = ลองใหม่เฉพาะภาพนั้น */
    private fun qRetry() {
        if (qDone < qTotal || qFailed.isEmpty()) return
        val list = ArrayList(qFailed)
        qBegin(list.size, "")
        for (f in list) saveOne(f)
    }

    private fun buildQ(): LinearLayout {
        val root = window.decorView as ViewGroup
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(12f))
            background = GradientDrawable().apply { setColor(0xF0202124.toInt()); cornerRadius = dp(14f).toFloat() }
            elevation = dp(6f).toFloat()
            setOnClickListener { qRetry() }
        }
        val t = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = false }
        box.addView(t)
        box.addView(bar, LinearLayout.LayoutParams(dp(220f), dp(4f)).apply { topMargin = dp(8f) })
        root.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(120f) })
        qView = box; qText = t; qBar = bar
        return box
    }

    private fun qRender() {
        val pend = qTotal - qDone
        saveCount.text = pend.toString()
        saveCount.visibility = if (pend > 0) View.VISIBLE else View.GONE
        val v = qView ?: buildQ()
        noticeView?.alpha = 0f
        val fail = qFailed.size
        val one = qTotal == 1 && qLabel.isNotEmpty()
        qText?.text = when {
            pend > 0 -> if (one) "กำลังบันทึก$qLabel" else "กำลังบันทึก $qDone/$qTotal"
            fail == 0 -> if (one) "บันทึก${qLabel}แล้ว" else "บันทึกแล้ว $qTotal ภาพ"
            fail == qTotal -> "บันทึกไม่สำเร็จ · แตะเพื่อลองใหม่"
            else -> "บันทึกแล้ว ${qTotal - fail} · ไม่ผ่าน $fail · แตะเพื่อลองใหม่"
        }
        val color = when { pend > 0 -> 0xFF4285F4.toInt(); fail > 0 -> 0xFFEA4335.toInt(); else -> 0xFF34A853.toInt() }
        qBar?.apply {
            max = qTotal.coerceAtLeast(1); progress = if (pend > 0 && qTotal == 1) 0 else qDone
            isIndeterminate = pend > 0 && qTotal == 1
            progressTintList = android.content.res.ColorStateList.valueOf(color)
            indeterminateTintList = android.content.res.ColorStateList.valueOf(color)
        }
        v.visibility = View.VISIBLE
        v.animate().cancel(); v.alpha = 1f; v.bringToFront()
        main.removeCallbacks(hideQ)
        if (pend == 0) main.postDelayed(hideQ, if (fail > 0) 6000L else 1800L)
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
