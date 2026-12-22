package com.mushaf.reader

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * ثيم «المعلم الذكي» — مصدر واحد للألوان والجلاس.
 * أي شاشة جديدة تاخد ألوانها من هنا، عشان التعديل يبقى من مكان واحد.
 */
object Theme {
    /** الباليت الحالي — بيتظبط في MainActivity.onCreate من Palette.tokens()، فالثيم بيسري على كل الشاشات. */
    var pal: Palette = Palette.NAVY

    val light: Boolean
        get() = (0.299f * Color.red(pal.bg1) + 0.587f * Color.green(pal.bg1) +
            0.114f * Color.blue(pal.bg1)) / 255f > 0.55f

    val navyA: Int get() = pal.bg1
    val navyB: Int get() = pal.bg2
    val gold: Int get() = pal.gold
    val teal: Int get() = pal.teal
    val coral: Int get() = if (light) Color.rgb(0xD8, 0x53, 0x43) else Color.rgb(0xF2, 0x79, 0x6B)
    val lilac: Int get() = if (light) Color.rgb(0x6B, 0x4F, 0xC7) else Color.rgb(0xA9, 0x8B, 0xF5)
    val text: Int get() = pal.textPrimary
    val soft: Int get() = pal.textSecondary
    val onAccent: Int get() = pal.bg1

    /** خلفية شاشة المعلم الذكي: تدرّج كحلي + وهج بنفسجي فوق يمين وتركواز تحت شمال. */
    fun glowBg(ctx: Context): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun draw(c: android.graphics.Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                p.shader = android.graphics.LinearGradient(0f, 0f, w, h, navyA, navyB,
                    android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p)
                if (light) { p.shader = null; return }
                val r = w * 0.75f
                p.shader = android.graphics.RadialGradient(w * 0.92f, h * 0.06f, r,
                    intArrayOf(Color.argb(0x55, 0xA9, 0x8B, 0xF5), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), android.graphics.Shader.TileMode.CLAMP)
                c.drawCircle(w * 0.92f, h * 0.06f, r, p)
                p.shader = android.graphics.RadialGradient(w * 0.05f, h * 0.92f, r,
                    intArrayOf(Color.argb(0x44, 0x4F, 0xD8, 0xC4), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), android.graphics.Shader.TileMode.CLAMP)
                c.drawCircle(w * 0.05f, h * 0.92f, r, p)
                p.shader = null
            }
            override fun setAlpha(a: Int) { }
            override fun setColorFilter(cf: android.graphics.ColorFilter?) { }
            @Deprecated("x") override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }

    fun bg(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(navyA, navyB))

    /** ليكويد جلاس: زجاج شفاف + حد رفيع + حواف مدوّرة. */
    fun glass(ctx: Context, radiusDp: Int, fill: Int = 0x1AFFFFFF): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusDp * ctx.resources.displayMetrics.density
            setColor(fill)
            setStroke((ctx.resources.displayMetrics.density).toInt(), 0x33FFFFFF)
        }

    /** زرار جلاس: نفس الفكرة بس بحد أوضح شوية. */
    fun glassButton(ctx: Context, accent: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = 22 * ctx.resources.displayMetrics.density
            setColor(0x24FFFFFF)
            setStroke((ctx.resources.displayMetrics.density).toInt(), accent)
        }
}
