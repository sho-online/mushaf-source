package com.mushaf.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import android.view.View

/**
 * الصفحة كلها بنسبتها الأصلية (٠.٦٤٠٥): من غير قص ومن غير تمدد.
 * المساحة الفاضية حوالين الصفحة بلون الورق نفسه فتبان جزء من الصفحة.
 *
 * التقليب: الصفحة الحالية بتتحرك مع الإصبع، والصفحة اللي جنبها بتدخل من الناحية التانية.
 * الصفحتين اللي جنب بعض بيتحضّروا قبل السحب، فالرسم وقت التقليب مابيفكّش صور ولا بيخصّص ذاكرة.
 */
class PageView(context: Context) : View(context) {

    companion object {
        const val SRC_W = 1600
        const val SRC_H = 2498
        const val FX0 = 5
        const val FY0 = 4
        const val FX1 = 1596
        const val FY1 = 2494
        const val TOP_H = 150
        const val BOT_Y = 2378
        const val LEFT_W = 68
        const val RIGHT_X = 1535
    }

    /** للـcurl: صورة الصفحة الحالية واللي جنبها زي ما هي محمّلة بمقاس الشاشة */
    fun currentBitmap(): Bitmap? = cur
    fun neighborBitmap(forward: Boolean): Bitmap? = if (forward) nextBmp else prevBmp

    private var cur: Bitmap? = null
    private var prevBmp: Bitmap? = null
    private var nextBmp: Bitmap? = null

    /** إزاحة التقليب بالبكسل: > ٠ سحب لليمين (الصفحة اللي قبل)، < ٠ سحب لليسار (اللي بعد). */
    private var turn = 0f
    /** وضع التقليب: رأسي (فوق/تحت) بدل الأفقي (يمين/شمال). */
    var vertical: Boolean = false
    /** شكل «انزلاق»: الصفحة اللي جاية مش بتظهر من الجناب، الصفحة الحالية بس بتنزلق. */
    var showNeighbor: Boolean = true
    /** وضع «كتاب (خفيف)»: تقليب ورق بالـCanvas بدل الإزاحة. */
    var curlMode: Boolean = false
    /** تقليب ركن حقيقي (peel): نقطة إمساك + طيّة مايلة + ضهر الورقة. */
    var peelMode: Boolean = true
    /** مكان الإمساك الرأسي على الشاشة (من ACTION_DOWN) — بيحدد أي ركن بيرتفع. */
    var grabY: Float = -1f
    /**
     * وضع الحركة: false = انزلاق كامل (الجديدة تزحف من بره الشاشة)،
     * true = تلاشي + إزاحة ربع شاشة (أهدى). بيتحكم من إعدادات الشكل.
     */
    var fadeMode: Boolean = true
    /** نسبة الإزاحة في وضع التلاشي (٠.٢٥ = ربع عرض الشاشة). */
    private val fadeShift = 0.25f
    private val fadePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { isDither = true }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { isDither = true }
    private val src = Rect()
    private val dst = RectF()

    var paper: Int = Color.rgb(251, 247, 234)

    /**
     * لون الورق الحقيقي من الصفحة نفسها: بنعدّ الألوان الفاتحة (ورق) في شبكة نقط
     * جوه الصورة وناخد الأكتر تكرارًا. مش تخمين ومش من الثيم.
     */
    fun paperFromBitmap(b: Bitmap): Int {
        try {
            if (b.width <= 0 || b.height <= 0) return paper
            // المنطقة الوسطى بس: بنستبعد الـ١٥٪ الخارجية من كل ناحية (مكان الإطار المزخرف)
            val x0 = (b.width * 0.15f).toInt(); val x1 = (b.width * 0.85f).toInt()
            val y0 = (b.height * 0.15f).toInt(); val y1 = (b.height * 0.85f).toInt()
            val counts = HashMap<Int, Int>()
            var x = x0
            while (x < x1) {
                var y = y0
                while (y < y1) {
                    val c = b.getPixel(x, y) or 0xFF000000.toInt()
                    counts[c] = (counts[c] ?: 0) + 1
                    y += 17
                }
                x += 19
            }
            var best = -1; var bestN = 0
            for ((c, n) in counts) if (n > bestN) { bestN = n; best = c }
            if (best < 0) return paper
            val r = Color.red(best); val g = Color.green(best); val bl = Color.blue(best)
            // شرط أمان: لون قريب من الأحمر (إطار أو خلافه) ميتحطش أبدًا
            if (r > 150 && g < 80) {
                Log.w("mushaf", "[mushaf] paper sample REJECTED rgb=" + r + "," + g + "," + bl +
                    " -> fallback 251,247,234")
                return Color.rgb(251, 247, 234)
            }
            val out = Color.rgb(r, g, bl)
            Log.i("mushaf", "[mushaf] paper mode rgb=" + r + "," + g + "," + bl + " hits=" + bestN)
            return out
        } catch (t: Throwable) { return paper }
    }

