package com.mushaf.reader

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

/**
 * مواقيت الصلاة — حساب فلكي محلي بالكامل (مفيش نت ولا مكتبات خارجية).
 * طريقة الحساب: الهيئة المصرية العامة للمساحة (الفجر ١٩.٥°، العشاء ١٧.٥°)،
 * والعصر على مذهب الإمام الشافعي (ظل = ظل المثل).
 */
object Prayers {

    /** الموقع الافتراضي: شبرين/كفر الوكالة — الدقهلية. */
    const val DEFAULT_LAT = 30.68
    const val DEFAULT_LON = 31.30

    data class Times(
        val fajr: String, val sunrise: String, val dhuhr: String,
        val asr: String, val maghrib: String, val isha: String,
        val nextName: String, val nextIn: String
    )

    private fun d2r(d: Double) = d * PI / 180.0
    private fun r2d(r: Double) = r * 180.0 / PI

    /** اليوم اليولياني. */
    private fun julian(y: Int, m: Int, d: Int): Double {
        var yy = y; var mm = m
        if (mm <= 2) { yy -= 1; mm += 12 }
        val a = floor(yy / 100.0); val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (yy + 4716)) + floor(30.6001 * (mm + 1)) + d + b - 1524.5
    }

    /** ميل الشمس ومعادلة الزمن (تقريب NOAA كافٍ لدقة الدقيقة). */
    private fun sun(jd: Double): Pair<Double, Double> {
        val t = (jd - 2451545.0) / 36525.0
        val l0 = (280.46646 + t * (36000.76983 + t * 0.0003032)) % 360.0
        val m = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val c = sin(d2r(m)) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
                sin(d2r(2 * m)) * (0.019993 - 0.000101 * t) + sin(d2r(3 * m)) * 0.000289
        val trueLong = l0 + c
        val omega = 125.04 - 1934.136 * t
        val lambda = trueLong - 0.00569 - 0.00478 * sin(d2r(omega))
        val eps0 = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val eps = eps0 + 0.00256 * cos(d2r(omega))
        val dec = r2d(asin(sin(d2r(eps)) * sin(d2r(lambda))))
        val y = tan(d2r(eps / 2.0)).pow(2)
        val eot = 4.0 * r2d(y * sin(2 * d2r(l0)) - 2 * 0.016708634 * sin(d2r(m)) +
                4 * 0.016708634 * y * sin(d2r(m)) * cos(2 * d2r(l0)) -
                0.5 * y * y * sin(4 * d2r(l0)) - 1.25 * 0.016708634.pow(2) * sin(2 * d2r(m)))
        return Pair(dec, eot)
    }

    /** ساعة الزاوية لارتفاع معيّن (بالدرجات). null لو مش بيحصل في اليوم ده. */
    private fun hourAngle(lat: Double, dec: Double, alt: Double): Double? {
        val cosH = (sin(d2r(alt)) - sin(d2r(lat)) * sin(d2r(dec))) /
                (cos(d2r(lat)) * cos(d2r(dec)))
        if (cosH > 1.0 || cosH < -1.0) return null
        return r2d(acos(cosH)) / 15.0
    }

    private fun fmt(h: Double): String {
        if (h.isNaN() || h.isInfinite()) return "--:--"
        var x = ((h % 24.0) + 24.0) % 24.0
        var hh = x.toInt()
        var mm = ((x - hh) * 60.0).roundToInt()
        if (mm == 60) { mm = 0; hh = (hh + 1) % 24 }
        val h12 = when { hh == 0 -> 12; hh > 12 -> hh - 12; else -> hh }
        val suf = if (hh < 12) "ص" else "م"
        return String.format("%d:%02d %s", h12, mm, suf)
    }

    /** المواقيت بالساعات العشرية: فجر، شروق، ظهر، عصر، مغرب، عشاء. */
    fun raw(lat: Double = DEFAULT_LAT, lon: Double = DEFAULT_LON,
            cal: Calendar = Calendar.getInstance(TimeZone.getDefault())): DoubleArray =
        rawAngles(lat, lon, cal, 19.5, 17.5, 0)

    /** نفس الحساب بزوايا مخصصة — لإمساكية رمضان (٤ طرق حساب). */
    fun rawAngles(lat: Double, lon: Double, cal: Calendar,
                  fajrAngle: Double, ishaAngle: Double, ishaMinutes: Int): DoubleArray {
        val tzHours = cal.timeZone.getOffset(cal.timeInMillis).toDouble() / 3600000.0
        return Core.rawTimes(lat, lon, tzHours, cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
            fajrAngle, ishaAngle, ishaMinutes)
    }

    /** تنسيق ساعة عشرية لصيغة ٥:٤٤ (بأرقام عربية) — لاستخدام الواجهة. */
    fun clock(h: Double): String = fmt(h)

    fun times(lat: Double = DEFAULT_LAT, lon: Double = DEFAULT_LON,
              cal: Calendar = Calendar.getInstance(TimeZone.getDefault())): Times {
        val t = raw(lat, lon, cal)
        val fajr = t[0]
        val sunrise = t[1]
        val dhuhr = t[2]
        val asr = t[3]
        val maghrib = t[4]
        val isha = t[5]

        val nowH = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
        val list = listOf(
            "الفجر" to fajr, "الشروق" to sunrise, "الظهر" to dhuhr,
            "العصر" to asr, "المغرب" to maghrib, "العشاء" to isha)
        val next = list.firstOrNull { it.second > nowH } ?: list.first()
        var diff = next.second - nowH
        if (diff < 0) diff += 24.0
        val mins = (diff * 60).roundToInt()
        val inTxt = if (mins >= 60) "${mins / 60} س ${mins % 60} د" else "$mins د"
        return Times(fmt(fajr), fmt(sunrise), fmt(dhuhr), fmt(asr), fmt(maghrib), fmt(isha),
            next.first, inTxt)
    }
}
