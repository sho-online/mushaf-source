package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * طبقة تظليل الآية فوق الصفحة.
 *
 * الصفحة بتترسم في PageView، والتظليل بينرسم في الاتنين: جوه PageView نفسه
 * وفوقه في الطبقة دي كمان — عشان يبان في أي حالة رسم أو تصوير.
 * الإحداثيات بتتحوّل بنفس مستطيل رسم الصفحة (PageView.srcToView)، فالتظليل
 * مايتزحزحش عن الصورة على أي مقاس أو زوم.
 */
class HlOverlay(context: Context) : View(context) {
    private var rects: Array<RectF>? = null
    private var page: PageView? = null

    private val rad = 8f * resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(88, 255, 205, 40) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = Color.argb(210, 214, 152, 16)
    }

    init {
        isClickable = false
        isFocusable = false
    }

    fun set(p: PageView, r: Array<RectF>?) {
        page = p
        rects = r
        visibility = if (r.isNullOrEmpty()) View.GONE else View.VISIBLE
        invalidate()
    }

    fun clear() {
        val p = page ?: return
        set(p, null)
    }

    override fun onDraw(canvas: Canvas) {
        val rs = rects ?: return
        val p = page ?: return
        if (rs.isEmpty()) return
        val r = RectF()
        for (q in rs) {
            p.srcToView(q, r)
            if (r.isEmpty) continue
            canvas.drawRoundRect(r, rad, rad, fill)
            canvas.drawRoundRect(r, rad, rad, edge)
        }
    }
}