    /** مستطيلات الآية المظللة بإحداثيات الصورة الأصلية (١٦٠٠×٢٤٩٨). */
    private var hlRects: Array<RectF>? = null
    private val hlFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(80, 255, 209, 64) }
    private val hlEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * resources.displayMetrics.density
        color = Color.argb(200, 219, 160, 24)
    }

    fun setHighlight(r: Array<RectF>?) {
        hlRects = r
        hlLoggedFor = null
        hlLoggedN = -1
        invalidate()
    }

    /** اللوج بيتكتب مرة واحدة لكل تظليل — مش كل فريم (الكتابة جوه onDraw بتقطّع الحركة). */
    private var hlLoggedFor: Bitmap? = null
    private var hlLoggedN = -1

    // ---- التحفيظ: مدى مختار + تغطية النص ----
    private var hzStart: Array<RectF>? = null
    private var hzRange: Array<RectF>? = null
    private var hzCover: Array<RectF>? = null
    private var hzCur: Array<RectF>? = null
    private val hzFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(56, 79, 216, 196) }
    private val hzEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * resources.displayMetrics.density
        color = Color.argb(220, 26, 158, 138)
    }
    private val hzCoverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper }

    fun setHifzMarks(start: Array<RectF>?, range: Array<RectF>?, cover: Array<RectF>?,
                     cur: Array<RectF>? = null) {
        hzCoverPaint.color = paper
        hzStart = start
        hzRange = range
        hzCover = cover
        hzCur = cur
        invalidate()
    }

    /** إحداثيات الشاشة → إحداثيات الصفحة الأصلية (١٦٠٠×٢٤٩٨). */
    fun viewToSrc(x: Float, y: Float): android.graphics.PointF? {
        if (!hasLast) return null
        val d = lastDst
        if (d.width() <= 0f || d.height() <= 0f) return null
        val kx = SRC_W.toFloat() / d.width()
        val ky = SRC_H.toFloat() / d.height()
        return android.graphics.PointF((x - d.left) * kx, (y - d.top) * ky)
    }

    /**
     * الإطار المطبوع بيوصل لحد حرف الصورة (قِسنا هوامش ٠–١٥ بكسل على ١٠ صفحات)،
     * فأي تكبير أكبر من ١.٠ بيقص من الإطار. الافتراضي ١.٠ بالظبط، والتكبير متاح بالصباع.
     */
    var minZoom = 1.0f
    var zoom = 1.0f
    /** ارتفاع شريط الحالة/الكاميرا — الصفحة بتتوسّط في المساحة اللي تحته. */
    var insetTop = 0
    private var tx = 0f
    private var ty = 0f

    fun setPage(b: Bitmap?) {
        cur = b
        // لون الفراغ = لون ورق الصفحة نفسه (مسحوب منها) عشان مفيش شرايط مختلفة اللون
        if (b != null && isMushafPage(b)) {
            try { paper = b.getPixel(b.width / 2, (b.height * 0.15f).toInt()) } catch (t: Throwable) { }
        }
        reset()
    }

    fun setNeighbors(prev: Bitmap?, next: Bitmap?) {
        prevBmp = prev
        nextBmp = next
        if (turn != 0f) invalidate()
    }

    fun setPrev(b: Bitmap?) { prevBmp = b }
    fun setNext(b: Bitmap?) { nextBmp = b }

    fun current(): Bitmap? = cur
    fun hasPrev(): Boolean = prevBmp != null
    fun hasNext(): Boolean = nextBmp != null

    fun reset() {
        zoom = minZoom; tx = 0f; ty = 0f; turn = 0f
        invalidate()
    }

    fun turnOffset(): Float = turn

    private var turnJob: Runnable? = null

    /**
     * أنيميشن إزاحة التقليب بإطارات الشاشة نفسها (مش ValueAnimator) عشان يشتغل بنفس
     * الطول حتى لو أنيميشن النظام مقفول من إعدادات المطوّر أو موفّر البطارية.
     */
    fun animateTurnTo(target: Float, durationMs: Long, onEnd: () -> Unit) {
        turnJob?.let { removeCallbacks(it) }
        val from = turn
        if (from == target) { onEnd(); return }
        val start = SystemClock.uptimeMillis()
        val ip = android.view.animation.DecelerateInterpolator(1.8f)
        val job = object : Runnable {
            override fun run() {
                val t = ((SystemClock.uptimeMillis() - start).toFloat() / durationMs)
                    .coerceIn(0f, 1f)
                setTurn(from + (target - from) * ip.getInterpolation(t))
                if (t < 1f) postOnAnimation(this) else { turnJob = null; onEnd() }
            }
        }
        turnJob = job
        postOnAnimation(job)
    }

    fun cancelTurnAnim() {
        turnJob?.let { removeCallbacks(it) }
        turnJob = null
    }

    fun setTurn(dx: Float) {
        val lim = width.toFloat()
        val v = if (dx > lim) lim else if (dx < -lim) -lim else dx
        if (v == turn) return
        turn = v
        invalidate()
    }

    /** يثبّت التقليب: الصفحة الجديدة بتبقى هي الحالية. بيرجع false لو الصورة مش موجودة. */
    fun commitTurn(forward: Boolean): Boolean {
        val b = if (forward) nextBmp else prevBmp
        if (b == null) { setTurn(0f); return false }
        cur = b
        turn = 0f
        invalidate()
        return true
    }

    /**
     * تحجيم موحّد: نفس النسبة أفقي ورأسي — مفيش تمدد للحروف ومفيش قص.
     * الصفحة بتتوسّط، والفراغ حوالينها بيتعبّى بلون الورق نفسه (مش أسود).
     */
    private fun availH(): Float = (height - insetTop).toFloat().coerceAtLeast(1f)
    private fun baseScale(): Float {
        if (width == 0 || height == 0) return 0f
        val sw = width / (FX1 - FX0).toFloat()
        val sh = availH() / (FY1 - FY0).toFloat()
        return if (sw < sh) sw else sh
    }
    fun scaleX(): Float = baseScale() * zoom
    fun scaleY(): Float = baseScale() * zoom
    fun scale(): Float = baseScale() * zoom
    fun offsetX(): Float = (width - (FX1 - FX0) * scaleX()) / 2f + tx
    fun offsetY(): Float = insetTop + (availH() - (FY1 - FY0) * scaleY()) / 2f + ty

    private fun clampPan() {
        val dw = (FX1 - FX0) * scaleX()
        val dh = (FY1 - FY0) * scaleY()
        val mx = maxOf(0f, (dw - width) / 2f)
        val my = maxOf(0f, (dh - height) / 2f)
        tx = tx.coerceIn(-mx, mx)
        ty = ty.coerceIn(-my, my)
    }

    fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        val old = zoom
        val nz = (zoom * factor).coerceIn(minZoom, 3f)
        if (nz == old) return
        val k = nz / old
        tx = tx * k + (focusX - width / 2f) * (1f - k)
        ty = ty * k + (focusY - height / 2f) * (1f - k)
        zoom = nz
        if (zoom <= minZoom + 0.001f) { tx = 0f; ty = 0f }
        clampPan()
        invalidate()
    }

    fun pan(dx: Float, dy: Float) {
        if (zoom <= minZoom + 0.001f) return
        tx += dx; ty += dy
        clampPan()
        invalidate()
    }

    /** صفحة مصحف ولا صورة تانية (الغلاف/الضهر)؟ */
    private fun isMushafPage(b: Bitmap): Boolean = b.width == SRC_W && b.height == SRC_H

    /**
     * مستطيل الرسم لكل صورة:
     * - صفحة مصحف (١٦٠٠×٢٤٩٨): بنقصّ على إطار الزخرفة ونمدّد لملء الشاشة زي الأصل.
     * - أي صورة تانية (الغلاف والضهر مقاسهم ٨٦٤×١١٥٢): FIT_CENTER كاملة من غير قص.
     *   (قبل كده كانت بتترسم بنفس إطار صفحة المصحف، فكانت بتطلع صغيرة في الركن.)
     */
    private fun destOf(b: Bitmap): RectF {
        val vw = width.toFloat()
        val vh = height.toFloat()
        val cx = vw / 2f + tx
        val cy = insetTop + availH() / 2f + ty
        if (isMushafPage(b)) {
            val dw = (FX1 - FX0) * scaleX()
            val dh = (FY1 - FY0) * scaleY()
            return RectF(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f)
        }
        // الغلاف (٠) والضهر (٥٢٣): بنفس نسبة الصورة ومتوسّطين — مفيش تمدد ولا قص،
        // والفراغ حواليهم بلون لوحة الغلاف. (كانوا متمددين على الشاشة كلها فشكلهم بيتلخبط)
        if (b.width <= 0 || b.height <= 0) return RectF(0f, 0f, vw, vh)
        val sw = vw / b.width.toFloat()
        val sh = vh / b.height.toFloat()
        val sc = if (sw < sh) sw else sh
        val dwc = b.width * sc
        val dhc = b.height * sc
        return RectF(cx - dwc / 2f, cy - dhc / 2f, cx + dwc / 2f, cy + dhc / 2f)
    }

    /** نفس drawOne بس بإزاحة رأسية (وضع التقليب فوق/تحت). */
    private fun drawOneV(canvas: Canvas, b: Bitmap, dy: Float) {
        val d = destOf(b)
        d.offset(0f, dy)
        if (isMushafPage(b)) src.set(FX0, FY0, FX1, FY1) else src.set(0, 0, b.width, b.height)
        if (b === cur) { lastDst.set(d); lastSrc.set(src); hasLast = true }
        canvas.drawBitmap(b, src, d, paint)
    }

    private fun drawOne(canvas: Canvas, b: Bitmap, dx: Float) {
        val d = destOf(b)
        if (vertical) d.offset(dx, turn) else d.offset(dx + turn, 0f)
        if (isMushafPage(b)) src.set(FX0, FY0, FX1, FY1) else src.set(0, 0, b.width, b.height)
        if (b === cur) { lastDst.set(d); lastSrc.set(src); hasLast = true }
        canvas.drawBitmap(b, src, d, paint)
    }

    /**
     * هل جوه المستطيل ده (بإحداثيات الصفحة ١٦٠٠×٢٤٩٨) بكسلات نص فعلي؟
     * بيقيس البتماب المحمّل. بيرجع true لو الصورة لسه ماتحمّلتش (مايمنعش الرسم).
     */
    fun rectHasInk(q: RectF): Boolean {
        val b = cur ?: return true
        if (b.width < 8 || b.height < 8) return true
        val sx = b.width / SRC_W.toFloat()
        val sy = b.height / SRC_H.toFloat()
        val x0 = (q.left * sx).toInt().coerceIn(0, b.width - 2)
        val x1 = (q.right * sx).toInt().coerceIn(x0 + 1, b.width - 1)
        val y0 = (q.top * sy).toInt().coerceIn(0, b.height - 2)
        val y1 = (q.bottom * sy).toInt().coerceIn(y0 + 1, b.height - 1)
        val stepX = Math.max(1, (x1 - x0) / 24)
        val stepY = Math.max(1, (y1 - y0) / 10)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = b.getPixel(x, y)
                val lum = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 +
                    (p and 0xFF) * 114) / 1000
                if (lum < 120) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    /** الصفحة اللي جنب الحالية بدون أي إزاحة تقليب — للـcurl. */
    private fun drawNeighborStill(canvas: Canvas, b: Bitmap) {
        val t = turn
        turn = 0f
        drawOne(canvas, b, 0f)
        turn = t
    }

    /**
     * يرسم إطار «كتاب (خفيف)» على أي Canvas بره الشاشة — للفيريفاير يثبت شكل الطيّة.
     * بيرجع false لو الصفحة اللي جنبها لسه ماتحمّلتش.
     */
    fun drawCurlShot(canvas: Canvas, prog: Float, forward: Boolean): Boolean {
        val b = cur ?: return false
        val nb = (if (forward) nextBmp else prevBmp) ?: return false
        drawNeighborStill(canvas, nb)
        drawCurl(canvas, b, prog.coerceIn(0f, 1f), forward)
        return true
    }

    /** تحويل مستطيل من إحداثيات الصورة الأصلية لإحداثيات الشاشة (للـoverlay). */
    fun srcToView(q: RectF, out: RectF) {
        if (!hasLast) return
        mapWithLast(q, out)
    }

    /** تظليل الآية: بينرسم بنفس إزاحة الصفحة، وبيتقاس بنفس مستطيل الرسم. */
    private fun drawHighlight(canvas: Canvas, b: Bitmap) {
        val rects = hlRects ?: return
        if (rects.isEmpty()) return
        if (!hasLast) return
        val rad = 8f * resources.displayMetrics.density
        val r = RectF()
        val firstDraw = hlLoggedFor !== b || hlLoggedN != rects.size
        for (q in rects) {
            mapWithLast(q, r)
            if (firstDraw && q === rects[0]) {
                hlLoggedFor = b; hlLoggedN = rects.size
                Log.i("mushaf", "[mushaf] hl draw n=" + rects.size +
                    " at=" + r.left.toInt() + "," + r.top.toInt() +
                    " " + r.width().toInt() + "x" + r.height().toInt() +
                    " src=" + lastSrc.left + "," + lastSrc.top + "," + lastSrc.right + "," + lastSrc.bottom +
                    " dst=" + lastDst.left.toInt() + "," + lastDst.top.toInt() + "," +
                    lastDst.right.toInt() + "," + lastDst.bottom.toInt() +
                    " q=" + q.left.toInt() + "," + q.top.toInt() + "," + q.right.toInt() + "," + q.bottom.toInt())
            }
            canvas.drawRoundRect(r, rad, rad, hlFill)
            canvas.drawRoundRect(r, rad, rad, hlEdge)
        }
    }

    /** علامات التحفيظ: تغطية النص بلون الورق، وإطار المدى، وعلامة البداية. */
    private fun drawHifzMarks(canvas: Canvas) {
        if (!hasLast) return
        val rad = 8f * resources.displayMetrics.density
        val r = RectF()
        val cs = hzCover
        if (cs != null) {
            // مغطّى: لون الورق بالظبط ومن غير أي حدود — كأن النص مش موجود
            for (q in cs) {
                mapWithLast(q, r)
                canvas.drawRoundRect(r, rad, rad, hzCoverPaint)
            }
        } else {
            hzRange?.let { rs ->
                for (q in rs) {
                    mapWithLast(q, r)
                    canvas.drawRoundRect(r, rad, rad, hzFill)
                    canvas.drawRoundRect(r, rad, rad, hzEdge)
                }
            }
        }
        hzStart?.let { ss ->
            for (q in ss) {
                mapWithLast(q, r)
                canvas.drawRoundRect(r, rad, rad, hzEdge)
            }
        }
        // الآية الحالية في التحفيظ: نفس أصفر وإطار تظليل البحث بالظبط
        hzCur?.let { cs2 ->
            for (q in cs2) {
                mapWithLast(q, r)
                canvas.drawRoundRect(r, rad, rad, hlFill)
                canvas.drawRoundRect(r, rad, rad, hlEdge)
            }
        }
    }

    /**
     * تحويل مستطيل من إحداثيات الصورة الأصلية للشاشة بنفس (dst, src) اللي الصورة
     * اترسمت بيهم — مش بحساب من ارتفاع الـview. فأي تغيير في الشريط أو الـinset
     * بيحرّك الصورة والمستطيل مع بعض.
     */
    private fun mapWithLast(q: RectF, out: RectF) {
        val d = lastDst
        // q بإحداثيات الصفحة الأصلية (١٦٠٠×٢٤٩٨) — بنقسم على مقاس الصفحة، مش على مقاس
        // البتماب المحمّل (اللي بيتغيّر مع كثافة الشاشة والـdownsampling).
        val kx = d.width() / SRC_W.toFloat()
        val ky = d.height() / SRC_H.toFloat()
        out.set(d.left + q.left * kx, d.top + q.top * ky,
            d.left + q.right * kx, d.top + q.bottom * ky)
    }

    /** آخر مستطيل رسم + مستطيل مصدر للصفحة الحالية — التظليل بيتقاس عليهم بالحرف. */
    private val lastDst = RectF()
    private val lastSrc = Rect()
    private var hasLast = false

    private val logRect = RectF()
    private var lastLoggedBmp: Bitmap? = null
    private var lastLoggedW = -1
    private var lastLoggedH = -1

    /**
     * سطر في اللوج بحساب الرسم نفسه (مش بالشكل): مقاس الصورة ومقاس الشاشة والمستطيل النهائي
     * ونسبة الملء. بيتطبع لكل صفحة بتتحمّل — عشان أي مشكلة مقاس تتقارن بأرقام بين الأجهزة.
     */
    private fun logGeometry(b: Bitmap, d: RectF) {
        if (b === lastLoggedBmp && width == lastLoggedW && height == lastLoggedH) return
        // مفيش تغيير؟ مفيش شغل — الشرط فوق بيرجّع قبل أي حساب
        lastLoggedBmp = b; lastLoggedW = width; lastLoggedH = height
        val fill = (d.width() * d.height()) / (width.toFloat() * height.toFloat())
        // للغلاف/الضهر: الصورة نفسها fill أقل من ١ بس الحواف الممدودة بتوصل لكل الشاشة
        val screenFill = if (isMushafPage(b)) fill else 1f
        android.util.Log.i("mushaf", "[mushaf] page-geometry view=" + width + "x" + height +
            " bmp=" + b.width + "x" + b.height +
            " scale=" + (d.width() / b.width.toFloat()) +
            " dest=" + d.left.toInt() + "," + d.top.toInt() + "," +
            d.right.toInt() + "," + d.bottom.toInt() +
            " imgFill=" + String.format(java.util.Locale.US, "%.3f", fill) +
            " screenFill=" + String.format(java.util.Locale.US, "%.3f", screenFill) +
            " edges=1")
    }

    private var edgeBmp: Bitmap? = null
    private var edgeColor: Int = paper

    /** لون خلفية الغلاف/الضهر: بناخده من ركن الصورة نفسها عشان الفراغ حوالينها يبان منها. */
    private fun edgeOf(b: Bitmap): Int {
        if (b !== edgeBmp) {
            edgeBmp = b
            edgeColor = try {
                val px = IntArray(4)
                px[0] = b.getPixel(1, 1)
                px[1] = b.getPixel(b.width - 2, 1)
                px[2] = b.getPixel(1, b.height - 2)
                px[3] = b.getPixel(b.width - 2, b.height - 2)
                px.minByOrNull { (0.3 * Color.red(it) + 0.6 * Color.green(it) + 0.1 * Color.blue(it)) } ?: paper
            } catch (t: Throwable) { paper }
        }
        return edgeColor
    }

    private var loggedPaperFor: Int = -1

    override fun onDraw(canvas: Canvas) {
        val b = cur
        if (b != null && loggedPaperFor != b.hashCode()) {
            loggedPaperFor = b.hashCode()
            Log.i("mushaf", "[mushaf] page draw paper=" + Color.red(paper) + "," +
                Color.green(paper) + "," + Color.blue(paper) + " view=" + width + "x" + height +
                " insetTop=" + insetTop)
        }
        if (b == null || width == 0 || height == 0) { canvas.drawColor(paper); return }
        if (isMushafPage(b)) {
            canvas.drawColor(paper)
            // الصفحة الحالية ثابتة في مكانها — الجديدة هي اللي بتزحف من الجانب فوقها
            drawOne(canvas, b, 0f)
            drawHighlight(canvas, b)
            drawHifzMarks(canvas)
            if (turn != 0f && peelMode) {
                val nb2 = if (turn > 0f) nextBmp else prevBmp
                if (nb2 != null) {
                    val spanP = width.toFloat().coerceAtLeast(1f)
                    drawPeel(canvas, b, nb2, Math.abs(turn) / spanP, turn > 0f)
                    return
                }
            }
            if (turn != 0f && curlMode) {
                // كتاب (خفيف): الصفحة اللي جاية تحت، والحالية بتتطوى فوقها
                val nb = if (turn > 0f) nextBmp else prevBmp
                if (nb != null) {
                    drawNeighborStill(canvas, nb)
                    val span0 = (if (vertical) height else width).toFloat().coerceAtLeast(1f)
                    val prog0 = (Math.abs(turn) / span0).coerceIn(0f, 1f)
                    drawCurl(canvas, b, prog0, turn > 0f)
                    logGeometry(b, destOf(b))
                    return
                }
            }
            if (turn != 0f && showNeighbor) {
                val nb = if (turn > 0f) nextBmp else prevBmp
                if (nb != null) {
                    val d = destOf(nb)
                    val span = (if (vertical) height else width).toFloat().coerceAtLeast(1f)
                    val prog = (Math.abs(turn) / span).coerceIn(0f, 1f)
                    val dir = if (turn > 0f) -1f else 1f
                    if (fadeMode) {
                        // إزاحة صغيرة + تلاشي: الصفحة الجديدة بتظهر في مكانها تقريبًا
                        val off = dir * span * fadeShift * (1f - prog)
                        if (vertical) d.offset(0f, off) else d.offset(off, 0f)
                        fadePaint.alpha = (prog * 255f).toInt().coerceIn(0, 255)
                        if (isMushafPage(nb)) src.set(FX0, FY0, FX1, FY1)
                        else src.set(0, 0, nb.width, nb.height)
                        canvas.drawBitmap(nb, src, d, fadePaint)
                    } else {
                        // الصفحة الحالية بتتحرك مع الصباع برضه — الاتنين بيتشدوا مع بعض
                        val db = destOf(b)
                        if (vertical) db.offset(0f, turn) else db.offset(turn, 0f)
                        if (isMushafPage(b)) src.set(FX0, FY0, FX1, FY1)
                        else src.set(0, 0, b.width, b.height)
                        canvas.drawBitmap(b, src, db, paint)
                        if (vertical) {
                            d.offset(0f, if (turn > 0f) -height + turn else height + turn)
                        } else {
                            d.offset(if (turn > 0f) -width + turn else width + turn, 0f)
                        }
                        if (isMushafPage(nb)) src.set(FX0, FY0, FX1, FY1)
                        else src.set(0, 0, nb.width, nb.height)
                        canvas.drawBitmap(nb, src, d, paint)
                    }
                }
            }
            if (b !== lastLoggedBmp || width != lastLoggedW || height != lastLoggedH) {
                logRect.set(destOf(b)); logGeometry(b, logRect)
            }
            return
        }
        // غلاف/ضهر: الصورة نفسها بتتمدد على الشاشة كلها، مفيش شرايط حوالينها
        drawOne(canvas, b, 0f)
        // صفحات المصحف بتتحمّل بمقاس الشاشة (inSampleSize) مش ١٦٠٠×٢٤٩٨،
        // فبتوصل هنا — والتظليل لازم يترسم في الحالتين.
        drawHighlight(canvas, b)
        drawHifzMarks(canvas)
        if (b !== lastLoggedBmp || width != lastLoggedW || height != lastLoggedH) {
            logRect.set(destOf(b)); logGeometry(b, logRect)
        }
    }


    private val fillPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** يرسم الصورة في نص الشاشة ويكمّل لحد الحواف بتمدّد أطرافها (Shader CLAMP). */
    private fun fillWithClampedEdges(canvas: Canvas, b: Bitmap, d: RectF) {
        val sh = android.graphics.BitmapShader(b,
            android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        val m = android.graphics.Matrix()
        m.setScale(d.width() / b.width, d.height() / b.height)
        m.postTranslate(d.left, d.top)
        sh.setLocalMatrix(m)
        fillPaint.shader = sh
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        fillPaint.shader = null
    }

    private val edgeSrc = Rect()
    private val edgeDst = RectF()

    /** تمديد حدود الصورة بره مستطيلها لحد حواف الشاشة. */
    private fun drawEdges(canvas: Canvas, b: Bitmap, d: RectF) {
        val w = b.width
        val h = b.height
        // فوق وتحت: آخر صف
        if (d.top > 0f) {
            edgeSrc.set(0, 0, w, 1)
            edgeDst.set(d.left, 0f, d.right, d.top + 1f)
            canvas.drawBitmap(b, edgeSrc, edgeDst, paint)
        }
        if (d.bottom < height) {
            edgeSrc.set(0, h - 1, w, h)
            edgeDst.set(d.left, d.bottom - 1f, d.right, height.toFloat())
            canvas.drawBitmap(b, edgeSrc, edgeDst, paint)
        }
        // يمين وشمال: آخر عمود
        if (d.left > 0f) {
            edgeSrc.set(0, 0, 1, h)
            edgeDst.set(0f, 0f, d.left + 1f, height.toFloat())
            canvas.drawBitmap(b, edgeSrc, edgeDst, paint)
        }
        if (d.right < width) {
            edgeSrc.set(w - 1, 0, w, h)
            edgeDst.set(d.right - 1f, 0f, width.toFloat(), height.toFloat())
            canvas.drawBitmap(b, edgeSrc, edgeDst, paint)
        }
    }

    @Suppress("unused")

    // ======================= تقليب الورق (curl) =======================

    private val curlPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint()
    private val cellSrc = Rect()
    private val cellDst = RectF()

    /** عدد الشرايط والصفوف؛ بيقلّوا لوحده لو الجهاز بطيء (الحركة تفضل كاملة بس أخشن). */
    private var curlNs = 26
    private var curlNr = 10
    private var lastFrameAt = 0L
    private var slowFrames = 0

    private fun adaptQuality() {
        val now = SystemClock.uptimeMillis()
        if (lastFrameAt != 0L) {
            val dt = now - lastFrameAt
            if (dt > 26L) slowFrames++ else if (slowFrames > 0) slowFrames--
            if (slowFrames > 12 && curlNr > 6) {
                curlNr -= 2; slowFrames = 0          // الصفوف الأول — الشكل يفضل متقوس
            } else if (slowFrames > 12 && curlNs > 16) {
                curlNs -= 4; slowFrames = 0
            }
        }
        lastFrameAt = now
    }

    /**
     * ⚠️ غير مستخدم — لا يُعرض للمستخدم. ده كان تجربة «كتاب (خفيف)» بالـCanvas،
     * وطلع «رفع صفحة بحد مايل» مش طيّة ورق حقيقية، فاتشال من الإعدادات.
     * سايبينه هنا كمرجع لحد ما يتحسم شكل التقليب. متوصّلوش بالواجهة من غير إذن.
     *
     * تقليب ورق حقيقي: الصفحة الحالية بتتقصّ لشرايط عمودية × صفوف أفقية، وكل شريطة
     * بتضغط بـ cos زاوية لفّها، والزاوية بتكبر ناحية الحد الحر وفي نص الصفحة (انحناء)،
     * فتبان الطية قوس مش خط. مع إضاءة على السطح المائل وظل منحني على اللي تحتها.
     */

    /**
     * تقليب ركن حقيقي بالـCanvas — نفس معادلات النموذج اللي اتراجع:
     * نقطة إمساك على الطرف الشمال، ركن ثابت، خط طيّة عمودي على (ركن→إمساك) عند منتصف المسافة،
     * والمساحة اللي ورا الخط بتتعكس عليه وبتورّي ضهر الورقة (الصفحة الجاية معكوسة أفقياً).
     */
    private fun drawPeel(canvas: Canvas, b: Bitmap, nb: Bitmap, prog: Float, forward: Boolean) {
        val w = width.toFloat(); val h = height.toFloat()
        val p = prog.coerceIn(0f, 1f)
        val gy = if (grabY in 0f..h) grabY else h * 0.98f
        // الإمساك بيمشي من الطرف الشمال ناحية اليمين
        val gx = if (forward) p * w * 1.02f else w - p * w * 1.02f
        val cx = if (forward) 0f else w
        val cy = if (gy > h / 2f) h else 0f
        val ax = gx - cx; val ay = gy - cy
        val n = Math.hypot(ax.toDouble(), ay.toDouble()).toFloat().coerceAtLeast(1f)
        val ux = ax / n; val uy = ay / n
        val mx = (gx + cx) / 2f; val my = (gy + cy) / 2f
        val d0 = destOf(b)
        // الصفحة اللي تحت
        canvas.drawBitmap(nb, null, d0, paint)
        // الجزء المسطّح من الصفحة الحالية (الناحية اللي فيها الإمساك)
        canvas.save()
        val flat = android.graphics.Path()
        val far = 4f * (w + h)
        flat.moveTo(mx + ux * far, my + uy * far)
        flat.lineTo(mx - uy * far, my + ux * far)
        flat.lineTo(mx + uy * far, my - ux * far)
        flat.close()
        canvas.clipPath(flat)
        canvas.drawBitmap(b, null, d0, paint)
        canvas.restore()
        // الورقة المرفوعة: انعكاس على خط الطيّة، والمحتوى = ضهر الورقة
        canvas.save()
        val m = android.graphics.Matrix()
        val nn = ux * ux + uy * uy
        m.setValues(floatArrayOf(
            1f - 2f * ux * ux / nn, -2f * ux * uy / nn, 2f * ux * ux / nn * mx + 2f * ux * uy / nn * my,
            -2f * ux * uy / nn, 1f - 2f * uy * uy / nn, 2f * ux * uy / nn * mx + 2f * uy * uy / nn * my,
            0f, 0f, 1f))
        // الضهر = الصفحة الجاية معكوسة أفقياً
        canvas.save()
        canvas.translate(d0.left, d0.top)
        canvas.scale(1f, 1f)
        canvas.concat(m)
        val back = android.graphics.Matrix()
        back.setScale(-1f, 1f)
        back.postTranslate(d0.width(), 0f)
        canvas.concat(back)
        canvas.drawBitmap(nb, null, RectF(0f, 0f, d0.width(), d0.height()), paint)
        canvas.restore()
        // إضاءة على المرفوع
        val g = android.graphics.LinearGradient(
            mx - ux * w * 0.5f, my - uy * w * 0.5f, mx + ux * w * 0.5f, my + uy * w * 0.5f,
            intArrayOf(Color.argb(90, 20, 16, 12), Color.argb(0, 20, 16, 12), Color.argb(120, 20, 16, 12)),
            floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP)
        shadePaint.shader = g
        canvas.drawRect(d0, shadePaint)
        shadePaint.shader = null
        canvas.restore()
    }

    private fun drawCurl(canvas: Canvas, b: Bitmap, p: Float, forward: Boolean) {
        adaptQuality()
        val w = width.toFloat(); val h = height.toFloat()
        val d0 = destOf(b)
        val trimX0 = if (isMushafPage(b)) FX0.toFloat() else 0f
        val trimY0 = if (isMushafPage(b)) FY0.toFloat() else 0f
        val trimW = if (isMushafPage(b)) (FX1 - FX0).toFloat() else b.width.toFloat()
        val trimH = if (isMushafPage(b)) (FY1 - FY0).toFloat() else b.height.toFloat()

        val thetaMax = Math.toRadians(168.0 * p).toFloat()
        val bowAmp = 0.16f * d0.width() * Math.sin(Math.PI * Math.min(1f, p * 1.15f)).toFloat()
        val ns = curlNs; val nr = curlNr
        val bandH = h / nr
        val folds = FloatArray(nr)

        for (j in 0 until nr) {
            val y0 = j * bandH
            val y1 = y0 + bandH
            val yn = (j + 0.5f) / nr
            val bow = bowAmp * Math.sin(Math.PI * yn).toFloat()
            val curl = 1f + 0.30f * Math.sin(Math.PI * yn).toFloat()
            var x = if (forward) d0.right - bow else d0.left + bow
            for (k in 0 until ns) {
                val u0 = k.toFloat() / ns
                val u1 = (k + 1f) / ns
                val um = (u0 + u1) / 2f
                val th = thetaMax * Math.pow(um.toDouble(), 1.6).toFloat() * curl
                val c = Math.cos(th.toDouble()).toFloat()
                if (c <= 0.03f) continue
                val sw = (u1 - u0) * d0.width()
                val dw = maxOf(1f, sw * c)
                // الحدود في إحداثيات الشاشة
                val xa = x
                val xb = x - dw
                // ترجمة لإحداثيات الصورة
                val va = Math.min(xa, xb); val vb = Math.max(xa, xb)
                val sa = trimX0 + (va - d0.left) / d0.width() * trimW
                val sb = trimX0 + (vb - d0.left) / d0.width() * trimW
                val st = trimY0 + (y0 - d0.top) / d0.height() * trimH
                val sn = trimY0 + (y1 - d0.top) / d0.height() * trimH
                cellSrc.set(sa.toInt(), st.toInt(), Math.max(sa.toInt() + 1, sb.toInt()), sn.toInt())
                cellDst.set(va, y0, vb, y1)
                canvas.drawBitmap(b, cellSrc, cellDst, curlPaint)
                // إضاءة: كل ما السطح مايل أكتر يغمق، ولمعة عند الطية
                val dark = (1f - c) * 120f
                if (dark > 2f) {
                    shadePaint.color = Color.argb(dark.toInt().coerceIn(0, 140), 0, 0, 0)
                    canvas.drawRect(cellDst, shadePaint)
                }
                if (c < 0.42f) {
                    shadePaint.color = Color.argb(((0.42f - c) * 190f).toInt().coerceIn(0, 90), 255, 250, 235)
                    canvas.drawRect(cellDst, shadePaint)
                }
                x = xb
            }
            folds[j] = x
        }
        // ظل منحني على الصفحة اللي تحت، على نفس منحنى الطية
        for (j in 0 until nr) {
            val y0 = j * bandH
            val fx = folds[j]
            val span = d0.width() * 0.12f
            val left = if (forward) fx - span else fx
            val right = if (forward) fx else fx + span
            val sh = android.graphics.LinearGradient(
                if (forward) left else right, 0f, if (forward) right else left, 0f,
                intArrayOf(Color.argb(150, 40, 30, 20), Color.argb(0, 40, 30, 20)),
                null, android.graphics.Shader.TileMode.CLAMP)
            shadePaint.shader = sh
            canvas.drawRect(left, y0, right, y0 + bandH + 1f, shadePaint)
            shadePaint.shader = null
        }
    }
}
