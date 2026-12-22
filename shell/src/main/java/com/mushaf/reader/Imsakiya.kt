package com.mushaf.reader

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/**
 * إمساكية رمضان — نفس منطق نسخة الويب بالحرف:
 * ٧ مواقيت (الإمساك = الفجر − ١٠ دقائق)، ٤ طرق حساب، ١١ مدينة، فرق توقيت يدوي،
 * ٣٠ يوم للشهر، والعبادات (صلوات · ورد · أذكار · سبحة).
 * الحساب الفلكي من [Prayers.rawAngles] — نفس محرك مواقيت الصلاة في التطبيق.
 */
object Imsakiya {

    class City(val name: String, val lat: Double, val lon: Double)
    class Method(val name: String, val fajr: Double, val isha: Double, val ishaMin: Int)

    val cities = listOf(
        City("شربين", 31.2038897, 31.5254946),
        City("المنصورة", 31.0409, 31.3785),
        City("القاهرة", 30.0444, 31.2357),
        City("الإسكندرية", 31.2001, 29.9187),
        City("طنطا", 30.7885, 31.0019),
        City("الزقازيق", 30.5877, 31.5020),
        City("دمياط", 31.4165, 31.8133),
        City("بورسعيد", 31.2653, 32.3019),
        City("أسيوط", 27.1809, 31.1837),
        City("الأقصر", 25.6872, 32.6396),
        City("أسوان", 24.0889, 32.8998)
    )

    val methods = listOf(
        Method("الهيئة المصرية العامة للمساحة", 19.5, 17.5, 0),
        Method("رابطة العالم الإسلامي", 18.0, 17.0, 0),
        Method("أم القرى", 18.5, 0.0, 90),
        Method("جامعة العلوم الإسلامية — كراتشي", 18.0, 18.0, 0)
    )

    const val IMSAK_BEFORE_FAJR = 10.0 / 60.0

    /** مواقيت اليوم بالساعات العشرية: إمساك، فجر، شروق، ظهر، عصر، مغرب، عشاء. */
    fun dayTimes(city: City, m: Method, offMin: Int, cal: Calendar): DoubleArray {
        val tzHours = cal.timeZone.getOffset(cal.timeInMillis).toDouble() / 3600000.0
        return Core.imsakiyaTimes(city.lat, city.lon, tzHours, cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
            m.fajr, m.isha, m.ishaMin, offMin)
    }

    val labels = arrayOf("الإمساك", "الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء")

    private val AR = charArrayOf('٠','١','٢','٣','٤','٥','٦','٧','٨','٩')

    /** أي رقم لاتيني → عربي-هندي (التطبيق كله عربي). */
    fun arNum(s: String): String {
        val sb = StringBuilder()
        for (c in s) sb.append(if (c in '0'..'9') AR[c - '0'] else c)
        return sb.toString()
    }

    fun arNum(n: Int): String = arNum(n.toString())

    fun hhmm(h: Double): String = arNum(Prayers.clock(h))

    /** مدة بالعربي: «١١ س ٥١ د» بدل صيغة ساعة. */
    fun duration(hours: Double): String {
        val tot = Math.round(hours * 60.0).toInt()
        return arNum(tot / 60) + " س " + arNum(tot % 60) + " د"
    }

