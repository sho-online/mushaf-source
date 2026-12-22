package com.mushaf.reader

import android.content.Context
import android.os.Process
import android.util.Log

/**
 * التفكيك الصوتي لكل آية (كلمة بكلمة) من `asr/quran_phonemes.txt`.
 *
 * موديل التسميع اللايف مخرجه أبجدية صوتية (٢٥١ رمز) مش حروف عربية، فالتقييم
 * لازم يقارن صوتيات بصوتيات.
 *
 * التصميم هنا مقصود: **مفيش بارسينج مسبق**. بنقرا الملف كله كنص واحد (١.٤ ميجا)
 * على خيط بأسوأ أولوية، وبنستخرج سطر الآية وقت الطلب بـindexOf. البارسينج الكامل
 * كان بياخد ٢٦ ثانية على إموليتور بكور واحد وبيجوّع الواجهة (ANR).
 */
object QuranPhonemes {

    private const val PATH = "asr/quran_phonemes.txt"

    @Volatile private var text: String? = null
    @Volatile private var loading = false
    @Volatile private var failed = false

    fun loading(): Boolean = loading
    fun failed(): Boolean = failed
    fun ready(): Boolean = text != null
    fun loadedCount(): Int = if (text != null) 6236 else 0

    /** تحميل نص الملف على خيط خلفي بأولوية منخفضة — مفيش أي شغل على الـmain thread. */
    fun load(ctx: Context) {
        synchronized(this) {
            if (text != null || loading || failed) return
            loading = true
        }
        Log.i("mushaf", "[mushaf] phonemes loading start path=" + PATH)
        Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val t0 = System.currentTimeMillis()
            var t: String? = null
            try {
                t = "\n" + ctx.assets.open(PATH).bufferedReader().use { it.readText() }
            } catch (e: Throwable) {
                Log.w("mushaf", "[mushaf] phonemes missing (no retry): " + e.javaClass.simpleName +
                    " " + e.message + " path=" + PATH)
            }
            synchronized(this) {
                if (t != null) text = t else failed = true
                loading = false
            }
            if (t != null) {
                Log.i("mushaf", "[mushaf] phonemes loaded bytes=" + t.length +
                    " ayat=6236 ms=" + (System.currentTimeMillis() - t0) + " path=" + PATH)
            }
        }.start()
    }

    /** كلمات الآيات من..إلى بالصيغة الصوتية، بالترتيب. */
    fun wordsOf(surah: Int, from: Int, to: Int): List<String> {
        val t = text ?: return emptyList()
        val out = ArrayList<String>()
        for (a in from..to) {
            val key = "\n" + surah + "|" + a + "|"
            val at = t.indexOf(key)
            if (at < 0) continue
            val start = at + key.length
            val end = t.indexOf('\n', start).let { if (it < 0) t.length else it }
            if (end > start) {
                val seg = t.substring(start, end)
                if (seg.isNotEmpty()) out.addAll(seg.split(' '))
            }
        }
        return out
    }
}
