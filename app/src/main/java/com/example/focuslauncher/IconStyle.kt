package com.example.focuslauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

/** การปรับแต่งไอคอนของวิดเจ็ตแต่ละตัว (แบบ Shortcut Maker) */
data class IconStyle(
    val sizePct: Int = 100,          // 50–150
    val label: String? = null,        // null = ใช้ชื่อแอป
    val showLabel: Boolean = true,
    val shape: Int = SHAPE_ORIGINAL,
    val text: String = "",           // ไม่ว่าง = ไอคอนข้อความ/อิโมจิ
) {
    companion object {
        const val SHAPE_ORIGINAL = 0
        const val SHAPE_ROUNDED = 1
        const val SHAPE_CIRCLE = 2
        const val SHAPE_SQUARE = 3
        val SHAPE_NAMES = listOf("เดิม", "มน", "วงกลม", "เหลี่ยม")

        private fun sp(c: Context) =
            c.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

        fun load(c: Context, id: Int): IconStyle {
            val p = sp(c)
            return IconStyle(
                sizePct = p.getInt("w_${id}_size", 100),
                label = p.getString("w_${id}_label", null),
                showLabel = p.getBoolean("w_${id}_showLabel", true),
                shape = p.getInt("w_${id}_shape", SHAPE_ORIGINAL),
                text = p.getString("w_${id}_text", "") ?: "",
            )
        }

        fun save(c: Context, id: Int, s: IconStyle) {
            sp(c).edit()
                .putInt("w_${id}_size", s.sizePct)
                .putString("w_${id}_label", s.label)
                .putBoolean("w_${id}_showLabel", s.showLabel)
                .putInt("w_${id}_shape", s.shape)
                .putString("w_${id}_text", s.text)
                .commit()
        }

        fun delete(c: Context, id: Int) {
            val e = sp(c).edit()
            listOf("size", "label", "showLabel", "shape", "text").forEach { e.remove("w_${id}_$it") }
            e.apply()
        }

        /** ไอคอนตัวเดียว ขนาด sizePx (ตัดตามรูปทรง, สีเทาถ้า gray) */
        fun iconOnly(c: Context, pkg: String, s: IconStyle, gray: Boolean, sizePx: Int): Bitmap {
            val size = sizePx.coerceAtLeast(16)
            val content = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val cc = Canvas(content)
            val icon = try { c.packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }

            if (s.text.isNotBlank()) {
                cc.drawColor(icon?.let { averageColor(it) } ?: Color.DKGRAY)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    typeface = Typeface.DEFAULT_BOLD
                    textAlign = Paint.Align.CENTER
                    textSize = size * (if (s.text.length <= 2) 0.5f else 0.28f)
                }
                val y = size / 2f - (tp.descent() + tp.ascent()) / 2f
                cc.drawText(s.text.take(6), size / 2f, y, tp)
            } else if (icon != null) {
                val pad = if (s.shape == SHAPE_ORIGINAL) 0 else -(size * 0.08f).toInt()
                icon.setBounds(pad, pad, size - pad, size - pad)
                icon.draw(cc)
            }

            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val oc = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (gray) paint.colorFilter = grayFilter()
            val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
            val clip = Path()
            when {
                s.shape == SHAPE_CIRCLE -> clip.addOval(rect, Path.Direction.CW)
                s.shape == SHAPE_ROUNDED || (s.text.isNotBlank() && s.shape == SHAPE_ORIGINAL) ->
                    clip.addRoundRect(rect, size * 0.28f, size * 0.28f, Path.Direction.CW)
                else -> clip.addRect(rect, Path.Direction.CW)
            }
            oc.save(); oc.clipPath(clip); oc.drawBitmap(content, 0f, 0f, paint); oc.restore()
            return out
        }

        /** ขนาดไอคอนที่ 100% (dp) ใกล้เคียงไอคอนหน้าโฮมทั่วไป */
        const val BASE_ICON_DP = 60f

        /**
         * วาดทั้งช่อง (ไอคอน + ชื่อ) เป็นภาพเดียว ตามขนาดช่องวิดเจ็ตจริง
         * ไอคอนจึงไม่ถูกชื่อบีบให้เล็กลง และชื่อใช้ฟอนต์ของระบบ
         */
        fun renderCell(
            c: Context, pkg: String, label: String, s: IconStyle, gray: Boolean,
            widthDp: Float, heightDp: Float,
        ): Bitmap {
            val dm = c.resources.displayMetrics
            val d = dm.density
            val w = (widthDp * d).toInt().coerceAtLeast(48)
            val h = (heightDp * d).toInt().coerceAtLeast(48)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.DEFAULT
                textAlign = Paint.Align.CENTER
                textSize = 14f * d * c.resources.configuration.fontScale
                setShadowLayer(5f * d / 2.5f, 0f, 1f * d / 2.5f, 0xCC000000.toInt())
            }
            val gap = 4f * d
            val textH = if (s.showLabel) (tp.descent() - tp.ascent()) else 0f
            val maxIcon = (h - textH - (if (s.showLabel) gap else 0f)).toInt()
            val iconPx = (BASE_ICON_DP * d * s.sizePct / 100f).toInt().coerceIn(16, maxOf(16, minOf(maxIcon, w)))

            val blockH = iconPx + (if (s.showLabel) gap + textH else 0f)
            val top = ((h - blockH) / 2f).coerceAtLeast(0f)
            canvas.drawBitmap(iconOnly(c, pkg, s, gray, iconPx), (w - iconPx) / 2f, top, null)

            if (s.showLabel) {
                val text = android.text.TextUtils.ellipsize(
                    label, tp, w - 6f * d, android.text.TextUtils.TruncateAt.END
                ).toString()
                canvas.drawText(text, w / 2f, top + iconPx + gap - tp.ascent(), tp)
            }
            return bmp
        }

        /** ไอคอนในพื้นที่ 256px (ใช้กับทางลัดและตัวอย่างเก่า) */
        fun render(c: Context, pkg: String, s: IconStyle, gray: Boolean): Bitmap {
            val canvasSize = 256
            val out = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
            val size = (canvasSize * 0.65f * s.sizePct / 100f).toInt().coerceIn(32, canvasSize)
            val left = (canvasSize - size) / 2f
            Canvas(out).drawBitmap(iconOnly(c, pkg, s, gray, size), left, left, null)
            return out
        }

        /** สีเทาแบบ Xiaomi: ตัดสีออก แล้วยกให้เป็นเทาอ่อนทึบ (ดำ→เทากลาง, ขาว→ขาว) */
        fun grayFilter(): ColorMatrixColorFilter {
            val m = ColorMatrix().apply { setSaturation(0f) }
            m.postConcat(ColorMatrix(floatArrayOf(
                0.42f, 0f, 0f, 0f, 148f,
                0f, 0.42f, 0f, 0f, 148f,
                0f, 0f, 0.42f, 0f, 148f,
                0f, 0f, 0f, 1f, 0f
            )))
            return ColorMatrixColorFilter(m)
        }

        private fun averageColor(d: android.graphics.drawable.Drawable): Int {
            val b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 24, 24); d.draw(Canvas(b))
            var r = 0L; var g = 0L; var bl = 0L; var n = 0L
            for (x in 0 until 24) for (y in 0 until 24) {
                val p = b.getPixel(x, y)
                if (Color.alpha(p) < 128) continue
                r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++
            }
            if (n == 0L) return Color.DKGRAY
            // ทำให้เข้มขึ้นนิดหน่อยให้ตัวหนังสือขาวอ่านง่าย
            return Color.rgb((r / n * 0.8).toInt(), (g / n * 0.8).toInt(), (bl / n * 0.8).toInt())
        }
    }
}
