package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig
import com.k2fsa.sherpa.onnx.WaveReader
import java.io.File
import java.io.RandomAccessFile

/**
 * تسجيل صوت المستخدم PCM 16kHz مونو في ملف wav.
 * محرك التعرّف بيقرا wav بس، فمش بنسجّل m4a زي الأول.
 */
/**
 * تحويل معدل العينة لمعدل المحرك (١٦٠٠٠) بفلتر low-pass ضد الـaliasing.
 * الأجهزة كتير بترجع ٤٤١٠٠/٤٨٠٠٠ حتى لو طلبت ١٦٠٠٠، ولو الصوت اتغذّى للمحرك
 * بمعدل غلط بيطلع رغي مش كلام.
 */
class PcmResampler(private val inRate: Int, private val outRate: Int = 16000) {
    val passthrough = inRate == outRate
    private val step = inRate.toDouble() / outRate.toDouble()
    // فلتر FIR نافذة Hamming، قطع عند ٧ ك.ه (تحت نصف ١٦٠٠٠)
    private val taps: FloatArray = if (passthrough) FloatArray(0) else {
        val n = 63
        val fc = 7000.0 / inRate
        val h = FloatArray(n)
        var sum = 0.0
        val m = (n - 1) / 2.0
        for (i in 0 until n) {
            val x = i - m
            val sinc = if (Math.abs(x) < 1e-9) 2 * fc else Math.sin(2 * Math.PI * fc * x) / (Math.PI * x)
            val w = 0.54 - 0.46 * Math.cos(2 * Math.PI * i / (n - 1))
            h[i] = (sinc * w).toFloat()
            sum += h[i]
        }
        for (i in 0 until n) h[i] = (h[i] / sum).toFloat()
        h
    }
    private val hist = FloatArray(if (passthrough) 0 else taps.size)
    private var pos = 0.0          // موضع القراءة التالي بالمعدل الأصلي
    private val out = ArrayList<Float>(4096)

