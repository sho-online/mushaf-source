package com.mushaf.reader

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * الورد اليومي: المستخدم بيحدد الكمية (صفحة/حزب/جزء) والبداية والأيام،
 * والتطبيق بيحسب الصفحات اللي اتقرأت النهارده.
 */
class Wird(private val ctx: Context) {

    private val p = ctx.getSharedPreferences("mushaf_wird", Context.MODE_PRIVATE)

    var kind: Int          // 0 صفحة، 1 حزب، 2 جزء
        get() = p.getInt("kind", 0)
        set(v) { p.edit().putInt("kind", v).apply() }

    var amount: Int
        get() = p.getInt("amount", 1)
        set(v) { p.edit().putInt("amount", v).apply() }

    /** نوع المسار: 0 يومي، 1 أسبوعي، 2 شهري (شاشة مسار الورد). */
    var period: Int
        get() = p.getInt("period", 0)
        set(v) { p.edit().putInt("period", v).apply() }

    var startPage: Int
        get() = p.getInt("start", 1)
        set(v) { p.edit().putInt("start", v).apply() }

    /** أيام الأسبوع المختارة: بت ٠ = الأحد … بت ٦ = السبت. */
    var daysMask: Int
        get() = p.getInt("days", 0x7F)
        set(v) { p.edit().putInt("days", v).apply() }

    fun enabled(): Boolean = (daysMask and (1 shl todayDow())) != 0

    private fun todayDow(): Int {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.DAY_OF_WEEK) - 1
    }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** عدد الصفحات المطلوبة النهارده حسب النوع. */
    /**
     * عدد الصفحات المطلوبة النهارده.
     * juzPagesNow = عدد صفحات الجزء الحالي (بيختلف من جزء لجزء: ١٥ لـ٢٥ صفحة)،
     * و allJuz = عدد صفحات كل الأجزاء (للحزب والجزء الوسط).
     */
    fun pagesTarget(juzPagesNow: Int, allJuz: IntArray): Int = when (kind) {
        1 -> (juzPagesNow / 2).coerceAtLeast(1) * amount
        2 -> juzPagesNow * amount
        else -> amount.coerceAtLeast(1)
    }

    fun doneToday(): Int {
        if (p.getString("date", "") != today()) return 0
        return p.getStringSet("read", emptySet())?.size ?: 0
    }

    fun markRead(page: Int, from: Int, target: Int) {
        if (page < from || page >= from + target) return
        val t = today()
        val set = if (p.getString("date", "") == t) {
            HashSet(p.getStringSet("read", emptySet()) ?: emptySet())
        } else HashSet()
        set.add(page.toString())
        p.edit().putString("date", t).putStringSet("read", set).apply()
    }

    fun resetToday() { p.edit().remove("read").remove("date").apply() }
}
