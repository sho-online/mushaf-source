package com.mushaf.reader

import android.content.Context
import android.util.Log
import java.io.File
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig

/**
 * محرك التسميع اللايف: sherpa-onnx OnlineRecognizer على موديل zipformer2 CTC (Quran-Lab).
 *
 * الفرق عن المحرك القديم: مش بنستنى التسجيل يخلص. الصوت بيدخل على دفعات (~٠.٢ ثانية)
 * والموديل بيدي نص جزئي بعد كل دفعة، فالمستخدم بيشوف كلامه بيتحول وهو بيقرأ.
 *
 * المخرجات أبجدية صوتية (٢٥١ رمز) مش حروف عربية — التقييم بيتعمل على الصوتيات.
 */
object AsrLive {

    private const val MODEL = "asr/zipformer_p.int8.onnx"
    private const val TOKENS = "asr/zp-tokens.txt"

    private var rec: OnlineRecognizer? = null
    private var stream: OnlineStream? = null
    private var startedAt = 0L
    private var firstPartialMs = -1L
    private var updates = 0
    private var lastText = ""

    /** هل ملفات الموديل موجودة في الـassets؟ */
    fun available(ctx: Context): Boolean = try {
        ctx.assets.open(MODEL).use { it.read() } >= 0 && ctx.assets.open(TOKENS).use { true }
    } catch (t: Throwable) {
        false
    }

    /** تحميل الموديل. بيتنادى مرة واحدة، ويرجّع زمن التحميل بالملي ثانية. */
    @Synchronized
    fun load(ctx: Context): Long {
        rec?.let { return 0L }
        // تحميل الموديل تقيل (عشرات الثواني) — أولوية خلفية عشان الواجهة ماتتجوعش
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        catch (t: Throwable) { }
        val t0 = System.currentTimeMillis()
        val threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()))
        val cfg = OnlineRecognizerConfig(
            featConfig = FeatureConfig(16000, 80, 0.0f),
            modelConfig = OnlineModelConfig(
                zipformer2Ctc = OnlineZipformer2CtcModelConfig(model = MODEL),
                tokens = TOKENS,
                numThreads = threads,
                debug = false,
                provider = "cpu",
                modelType = "zipformer2"
            ),
            decodingMethod = "greedy_search",
            // مفيش endpoint: التسميع جلسة واحدة متصلة، والنص بيتراكم
            enableEndpoint = false
        )
        rec = OnlineRecognizer(ctx.assets, cfg)
        val ms = System.currentTimeMillis() - t0
        Log.i("mushaf", "[mushaf] asrlive load ms=" + ms + " model=" + MODEL + " threads=" + threads)
        return ms
    }

    /** آخر خطأ في تحميل المحرك — بتعرضه شاشة التسميع بدل ما تقع ساكتة. */
    var lastError: String = ""
        private set

    var isLoaded: Boolean = false
        private set

    /** بداية جلسة تسميع جديدة. */
    @Synchronized
    fun start(ctx: Context): Boolean {
        try {
            load(ctx)
            isLoaded = true
        } catch (t: Throwable) {
            lastError = (t.message ?: t.javaClass.simpleName)
            isLoaded = false
            Log.w("mushaf", "[mushaf] asrlive start failed: " + lastError, t)
            return false
        }
        try { stream?.release() } catch (t: Throwable) { }
        stream = rec?.createStream("")
        startedAt = System.currentTimeMillis()
        firstPartialMs = -1L
        updates = 0
        lastText = ""
        Log.i("mushaf", "[mushaf] asrlive start ok stream=" + (stream != null))
        return stream != null
    }

    /**
     * دفعة صوت جديدة (float في المدى -١..١، ١٦ كيلو هرتز، مونو).
     * بترجّع النص الجزئي الحالي، أو نفس النص القديم لو مفيش جديد.
     */
    @Synchronized
    fun feed(samples: FloatArray): String {
        val r = rec ?: return lastText
        val s = stream ?: return lastText
        if (samples.isEmpty()) return lastText
        try {
            s.acceptWaveform(samples, 16000)
            var guard = 0
            while (r.isReady(s) && guard < 64) { r.decode(s); guard++ }
            val txt = r.getResult(s).text.trim()
            if (txt != lastText) {
                lastText = txt
                updates++
                if (firstPartialMs < 0 && txt.isNotEmpty()) {
                    firstPartialMs = System.currentTimeMillis() - startedAt
                    Log.i("mushaf", "[mushaf] asrlive first partial ms=" + firstPartialMs)
                }
                Log.i("mushaf", "[mushaf] asrlive update n=" + updates +
                    " ms=" + (System.currentTimeMillis() - startedAt) +
                    " tokens=" + txt.split(" ").size)
            }
            return txt
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asrlive feed failed", t)
            return lastText
        }
    }

    /** نهاية الجلسة: بنكمّل أي صوت متبقي وبنرجّع النص النهائي. */
    @Synchronized
    fun finish(): String {
        val r = rec ?: return lastText
        val s = stream ?: return lastText
        return try {
            s.inputFinished()
            var guard = 0
            while (r.isReady(s) && guard < 256) { r.decode(s); guard++ }
            lastText = r.getResult(s).text.trim()
            Log.i("mushaf", "[mushaf] asrlive finish firstMs=" + firstPartialMs +
                " updates=" + updates + " totalMs=" + (System.currentTimeMillis() - startedAt) +
                " text=" + lastText)
            lastText
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asrlive finish failed", t)
            lastText
        } finally {
            try { s.release() } catch (t: Throwable) { }
            stream = null
        }
    }

    /** يفرّغ ملف WAV كامل بنفس محرك الستريمنج (دفعات ثانية) ويرجّع النص النهائي. */
    fun transcribeFile(ctx: Context, f: File): String {
        start(ctx)
        try {
            val all = readPcm(f)
            var off = 0
            val step = 16000 * 2
            while (off < all.size) {
                val end = Math.min(all.size, off + step)
                feed(pcm16ToFloat(all.copyOfRange(off, end)))
                off = end
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asrlive transcribeFile failed", t)
        }
        return finish()
    }

    /** PCM خام بعد هيدر الـWAV (٤٤ بايت). */
    private fun readPcm(f: File): ByteArray = try {
        java.io.RandomAccessFile(f, "r").use { raf ->
            val total = (raf.length() - 44).coerceAtLeast(0)
            val b = ByteArray(total.toInt())
            if (total > 0) { raf.seek(44); raf.readFully(b) }
            b
        }
    } catch (t: Throwable) { ByteArray(0) }

    fun firstPartialMs(): Long = firstPartialMs
    fun updateCount(): Int = updates

    /** تحويل PCM ١٦ بت (little endian) لـfloat في المدى -١..١. */
    fun pcm16ToFloat(pcm: ByteArray): FloatArray {
        val n = pcm.size / 2
        val out = FloatArray(n)
        var i = 0
        while (i < n) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val v = ((hi shl 8) or lo).toShort().toInt()
            out[i] = v / 32768.0f
            i++
        }
        return out
    }
}
