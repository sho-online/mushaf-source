package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * علامة الحفظ: دايرة سودة والعلامة بيضة جوّاها. أول ما الصفحة تتحفظ الدايرة بتتلوّن ذهبي
 * (كلام إسلام: «دايرة سودة والعلامة فيها بيضا… ولما يدوس العلامة لونها يتغير»).
 */
class Ribbon(context: Context) : View(context) {

    var marked: Boolean = false
        set(v) {
            if (field != v) { field = v; invalidate() }
        }

    // ألوان عالية التباين على ورق أبيض: غير محفوظة = دايرة بيضا بإطار غامق،
    // محفوظة = ذهبي غامق مليان. (إسلام: «شفافة مش باينة»)
    private val gold = Color.rgb(0xC8, 0x9B, 0x3C)
    private val goldDeep = Color.rgb(0x8A, 0x66, 0x1E)
    private val black = Color.rgb(0x1B, 0x20, 0x26)
    private val paperWhite = Color.rgb(0xFF, 0xFF, 0xFF)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
        color = black
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = Math.min(w, h) / 2f - 1.2f
        val cx = w / 2f
        val cy = h / 2f
        fill.color = if (marked) gold else paperWhite
        ring.color = if (marked) goldDeep else black
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r, ring)
        glyph.color = if (marked) paperWhite else black

        // العلامة البيضا جوّه الدايرة
        val gw = r * 0.86f
        val gh = r * 1.02f
        val x0 = cx - gw / 2f
        val x1 = cx + gw / 2f
        val y0 = cy - gh / 2f
        val y1 = cy + gh / 2f
        path.reset()
        path.moveTo(x0, y0)
        path.lineTo(x1, y0)
        path.lineTo(x1, y1)
        path.lineTo(cx, y1 - gh * 0.26f)
        path.lineTo(x0, y1)
        path.close()
        canvas.drawPath(path, glyph)
    }
}
