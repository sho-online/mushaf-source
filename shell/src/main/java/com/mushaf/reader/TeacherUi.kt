package com.mushaf.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * الشاشة الجديدة للمعلم الذكي — بناء كامل بالكود على تصميم إسلام المعتمد.
 * كل الأيقونات مرسومة Vector على Canvas (مفيش صور)، وكل النسب بتيجي من بيانات حقيقية.
 */
class TeacherUi(private val act: MainActivity, private val pal: Palette) {

    private val gold = Color.rgb(0xF2, 0xD0, 0x7A)
    private val teal = Color.rgb(0x4F, 0xD8, 0xC4)
    private val coral = Color.rgb(0xE8, 0x5B, 0x4A)
    private val purple = Color.rgb(0x7A, 0x6A, 0xD8)
    private val green = Color.rgb(0x27, 0x9E, 0x76)
    private val soft = Color.rgb(0xA9, 0xBE, 0xC2)
    private val white = Color.WHITE

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * act.resources.displayMetrics.density

    /** أول حرف صالح للعرض: يشيل «ال» التعريف ويوحّد الهمزات (الألف كانت بتترسم «١» أو «!»). */
    private fun initial(name: String): String {
        var n = name.trim()
        if (n.startsWith("ال") && n.length > 3) n = n.substring(2)
        if (n.isEmpty()) return "ا"
        val out = StringBuilder()
        for (ch in n) {
            if (out.length >= 2) break
            when (ch) {
                'أ', 'إ', 'آ', 'ٱ', 'ٲ', 'ٳ' -> out.append('ا')
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    /** خط واجهة عادي للأفاتار (خط المصحف بيرسم الألف زي «١»). */
    private val uiBold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    private fun t(s: CharSequence, size: Float, color: Int, bold: Boolean = false,
                  gravity: Int = Gravity.START): TextView = TextView(act).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        this.gravity = gravity
        includeFontPadding = false
    }

    private fun row(): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun col(): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        val ff = f.coerceIn(0f, 1f)
        val r = ((a shr 16 and 0xFF) * (1 - ff) + (b shr 16 and 0xFF) * ff).toInt()
        val g = ((a shr 8 and 0xFF) * (1 - ff) + (b shr 8 and 0xFF) * ff).toInt()
        val bl = ((a and 0xFF) * (1 - ff) + (b and 0xFF) * ff).toInt()
        return Color.argb(0xFF, r, g, bl)
    }

    private fun pill(text: String, fg: Int, bgAlpha: Int, size: Float = 10f): TextView =
        t(text, size, fg, true, Gravity.CENTER).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dpf(20f)
                setColor(Color.argb(bgAlpha, Color.red(fg), Color.green(fg), Color.blue(fg)))
                setStroke(dp(1), Color.argb(0x88, Color.red(fg), Color.green(fg), Color.blue(fg)))
            }
        }

    // ======================= الأيقونات (Vector على Canvas) =======================
    enum class Ic { WAVE, BOOK, MIC, DROP, TROPHY, LIST, BELL, STAR, PLAY, COMPASS, USER, HOME }

    inner class Icon(val kind: Ic, val color: Int, sizeDp: Int) : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpf(1.8f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        private val pf = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        init {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val s = Math.min(w, h)
            val ox = (w - s) / 2f; val oy = (h - s) / 2f
            fun x(v: Float) = ox + v * s
            fun y(v: Float) = oy + v * s
            when (kind) {
                Ic.WAVE -> {
                    val ph = Path()
                    ph.moveTo(x(0.08f), y(0.55f))
                    ph.lineTo(x(0.22f), y(0.55f))
                    ph.lineTo(x(0.32f), y(0.25f))
                    ph.lineTo(x(0.45f), y(0.8f))
                    ph.lineTo(x(0.58f), y(0.35f))
                    ph.lineTo(x(0.7f), y(0.62f))
                    ph.lineTo(x(0.8f), y(0.5f))
                    ph.lineTo(x(0.92f), y(0.5f))
                    c.drawPath(ph, p)
                }
                Ic.BOOK -> {
                    val ph = Path()
                    ph.moveTo(x(0.5f), y(0.24f))
                    ph.cubicTo(x(0.34f), y(0.14f), x(0.2f), y(0.16f), x(0.12f), y(0.2f))
                    ph.lineTo(x(0.12f), y(0.8f))
                    ph.cubicTo(x(0.24f), y(0.74f), x(0.38f), y(0.76f), x(0.5f), y(0.86f))
                    ph.cubicTo(x(0.62f), y(0.76f), x(0.76f), y(0.74f), x(0.88f), y(0.8f))
                    ph.lineTo(x(0.88f), y(0.2f))
                    ph.cubicTo(x(0.8f), y(0.16f), x(0.66f), y(0.14f), x(0.5f), y(0.24f))
                    c.drawPath(ph, p)
                    c.drawLine(x(0.5f), y(0.24f), x(0.5f), y(0.86f), p)
                }
                Ic.MIC -> {
                    val r = RectF(x(0.38f), y(0.14f), x(0.62f), y(0.56f))
                    c.drawRoundRect(r, s * 0.12f, s * 0.12f, p)
                    val ph = Path()
                    ph.moveTo(x(0.24f), y(0.48f))
                    ph.cubicTo(x(0.26f), y(0.72f), x(0.38f), y(0.8f), x(0.5f), y(0.8f))
                    ph.cubicTo(x(0.62f), y(0.8f), x(0.74f), y(0.72f), x(0.76f), y(0.48f))
                    c.drawPath(ph, p)
                    c.drawLine(x(0.5f), y(0.8f), x(0.5f), y(0.9f), p)
                }
                Ic.DROP -> {
                    val ph = Path()
                    ph.moveTo(x(0.5f), y(0.12f))
                    ph.cubicTo(x(0.72f), y(0.4f), x(0.8f), y(0.56f), x(0.8f), y(0.66f))
                    ph.cubicTo(x(0.8f), y(0.84f), x(0.66f), y(0.92f), x(0.5f), y(0.92f))
                    ph.cubicTo(x(0.34f), y(0.92f), x(0.2f), y(0.84f), x(0.2f), y(0.66f))
                    ph.cubicTo(x(0.2f), y(0.56f), x(0.28f), y(0.4f), x(0.5f), y(0.12f))
                    c.drawPath(ph, p)
                }
                Ic.TROPHY -> {
                    val cup = Path()
                    cup.moveTo(x(0.32f), y(0.16f))
                    cup.lineTo(x(0.68f), y(0.16f))
                    cup.lineTo(x(0.68f), y(0.44f))
                    cup.cubicTo(x(0.68f), y(0.6f), x(0.58f), y(0.66f), x(0.5f), y(0.66f))
                    cup.cubicTo(x(0.42f), y(0.66f), x(0.32f), y(0.6f), x(0.32f), y(0.44f))
                    cup.close()
                    c.drawPath(cup, p)
                    c.drawLine(x(0.5f), y(0.66f), x(0.5f), y(0.82f), p)
                    c.drawLine(x(0.34f), y(0.88f), x(0.66f), y(0.88f), p)
                }
                Ic.LIST -> {
                    for (i in 0..2) {
                        val yy = y(0.25f + i * 0.25f)
                        c.drawCircle(x(0.18f), yy, s * 0.035f, pf)
                        c.drawLine(x(0.32f), yy, x(0.88f), yy, p)
                    }
                }
                Ic.BELL -> {
                    val ph = Path()
                    ph.moveTo(x(0.26f), y(0.66f))
                    ph.cubicTo(x(0.3f), y(0.58f), x(0.3f), y(0.46f), x(0.32f), y(0.38f))
                    ph.cubicTo(x(0.36f), y(0.22f), x(0.64f), y(0.22f), x(0.68f), y(0.38f))
                    ph.cubicTo(x(0.7f), y(0.46f), x(0.7f), y(0.58f), x(0.74f), y(0.66f))
                    ph.close()
                    c.drawPath(ph, p)
                    c.drawLine(x(0.44f), y(0.76f), x(0.56f), y(0.76f), p)
                }
                Ic.STAR -> {
                    val ph = Path()
                    for (i in 0..9) {
                        val ang = Math.toRadians(-90.0 + i * 36.0)
                        val rr = if (i % 2 == 0) 0.40f else 0.17f
                        val px = x(0.5f + (rr * Math.cos(ang)).toFloat())
                        val py = y(0.5f + (rr * Math.sin(ang)).toFloat())
                        if (i == 0) ph.moveTo(px, py) else ph.lineTo(px, py)
                    }
                    ph.close()
                    c.drawPath(ph, p)
                }
                Ic.PLAY -> {
                    val ph = Path()
                    ph.moveTo(x(0.34f), y(0.22f))
                    ph.lineTo(x(0.78f), y(0.5f))
                    ph.lineTo(x(0.34f), y(0.78f))
                    ph.close()
                    c.drawPath(ph, pf)
                }
                Ic.COMPASS -> {
                    c.drawCircle(x(0.5f), y(0.5f), s * 0.36f, p)
                    val ph = Path()
                    ph.moveTo(x(0.62f), y(0.38f))
                    ph.lineTo(x(0.54f), y(0.54f))
                    ph.lineTo(x(0.38f), y(0.62f))
                    ph.lineTo(x(0.46f), y(0.46f))
                    ph.close()
                    c.drawPath(ph, pf)
                }
                Ic.USER -> {
                    c.drawCircle(x(0.5f), y(0.34f), s * 0.15f, p)
                    val r = RectF(x(0.24f), y(0.58f), x(0.76f), y(0.92f))
                    c.drawArc(r, 180f, 180f, false, p)
                }
                Ic.HOME -> {
                    val ph = Path()
                    ph.moveTo(x(0.16f), y(0.5f))
                    ph.lineTo(x(0.5f), y(0.2f))
                    ph.lineTo(x(0.84f), y(0.5f))
                    c.drawPath(ph, p)
                    c.drawRect(x(0.28f), y(0.5f), x(0.72f), y(0.84f), p)
                }
            }
        }
    }

    // ======================= رسومات مساعدة =======================
    /** حلقات النور حول زرار التشغيل. */
    inner class Rings(val color: Int) : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpf(1.6f)
        }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val base = Math.min(width, height) / 2f
            for (i in 0..2) {
                val a = 90 - i * 28
                p.color = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
                c.drawCircle(cx, cy, base * (0.56f + i * 0.16f), p)
            }
        }
    }

    /** مسار التقدّم: خط رمادي + تعبئة بنفس النسبة + دواير بتتلوّن حسب النسبة. */
    inner class ProgressPath(val ratio: Float) : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        override fun onDraw(c: Canvas) {
            val r = ratio.coerceIn(0f, 1f)
            val n = 5
            val y = height * 0.5f
            val x0 = dpf(10f); val x1 = width - dpf(10f)
            p.strokeWidth = dpf(4f)
            p.color = Color.argb(0x44, 0xFF, 0xFF, 0xFF)
            c.drawLine(x0, y, x1, y, p)
            p.strokeWidth = dpf(5f)
            p.color = teal
            c.drawLine(x0, y, x0 + (x1 - x0) * r, y, p)
            for (i in 0 until n) {
                val pos = i / (n - 1f)
                val x = x0 + (x1 - x0) * pos
                f.color = if (pos <= r + 0.0001f) gold else Color.argb(0x88, 0xFF, 0xFF, 0xFF)
                c.drawCircle(x, y, dpf(5.5f), f)
            }
        }
    }

    /** حلقة نسبة مئوية. */
    inner class RingPercent(val ratio: Float) : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpf(6f)
            strokeCap = Paint.Cap.ROUND
        }
        private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        override fun onDraw(c: Canvas) {
            val r = Math.min(width, height) / 2f - dpf(7f)
            val cx = width / 2f; val cy = height / 2f
            val box = RectF(cx - r, cy - r, cx + r, cy + r)
            p.color = Color.argb(0x33, 0xFF, 0xFF, 0xFF)
            c.drawArc(box, 0f, 360f, false, p)
            p.color = gold
            c.drawArc(box, -90f, 360f * ratio.coerceIn(0f, 1f), false, p)
            tx.color = white
            tx.textSize = dpf(11f)
            val pct = Math.round(ratio.coerceIn(0f, 1f) * 100)
            c.drawText("%" + pct, cx, cy + dpf(4f), tx)
        }
    }

    /** شريط تقدّم خطي بسيط (بدل المستطيلات الفاضية). */
    inner class LineBar(val ratio: Float, val color: Int) : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        override fun onDraw(c: Canvas) {
            val y = height * 0.5f
            p.strokeWidth = dpf(7f)
            p.color = Color.argb(0x66, 0x00, 0x00, 0x00)
            c.drawLine(dpf(4f), y, width - dpf(4f), y, p)
            p.color = color
            val w = (width - dpf(8f)) * ratio.coerceIn(0f, 1f)
            if (w > dpf(2f)) c.drawLine(dpf(4f), y, dpf(4f) + w, y, p)
        }
    }

    /** صورة الشيخ البديلة: دايرة بحرف الاسم. */
    private fun sheikhCircle(name: String, sizeDp: Int): View {
        val box = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(blend(gold, Color.WHITE, 0.25f))
                setStroke(dp(1), Color.argb(0xFF, 0xF2, 0xD0, 0x7A))
            }
        }
        box.addView(t(initial(name), 10.5f, Color.rgb(0x1A, 0x14, 0x00), true, Gravity.CENTER).apply {
            typeface = uiBold
        },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        box.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return box
    }

    // ======================= الشاشة =======================
    fun build(visibleH: Int, userName: String, notices: List<String>, startLine: String,
              ayatLine: String, hifzLine: String, hifzRatio: Float,
              wirdDone: Int, wirdTarget: Int, wirdPct: Float, reciters: List<String>,
              onStart: () -> Unit, onWird: () -> Unit, onTasmi3: () -> Unit, onHifz: () -> Unit,
              onSheikh: () -> Unit, onProgress: () -> Unit, onIndex: () -> Unit,
              onBell: () -> Unit, onClose: () -> Unit): View {

        val root = FrameLayout(act).apply { clipChildren = false }
        // خلفية متدرجة + وهج
        root.addView(object : View(act) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: Canvas) {
                p.shader = LinearGradient(0f, 0f, 0f, height.toFloat(),
                    Color.rgb(0x0A, 0x1A, 0x20), Color.rgb(0x07, 0x0F, 0x14),
                    Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
                p.shader = android.graphics.RadialGradient(width * 0.85f, height * 0.05f,
                    width * 0.9f, intArrayOf(Color.argb(0x44, 0x4F, 0xD8, 0xC4), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(width * 0.85f, height * 0.05f, width * 0.9f, p)
                p.shader = android.graphics.RadialGradient(width * 0.05f, height * 0.3f,
                    width * 0.7f, intArrayOf(Color.argb(0x22, 0xF2, 0xD0, 0x7A), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(width * 0.05f, height * 0.3f, width * 0.7f, p)
            }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val page = col().apply { setPadding(dp(14), dp(12), dp(14), dp(10)) }
        val scroll = ScrollView(act).apply { isFillViewport = true }

        // ---------- الهيدر ----------
        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val titleBox = col().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleBox.addView(t("المعلم الذكي", 21f, gold, true, Gravity.END))
        titleBox.addView(t("كل حاجة في مكان واحد", 11f, soft, false, Gravity.END))
        head.addView(titleBox)

        val userPill = row().apply {
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dpf(24f)
                setColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
        }
        val av = t(if (userName.isEmpty()) "ا" else initial(userName), 9.5f,
            Color.rgb(0x1A, 0x14, 0x00), true, Gravity.CENTER).apply {
            typeface = uiBold
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(gold) }
        }
        val avBox = FrameLayout(act)
        avBox.addView(av, FrameLayout.LayoutParams(dp(24), dp(24)))
        avBox.addView(View(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.rgb(0x3F, 0xD6, 0x8A))
            }
        }, FrameLayout.LayoutParams(dp(9), dp(9)).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            marginStart = dp(1)
            bottomMargin = dp(1)
        })
        userPill.addView(avBox, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(6) })
        val uTxt = col()
        uTxt.addView(t("أهلاً بك", 8.5f, soft))
        uTxt.addView(t(if (userName.isEmpty()) "صديقي" else userName, 10f, white, true))
        userPill.addView(uTxt)
        head.addView(userPill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(8) })

        val bell = FrameLayout(act)
        bell.addView(Icon(Ic.BELL, gold, 22), FrameLayout.LayoutParams(dp(22), dp(22)).apply {
            gravity = Gravity.CENTER
        })
        if (notices.isNotEmpty()) bell.addView(t("" + notices.size, 8f, Color.rgb(0x1A, 0x0A, 0x08), true,
            Gravity.CENTER).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.rgb(0xF2, 0x79, 0x6B))
            }
        }, FrameLayout.LayoutParams(dp(14), dp(14)).apply { gravity = Gravity.TOP or Gravity.END })
        bell.setOnClickListener { onBell() }
        head.addView(bell, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(8) })

        val compass = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x44, 0xFF, 0xFF, 0xFF))
            }
        }
        compass.addView(t("✕", 13f, soft, true, Gravity.CENTER), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        compass.setOnClickListener { onClose() }
        head.addView(compass, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(8) })
        page.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---------- ابدأ من هنا ----------
        val startCard = FrameLayout(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TR_BL,
                intArrayOf(blend(Color.rgb(0x0A, 0x1A, 0x20), teal, 0.30f),
                    blend(Color.rgb(0x0A, 0x1A, 0x20), coral, 0.18f))).apply {
                cornerRadius = dpf(26f)
                setStroke(dp(1), Color.argb(0x66, 0x4F, 0xD8, 0xC4))
            }
            setOnClickListener { onStart() }
        }
        val playBox = FrameLayout(act)
        playBox.addView(Rings(coral), FrameLayout.LayoutParams(dp(110), dp(110)).apply {
            gravity = Gravity.CENTER
        })
        val play = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(coral)
            }
        }
        play.addView(Icon(Ic.PLAY, Color.rgb(0x2A, 0x0A, 0x06), 30), FrameLayout.LayoutParams(
            dp(30), dp(30)).apply { gravity = Gravity.CENTER })
        playBox.addView(play, FrameLayout.LayoutParams(dp(62), dp(62)).apply { gravity = Gravity.CENTER })
        startCard.addView(playBox, FrameLayout.LayoutParams(dp(120), dp(120)).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            marginStart = dp(2)
        })
        val startTexts = col().apply {
            setPadding(dp(10), dp(14), dp(6), dp(14))
        }
        startTexts.addView(t("ابدأ من هنا", 20f, white, true))
        startTexts.addView(t(startLine, 11f, soft))
        val chips = row().apply { setPadding(0, dp(8), 0, 0) }
        chips.addView(pill("استئناف الحفظ", gold, 0x33, 9.5f))
        if (ayatLine.isNotEmpty()) chips.addView(pill(ayatLine, white, 0x1F, 9.5f).apply {
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(6)
        })
        startTexts.addView(chips)
        startCard.addView(startTexts, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginStart = dp(110)
            marginEnd = dp(8)
        })
        page.addView(startCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(112)).apply { topMargin = dp(12) })

        // ---------- تقدّم الحفظ ----------
        val prog = FrameLayout(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TR_BL,
                intArrayOf(blend(Color.rgb(0x0A, 0x1A, 0x20), teal, 0.22f),
                    blend(Color.rgb(0x0A, 0x1A, 0x20), teal, 0.06f))).apply {
                cornerRadius = dpf(24f)
                setStroke(dp(1), Color.argb(0x55, 0x4F, 0xD8, 0xC4))
            }
            setOnClickListener { onProgress() }
        }
        val progTexts = col().apply { setPadding(dp(14), dp(12), dp(14), dp(8)) }
        val progTop = row()
        progTop.addView(t("تقدّم الحفظ", 14f, white, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        progTop.addView(pill(Math.round(hifzRatio * 100).toString() + "% من السورة", teal, 0x33, 9f))
        progTexts.addView(progTop)
        progTexts.addView(t(hifzLine, 10f, soft))
        prog.addView(progTexts, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP
        })
        prog.addView(ProgressPath(hifzRatio), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(28)).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginStart = dp(14); marginEnd = dp(14); topMargin = dp(18)
        })
        val goBtn = pill("واصل التقدّم نحو هدفك", teal, 0x22, 9f)
        goBtn.setOnClickListener { onProgress() }
        prog.addView(goBtn, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            marginEnd = dp(12); bottomMargin = dp(10)
        })
        page.addView(prog, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(118)).apply { topMargin = dp(10) })

        // ---------- كروت ملوّنة ----------
        fun colorCard(accent: Int, h: Int, title: String, sub: String, ic: Ic,
                      btnText: String?, visual: View?, onTap: () -> Unit): FrameLayout {
            val card = FrameLayout(act).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TR_BL,
                    intArrayOf(blend(accent, Color.BLACK, 0.25f), blend(accent, Color.BLACK, 0.55f))).apply {
                    cornerRadius = dpf(24f)
                    setStroke(dp(1), Color.argb(0x66, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                setOnClickListener { onTap() }
            }
            val badge = FrameLayout(act).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(12f)
                    setColor(Color.argb(0x33, 0xFF, 0xFF, 0xFF))
                    setStroke(dp(1), Color.argb(0x55, 0xFF, 0xFF, 0xFF))
                }
            }
            badge.addView(Icon(ic, white, 18), FrameLayout.LayoutParams(dp(18), dp(18)).apply {
                gravity = Gravity.CENTER
            })
            card.addView(badge, FrameLayout.LayoutParams(dp(34), dp(34)).apply {
                gravity = Gravity.TOP or Gravity.START
                marginStart = dp(10); topMargin = dp(10)
            })
            val texts = col().apply { setPadding(dp(12), dp(10), dp(52), dp(0)) }
            texts.addView(t(title, 13.5f, white, true))
            texts.addView(t(sub, 9.5f, Color.argb(0xD0, 0xFF, 0xFF, 0xFF)))
            card.addView(texts, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP
            })
            if (visual != null) card.addView(visual, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(if (h > 140) 46 else 34)).apply {
                gravity = Gravity.CENTER
                marginStart = dp(10); marginEnd = dp(10); topMargin = dp(14)
            })
            if (btnText != null) {
                val b = pill(btnText, white, 0x2E, 8.5f)
                b.setOnClickListener { onTap() }
                card.addView(b, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(8)
                })
            }
            card.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(h)).apply { bottomMargin = dp(8) }
            return card
        }

        val gridA = col()
        val gridB = col()
        gridA.addView(colorCard(coral, 150, "التسميع", "٧ آيات للمراجعة", Ic.WAVE,
            "سجّل تسميعك", Icon(Ic.WAVE, Color.argb(0xCC, 0xFF, 0xFF, 0xFF), 30)) { onTasmi3() })
        val sheikhRow = row().apply { gravity = Gravity.CENTER }
        for (r in reciters.take(3)) {
            val box = col().apply { gravity = Gravity.CENTER }
            box.addView(sheikhCircle(r, 34))
            box.addView(t(r, 7.5f, Color.argb(0xD0, 0xFF, 0xFF, 0xFF), false, Gravity.CENTER))
            sheikhRow.addView(box, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        gridA.addView(colorCard(purple, 150, "اختيار الشيخ",
            reciters.take(3).joinToString(" · "), Ic.STAR, null, sheikhRow) { onSheikh() })
        gridB.addView(colorCard(gold, 150, "الورد اليومي",
            "" + wirdDone + " من " + wirdTarget + " صفحة", Ic.DROP, null,
            RingPercent(wirdPct)) { onWird() })
        gridB.addView(colorCard(green, 150, "التحفيظ",
            hifzLine + " · " + Math.round(hifzRatio * 100) + "%", Ic.BOOK, null,
            ProgressPath(hifzRatio)) { onHifz() })
        val grid = row().apply { gravity = Gravity.TOP }
        grid.addView(gridB, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = dp(4) })
        grid.addView(gridA, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginStart = dp(4) })
        page.addView(grid, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---------- فهرس السور + الإشعارات ----------
        fun wideCard(title: String, sub: String, ic: Ic, accent: Int, onTap: () -> Unit): FrameLayout {
            val card = FrameLayout(act).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TR_BL,
                    intArrayOf(blend(Color.rgb(0x0A, 0x1A, 0x20), accent, 0.20f),
                        blend(Color.rgb(0x0A, 0x1A, 0x20), accent, 0.06f))).apply {
                    cornerRadius = dpf(22f)
                    setStroke(dp(1), Color.argb(0x55, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                setOnClickListener { onTap() }
            }
            val b = FrameLayout(act).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(12f)
                    setColor(Color.argb(0x2E, 0xFF, 0xFF, 0xFF))
                }
            }
            b.addView(Icon(ic, accent, 18), FrameLayout.LayoutParams(dp(18), dp(18)).apply {
                gravity = Gravity.CENTER
            })
            card.addView(b, FrameLayout.LayoutParams(dp(34), dp(34)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                marginStart = dp(10)
            })
            val tx = col().apply { setPadding(dp(12), dp(10), dp(54), dp(10)) }
            tx.addView(t(title, 13f, white, true))
            tx.addView(t(sub, 9.5f, soft))
            card.addView(tx, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_VERTICAL
            })
            card.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(8) }
            return card
        }
        page.addView(wideCard("فهرس السور", "١١٤ سورة · بيفتح على اللي انت فيها", Ic.LIST, gold) { onIndex() })
        page.addView(wideCard("إشعارات المعلم",
            if (notices.isEmpty()) "مفيش إشعارات جديدة" else notices.take(2).joinToString(" · "),
            Ic.BELL, teal) { onBell() })

        page.addView(t("إنتاج شركة شو · تطوير إسلام طارق عبد المؤمن", 8f,
            Color.argb(0x99, 0xC0, 0xD0, 0xD0), false, Gravity.CENTER).apply {
            setPadding(0, dp(6), 0, dp(2))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT))

        scroll.addView(page)
        root.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, visibleH))
        return root
    }
}
