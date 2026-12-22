package com.mushaf.reader

import android.content.Context
import android.util.Log
import org.json.JSONArray

/**
 * أذكار الصباح والمساء — القسم بيتغذّى من assets/adhkar.json، فإضافة ذكر جديد
 * إدخال بيانات مش تعديل كود.
 * لكل ذكر: النص (أو رقم آية من المصحف نفسه) · البسملة/الاستعاذة · عدد التكرار ·
 * المرجع المختصر · السند الكامل · الفائدة · نسخة المساء لو الكتاب فرّق.
 */
object Adhkar {

    class Item(
        val id: Int,
        val period: String,      // morning | evening | both
        val title: String,
        val text: String,        // متن الذكر
        val prefix: String,      // سطر الاستعاذة/البسملة فوق المتن
        val textEvening: String, // نص المساء لو مختلف، فاضي = زي الصباح
        val count: Int,
        val source: String,
        val refShort: String,
        val benefit: String,
        val isQuran: Boolean,
        /** مواضع العبارات القرآنية جوه المتن (بدايات ونهايات بالحرف) — تتعرض بخط المصحف. */
        val quranSpans: List<IntArray> = emptyList()
    ) {
        /** نص الذكر حسب القسم: المساء بياخد نسخته لو موجودة. */
        fun textFor(period: String): String =
            if (period == "evening" && textEvening.isNotEmpty()) textEvening else text
    }

    private var cache: List<Item>? = null

    fun all(ctx: Context, data: QuranData): List<Item> {
        cache?.let { return it }
        val out = ArrayList<Item>()
        try {
            val raw = ctx.assets.open("adhkar.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                // النص: من المصحف لو فيه quran، وإلا نص مكتوب
                val q = o.optString("quran", "")
                var txt = o.optString("text", "")
                if (q.isNotEmpty()) {
                    // "2:255" أو "112:1-4" — الرسم من مصحفنا نفسه
                    val p = q.split(":")
                    val su = p.getOrNull(0)?.toIntOrNull() ?: 0
                    val rng = (p.getOrNull(1) ?: "").split("-")
                    val a1 = rng.getOrNull(0)?.toIntOrNull() ?: 0
                    val a2 = rng.getOrNull(1)?.toIntOrNull() ?: a1
                    val sb = StringBuilder()
                    if (su > 0 && a1 > 0) for (a in a1..a2) {
                        val t = data.ayahText(su, a)
                        if (t.isNotEmpty()) { if (sb.isNotEmpty()) sb.append(" "); sb.append(t) }
                    }
                    txt = sb.toString()
                    if (txt.isEmpty()) Log.w("mushaf", "[mushaf] adhkar quran missing " + q)
                }
                val spans = ArrayList<IntArray>()
                val sa = o.optJSONArray("quran_spans")
                if (sa != null) for (k in 0 until sa.length()) {
                    val pr = sa.optJSONArray(k) ?: continue
                    if (pr.length() >= 2) spans.add(intArrayOf(pr.optInt(0), pr.optInt(1)))
                }
                out.add(Item(
                    o.optInt("id", i + 1),
                    o.optString("period", "both"),
                    o.optString("title", ""),
                    txt,
                    o.optString("prefix", ""),
                    o.optString("text_evening", ""),
                    o.optInt("count", 1),
                    o.optString("source", ""),
                    o.optString("ref_short", ""),
                    o.optString("benefit", ""),
                    q.isNotEmpty(),
                    spans
                ))
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] adhkar load failed", t)
        }
        cache = out
        Log.i("mushaf", "[mushaf] adhkar loaded items=" + out.size)
        return out
    }

    /** عدّاد اليوم محفوظ: ذكر + فترة → كم مرة. بيبدأ من الأول مع كل يوم جديد. */
    fun loadCounts(ctx: Context, day: String): HashMap<Int, Int> {
        val m = HashMap<Int, Int>()
        try {
            val sp = ctx.getSharedPreferences("mushaf_adhkar", Context.MODE_PRIVATE)
            if (sp.getString("day", "") != day) return m
            val raw = sp.getString("counts", "") ?: return m
            if (raw.isEmpty()) return m
            for (p in raw.split(",")) {
                val kv = p.split(":")
                if (kv.size == 2) {
                    val k = kv[0].toIntOrNull() ?: continue
                    val v = kv[1].toIntOrNull() ?: continue
                    m[k] = v
                }
            }
        } catch (t: Throwable) { }
        return m
    }

    fun saveCounts(ctx: Context, day: String, m: HashMap<Int, Int>) {
        try {
            val sb = StringBuilder()
            for ((k, v) in m) { if (sb.isNotEmpty()) sb.append(","); sb.append(k).append(":").append(v) }
            ctx.getSharedPreferences("mushaf_adhkar", Context.MODE_PRIVATE).edit()
                .putString("day", day).putString("counts", sb.toString()).apply()
        } catch (t: Throwable) { }
    }
}