    /** التاريخ الهجري النهارده. */
    fun hijri(cal: Calendar): Triple<Int, Int, Int> = Ramadan.toHijri(
        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

    /** هل إحنا في رمضان؟ (يوم كام، والسنة الهجرية) — وإلا كام يوم باقي. */
    fun ramadanState(cal: Calendar): Triple<Int, Int, Int> {
        val (hy, hm, hd) = hijri(cal)
        if (hm == 9) return Triple(hy, hd, 0)
        // باقي كام يوم على ١ رمضان
        val c = cal.clone() as Calendar
        var n = 0
        while (n < 400) {
            c.add(Calendar.DAY_OF_MONTH, 1); n++
            val (_, m2, d2) = hijri(c)
            if (m2 == 9 && d2 == 1) break
        }
        return Triple(hy, 0, n)
    }

    /** يوم من أيام رمضان (١..٣٠) كتاريخ ميلادي. */
    fun dayOfRamadan(hy: Int, day: Int): Triple<Int, Int, Int> = Ramadan.toGregorian(hy, 9, day)

    fun calFor(y: Int, m: Int, d: Int): Calendar = Calendar.getInstance().apply {
        set(Calendar.YEAR, y); set(Calendar.MONTH, m - 1); set(Calendar.DAY_OF_MONTH, d)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    /** أقرب حدث جاي: (الاسم، الثواني الباقية). */
    fun nextEvent(city: City, m: Method, offMin: Int, now: Calendar): Pair<String, Long> {
        val today = dayTimes(city, m, offMin, now)
        val nowH = now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60.0 +
            now.get(Calendar.SECOND) / 3600.0
        val tomorrowCal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
        val tomorrow = dayTimes(city, m, offMin, tomorrowCal)
        for (i in labels.indices) {
            if (today[i] > nowH) {
                val secs = ((today[i] - nowH) * 3600.0).toLong()
                return Pair(labels[i], secs)
            }
        }
        val firstTomorrow = tomorrow[0]
        val secs = ((24.0 - nowH + firstTomorrow) * 3600.0).toLong()
        return Pair(labels[0], secs)
    }

    fun clockOf(secs: Long): String {
        val s = if (secs < 0) 0 else secs
        val h = s / 3600; val mn = (s % 3600) / 60; val sc = s % 60
        return arNum(String.format("%02d:%02d:%02d", h, mn, sc))
    }

    // تشغيل العدّاد — بيتوقف لما الشاشة تتقفل
    var tick: Runnable? = null
    val handler = Handler(Looper.getMainLooper())

    fun stopTick() {
        tick?.let { try { handler.removeCallbacks(it) } catch (t: Throwable) { } }
        tick = null
    }
}

/* ============================ الواجهة ============================ */

fun MainActivity.openImsakiya() {
    val host = window.decorView.findViewById<ViewGroup>(android.R.id.content) ?: return
    val tk = Palette.tokens(this)
    fun px(v: Int) = (v * resources.displayMetrics.density).toInt()
    val boldFace: android.graphics.Typeface = try {
        android.graphics.Typeface.create(
            android.graphics.Typeface.createFromAsset(assets, "fonts/Cairo.ttf"),
            android.graphics.Typeface.BOLD)
    } catch (t: Throwable) { android.graphics.Typeface.DEFAULT_BOLD }

    val sp = getSharedPreferences("mushaf_ims", Context.MODE_PRIVATE)
    var cityIdx = sp.getInt("city", 1).coerceIn(0, Imsakiya.cities.size - 1)
    var methodIdx = sp.getInt("method", 0).coerceIn(0, Imsakiya.methods.size - 1)
    var offMin = sp.getInt("off", 0)
    var lead = sp.getInt("lead", 10)
    var tab = 0
    val dayKey = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
        .format(java.util.Date())

    val bg = Color.rgb(0x0C, 0x2A, 0x21)
    val panel = Color.rgb(0x12, 0x33, 0x29)
    val card = Color.rgb(0xF7, 0xF1, 0xE1)
    val ink = Color.rgb(0x1B, 0x1B, 0x1B)
    val dim = Color.rgb(0x6B, 0x66, 0x58)
    val mint = Color.rgb(0x5F, 0xD9, 0xB0)
    val mintInk = Color.rgb(0x07, 0x24, 0x1C)
    val gold = Color.rgb(0xF5, 0xCF, 0x5B)
    val soft = Color.rgb(0xD8, 0xE8, 0xE0)

    fun round(r: Int, c: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = px(r).toFloat(); setColor(c)
    }

    fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            textDirection = View.TEXT_DIRECTION_RTL
            if (bold) typeface = boldFace
            includeFontPadding = false
        }

    val overlay = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(bg)
        setPadding(px(14), px(14), px(14), px(10))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        isClickable = true
    }

