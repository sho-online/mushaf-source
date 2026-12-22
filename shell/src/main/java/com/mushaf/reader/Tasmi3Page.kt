package com.mushaf.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.view.View

/**
 * صفحة المصحف في شاشة التسميع: الصورة الحقيقية زي ما هي، وكل آية متغطية
 * بمستطيلاتها من `AyahBoxes` بلون الورق، وأول ما الآية تتسمّع صح الغطاء بيتشال.
 *
 * مفيش أي تعديل على الصورة نفسها — الغطاء طبقة فوقها بترسم على مستطيلات
 * `assets/ayah_boxes_by_page.bin` (إحداثيات ١٦٠٠×٢٤٩٨) بعد تحويلها لمقاس الشاشة.
 */
class Tasmi3Page(context: Context) : View(context) {

    private var bmp: Bitmap? = null
    private var rects: Array<RectF>? = null
    private var keys: IntArray? = null
    private val revealed = HashSet<Int>()
    /** مستطيلات الكلمات لكل آية (مفتاح الآية → مستطيل لكل كلمة بترتيب القراءة) */
    private var wordCells: HashMap<Int, Array<RectF>>? = null
    private val revealedWords = HashSet<Long>()
    /** الكلمات اللي اتقالت غلط — بتتعلم بخط أحمر تحتها ويفضل ظاهر لآخر الصفحة */
    private val wrongWords = HashSet<Long>()

    /** لون الورق في مصحفنا — الغطاء بيبقى نفس اللون فالصفحة تبان فاضية */
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(0xFB, 0xF7, 0xEA)
    }
    /** توسيع رأسي بسيط عشان مفيش شريحة نص تبان بين مستطيلين متتاليين */
    private val growY = 6f
    /** علامة الغلط: خط أحمر تحت الكلمة نفسها — من غير أي إعادة رسم للحرف */
    private val redMark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(0xD3, 0x2F, 0x2F)
    }
    private val dst = RectF()

    fun setPage(b: Bitmap?, r: Array<RectF>?, k: IntArray?,
                w: HashMap<Int, Array<RectF>>? = null) {
        bmp = b; rects = r; keys = k; wordCells = w
        revealed.clear(); revealedWords.clear(); wrongWords.clear()
        // لون الغطاء = لون ورق الصفحة نفسه (مسحوب من الصورة، مش قيمة ثابتة)
        try {
            if (b != null) {
                paper.color = b.getPixel(b.width / 2, (b.height * 0.15f).toInt())
                Log.i("mushaf", "[mushaf] tasmi3 cover color=#" +
                    Integer.toHexString(paper.color))
            }
        } catch (t: Throwable) { }
        invalidate()
    }

    fun reveal(key: Int) {
        if (revealed.add(key)) invalidate()
    }

    /** كشف كلمة واحدة: مفتاح الآية + ترتيب الكلمة جوّاها */
    fun revealWord(key: Int, idx: Int, wrong: Boolean = false) {
        val k = key.toLong() * 1000L + idx
        var ch = revealedWords.add(k)
        if (wrong) { if (wrongWords.add(k)) ch = true }
        else if (wrongWords.remove(k)) ch = true
        if (ch) invalidate()
    }

    fun resetWords() { revealedWords.clear(); wrongWords.clear(); invalidate() }

    fun wrongCount(): Int = wrongWords.size

    fun revealAll() {
        keys?.let { for (v in it) revealed.add(v) }
        invalidate()
    }

    fun reset() {
        revealed.clear(); revealedWords.clear(); wrongWords.clear()
        invalidate()
    }

    fun hasRects(): Boolean = !rects.isNullOrEmpty()

    fun revealedCount(): Int = revealed.size

    /** خط أحمر تحت كل كلمة اتقالت غلط — بيفضل ظاهر لآخر الصفحة */
    private fun drawWrongMarks(canvas: Canvas, wc: HashMap<Int, Array<RectF>>, sx: Float, sy: Float) {
        if (wrongWords.isEmpty()) return
        for (key in wc.keys) {
            val arr = wc[key] ?: continue
            for (wi in arr.indices) {
                if (!wrongWords.contains(key.toLong() * 1000L + wi)) continue
                val r = arr[wi]
                if (r.width() <= 0f || r.height() <= 0f) continue
                val l = r.left * sx
                val rr = r.right * sx
                val by = r.bottom * sy + growY * 0.5f
                val th = Math.max(3f, (r.bottom - r.top) * sy * 0.11f)
                canvas.drawRect(l, by, rr, by + th, redMark)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        dst.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(b, null, dst, null)
        val rs = rects ?: return
        val ks = keys ?: return
        val sx = width / 1600f
        val sy = height / 2498f
        val wc = wordCells
        if (wc != null) {
            // كلمة بكلمة: كل كلمة ليها مستطيلها، والغطاء بيتشال عنها لوحدها
            for (key in wc.keys) {
                if (revealed.contains(key)) continue
                val arr = wc[key] ?: continue
                for (wi in arr.indices) {
                    if (revealedWords.contains(key.toLong() * 1000L + wi)) continue
                    val r = arr[wi]
                    if (r.width() <= 0f || r.height() <= 0f) continue
                    canvas.drawRect(r.left * sx, r.top * sy - growY,
                        r.right * sx, r.bottom * sy + growY, paper)
                }
            }
            drawWrongMarks(canvas, wc, sx, sy)
            return
        }
        for (i in rs.indices) {
            if (i >= ks.size) break
            if (revealed.contains(ks[i])) continue
            val r = rs[i]
            if (r.width() <= 0f || r.height() <= 0f) continue
            val l = r.left * sx
            val t = r.top * sy - growY
            val rr = r.right * sx
            val bb = r.bottom * sy + growY
            canvas.drawRect(l, t, rr, bb, paper)
        }
    }
}
