package com.mushaf.reader

import android.content.Context
import android.graphics.RectF
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * مستطيلات الآيات على صفحة المصحف (ayah_boxes.bin).
 *
 * الملف بيتولّد من صورة الصفحة نفسها: علامة نهاية كل آية بتتلقّط بمطابقة قالب،
 * وكل آية بتاخد سطورها من علامة الآية اللي قبلها لعلامتها.
 *
 * الصيغة ثنائية (little-endian) عشان التحميل يبقى أسرع حاجة ممكنة:
 *   int32 عدد الآيات
 *   لكل آية: int32 (سورة×١٠٠٠ + رقم الآية)، uint16 عدد المقاطع،
 *             ولكل مقطع ٤×uint16: x0,y0,x1,y1 بإحداثيات الصورة الأصلية (١٦٠٠×٢٤٩٨)
 * قبل كده كان JSON: ٦١٥٣ مفتاح و`lineSequence` بيعمل Regex لكل سطر — قاس الفيريفاير
 * ١٤.٧ ثانية تحليل. الثنائي ده بيتقرا في أقل من ٥٠ مللي.
 *
 * الصفحات اللي عدد علاماتها مااتطابقش مع عدد الآيات مسجّلة في uncovered.json
 * ومش موجودة هنا — معناها الصفحة تتفتح من غير تظليل، مش إننا نخمّن.
 */
object AyahBoxes {
    /**
     * فهرس ثابت الحجم في أول الملف: int32 عدد، وبعده لكل آية (key, offset, count).
     * بيتقرا كـIntArray واحد — مفيش أي object لكل آية، فمفيش تحليل أصلاً.
     */
    private var idx: IntArray? = null

    @Volatile
    private var buf: ByteBuffer? = null

    @Volatile
    var loaded = false
        private set

    /** بيتنادى أول ما الخريطة تخلص تحميل — عشان أي طلب تظليل كان مستني. */
    @Volatile
    var onLoaded: (() -> Unit)? = null

    @Volatile
    private var appCtx: Context? = null

    /** خلصت محاولة تحميل خريطة الصفحات (نجحت أو فشلت) — مش "لسه بتتحمّل". */
    @Volatile
    var byPageTried = false
        private set

    /** بيتنادى أول ما خريطة الصفحات تخلص — عشان نعيد رسم التغطية اللي كانت مستنية. */
    @Volatile
    var onByPage: (() -> Unit)? = null

    fun load(ctx: Context) {
        appCtx = ctx.applicationContext
        // خريطة الصفحات تتحمّل دايمًا، حتى لو الخريطة القديمة كانت متحمّلة قبل كده
        if (pgRects == null) loadByPage(ctx)
        if (loaded) return
        val t0 = System.currentTimeMillis()
        try {
            val tRead = System.currentTimeMillis()
            val bytes = ctx.assets.open("ayah_boxes.bin").use { it.readBytes() }
            val readMs = System.currentTimeMillis() - tRead
            val tParse = System.currentTimeMillis()
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val n = bb.int
            val arr = IntArray(n * 3)
            bb.asIntBuffer().get(arr)          // نسخة واحدة، بدون أي تحليل
            idx = arr
            buf = bb
            loaded = true
            // تحقق ذاتي في نسخ الفحص: كل مفتاح بالبحث الثنائي لازم يطابق مكانه في المسح الخطي
            try {
                val dbg = (ctx.applicationInfo.flags and
                    android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                if (dbg) {
                    var ok = 0
                    var bad = 0
                    for (i in 0 until n) {
                        if (findIndex(arr[i * 3]) == i) ok++ else bad++
                    }
                    Log.i("mushaf", "[mushaf] index verify ok=" + ok + " mismatch=" + bad +
                        " n=" + n + " file=" + bytes.size + " hdrEnd=" + (4 + n * 12))
                }
            } catch (t: Throwable) { }
            loadByPage(ctx)
            Log.i("mushaf", "[mushaf] ayah-boxes loaded n=" + n +
                " ms=" + (System.currentTimeMillis() - t0) +
                " readMs=" + readMs + " parseMs=" + (System.currentTimeMillis() - tParse) +
                " bytes=" + bytes.size)
            try { onLoaded?.invoke() } catch (t: Throwable) { }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] ayah-boxes failed", t)
        }
    }

