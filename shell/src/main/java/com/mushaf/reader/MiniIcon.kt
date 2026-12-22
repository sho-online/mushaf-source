package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** أيقونات صغيرة مرسومة بالكود (مفيش صور) — نفس شكل الموك. */
class MiniIcon(context: Context, private val kind: String, private val color: Int) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3.2f; strokeCap = Paint.Cap.ROUND
        setColor(color)
    }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; setColor(color) }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f; val r = Math.min(w, h) / 2f * 0.78f
        when (kind) {
            "crescent" -> {
                canvas.drawCircle(cx, cy, r, f)
                f.color = Color.rgb(0x0E, 0x14, 0x2C)
                canvas.drawCircle(cx + r * 0.55f, cy - r * 0.35f, r * 0.85f, f)
                f.color = color
            }
            "clock" -> {
                canvas.drawCircle(cx, cy, r, p)
                canvas.drawLine(cx, cy, cx, cy - r * 0.55f, p)
                canvas.drawLine(cx, cy, cx + r * 0.45f, cy + r * 0.25f, p)
            }
            "radio" -> {
                canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 200f, 140f, false, p)
                canvas.drawLine(cx, cy, cx, cy + r * 0.6f, p)
                canvas.drawCircle(cx, cy + r * 0.72f, r * 0.16f, f)
            }
            "book" -> {
                canvas.drawRect(cx - r, cy - r * 0.75f, cx - r * 0.08f, cy + r * 0.8f, p)
                canvas.drawRect(cx + r * 0.08f, cy - r * 0.75f, cx + r, cy + r * 0.8f, p)
            }
            "beads" -> {
                canvas.drawCircle(cx, cy, r * 0.8f, p)
                canvas.drawCircle(cx, cy - r, r * 0.16f, f)
                canvas.drawCircle(cx, cy + r, r * 0.16f, f)
            }
            "calendar" -> {
                canvas.drawRoundRect(RectF(cx - r, cy - r * 0.8f, cx + r, cy + r * 0.85f), 6f, 6f, p)
                canvas.drawLine(cx - r, cy - r * 0.2f, cx + r, cy - r * 0.2f, p)
                canvas.drawLine(cx - r * 0.45f, cy - r * 1.05f, cx - r * 0.45f, cy - r * 0.55f, p)
                canvas.drawLine(cx + r * 0.45f, cy - r * 1.05f, cx + r * 0.45f, cy - r * 0.55f, p)
            }
            "gear" -> {
                canvas.drawCircle(cx, cy, r * 0.42f, p)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    canvas.drawLine(cx + (r * 0.62f * Math.cos(a)).toFloat(), cy + (r * 0.62f * Math.sin(a)).toFloat(),
                        cx + (r * Math.cos(a)).toFloat(), cy + (r * Math.sin(a)).toFloat(), p)
                }
            }
            "info" -> {
                canvas.drawCircle(cx, cy, r, p)
                canvas.drawCircle(cx, cy - r * 0.45f, r * 0.10f, f)
                canvas.drawLine(cx, cy - r * 0.1f, cx, cy + r * 0.5f, p)
            }
            "refresh" -> {
                val path = Path()
                path.addArc(RectF(cx - r, cy - r, cx + r, cy + r), -60f, 260f)
                canvas.drawPath(path, p)
                val tip = Path()
                tip.moveTo(cx + r * 0.85f, cy - r * 0.75f)
                tip.lineTo(cx + r * 1.05f, cy - r * 0.15f)
                tip.lineTo(cx + r * 0.45f, cy - r * 0.25f)
                tip.close()
                canvas.drawPath(tip, f)
            }
            else -> canvas.drawCircle(cx, cy, r, p)
        }
    }
}
