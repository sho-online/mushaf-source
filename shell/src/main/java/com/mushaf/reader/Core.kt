package com.mushaf.reader

import com.mushaf.reader.core.MushafCore
import org.json.JSONObject

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * الجسر الكوتلن للكور الراست (mushaf-core).
 * مفيش أي منطق مصحف هنا: بس تحميل المكتبة، فك ملفات الداتا مرة واحدة،
 * وتمرير الطلبات لـhandle_api.
 */
object Core {
    /** ملفات الداتا الصغيرة اللي الكور بيقراها (~٧ ميجا). صور الصفحات تفضل في الـAPK. */
    private val DATA_FILES = arrayOf(
        "quran_uthmani.txt", "surah_pages.json",
        "ayah_boxes.bin", "ayah_boxes_by_page.bin",
        "irab_v2.json", "tafsir_v2.json", "stories.json", "adhkar.json",
        "waqf_positions.json", "uncovered.json", "audio_series.json"
    )
    private const val DATA_DIR = "core-data"

    @Volatile private var handle: Long = 0
    @Volatile var ready = false
        private set
    @Volatile var lastError: String? = null
        private set

    /** بيتنادى من onCreate — التحميل والفك في الخلفية عشان الواجهة تفتح فورًا. */
    fun start(ctx: Context) {
        if (ready || handle != 0L) return
        Thread {
            try {
                System.loadLibrary("mushaf_core_jni")
                val dir = File(ctx.filesDir, DATA_DIR)
                if (!dir.exists()) dir.mkdirs()
                for (name in DATA_FILES) {
                    val out = File(dir, name)
                    if (out.exists() && out.length() > 0) continue
                    val src = try { ctx.assets.open(name) } catch (t: Throwable) { continue }
                    src.use { ins ->
                        FileOutputStream(out).use { os ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                val n = ins.read(buf)
                                if (n <= 0) break
                                os.write(buf, 0, n)
                            }
                        }
                    }
                }
                // tafsir/ مجلد كامل: بيتفك مرة واحدة لو مش موجود
                val taf = File(dir, "tafsir")
                if (!taf.exists()) {
                    taf.mkdirs()
                    ctx.assets.list("tafsir")?.forEach { name ->
                        val out = File(taf, name)
                        if (out.exists() && out.length() > 0) return@forEach
                        try {
                            ctx.assets.open("tafsir/$name").use { ins ->
                                FileOutputStream(out).use { os ->
                                    val buf = ByteArray(1 shl 16)
                                    while (true) {
                                        val n = ins.read(buf)
                                        if (n <= 0) break
                                        os.write(buf, 0, n)
                                    }
                                }
                            }
                        } catch (t: Throwable) { }
                    }
                }
                val h = MushafCore.open(dir.absolutePath)
                if (h != 0L) {
                    handle = h
                    ready = true
                } else {
                    lastError = "open failed: " + dir.absolutePath
                }
            } catch (t: Throwable) {
                lastError = t.javaClass.simpleName + ": " + t.message
            }
        }.start()
    }

    /**
     * نداء واحد للكور. بيرجّع جسم الرد (JSON) أو null لو الكور لسه مش جاهز.
     * مثال: call("GET", "/api/page/75", "")
     */
    /**
     * نداء واحد للكور. بيرجّع JSON الرد زي ما هو، أو {"status":N,"error":"..."} للفشل.
     * مثال: call("GET", "/api/page/75")
     */
    fun call(method: String, path: String, body: String = ""): String? {
        val h = handle
        if (h == 0L) return null
        return try {
            MushafCore.call(h, method, path, body)
        } catch (t: Throwable) {
            lastError = t.javaClass.simpleName + ": " + t.message
            null
        }
    }


    /** أرقام المواقيت الخام (٦ قيم بالساعات العشرية) من الكور. */
    fun rawTimes(lat: Double, lon: Double, tzHours: Double, y: Int, m: Int, d: Int,
                 fajrAngle: Double, ishaAngle: Double, ishaMinutes: Int): DoubleArray {
        val q = "?lat=$lat&lon=$lon&tz=$tzHours&y=$y&m=$m&d=$d" +
                "&fajr=$fajrAngle&isha=$ishaAngle&ishaMin=$ishaMinutes"
        val body = call("GET", "/api/prayers/raw" + q) ?: return DoubleArray(6) { Double.NaN }
        return try {
            val a = JSONObject(body).getJSONArray("raw")
            DoubleArray(a.length()) { a.getDouble(it) }
        } catch (t: Throwable) { DoubleArray(6) { Double.NaN } }
    }


    /** مواقيت الإمساكية السبعة (ساعات عشرية) من الكور. */
    fun imsakiyaTimes(lat: Double, lon: Double, tzHours: Double, y: Int, m: Int, d: Int,
                      fajrAngle: Double, ishaAngle: Double, ishaMinutes: Int, offMin: Int): DoubleArray {
        val q = "?lat=$lat&lon=$lon&tz=$tzHours&y=$y&m=$m&d=$d" +
                "&fajr=$fajrAngle&isha=$ishaAngle&ishaMin=$ishaMinutes&off=$offMin"
        val body = call("GET", "/api/imsakiya/raw" + q) ?: return DoubleArray(7) { Double.NaN }
        return try {
            val a = JSONObject(body).getJSONArray("raw")
            DoubleArray(a.length()) { a.getDouble(it) }
        } catch (t: Throwable) { DoubleArray(7) { Double.NaN } }
    }

    /** ميلادي → هجري (أم القرى) من الكور. */
    fun toHijri(y: Int, m: Int, d: Int): Triple<Int, Int, Int> {
        val body = call("GET", "/api/hijri?y=$y&m=$m&d=$d") ?: return Triple(0, 0, 0)
        return try {
            val o = JSONObject(body)
            Triple(o.getInt("hy"), o.getInt("hm"), o.getInt("hd"))
        } catch (t: Throwable) { Triple(0, 0, 0) }
    }

    /** هجري → ميلادي (أم القرى) من الكور. */
    fun toGregorian(hy: Int, hm: Int, hd: Int): Triple<Int, Int, Int> {
        val body = call("GET", "/api/hijri/to-greg?hy=$hy&hm=$hm&hd=$hd") ?: return Triple(0, 0, 0)
        return try {
            val o = JSONObject(body)
            Triple(o.getInt("y"), o.getInt("m"), o.getInt("d"))
        } catch (t: Throwable) { Triple(0, 0, 0) }
    }

    /** عدد أيام الشهر الهجري من الكور. */
    fun hijriDaysInMonth(hy: Int, hm: Int): Int {
        val body = call("GET", "/api/hijri/to-greg?hy=$hy&hm=$hm&hd=1") ?: return 0
        return try { JSONObject(body).getInt("days_in_month") } catch (t: Throwable) { 0 }
    }

    fun version(): String? = try {
        if (handle == 0L) null else MushafCore.version()
    } catch (t: Throwable) { null }
}