    /** بحث ثنائي على المفاتيح المرتّبة (خطوة ٣ عناصر لكل مفتاح). */
    private fun findIndex(want: Int): Int {
        val arr = idx ?: return -1
        var lo = 0
        var hi = arr.size / 3 - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val k = arr[mid * 3]
            when {
                k < want -> lo = mid + 1
                k > want -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    /** مقاطع آية واحدة بس — بتتقري من البافر وقت الطلب. */
    fun get(surah: Int, ayah: Int): Array<RectF>? {
        if (!loaded) return null
        val arr = idx ?: return null
        val bb = buf ?: return null
        val m = findIndex(surah * 1000 + ayah)
        if (m < 0) return null
        val off = arr[m * 3 + 1]
        val ns = arr[m * 3 + 2]
        // مستطيلات ٢×٢ الوهمية بتتشال من العرض (زي ١٩:٩٧ اللي سايبها فاضية بالعمد)
        var out = 0
        val all = Array(ns) { i ->
            val p = off + 2 + i * 8
            val r = RectF(bb.getShort(p).toFloat(), bb.getShort(p + 2).toFloat(),
                bb.getShort(p + 4).toFloat(), bb.getShort(p + 6).toFloat())
            if (r.width() >= 8f && r.height() >= 8f) out++
            r
        }
        if (out == all.size) return all
        return all.filter { it.width() >= 8f && it.height() >= 8f }.toTypedArray()
    }

    // ---- خريطة الصفحات: كل مستطيل متسجّل تحت صفحته ----
    // الخريطة القديمة كانت بتربط كل آية بصفحة واحدة، فآخر سطر في الصفحة اللي
    // بعدها كان بيفضل من غير تلوين. الملف ده نفس المستطيلات مقسّمة على صفحاتها.
    private var pgRects: HashMap<Int, Array<RectF>>? = null
    private var pgKeys: HashMap<Int, IntArray>? = null

    private fun loadByPage(ctx: Context) {
        try {
            val t0 = System.currentTimeMillis()
            val bytes = ctx.assets.open("ayah_boxes_by_page.bin").use { it.readBytes() }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val np = bb.int
            var p = 4
            var total = 0
            val rm = HashMap<Int, Array<RectF>>(np * 2)
            val km = HashMap<Int, IntArray>(np * 2)
            for (i in 0 until np) {
                val pg = bb.getShort(p).toInt() and 0xFFFF
                val cnt = bb.getInt(p + 2)
                p += 6
                val rs = ArrayList<RectF>(cnt)
                val ks = ArrayList<Int>(cnt)
                for (j in 0 until cnt) {
                    val key = bb.getInt(p)
                    val x0 = (bb.getShort(p + 4).toInt() and 0xFFFF).toFloat()
                    val y0 = (bb.getShort(p + 6).toInt() and 0xFFFF).toFloat()
                    val x1 = (bb.getShort(p + 8).toInt() and 0xFFFF).toFloat()
                    val y1 = (bb.getShort(p + 10).toInt() and 0xFFFF).toFloat()
                    p += 12
                    if (x1 - x0 >= 8f && y1 - y0 >= 8f) { rs.add(RectF(x0, y0, x1, y1)); ks.add(key) }
                }
                rm[pg] = rs.toTypedArray()
                km[pg] = ks.toIntArray()
                total += rs.size
            }
            pgRects = rm
            pgKeys = km
            byPageTried = true
            Log.i("mushaf", "[mushaf] ayah-boxes by-page pages=" + np + " rects=" + total +
                " first=" + (rm.keys.minOrNull() ?: -1) + " last=" + (rm.keys.maxOrNull() ?: -1) +
                " p75=" + (rm[75]?.size ?: -1) + " p76=" + (rm[76]?.size ?: -1) +
                " ms=" + (System.currentTimeMillis() - t0) + " bytes=" + bytes.size)
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] ayah-boxes by-page failed: " + t)
            byPageTried = true
        }
        try { onByPage?.invoke() } catch (t: Throwable) { }
    }

    val byPage: Boolean get() = pgRects != null

    /** كل مستطيلات الصفحة (اللي عليها بس) — للرسم والتظليل. */
    fun pageRects(page: Int): Array<RectF>? {
        if (pgRects == null) appCtx?.let { loadByPage(it) }
        return pgRects?.get(page)
    }

    /** مفتاح الآية (سورة×١٠٠٠+آية) بتاع المستطيل رقم i على الصفحة دي، أو ٠. */
    fun pageKeyAt(page: Int, i: Int): Int {
        if (pgKeys == null) appCtx?.let { loadByPage(it) }
        val ks = pgKeys?.get(page) ?: return 0
        return if (i >= 0 && i < ks.size) ks[i] else 0
    }

    /** مستطيلات آية واحدة على صفحة واحدة — لو الخريطة الجديدة ناقصة يرجع للقديمة. */
    fun getOnPage(surah: Int, ayah: Int, page: Int): Array<RectF>? {
        val rm = pgRects ?: return get(surah, ayah)
        val rs = rm[page] ?: return null
        val ks = pgKeys?.get(page) ?: return null
        val want = surah * 1000 + ayah
        val out = ArrayList<RectF>(4)
        for (i in rs.indices) if (ks[i] == want) out.add(rs[i])
        return if (out.isEmpty()) null else out.toTypedArray()
    }

    fun count(): Int = (idx?.size ?: 0) / 3
}
