package com.mushaf.reader

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * شاشة «المعلم الذكي» (البوابة بالكروت) وشاشة «مسار الورد» — من التصميمين المعتمدين
 * g-البوابة-جريد و g-مسار-الورد. كل حاجة programmatic زي باقي التطبيق.
 */
class SmartUi(private val act: Activity, private val wird: Wird) {

    private val dm = act.resources.displayMetrics
    private fun dp(v: Int): Int = (v * dm.density).toInt()

    /** الثيم الحالي: كل لون في الشاشات دي بيتقرأ من الباليت. */
    private val pal = Palette.tokens(act)
    private val light = ((0.299f * Color.red(pal.bg1) + 0.587f * Color.green(pal.bg1) +
        0.114f * Color.blue(pal.bg1)) / 255f) > 0.55f
    private val navyA = pal.bg1
    private val navyB = pal.bg2
    private val soft = pal.textSecondary
    private val white = pal.textPrimary
    private val gold = pal.gold
    private val teal = pal.teal
    private val coral = if (light) Color.rgb(0xD8, 0x53, 0x43) else Color.rgb(0xF2, 0x79, 0x6B)
    private val purple = if (light) Color.rgb(0x6B, 0x4F, 0xC7) else Color.rgb(0xA9, 0x8B, 0xF5)

    private fun screenBg(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(navyA, navyB))

