package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * أيقونات الشريط السفلي — خطية (outline) زي موكاب إسلام:
 * viewBox 0 0 24 24، سماكة 1.7، أطراف مدوّرة، وبتترسم على canvas مقياسه 24×24.
 */
class BarIcon(context: Context, private val kind: String) : View(context) {

    var tint: Int = Color.WHITE
        set(v) { field = v; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    /** نجمة ثمانية (ختم سليمان) — نصف قطر خارجي 9 وداخلي 3.6 حوالين (12,12). */
    private fun star8(canvas: Canvas, cx: Float = 12f, cy: Float = 12f, rOut: Float = 9f, rIn: Float = 3.6f) {
        path.reset()
        for (i in 0 until 16) {
            val a = Math.toRadians((i * 22.5 - 90.0))
            val r = if (i % 2 == 0) rOut else rIn
            val x = cx + (r * Math.cos(a)).toFloat()
            val y = cy + (r * Math.sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun openBook(canvas: Canvas) {
        path.reset()
        path.moveTo(12f, 6.5f)
        path.cubicTo(9.5f, 4.8f, 6.5f, 4.4f, 3.5f, 4.4f)
        path.lineTo(3.5f, 17.6f)
        path.cubicTo(6.5f, 17.6f, 9.5f, 18f, 12f, 19.6f)
        path.cubicTo(14.5f, 18f, 17.5f, 17.6f, 20.5f, 17.6f)
        path.lineTo(20.5f, 4.4f)
        path.cubicTo(17.5f, 4.4f, 14.5f, 4.8f, 12f, 6.5f)
        path.close()
        canvas.drawPath(path, paint)
        path.reset(); path.moveTo(12f, 6.5f); path.lineTo(12f, 19.6f)
        canvas.drawPath(path, paint)
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height) / 24f
        if (s <= 0f) return
        paint.color = tint
        canvas.save()
        canvas.scale(s, s)

        when (kind) {
            // بحث: عدسة
            "search" -> {
                canvas.drawCircle(10.6f, 10.6f, 6f, paint)
                path.reset()
                path.moveTo(15.1f, 15.1f); path.lineTo(20.4f, 20.4f)
                canvas.drawPath(path, paint)
            }

            // الفهرس: كتاب مفتوح
            "menu" -> openBook(canvas)

            // سورة: نجمة ثمانية
            "surah" -> star8(canvas)

            // صفحة: ورقة
            "page" -> {
                rect.set(6.5f, 2.5f, 17.5f, 21.5f)
                canvas.drawRoundRect(rect, 2.2f, 2.2f, paint)
                path.reset()
                path.moveTo(9.5f, 7f); path.lineTo(14.5f, 7f)
                path.moveTo(9.5f, 10.5f); path.lineTo(14.5f, 10.5f)
                path.moveTo(9.5f, 14f); path.lineTo(12.5f, 14f)
                canvas.drawPath(path, paint)
            }

            // آية: نجمة ثمانية بنقطة في النص
            "ayah" -> {
                star8(canvas)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(12f, 12f, 1.5f, paint)
                paint.style = Paint.Style.STROKE
            }

            // المصحف: كتاب مفتوح على حامل
            "mushaf" -> {
                openBook(canvas)
                path.reset()
                path.moveTo(8f, 21f); path.lineTo(12f, 19.4f); path.lineTo(16f, 21f)
                canvas.drawPath(path, paint)
            }

            // التفسير: ورقة بعدسة
            "tafsir" -> {
                rect.set(4f, 3.5f, 15.5f, 19f)
                canvas.drawRoundRect(rect, 2f, 2f, paint)
                path.reset()
                path.moveTo(6.5f, 7.5f); path.lineTo(12.5f, 7.5f)
                path.moveTo(6.5f, 10.5f); path.lineTo(11f, 10.5f)
                canvas.drawPath(path, paint)
                canvas.drawCircle(16f, 15.5f, 3.2f, paint)
                path.reset()
                path.moveTo(18.4f, 17.9f); path.lineTo(21f, 20.5f)
                canvas.drawPath(path, paint)
            }

            // الإعراب: قلم
            "irab" -> {
                path.reset()
                path.moveTo(4f, 20f)
                path.lineTo(6.2f, 14.6f)
                path.lineTo(16.4f, 4.4f)
                path.lineTo(19.6f, 7.6f)
                path.lineTo(9.4f, 17.8f)
                path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(14.4f, 6.4f); path.lineTo(17.6f, 9.6f)
                canvas.drawPath(path, paint)
            }

            // التحفيظ: صفحة وسهم تكرار
            "hifz" -> {
                rect.set(4.5f, 3f, 14.5f, 19f)
                canvas.drawRoundRect(rect, 2f, 2f, paint)
                path.reset()
                path.moveTo(7f, 7f); path.lineTo(12f, 7f)
                path.moveTo(7f, 10.5f); path.lineTo(12f, 10.5f)
                canvas.drawPath(path, paint)
                path.reset()
                path.addArc(13f, 12.5f, 21.5f, 21f, -70f, 255f)
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(18.9f, 12.1f); path.lineTo(20.9f, 15f); path.lineTo(17.7f, 15.3f)
                canvas.drawPath(path, paint)
            }

            // التسميع: مايك وموجات
            "tasmi3" -> {
                rect.set(9.2f, 2.5f, 14.8f, 13.2f)
                canvas.drawRoundRect(rect, 2.8f, 2.8f, paint)
                path.reset()
                path.addArc(7.2f, 8.2f, 16.8f, 17.8f, 0f, 180f)
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(12f, 17.8f); path.lineTo(12f, 21f)
                path.moveTo(9.2f, 21f); path.lineTo(14.8f, 21f)
                canvas.drawPath(path, paint)
            }

            // المزيد: أربع مربعات
            "more" -> {
                val corners = listOf(4f to 4f, 13.5f to 4f, 4f to 13.5f, 13.5f to 13.5f)
                for ((x, y) in corners) {
                    rect.set(x, y, x + 6.5f, y + 6.5f)
                    canvas.drawRoundRect(rect, 1.6f, 1.6f, paint)
                }
            }
        }
        canvas.restore()
    }
}
