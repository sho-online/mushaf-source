package com.mushaf.reader

import android.content.Context
import android.media.MediaPlayer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * تشغيل تلاوة آية من everyayah (آية بآية).
 *
 * بننزّل الملف الأول بمهلة محددة وبعدين نشغّله من الكاش — بدل ما نسلّم MediaPlayer
 * رابط نت مباشر: كده أي فشل بيبقى برسالة واضحة (رقم HTTP أو نوع الخطأ) بدل «مش قادر أوصل للنت».
 */
class AyaAudio(private val ctx: Context) {

    private var mp: MediaPlayer? = null

    @Volatile
    private var stopped = false

    private var segEndMs = -1
    private var segWatch: Thread? = null

    /** بيراقب مؤشر التشغيل ويوقف عند نهاية النصف المطلوب. */
    private fun startSegmentWatch() {
        segWatch = Thread {
            while (!stopped && segEndMs > 0) {
                try {
                    val p = mp ?: break
                    if (!p.isPlaying) { Thread.sleep(60); continue }
                    if (p.currentPosition >= segEndMs) {
                        try { p.pause() } catch (t: Throwable) { }
                        segEndMs = -1
                        if (!stopped) android.os.Handler(android.os.Looper.getMainLooper())
                            .post { segOnEnd?.invoke() }
                        break
                    }
                } catch (t: Throwable) {
                    break
                }
                Thread.sleep(60)
            }
        }.apply { start() }
    }

    private var segOnEnd: (() -> Unit)? = null

    fun stop() {
        stopped = true
        try { mp?.stop() } catch (t: Throwable) { }
        try { mp?.release() } catch (t: Throwable) { }
        mp = null
    }

    fun url(reciter: String, surah: Int, ayah: Int): String =
        "https://everyayah.com/data/" + reciter + "/" + num6(surah, ayah) + ".mp3"

    /** أرقام لاتينية دايمًا في اسم الملف/الرابط — لغة الجهاز العربية بتحوّلها لأرقام هندية. */
    private fun num6(surah: Int, ayah: Int): String =
        surah.toString().padStart(3, '0') + ayah.toString().padStart(3, '0')

    private fun cacheFile(reciter: String, surah: Int, ayah: Int): File {
        val dir = File(ctx.cacheDir, "ayat")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, reciter + "_" + num6(surah, ayah) + ".mp3")
    }

    /** بيرجّع null لو نجح، أو رسالة الخطأ. */
    private fun fetch(url: String, out: File): String? {
        var c: HttpURLConnection? = null
        try {
            var u = URL(url)
            var hops = 0
            while (true) {
                c = (u.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 12000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "mushaf-android")
                }
                val code = c.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = c.getHeaderField("Location") ?: return "السيرفر رد بتحويل من غير عنوان"
                    if (hops++ > 4) return "تحويلات كتير من السيرفر"
                    u = URL(loc)
                    continue
                }
                if (code != 200) return "السيرفر رد بكود " + code
                var total = 0L
                FileOutputStream(out).use { fos ->
                    c.inputStream.use { ins ->
                        val b = ByteArray(1 shl 14)
                        while (true) {
                            val n = ins.read(b)
                            if (n <= 0) break
                            fos.write(b, 0, n)
                            total += n
                        }
                    }
                }
                if (total < 2000L) return "الملف نزل فاضي (" + total + " بايت)"
                return null
            }
        } catch (t: Throwable) {
            android.util.Log.w("mushaf", "[mushaf] audio fetch failed", t)
            return "مش قادر أنزّل التلاوة"
        } finally {
            try { c?.disconnect() } catch (t: Throwable) { }
        }
    }

    /** مصادر بديلة: everyayah الأول، وبعده CDN تاني (مشغّلين في مصر بيحجبوا everyayah). */
    private fun sources(reciter: String, surah: Int, ayah: Int, globalAyah: Int): List<String> {
        val list = ArrayList<String>()
        list.add(url(reciter, surah, ayah))
        val cdn = if (reciter.startsWith("Husary")) "ar.husary" else "ar.abdulbasitmurattal"
        if (globalAyah > 0) {
            list.add("https://cdn.islamic.network/quran/audio/64/" + cdn + "/" + globalAyah + ".mp3")
        }
        return list
    }

    fun play(reciter: String, surah: Int, ayah: Int, globalAyah: Int,
             onEnd: () -> Unit, onError: (String) -> Unit, speed: Float = 1f,
             fromFrac: Float = 0f, toFrac: Float = 1f) {
        stop()
        stopped = false
        segOnEnd = onEnd
        Thread {
            val f = cacheFile(reciter, surah, ayah)
            if (!f.exists() || f.length() < 2000L) {
                var last = "مفيش مصدر متاح"
                for (u in sources(reciter, surah, ayah, globalAyah)) {
                    if (stopped) return@Thread
                    val err = fetch(u, f)
                    if (err == null) { last = ""; break }
                    last = err
                }
                if (last.isNotEmpty()) {
                    if (stopped) return@Thread
                    onError("مش قادر أنزّل التلاوة — " + last)
                    return@Thread
                }
            }
            if (stopped) return@Thread
            try {
                val m = MediaPlayer()
                mp = m
                m.setDataSource(f.absolutePath)
                m.setOnPreparedListener { p ->
                    if (stopped) return@setOnPreparedListener
                    fun applySpeed(pl: MediaPlayer) {
                        if (speed == 1f) return
                        if (android.os.Build.VERSION.SDK_INT < 23) {
                            android.util.Log.i("mushaf", "[mushaf] hifz speed fallback api<23")
                            return
                        }
                        try {
                            pl.playbackParams = pl.playbackParams.setSpeed(speed)
                            android.util.Log.i("mushaf", "[mushaf] hifz speed=" + speed +
                                " applied rate=" + pl.playbackParams.speed)
                        } catch (t: Throwable) {
                            android.util.Log.i("mushaf", "[mushaf] hifz speed fallback " +
                                t.javaClass.simpleName + " " + t.message)
                        }
                    }
                    applySpeed(p)
                    // نصف آية: بنحرّك المؤشر بنسبة الكلمات وبنقف عند حد النصف
                    if (fromFrac > 0.01f || toFrac < 0.99f) {
                        val dur = p.duration
                        val fromMs = (dur * fromFrac).toInt()
                        val toMs = (dur * toFrac).toInt()
                        android.util.Log.i("mushaf", "[mushaf] hifz audio segment dur=" + dur +
                            " fromMs=" + fromMs + " toMs=" + toMs +
                            " fromFrac=" + fromFrac + " toFrac=" + toFrac)
                        try { p.seekTo(fromMs) } catch (t: Throwable) { }
                        segEndMs = toMs
                    } else {
                        segEndMs = -1
                    }
                    p.start()
                    // بعض الأجهزة بترفض setPlaybackParams قبل start — بنعيد المحاولة بعده
                    try { p.setPlaybackParams(p.playbackParams.setSpeed(speed)) } catch (t: Throwable) { }
                }
                m.setOnCompletionListener { if (!stopped) onEnd() }
                if (segEndMs > 0) startSegmentWatch()
                m.setOnErrorListener { _, what, extra ->
                    if (!stopped) onError("التلاوة مش بتتقرأ (خطأ " + what + "/" + extra + ")")
                    true
                }
                m.prepare()
            } catch (t: Throwable) {
                android.util.Log.w("mushaf", "[mushaf] audio play failed", t)
                if (!stopped) onError("مش قادر أشغّل التلاوة. جرّب تاني.")
            }
        }.start()
    }
}