    /** وهج بنفسجي + تركواز في الأركان فوق التدرّج — زي الموك أب. */
    private fun glow(): View = object : View(act) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: android.graphics.Canvas) {
            if (light) return
            val r = width * 0.75f
            p.shader = android.graphics.RadialGradient(width * 0.92f, height * 0.06f, r,
                intArrayOf(Color.argb(0x55, 0xA9, 0x8B, 0xF5), Color.TRANSPARENT),
                floatArrayOf(0f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(width * 0.92f, height * 0.06f, r, p)
            p.shader = android.graphics.RadialGradient(width * 0.05f, height * 0.92f, r,
                intArrayOf(Color.argb(0x44, 0x4F, 0xD8, 0xC4), Color.TRANSPARENT),
                floatArrayOf(0f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(width * 0.05f, height * 0.92f, r, p)
            p.shader = null
        }
    }

    private fun glass(radius: Int = 28, fill: Int = 0x1AFFFFFF): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(pal.surface2, pal.surface)).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), pal.stroke)
        }

    private fun t(text: String, size: Float, color: Int, bold: Boolean = false,
                  align: Int = Gravity.START): TextView = TextView(act).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        gravity = align or Gravity.CENTER_VERTICAL
        textDirection = View.TEXT_DIRECTION_RTL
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

    private fun dot(size: Int, color: Int): View = View(act).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun pad(v: View, l: Int, t: Int, r: Int, b: Int): View {
        v.setPadding(dp(l), dp(t), dp(r), dp(b)); return v
    }

    private fun circleSize(v: View, size: Int): View {
        v.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); return v
    }

    // ============================ البوابة ============================

    fun gateway(visibleH: Int, onStart: () -> Unit, onWird: () -> Unit,
                onTasmi3: () -> Unit, onHifz: () -> Unit, onSheikh: () -> Unit,
                onSoon: (String) -> Unit, onClose: () -> Unit): View {
        val root = FrameLayout(act).apply { background = screenBg() }
        root.addView(glow(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val page = col().apply {
            setPadding(dp(14), dp(14), dp(14), 0)
        }

        val head = col().apply {
            gravity = Gravity.END
            setPadding(0, dp(2), dp(4), dp(8))
        }
        head.addView(t("المعلم الذكي", 22f, white, true, Gravity.END))
        head.addView(t("كل حاجة في مكان واحد", 12.5f, soft, false, Gravity.END))
        head.addView(closeX(onClose), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(30)).apply { topMargin = dp(2) })
        page.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(act).apply { isFillViewport = true }
        val body = col().apply { setPadding(0, 0, 0, dp(10)) }

        // ---- كارت «ابدأ من هنا» ----
        val startCard = FrameLayout(act)
        val startRow = row().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
        val play = FrameLayout(act).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(coral) }
            addView(View(act).apply { }, LinearLayout.LayoutParams(dp(1), dp(1)))
            val tri = PlayTriangle(act)
            addView(tri, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            setOnClickListener { onStart() }
            isClickable = true
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = "ابدأ من هنا"
        }
        startRow.addView(circleSize(play, 54))
        val startTexts = col().apply {
            setPadding(dp(12), 0, dp(10), 0)
            addView(t("ابدأ من هنا", 18f, white, true))
            addView(t("من آخر وقفة وقفت عندها", 12f, soft))
        }
        startRow.addView(startTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        applyGlass(startCard, 30)
        startCard.addView(startRow)
        markClickable(startCard, "ابدأ من هنا — من آخر وقفة وقفت عندها") { onStart() }
        body.addView(startCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(84)).apply { bottomMargin = dp(10) })

        // ---- شبكة الكروت: عمودين ----
        val grid = row().apply { gravity = Gravity.TOP }
        val colA = col()
        val colB = col()
        val wHalf = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

        colA.addView(gCard("التسميع", "٧ آيات للمراجعة", coral, WaveBars(act, coral)) { onTasmi3() })
        colA.addView(gCard("اختيار الشيخ", "الحصري · عبد الباسط · شيوخ", gold,
            SheikhDots(act, gold, coral, teal)) { onSheikh() })

        colB.addView(gCard("الورد اليومي", wirdLine(), gold,
            RingView(act, wirdPercent(), gold, white)) { onWird() })
        colB.addView(gCard("التحفيظ", "البقرة · صفحة " + PageStore.PAGE_COUNT.let { ar(it) }, teal,
            BarView(act, 0.62f, teal)) { onHifz() })

        grid.addView(colB, wHalf)
        grid.addView(colA, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        body.addView(grid)
        // الكارت الخامس بعرض الصف — مش لوحده في نص صف
        body.addView(gCard("تقدّم الحفظ", "الجزء ٣٠ · لسه فاضي", teal,
            BarView(act, 0.62f, teal), 96) { onSoon("تقدّم الحفظ — جاي بعد ما التحفيظ يتنفّذ") })
        scroll.addView(body)
        page.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- شريط سفلي ----
        val nav = FrameLayout(act)
        val navRow = row().apply { setPadding(dp(10), dp(6), dp(10), dp(6)) }
        val items = arrayOf("أنا", "الورد", "التحفيظ", "الرئيسية", "المعلم")
        for (i in items.indices) {
            val active = i == 4
            val cell = col().apply {
                gravity = Gravity.CENTER
                addView(dot(if (active) 12 else 10, if (active) teal else Color.rgb(0xDD, 0xE6, 0xE6)))
                val tabLabel = t(items[i], 9.5f, if (active) teal else soft, active, Gravity.CENTER)
                addView(tabLabel)
                markClickable(tabLabel, items[i]) {
                    android.util.Log.i("mushaf", "[mushaf] gateway tab tap=" + items[i])
                    when (items[i]) {
                        "الرئيسية" -> onClose()
                        "الورد" -> onWird()
                        "التحفيظ" -> onHifz()
                        "المعلم" -> android.util.Log.i("mushaf", "[mushaf] gateway tab tap=المعلم already")
                        else -> onSoon(items[i] + " — جاي في تحديث")
                    }
                }
                markClickable(this, items[i]) {
                    android.util.Log.i("mushaf", "[mushaf] gateway tab tap=" + items[i])
                    when (items[i]) {
                        "الرئيسية" -> onClose()
                        "الورد" -> onWird()
                        "التحفيظ" -> onHifz()
                        "المعلم" -> android.util.Log.i("mushaf", "[mushaf] gateway tab tap=المعلم already")
                        else -> onSoon(items[i] + " — جاي في تحديث")
                    }
                }
            }
            navRow.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        applyGlass(nav, 28)
        nav.addView(navRow)
        page.addView(nav, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(6); marginStart = dp(6); marginEnd = dp(6) })

        val credit = t("إنتاج شركة شو · تطوير إسلام طارق عبد المؤمن", 8f,
            Color.argb(0x99, 0xC0, 0xD0, 0xD0), false, Gravity.CENTER)
        page.addView(credit, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(20)).apply { bottomMargin = dp(4) })

        root.addView(page, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, visibleH))
        // قائمة التمرير بتاخد الارتفاع الباقي فعليًا (الوزن في LinearLayout كان بيرجع صفر)
        root.post {
            val rest = page.height - head.height - nav.measuredHeight - credit.height - dp(20)
            if (rest > 0) {
                (scroll.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.height = rest
                    lp.weight = 0f
                    scroll.layoutParams = lp
                }
            }
            android.util.Log.i("mushaf", "[mushaf] gateway layout page=" + page.height +
                " head=" + head.height + " scroll=" + scroll.height + " nav=" + nav.height +
                " credit=" + credit.height)
        }
        root.post {
            var n = 0
            val sb = StringBuilder()
            fun walk(v: View) {
                if (v is FrameLayout && v.tag == "gcard") {
                    n++
                    sb.append(v.width).append("x").append(v.height).append(" ")
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(root)
            android.util.Log.i("mushaf", "[mushaf] gateway cards=" + n + " sizes=" + sb)
        }
        return root
    }

    /** زر ✕ موحّد لقفل أي شاشة فرعية. */
    private fun closeX(onTap: () -> Unit): View = TextView(act).apply {
        text = "✕"
        textSize = 18f
        setTextColor(Color.rgb(0xC0, 0xD0, 0xD0))
        gravity = Gravity.CENTER or Gravity.START
        setPadding(0, 0, dp(4), 0)
        markClickable(this, "إغلاق") { onTap() }
    }

    private fun wirdPercent(): Float {
        val done = wird.doneToday()
        val target = wird.amount.coerceAtLeast(1)
        return (done.toFloat() / target).coerceIn(0f, 1f)
    }

    private fun wirdLine(): String {
        val done = wird.doneToday()
        val target = wird.amount.coerceAtLeast(1)
        return ar(done) + " من " + ar(target) + " صفحة"
    }


    /**
     * ليكويد جلاس حقيقي: طبقة خلفية بمقاس الشاشة تُرسم بإحداثيات الشاشة نفسها،
     * عليها RenderEffect blur (API 31+)، ومقصوصة على زوايا الكارت.
     * المحتوى بعدها يُرسم فوقها من غير بلور.
     */
    /**
     * زجاج الكارت كخلفية Drawable واحدة (مفيش views جوّه الكارت) —
     * عشان الكارت ميتأثرش بالقياس: أي child بـMATCH_PARENT كان بيكبّر أي FrameLayout
     * ارتفاعه WRAP_CONTENT (ده اللي كان بيخلي الناف بار ١٢٤٠ والScrollView صفر).
     */
    private fun applyGlass(card: FrameLayout, radius: Int) {
        android.util.Log.i("mushaf", "[mushaf] gate card plain r=" + radius)
        // مفيش زجاج: سطح عادي زي باقي اللوحات
        card.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(pal.surface, pal.surface2)).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), pal.stroke)
        }
        card.clipToOutline = true
        card.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                val w = if (v.width > 0) v.width else dp(240)
                val h = if (v.height > 0) v.height else dp(100)
                o.setRoundRect(0, 0, w, h, dp(radius).toFloat())
            }
        }
        card.invalidateOutline()
    }

    /** يعلّم أي View كعقدة قابلة للضغط في شجرة الوصول (مش بس isClickable على الـView). */
    private fun markClickable(v: View, label: String, action: () -> Unit) {
        v.isClickable = true
        v.isFocusable = true
        v.focusable = View.FOCUSABLE
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        if (android.os.Build.VERSION.SDK_INT >= 28) v.isScreenReaderFocusable = true
        if (v is ViewGroup) v.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        v.contentDescription = label
        v.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View, info: android.view.accessibility.AccessibilityNodeInfo
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.isClickable = true
                info.isFocusable = true
                info.className = "android.widget.Button"
                info.contentDescription = label
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            }
        }
        v.setOnClickListener { action() }
    }

    private fun gCard(title: String, sub: String, accent: Int, visual: View,
                      heightDp: Int = 108, onClick: () -> Unit): View {
        val card = FrameLayout(act)
        markClickable(card, title + " — " + sub) {
            android.util.Log.i("mushaf", "[mushaf] smart card tap=" + title)
            onClick()
        }
        val inner = col().apply { setPadding(dp(12), dp(10), dp(12), dp(9)) }
        val top = row()
        top.addView(circleSize(dot(30, accent), 30))
        val titleView = t(title, 12.5f, white, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        // الفاصل بين الدايرة والعنوان: padding على اليمين (RTL) — الشمال كان بيسيب العنوان لازق
        val texts = col().apply {
            setPadding(0, 0, dp(10), 0)
            addView(titleView)
            addView(t(sub, 9.5f, soft).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        markClickable(titleView, title + " — " + sub) {
            android.util.Log.i("mushaf", "[mushaf] smart card tap=" + title)
            onClick()
        }
        top.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inner.addView(top)
        // مساحة الحركة: ارتفاع محسوب بالظبط، والحركة بتترسم جوه حدودها (مفيش طلوع على العنوان)
        val visH = dp((heightDp - 57).coerceAtLeast(24))
        val vwrap = FrameLayout(act).apply {
            clipChildren = true
            addView(visual, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        inner.addView(vwrap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, visH).apply { topMargin = dp(8) })
        applyGlass(card, 28)
        card.addView(inner, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)).apply { bottomMargin = dp(8) }
        card.tag = "gcard"
        return card
    }

    // ============================ مسار الورد ============================

    fun wirdPath(visibleH: Int, onBegin: (Int) -> Unit, onBack: () -> Unit): View {
        val root = FrameLayout(act).apply { background = screenBg() }
        val page = col().apply { setPadding(dp(14), dp(14), dp(14), 0) }

        val head = col().apply {
            gravity = Gravity.END
            setPadding(0, dp(6), dp(4), dp(10))
        }
        head.addView(t("الورد اليومي", 25f, white, true, Gravity.END))
        head.addView(t("مسارك في ٤ خطوات", 12.5f, soft, false, Gravity.END))
        head.addView(closeX(onBack), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(30)).apply { topMargin = dp(2) })
        page.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(act).apply { isFillViewport = true }
        val body = col()

        var period = wird.period
        var startPage = if (wird.startPage in 1..PageStore.PAGE_COUNT) wird.startPage else 1
        var amount = wird.amount.coerceIn(1, 60)

        // ---- ١ نوع الورد ----
        val chips = row().apply { setPadding(0, dp(4), 0, 0) }
        val chipViews = ArrayList<View>()
        val chipLabels = arrayOf("يومي", "أسبوعي", "شهري")
        fun refreshChips() {
            for (i in chipViews.indices) {
                val on = i == period
                (chipViews[i].background as GradientDrawable).apply {
                    setColor(if (on) gold else 0x1AFFFFFF)
                    setStroke(dp(1), if (on) gold else 0x55FFFFFF)
                }
                (chipViews[i] as LinearLayout).getChildAt(0).let {
                    (it as TextView).setTextColor(if (on) Color.rgb(0x0A, 0x0F, 0x24) else white)
                }
            }
        }
        for (i in chipLabels.indices) {
            val chip = col().apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat(); setColor(0x1AFFFFFF); setStroke(dp(1), 0x55FFFFFF)
                }
                addView(t(chipLabels[i], 12f, white, true, Gravity.CENTER))
            }
            chip.setPadding(dp(16), dp(7), dp(16), dp(7))
            chip.setOnClickListener { period = i; refreshChips() }
            chipViews.add(chip)
            chips.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(8) })
        }
        refreshChips()
        body.addView(stepCard("١", gold, "نوع الورد", chips))

        // ---- ٢ نقطة البداية ----
        val startVal = t("صفحة " + ar(startPage), 15f, white, true)
        val startSub = t(pageLabel(startPage), 11f, soft)
        val minus2 = stepBtn("−") { startPage = (startPage - 1).coerceAtLeast(1); startVal.text = "صفحة " + ar(startPage); startSub.text = pageLabel(startPage) }
        val plus2 = stepBtn("+") { startPage = (startPage + 1).coerceAtMost(PageStore.PAGE_COUNT); startVal.text = "صفحة " + ar(startPage); startSub.text = pageLabel(startPage) }
        val startRow = row().apply {
            addView(plus2); addView(minus2)
            val tx = col().apply {
                setPadding(dp(12), 0, 0, 0)
                addView(startVal); addView(startSub)
            }
            addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        body.addView(stepCard("٢", teal, "نقطة البداية", startRow))

        // ---- ٣ الكمية ----
        val amountVal = t(ar(amount) + " صفحات", 15f, coral, true)
        val amountSub = t("حوالي " + ar((amount * 2.5).toInt().coerceAtLeast(1)) + " دقايق قراءة", 11f, soft)
        val minus3 = stepBtn("−") { amount = (amount - 1).coerceAtLeast(1); amountVal.text = ar(amount) + " صفحات"; amountSub.text = "حوالي " + ar((amount * 2.5).toInt().coerceAtLeast(1)) + " دقايق قراءة" }
        val plus3 = stepBtn("+") { amount = (amount + 1).coerceAtMost(60); amountVal.text = ar(amount) + " صفحات"; amountSub.text = "حوالي " + ar((amount * 2.5).toInt().coerceAtLeast(1)) + " دقايق قراءة" }
        val slider = SeekBar(act).apply {
            max = 59
            progress = amount - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    amount = p + 1
                    amountVal.text = ar(amount) + " صفحات"
                    amountSub.text = "حوالي " + ar((amount * 2.5).toInt().coerceAtLeast(1)) + " دقايق قراءة"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { }
                override fun onStopTrackingTouch(sb: SeekBar?) { }
            })
        }
        val amountBox = col().apply {
            val r1 = row().apply {
                addView(plus3); addView(minus3)
                val tx = col().apply { setPadding(dp(12), 0, 0, 0); addView(amountVal); addView(amountSub) }
                addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            addView(r1)
            addView(slider, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) })
        }
        body.addView(stepCard("٣", coral, "الكمية اليومية", amountBox))

        // ---- ٤ الإنجاز والإشعار ----
        val ring = RingView(act, wirdPercent(), purple)
        val doneBox = row()
        doneBox.addView(circleSize(ring, 52))
        val doneTx = col().apply {
            setPadding(dp(12), 0, 0, 0)
            addView(t(ar(wird.doneToday()) + " من " + ar(amount) + " صفحة", 13.5f, white, true))
            addView(t("إشعار كل يوم ٩:٠٠ م", 11f, soft))
        }
        doneBox.addView(doneTx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(act).apply {
            isChecked = true
            text = ""
        }
        doneBox.addView(sw, LinearLayout.LayoutParams(dp(56), dp(40)))
        body.addView(stepCard("٤", purple, "الإنجاز والإشعار", doneBox))

        scroll.addView(body)
        page.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- CTA ----
        val cta = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(teal) }
            isClickable = true
            addView(t("ابدأ الورد من صفحة " + ar(startPage), 15f, Color.rgb(0x0A, 0x0F, 0x24), true, Gravity.CENTER))
            setOnClickListener {
                wird.period = period
                wird.amount = amount
                wird.startPage = startPage
                onBegin(startPage)
            }
        }
        page.addView(cta, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { bottomMargin = dp(6) })

        root.addView(page, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, visibleH))
        return root
    }

    private fun pageLabel(p: Int): String {
        val juz = try {
            var j = 1
            for (i in JUZ_PAGES.indices) if (p >= JUZ_PAGES[i]) j = i + 1
            j
        } catch (t: Throwable) { 1 }
        return "الجزء " + ar(juz) + " · آخر وقفة"
    }

    private fun stepBtn(label: String, onClick: () -> Unit): View =
        LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x22FFFFFF) }
            addView(t(label, 18f, white, true, Gravity.CENTER))
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(6) }
        }

    private fun stepCard(num: String, accent: Int, title: String, content: View): View {
        val card = FrameLayout(act).apply { background = glass(28) }
        val inner = col().apply { setPadding(dp(12), dp(9), dp(12), dp(9)) }
        val top = row()
        top.addView(circleSize(dot(30, accent), 30))
        val tx = col().apply { setPadding(0, 0, dp(10), 0); addView(t(title, 14f, white, true)) }
        top.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inner.addView(top)
        inner.addView(content, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(5) })
        card.addView(inner)
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(7) }
        return card
    }

    companion object {
        /** بداية كل جزء — نفس جدول MainActivity، عشان التسمية ما تختلفش. */
        val JUZ_PAGES = intArrayOf(
            2, 20, 36, 52, 68, 84, 99, 116, 132, 148,
            164, 181, 199, 216, 233, 250, 268, 284, 302, 320,
            336, 353, 370, 388, 404, 423, 440, 459, 478, 498)

        fun ar(n: Int): String {
            val s = n.toString()
            val b = StringBuilder()
            for (c in s) b.append(if (c in '0'..'9') ('٠' + (c - '0')) else c)
            return b.toString()
        }
    }
}

