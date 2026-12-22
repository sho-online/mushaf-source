package com.mushaf.reader

import android.content.Context

/**
 * باليتات التطبيق (٤ أوضاع): 0 كحلي، 1 كريمي، 2 ليلي، 3 حسب النظام.
 * كل سطح/نص جديد يقرأ من هنا بدل ما يكتب اللون مباشرة.
 */
class Palette(
    val bg1: Int, val bg2: Int,
    val surface: Int, val surface2: Int,
    val stroke: Int,
    val textPrimary: Int, val textSecondary: Int,
    val gold: Int, val teal: Int,
    val barBg: Int
) {
    companion object {
        const val PREFS = "mushaf_theme"
        const val KEY = "mode"
        const val KEY_HAPTIC = "haptics"
        const val KEY_ANIM = "anim"

        val NAVY = Palette(
            0xFF0A0F24.toInt(), 0xFF102A30.toInt(),
            0xFF0E142C.toInt(), 0xFF0A0F24.toInt(), 0x5AFFFFFF,
            0xFFFFFFFF.toInt(), 0xFFC0D0D0.toInt(),
            0xFFF2D07A.toInt(), 0xFF4FD8C4.toInt(), 0xE0142831.toInt())

        val CREAM = Palette(
            0xFFFBF7EA.toInt(), 0xFFF3E8CF.toInt(),
            0xFFFFFDF6.toInt(), 0xFFF7F0DE.toInt(), 0x33000000,
            0xFF1B2233.toInt(), 0xFF5A6372.toInt(),
            0xFFB08A3E.toInt(), 0xFF2E7D74.toInt(), 0xFFFFFDF6.toInt())

        // ليلي = أسود صريح (OLED) عشان يبان مختلف عن الكحلي بفرق واضح
        val NIGHT = Palette(
            0xFF000000.toInt(), 0xFF08090B.toInt(),
            0xFF0C0D10.toInt(), 0xFF050506.toInt(), 0x3AFFFFFF,
            0xFFEDEDED.toInt(), 0xFF9B9B9B.toInt(),
            0xFFD4B060.toInt(), 0xFF3FC0AE.toInt(), 0xF0000000.toInt())

        fun mode(ctx: Context): Int = ctx.getSharedPreferences(PREFS, 0).getInt(KEY, 0)
        fun setMode(ctx: Context, m: Int) {
            ctx.getSharedPreferences(PREFS, 0).edit().putInt(KEY, m).apply()
        }
        fun haptics(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREFS, 0).getBoolean(KEY_HAPTIC, true)
        fun setHaptics(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_HAPTIC, on).apply()
        }
        fun anim(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREFS, 0).getBoolean(KEY_ANIM, true)
        fun setAnim(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_ANIM, on).apply()
        }

        fun tokens(ctx: Context): Palette {
            var m = mode(ctx)
            if (m == 3) {
                val night = (ctx.resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                m = if (night) 2 else 1
            }
            return when (m) {
                1 -> CREAM
                2 -> NIGHT
                else -> NAVY
            }
        }
    }
}
