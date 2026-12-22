package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * تاب الجزء والحزب: أسود زي الإطار، النص بلون الورق، ملزوق في الطرف اليمين،
 * مدوّر من ناحية الشمال ومستقيم عند الطرف، وحرفه السفلي على خط الإطار بالظبط.
 *
 * كل المقاسات بإحداثيات الصفحة الأصلية (1600×2498): ٢٣٩×٦٤px من x=1361 لـ1600،
 * من y=12 لـ76 (خط الإطار بيبدأ عند y=76). الـcanvas بيتمدد بنفس نسب الصفحة
 * (sx أفقي، sy رأسي) فالتاب بيتشوّه مع الصفحة بالظبط زي ما هي متعمولة.
 */
class JuzTab(context: Context) : View(context) {

    companion object {
        const val TAB_W = 239f      // 1361 → 1600 (الطرف اليمين)
        const val TAB_H = 64f       // نفس حجم التصميم
        // خط الإطار مائل شوية على السكان: بيبدأ عند y=76 من ناحية الشمال وy=86 عند الطرف اليمين.
        // فالحرف السفلي على 87 عشان يلمس الخط على طول عرض التاب من غير أي فراغ ورقي.
        const val TAB_TOP = 23f
        const val RADIUS = 32f      // نص الارتفاع = نصف دايرة من ناحية الشمال
        const val TEXT_SIZE = 30f
    }

    var text: String = ""
        set(v) {
            if (field != v) { field = v; invalidate() }
        }

    private var sx = 1f
    private var sy = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(0x14, 0x14, 0x14)
    }

    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(251, 247, 234)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textSize = TEXT_SIZE
    }

    private val path = Path()
    private val rect = RectF(0f, 0f, TAB_W, TAB_H)

    fun setScale(sxv: Float, syv: Float) {
        if (sxv == sx && syv == sy) return
        sx = sxv; sy = syv
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (sx <= 0f || sy <= 0f) return
        canvas.save()
        canvas.scale(sx, sy)
        path.reset()
        // الزوايا: شمال فوق/تحت مدوّرة، يمين مستقيمة (ملزوقة في الطرف)
        path.addRoundRect(rect, floatArrayOf(RADIUS, RADIUS, 0f, 0f, 0f, 0f, RADIUS, RADIUS),
            Path.Direction.CW)
        canvas.drawPath(path, fill)
        if (text.isNotEmpty()) {
            val fm = tp.fontMetrics
            val baseline = TAB_H / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(text, TAB_W / 2f, baseline, tp)
        }
        canvas.restore()
    }
}
