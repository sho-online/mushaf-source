package com.mushaf.reader

import android.content.Context
import android.graphics.RectF
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * مستطيلات الآيات على صفحة المصحف — بقت بتتقري من الكور الراست (mushaf-core).
 *
 * مفيش أي تحليل لملفات هنا: الكور هو اللي بيقرا `ayah_boxes_by_page.bin` و
 * `ayah_boxes.bin` ويرجّع المستطيلات جاهزة. كل صفحة بتتجاب مرة واحدة وبتتخزن،
 * فالتظليل والرسم مش بيكلموا الجسر أكتر من مرة للصفحة.
 *
 * الإحداثيات على شبكة ١٦٠٠×٢٤٩٨ زي ما هي، والتحويل لمقاس الشاشة في الواجهة.
 */
object AyahBoxes {

    private class PageBoxes(val rects: Array<RectF>, val keys: IntArray)

    private val cache = ConcurrentHashMap<Int, PageBoxes>()

    @Volatile
    var loaded = false
        private set

    /** خلصت محاولة تجهيز خريطة الصفحات (الكور جاهز أو لأ). */
    @Volatile
    var byPageTried = false
        private set

    @Volatile
    var onLoaded: (() -> Unit)? = null

    @Volatile
    var onByPage: (() -> Unit)? = null

    private var total = 0

    /** الكور بيحمّل داتاه بنفسه؛ النداء هنا بيعلّم الحالة ويبلّغ الواجهة. */
    fun load(ctx: Context) {
        if (loaded) return
        if (!Core.ready) {
            // الكور لسه بيفك الداتا — نستنى لحد ما يبقى جاهز
            var waited = 0
            while (!Core.ready && waited < 30_000) {
                try { Thread.sleep(100) } catch (t: InterruptedException) { break }
                waited += 100
            }
        }
        loaded = Core.ready
        byPageTried = true
        try { onLoaded?.invoke() } catch (t: Throwable) { }
        try { onByPage?.invoke() } catch (t: Throwable) { }
    }

    private fun fetch(page: Int): PageBoxes? {
        val body = Core.call("GET", "/api/page/$page") ?: return null
        return try {
            val o = JSONObject(body)
            val arr = o.getJSONArray("ayahs")
            val rects = arrayOfNulls<RectF>(arr.length())
            val keys = IntArray(arr.length())
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                val r = a.getJSONArray("r")
                rects[i] = RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(),
                    r.getDouble(2).toFloat(), r.getDouble(3).toFloat())
                keys[i] = a.getInt("key")
            }
            @Suppress("UNCHECKED_CAST")
            PageBoxes(rects as Array<RectF>, keys)
        } catch (t: Throwable) { null }
    }

    private fun boxes(page: Int): PageBoxes? {
        cache[page]?.let { return it }
        val b = fetch(page) ?: return null
        cache[page] = b
        return b
    }

    /** كل مستطيلات الصفحة (اللي عليها بس) — للرسم والتظليل. */
    fun pageRects(page: Int): Array<RectF>? = boxes(page)?.rects

    /** مفتاح الآية (سورة×١٠٠٠+آية) بتاع المستطيل رقم i على الصفحة دي، أو ٠. */
    fun pageKeyAt(page: Int, i: Int): Int {
        val b = boxes(page) ?: return 0
        return if (i >= 0 && i < b.keys.size) b.keys[i] else 0
    }

    /** مستطيلات آية واحدة على صفحة واحدة. */
    fun getOnPage(surah: Int, ayah: Int, page: Int): Array<RectF>? {
        val b = boxes(page) ?: return get(surah, ayah)
        val want = surah * 1000 + ayah
        val out = ArrayList<RectF>(4)
        for (i in b.rects.indices) if (b.keys[i] == want) out.add(b.rects[i])
        return if (out.isEmpty()) null else out.toTypedArray()
    }

    /** مستطيلات آية واحدة من الكور مباشرة (لمّا الصفحة مش معروفة). */
    fun get(surah: Int, ayah: Int): Array<RectF>? {
        val body = Core.call("GET", "/api/ayah/$surah/$ayah") ?: return null
        return try {
            val arr = JSONObject(body).getJSONArray("rects")
            if (arr.length() == 0) return null
            Array(arr.length()) { i ->
                val r = arr.getJSONArray(i)
                RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(),
                    r.getDouble(2).toFloat(), r.getDouble(3).toFloat())
            }
        } catch (t: Throwable) { null }
    }

    val byPage: Boolean get() = loaded

    /** إجمالي المستطيلات (من الكور) — للّوج والتشخيص. */
    fun count(): Int {
        if (total > 0) return total
        val body = Core.call("GET", "/api/state") ?: return 0
        return try { JSONObject(body).getInt("rects").also { total = it } } catch (t: Throwable) { 0 }
    }
}
