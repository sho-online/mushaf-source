package com.mushaf.reader

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * تسميع أونلاين: نفس بث الصوت اللي بيغذّي المحرك الأوفلاين، بس بيتقطّع مقاطع
 * عند السكتات (VAD بسيط بالطاقة) وبيتبعت لـWorker عندنا على Cloudflare،
 * والـWorker هو اللي بيكلم Whisper — فمفيش أي مفتاح جوه التطبيق.
 *
 * ليه مقاطع مش نوافذ ثابتة: التجربة على تلاوة حقيقية (الفاتحة + آية الكرسي)
 * بّينت إن القطع كل ٢٫٥ ثانية في نص الكلمة بيخلي Whisper يهلوس سطور كاملة
 * (WER فوق ١٠٠٠٪)، وإن القطع عند السكتة بينزل بيه لـ٥٠–٦٠٪ كلمات صح.
 *
 * مفيش نت أو مفيش عنوان → [online] بترجع false والتطبيق بيكمّل على AsrLive
 * الأوفلاين زي ما هو، من غير أي تغيير في الواجهة.
 */
object AsrOnline {

    /** عنوان الـWorker — المكان الوحيد اللي بيتغيّر (أو من التفضيلات). */
    const val DEFAULT_ENDPOINT = "https://mushaf-asr.nada3tia-1100.workers.dev"
    /** الموديل اللي الـWorker بينادي عليه — يتغيّر من هنا بس. */
    /** فلاج التشغيل — مطفّي: الأونلاين مش مستخدم دلوقتي. */
    const val ENABLED = false
    const val MODEL = "@cf/openai/whisper"
    const val LANG = "ar"

    private const val PREFS = "mushaf_asr_online"
    private const val KEY_URL = "url"

    private const val SAMPLE_RATE = 16000
    private const val FRAME_BYTES = 640          // ٢٠ مللي
    private const val MIN_SEG_MS = 800
    private const val MAX_SEG_MS = 8000
    private const val GAP_FRAMES = 10            // ٢٠٠ مللي سكوت = نهاية مقطع
    private const val MIN_SEG_BYTES = SAMPLE_RATE * MIN_SEG_MS / 1000 * 2
    private const val MAX_SEG_BYTES = SAMPLE_RATE * MAX_SEG_MS / 1000 * 2
    private const val SILENCE_RMS = 250.0        // تحت كده سكوت

    private val lock = Any()
    private val buf = ByteArrayOutputStream()    // البايت اللي لسه ما اتعالجش
    private val seg = ByteArrayOutputStream()    // المقطع اللي بيتجمع
    private val done = StringBuilder()
    private var pool = Executors.newSingleThreadExecutor()
    private var running = false
    private var silRun = 0
    private var lastError = ""
    /** النص المتوقع (الآية/الصفحة) — بيتبعت كـinitial_prompt مع كل مقطع. */
    @Volatile private var prompt = ""

    fun endpoint(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_URL, DEFAULT_ENDPOINT) ?: DEFAULT_ENDPOINT

