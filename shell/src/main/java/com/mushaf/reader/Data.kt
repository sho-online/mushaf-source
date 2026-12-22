package com.mushaf.reader

import android.content.Context
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** سورة واحدة: رقمها واسمها وأول صفحة فيها وعدد آياتها. */
data class SurahInfo(val n: Int, val name: String, val page: Int, val ayat: Int)

/** مقطع في صفحة: سورة + من آية + لآية. */
data class PageSeg(val surah: Int, val from: Int, val to: Int)

/**
 * بيانات المصحف المساعدة: فهرس السور، خريطة الآية ← الصفحة، التفسير والإعراب.
 * كلها من assets، وقراءتها على خيط خلفي عشان الشاشة ماتتعلقش.
 */
class QuranData(private val ctx: Context) {

    @Volatile private var surahs: List<SurahInfo>? = null

    @Volatile private var waqfMap: JSONObject? = null

    /** مواضع الوقف لكل آية (فهرس الكلمة اللي بعدها وقف) — من خريطة مشروع تنزيل. */
    fun waqfOf(surah: Int, ayah: Int): List<Int> {
        val m = waqfMap ?: try {
            val t = ctx.assets.open("waqf_positions.json").bufferedReader().use { it.readText() }
            JSONObject(t).also { waqfMap = it }
        } catch (e: Throwable) {
            android.util.Log.w("mushaf", "[mushaf] waqf map missing: " + e.javaClass.simpleName)
            waqfMap = JSONObject()
            waqfMap!!
        }
        val a = m.optJSONArray(surah.toString() + ":" + ayah) ?: return emptyList()
        val out = ArrayList<Int>(a.length())
        for (i in 0 until a.length()) out.add(a.optInt(i))
        return out
    }

    fun surahName(n: Int): String = surahList().firstOrNull { it.n == n }?.name ?: ""

    fun surahList(): List<SurahInfo> {
        surahs?.let { return it }
        val out = ArrayList<SurahInfo>()
        try {
            val text = ctx.assets.open("surah_pages.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(SurahInfo(o.getInt("n"), o.getString("name"), o.getInt("page"), o.getInt("ayat")))
            }
        } catch (t: Throwable) { }
        surahs = out
        return out
    }

    /**
     * صفحة الآية: من مستطيلات الآية نفسها (ayah_boxes_by_page).
     * مفيش خريطة تانية غير خريطة المستطيلات اللي بترسم.
     */
    fun pageOfAyah(surah: Int, ayah: Int): Int? {
        val want = surah * 1000 + ayah
        for (p in 2..PageStore.PAGE_COUNT) {
            val n = AyahBoxes.pageRects(p)?.size ?: continue
            for (i in 0 until n) if (AyahBoxes.pageKeyAt(p, i) == want) return p
        }
        return null
    }

    /** مقاطع الصفحة: إيه اللي عليها من سور وآيات. */
    fun segsOf(page: Int): List<PageSeg> {
        val n = AyahBoxes.pageRects(page)?.size ?: return emptyList()
        val keys = ArrayList<Int>()
        for (i in 0 until n) {
            val k = AyahBoxes.pageKeyAt(page, i)
            if (k > 0 && !keys.contains(k)) keys.add(k)
        }
        if (keys.isEmpty()) return emptyList()
        keys.sort()
        val out = ArrayList<PageSeg>()
        var i = 0
        while (i < keys.size) {
            val su = keys[i] / 1000
            val a1 = keys[i] % 1000
            var a2 = a1
            var j = i + 1
            while (j < keys.size && keys[j] / 1000 == su && keys[j] % 1000 == a2 + 1) {
                a2 = keys[j] % 1000
                j++
            }
            out.add(PageSeg(su, a1, a2))
            i = j
        }
        return out
    }

    private var quran: HashMap<String, String>? = null

    /** نص الآية من نص المصحف (سورة|آية|نص). */
    fun ayahText(surah: Int, ayah: Int): String {
        quran?.let { return it[surah.toString() + ":" + ayah] ?: "" }
        val m = HashMap<String, String>()
        try {
            ctx.assets.open("quran_uthmani.txt").bufferedReader().useLines { lines ->
                for (ln in lines) {
                    val a = ln.split('|')
                    if (a.size >= 3) m[a[0] + ":" + a[1]] = a[2]
                }
            }
        } catch (t: Throwable) { }
        quran = m
        // النص منقول زي ما هو من مصحف المدينة (نفس ترميز خط KFGQPC) — مفيش أي تحويل
        // ولا حذف علامات: التطويل والعلامات الصغيرة جزء من الرسم.
        return m[surah.toString() + ":" + ayah] ?: ""
    }

    /** نطاق أوسع بآية من كل ناحية للوحة التفسير/الإعراب لحد ما أرقام الآيات تتأكد. */
    fun segsWideOf(page: Int): List<PageSeg> {
        val base = segsOf(page)
        if (base.isEmpty()) return base
        val totals = surahList().associate { it.n to it.ayat }
        val out = ArrayList<PageSeg>()
        for (sg in base) {
            val tot = totals[sg.surah] ?: sg.to
            out.add(PageSeg(sg.surah, Math.max(1, sg.from - 1), Math.min(tot, sg.to + 1)))
        }
        return out
    }