    /** يدخل PCM16 ويطلع PCM16 بمعدل ١٦٠٠٠ (بايتات little-endian). */
    fun process(pcm: ByteArray, n: Int): ByteArray {
        if (passthrough) return pcm.copyOf(n)
        val cnt = n / 2
        // ١) فلترة: hist = آخر taps-1 عينة
        val filt = FloatArray(cnt)
        val t = taps.size
        for (i in 0 until cnt) {
            val v = (((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xFF)).toShort()).toInt() / 32768.0f
            var acc = 0f
            for (k in 0 until t - 1) acc += taps[k] * hist[k + 1]
            for (k in 0 until t - 1) hist[k] = hist[k + 1]
            hist[t - 1] = v
            acc += taps[t - 1] * v
            filt[i] = acc
        }
        // ٢) إعادة معايرة: ناخد عينات عند مواضع ١٦٠٠٠
        out.clear()
        var p = pos
        while (p < cnt - 1) {
            val i0 = p.toInt()
            val fr = (p - i0).toFloat()
            out.add(filt[i0] * (1f - fr) + filt[i0 + 1] * fr)
            p += step
        }
        pos = p - cnt          // نكمل من نفس الموضع في الشريحة الجاية
        if (pos < 0) pos = 0.0
        val res = ByteArray(out.size * 2)
        for (i in out.indices) {
            val v = Math.max(-32768, Math.min(32767, (out[i] * 32767f).toInt()))
            res[2 * i] = (v and 0xFF).toByte()
            res[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return res
    }
}

class PcmRecorder(private val file: File) {
    private val rate = 16000
    private var rec: AudioRecord? = null
    private var th: Thread? = null

    @Volatile
    private var on = false
    private var dataBytes = 0
    private var inRate = 16000
    private var rs: PcmResampler? = null

    fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (min <= 0) return false
        val buf = Math.max(min * 2, rate * 2)
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, buf
            )
        } catch (t: Throwable) {
            return false
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            try { r.release() } catch (t: Throwable) { }
            return false
        }
        val raf = try {
            RandomAccessFile(file, "rw").also {
                it.setLength(0)
                it.write(ByteArray(44))   // هيدر مؤقت، بيتكتب صح في الآخر
            }
        } catch (t: Throwable) {
            try { r.release() } catch (e: Throwable) { }
            return false
        }
        // الجهاز مش دايمًا بيحترم ١٦٠٠٠ — لازم نتأكد من المعدل الحقيقي
        val realRate = try { r.sampleRate } catch (t: Throwable) { rate }
        inRate = if (realRate > 0) realRate else rate
        rs = PcmResampler(inRate)
        android.util.Log.i("mushaf", "[mushaf] pcm recorder asked=" + rate +
            " actual=" + realRate + " ch=" + (try { r.channelCount } catch (t: Throwable) { -1 }))
        dataBytes = 0
        rec = r
        on = true
        try { r.startRecording() } catch (t: Throwable) {
            on = false
            try { r.release() } catch (e: Throwable) { }
            try { raf.close() } catch (e: Throwable) { }
            return false
        }
        th = Thread {
            val b = ByteArray(4096)
            var started = false
            var skipped = 0
            val preroll = java.util.ArrayDeque<ByteArray>()
            try {
                while (on) {
                    val n = r.read(b, 0, b.size)
                    if (n <= 0) continue
                    // تحويل لمعدل المحرك (١٦٠٠٠) لو الجهاز رجّع معدل تاني
                    val conv = rs?.process(b, n) ?: b.copyOf(n)
                    val chunk = conv
                    val cn = chunk.size
                    if (!started) {
                        // بوابة ضوضاء: بنسيب الصمت/الهوا قبل ما الكلام يبدأ، وبنحتفظ بشوية قبل الكلام
                        if (rms16(chunk) >= 420) {
                            started = true
                            for (p in preroll) { raf.write(p); dataBytes += p.size }
                            preroll.clear()
                            raf.write(chunk); dataBytes += cn
                        } else {
                            skipped++
                            preroll.addLast(chunk)
                            if (preroll.size > 12) preroll.removeFirst()
                        }
                    } else {
                        raf.write(chunk, 0, cn)
                        dataBytes += cn
                    }
                }
                if (started) {
                    // ٥٠٠ مللي صمت في الآخر: آخر كلمة ما تتقصّش
                    val sil = ByteArray(rate)   // ١٦٠٠٠ بايت = ٠٫٥ ثانية 16-bit mono
                    raf.write(sil); dataBytes += sil.size
                }
                android.util.Log.i("mushaf", "[mushaf] pcm gate started=" + started +
                    " skippedChunks=" + skipped + " bytes=" + dataBytes)
            } catch (t: Throwable) {
            }
            try { raf.close() } catch (t: Throwable) { }
        }
        th?.start()
        return true
    }

    fun stop() {
        on = false
        try { rec?.stop() } catch (t: Throwable) { }
        try { rec?.release() } catch (t: Throwable) { }
        rec = null
        try { th?.join(1500) } catch (t: Throwable) { }
        th = null
        writeHeader()
    }

    /** متوسط مستوى العينة (RMS) لـ4096 بايت 16-bit mono. */
    private fun rms16(b: ByteArray): Double {
        var sum = 0.0
        var i = 0
        while (i + 1 < b.size) {
            val v = ((b[i].toInt() and 0xFF) or (b[i + 1].toInt() shl 8)).toShort().toInt()
            sum += (v.toDouble() * v)
            i += 2
        }
        val n = (b.size / 2).coerceAtLeast(1)
        return Math.sqrt(sum / n)
    }

    fun seconds(): Int = dataBytes / (rate * 2)

    private fun writeHeader() {
        try {
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0)
                raf.write("RIFF".toByteArray())
                raf.write(le32(36 + dataBytes))
                raf.write("WAVEfmt ".toByteArray())
                raf.write(le32(16))
                raf.write(le16(1))
                raf.write(le16(1))
                raf.write(le32(rate))
                raf.write(le32(rate * 2))
                raf.write(le16(2))
                raf.write(le16(16))
                raf.write("data".toByteArray())
                raf.write(le32(dataBytes))
            }
        } catch (t: Throwable) {
        }
    }

    private fun le32(v: Int) = byteArrayOf(
        (v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(),
        ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte()
    )

    private fun le16(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())
}

