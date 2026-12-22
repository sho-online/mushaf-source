package com.mushaf.reader

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * محرك التسميع الأساسي: quran-asr-tiny (Conformer-CTC، ١٨٫٨ ميجا int8، MIT).
 *
 * بيطلّع **كلمات عربية بمسافات** — وده اللي كان ناقص المحرك الصوتي القديم، لأن
 * التقييم في التطبيق كلمة بكلمة.
 *
 * مش ستريمنج: بنقطّع الصوت عند السكتات (٣٠٠ مللي) وبنعيد تفريغ المقطع الجاري
 * كل ~٠٫٧ ثانية عشان النص يظهر وهو بيقرأ.
 */
object AsrTiny {

    private const val MODEL = "asr/tiny/model.int8.onnx"
    private const val TOKENS = "asr/tiny/tokens.txt"

    private const val SR = 16000
    private const val FRAME_BYTES = 640            // ٢٠ مللي
    private const val GAP_FRAMES = 15              // ٣٠٠ مللي سكوت = نهاية مقطع
    private const val MIN_SEG = SR * 1200 / 1000   // ١٫٢ ثانية
    private const val MAX_SEG = SR * 10000 / 1000  // ١٠ ثواني
    private const val SILENCE_FLOOR = 200.0        // أدنى عتبة سكوت (مقياس ١٦ بت)
    private const val SILENCE_RATIO = 0.15         // العتبة = ١٥٪ من أعلى مستوى اتسمع
    private const val REDECODE_MS = 700

    private var rec: OfflineRecognizer? = null

    @Volatile var isLoaded = false
        private set
    @Volatile var lastError = ""
        private set

    private val lock = Any()
    private val pending = ByteArrayOutputStream()   // بايت لسه ماتقطّعش لفريمات
    private val cur = ByteArrayOutputStream()       // المقطع الجاري
    private val done = StringBuilder()
    private var partial = ""
    private var silRun = 0
    private var peak = 0.0
    private var sinceDecode = 0
    private var pool = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var busy = false

    fun available(ctx: Context): Boolean = try {
        ctx.assets.open(MODEL).use { it.read() >= 0 } && ctx.assets.open(TOKENS).use { true }
    } catch (t: Throwable) {
        false
    }