    fun setEndpoint(ctx: Context, url: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL, url.trim()).apply()
    }

    /** فيه نت + فيه عنوان مضبوط فعلاً؟ */
    fun online(ctx: Context): Boolean = configured(ctx) && hasNetwork(ctx)

    private fun configured(ctx: Context): Boolean {
        val u = endpoint(ctx)
        return u.startsWith("https://") && u.length > 20
    }

    /** النص المتوقع اللي بيتبعت للموديل كسياق. يتنادى مع بداية كل جلسة تسميع. */
    fun setPrompt(t: String) { prompt = t.trim() }

    /** لتغيير العنوان وقت التشغيل من غير ما نعيد بناء. */
    fun configure(ctx: Context, url: String) {
        setEndpoint(ctx, url)
        Log.i("mushaf", "[mushaf] asr-online endpoint=" + url)
    }

    fun hasNetwork(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val n = cm.activeNetwork ?: return false
            val c = cm.getNetworkCapabilities(n) ?: return false
            c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (t: Throwable) { false }
    }

    @Synchronized
    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        synchronized(lock) {
            buf.reset(); seg.reset(); done.setLength(0); silRun = 0
        }
        if (!running) {
            pool = Executors.newSingleThreadExecutor()
            running = true
        }
        lastError = ""
        Log.i("mushaf", "[mushaf] asr-online start endpoint=" + endpoint(ctx) +
            " seg=" + MIN_SEG_MS + "-" + MAX_SEG_MS + "ms promptChars=" + prompt.length)
        // تسخين: أول طلب بعد الخمول بياخد ٧–١٥ ثانية، فبنحرقه على مقطع ساكت
        try { pool.execute { post(wavOf(ByteArray(SAMPLE_RATE / 2 * 2)), false) } } catch (t: Throwable) { }
    }

    /**
     * بيدخل نفس دفعات الـPCM اللي المحرك الأوفلاين بياخدها (16-bit LE، 16kHz، mono)،
     * وبيرجّع النص التراكمي — نفس شكل AsrLive.feed عشان الواجهة ماتتغيرش.
     */
    fun feed(pcm16le: ByteArray): String {
        if (!running) return ""
        val ready = ArrayList<ByteArray>(2)
        synchronized(lock) {
            buf.write(pcm16le)
            val all = buf.toByteArray()
            buf.reset()
            var i = 0
            while (i + FRAME_BYTES <= all.size) {
                val frame = all.copyOfRange(i, i + FRAME_BYTES)
                i += FRAME_BYTES
                seg.write(frame)
                if (rms(frame) < SILENCE_RMS) {
                    silRun++
                    if (silRun >= GAP_FRAMES && seg.size() >= MIN_SEG_BYTES) {
                        ready.add(seg.toByteArray()); seg.reset(); silRun = 0
                    }
                } else {
                    silRun = 0
                }
                if (seg.size() >= MAX_SEG_BYTES) {
                    ready.add(seg.toByteArray()); seg.reset(); silRun = 0
                }
            }
            if (i < all.size) buf.write(all, i, all.size - i)
        }
        for (r in ready) submit(r)
        synchronized(lock) { return done.toString() }
    }

    fun finish(): String {
        var tail: ByteArray? = null
        synchronized(lock) {
            if (seg.size() >= SAMPLE_RATE / 2) tail = seg.toByteArray()
            seg.reset(); buf.reset()
        }
        tail?.let { submit(it) }
        running = false
        val p = pool
        try { p.shutdown() } catch (t: Throwable) { }
        try { p.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS) } catch (t: Throwable) { }
        val out = synchronized(lock) { done.toString() }
        Log.i("mushaf", "[mushaf] asr-online final chars=" + out.length + " err=" + lastError)
        return out
    }

    private fun submit(pcm: ByteArray) {
        val p = pool
        try {
            p.execute { post(wavOf(pcm), true) }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asr-online submit failed", t)
        }
    }

    private fun post(wav: ByteArray, keep: Boolean) {
        val t0 = System.currentTimeMillis()
        val ctx = appCtx ?: return
        var conn: HttpURLConnection? = null
        try {
            val base = endpoint(ctx)
            val sep = if (base.contains("?")) "&" else "?"
            var q = base + sep + "model=" + MODEL + "&lang=" + LANG
            val pr = prompt
            if (pr.isNotEmpty()) {
                q += "&prompt=" + java.net.URLEncoder.encode(pr.take(900), "UTF-8")
            }
            val url = URL(q)
            conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15000
            conn.readTimeout = 45000
            conn.setRequestProperty("Content-Type", "audio/wav")
            conn.setFixedLengthStreamingMode(wav.size)
            conn.outputStream.use { it.write(wav) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            val net = System.currentTimeMillis() - t0
            if (code !in 200..299) {
                lastError = "HTTP " + code
                Log.w("mushaf", "[mushaf] asr-online http=" + code + " body=" + body.take(200))
                return
            }
            val text = parseText(body)
            val total = System.currentTimeMillis() - t0
            val durMs = (wav.size - 44) * 1000 / (SAMPLE_RATE * 2)
            if (!keep) {
                Log.i("mushaf", "[mushaf] asr-online warmup net=" + net + "ms")
                return
            }
            Log.i("mushaf", "[mushaf] asr-online window=" + durMs + "ms net=" + net +
                "ms infer=" + (total - net) + "ms text=" + text)
            if (text.isNotEmpty()) synchronized(lock) {
                if (done.isNotEmpty()) done.append(' ')
                done.append(text)
            }
        } catch (t: Throwable) {
            lastError = t.javaClass.simpleName + ": " + t.message
            Log.w("mushaf", "[mushaf] asr-online failed " + lastError)
        } finally {
            try { conn?.disconnect() } catch (t: Throwable) { }
        }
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
            s += (v.toDouble() * v.toDouble())
            i++
        }
        return sqrt(s / n)
    }

    /** Whisper بيرجّع {"text": "…"} — وبنستقبل كذا شكل احتياطًا. */
    private fun parseText(json: String): String {
        return try {
            val o = org.json.JSONObject(json)
            var s = o.optString("text", "")
            if (s.isEmpty()) {
                val r = o.optJSONObject("result")
                if (r != null) s = r.optString("text", "")
            }
            if (s.isEmpty()) {
                val a = o.optJSONArray("result")
                if (a != null && a.length() > 0) s = a.getJSONObject(0).optString("text", "")
            }
            s.trim()
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asr-online bad json: " + json.take(160))
            ""
        }
    }

    /** WAV 16kHz mono 16-bit — نفس صيغة اللي Whisper مستنيها. */
    private fun wavOf(pcm: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        val dataLen = pcm.size
        val byteRate = SAMPLE_RATE * 2
        fun le32(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF) }
        fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        out.write("RIFF".toByteArray()); le32(36 + dataLen); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1)
        le32(SAMPLE_RATE); le32(byteRate); le16(2); le16(16)
        out.write("data".toByteArray()); le32(dataLen); out.write(pcm)
        return out.toByteArray()
    }

    /** التطبيق بيسجّله من onCreate عشان النوافذ تشتغل من غير Activity. */
    @Volatile var appCtx: Context? = null

    fun attach(ctx: Context) { appCtx = ctx.applicationContext }
}