/** بيشغّل ملف wav مسجّل بـPCM خام عن طريق AudioTrack — مش MediaPlayer. */
object WavPlayer {
    fun play(file: File, onDone: () -> Unit) {
        Thread {
            try {
                val bytes = file.readBytes()
                if (bytes.size <= 44) { onDone(); return@Thread }
                val pcm = bytes.copyOfRange(44, bytes.size)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(16000)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(pcm.size, 4096))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                val ms = pcm.size * 1000L / 32000L
                Thread.sleep(ms + 200)
                try { track.stop() } catch (t: Throwable) { }
                try { track.release() } catch (t: Throwable) { }
            } catch (t: Throwable) {
            }
            onDone()
        }.start()
    }
}

/** محرك التعرّف على الكلام — sherpa-onnx + موديل قرآن مخصص. */
object Asr {
    private var engine: OfflineRecognizer? = null

    @Synchronized
    fun engine(ctx: Context): OfflineRecognizer {
        engine?.let { return it }
        val threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()))
        // quran-asr-small (Conformer-CTC، ٣٦ ميجا int8) — أدق من tiny وwhisper base في قياس Quran-Lab
        val r = try {
            val cfgS = OfflineRecognizerConfig(
                featConfig = FeatureConfig(16000, 80, 0.0f),
                modelConfig = OfflineModelConfig(
                    zipformerCtc = OfflineZipformerCtcModelConfig(model = "asr/small.int8.onnx"),
                    tokens = "asr/small-tokens.txt",
                    numThreads = threads,
                    debug = false,
                    provider = "cpu",
                    modelType = ""
                ),
                decodingMethod = "greedy_search"
            )
            val m = OfflineRecognizer(ctx.assets, cfgS)
            android.util.Log.i("mushaf", "[mushaf] asr model=quran-asr-small int8")
            m
        } catch (t: Throwable) {
            android.util.Log.w("mushaf", "[mushaf] asr small failed, fallback tiny", t)
            val cfg = OfflineRecognizerConfig(
                featConfig = FeatureConfig(16000, 80, 0.0f),
                modelConfig = OfflineModelConfig(
                    zipformerCtc = OfflineZipformerCtcModelConfig(model = "asr/model.int8.onnx"),
                    tokens = "asr/tokens.txt",
                    numThreads = threads,
                    debug = false,
                    provider = "cpu",
                    modelType = ""
                ),
                decodingMethod = "greedy_search"
            )
            OfflineRecognizer(ctx.assets, cfg)
        }
        engine = r
        return r
    }

    /** بيرجّع نص اللي اتسمع، وكلمات مفصولة بمسافة. */
    fun transcribe(ctx: Context, wav: File): String {
        val e = engine(ctx)
        val wave = WaveReader.readWave(wav.absolutePath)
        val s = e.createStream()
        try {
            s.acceptWaveform(wave.samples, wave.sampleRate)
            e.decode(s)
            return e.getResult(s).text.trim()
        } finally {
            try { s.release() } catch (t: Throwable) { }
        }
    }
}

/** مقارنة كلمة بكلمة بين اللي مكتوب في الآية واللي اتسمع. */
object WordMatch {