    @Synchronized
    fun load(ctx: Context): Long {
        rec?.let { return 0L }
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        catch (t: Throwable) { }
        val t0 = System.currentTimeMillis()
        val threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()))
        val cfg = OfflineRecognizerConfig(
            featConfig = FeatureConfig(16000, 80, 0.0f),
            modelConfig = OfflineModelConfig(
                zipformerCtc = OfflineZipformerCtcModelConfig(model = MODEL),
                tokens = TOKENS,
                numThreads = threads,
                debug = false,
                provider = "cpu",
                modelType = ""
            ),
            decodingMethod = "greedy_search"
        )
        val r = OfflineRecognizer(ctx.assets, cfg)
        rec = r
        isLoaded = true
        val ms = System.currentTimeMillis() - t0
        Log.i("mushaf", "[mushaf] asrtiny load ms=" + ms + " model=" + MODEL + " threads=" + threads)
        return ms
    }

    @Synchronized
    fun start(ctx: Context): Boolean {
        try {
            load(ctx)
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            isLoaded = false
            Log.w("mushaf", "[mushaf] asrtiny start failed: " + lastError, t)
            return false
        }
        synchronized(lock) {
            pending.reset(); cur.reset(); done.setLength(0); partial = ""
            silRun = 0; sinceDecode = 0; peak = 0.0
        }
        if (!running) {
            pool = Executors.newSingleThreadExecutor()
            running = true
        }
        lastError = ""
        Log.i("mushaf", "[mushaf] asrtiny start gap=" + (GAP_FRAMES * 20) + "ms min=" +
            (MIN_SEG * 1000 / SR) + "ms max=" + (MAX_SEG * 1000 / SR) + "ms redecode=" + REDECODE_MS + "ms")
        return true
    }

    /**
     * دفعة PCM (16-bit LE، 16kHz، mono). بترجّع النص التراكمي — نفس شكل AsrLive.feed
     * عشان الواجهة ماتتغيرش.
     */
    fun feed(pcm16le: ByteArray): String {
        if (!running) return ""
        val finals = ArrayList<ByteArray>(2)
        var text = ""
        synchronized(lock) {
            pending.write(pcm16le)
            val all = pending.toByteArray()
            pending.reset()
            var i = 0
            while (i + FRAME_BYTES <= all.size) {
                val f = all.copyOfRange(i, i + FRAME_BYTES)
                i += FRAME_BYTES
                cur.write(f)
                sinceDecode += 20
                val rv = rms(f)
                if (rv > peak) peak = rv
                if (rv < Math.max(SILENCE_FLOOR, SILENCE_RATIO * peak)) {
                    silRun++
                    if (silRun >= GAP_FRAMES && cur.size() >= MIN_SEG * 2) {
                        finals.add(cur.toByteArray()); cur.reset(); silRun = 0; sinceDecode = 0
                    }
                } else {
                    silRun = 0
                }
                if (cur.size() >= MAX_SEG * 2) {
                    finals.add(cur.toByteArray()); cur.reset(); silRun = 0; sinceDecode = 0
                }
            }
            if (i < all.size) pending.write(all, i, all.size - i)
            text = if (partial.isEmpty()) done.toString() else done.toString() + " " + partial
        }
        for (f in finals) submit(f, true)
        if (finals.isEmpty()) {
            val live: ByteArray?
            synchronized(lock) {
                live = if (sinceDecode >= REDECODE_MS && cur.size() >= SR / 2 * 2 && !busy) cur.toByteArray() else null
                if (live != null) sinceDecode = 0
            }
            live?.let { submit(it, false) }
        }
        return text
    }

    fun finish(): String {
        val tail: ByteArray?
        synchronized(lock) {
            tail = if (cur.size() >= SR / 2 * 2) cur.toByteArray() else null
            cur.reset(); pending.reset()
        }
        tail?.let { submit(it, true) }
        running = false
        val p = pool
        try { p.shutdown() } catch (t: Throwable) { }
        try { p.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS) } catch (t: Throwable) { }
        val out = synchronized(lock) { done.toString() }
        Log.i("mushaf", "[mushaf] asrtiny final chars=" + out.length + " words=" + WordMatch.words(out).size)
        return out
    }

    private fun submit(seg: ByteArray, isFinal: Boolean) {
        val p = pool
        try {
            if (isFinal) {
                p.execute { decode(seg, true) }
            } else {
                busy = true
                p.execute { decode(seg, false) }
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asrtiny submit failed", t)
        }
    }

    private fun decode(seg: ByteArray, isFinal: Boolean) {
        val r = rec ?: return
        val t0 = System.currentTimeMillis()
        try {
            val s = r.createStream()
            try {
                s.acceptWaveform(pcm16ToFloat(seg), SR)
                r.decode(s)
                val txt = r.getResult(s).text.trim()
                val ms = System.currentTimeMillis() - t0
                val dur = seg.size * 1000 / (SR * 2)
                if (isFinal) {
                    synchronized(lock) {
                        if (txt.isNotEmpty()) {
                            if (done.isNotEmpty()) done.append(' ')
                            done.append(txt)
                        }
                        partial = ""
                    }
                    Log.i("mushaf", "[mushaf] asrtiny seg=" + dur + "ms decode=" + ms + "ms text=" + txt)
                } else {
                    synchronized(lock) { partial = txt }
                    Log.i("mushaf", "[mushaf] asrtiny partial seg=" + dur + "ms decode=" + ms + "ms text=" + txt)
                }
            } finally {
                try { s.release() } catch (t: Throwable) { }
            }
        } catch (t: Throwable) {
            lastError = t.javaClass.simpleName + ": " + t.message
            Log.w("mushaf", "[mushaf] asrtiny decode failed " + lastError)
        } finally {
            if (!isFinal) busy = false
        }
    }

    /** تفريغ ملف كامل: بنجرّب الملف كله والمقاطع، ونختار اللي طابق كلمات أكتر. */
    fun transcribeFile(ctx: Context, f: File, expected: List<String>): String {
        try { load(ctx) } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            Log.w("mushaf", "[mushaf] asrtiny transcribeFile load failed", t)
            return ""
        }
        val pcm = readPcm(f)
        if (pcm.isEmpty()) return ""
        val whole = decodeOnce(pcm)
        val segs = splitSegments(pcm)
        val sb = StringBuilder()
        for (s in segs) {
            val t = decodeOnce(s)
            if (t.isNotEmpty()) { if (sb.isNotEmpty()) sb.append(' '); sb.append(t) }
        }
        val segText = sb.toString()
        val a = matchCount(expected, whole)
        val b = matchCount(expected, segText)
        Log.i("mushaf", "[mushaf] asrtiny file whole=" + a + " seg=" + b + " segs=" + segs.size +
            " chars=" + whole.length + "/" + segText.length)
        return if (b > a) segText else whole
    }

    private fun matchCount(expected: List<String>, hyp: String): Int {
        if (expected.isEmpty() || hyp.isEmpty()) return 0
        val st = WordMatch.alignStatus(expected, WordMatch.words(hyp))
        var n = 0
        for (v in st) if (v != 2) n++
        return n
    }

    private fun decodeOnce(pcm: ByteArray): String {
        val r = rec ?: return ""
        return try {
            val s = r.createStream()
            try {
                s.acceptWaveform(pcm16ToFloat(pcm), SR)
                r.decode(s)
                r.getResult(s).text.trim()
            } finally {
                try { s.release() } catch (t: Throwable) { }
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asrtiny decodeOnce failed", t)
            ""
        }
    }

    private fun splitSegments(pcm: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val seg = ByteArrayOutputStream()
        var sil = 0
        var i = 0
        var pk = 0.0
        var k = 0
        while (k + FRAME_BYTES <= pcm.size) {
            val rv = rms(pcm.copyOfRange(k, k + FRAME_BYTES))
            if (rv > pk) pk = rv
            k += FRAME_BYTES
        }
        val thr = Math.max(SILENCE_FLOOR, SILENCE_RATIO * pk)
        while (i + FRAME_BYTES <= pcm.size) {
            val f = pcm.copyOfRange(i, i + FRAME_BYTES)
            i += FRAME_BYTES
            seg.write(f)
            if (rms(f) < thr) {
                sil++
                if (sil >= GAP_FRAMES && seg.size() >= MIN_SEG * 2) {
                    out.add(seg.toByteArray()); seg.reset(); sil = 0
                }
            } else {
                sil = 0
            }
            if (seg.size() >= MAX_SEG * 2) { out.add(seg.toByteArray()); seg.reset(); sil = 0 }
        }
        if (seg.size() >= MIN_SEG * 2) out.add(seg.toByteArray())
        if (out.isEmpty() && pcm.isNotEmpty()) out.add(pcm)
        return out
    }

    private fun rms(frame: ByteArray): Double {
        val n = frame.size / 2
        if (n == 0) return 0.0
        var s = 0.0
        var i = 0
        while (i < n) {
            val lo = frame[2 * i].toInt() and 0xFF
            val hi = frame[2 * i + 1].toInt()
            val v = (hi shl 8) or lo
            s += v.toDouble() * v.toDouble()
            i++
        }
        return sqrt(s / n)
    }

    private fun pcm16ToFloat(pcm: ByteArray): FloatArray {
        val n = pcm.size / 2
        val out = FloatArray(n)
        var i = 0
        while (i < n) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            out[i] = (((hi shl 8) or lo).toShort().toInt()) / 32768.0f
            i++
        }
        return out
    }

    private fun readPcm(f: File): ByteArray = try {
        java.io.RandomAccessFile(f, "r").use { raf ->
            val total = (raf.length() - 44).coerceAtLeast(0)
            val b = ByteArray(total.toInt())
            if (total > 0) { raf.seek(44); raf.readFully(b) }
            b
        }
    } catch (t: Throwable) {
        ByteArray(0)
    }
}
