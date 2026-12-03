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
    val sizePct: Int = 100,          // 50–110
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

        /** วาดไอคอนขนาด 256px: 100% = ขนาดไอคอนปกติ, ขอบเผื่อไว้ให้ขยายได้ถึง 120% */
        fun render(c: Context, pkg: String, s: IconStyle, gray: Boolean): Bitmap {
            val canvasSize = 256
            val out = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
            val size = (canvasSize * 0.9f * s.sizePct / 100f).toInt().coerceIn(32, canvasSize)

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
                // รูปทรงอื่นนอกจาก "เดิม" ขยายนิดหน่อยให้เต็มกรอบ
                val pad = if (s.shape == SHAPE_ORIGINAL) 0 else -(size * 0.08f).toInt()
                icon.setBounds(pad, pad, size - pad, size - pad)
                icon.draw(cc)
            }

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (gray) paint.colorFilter = grayFilter()
            val oc = Canvas(out)
            val left = (canvasSize - size) / 2f
            val rect = RectF(left, left, left + size, left + size)
            val clip = Path()
            when {
                s.shape == SHAPE_CIRCLE -> clip.addOval(rect, Path.Direction.CW)
                s.shape == SHAPE_ROUNDED || (s.text.isNotBlank() && s.shape == SHAPE_ORIGINAL) ->
                    clip.addRoundRect(rect, size * 0.28f, size * 0.28f, Path.Direction.CW)
                s.shape == SHAPE_SQUARE -> clip.addRect(rect, Path.Direction.CW)
                else -> clip.addRect(rect, Path.Direction.CW)
            }
            oc.save()
            oc.clipPath(clip)
            oc.drawBitmap(content, left, left, paint)
            oc.restore()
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