/** حلقة نسبة مئوية. */
class RingView(ctx: Context, private var pct: Float, private val color: Int,
                private val label: Int = Color.WHITE) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f * ctx.resources.displayMetrics.density
        color = 0x33FFFFFF
        strokeCap = Paint.Cap.ROUND
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f * ctx.resources.displayMetrics.density
        color = this@RingView.color
        strokeCap = Paint.Cap.ROUND
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = this@RingView.label
        textAlign = Paint.Align.CENTER
        textSize = 12f * ctx.resources.displayMetrics.density
        isFakeBoldText = true
    }
    override fun onDraw(c: Canvas) {
        // دايرة جوه أصغر بُعد من المساحة — مش بتطلع على حدود الكارت
        val d = minOf(width.toFloat(), height.toFloat())
        val cx = width / 2f
        val cy = height / 2f
        val hf = d / 2f
        val r = RectF(cx - hf + track.strokeWidth / 2f + 1f, cy - hf + track.strokeWidth / 2f + 1f,
            cx + hf - track.strokeWidth / 2f - 1f, cy + hf - track.strokeWidth / 2f - 1f)
        c.drawArc(r, 0f, 360f, false, track)
        c.drawArc(r, -90f, 360f * pct, false, arc)
        c.drawText((pct * 100).toInt().toString() + "%", cx, cy + txt.textSize / 3f, txt)
    }
}