    /** تشكيل وعلامات الوقف بتتشال، والحروف اللي بتتكتب بأشكال مختلفة بتتوحّد. */
    fun norm(w: String): String {
        val sb = StringBuilder()
        for (ch in w) {
            val c = ch.code
            when {
                c in 0x064B..0x065F -> { }                 // تشكيل
                c == 0x0670 -> { }                          // ألف خنجرية
                c in 0x06D6..0x06ED -> { }                  // علامات وقف
                c == 0x0640 -> { }                          // تطويل
                c == 0x0621 -> { }                          // همزة مفردة
                c == 0x0623 || c == 0x0625 || c == 0x0622 || c == 0x0671 -> sb.append('ا')
                c == 0x0649 -> sb.append('ي')
                c == 0x0626 -> sb.append('ي')
                c == 0x0624 -> sb.append('و')
                c == 0x0629 -> sb.append('ه')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** تشابه الكلمتين: متطابقتين بعد التطبيع، أو فرق حرف واحد في كلمة ٤ حروف أو أكتر. */
    fun similar(a: String, b: String): Boolean {
        val x = norm(a)
        val y = norm(b)
        if (x == y) return true
        if (x.isEmpty() || y.isEmpty()) return false
        if (Math.abs(x.length - y.length) > 1) return false
        if (Math.min(x.length, y.length) < 4) return false
        var i = 0
        var j = 0
        var diff = 0
        while (i < x.length && j < y.length) {
            if (x[i] == y[j]) { i++; j++; continue }
            diff++
            if (diff > 1) return false
            if (x.length > y.length) i++ else if (y.length > x.length) j++ else { i++; j++ }
        }
        diff += (x.length - i) + (y.length - j)
        return diff <= 1
    }

    /** البسملة في أول الآية ١ مش جزء من التسميع — بتتشال قبل المقارنة. */
    fun stripBasmala(ws: List<String>): List<String> {
        if (ws.size >= 4) {
            val n = ws.take(4).map { norm(it) }
            if (n[0] == "بسم" && n[1] == "الله" && n[2] == "الرحمن" && n[3] == "الرحيم") return ws.drop(4)
        }
        return ws
    }

    fun words(text: String): List<String> =
        text.split(' ', '\n', '\u00A0').filter { it.isNotBlank() }

    /**
     * محاذاة اللي مكتوب مع اللي اتسمع (Levenshtein على الكلمات).
     * بيرجّع boolean لكل كلمة مكتوبة: true = مش متطابقة (ناقصة أو متبدّلة).
     */

    // ============ محاذاة صوتية: مطابقة/قريبة/غلط لكل كلمة في الآية ============

    /** فئة صوتية للحرف: الحروف المتقاربة نطقًا بتاخد نفس الرقم. */
    private fun ph(c: Char): Int = when (c) {
        in "سصثش" -> 1
        in "تط" -> 2
        in "ذزظ" -> 3
        in "حهخ" -> 4
        in "قك" -> 5
        in "عغ" -> 6
        in "لرن" -> 7
        in "بم" -> 8
        in "جش" -> 9
        else -> c.code
    }

    /** مسافة حرفية بوزن صوتي (٠ = نفس الحرف، ٠٫٤ = قريب صوتيًا، ١ = مختلف). */
    fun charCost(a: String, b: String): Double {
        val n = a.length
        val m = b.length
        if (n == 0) return m.toDouble()
        if (m == 0) return n.toDouble()
        var prev = DoubleArray(m + 1) { it.toDouble() }
        var cur = DoubleArray(m + 1)
        for (i in 1..n) {
            cur[0] = i.toDouble()
            for (j in 1..m) {
                val sub = prev[j - 1] + (if (a[i - 1] == b[j - 1]) 0.0
                    else if (ph(a[i - 1]) == ph(b[j - 1])) 0.4 else 1.0)
                cur[j] = Math.min(sub, Math.min(prev[j] + 1.0, cur[j - 1] + 1.0))
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[m]
    }


    /** نفس المحاذاة بس بترجّع حالة كل كلمة **مسموعة** عشان التلوين اللايف. */
    fun alignHeard(expected: List<String>, heard: List<String>): IntArray {
        val n = expected.size
        val m = heard.size
        val out = IntArray(m) { 2 }
        if (n == 0 || m == 0) return out
        val a = expected.map { norm(it) }
        val b = heard.map { norm(it) }
        val sub = Array(n) { i -> DoubleArray(m) { j ->
            val c = charCost(a[i], b[j])
            Math.min(1.0, c / Math.max(1, Math.max(a[i].length, b[j].length)))
        } }
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 0..n) d[i][0] = i.toDouble()
        for (j in 0..m) d[0][j] = j.toDouble()
        for (i in 1..n) for (j in 1..m) {
            d[i][j] = Math.min(d[i - 1][j - 1] + sub[i - 1][j - 1],
                Math.min(d[i - 1][j] + 1.0, d[i][j - 1] + 1.0))
        }
        var i = n
        var j = m
        while (j > 0) {
            if (i == 0) { out[j - 1] = 2; j--; continue }
            val s0 = sub[i - 1][j - 1]
            if (Math.abs(d[i][j] - (d[i - 1][j - 1] + s0)) < 1e-9) {
                out[j - 1] = when {
                    a[i - 1] == b[j - 1] -> 0
                    s0 <= 0.34 -> 1
                    else -> 2
                }
                i--; j--
            } else if (Math.abs(d[i][j] - (d[i][j - 1] + 1.0)) < 1e-9) {
                out[j - 1] = 2; j--
            } else i--
        }
        return out
    }

    /** حالة كل كلمة متوقعة: ٠ = مطابقة، ١ = قريبة، ٢ = غلط. */
    fun alignStatus(expected: List<String>, heard: List<String>): IntArray {
        val n = expected.size
        val m = heard.size
        val out = IntArray(n) { 2 }
        if (n == 0) return out
        if (m == 0) return out
        val a = expected.map { norm(it) }
        val b = heard.map { norm(it) }
        // كلفة الاستبدال بين كلمة متوقعة وكلمة مسموعة
        val sub = Array(n) { i -> DoubleArray(m) { j ->
            val c = charCost(a[i], b[j])
            Math.min(1.0, c / Math.max(1, Math.max(a[i].length, b[j].length)))
        } }
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 0..n) d[i][0] = i.toDouble()
        for (j in 0..m) d[0][j] = j.toDouble()
        for (i in 1..n) for (j in 1..m) {
            d[i][j] = Math.min(d[i - 1][j - 1] + sub[i - 1][j - 1],
                Math.min(d[i - 1][j] + 1.0, d[i][j - 1] + 1.0))
        }
        var i = n; var j = m
        while (i > 0) {
            if (j == 0) { out[i - 1] = 2; i--; continue }
            val s0 = sub[i - 1][j - 1]
            if (Math.abs(d[i][j] - (d[i - 1][j - 1] + s0)) < 1e-9) {
                out[i - 1] = when {
                    a[i - 1] == b[j - 1] -> 0
                    s0 <= 0.34 -> 1
                    else -> 2
                }
                i--; j--
            } else if (Math.abs(d[i][j] - (d[i - 1][j] + 1.0)) < 1e-9) {
                out[i - 1] = 2; i--
            } else j--
        }
        return out
    }

    /**
     * زي alignStatus بالظبط، بس بترجّع كمان `reached`: كل كلمة متوقعة المحاذاة عدّت عليها
     * (اتقالت صح، أو اتقالت غلط، أو اتخطاها القارئ). الكلمات اللي لسه ماتعرضتلهاش reached=false.
     */
    fun alignStatusReached(expected: List<String>, heard: List<String>, reached: BooleanArray): IntArray {
        val n = expected.size
        val m = heard.size
        val out = IntArray(n) { 2 }
        for (k in reached.indices) reached[k] = false
        if (n == 0) return out
        if (m == 0) return out
        val a = expected.map { norm(it) }
        val b = heard.map { norm(it) }
        val sub = Array(n) { i -> DoubleArray(m) { j ->
            val c = charCost(a[i], b[j])
            Math.min(1.0, c / Math.max(1, Math.max(a[i].length, b[j].length)))
        } }
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 0..n) d[i][0] = i.toDouble()
        for (j in 0..m) d[0][j] = j.toDouble()
        for (i in 1..n) for (j in 1..m) {
            d[i][j] = Math.min(d[i - 1][j - 1] + sub[i - 1][j - 1],
                Math.min(d[i - 1][j] + 1.0, d[i][j - 1] + 1.0))
        }
        var i = n; var j = m
        while (i > 0) {
            if (j == 0) { out[i - 1] = 2; reached[i - 1] = true; i--; continue }
            val s0 = sub[i - 1][j - 1]
            if (Math.abs(d[i][j] - (d[i - 1][j - 1] + s0)) < 1e-9) {
                out[i - 1] = when {
                    a[i - 1] == b[j - 1] -> 0
                    s0 <= 0.34 -> 1
                    else -> 2
                }
                reached[i - 1] = true
                i--; j--
            } else if (Math.abs(d[i][j] - (d[i - 1][j] + 1.0)) < 1e-9) {
                out[i - 1] = 2; reached[i - 1] = true; i--
            } else j--
        }
        return out
    }

    fun mismatch(expected: List<String>, heard: List<String>): BooleanArray {
        val n = expected.size
        val m = heard.size
        val bad = BooleanArray(n)
        if (n == 0) return bad
        val a = expected.map { norm(it) }
        val b = heard.map { norm(it) }
        val d = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) d[i][0] = i
        for (j in 0..m) d[0][j] = j
        for (i in 1..n) {
            for (j in 1..m) {
                val sub = d[i - 1][j - 1] + if (similar(a[i - 1], b[j - 1])) 0 else 1
                val del = d[i - 1][j] + 1
                val ins = d[i][j - 1] + 1
                d[i][j] = Math.min(sub, Math.min(del, ins))
            }
        }
        var i = n
        var j = m
        while (i > 0) {
            // لو خلص كلام المسموع (j = 0) مفيش مقارنة تتحد، والباقي كله ناقص
            if (j == 0) {
                bad[i - 1] = true
                i -= 1
                continue
            }
            val sub = d[i - 1][j - 1] + if (similar(a[i - 1], b[j - 1])) 0 else 1
            if (d[i][j] == sub) {
                if (!similar(a[i - 1], b[j - 1])) bad[i - 1] = true
                i -= 1
                j -= 1
            } else if (d[i][j] == d[i - 1][j] + 1) {
                bad[i - 1] = true      // الكلمة ناقصة من التسميع
                i -= 1
            } else {
                j -= 1                 // كلمة زيادة في التسميع
            }
        }
        // كلمة واحدة مش متطابقة غالبًا غلطة تعرّف مش غلطة حفظ — بنعلّم بس لما كلمتين ورا بعض
        val out = BooleanArray(n)
        for (i in 0 until n) {
            if (!bad[i]) continue
            val prev = i > 0 && bad[i - 1]
            val next = i + 1 < n && bad[i + 1]
            out[i] = prev || next
        }
        return out
    }
}

/** شريط مستوى الصوت الحقيقي من البافر (RMS) — بيتحدّث ٨ مرات في الثانية. */
class LevelMeter(context: Context) : View(context) {
    var level: Float = 0f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (Math.abs(c - field) > 0.01f) { field = c; invalidate() }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f
        paint.color = Color.argb(0x33, 0xC8, 0xB4, 0x78)
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        paint.color = Color.rgb(0xC8, 0xB4, 0x78)
        val fw = Math.max(h, w * level)
        canvas.drawRoundRect(0f, 0f, fw, h, r, r, paint)
    }
}