    /**
     * رقم بثلاث خانات بأرقام لاتينية دايمًا. مش بنستخدم String.format لأن
     * لغة الجهاز العربية بتحوّل الأرقام لأرقام هندية (٢ بدل 2) واسم الملف يبوظ.
     */
    private fun pad3(n: Int): String = n.toString().padStart(3, '0')

    fun tafsirOf(surah: Int): JSONArray? = try {
        val text = ctx.assets.open("tafsir/" + pad3(surah) + ".json")
            .bufferedReader().use { it.readText() }
        JSONArray(text)
    } catch (t: Throwable) {
        android.util.Log.w("mushaf", "[mushaf] tafsir load failed surah=" + surah, t)
        null
    }

    /**
     * نص التفسير للآية. الفهرس ٠ في الملف عنوان السورة («تسمية السورة»)،
     * وبعده الآية ٢ عند الفهرس ١ — يعني فهرس الآية = رقمها − ١، والآية ١ مالهاش مدخل.
     */
    /** تعريف السورة: الخانة ٠ في ملف التفسير («تسمية السورة • …»). */
    fun surahIntro(surah: Int): String {
        val t = tafsirOf(surah) ?: return ""
        if (t.length() == 0) return ""
        return t.optString(0).trim()
    }

    /** ملفات التفسير/الإعراب الجديدة: خريطة «سورة:آية» — قابلة للاستبدال من غير كود */
    private var tafsirClean: org.json.JSONObject? = null
    private var irabClean: org.json.JSONObject? = null

    private fun cleanMap(kind: String): org.json.JSONObject? {
        if (kind == "tafsir") tafsirClean?.let { return it } else irabClean?.let { return it }
        val name = if (kind == "tafsir") "tafsir_v2.json" else "irab_v2.json"
        return try {
            val o = org.json.JSONObject(ctx.assets.open(name).bufferedReader().use { it.readText() })
            if (kind == "tafsir") tafsirClean = o else irabClean = o
            o
        } catch (t: Throwable) {
            android.util.Log.w("mushaf", "[mushaf] clean map missing " + name + " " + t.javaClass.simpleName)
            null
        }
    }

    /** التفسير من الملف الجديد، وإلا من الملف القديم */
    fun tafsirText(surah: Int, ayah: Int): String {
        cleanMap("tafsir")?.let { return it.optString(surah.toString() + ":" + ayah, "").trim() }
        val t = tafsirOf(surah) ?: return ""
        val i = ayah - 1
        if (i < 1 || i >= t.length()) return ""
        return t.optString(i).trim()
    }

    /** كاش صغير (٣ سور) للفهرس الجاهز — عشان فتح الإعراب مايعيدش قراءة الملف كل مرة. */
    private val irabIndex = object : LinkedHashMap<Int, HashMap<Int, String>>(4, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, HashMap<Int, String>>) = size > 3
    }
    private val preloading = java.util.Collections.synchronizedSet(HashSet<Int>())

    /** يجهّز تفسير وإعراب السورة في الخلفية قبل ما المستخدم يطلبهم. */
    fun preload(surah: Int) {
        if (surah < 1 || surah > 114) return
        if (irabIndex.containsKey(surah)) return
        if (!preloading.add(surah)) return
        Thread {
            val t0 = System.currentTimeMillis()
            try {
                irabText(surah, 1)
                tafsirText(surah, 2)
            } catch (t: Throwable) {
                android.util.Log.w("mushaf", "[mushaf] preload failed surah=" + surah, t)
            } finally {
                preloading.remove(surah)
            }
            android.util.Log.i("mushaf", "[mushaf] preload done surah=" + surah +
                " ms=" + (System.currentTimeMillis() - t0))
        }.start()
    }

    /**
     * نص الإعراب للآية. مفاتيح ملف ابن النحاس فيها تكرار وإزاحة، فبنعتمد على
     * العنوان الجوه الداخلي «[سورة … : آية ٢٦٥]» مش على المفتاح.
     */
    fun irabText(surah: Int, ayah: Int): String {
        // مصدر واحد بس: irab_v2.json. المسار القديم (assets/irab/NNN.json) اتشال
        // هو والمجلد (١٧ ميجا) — لو الملف الجديد مش موجود النتيجة «غير متاح» مش بيانات قديمة.
        cleanMap("irab")?.let { return it.optString(surah.toString() + ":" + ayah, "").trim() }
        return ""
    }

    private fun headerAyah(t: String): Int? {
        // العنوان الجوه بيبدأ بـ«[سورة … : آية ٢٦٥]». لازم يكون في أول النص، مش أي
        // كلمة «آية» في وسط الشرح — ده اللي كان بيحطّ مداخل تحت أرقام غلط.
        val head = t.trimStart()
        if (!head.startsWith("[")) return null
        val i = head.indexOf("آية")
        if (i < 0 || i > 80) return null
        val tail = head.substring(i + 3).take(24)
        val d = StringBuilder()
        for (c in tail) {
            if (c in '٠'..'٩') d.append(c) else if (d.isNotEmpty()) break
        }
        if (d.isEmpty()) return null
        var n = 0
        for (c in d) n = n * 10 + (c - '٠')
        return if (n in 1..300) n else null
    }

}