    // ---------- الهيدر ----------
    val head = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(tv("إمساكية رمضان", 20f, Color.WHITE, true),
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val close = tv("✕", 20f, soft, true).apply {
        gravity = Gravity.CENTER
        background = round(14, panel)
        setPadding(px(10), px(4), px(10), px(4))
        isClickable = true
        setOnClickListener { closeImsakiya(host, overlay) }
    }
    head.addView(close, LinearLayout.LayoutParams(px(42), px(38)))
    overlay.addView(head)

    val sub = tv("", 13f, soft)
    sub.setPadding(0, px(6), 0, px(4))
    overlay.addView(sub)

    // دوال الرسم معرّفة كمتغيرات عشان تُنادى قبل تعريفها
    var paintTabs: () -> Unit = { }
    var render: () -> Unit = { }

    // ---------- التابات ----------
    val tabsRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(0, px(6), 0, px(8))
    }
    val tabNames = arrayOf("اليوم", "الشهر", "العبادات", "الإعدادات")
    val tabViews = ArrayList<TextView>()
    for (i in tabNames.indices) {
        val t = tv(tabNames[i], 13f, soft, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(9), 0, px(9))
            isClickable = true
            setOnClickListener { tab = i; paintTabs(); render() }
        }
        tabViews.add(t)
        tabsRow.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { if (i > 0) marginEnd = px(6) })
    }
    overlay.addView(tabsRow)

    paintTabs = {
        for (i in tabViews.indices) {
            tabViews[i].background = round(13, if (i == tab) mint else panel)
            tabViews[i].setTextColor(if (i == tab) mintInk else soft)
        }
    }

    // ---------- المحتوى ----------
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, px(4), 0, px(10))
    }
    val scroll = ScrollView(this).apply {
        isFillViewport = true
        addView(content)
    }
    overlay.addView(scroll, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    fun addCard(v: View, bottom: Int = 9) {
        content.addView(v, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = px(bottom) })
    }

    fun newCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = round(20, card)
        setPadding(px(14), px(12), px(14), px(12))
    }

    fun rowLine(left: String, mid: String, right: String, mark: Boolean = false): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8), 0, px(8))
        }
        r.addView(tv(left, 14f, if (mark) mintInk else ink, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(tv(mid, 13f, dim),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(tv(right, 14f, if (mark) mintInk else ink, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (mark) r.background = round(12, Color.rgb(0xE4, 0xF7, 0xEF))
        return r
    }

    fun city(): Imsakiya.City = Imsakiya.cities[cityIdx]
    fun method(): Imsakiya.Method = Imsakiya.methods[methodIdx]

    fun chipRow(names: Array<String>, cur: Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        for (i in names.indices) {
            val on = i == cur
            val t = tv(names[i], 12f, if (on) mintInk else ink, true).apply {
                gravity = Gravity.CENTER
                setPadding(px(4), px(9), px(4), px(9))
                background = round(11, if (on) mint else Color.rgb(0xEC, 0xE6, 0xD4))
                isClickable = true
                setOnClickListener { onPick(i) }
            }
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (i > 0) marginEnd = px(5) })
        }
        content.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = px(9) })
    }

    fun sectionTitle(t: String) {
        val v = tv(t, 13f, gold, true)
        v.setPadding(0, px(6), 0, px(6))
        content.addView(v)
    }

    // ---------- تبويب اليوم ----------
    fun renderToday() {
        val now = Calendar.getInstance()
        val c = city(); val m = method()
        val times = Imsakiya.dayTimes(c, m, offMin, now)
        val next = Imsakiya.nextEvent(c, m, offMin, now)
        val cd = newCard()
        cd.addView(tv("باقي على " + next.first, 13f, dim, true))
        val big = tv(Imsakiya.clockOf(next.second), 40f, ink, true)
        big.setPadding(0, px(6), 0, px(6))
        cd.addView(big)
        cd.addView(tv("مدة الصيام " + Imsakiya.duration(times[5] - times[0]), 12f, dim))
        addCard(cd, 10)

        val grid = newCard()
        grid.addView(tv("مواقيت اليوم · " + c.name, 13f, dim, true))
        val nowH = now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60.0
        var nextIdx = -1
        for (i in times.indices) if (times[i] > nowH) { nextIdx = i; break }
        for (i in Imsakiya.labels.indices) {
            val mark = i == nextIdx
            grid.addView(rowLine(Imsakiya.hhmm(times[i]), "", Imsakiya.labels[i], mark))
        }
        addCard(grid, 10)

        // العدّاد الحي
        val tickView = big
        Imsakiya.stopTick()
        Imsakiya.tick = object : Runnable {
            override fun run() {
                try {
                    val n = Calendar.getInstance()
                    val nx = Imsakiya.nextEvent(c, m, offMin, n)
                    tickView.text = Imsakiya.clockOf(nx.second)
                    Imsakiya.handler.postDelayed(this, 1000)
                } catch (t: Throwable) {
                    Log.w("mushaf", "[mushaf] imsakiya tick failed", t)
                }
            }
        }
        Imsakiya.tick?.let { Imsakiya.handler.postDelayed(it, 1000) }
    }

    // ---------- تبويب الشهر ----------
    fun renderMonth() {
        val now = Calendar.getInstance()
        val state = Imsakiya.ramadanState(now)
        val hy = state.first
        val c = city(); val m = method()
        val head0 = newCard()
        head0.addView(tv("رمضان " + Imsakiya.arNum(hy) + " هـ", 15f, ink, true))
        head0.addView(tv(if (state.second > 0) "يوم " + Imsakiya.arNum(state.second) + " من رمضان"
        else "باقي " + Imsakiya.arNum(state.third) + " يوم على رمضان", 12f, dim))
        addCard(head0, 10)

        val table = newCard()
        table.addView(rowLine("المغرب", "الفجر", "اليوم", false))
        for (d in 1..Ramadan.daysInMonth(hy, 9)) {
            val g = Imsakiya.dayOfRamadan(hy, d)
            val cal = Imsakiya.calFor(g.first, g.second, g.third)
            val t = Imsakiya.dayTimes(c, m, offMin, cal)
            val label = (if (d >= 21) "◆ " else "") + Imsakiya.arNum(d) + " · " +
                Imsakiya.arNum(g.third) + "/" + Imsakiya.arNum(g.second)
            val r = rowLine(Imsakiya.hhmm(t[5]), Imsakiya.hhmm(t[1]), label,
                d == state.second)
            table.addView(r)
        }
        addCard(table, 10)
    }

    // ---------- تبويب العبادات ----------
    fun worshipGet(key: String, def: Boolean): Boolean =
        sp.getBoolean(dayKey + "_" + key, def)
    fun worshipSet(key: String, v: Boolean) {
        sp.edit().putBoolean(dayKey + "_" + key, v).apply()
    }

    fun renderWorship() {
        val prayers = arrayOf("الفجر", "الظهر", "العصر", "المغرب", "العشاء")
        val keys = arrayOf("fajr", "dhuhr", "asr", "maghrib", "isha")
        val wc = newCard()
        wc.addView(tv("صلوات اليوم", 14f, ink, true))
        for (i in prayers.indices) {
            val on = worshipGet(keys[i], false)
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(9), 0, px(9))
                isClickable = true
            }
            r.addView(tv(prayers[i], 14f, ink, true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val mark = tv(if (on) "✓" else "○", 16f, if (on) mintInk else dim, true).apply {
                gravity = Gravity.CENTER
                setPadding(px(8), px(2), px(8), px(2))
                if (on) background = round(10, mint)
            }
            r.addView(mark)
            r.setOnClickListener {
                val nv = !worshipGet(keys[i], false)
                worshipSet(keys[i], nv)
                render()
            }
            wc.addView(r)
        }
        addCard(wc, 10)

        val wird = sp.getInt(dayKey + "_wird", 0)
        val wc2 = newCard()
        wc2.addView(tv("ورد القرآن", 14f, ink, true))
        wc2.addView(tv(Imsakiya.arNum(wird) + " صفحة النهارده", 12f, dim))
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, px(8), 0, 0)
        }
        for (delta in intArrayOf(1, 2, 5)) {
            val b = tv("+" + Imsakiya.arNum(delta), 13f, mintInk, true).apply {
                gravity = Gravity.CENTER
                background = round(11, mint)
                setPadding(0, px(8), 0, px(8))
                isClickable = true
                setOnClickListener {
                    sp.edit().putInt(dayKey + "_wird", sp.getInt(dayKey + "_wird", 0) + delta).apply()
                    render()
                }
            }
            btns.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = px(6) })
        }
        wc2.addView(btns)
        addCard(wc2, 10)

        val sebha = sp.getInt(dayKey + "_sebha", 0)
        val sc = newCard()
        sc.addView(tv("السبحة", 14f, ink, true))
        sc.addView(tv(Imsakiya.arNum(sebha) + " تسبيحة", 12f, dim))
        val sbtn = tv("سبّح", 14f, mintInk, true).apply {
            gravity = Gravity.CENTER
            background = round(12, mint)
            setPadding(0, px(10), 0, px(10))
            isClickable = true
            setOnClickListener {
                sp.edit().putInt(dayKey + "_sebha", sp.getInt(dayKey + "_sebha", 0) + 1).apply()
                render()
            }
        }
        sc.addView(sbtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(8) })
        addCard(sc, 10)
    }

    // ---------- تبويب الإعدادات ----------
    fun renderSettings() {
        sectionTitle("المدينة")
        val names = Imsakiya.cities.map { it.name }.toTypedArray()
        // ٣ مدن في الصف عشان الأسماء الطويلة متتقطّعش
        var start = 0
        while (start < names.size) {
            val end = minOf(start + 3, names.size)
            val slice = names.copyOfRange(start, end)
            val cur = if (cityIdx in start until end) cityIdx - start else -1
            val base = start
            chipRow(slice, cur) { i ->
                cityIdx = base + i
                sp.edit().putInt("city", cityIdx).apply()
                render()
            }
            start = end
        }

        sectionTitle("طريقة الحساب")
        val mnames = Imsakiya.methods.map { it.name }.toTypedArray()
        for (i in mnames.indices) {
            val on = i == methodIdx
            val r = tv(mnames[i], 13f, if (on) mintInk else ink, on).apply {
                setPadding(px(12), px(10), px(12), px(10))
                background = round(12, if (on) mint else Color.rgb(0xEC, 0xE6, 0xD4))
                isClickable = true
                setOnClickListener { methodIdx = i; sp.edit().putInt("method", i).apply(); render() }
            }
            content.addView(r, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = px(6) })
        }

        sectionTitle("فرق التوقيت (دقيقة)")
        chipRow(arrayOf("-١٠", "-٥", "٠", "+٥", "+١٠"),
            (offMin / 5) + 2) { i ->
            offMin = (i - 2) * 5; sp.edit().putInt("off", offMin).apply(); render()
        }

        sectionTitle("التنبيه قبل المغرب")
        chipRow(arrayOf("٥", "١٠", "١٥", "٢٠"), lead / 5 - 1) { i ->
            lead = (i + 1) * 5; sp.edit().putInt("lead", lead).apply(); render()
        }

        sectionTitle("إعادة ضبط")
        val reset = tv("امسح بيانات الإمساكية والعبادات", 13f, ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(11), 0, px(11))
            background = round(13, Color.rgb(0xEC, 0xE6, 0xD4))
            isClickable = true
            setOnClickListener {
                sp.edit().clear().apply()
                cityIdx = 1; methodIdx = 0; offMin = 0; lead = 10
                render()
            }
        }
        content.addView(reset, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    render = {
        Imsakiya.stopTick()
        content.removeAllViews()
        val now = Calendar.getInstance()
        val st = Imsakiya.ramadanState(now)
        val (hy, hm, hd) = Imsakiya.hijri(now)
        val greg = java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale("ar", "EG"))
            .format(now.time)
        sub.text = (if (st.second > 0) "يوم " + Imsakiya.arNum(st.second) + " من رمضان · "
        else "باقي " + Imsakiya.arNum(st.third) + " يوم على رمضان · ") +
            Imsakiya.arNum(greg)
        when (tab) {
            0 -> renderToday()
            1 -> renderMonth()
            2 -> renderWorship()
            else -> renderSettings()
        }
        Log.i("mushaf", "[mushaf] imsakiya tab=" + tab + " city=" + cityIdx +
            " method=" + methodIdx + " off=" + offMin + " hijri=" + hy + "/" + hm + "/" + hd)
    }

    paintTabs()
    render()
    host.addView(overlay, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    Log.i("mushaf", "[mushaf] imsakiya open")
}

/** يقفل شاشة الإمساكية ويوقف العدّاد. */
fun MainActivity.closeImsakiya(host: ViewGroup, overlay: View) {
    Imsakiya.stopTick()
    try { host.removeView(overlay) } catch (t: Throwable) { }
    Log.i("mushaf", "[mushaf] imsakiya closed")
}
