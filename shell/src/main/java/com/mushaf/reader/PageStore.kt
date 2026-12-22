package com.mushaf.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executors

/**
 * يحمّل صور الصفحات من assets/pages/NNN.webp مع كاش في الذاكرة.
 * فك التشفير بيحصل على خيط خلفي، والنتيجة بترجع على الـmain thread.
 * أي فشل بيرجع برسالة واضحة بدل ما يسيب الشاشة فاضية في صمت.
 */
class PageStore(private val context: Context) {

    companion object { const val PAGE_COUNT = 522 }

    /** أقصى عرض مطلوب للصفحة على الشاشة (بالبكسل) — بنستخدمه لاختيار inSampleSize. */
    var targetWidthPx: Int = 1080

    private val cache = object : LruCache<Int, Bitmap>(5) {
        override fun sizeOf(key: Int, value: Bitmap): Int = 1
    }

    private val worker = Executors.newFixedThreadPool(2)
    private val thumbPool = Executors.newFixedThreadPool(3)
    private val thumbCache = object : LruCache<Int, Bitmap>(80) {
        override fun sizeOf(key: Int, value: Bitmap): Int = 1
    }

    /** صورة مصغّرة للصفحة (لشبكة اختيار الصفحات) — بتتفك بمقاس صغير وبكاش. */
    fun thumb(page: Int, maxW: Int, cb: (Bitmap?) -> Unit) {
        val key = page * 1000 + maxW
        thumbCache.get(key)?.let { cb(it); return }
        thumbPool.execute {
            var b: Bitmap? = null
            try {
                val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.assets.open(path(page)).use { BitmapFactory.decodeStream(it, null, probe) }
                var sample = 1
                while (probe.outWidth / (sample * 2) >= maxW) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                    inSampleSize = sample
                }
                context.assets.open(path(page)).use { b = BitmapFactory.decodeStream(it, null, opts) }
            } catch (t: Throwable) {
                b = null
            }
            val r = b
            if (r != null) thumbCache.put(key, r)
            main.post { cb(r) }
        }
    }
    private val main = Handler(Looper.getMainLooper())

    /** ٠ = الغلاف، ٥٢٣ = الضهر، والباقي صفحات المصحف ١..٥٢٢. */
    fun path(page: Int): String = when (page) {
        0 -> "cover.jpg"
        PAGE_COUNT + 1 -> "back.jpg"
        else -> "pages/" + page.toString().padStart(3, '0') + ".webp"
    }

    /** نتيجة التحميل: صورة أو رسالة خطأ مفهومة. */
    fun load(page: Int, onResult: (Bitmap?, String?) -> Unit) {
        val p = page.coerceIn(0, PAGE_COUNT + 1)
        cache.get(p)?.let { onResult(it, null); return }
        worker.execute {
            var bmp: Bitmap? = null
            var err: String? = null
            try {
                context.assets.open(path(p)).use { stream ->
                    // نقيس أول حاجة من غير فك، وبعدين نفكّ بأصغر مقاس يكفي الشاشة
                    val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, probe)
                    var sample = 1
                    while (probe.outWidth / (sample * 2) >= targetWidthPx) sample *= 2
                    val opts = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inScaled = false
                        inSampleSize = sample
                    }
                    context.assets.open(path(p)).use { stream2 ->
                        bmp = BitmapFactory.decodeStream(stream2, null, opts)
                    }
                    android.util.Log.i("mushaf", "[mushaf] page-decode page=" + p +
                        " src=" + probe.outWidth + "x" + probe.outHeight +
                        " sample=" + sample + " out=" + (bmp?.width ?: -1) + "x" + (bmp?.height ?: -1))
                }
                if (bmp == null) err = "الصورة فاضية أو صيغتها مش مقروءة (${path(p)})"
            } catch (e: OutOfMemoryError) {
                err = "الذاكرة مش كافية لفتح الصفحة"
            } catch (e: Exception) {
                android.util.Log.w("mushaf", "[mushaf] page load failed " + path(p), e)
                err = "مش قادر أفتح صفحة " + p + ". جرّب تحديث التطبيق."
            }
            val result = bmp
            val message = err
            if (result != null) cache.put(p, result)
            main.post { onResult(result, message) }
        }
    }
}