/** شريط موجات صوت. */
class WaveBars(ctx: Context, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = this@WaveBars.color
        strokeWidth = 3f * ctx.resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val hs = floatArrayOf(0.25f, 0.5f, 0.85f, 0.4f, 0.7f, 1f, 0.45f, 0.8f, 0.3f, 0.6f,
        0.95f, 0.5f, 0.75f, 0.35f, 0.9f, 0.55f, 0.7f, 0.4f, 0.65f, 0.3f)
    override fun onDraw(c: Canvas) {
        val n = hs.size
        val step = width.toFloat() / n
        val mid = height / 2f
        for (i in 0 until n) {
            val hh = hs[i] * height * 0.42f
            val x = step * i + step / 2f
            c.drawLine(x, mid - hh, x, mid + hh, p)
        }
    }
}

/** شريط تقدّم. */
class BarView(ctx: Context, private var pct: Float, private val color: Int) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x33FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@BarView.color }
    override fun onDraw(c: Canvas) {
        val h = 8f * resources.displayMetrics.density
        val y = height / 2f
        val r = h / 2f
        c.drawRoundRect(RectF(0f, y - r, width.toFloat(), y + r), r, r, track)
        c.drawRoundRect(RectF(0f, y - r, width * pct, y + r), r, r, fill)
    }
}

/** دواير الشيوخ الثلاثة. */
class SheikhDots(ctx: Context, private var a: Int, private var b: Int, private var c: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val gap = 6f * resources.displayMetrics.density
        var d = 26f * resources.displayMetrics.density
        val byW = (width - gap * 2) / 3f
        if (d > byW) d = byW
        if (d > height * 0.8f) d = height * 0.8f
        if (d < 2f) d = 2f
        val total = d * 3 + gap * 2
        var x = (width - total) / 2f
        val y = height / 2f
        for (col in intArrayOf(a, b, c)) {
            p.color = col
            canvas.drawCircle(x + d / 2f, y, d / 2f, p)
            x += d + gap
        }
    }
}

/** مثلث التشغيل. */
class PlayTriangle(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    override fun onDraw(c: Canvas) {
        val w = width * 0.34f
        val h = height * 0.38f
        val cx = width / 2f
        val cy = height / 2f
        val path = android.graphics.Path()
        path.moveTo(cx - w / 2f, cy - h)
        path.lineTo(cx + w / 2f, cy)
        path.lineTo(cx - w / 2f, cy + h)
        path.close()
        c.drawPath(path, p)
    }
}
