package com.mushaf.reader

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.VelocityTracker
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.Locale
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var store: PageStore
    private lateinit var bookmarks: Bookmarks
    private lateinit var pageView: PageView
    private lateinit var root: LinearLayout
    private lateinit var bottomBar: FrameLayout
    private lateinit var pageArea: FrameLayout
    private lateinit var barBlur: ImageView
    private lateinit var capsule: View
    private lateinit var barRow: LinearLayout
    private val barIcons = ArrayList<BarIcon>()
    private val barLabels = ArrayList<TextView>()
    private var activeIndex = -1

    // التسميع المباشر: الكلام بيتكتب وهو بيقرأ + شريط مستوى حقيقي
    private var liveView: TextView? = null
    /** صفحة المصحف في شاشة التسميع — الغطاء آية آية */
    private var tasmi3PageView: Tasmi3Page? = null
    private var tasmi3ResultScroll: android.widget.ScrollView? = null
    private var levelMeter: LevelMeter? = null
    @Volatile private var liveOn = false
    /** متتبّع كلمة-بكلمة في التسميع: مؤشر واحد بيمشي مع القارئ، والرجوع مسموح. */
    private var tasmi3Cursor = 0
    private var tasmi3Miss = 0
    /** الشيخ المختار للتسميع + عدد التكرار (إسلام طلبهم بالنص). */
    private var tasmi3Reciter = "Husary_64kbps"
    private var tasmi3ReciterName = "الحصري"
    private var tasmi3Repeat = 1
    private var tasmi3Playing = false
    /** عدد مرات انتظار جدول الصوتيات قبل بدء التسميع. */
    private var phonemeWait = 0
    /** قياس التسميع: بداية التسجيل وزمن أول نتيجة (ملي ثانية). */
    private var liveStartMs = 0L
    private var liveFirstMs = -1L
    private val asrLock = Any()

    /** خط كايرو (OFL) جوّه التطبيق — Regular + Bold صناعي على الأجهزة القديمة. */
    private val cairo: Typeface by lazy {
        try { Typeface.createFromAsset(assets, "fonts/Cairo.ttf") } catch (t: Throwable) { Typeface.DEFAULT }
    }
    /** خط أميري قرآن (OFL) لنص الآيات في نتائج البحث. */
    private val quranFace: Typeface by lazy {
        try { Typeface.createFromAsset(assets, "fonts/AmiriQuran-Regular.ttf") } catch (t: Throwable) { cairo }
    }
    /** خط المصحف العثماني (KFGQPC Uthmanic Script HAFS) — للنص القرآني اللي التطبيق بيرسمه. */
    /** سبان يخلي جزء من النص بخط معيّن — الآيات جوه التفسير/الإعراب بخط المصحف. */
    private class TfSpan(private val tf: Typeface) : android.text.style.MetricAffectingSpan() {
        override fun updateDrawState(tp: android.text.TextPaint) { tp.typeface = tf }
        override fun updateMeasureState(tp: android.text.TextPaint) { tp.typeface = tf }
    }

    private val uthmani: Typeface by lazy {
        try { Typeface.createFromAsset(assets, "fonts/KFGQPCUthmaniHafs.otf") } catch (t: Throwable) { quranFace }
    }
    private val cairoBold: Typeface by lazy {
        try { Typeface.create(cairo, Typeface.BOLD) } catch (t: Throwable) { Typeface.DEFAULT_BOLD }
    }

    /** كل الحوارات بتاخد نفس شكل الزجاج وخط كايرو — بدل الشكل الأبيض الافتراضي. */
    private fun styleDialog(d: android.app.Dialog) {
        try {
            val w = d.window ?: return
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.setDimAmount(0.55f)
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            lastShotDialog = d
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = darkSurface(22)
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            val content = w.decorView.findViewById<View>(android.R.id.content)
            if (content is ViewGroup && content.childCount > 0) {
                val inner = content.getChildAt(0)
                content.removeView(inner)
                card.addView(inner, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                val lp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.gravity = Gravity.CENTER
                lp.setMargins(dp(10), dp(10), dp(10), dp(10))
                content.addView(card, lp)
                // مسار إغلاق مضمون: طبقة شفافة تحت الكارت على مساحة الشاشة كلها
                val catcher = View(this).apply {
                    isClickable = true
                    setOnClickListener {
                        Log.i("mushaf", "[mushaf] dialog outside tap -> dismiss")
                        try { d.dismiss() } catch (t: Throwable) { }
                    }
                }
                content.addView(catcher, 0, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                card.isClickable = false
            }
            styleTexts(w.decorView, 0)
            // أي دوسة برّه مستطيل الكارت = إغلاق (مش معتمدين على حدود الـwindow)
            w.decorView.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                    val loc = IntArray(2)
                    card.getLocationOnScreen(loc)
                    val inside = e.rawX >= loc[0] && e.rawX <= loc[0] + card.width &&
                        e.rawY >= loc[1] && e.rawY <= loc[1] + card.height
                    if (!inside) { d.dismiss(); true } else false
                } else false
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] dialog style failed", t)
        }
    }

    private fun styleTexts(v: View, depth: Int) {
        if (depth > 8) return
        if (v is TextView) {
            v.typeface = if (v.typeface != null && v.typeface.isBold) cairoBold else cairo
            v.setTextColor(paper)
        } else if (v is ViewGroup) {
            for (i in 0 until v.childCount) styleTexts(v.getChildAt(i), depth + 1)
        }
    }

    /** خلفية مبلورة من الصورة اللي ورا: تصغير شديد + تكبير بتنعيم = بلور رخيص على أي إصدار. */
    private fun blurredBackground(src: Bitmap?): android.graphics.drawable.Drawable {
        val base = src ?: return android.graphics.drawable.ColorDrawable(Color.rgb(0x14, 0x28, 0x31))
        return try {
            val tiny = Bitmap.createScaledBitmap(base, 56,
                Math.max(1, (56f * base.height / base.width).toInt()), true)
            android.graphics.drawable.BitmapDrawable(resources, tiny).apply {
                setFilterBitmap(true)
                gravity = Gravity.FILL
            }
        } catch (t: Throwable) {
            android.graphics.drawable.ColorDrawable(Color.rgb(0x14, 0x28, 0x31))
        }
    }

    /** طبقة زجاجية: صورة مبلورة + غشاوة كحلية فوقها. */
    /** نافذة اختيار السورة والمدى: اسم السورة + من آية/لآية. */

    /** بحث بالكلام جوه شاشة اختيار النطاق: يكتب كلمة → يختار الآية → نطاق التسميع يبدأ منها. */
    private fun rangeSearchDialog(onPick: (Int, Int) -> Unit) {
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkSurface()
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "ابحث عن آية"
            setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(tk.textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { hideIme(); dlg.dismiss() }
        })
        root.addView(head)
        val input = EditText(this).apply {
            hint = "اكتب كلمة أو جزء آية…"
            setHintTextColor(tk.textSecondary)
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = cairo
            isSingleLine = true
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x44, 0xFF, 0xFF, 0xFF))
            }
        }
        root.addView(input, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sc = ScrollView(this).apply { addView(list) }
        root.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(320)).apply { topMargin = dp(8) })
        var seq = 0
        fun run(q: String) {
            val my = ++seq
            val qn = normSearch(q.trim())
            list.removeAllViews()
            if (qn.length < 2) return
            Thread {
                try {
                    val idx = searchIndex ?: run { ensureSearchIndex(); searchIndex } ?: return@Thread
                    val hits = ArrayList(searchAyahHits(q.trim()))
                    Log.i("mushaf", "[mushaf] range search q=" + q + " mode=" + lastSearchMode +
                        " hits=" + hits.size)
                    runOnUiThread {
                        if (my != seq) return@runOnUiThread
                        list.removeAllViews()
                        if (hits.isEmpty()) {
                            list.addView(TextView(this).apply {
                                text = "مفيش نتايج"
                                setTextColor(tk.textSecondary); textSize = 14f; typeface = cairo
                                setPadding(dp(10), dp(12), dp(10), dp(12))
                            })
                        }
                        for (h in hits) {
                            val sn = idx[h].first
                            val an = idx[h].second
                            val ay = idx[h].third
                            list.addView(TextView(this).apply {
                                text = "سورة " + data.surahName(sn) + " · آية " + ar(an) + "\n" + ay
                                setTextColor(Color.WHITE)
                                textSize = 15f
                                typeface = cairo
                                textDirection = View.TEXT_DIRECTION_RTL
                                setPadding(dp(12), dp(10), dp(12), dp(10))
                                isClickable = true
                                background = GradientDrawable().apply {
                                    cornerRadius = dp(12).toFloat()
                                    setColor(Color.argb(0x14, 0xFF, 0xFF, 0xFF))
                                }
                                setOnClickListener {
                                    hideIme()
                                    Log.i("mushaf", "[mushaf] range search pick surah=" + sn + " ayah=" + an)
                                    dlg.dismiss()
                                    onPick(sn, an)
                                }
                            }, LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
                        }
                    }
                } catch (t: Throwable) {
                    Log.w("mushaf", "[mushaf] range search failed", t)
                }
            }.start()
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(e: android.text.Editable?) { run(e?.toString() ?: "") }
        })
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.55f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
        input.postDelayed({
            input.requestFocus()
            try {
                (getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager).showSoftInput(input, 0)
            } catch (t: Throwable) { }
        }, 200)
    }

    private fun surahRangeDialog(surah0: Int, from0: Int, to0: Int,
                                 onDone: (Int, Int, Int) -> Unit) {
        var surah = surah0
        var from = from0
        var to = to0
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkSurface()
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "السورة والآيات"
            setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Palette.tokens(this@MainActivity).textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)
        val list = data.surahList()
        fun nameOf(n: Int) = list.firstOrNull { it.n == n }?.name ?: ""
        fun ayatOf(n: Int) = list.firstOrNull { it.n == n }?.ayat ?: 7
        val surahBtn = TextView(this).apply {
            text = "سورة " + nameOf(surah)
            setTextColor(Color.rgb(0xF2, 0xD0, 0x7A)); textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x44, 0xFF, 0xFF, 0xFF))
            }
        }
        root.addView(surahBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) })
        var toTouched = false
        var syncing = false
        lateinit var fromVal: EditText
        lateinit var toVal: EditText
        val warnTv = TextView(this).apply {
            setTextColor(Color.rgb(0xFF, 0xB0, 0x8A)); textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }
        fun num(s: String): Int? {
            val sb = StringBuilder()
            for (ch in s) {
                when {
                    ch in '0'..'9' -> sb.append(ch)
                    ch in '\u0660'..'\u0669' -> sb.append(('0' + (ch - '\u0660')))
                    ch in '\u06F0'..'\u06F9' -> sb.append(('0' + (ch - '\u06F0')))
                }
            }
            return if (sb.isEmpty()) null else sb.toString().toIntOrNull()
        }
        fun lastAyat(): Int = ayatOf(surah)
        fun warn(msg: String) {
            warnTv.text = msg
            warnTv.visibility = View.VISIBLE
        }
        fun clearWarn() { warnTv.visibility = View.GONE }
        fun follow() {
            if (!toTouched) to = Math.min(from + 7, lastAyat())
            if (to < from) to = from
            if (to > lastAyat()) to = lastAyat()
        }
        fun setTexts() {
            syncing = true
            fromVal.setText(ar(from)); fromVal.setSelection(fromVal.text.length)
            toVal.setText(ar(to)); toVal.setSelection(toVal.text.length)
            syncing = false
        }
        // طريقتين للاختيار: بالكلام (بحث) أو بالصفحة — الاتنين بيوصلوا لنفس النطاق
        val pickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        fun pickBtn(t: String, onTap: () -> Unit): TextView = TextView(this).apply {
            text = t
            setTextColor(Color.rgb(0x4F, 0xD8, 0xC4)); textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(0x1F, 0x4F, 0xD8, 0xC4))
                setStroke(dp(1), Color.argb(0x55, 0x4F, 0xD8, 0xC4))
            }
            isClickable = true
            setOnClickListener { onTap() }
        }
        val byWords = pickBtn("اختار بالكلام") {
            rangeSearchDialog { sn, an ->
                surah = sn
                from = an
                to = Math.min(an + 7, ayatOf(sn))
                toTouched = true
                surahBtn.text = "سورة " + nameOf(surah)
                clearWarn()
                setTexts()
                Log.i("mushaf", "[mushaf] range by words surah=" + surah + " from=" + from + " to=" + to)
            }
        }
        val byPage = pickBtn("اختار من صفحة") {
            pagePicker(page) { pg ->
                val sg = data.segsOf(pg)
                if (sg.isEmpty()) {
                    warn("الصفحة دي مش من صفحات المصحف")
                } else {
                    surah = sg.first().surah
                    from = sg.first().from
                    to = sg.last().to
                    toTouched = true
                    surahBtn.text = "سورة " + nameOf(surah) + " · صفحة " + ar(pg)
                    clearWarn()
                    setTexts()
                    Log.i("mushaf", "[mushaf] range by page pg=" + pg + " surah=" + surah +
                        " from=" + from + " to=" + to)
                }
            }
        }
        pickRow.addView(byWords, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        pickRow.addView(byPage, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(pickRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) })
        fun field(t: Int): EditText = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setText(ar(t))
            setTextColor(gold)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x44, 0xFF, 0xFF, 0xFF))
            }
            layoutParams = LinearLayout.LayoutParams(dp(66), dp(38)).apply { marginStart = dp(4) }
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            setSelectAllOnFocus(true)
            setOnFocusChangeListener { _, has ->
                if (has) setText("") else setTexts()
            }
        }
        fromVal = field(from)
        toVal = field(to)
        fromVal.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) {
                if (syncing) return
                val n = num(s?.toString() ?: "") ?: return
                if (n > lastAyat()) warn("آخر آية في السورة " + ar(lastAyat()))
                else clearWarn()
                from = n.coerceIn(1, lastAyat())
                follow()
                syncing = true
                toVal.setText(ar(to)); toVal.setSelection(toVal.text.length)
                syncing = false
            }
        })
        toVal.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) {
                if (syncing) return
                val n = num(s?.toString() ?: "") ?: return
                toTouched = true
                if (n > lastAyat()) warn("آخر آية في السورة " + ar(lastAyat()))
                else if (n < from) warn("«لآية» لازم تكون بعد «من آية»")
                else clearWarn()
                to = n.coerceIn(1, lastAyat())
                if (to < from) to = from
            }
        })
        surahBtn.setOnClickListener {
            val names = list.map { "سورة " + it.name }.toTypedArray()
            showDarkList("اختار السورة", names) { idx ->
                surah = list[idx].n
                from = 1
                toTouched = false
                follow()
                surahBtn.text = "سورة " + nameOf(surah)
                clearWarn()
                setTexts()
            }
        }
        fun stepper(sym: String, act: () -> Unit): TextView = TextView(this).apply {
            text = sym; setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 17f
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.argb(0xD9, 0xFF, 0xFF, 0xFF))
            }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) }
            setOnClickListener { act(); setTexts() }
        }
        val fromRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        fromRow.addView(TextView(this).apply {
            text = "من آية"; setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        fromRow.addView(stepper("+") { if (from < lastAyat()) { from++; follow() } })
        fromRow.addView(stepper("−") { if (from > 1) { from--; follow() } })
        fromRow.addView(fromVal)
        root.addView(fromRow)
        val toRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        toRow.addView(TextView(this).apply {
            text = "لآية"; setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        toRow.addView(stepper("+") { if (to < lastAyat()) { to++; toTouched = true; clearWarn() } })
        toRow.addView(stepper("−") { if (to > from) { to--; toTouched = true; clearWarn() } })
        toRow.addView(toVal)
        root.addView(toRow)
        root.addView(warnTv)
        root.addView(TextView(this).apply {
            text = "الصفحة بتتحدد لوحدها من السورة والآية"
            setTextColor(Color.argb(0x99, 0xC0, 0xD0, 0xD0)); textSize = 11f
            setPadding(0, dp(6), 0, 0)
        })
        val ok = TextView(this).apply {
            text = "تمام"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 16f
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat(); setColor(Color.rgb(0x4F, 0xD8, 0xC4))
            }
            setOnClickListener {
                haptic(this)
                from = from.coerceIn(1, lastAyat())
                to = to.coerceIn(from, lastAyat())
                dlg.dismiss()
                onDone(surah, from, to)
            }
        }
        root.addView(ok, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) })
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.65f)
        dlg.show()
        dlg.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** صف يعرض «سورة X · آية A لآية B» ويفتح اختيار السورة والمدى. */
    private fun surahRangeRow(surah: Int, from: Int, to: Int, label: String? = null,
                              onChange: (Int, Int, Int) -> Unit): View {
        val name = data.surahList().firstOrNull { it.n == surah }?.name ?: ""
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
        }
        row.addView(TextView(this).apply {
            text = label ?: ("سورة " + name + "  ·  آية " + ar(from) + " لآية " + ar(to))
            setTextColor(Color.rgb(0xF2, 0xD0, 0x7A)); textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(TextView(this).apply {
            text = "تغيير"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(Color.rgb(0x4F, 0xD8, 0xC4))
            }
        })
        row.setOnClickListener { surahRangeDialog(surah, from, to) { s2, f2, t2 -> onChange(s2, f2, t2) } }
        return row
    }

    /** شبكة صور صفحات المصحف لاختيار صفحة. */
    private fun pagePicker(current: Int, onPick: (Int) -> Unit) {
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkSurface()
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "اختار الصفحة"
            setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Palette.tokens(this@MainActivity).textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)
        val cols = 4
        val cellW = (resources.displayMetrics.widthPixels * 0.9f / cols).toInt() - dp(8)
        val gv = android.widget.GridView(this).apply {
            numColumns = cols
            horizontalSpacing = dp(6)
            verticalSpacing = dp(6)
            setPadding(0, dp(6), 0, dp(6))
            adapter = object : android.widget.BaseAdapter() {
                override fun getCount(): Int = PageStore.PAGE_COUNT
                override fun getItem(position: Int): Any = position + 1
                override fun getItemId(position: Int): Long = (position + 1).toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                    val pg = position + 1
                    val cell = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(android.widget.ImageView(this@MainActivity).apply {
                            id = 1
                            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            setBackgroundColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF))
                        }, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                        addView(TextView(this@MainActivity).apply {
                            id = 2
                            setTextColor(Color.rgb(0xF2, 0xD0, 0x7A))
                            textSize = 13f
                            gravity = Gravity.CENTER
                            typeface = Typeface.DEFAULT_BOLD
                            setPadding(0, dp(3), 0, dp(1))
                        }, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    }
                    cell.layoutParams = android.widget.AbsListView.LayoutParams(
                        cellW, (cellW * 1.55f).toInt())
                    val iv = cell.findViewById<android.widget.ImageView>(1)
                    val tv = cell.findViewById<TextView>(2)
                    tv.text = ar(pg)
                    iv.setImageDrawable(null)
                    if (pg == current) cell.setBackgroundColor(Color.argb(0x55, 0x4F, 0xD8, 0xC4))
                    else cell.setBackgroundColor(Color.TRANSPARENT)
                    if (cell.tag != pg) {
                        cell.tag = pg
                        store.thumb(pg, dp(160)) { b ->
                        // الخلية دي محمّلة بنفس الصفحة خلاص: مفيش داعي نعيد الضبط (GridView بيعيد
                        // الليّاوت بعد setImageBitmap فبينادي getView(0) تاني وده كان بيكرر صفحة ١)
                        if (iv.tag == pg) return@thumb
                        if (b == null) {
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " set=0 reason=null")
                        } else if (tv.text != ar(pg)) {
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " set=0 reason=stale")
                        } else if (iv.width <= 0 || iv.height <= 0) {
                            val st = Throwable().stackTrace
                            val caller = if (st.size > 2) st[2].methodName + ":" + st[2].lineNumber else "?"
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " set=0 reason=noview caller=" + caller)
                        } else {
                            iv.setImageBitmap(b)
                            iv.tag = pg
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " bmp=" + b.width + "x" +
                                b.height + " view=" + iv.width + "x" + iv.height + " set=1")
                        }
                    }
                    }
                    return cell
                }
            }
            setOnItemClickListener { _, _, position, _ ->
                val pg = position + 1
                Log.i("mushaf", "[mushaf] page picker pick=" + pg)
                dlg.dismiss()
                onPick(pg)
            }
        }
        root.addView(gv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.65f)
        dlg.show()
        lastShotDialog = dlg
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt())
    }

    /** صف اختيار صفحة بصورة الصفحة: مصغّر + «صفحة N» + «تغيير». */
    private fun pagePreviewRow(page: Int, onChange: (Int) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
        }
        val iv = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF))
        }
        row.addView(iv, LinearLayout.LayoutParams(dp(38), dp(56)))
        store.thumb(page, dp(120)) { b -> if (b != null) iv.setImageBitmap(b) }
        val tx = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = "صفحة " + ar(page)
                setTextColor(gold); textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            })
            addView(TextView(this@MainActivity).apply {
                text = "دوس تغيّر الصفحة"
                setTextColor(Color.rgb(0xC0, 0xD0, 0xD0)); textSize = 11f
            })
        }
        row.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = "تغيير"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(Color.rgb(0x4F, 0xD8, 0xC4))
            }
        })
        row.setOnClickListener { pagePicker(page) { np -> onChange(np) } }
        return row
    }

    /** سطح غامق موحّد لكل اللوحات والقوائم. */
    private fun darkSurface(radius: Int = 24): GradientDrawable {
        val p = Palette.tokens(this)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(p.surface, p.surface2)).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), p.stroke)
        }
    }

    private fun glassDrawable(src: Bitmap?): android.graphics.drawable.Drawable {
        val scrim = android.graphics.drawable.ColorDrawable(Color.argb(0xDA, 0x0E, 0x1E, 0x26))
        return android.graphics.drawable.LayerDrawable(
            arrayOf(blurredBackground(src), scrim)).apply {
            setLayerInset(1, 0, 0, 0, 0)
        }
    }
    // ======================= سطح زجاجي: بلور من صورة الصفحة =======================

    private var glassTiny: Bitmap? = null
    private var glassTinyKey = ""

    /** بلور صندوقي على صورة صغيرة — بلور حقيقي بدون RenderScript (بيشتغل على كل النسخ). */
    private fun boxBlur(src: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 2 || h < 2) return src
        val a = IntArray(w * h)
        src.getPixels(a, 0, w, 0, 0, w, h)
        val b = IntArray(w * h)
        val n = 2 * radius + 1
        for (p in 0 until passes) {
            for (y in 0 until h) {
                val row = y * w
                var sr = 0; var sg = 0; var sb = 0
                for (k in -radius..radius) {
                    val c = a[row + k.coerceIn(0, w - 1)]
                    sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
                }
                for (x in 0 until w) {
                    b[row + x] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                    val ca = a[row + (x + radius + 1).coerceAtMost(w - 1)]
                    val cs = a[row + (x - radius).coerceAtLeast(0)]
                    sr += ((ca shr 16) and 0xFF) - ((cs shr 16) and 0xFF)
                    sg += ((ca shr 8) and 0xFF) - ((cs shr 8) and 0xFF)
                    sb += (ca and 0xFF) - (cs and 0xFF)
                }
            }
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0
                for (k in -radius..radius) {
                    val c = b[k.coerceIn(0, h - 1) * w + x]
                    sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
                }
                for (y in 0 until h) {
                    a[y * w + x] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                    val ca = b[(y + radius + 1).coerceAtMost(h - 1) * w + x]
                    val cs = b[(y - radius).coerceAtLeast(0) * w + x]
                    sr += ((ca shr 16) and 0xFF) - ((cs shr 16) and 0xFF)
                    sg += ((ca shr 8) and 0xFF) - ((cs shr 8) and 0xFF)
                    sb += (ca and 0xFF) - (cs and 0xFF)
                }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(a, 0, w, 0, 0, w, h)
        return out
    }

    /** نسخة مبلورة من صورة الصفحة: مصدر بعرض ثلث الصفحة + بلور حقيقي، واحدة لكل صفحة. */
    private fun softPage(): Bitmap? {
        val src = pageView.current() ?: lastBmp ?: return null
        val key = System.identityHashCode(src).toString()
        glassTiny?.let { if (glassTinyKey == key) return it }
        return try {
            val t0 = System.currentTimeMillis()
            val tw = (src.width / 12).coerceIn(96, 160)   // تصغير شديد الأول: البلور على ١٢٠ بكسل بدل ٥٣٣
            val th = (tw * src.height / src.width).coerceAtLeast(40)
            val small = Bitmap.createScaledBitmap(src, tw, th, true)
            val blurred = boxBlur(small, 2, 1)   // نص القطر ونص التمريرات: ٢٢× أسرع
            glassTiny = blurred
            glassTinyKey = key
            Log.i("mushaf", "[mushaf] glass src=" + src.width + "x" + src.height +
                " tiny=" + tw + "x" + th + " blur ms=" + (System.currentTimeMillis() - t0))
            blurred
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] glass tiny failed", t)
            null
        }
    }

    /** سطح عادي موحّد (مفيش زجاج): نفس شكل باقي اللوحات — تدرّج كحلي + حد أبيض رفيع. */
    private fun glassSurface(radius: Int, scrimAlpha: Int = 0xD0): android.graphics.drawable.Drawable {
        Log.i("mushaf", "[mushaf] plain surface r=" + radius + " scrim=" + scrimAlpha)
        return darkSurface(radius)
    }

    private var lastBmp: Bitmap? = null
    private lateinit var statusView: TextView
    private lateinit var bookmarkMark: Ribbon
    private lateinit var juzTab: JuzTab
    private lateinit var rootHost: FrameLayout
    private lateinit var data: QuranData
    private var panelView: View? = null
    private var turnAnim: ValueAnimator? = null
    private var velocity: VelocityTracker? = null
    private lateinit var wird: Wird
    private var audio: AyaAudio? = null
    /** خط تقدم الورد (٢dp) فوق الشريط السفلي + كلمته الصغيرة فوقه. */
    private var wirdLine: View? = null
    private var wirdLabel: android.widget.TextView? = null
    // التحفيظ
    /** عنصر في طابور التحفيظ: آية كاملة أو نصفها، بمدى الكلمات (للصوت). */
    private data class HifzSeg(val surah: Int, val ayah: Int, val half: Int,
                               val fromWord: Int, val toWord: Int, val totalWords: Int)

    private var hifzQueue: MutableList<HifzSeg> = ArrayList()
    private var hifzIndex = 0
    private var hifzRepeatDone = 0
    private var hifzRepeats = 3
    private var hifzReciter = "Husary_64kbps"
    private var hifzStatus: TextView? = null
    private var hifzPlaying = false
    // التسميع
    private var tasmi3: View? = null
    private var tasmi3Page: Int = 1
    private var tasmi3From: Int = 1
    private var tasmi3To: Int = 7
    private var tasmi3Surah: Int = 1
    /** مدى التسميع: ممكن يكون أكتر من سورة (صفحة بتقطع بين ٣ سور). */
    private var tasmi3Segs: MutableList<IntArray> = ArrayList()
    /** المستخدم اختار المدى بنفسه — ساعتها مش بناخده من الصفحة. */
    private var tasmi3Manual: Boolean = false
    /** وضع «أي وضع»: المستخدم يقرأ من أي مكان والتطبيق يلقط موقعه لوحده */
    private var tasmi3Auto: Boolean = false
    private var hifzSurah: Int = 1
    private var hifzFrom: Int = 1
    private var hifzTo: Int = 7
    private val tasmi3Prefs by lazy { getSharedPreferences("mushaf_tasmi3", MODE_PRIVATE) }
    private var recorder: MediaRecorder? = null
    private var pcm: PcmRecorder? = null
    private var tasmi3Result: TextView? = null
    private var tasmi3Box: LinearLayout? = null
    private var recFile: File? = null
    private var tasmi3Timer: TextView? = null
    private var tasmi3Tick: Runnable? = null
    private val ui = Handler(Looper.getMainLooper())

    private var page = 1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var downTime = 0L
    private var chromeVisible = true

    private val navy = Color.rgb(0x14, 0x28, 0x31)      // #142831 خلفية الشريط
    private val gold = Color.rgb(0xC8, 0xB4, 0x78)      // #C8B478 أيقونات ذهبية
    private val goldMuted = Color.argb(0xE0, 0xC8, 0xB4, 0x78)
    // ألوان الشريط: على الثيم الفاتح بتتغمق بس (نفس الشكل والأماكن) عشان تبان على الكريمي
    private val barGold: Int
        get() = if (Theme.light) Color.rgb(0x8A, 0x68, 0x1C) else gold
    private val barGoldMuted: Int
        get() = if (Theme.light) Color.argb(0xFF, 0x6E, 0x53, 0x16) else goldMuted
    private val labelGray: Int get() = Palette.tokens(this).textSecondary // نص تحت الأيقونة
    // ألوان الشاشات الفرعية (المزيد/الفهرس/البحث/التفسير) من الباليت
    private val ink: Int get() = Palette.tokens(this).textPrimary
    private val inkSoft: Int get() = Palette.tokens(this).textSecondary
    private val goldInk: Int get() = Palette.tokens(this).gold
    private val rowTint: Int
        get() = if (Theme.light) Color.argb(0x12, 0x00, 0x00, 0x00) else Color.argb(0x1F, 0xFF, 0xFF, 0xFF)
    private val rowTint2: Int
        get() = if (Theme.light) Color.argb(0x18, 0x00, 0x00, 0x00) else Color.argb(0x22, 0xFF, 0xFF, 0xFF)
    private val scrimC: Int
        get() { val p = Palette.tokens(this); return Color.argb(0x66, Color.red(p.bg1), Color.green(p.bg1), Color.blue(p.bg1)) }
    private val paper = Color.rgb(251, 247, 234)

    private var firstLaunch = true
    private var sheetView: View? = null
    private var overlayWave: View? = null
    private var tasmi3Status: TextView? = null
    private var hifzDelaySec = 0
    /** ١ = قسّم الآية الطويلة نصّين، ٠ = آية كاملة. */
    private var hifzSplit = 0
    private var hifzSpeed = 1.0f
    private val hifzPrefs by lazy { getSharedPreferences("mushaf_hifz", MODE_PRIVATE) }

    /** إعدادات التحفيظ بتتحفظ: السرعة والتكرار والتأخير والقارئ. */
    private fun loadHifzPrefs() {
        hifzSpeed = hifzPrefs.getFloat("speed", 1.0f).coerceIn(0.5f, 1.5f)
        hifzRepeats = hifzPrefs.getInt("repeats", 3).coerceIn(1, 10)
        hifzDelaySec = hifzPrefs.getInt("delay", 0).coerceIn(0, 9)
        hifzSplit = hifzPrefs.getInt("split", 0).coerceIn(0, 1)
        hifzReciter = hifzPrefs.getString("reciter", hifzReciter) ?: hifzReciter
    }

    private fun saveHifzPrefs() {
        hifzPrefs.edit().putFloat("speed", hifzSpeed).putInt("repeats", hifzRepeats)
            .putInt("delay", hifzDelaySec).putString("reciter", hifzReciter)
            .putInt("split", hifzSplit).apply()
    }
    private var hifzSheikhName: TextView? = null
    private val hifzHandler = android.os.Handler(android.os.Looper.getMainLooper())
    /** آخر حوار اتفتح — للتصوير بس (الحوارات شبابيك منفصلة عن decorView). */
    private var lastShotDialog: android.app.Dialog? = null
    /** آخر صفحة اترسمت فعليًا — الـdebugshot بيستنى عليها بدل timer ثابت. */
    private var pageDrawnPage = -1
    private var pageDrawnAt = 0L
    private var debugShotWaitMs = 0L
    /** أول لحظة الصفحة بقت جاهزة — بنستنى بعدها شوية قبل التصوير. */
    private var debugReadyAt = 0L
    private var pendingUpdate: Updater.Info? = null
    private var downloading = false

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        try {
            setIntent(intent)
            Log.i("mushaf", "[mushaf] onNewIntent debugshot=" +
                (intent.getStringExtra("debugshot") ?: ""))
            debugShotRequest()
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] onNewIntent failed", t) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Core.start(applicationContext)
        super.onCreate(savedInstanceState)
        // نخلي النظام يحسب مساحة شريط التنقل بدل ما الشريط السفلي يقع تحته
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(true)
        }
        // debugshot: --es theme navy|cream|night|system يطبّق الثيم قبل أول رسم
        when (intent?.getStringExtra("theme")) {
            "navy" -> Palette.setMode(this, 0)
            "cream" -> Palette.setMode(this, 1)
            "night" -> Palette.setMode(this, 2)
            "system" -> Palette.setMode(this, 3)
        }
        // الثيم المختار يسري على كل شاشات Theme من أول لحظة
        Theme.pal = Palette.tokens(this)
        hapticsOn = Palette.haptics(this)
        // خلفية النافذة بلون الشريط الكحلي: أي منطقة التطبيق مش بيرسمها (زي فراغ
        // شريط التنقل على بعض الأجهزة) تطلع غامقة مش بيضا
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Theme.pal.barBg))
        firstLaunch = savedInstanceState == null
        // خريطة مستطيلات الآيات: بتتحمّل في الخلفية مرة واحدة عشان فتح الصفحة يظلّل فورًا
        // بنأخّر تحميل الخريطة شوية عشان ما تتنافسش مع أول رسم على جهاز نواة واحدة
        // أول ما خريطة الصفحات تخلص: نعيد رسم التغطية والتظليل اللي كانوا مستنيينها
        AyahBoxes.onByPage = {
            runOnUiThread {
                Log.i("mushaf", "[mushaf] by-page ready -> redraw page=" + page +
                    " rects=" + (AyahBoxes.pageRects(page)?.size ?: -1))
                try { applyHighlightNow(page) } catch (t: Throwable) { }
                try { if (hifzRangeSurah > 0 && hifzRangePage == page) applyHifzMarks() }
                catch (t: Throwable) { }
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            Thread { try { AyahBoxes.load(this) } catch (t: Throwable) { } }.start()
        }, 2500)
        try {
            setup()
            // edge-to-edge الرسمي: بنرسم ورا شريط الحالة وشريط التنقل، وبنحط مساحة
            // شريط الحالة فوق وشريط التنقل جوه الشريط السفلي — من غير أي حساب يدوي
            try {
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    window.setDecorFitsSystemWindows(false)
                    edgeToEdge = true
                    try {
                        window.statusBarColor = android.graphics.Color.TRANSPARENT
                        window.insetsController?.setSystemBarsAppearance(
                            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
                    } catch (t: Throwable) { }
                    rootHost.setOnApplyWindowInsetsListener { _, ins ->
                        val i = ins.getInsets(android.view.WindowInsets.Type.systemBars() or
                            android.view.WindowInsets.Type.displayCutout())
                        Log.i("mushaf", "[mushaf] insets raw top=" + i.top + " bottom=" + i.bottom +
                            " left=" + i.left + " right=" + i.right +
                            " rootHost=" + rootHost.width + "x" + rootHost.height)
                        // الحشوة على المحتوى: فوق لشريط الحالة والقطع، والشريط السفلي نفسه
                        // هو اللي بياخد مساحة شريط التنقل جواه — مفيش حشوة على الأب تحت
                        // الصفحة بتمتد تحت شريط الحالة: مفيش حشوة علوية خالص،
                        // والشريط نفسه شفاف عشان الصفحة تملأ الشاشة من أول بكسل
                        if (root.paddingTop != 0 || root.paddingLeft != i.left ||
                            root.paddingRight != i.right) root.setPadding(i.left, 0, i.right, 0)
                        if (statusInsetTop != i.top) {
                            statusInsetTop = i.top
                            try { pageView.insetTop = i.top; pageView.invalidate() } catch (t: Throwable) { }
                        }
                        if (navInsetApplied != i.bottom) applyNavToBar(i.bottom)
                        Log.i("mushaf", "[mushaf] insets applied rootTop=" + root.paddingTop +
                            " rootBottom=" + root.paddingBottom + " barNav=" + navInsetApplied)
                        ins
                    }
                    rootHost.requestApplyInsets()
                    Log.i("mushaf", "[mushaf] edge-to-edge on sdk=" + android.os.Build.VERSION.SDK_INT)
                }
            } catch (t: Throwable) { Log.w("mushaf", "[mushaf] e2e failed", t) }
            debugShotRequest()
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] setup failed", t)
            val tv = TextView(this).apply {
                text = "حصلت مشكلة وأنا بفتح التطبيق.\nاقفل التطبيق وافتحه تاني، ولو المشكلة كملت ابعتلي صورة الشاشة."
                textSize = 18f
                setTextColor(Color.rgb(59, 58, 85))
                gravity = Gravity.CENTER
                setBackgroundColor(paper)
                setPadding(dp(24), dp(24), dp(24), dp(24))
            }
            setContentView(tv)
        }
    }

    /** بيلد التصوير بس: نسخة الإصدار مش debuggable فالدوال دي مالهاش أي أثر. */
    private fun debugEnabled(): Boolean = try {
        (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    } catch (t: Throwable) { false }

    /** لوج واحد لهندسة الشريط وألوانه بعد أول ليّاوت — للفحص. */
    private fun barProbe(tag: String) {
        try {
            Log.i("mushaf", "[mushaf] bar colors tag=" + tag + " light=" + Theme.light +
                " bg=" + Integer.toHexString(Palette.tokens(this).barBg) +
                " gold=" + Integer.toHexString(barGold) +
                " muted=" + Integer.toHexString(barGoldMuted) +
                " label=" + Integer.toHexString(labelGray) +
                " barTop=" + bottomBar.top + " barH=" + bottomBar.height +
                " barVis=" + bottomBar.visibility + " icons=" + barIcons.size +
                " labels=" + barLabels.size + " active=" + activeIndex +
                " screen=" + resources.displayMetrics.heightPixels)
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] bar probe failed", t)
        }
    }

    private fun debugShotRequest() {
        val raw = intent?.getStringExtra("debugshot") ?: ""
        Log.i("mushaf", "[mushaf] debugshot intent name=" + raw + " debuggable=" + debugEnabled())
        if (!debugEnabled()) return
        val name = raw
        if (name.isEmpty()) return
        debugShotWaitMs = (intent?.getIntExtra("wait", 0) ?: 0).toLong().coerceIn(0L, 30000L)
        debugReadyAt = 0L
        Log.i("mushaf", "[mushaf] debugshot wait=" + debugShotWaitMs + "ms")
        Log.i("mushaf", "[mushaf] debugshot requested name=" + name)
        when (name) {
            "gateway" -> rootHost.postDelayed({ openSmartGateway() }, 600)
            "wird" -> rootHost.postDelayed({ openWirdPath() }, 600)
            "hifz" -> rootHost.postDelayed({
                if (page !in 1..PageStore.PAGE_COUNT) show(5)
                val st = intent?.getIntExtra("step", -1) ?: -1
                if (st >= 0) debugHifzStep(st) else openHifz()
            }, 900)
            "tasmi3" -> rootHost.postDelayed({ if (page !in 1..PageStore.PAGE_COUNT) show(5); openTasmi3() }, 900)
            "onboarding" -> rootHost.postDelayed({ showOnboarding() }, 600)
            "tafsir", "irab" -> rootHost.postDelayed({
                val md = if (name == "irab") 1 else 0
                // --ei surah S --ei ayah N يفتح كارت آية بعينها (للفيريفاير)
                val s = intent?.getIntExtra("surah", 0) ?: 0
                val a = intent?.getIntExtra("ayah", 0) ?: 0
                if (s > 0 && a > 0) {
                    val pg = data.pageOfAyah(s, a) ?: page
                    Log.i("mushaf", "[mushaf] debugshot cards surah=" + s + " ayah=" + a + " page=" + pg)
                    show(pg)
                    rootHost.postDelayed({ openAyahCards(pg, s, a, "", md) }, 600)
                } else {
                    if (page !in 1..PageStore.PAGE_COUNT) show(521)
                    openAyahCards(mode = md)
                }
            }, 1200)
            "more" -> rootHost.postDelayed({ openMenu() }, 600)
            "search" -> rootHost.postDelayed({
                val qq = intent?.getStringExtra("q") ?: "رحمة"
                Log.i("mushaf", "[mushaf] debugshot search q=" + qq)
                if (page !in 1..PageStore.PAGE_COUNT) show(5)
                openSearch(qq)
            }, 900)
            "searchcairo" -> rootHost.postDelayed({
                searchFace = cairo
                if (page !in 1..PageStore.PAGE_COUNT) show(5); openSearch("رحمة") }, 900)
            "searchlong" -> rootHost.postDelayed({
                if (page !in 1..PageStore.PAGE_COUNT) show(5); openSearch("تداينتم") }, 900)
            "ayahhl" -> rootHost.postDelayed({
                val s = intent?.getIntExtra("surah", 0) ?: 0
                val a = intent?.getIntExtra("ayah", 0) ?: 0
                val pg = if (s > 0 && a > 0) (data.pageOfAyah(s, a) ?: page) else page
                Log.i("mushaf", "[mushaf] debugshot ayahhl " + s + ":" + a + " page=" + pg +
                    " boxes=" + AyahBoxes.count())
                hlPage = pg; hlSurah = s; hlAyah = a
                show(pg)
            }, 900)
            "curl" -> {
                var curlTries = 0
                fun curlGo() {
                curlTries++
                // التقليب مايبدأش ولا يتصوّر قبل ما الصفحة تترسم فعليًا —
                // اللقطة كانت بتطلع «يتم تحميل صفحة…» على المحاكي البطيء
                if (pageDrawnPage != page || pageView.current() == null) {
                    if (curlTries < 120) {
                        if (curlTries % 10 == 1) Log.i("mushaf", "[mushaf] curl wait page=" + page +
                            " drawn=" + pageDrawnPage + " try=" + curlTries)
                        rootHost.postDelayed({ curlGo() }, 200)
                        return
                    }
                    Log.w("mushaf", "[mushaf] curl wait timeout page=" + page +
                        " drawn=" + pageDrawnPage)
                }
                Log.i("mushaf", "[mushaf] curl ready page=" + page + " drawn=" + pageDrawnPage +
                    " tries=" + curlTries)
                val pct = intent?.getIntExtra("pct", 50) ?: 50
                val m3 = intent?.getIntExtra("mode", 0) ?: 0
                if (page !in 2..PageStore.PAGE_COUNT) show(36)
                if (m3 == 1) {
                    getSharedPreferences("mushaf_turn", MODE_PRIVATE).edit().putInt("style", 3).apply()
                    applyTurnPrefs()
                }
                val span = pageView.width.toFloat().coerceAtLeast(1f)
                pageView.setTurn(span * pct.coerceIn(0, 100) / 100f)
                Log.i("mushaf", "[mushaf] debugshot curl pct=" + pct + " mode3d=" + m3 +
                    " turn=" + pageView.turnOffset() + " w=" + pageView.width)
                if (m3 == 0) {
                    // الخفيف: بنرسم الطيّة على Bitmap بره الشاشة بنفس بارامترات onDraw
                    prefetch()
                    rootHost.postDelayed({
                        try {
                            val w = pageView.width; val h = pageView.height
                            if (w > 0 && h > 0) {
                                val bmp = android.graphics.Bitmap.createBitmap(
                                    w, h, android.graphics.Bitmap.Config.ARGB_8888)
                                val cc = android.graphics.Canvas(bmp)
                                cc.drawColor(paper)
                                val ok = pageView.drawCurlShot(
                                    cc, pct.coerceIn(0, 100) / 100f, true)
                                if (ok) {
                                    val dir = getExternalFilesDir(null) ?: filesDir
                                    val f = File(dir, "shot-curl.png")
                                    java.io.FileOutputStream(f).use { out ->
                                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                                    }
                                    Log.i("mushaf", "[mushaf] curl shot saved=" + f.absolutePath +
                                        " pct=" + pct + " " + w + "x" + h)
                                } else {
                                    Log.w("mushaf", "[mushaf] curl shot skipped neighbor=null page=" + page)
                                }
                            }
                        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] curl shot failed", t) }
                    }, 1500)
                }
                if (m3 == 1) {
                    // 3D: الـGL مش بيتصوّر بـview.draw — بنعمل curl برمجي وبنسحب البكسل
                    // من سطح الـGL نفسه بـPixelCopy
                    try {
                        startCurl(true, pageView.height * 0.5f)
                        val cv = curlView
                        if (cv != null) {
                            val tt = android.os.SystemClock.uptimeMillis()
                            val xx = pageView.width * (100 - pct.coerceIn(0, 100)) / 100f
                            val mv = MotionEvent.obtain(tt, tt + 16, MotionEvent.ACTION_MOVE,
                                xx, pageView.height * 0.5f, 0)
                            cv.onTouchEvent(mv)
                            mv.recycle()
                            rootHost.postDelayed({ shotCurlSurface("curl3d") }, 800)
                            rootHost.postDelayed({ shotCurl3d() }, 900)
                        } else {
                            Log.w("mushaf", "[mushaf] curl3d: curlView null")
                        }
                    } catch (t: Throwable) { Log.w("mushaf", "[mushaf] curl3d failed", t) }
                }
                }
                rootHost.postDelayed({ curlGo() }, 1300)
            }
            "searchpage" -> {
                rootHost.postDelayed({ if (page !in 1..PageStore.PAGE_COUNT) show(5); openSearch("رحمة") }, 900)
                rootHost.postDelayed({ searchFirstClick?.invoke() }, 3500)
            }
            "surahindex" -> rootHost.postDelayed({ surahIndex() }, 600)
            "idxq" -> rootHost.postDelayed({ surahIndex(intent?.getStringExtra("q") ?: "") }, 700)
            "juzindex" -> rootHost.postDelayed({ juzIndex() }, 600)
            "teacher" -> {
                rootHost.postDelayed({ openSmartGateway() }, 600)
                val fr = intent?.getIntExtra("frames", 0) ?: 0
                val iv = intent?.getIntExtra("interval", 120) ?: 120
                if (fr > 0) rootHost.postDelayed({
                    debugBurst(fr, iv.toLong(), "teacher")
                }, 700)
            }
            "settings" -> rootHost.postDelayed({ settingsScreen() }, 700)
            "about" -> rootHost.postDelayed({ aboutScreen() }, 700)
            "dua" -> rootHost.postDelayed({ showOnboarding(2) }, 700)
            "reviewers" -> rootHost.postDelayed({ showOnboarding(3) }, 700)
            "onboard" -> rootHost.postDelayed({ showOnboarding(1) }, 700)
            "themes" -> rootHost.postDelayed({ settingsScreen() }, 700)
            "index" -> rootHost.postDelayed({ indexScreen(0) }, 700)
            "indexpages" -> rootHost.postDelayed({ indexScreen(1) }, 700)
            "ayah" -> rootHost.postDelayed({
                if (page !in 1..PageStore.PAGE_COUNT) show(5); ayahDialog() }, 900)
            "pagepicker" -> rootHost.postDelayed({
                if (page !in 1..PageStore.PAGE_COUNT) show(5); pagePicker(page) { } }, 900)
            "turn" -> rootHost.postDelayed({
                if (page !in 1..PageStore.PAGE_COUNT) show(5); debugTurn() }, 1200)
        }
        val shotDelay = if (name == "settings" || name == "themes") 5200L else 2600L
        rootHost.postDelayed({ barProbe("debugshot:" + name) }, 1500)
        rootHost.postDelayed({ dumpMetrics("after-layout") }, 2000)
        rootHost.postDelayed({ debugShotWhenReady(name, android.os.SystemClock.uptimeMillis()) }, shotDelay)
    }

    /** بيستنى لحد ما اللوحة تبني محتواها قبل التصوير. */
    private fun debugShotWhenReady(name: String, t0: Long) {
        if (!debugEnabled()) return
        // الـcurl بيكتب صورته بنفسه (offscreen للخفيف، PixelCopy للـ3D)
        if (name == "curl") return
        val elapsed = android.os.SystemClock.uptimeMillis() - t0
        if (elapsed < debugShotWaitMs) {
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 200)
            return
        }
        // بنستنى الصفحة نفسها تترسم (callback التحميل) مش وقت ثابت —
        // على محاكي بطيء الصورة كانت بتتحفظ قبل الرسم فبتطلع «بيتم تحميل صفحة…»
        if (pageDrawnPage != page && elapsed < 20000L) {
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 250)
            return
        }
        // الصفحة جاهزة: نستنى ٦٠٠ مللي كمان عشان الرسم والتحفيظ يخلصوا فعليًا
        // (المحقّق قاس فرق ~١٥٠ مللي ثابت بين جاهزية الصفحة واللقطة)
        if (debugReadyAt == 0L) {
            debugReadyAt = android.os.SystemClock.uptimeMillis()
            Log.i("mushaf", "[mushaf] debugshot page ready, settling 600ms")
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 600)
            return
        }
        if (android.os.SystemClock.uptimeMillis() - debugReadyAt < 600L) {
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 200)
            return
        }
        val needPanel = name == "tafsir" || name == "irab"
        val waited = android.os.SystemClock.uptimeMillis() - t0
        if (name == "search" || name == "searchpage" || name == "searchcairo" ||
            name == "searchlong") {
            val ok = if (name != "searchpage") searchDone else (searchDone && panelView == null && waited > 5500L)
            if (ok || waited > 14000L) {
                Log.i("mushaf", "[mushaf] debugshot go name=" + name + " waited=" + waited)
                debugSaveShot(name)
                return
            }
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 400)
            return
        }
        if (name == "more") {
            val md = menuDialog
            val laid = md != null && md.isShowing &&
                (md.window?.decorView?.width ?: 0) > 0
            if (laid || waited > 14000L) {
                Log.i("mushaf", "[mushaf] debugshot go name=more waited=" + waited)
                debugSaveShot(name)
                return
            }
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 400)
            return
        }
        if (name == "index" || name == "indexpages") {
            // التتابع ٢٢٠ كشف + ٨٠+٢×٢٥+١٥٠ ≈ ٤٨٠ مللي — نصوّر بعده
            if (waited > 1800L) { debugSaveShot(name); return }
            rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 300)
            return
        }
        val bodyLen = panelBodyLen()
        val ready = !needPanel || (panelView != null && bodyLen > 100)
        if (ready || waited > 14000L) {
            Log.i("mushaf", "[mushaf] debugshot go name=" + name + " waited=" + waited +
                " panelBody=" + bodyLen)
            debugSaveShot(name)
            return
        }
        rootHost.postDelayed({ debugShotWhenReady(name, t0) }, 400)
    }

    private fun panelBodyLen(): Int {
        val pv = panelView ?: return 0
        var best = 0
        fun walk(v: View) {
            if (v is TextView) {
                val n = v.text?.length ?: 0
                if (n > best) best = n
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(pv)
        return best
    }

    /** يرسم نافذة حوار فوق صورة الشاشة (الحوارات شبابيك منفصلة مش جوه decorView). */
    private fun debugCompositeDialog(cv: Canvas, d: android.app.Dialog?) {
        try {
            if (d == null || !d.isShowing) return
            val dv = d.window?.decorView ?: return
            if (dv.width <= 0 || dv.height <= 0) return
            val db = android.graphics.Bitmap.createBitmap(dv.width, dv.height,
                android.graphics.Bitmap.Config.ARGB_8888)
            dv.draw(android.graphics.Canvas(db))
            var painted = 0
            val stepX = Math.max(1, dv.width / 40)
            val stepY = Math.max(1, dv.height / 40)
            var yy = 0
            while (yy < dv.height) {
                var xx = 0
                while (xx < dv.width) {
                    if ((db.getPixel(xx, yy) ushr 24) != 0) painted++
                    xx += stepX
                }
                yy += stepY
            }
            Log.i("mushaf", "[mushaf] shot dialog bmp=" + dv.width + "x" + dv.height +
                " painted=" + painted)
            if (painted > 0) {
                val loc = IntArray(2)
                dv.getLocationOnScreen(loc)
                cv.drawBitmap(db, loc[0].toFloat(), loc[1].toFloat(), null)
                Log.i("mushaf", "[mushaf] shot composite dialog at " + loc[0] + "," + loc[1] +
                    " " + dv.width + "x" + dv.height)
            }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] shot dialog failed", t) }
    }

    /** تصوير التقليب: صورة الصفحة الحالية + ١٦ إطار كل ١٠٠ مللي أثناء تقليب حقيقي. */
    private fun debugTurn() {
        if (!debugEnabled()) return
        val dir = getExternalFilesDir(null) ?: filesDir
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val tries = intArrayOf(0)
        val r = object : Runnable {
            override fun run() {
                val b = pageView.current() ?: lastBmp
                if (b == null && tries[0]++ < 30) { h.postDelayed(this, 100L); return }
                if (b != null) {
                    try {
                        java.io.FileOutputStream(File(dir, "page-" + page + ".png")).use {
                            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                        }
                        Log.i("mushaf", "[mushaf] debug page bitmap page=" + page + " " +
                            b.width + "x" + b.height)
                    } catch (t: Throwable) {
                        Log.w("mushaf", "[mushaf] debug page bitmap failed", t)
                    }
                } else {
                    Log.w("mushaf", "[mushaf] debug page bitmap null page=" + page +
                        " tries=" + tries[0])
                }
                Log.i("mushaf", "[mushaf] turn pre offset=" + pageView.turnOffset() +
                    " page=" + page + " w=" + pageView.width)
                debugSample(26)
                h.postDelayed({
                    Log.i("mushaf", "[mushaf] turn start page=" + page + " w=" + pageView.width)
                    finishTurn(pageView.width * 0.6f, dp(1400).toFloat())
                }, 150)
            }
        }
        h.post(r)
    }

    /** عيّنات رقمية لإزاحة التقليب كل ٥٠ مللي — إثبات أو نفي الرجوع من غير صور. */
    private fun debugSample(n: Int) {
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val i = intArrayOf(0)
        val t0 = android.os.SystemClock.uptimeMillis()
        val r = object : Runnable {
            override fun run() {
                val off = pageView.turnOffset()
                val w = pageView.width.toFloat().let { if (it <= 0f) 1f else it }
                Log.i("mushaf", "[mushaf] turn sample " + i[0] + " page=" + page +
                    " offset=" + java.lang.String.format(java.util.Locale.US, "%.1f", off) +
                    " frac=" + java.lang.String.format(java.util.Locale.US, "%.3f", off / w) +
                    " t=" + (android.os.SystemClock.uptimeMillis() - t0))
                i[0]++
                if (i[0] < n) h.postDelayed(this, 50L)
            }
        }
        h.post(r)
    }

    private fun debugBurst(n: Int, intervalMs: Long = 100L, prefix: String = "turn") {
        val dir = getExternalFilesDir(null) ?: filesDir
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val i = intArrayOf(0)
        val r = object : Runnable {
            override fun run() {
                try {
                    val v = rootHost
                    if (v.width > 0 && v.height > 0) {
                        val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height,
                            android.graphics.Bitmap.Config.ARGB_8888)
                        v.draw(android.graphics.Canvas(bmp))
                        java.io.FileOutputStream(File(dir, prefix + "-" + i[0] + ".png")).use {
                            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                        }
                        Log.i("mushaf", "[mushaf] frame " + prefix + " " + i[0] + " page=" + page +
                            " offset=" + pageView.turnOffset())
                        bmp.recycle()
                    }
                } catch (t: Throwable) { Log.w("mushaf", "[mushaf] turn frame failed", t) }
                i[0]++
                if (i[0] < n) h.postDelayed(this, intervalMs)
            }
        }
        h.post(r)
    }

    private fun debugSaveShot(name: String) {
        if (!debugEnabled()) return
        try {
            val v = window.decorView
            if (v.width <= 0 || v.height <= 0) {
                Log.w("mushaf", "[mushaf] shot skipped: view not laid out")
                return
            }
            val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height,
                android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(bmp)
            v.draw(cv)
            // النوافذ (زي «المزيد») شبابيك منفصلة مش جوه decorView — نرسمها فوق
            val md = menuDialog
            if (md != null && md.isShowing) {
                val dv = md.window?.decorView
                if (dv != null && dv.width > 0 && dv.height > 0) {
                    val db = android.graphics.Bitmap.createBitmap(dv.width, dv.height,
                        android.graphics.Bitmap.Config.ARGB_8888)
                    dv.draw(android.graphics.Canvas(db))
                    var painted = 0
                    val stepX = Math.max(1, dv.width / 40)
                    val stepY = Math.max(1, dv.height / 40)
                    var yy = 0
                    while (yy < dv.height) {
                        var xx = 0
                        while (xx < dv.width) {
                            if ((db.getPixel(xx, yy) ushr 24) != 0) painted++
                            xx += stepX
                        }
                        yy += stepY
                    }
                    Log.i("mushaf", "[mushaf] shot dialog bmp=" + dv.width + "x" + dv.height +
                        " painted=" + painted)
                    if (painted > 0) {
                        val loc = IntArray(2)
                        dv.getLocationOnScreen(loc)
                        cv.drawBitmap(db, loc[0].toFloat(), loc[1].toFloat(), null)
                        Log.i("mushaf", "[mushaf] shot composite dialog at " + loc[0] + "," + loc[1] +
                            " " + dv.width + "x" + dv.height)
                    }
                }
            }
            val sd = lastShotDialog
            if (sd != null && sd !== menuDialog) debugCompositeDialog(cv, sd)
            val dir = getExternalFilesDir(null) ?: filesDir
            val f = File(dir, "shot-" + name + ".png")
            java.io.FileOutputStream(f).use { out ->
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            Log.i("mushaf", "[mushaf] shot saved=" + f.absolutePath + " " + v.width + "x" + v.height)
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] shot failed", t)
        }
    }

    /** تصوير الـ3D بطريقتين: PixelCopy على الشباك + view.draw — عشان نقارن. */
    private fun shotCurl3d() {
        try {
            val w = rootHost.width; val h = rootHost.height
            if (w > 0 && h > 0) {
                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                val cv2 = android.graphics.Canvas(bmp)
                rootHost.draw(cv2)
                val dir = getExternalFilesDir(null) ?: filesDir
                val f = File(dir, "shot-curl3d-view.png")
                java.io.FileOutputStream(f).use { out ->
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                Log.i("mushaf", "[mushaf] curl3d view.draw saved=" + f.absolutePath + " " + w + "x" + h)
            }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] curl3d view.draw failed", t) }
        try {
            val w = rootHost.width; val h = rootHost.height
            if (w <= 0 || h <= 0) return
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(window, bmp, { result ->
                try {
                    if (result == android.view.PixelCopy.SUCCESS) {
                        val dir = getExternalFilesDir(null) ?: filesDir
                        val f = File(dir, "shot-curl3d-win.png")
                        java.io.FileOutputStream(f).use { out ->
                            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                        }
                        Log.i("mushaf", "[mushaf] curl3d window saved=" + f.absolutePath)
                    } else {
                        Log.w("mushaf", "[mushaf] curl3d window result=" + result)
                    }
                } catch (t: Throwable) { Log.w("mushaf", "[mushaf] curl3d window save failed", t) }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] curl3d window error", t) }
    }

    /** تصوير سطح الـGL (CurlView) — view.draw بيطلع أسود على GLSurfaceView. */
    private fun shotCurlSurface(name: String) {
        val cv = curlView ?: return
        try {
            val w = cv.width; val h = cv.height
            if (w <= 0 || h <= 0) { Log.w("mushaf", "[mushaf] shot surface size 0"); return }
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(cv, bmp, { result ->
                try {
                    if (result == android.view.PixelCopy.SUCCESS) {
                        val dir = getExternalFilesDir(null) ?: filesDir
                        val f = File(dir, "shot-" + name + ".png")
                        java.io.FileOutputStream(f).use { out ->
                            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                        }
                        Log.i("mushaf", "[mushaf] shot surface saved=" + f.absolutePath + " " + w + "x" + h)
                    } else {
                        Log.w("mushaf", "[mushaf] shot surface result=" + result)
                    }
                } catch (t: Throwable) { Log.w("mushaf", "[mushaf] shot surface save failed", t) }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] shot surface error", t) }
    }

    private fun setup() {
        store = PageStore(this).apply {
            targetWidthPx = resources.displayMetrics.widthPixels
        }
        bookmarks = Bookmarks(this)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paper)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        // المساحة الحقيقية للنافذة بتيجي من الـWindowInsets مش من مقاس الشاشة:
        // من غير كده الشريط السفلي بيقع ٩٦ بكسل تحت شريط تنقل النظام.
        // الحشو لازم يتطبق من أول ليّاوت — الليسنر لو ماوصلش الشريط بيقع تحت شريط النظام
        // مفيش أي حساب يدوي لمساحة شريط التنقل: الحشوة كلها بتيجي من الـinsets
        // في الليسنر اللي فوق (rootHost) — واللي مش بيوصل، الشريط بيكمّل لنفسه.

        pageArea = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        pageView = PageView(this)
        // إعدادات التقليب بعد ما الصفحة تتولد (قبل كده كانت بتضرب lateinit)
        applyTurnPrefs()
        pageArea.addView(pageView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // حالة واضحة بدل الشاشة الفاضية: تحميل / خطأ
        statusView = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.rgb(59, 58, 85))
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        hlOverlay = HlOverlay(this)
        pageArea.addView(hlOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        hifzBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.rgb(0x0A, 0x2A, 0x26))
                setStroke(dp(1), Color.argb(0x99, 0x4F, 0xD8, 0xC4))
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        hifzBarText = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 12f; typeface = cairoBold
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setLineSpacing(0f, 1.0f)
            // شيب «جزء/حزب» مرسوم فوق آخر الشريط من اليمين — النص مايعديش تحته
            setPadding(0, 0, dp(120), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hifzBarToggle = TextView(this).apply {
            text = "إظهار"; setTextColor(Color.rgb(0x4F, 0xD8, 0xC4)); textSize = 13f
            typeface = cairoBold; isClickable = true
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { toggleHifzCover() }
        }
        val hifzBarClose = TextView(this).apply {
            text = "✕"; setTextColor(Color.argb(0xCC, 0xFF, 0xFF, 0xFF)); textSize = 15f
            isClickable = true
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { exitHifzMode() }
        }
        hifzBarNext = TextView(this).apply {
            text = "التالي ›"; setTextColor(Color.rgb(0xF2, 0xD0, 0x7A)); textSize = 13f
            typeface = cairoBold; isClickable = true
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { hifzCurNext() }
        }
        hifzBar!!.addView(hifzBarText)
        hifzBar!!.addView(hifzBarNext)
        hifzBar!!.addView(hifzBarToggle)
        hifzBar!!.addView(hifzBarClose)
        pageArea.addView(hifzBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP).apply { setMargins(dp(12), dp(12), dp(12), 0) })

        pageArea.addView(statusView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER))


        bookmarkMark = Ribbon(this).apply { visibility = View.GONE }
        pageArea.addView(bookmarkMark, FrameLayout.LayoutParams(dp(26), dp(26)))

        // الجزء والحزب: تاب أسود على الحد العلوي، ملزوق في الطرف اليمين، حرفه السفلي على خط الإطار
        juzTab = JuzTab(this).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Log.i("mushaf", "[mushaf] juz tab tap page=" + page + " -> index (juz tab)")
                indexScreen(0, pagesTab = !tasmi3Visible())
            }
        }
        pageArea.addView(juzTab, FrameLayout.LayoutParams(
            JuzTab.TAB_W.toInt(), JuzTab.TAB_H.toInt()))
        // مساحة لمس أوسع ٨dp حوالين التاب بتتعامل جوّه gestures() — مفيش TouchDelegate
        // عشان ما يبقاش فيه شريط ميت حوالين التاب

        bottomBar = buildBottomBar()
        bottomBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncBarFill() }

        root.addView(pageArea)
        // «ورد اليوم» — كلمة صغيرة فوق خط التقدم بالظبط (طلب إسلام)
        // الحشو من الجهتين (setPaddingRelative) عشان الكلمة ما تلزقش في حرف الشاشة وتتقص،
        // وأدنى ارتفاع + حشو فوق وتحت عشان نازل الحروف يفضل جوه بعيد عن شريط التنقل
        wirdLabel = android.widget.TextView(this).apply {
            text = "ورد اليوم"
            textSize = 9f
            typeface = cairo
            setTextColor(Color.argb(0xCC, 0xC8, 0xB4, 0x78))
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPaddingRelative(dp(14), 0, dp(14), 0)
            minHeight = dp(30)
            includeFontPadding = false
            isClickable = true
            setOnClickListener { openWirdPath() }
        }
        // ارتفاع الصف ثابت ٣٠dp: العنصر كان wrap_content بارتفاع ٣٠ بكسل بس والنص بيرسم أطول
        // منه فبيتقص جوّه حدوده (تشخيص الأب من شجرة الـaccessibility)
        root.addView(wirdLabel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(30)))
        val wl = wirdLabel
        wl?.post {
            val tv = wl
            if (tv.width > 0 && ::bottomBar.isInitialized) {
                val tw = tv.paint.measureText(tv.text.toString()).toInt()
                val aw = tv.width - tv.paddingLeft - tv.paddingRight
                Log.i("mushaf", "[mushaf] wird label h=" + tv.height + " y=" + tv.top + ".." + tv.bottom +
                    " barTop=" + bottomBar.top + " textW=" + tw + " availW=" + aw +
                    " padL=" + tv.paddingLeft + " padR=" + tv.paddingRight +
                    " gapToBar=" + (bottomBar.top - tv.bottom) + " clippedW=" + (tw > aw))
            }
        }
        root.addView(bottomBar)
        rootHost = FrameLayout(this)
        // خلفية الـrootHost بلون الثيم: منطقة حشوة شريط التنقل كانت بتطلع بيضاء تحت الشريط السفلي
        try { rootHost.setBackgroundColor(Palette.tokens(this).bg1) } catch (t: Throwable) { }
        rootHost.addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(rootHost)

        data = QuranData(this)
        wird = Wird(this)
        bookmarkMark.isClickable = true
        bookmarkMark.setOnClickListener { toggleBookmark() }
        wirePress(root)

        pageView.setOnTouchListener(gestures())
        pageView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleOverlays() }
        pageArea.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleOverlays() }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBarBackdrop(lastBmp) }

        rootHost.post { enforceBottomInset() }
        bottomBar.post {
            Log.i("mushaf", "[mushaf] bar rect=" + bottomBar.top + ".." + bottomBar.bottom +
                " h=" + bottomBar.height + " page=" + pageArea.width + "x" + pageArea.height)
        }
        selfCheckJuz()
        loadHifzPrefs()
        // أول مرة: الغلاف (صفحة ٠) وبعده الضهر (صفحة ٥٢٣) — صفحات في تسلسل المصحف نفسه
        page = bookmarks.lastPage().coerceIn(0, PageStore.PAGE_COUNT + 1)
        Log.i("mushaf", "[mushaf] first_run_done=" + (if (firstRunDone()) 1 else 0))
        if (firstRunDone()) {
            show(page)
        } else {
            show(0)
            showOnboarding()
        }
        setupNotices()
        autoCheckUpdate()
    }

    /**
     * فحص تحديث تلقائي عند فتح التطبيق: يقرا آخر release من GitHub، ويقارن رقمه
     * بالـversionCode اللي في التطبيق. لو فيه أحدث بيسأل المستخدم وينزّل ويثبّت.
     */
    private var autoChecked = false
    private fun autoCheckUpdate() {
        if (autoChecked) return
        autoChecked = true
        Thread {
            val info = Updater.latest() ?: return@Thread
            val cur = Updater.currentVersion(this)
            Log.i("mushaf", "[mushaf] update check latest=" + info.version + " current=" + cur)
            if (info.version <= cur) return@Thread
            runOnUiThread {
                AlertDialog.Builder(this).setTitle("نسخة جديدة " + ar(info.version))
                    .setMessage("عندك النسخة " + ar(cur) + ". هتنزّل النسخة الجديدة (" +
                        ar((info.size / (1024 * 1024)).toInt()) + " ميجا) وتفتح شاشة التثبيت. " +
                        "علامات الحفظ والورد وبياناتك بتفضل زي ما هي.")
                    .setPositiveButton("نزّل") { _, _ ->
                        if (!Updater.canInstall(this)) {
                            pendingUpdate = info
                            AlertDialog.Builder(this).setTitle("محتاج إذن التثبيت")
                                .setMessage("أندرويد لازم يسمح للمصحف إنه يثبّت التحديث. " +
                                    "هفتحلك الإعدادات دلوقتي: فعّل «السماح من هذا المصدر»، وبعدها ارجع للتطبيق — " +
                                    "التنزيل والتثبيت هيكمّلوا لوحدهم، مش هتحتاج تعمل حاجة تاني.")
                                .setPositiveButton("افتح الإعدادات") { _, _ ->
                                    Log.i("mushaf", "[mushaf] update open install settings")
                                    Updater.openInstallSettings(this)
                                }
                                .setNegativeButton("✕ بعدين", null).show().also { d -> styleDialog(d) }
                        } else {
                            downloadUpdate(info)
                        }
                    }
                    .setNegativeButton("✕ بعدين", null).show().also { d -> styleDialog(d) }
            }
        }.start()
    }

    /**
     * المواضع محسوبة بإحداثيات الصفحة الأصلية فتلزق في زخرفة الإطار مهما كان التمدد.
     *
     * ممنوع نهائياً تغيير layoutParams من جوه layout pass: ده كان بيعمل requestLayout كل فريم
     * فتعلق الشاشة (اللوج: requestLayout() improperly called by JuzTab during second layout pass).
     * فالحساب بيتأجّل بـpost لحد ما الـlayout يخلص، وبيتطبق بس لو الأرقام اتغيرت فعلاً.
     */
    private var overlayPending = false
    private var bmX = -1; private var bmY = -1; private var bmW = -1; private var bmH = -1
    private var tbY = -1; private var tbW = -1; private var tbH = -1

    private fun scheduleOverlays() {
        if (overlayPending) return
        overlayPending = true
        pageArea.post {
            overlayPending = false
            positionOverlays()
        }
    }

    private fun positionOverlays() {
        val sx = pageView.scaleX()
        val sy = pageView.scaleY()
        if (sx <= 0f || sy <= 0f) return
        val ox = pageView.offsetX()
        val oy = pageView.offsetY()
        fun px(x: Int) = (ox + (x - PageView.FX0) * sx).toInt()
        fun py(y: Int) = (oy + (y - PageView.FY0) * sy).toInt()

        // علامة الحفظ: شمال على شريط الزخرفة العلوي
        val minMark = dp(34)
        val w1 = Math.max(minMark, ((226 - 170) * sx).toInt())
        val h1 = Math.max(minMark, ((124 - 44) * sy).toInt())
        val x1 = px(170)
        val y1 = py(44)
        if (w1 != bmW || h1 != bmH || x1 != bmX || y1 != bmY) {
            bmW = w1; bmH = h1; bmX = x1; bmY = y1
            val bm = bookmarkMark.layoutParams as FrameLayout.LayoutParams
            bm.width = w1
            bm.height = h1
            bm.gravity = Gravity.TOP or Gravity.LEFT
            bm.leftMargin = x1
            bm.topMargin = y1
            bookmarkMark.layoutParams = bm
        }

        // الجزء والحزب: تاب على الحد العلوي يمين، حرفه السفلي على خط الإطار
        val w2 = (JuzTab.TAB_W * sx).toInt()
        val h2 = (JuzTab.TAB_H * sy).toInt()
        val y2 = py(JuzTab.TAB_TOP.toInt())
        if (w2 != tbW || h2 != tbH || y2 != tbY) {
            tbW = w2; tbH = h2; tbY = y2
            val tl = juzTab.layoutParams as FrameLayout.LayoutParams
            tl.width = w2
            tl.height = h2
            tl.gravity = Gravity.TOP or Gravity.RIGHT
            tl.rightMargin = 0
            tl.topMargin = y2
            juzTab.layoutParams = tl
        }
        // مقياس الرسم بس (invalidate، مفيش layout)
        juzTab.setScale(sx, sy)
    }

    private fun updateMarks() {
        // الغلاف والضهر مش صفحات مصحف: مفيش علامة حفظ ولا جزء/حزب عليهم
        val isMushaf = page in 1..PageStore.PAGE_COUNT
        // علامة الحفظ ظاهرة دايماً زي التصميم اللي إسلام وافق عليه (كانت بتختفي فمكانش ليها أي أثر)
        bookmarkMark.visibility = if (isMushaf) View.VISIBLE else View.GONE
        juzTab.visibility = if (isMushaf) View.VISIBLE else View.GONE
        bookmarkMark.marked = bookmarks.isMarked(page)
        bookmarkMark.contentDescription = if (bookmarkMark.marked) "علامة الحفظ — محفوظة" else "علامة الحفظ — مش محفوظة"
        // يجهّز تفسير/إعراب السورة في الخلفية قبل ما حد يطلبهم
        for (sg in data.segsOf(page)) data.preload(sg.surah)
        scheduleOverlays()
    }

    private fun buildBottomBar(): FrameLayout = FrameLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58))
        // إطار الجلاس: حواف عليا مدوّرة + خط ذهبي رفيع + تعبئة شفافة جداً
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                dp(16).toFloat(), dp(16).toFloat(),
                dp(16).toFloat(), dp(16).toFloat(),
                0f, 0f, 0f, 0f)
            // خلفية الشريط: كحلي #142831 بعتامة ٨٨٪ — الكلام والأيقونات بقوا باينين فوق صفحة المصحف
            setColor(Palette.tokens(context).barBg)
            // مفيش حدود سفلية: الخط الذهبي كان بيبان كشريط زيتوني في آخر بكسل الشاشة
            setStroke(0, Color.TRANSPARENT)
        }
        clipToOutline = true
        // خط تقدم الورد: مسار خافت ٢dp + تقدّم ذهبي فوقه
        addView(View(context).apply {
            setBackgroundColor(Color.argb(0x33, 0xC8, 0xB4, 0x78))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.TOP))
        wirdLine = View(context).apply {
            setBackgroundColor(Color.argb(0xFF, 0xC8, 0xB4, 0x78))
            isClickable = true
            setOnClickListener { openWirdPath() }
        }
        addView(wirdLine, FrameLayout.LayoutParams(0, dp(2), Gravity.TOP))
        // ١) ضبابية: آخر شريط من الصفحة مصغّر جداً وبعدين مكبّر = blur ناعم
        // الضبابية خفيفة (٥٠٪) — كانت ٩٥٪ فالصفحة الكريمية كانت بتطغى على الكحلي
        barBlur = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            alpha = 0.50f
        }
        addView(barBlur, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // ٢) تلوين كحلي خفيف فوق الضبابية (٦٪) — الضبابية واللمعة هما اللي بيعملوا شكل الجلاس
        // تلوين كحلي قوي فوق الضبابية — الشريط لازم يبان كحلي غامق زي تصميم إسلام
        // (#142831) عشان الأيقونات الذهبية #C8B478 والنصوص #C0D0D0 تبان واضحة
        addView(View(context).apply { setBackgroundColor(Palette.tokens(context).barBg) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // ٣) لمعة داخلية من فوق
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0x26, 0xFF, 0xFF, 0xFF), Color.TRANSPARENT))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)))
        // ٤) كبسولة التنقل الزجاجية — عنصر واحد بيتحرك بين الأيقونات
        capsule = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(11).toFloat()
                setColor(Color.argb(0x38, 0xC8, 0xB4, 0x78))
                setStroke(dp(1), Color.argb(0xC0, 0xC8, 0xB4, 0x78))
            }
        }
        addView(capsule, FrameLayout.LayoutParams(dp(44), dp(30)).apply {
            gravity = Gravity.TOP or Gravity.START
            topMargin = dp(5)
        })
        // ٥) العناصر
        barRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(5), 0, dp(5))
            // خمسة عناصر بس — من اليمين: فهرس · بحث عن آية · التفسير · الإعراب · المزيد
            val items = listOf(
                Triple("فهرس", "menu", 0),
                Triple("بحث عن آية", "search", 1),
                Triple("التفسير", "tafsir", 2),
                Triple("الإعراب", "irab", 3),
                Triple("المزيد", "more", 4))
            items.forEach { item ->
                addView(barItem(item.first, item.second) { onBarItem(item.third, item.first) })
            }
        }
        addView(barRow, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        barRow.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeCapsule(false) }
    }

    /** يحرّك كبسولة التنقل بحركة سلسة (مش قفزة) ويحدّث ألوان الأيقونات والأسماء. */
    private fun placeCapsule(animate: Boolean) {
        if (!::barRow.isInitialized || !::capsule.isInitialized) return
        val w = barRow.width
        if (w <= 0) return
        if (activeIndex < 0) { capsule.visibility = View.GONE; return }
        capsule.visibility = View.VISIBLE
        val n = if (barIcons.isEmpty()) 1 else barIcons.size
        val cell = w / n.toFloat()
        val cw = (if (capsule.width > 0) capsule.width else dp(44)).toFloat()
        // الشريط بيترص من اليمين للشمال، فالكبسولة لازم تتحسب من اليمين
        val rtl = barRow.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val target = if (rtl) w - cell * (activeIndex + 1) + (cell - cw) / 2f
                     else cell * activeIndex + (cell - cw) / 2f
        if (animate) {
            capsule.animate().x(target).setDuration(300)
                .setInterpolator(OvershootInterpolator(1.1f)).start()
        } else {
            capsule.x = target
        }
        for (i in barIcons.indices) {
            val on = i == activeIndex
            barIcons[i].tint = if (on) barGold else barGoldMuted
            barLabels[i].setTextColor(if (on) barGold else labelGray)
            if (on) {
                Log.i("mushaf", "[mushaf] bar colors light=" + Theme.light +
                    " bg=" + Integer.toHexString(Palette.tokens(this).barBg) +
                    " gold=" + Integer.toHexString(barGold) +
                    " muted=" + Integer.toHexString(barGoldMuted) +
                    " label=" + Integer.toHexString(labelGray) +
                    " barTop=" + bottomBar.top + " barH=" + bottomBar.height +
                    " barVis=" + bottomBar.visibility + " icons=" + barIcons.size +
                    " active=" + activeIndex)
            }
            barLabels[i].typeface = cairoBold
        }
    }

    /**
     * ضبابية رخيصة للخلفية: آخر شريط من الصفحة → تصغير لـ٤٠×١٠ → تكبير لحجم الشريط بالتنعيم.
     * ٤٠×١٠ صغيرة كفاية إن النص يبقى معمّى، وكبيرة كفاية إن خطوط النص تفضل باينة كأثر.
     */
    private fun updateBarBackdrop(bmp: Bitmap?) {
        if (bmp == null || !::barBlur.isInitialized) return
        try {
            val sh = (bmp.height * 0.16f).toInt().coerceAtLeast(8)
            val strip = Bitmap.createBitmap(bmp, 0, bmp.height - sh, bmp.width, sh)
            val tiny = Bitmap.createScaledBitmap(strip, 40, 10, true)
            val w = if (barBlur.width > 0) barBlur.width else dp(360)
            val hh = if (barBlur.height > 0) barBlur.height else dp(58)
            val soft = Bitmap.createScaledBitmap(tiny, w, hh, true)
            barBlur.setImageBitmap(soft)
            Log.i("mushaf", "[mushaf] bar backdrop ${w}x$hh from strip ${strip.width}x$sh")
        } catch (t: Throwable) {
            barBlur.setImageBitmap(null)
            Log.w("mushaf", "[mushaf] bar backdrop failed: ${t.javaClass.simpleName}")
        }
    }

    /** عنصر في الشريط: أيقونة ذهبية خطية + اسم صغير تحتها. */
    /** خلية في الشريط: بترد على اللمس فورًا (تصغير ١٠٠ مللي) وبتهزّ هزة خفيفة. */
    private inner class BarCell(ctx: android.content.Context) : LinearLayout(ctx) {
        var onDown: (() -> Unit)? = null
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    animate().scaleX(0.93f).scaleY(0.93f).setDuration(80).start()
                    onDown?.invoke()
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL ->
                    animate().scaleX(1f).scaleY(1f).setDuration(140)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
            }
            return super.onTouchEvent(e)
        }
    }

    /** هزة الشريط: خفيفة عند اللمس، أقوى عند فتح الشاشة. بتتحكم من مكان واحد. */
    // بيتقرأ من الإعدادات في onCreate بعد super.onCreate — القراءة هنا كانت بتضرب NPE
    // لأن الـContext مش متعمله attach غير بعد الكونستركتور.
    private var hapticsOn = true
    /** مركز الزر اللي فتح الشاشة — نقطة بداية الكشف الدائري. */
    private var lastBarCx = 0
    private var lastBarCy = 0

    /** الأنيميشن مفتوح من إعدادات النظام؟ */
    private fun animationsOn(): Boolean {
        if (!Palette.anim(this)) return false
        return try {
            android.provider.Settings.Global.getFloat(contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        } catch (t: Throwable) { true }
    }
    private fun barHaptic(strong: Boolean) {
        if (!hapticsOn) return
        try {
            val v: View = if (::bottomBar.isInitialized) bottomBar else rootHost
            val id = if (strong) android.view.HapticFeedbackConstants.CONTEXT_CLICK
                     else android.view.HapticFeedbackConstants.KEYBOARD_TAP
            v.performHapticFeedback(id)
        } catch (t: Throwable) { }
    }

    private fun barItem(label: String, kind: String, onClick: () -> Unit): LinearLayout =
        BarCell(this).apply {
            onDown = { barHaptic(false) }
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            val ic = BarIcon(context, kind).apply { tint = barGoldMuted }
            barIcons.add(ic)
            addView(ic, LinearLayout.LayoutParams(dp(20), dp(20)))
            val tv = TextView(context).apply {
                text = label
                textSize = 8.5f
                gravity = Gravity.CENTER
                typeface = cairoBold
                setTextColor(labelGray)
                setPadding(0, dp(1), 0, 0)
                setShadowLayer(3f, 0f, 1f, Color.argb(0x66, 0, 0, 0))
                // سطر واحد دايماً: لو ضاقت المساحة الخط يصغر، مش الاسم يتقص أو يتكسر
                maxLines = 1
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setIncludeFontPadding(false)
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                tv.setAutoSizeTextTypeUniformWithConfiguration(
                    6, 9, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            }
            barLabels.add(tv)
            addView(tv)
            setOnClickListener { onClick() }
        }

    private fun onBarItem(index: Int, label: String) {
        Log.i("mushaf", "[mushaf] bar tap index=" + index + " label=" + label)
        barHaptic(true)
        try {
            if (::barRow.isInitialized && index in 0 until barRow.childCount) {
                val cell = barRow.getChildAt(index)
                val loc = IntArray(2)
                cell.getLocationOnScreen(loc)
                lastBarCx = loc[0] + cell.width / 2
                lastBarCy = loc[1] + cell.height / 2
            }
        } catch (t: Throwable) { }
        when (index) {
            0 -> surahIndex()
            1 -> openSearch(null)
            2 -> openTafsir()
            3 -> openIrab()
            4 -> openMenu()
            else -> {
                toast("«$label» هيتضاف قريباً")
            }
        }
        // التفعيل بعد فتح اللوحة: اللوحة نفسها بتقفل اللي قبلها فماينفعش نفعّل قبلها
        activeIndex = index
        placeCapsule(true)
    }

    /**
     * بداية كل جزء — مأخوذة من طبقة النص في ملف الـPDF نفسه (pdftotext: «جزء N» في رأس صفحة البداية)،
     * مش من قراءة العين. ٣٠ جزء، وكل جزء ١٥–٢٤ صفحة.
     */
    private val JUZ_PAGES = intArrayOf(
        2, 20, 36, 52, 68, 84, 99, 116, 132, 148,
        164, 181, 199, 216, 233, 250, 268, 284, 302, 320,
        336, 353, 370, 388, 404, 423, 440, 459, 478, 498)

    /** نفس الجدول، منسوخ من طبقة نص الـPDF — مرجع للفحص الذاتي بس. مايتعدلش. */
    private val JUZ_REFERENCE = intArrayOf(
        2, 20, 36, 52, 68, 84, 99, 116, 132, 148,
        164, 181, 199, 216, 233, 250, 268, 284, 302, 320,
        336, 353, 370, 388, 404, 423, 440, 459, 478, 498)

    /** فحص ذاتي عند التشغيل: لو الجدول اتغيّر بالغلط، يتسجل في اللوج بدل ما يظهر رقم غلط. */
    private fun selfCheckJuz() {
        if (JUZ_PAGES.size != 30) {
            Log.w("mushaf", "[mushaf] juz mismatch table size got=${JUZ_PAGES.size} expected=30")
            return
        }
        for (i in JUZ_PAGES.indices) {
            if (JUZ_PAGES[i] != JUZ_REFERENCE[i]) {
                Log.w("mushaf", "[mushaf] juz mismatch juz=${i + 1} expected=${JUZ_REFERENCE[i]} got=${JUZ_PAGES[i]}")
            }
        }
        for (i in 1 until JUZ_PAGES.size) {
            val span = JUZ_PAGES[i] - JUZ_PAGES[i - 1]
            if (span < 15 || span > 25) {
                Log.w("mushaf", "[mushaf] juz mismatch span juz=${i + 1} pages=$span")
            }
        }
    }

    private fun ar(n: Int): String {
        val d = "٠١٢٣٤٥٦٧٨٩"
        val sb = StringBuilder()
        for (c in n.toString()) sb.append(d[c - '0'])
        return sb.toString()
    }

    private fun juzHizb(p: Int): Pair<Int, Int> {
        var j = 1
        for (i in JUZ_PAGES.indices) if (p >= JUZ_PAGES[i]) j = i + 1
        // قاعدة إسلام: الحزب = (الجزء − ١) × ٢ + ٢ — الحزب التاني لكل جزء، ثابت
        val hizb = 2 * j
        return Pair(j, hizb)
    }

    // ======================= حركة ورد فعل لمس =======================

    /** رد فعل الضغط: الشكل وقت الراحة زي ما هو، الضغطة بس هي اللي تبان. */
    private fun wirePress(v: View) {
        if (v !is PageView && v.isClickable && v.alpha >= 1f) {
            val lp = v.layoutParams
            val fullScreen = lp != null &&
                lp.width == ViewGroup.LayoutParams.MATCH_PARENT &&
                lp.height == ViewGroup.LayoutParams.MATCH_PARENT
            if (!fullScreen) v.setOnTouchListener { view, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> view.alpha = 0.55f
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
                }
                false
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) wirePress(v.getChildAt(i))
    }

    /** دخول الشاشات: ٨dp إزاحة + ظهور في ١٦٠ مللي. */
    private fun animIn(v: View) {
        v.alpha = 0f
        v.translationY = dp(8).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(160).start()
    }

    /** خروج الشاشات: الحالة بتتقفل فورًا، والشاشة تتشال بعد ١٧٠ مللي. */
    private fun fadeOutRemove(v: View) {
        v.isClickable = false
        v.isEnabled = false
        v.animate().alpha(0f).translationY(dp(8).toFloat()).setDuration(160).start()
        rootHost.postDelayed({
            try { if (v.parent === rootHost) rootHost.removeView(v) } catch (t: Throwable) { }
        }, 170)
    }

    private fun haptic(v: View) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30)
                v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            else v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        } catch (t: Throwable) { }
    }

    private fun showStatus(t: String) {
        statusView.animate().cancel()
        statusView.alpha = 0f
        statusView.text = t
        statusView.visibility = View.VISIBLE
        statusView.animate().alpha(1f).setDuration(120).start()
    }

    private fun hideStatus() {
        statusView.animate().cancel()
        statusView.animate().alpha(0f).setDuration(120).withEndAction {
            statusView.visibility = View.GONE
            statusView.alpha = 1f
        }.start()
    }

    /**
     * يحسب مستطيلات الآية المطلوبة ويرسمها. لو الخريطة لسه بتتحمّل، بيسجّل الطلب
     * ويتنفّذ أول ما التحميل يخلص — عشان أول بحث بعد فتح التطبيق مايفوّتش التظليل.
     */
    private fun applyHighlightNow(asked: Int) {
        val want = asked == hlPage && hlSurah > 0
        val hr = if (want) AyahBoxes.getOnPage(hlSurah, hlAyah, asked) else null
        pageView.setHighlight(hr)
        try { hlOverlay?.set(pageView, hr) } catch (t: Throwable) { }
        if (want) {
            Log.i("mushaf", "[mushaf] hl page=" + asked + " ayah=" + hlSurah + ":" + hlAyah +
                " rects=" + (hr?.size ?: -1) + " loaded=" + AyahBoxes.loaded)
        }
        if (want && hr == null && !AyahBoxes.loaded) {
            Log.i("mushaf", "[mushaf] hl pending until boxes load ayah=" + hlSurah + ":" + hlAyah)
            AyahBoxes.onLoaded = {
                runOnUiThread {
                    Log.i("mushaf", "[mushaf] hl pending applied ayah=" + hlSurah + ":" + hlAyah)
                    applyHighlightNow(page)
                }
            }
        }
    }

    /**
     * يشيل علامة نتيجة البحث من الحالة ومن الرسم مع بعض: قلب صفحة، قفل البحث،
     * أو مسح كلمة البحث. من غير كده العلامة بتفضل مرسومة على الصفحة اللي بعدها.
     */
    private fun clearSearchHighlight() {
        try {
            hlSurah = 0
            hlAyah = 0
            hlPage = -1
            pageView.setHighlight(null)
            hlOverlay?.clear()
            Log.i("mushaf", "[mushaf] hl cleared")
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] hl clear failed", t) }
    }

    /** يرجّع الشريط السفلي لحالته المحايدة: مفيش عنصر مفعّل (كبسولة مخفية وألوان باهتة). */
    private fun clearBarActive() {
        if (activeIndex < 0) return
        activeIndex = -1
        try {
            for (i in barIcons.indices) {
                barIcons[i].tint = barGoldMuted
                barLabels[i].setTextColor(labelGray)
            }
            if (::capsule.isInitialized) capsule.visibility = View.GONE
            Log.i("mushaf", "[mushaf] bar active cleared")
        } catch (t: Throwable) { }
    }

    /** ارتفاع الشاشة الحقيقي بالبكسل (مش ارتفاع الـwindow بعد خصم شريط التنقل). */
    /** أرقام الشاشة والـinsets الحقيقية — أساس أي إصلاح لفراغ أسفل الشاشة. */
    /** المقاس/التكوين اتغيّر (محاكي أو جهاز): نعيد حساب الشريط ونطبع الأرقام من تاني. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        try {
            if (::rootHost.isInitialized) {
                rootHost.post {
                    try { enforceBottomInset() } catch (t: Throwable) { }
                    try { updateBarBackdrop(lastBmp) } catch (t: Throwable) { }
                    dumpMetrics("config")
                }
            }
        } catch (t: Throwable) { }
    }

    private fun dumpMetrics(tag: String) {
        try {
            val sb = StringBuilder()
            sb.append("dm=").append(resources.displayMetrics.widthPixels).append("x")
                .append(resources.displayMetrics.heightPixels)
                .append(" density=").append(resources.displayMetrics.density)
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val wm = getSystemService(android.view.WindowManager::class.java)
                val cur = wm.currentWindowMetrics
                val max = wm.maximumWindowMetrics
                sb.append(" cur=").append(cur.bounds.toShortString())
                sb.append(" max=").append(max.bounds.toShortString())
                val wi = cur.windowInsets
                sb.append(" sysBars=").append(wi.getInsets(android.view.WindowInsets.Type.systemBars()))
                sb.append(" nav=").append(wi.getInsets(android.view.WindowInsets.Type.navigationBars()))
                sb.append(" cut=").append(wi.getInsets(android.view.WindowInsets.Type.displayCutout()))
                sb.append(" status=").append(wi.getInsets(android.view.WindowInsets.Type.statusBars()))
            }
            sb.append(" rootHost=")
            try { sb.append(rootHost.height) } catch (t: Throwable) { sb.append("?") }
            sb.append(" root=")
            try { sb.append(root.height) } catch (t: Throwable) { sb.append("?") }
            sb.append(" bar=")
            try {
                val loc = IntArray(2); bottomBar.getLocationOnScreen(loc)
                sb.append(loc[1]).append("+").append(bottomBar.height)
            } catch (t: Throwable) { sb.append("?") }
            sb.append(" decorFits=")
            try { sb.append(if (android.os.Build.VERSION.SDK_INT >= 30) window.decorView.fitsSystemWindows else false) } catch (t: Throwable) { }
            Log.i("mushaf", "[mushaf] metrics " + tag + " " + sb)
        } catch (t: Throwable) { }
    }

    private fun realScreenHeight(): Int {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val wm = getSystemService(android.view.WindowManager::class.java)
                wm.maximumWindowMetrics.bounds.height()
            } else {
                val dm = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.getRealMetrics(dm)
                dm.heightPixels
            }
        } catch (t: Throwable) {
            resources.displayMetrics.heightPixels
        }
    }

    /** لون أي سطر بكسل تحت الشريط = لون الشريط نفسه، ولون الثيم لما الشريط يختفي. */
    private fun syncBarFill() {
        try {
            val on = ::bottomBar.isInitialized && bottomBar.visibility == View.VISIBLE
            val tk = Palette.tokens(this)
            rootHost.setBackgroundColor(if (on) tk.barBg else tk.bg1)
        } catch (t: Throwable) { }
    }

    /** بيدهن لون الورق على كل طبقة تحت الصفحة + شريط الحالة. */
    private fun applyPaper(pc: Int, p: Int) {
        try { root.setBackgroundColor(pc) } catch (t: Throwable) { }
        try { pageArea.setBackgroundColor(pc) } catch (t: Throwable) { }
        try { window.decorView.setBackgroundColor(pc) } catch (t: Throwable) { }
        try { window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(pc)) } catch (t: Throwable) { }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                window.statusBarColor = pc
                val lightBar = (Color.red(pc) + Color.green(pc) + Color.blue(pc)) / 3 > 150
                window.insetsController?.setSystemBarsAppearance(
                    if (lightBar) android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
            }
        } catch (t: Throwable) { }
        Log.i("mushaf", "[mushaf] letterbox paper page=" + p + " rgb=" + Color.red(pc) +
            "," + Color.green(pc) + "," + Color.blue(pc))
    }

    private fun show(p: Int) {
        // خلفية شاشة الغلاف/الضهر = لون حافة اللوحة، عشان مفيش شرايط سودة حواليها
        try {
            // ثابت واضح، مقيس من أصل الصفحات: صفحات المصحف 255,255,255 والغلاف/الإهداء 250,250,225
            val pc = if (p == 0 || p == PageStore.PAGE_COUNT + 1) Color.rgb(250, 250, 225)
            else Color.rgb(255, 255, 255)
            pageView.paper = pc
            applyPaper(pc, p)
            // إعادة دهان متأخرة: لو أي طبقة تانية دهنت فوقها بعد أول ليّاوت
            root.postDelayed({ try { applyPaper(pc, p) } catch (t: Throwable) { } }, 250)
            root.postDelayed({ try { applyPaper(pc, p) } catch (t: Throwable) { } }, 900)
        } catch (t: Throwable) { }
        if (p != hlPage) { clearSearchHighlight(); clearBarActive() }
        page = p.coerceIn(0, PageStore.PAGE_COUNT + 1)
        bookmarks.saveLastPage(page)
        markWird()
        refreshWirdBar()
        val (jz, hz) = juzHizb(page)
        juzTab.text = "جزء " + ar(jz) + "   حزب " + ar(hz)
        juzTab.contentDescription = juzTab.text + " — اضغط لفتح فهرس الأجزاء"
        updateMarks()
        // مفيش انتظار على الـmain thread: نعرض حالة، وبعدين نحط الصورة
        showStatus(when (page) {
            0 -> "بيتم تحميل الغلاف…"
            PageStore.PAGE_COUNT + 1 -> "بيتم تحميل صفحة الإهداء…"
            else -> "بيتم تحميل صفحة " + ar(page) + "…"
        })
        val asked = page
        Log.i("mushaf", "[mushaf] show page=$asked")
        // لو الشريط السفلي مخفي ومفيش شاشة مفتوحة فوقه، نرجّعه مع الصفحة الجديدة
        try {
            if (::bottomBar.isInitialized && smartOverlay == null && panelView == null &&
                sheetView == null && bottomBar.visibility != View.VISIBLE) {
                bottomBar.animate().cancel()
                bottomBar.alpha = 1f
                bottomBar.visibility = View.VISIBLE
                Log.i("mushaf", "[mushaf] bar restored after show page=" + page)
            }
        } catch (t: Throwable) { }
        store.load(asked) { bmp, err ->
            if (asked != page) return@load          // المستخدم قلب الصفحة قبل ما توصل
            if (bmp != null) {
                hideStatus()
                pageView.setPage(bmp)
                try {
                    val pc = if (asked == 0 || asked == PageStore.PAGE_COUNT + 1)
                        Color.rgb(250, 250, 225) else Color.rgb(255, 255, 255)
                    pageView.paper = pc
                    applyPaper(pc, asked)
                } catch (t: Throwable) { }
                pageDrawnPage = asked
                pageDrawnAt = android.os.SystemClock.uptimeMillis()
                Log.i("mushaf", "[mushaf] page-ready page=" + asked + " t=" + pageDrawnAt)
                applyHighlightNow(asked)
                if (hifzRangeSurah > 0 && asked == hifzRangePage) applyHifzMarks()
                lastBmp = bmp
                // الزجاج بيرسم من صورة الصفحة: لو اللوحة اتفتحت قبل ما الصورة توصل، نعيد رسمها
                try { panelView?.invalidate() } catch (t: Throwable) { }
                // تحضير البلور على ثريد تاني عشان أول فتح للوحة ما يدفعش التكلفة
                Thread { try { softPage() } catch (t: Throwable) { } }.start()
                updateBarBackdrop(bmp)
                prefetch()
            } else {
                showStatus("مش قادر أعرض صفحة $asked\n$err\nاضغط على الصفحة للمحاولة تاني")
                pageView.setPage(null)
                statusView.setOnClickListener { show(asked) }
            }
        }
    }

    /** ضغطة على وسط الصفحة: تخفي/تظهر الشريط السفلي. */
    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        bottomBar.animate().cancel()
        if (chromeVisible) {
            bottomBar.visibility = View.VISIBLE
            bottomBar.alpha = 0f
            bottomBar.animate().alpha(1f).setDuration(140).start()
        } else {
            bottomBar.animate().alpha(0f).setDuration(140).withEndAction {
                if (!chromeVisible) bottomBar.visibility = View.GONE
            }.start()
        }
    }

    private fun toggleBookmark() {
        val added = bookmarks.toggle(page)
        updateMarks()
        showConfirm(if (added) "اتحفظت صفحة " + ar(page) else "اتشالت صفحة " + ar(page))
    }

    /** تأكيد صغير تحت الشاشة بيختفي لوحده بعد ثواني. */
    private fun showConfirm(msg: String) {
        if (!::rootHost.isInitialized) return
        val tv = TextView(this).apply {
            text = msg
            setTextColor(paper)
            textSize = 14f
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.argb(0xE8, 0x14, 0x28, 0x31))
                setStroke(dp(1), Color.argb(0x99, 0xC8, 0xB4, 0x78))
            }
            alpha = 0f
        }
        rootHost.addView(tv, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(84)
        })
        tv.animate().alpha(1f).setDuration(150).withEndAction {
            tv.animate().alpha(0f).setStartDelay(1700).setDuration(450).withEndAction {
                rootHost.removeView(tv)
            }.start()
        }.start()
    }

    /** تحضير الصفحتين اللي جنب الحالية قبل ما يحتاجهم التقليب. */
    private fun prefetch() {
        val p = page
        // الاتجاه اللي بيتقلب أكتر (الصفحة اللي جاية) بيتحمّل الأول، وبعده اللي فات
        if (p < PageStore.PAGE_COUNT + 1) store.load(p + 1) { b, _ -> if (page == p) pageView.setNext(b) } else pageView.setNext(null)
        if (p > 0) store.load(p - 1) { b, _ -> if (page == p) pageView.setPrev(b) } else pageView.setPrev(null)
    }

    /**
     * التقليب: الصفحة بتتحرك مع الإصبع في الاتجاهين، والصفحة اللي جنبها بتدخل من الناحية التانية،
     * ولما تسيب بيكمّل لآخره أو يرجع مكانه حسب المسافة والسرعة.
     */
    /** هل النقطة جوّه تاب الجزء/الحزب أو ٨dp حواليه؟ (إحداثيات PageView) */
    private fun inJuzRing(x: Float, y: Float): Boolean {
        if (!::juzTab.isInitialized || juzTab.visibility != View.VISIBLE) return false
        val pad = dp(8)
        return x >= juzTab.left - pad && x <= juzTab.right + pad &&
            y >= juzTab.top - pad && y <= juzTab.bottom + pad
    }

    // ======================= تقليب بالـcurl (harism/android-pagecurl, Apache 2.0) =======================
    private var hlOverlay: HlOverlay? = null
    // ---- التحفيظ: اختيار المدى بالضغط على الصفحة ----
    private var hifzPickMode = false
    private var hifzPickPage = -1
    private var hifzPickStart = 0
    private var hifzRangeSurah = 0
    private var hifzRangeFrom = 0
    private var hifzRangeTo = 0
    /** مدى الصفحة كله: (سورة، من، إلى) لكل مقطع على الصفحة — صفحة فيها ٣ سور ليها ٣ مقاطع. */
    private var hifzSegs: MutableList<IntArray> = ArrayList()
    private var hifzRangePage = -1
    private var hifzCovered = true
    private var hifzCurAyah = 0
    private var hifzSheetView: View? = null
    private var hifzBar: LinearLayout? = null
    private var hifzBarText: TextView? = null
    private var hifzBarToggle: TextView? = null
    private var hifzBarNext: TextView? = null
    private var curlView: fi.harism.curl.CurlView? = null
    private var curlFwd = true
    private var curlActive = false
    private var curlTargetPage = 0

    private fun ensureCurl(): fi.harism.curl.CurlView? {
        curlView?.let { return it }
        return try {
            val cv = fi.harism.curl.CurlView(this)
            cv.setViewMode(fi.harism.curl.CurlView.SHOW_ONE_PAGE)
            cv.setAllowLastPageCurl(false)
            cv.setBackgroundColor(0xFF000000.toInt())
            cv.visibility = View.GONE
            cv.setPageProvider(object : fi.harism.curl.CurlView.PageProvider {
                override fun getPageCount(): Int = 2
                override fun updatePage(page: fi.harism.curl.CurlPage, width: Int, height: Int, index: Int) {
                    val bmp = if (index == 0) pageView.currentBitmap() else pageView.neighborBitmap(curlFwd)
                    page.reset()
                    if (bmp == null) return
                    val scaled = Bitmap.createScaledBitmap(bmp, width, height, true)
                    page.setTexture(scaled, fi.harism.curl.CurlPage.SIDE_FRONT)
                    page.setTexture(scaled, fi.harism.curl.CurlPage.SIDE_BACK)
                }
            })
            pageArea.addView(cv, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            Log.i("mushaf", "[mushaf] curl ready")
            curlView = cv
            cv
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] curl init failed", t)
            null
        }
    }

    private fun startCurl(forward: Boolean, downY: Float) {
        val cv = ensureCurl() ?: return
        val target = if (forward) page + 1 else page - 1
        if (target < 0 || target > PageStore.PAGE_COUNT + 1) return
        curlFwd = forward
        curlTargetPage = target
        cv.setCurrentIndex(0)
        cv.visibility = View.VISIBLE
        curlActive = true
        // عربي: الورقة بتترفع من الحرف الشمال وتتقفل ناحية اليمين،
        // فالصفحة الجاية (forward) بتبدأ من الشمال (x=2) مش من اليمين.
        val sx = if (forward) 2f else pageView.width - 2f
        val t = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, sx, downY, 0)
        cv.onTouchEvent(down)
        down.recycle()
        Log.i("mushaf", "[mushaf] curl start fwd=" + forward + " from=" + page + " to=" + target)
    }

    private fun finishCurl(upX: Float, downX: Float) {
        val cv = curlView ?: return
        val moved = Math.abs(upX - downX)
        val pass = moved > pageView.width * 0.25f
        val t = android.os.SystemClock.uptimeMillis()
        // بنمرّر UP للـCurlView نفسه عشان يكمّل السناب بدل ما نقفل الشاشة فجأة
        try {
            val up = MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, upX, pageView.height / 2f, 0)
            cv.onTouchEvent(up)
            up.recycle()
        } catch (e: Throwable) { Log.w("mushaf", "[mushaf] curl up failed", e) }
        Log.i("mushaf", "[mushaf] curl finish moved=" + moved.toInt() + " pass=" + pass +
            " idx=" + cv.getCurrentIndex())
        rootHost.postDelayed({
            try {
                cv.visibility = View.GONE
                curlActive = false
                val idx = cv.getCurrentIndex()
                val went = idx >= 1
                Log.i("mushaf", "[mushaf] curl snap idx=" + idx + " went=" + went + " pass=" + pass)
                if (pass || went) {
                    val tp = curlTargetPage
                    if (tp in 0..PageStore.PAGE_COUNT + 1) {
                        // الصفحة الجديدة تتحمّل والـcurl لسه ظاهر، وبعدها نخفيه —
                        // عشان مايبانش وميض الصفحة القديمة
                        show(tp)
                        rootHost.postDelayed({
                            try { cv.visibility = View.GONE } catch (e: Throwable) { }
                        }, 260L)
                        curlActive = false
                        return@postDelayed
                    }
                }
                cv.visibility = View.GONE
                curlActive = false
            } catch (e: Throwable) { Log.w("mushaf", "[mushaf] curl settle failed", e) }
        }, 420L)
    }

    private fun gestures(): View.OnTouchListener {
        val sd = android.view.ScaleGestureDetector(this,
            object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                    // التكبير بالإصبعين بس لو المستخدم اختاره من الإعدادات
                    if (zoomMode() != 0) return false
                    pageView.zoomBy(d.scaleFactor, d.focusX, d.focusY)
                    return true
                }
            })
        return View.OnTouchListener { v, e ->
            // وضع اختيار مدى التحفيظ: الدوسة بتحط علامة على آية، مش بتقلّب
            if (hifzPickMode) {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        if (Math.abs(e.x - downX) > dp(8) || Math.abs(e.y - downY) > dp(8)) moved = true
                    }
                    MotionEvent.ACTION_UP -> { if (!moved) hifzTap(e.x, e.y) }
                }
                return@OnTouchListener true
            }
            sd.onTouchEvent(e)
            if (e.pointerCount > 1) {
                moved = true
                cancelTurn()
                return@OnTouchListener true
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                    pageView.grabY = e.y          // أي ركن بيرتفع: تحت ولا فوق
                    moved = false; downTime = e.eventTime
                    pageView.cancelTurnAnim()
                    turnAnim = null
                    prefetch()      // الصفحتين اللي جنبه جاهزين في الذاكرة قبل أي تقليب
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain().apply { addMovement(e) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(e)
                    if (pageView.zoom > pageView.minZoom + 0.01f) {
                        pageView.pan(e.x - lastX, e.y - lastY)
                        lastX = e.x; lastY = e.y
                        moved = true
                    } else {
                        val dx = e.x - downX
                        val dy = e.y - downY
                        val d = if (pageView.vertical) dy else dx
                        if (!moved && Math.abs(d) > dp(8)) {
                            moved = true
                            Log.i("mushaf", "[mushaf] turn gesture start d=" + d +
                                " vertical=" + pageView.vertical)
                        }
                        // تقليب curl حقيقي: الصفحة بتتني مع الصباع (RTL: السحب لليمين = الجاية)
                        if (moved) {
                            if (!profOn) profStart()
                            // الـGL curl بيشتغل بس لما الاختيار «كتاب 3D» — كان بيشتغل على أي سحب
                            if (!curlActive && !pageView.vertical && pageView.zoom <= 1.01f &&
                                (turnStyle() == 3 || turnStyle() == 4)) {
                                startCurl(d > 0, downY)
                            }
                            if (curlActive) curlView?.onTouchEvent(e) else {
                                // الصفحة اللي جاية لسه بتتفك؟ بنقاوم السحب بدل ما نكشف فراغ
                                val ready = if (d > 0) pageView.hasNext() else pageView.hasPrev()
                                pageView.setTurn(if (ready) d else d * 0.18f)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    Log.i("mushaf", "[mushaf] turn gesture dx=" + (e.x - downX) +
                        " dy=" + (e.y - downY) + " moved=" + moved +
                        " vertical=" + pageView.vertical + " zoom=" + pageView.zoom +
                        " style=" + turnStyle())
                    if (curlActive) {
                        finishCurl(e.x, downX)
                        return@OnTouchListener true
                    }
                    if (!moved && inJuzRing(e.x, e.y)) {
                        Log.i("mushaf", "[mushaf] juz ring tap page=" + page + " -> index")
                        indexScreen(0, pagesTab = !tasmi3Visible())
                        return@OnTouchListener true
                    }
                    velocity?.addMovement(e)
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    val vy = velocity?.yVelocity ?: 0f
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (pageView.zoom > pageView.minZoom + 0.01f) {
                        // في وضع التكبير: التحريك بس، مفيش تقليب
                    } else if (moved) {
                        // عتبة ٢٢٪ من العرض أو سرعة عالية: يكمّل، وإلا يرجع مكانه
                        if (pageView.vertical) finishTurn(dy, vy) else finishTurn(dx, vx)
                    } else if (!moved) {
                        val held = e.eventTime - downTime
                        when {
                            // الغلاف: أي ضغطة تدخل المصحف من صفحة ١
                            page == 0 -> show(1)
                            // الضهر: أي ضغطة ترجّع لآخر صفحة في المصحف
                            page == PageStore.PAGE_COUNT + 1 -> show(PageStore.PAGE_COUNT)
                            e.y > v.height - dp(90) -> goToPageDialog()
                            held > 450L -> toggleBookmark()
                            // «ضغطتين على الشاشة»: الضغطة الواحدة بتزوّم/بترجّع
                            zoomMode() == 1 -> {
                                if (pageView.zoom > pageView.minZoom + 0.01f) {
                                    pageView.zoomBy(0.01f, v.width / 2f, v.height / 2f)
                                } else {
                                    pageView.zoomBy(2.5f, e.x, e.y)
                                }
                                Log.i("mushaf", "[mushaf] zoom tap zoom=" + pageView.zoom)
                            }
                            else -> { }
                        }
                    }
                    v.performClick(); true
                }
                MotionEvent.ACTION_CANCEL -> { cancelTurn(); true }
                else -> false
            }
        }
    }

    // ---- قياس إطارات التقليب: سطر واحد في اللوج لكل تقليبة (frames / jank / maxMs) ----
    private var profOn = false
    private var profFrames = 0
    private var profJank = 0
    private var profMaxMs = 0.0
    private var profLast = 0L
    private fun profTickRun() {
        if (!profOn) return
        val now = System.nanoTime()
        if (profLast != 0L) {
            val ms = (now - profLast) / 1_000_000.0
            profFrames++
            if (ms > 16.7) profJank++
            if (ms > profMaxMs) profMaxMs = ms
        }
        profLast = now
        android.view.Choreographer.getInstance().postFrameCallback { profTickRun() }
    }

    private fun profStart() {
        if (profOn) return
        profOn = true; profFrames = 0; profJank = 0; profMaxMs = 0.0; profLast = 0L
        android.view.Choreographer.getInstance().postFrameCallback { profTickRun() }
    }

    private fun profStop(tag: String) {
        if (!profOn) return
        profOn = false
        Log.i("mushaf", "[mushaf] turn-frames " + tag + " frames=" + profFrames +
            " jank=" + profJank + " maxMs=" +
            String.format(java.util.Locale.US, "%.1f", profMaxMs))
    }

    private fun cancelTurn() {
        profStop("cancel")
        turnAnim?.cancel(); turnAnim = null
        pageView.cancelTurnAnim()
        pageView.setTurn(0f)
    }

    private fun finishTurn(offset: Float, vx: Float) {
        val w = (if (pageView.vertical) pageView.height else pageView.width).toFloat()
        val forward = offset > 0f
        val commit = Math.abs(offset) > w * 0.22f || Math.abs(vx) > dp(700)
        val target = if (commit) (if (forward) -w else w) else 0f
        turnAnim?.cancel(); turnAnim = null
        // «بدون حركة»: الصفحة تتقلب على طول من غير أنيميشن
        if (!turnStyleAnim()) {
            pageView.setTurn(0f)
            if (commit) commitPage(forward)
            profStop(if (commit) "commit-noanim" else "back-noanim")
            return
        }
        // ١٨٠ مللي بأقصى سرعة في الأول وبطء في الآخر (Decelerate) — على إطارات الشاشة
        val ms = if (pageView.fadeMode) TURN_MS_FADE else TURN_MS_SLIDE
        pageView.animateTurnTo(target, if (commit) ms else (ms * 7 / 10)) {
            if (commit) commitPage(forward) else pageView.setTurn(0f)
            profStop(if (commit) "commit" else "back")
        }
    }

    // شكل الحركة: تلاشي + إزاحة (٣٠٠ مللي) أو انزلاق كامل (٣٤٠ مللي). التغيير من هنا بس.
    private val TURN_MS_FADE = 200L
    private val TURN_MS_SLIDE = 220L

    /** وضع التقليب: 0 يمين/شمال، 1 فوق/تحت. */
    // تقليب واحد طبيعي أفقي بس — مفيش أوضاع محفوظة بتأثر عليه
    private fun turnVertical(): Boolean = false

    /** شكل التقليب: 0 = تقليب ركن بالـCanvas (peel) — الافتراضي دلوقتي. */
    private fun turnStyle(): Int = 0

    /** فيه حركة؟ «بدون حركة» (1) بس اللي بيقفل الأنيميشن. */
    private fun turnStyleAnim(): Boolean = turnStyle() != 1

    /** وضع التكبير: 0 بإصبعين، 1 بضغطتين على الشاشة. */
    private fun zoomMode(): Int =
        getSharedPreferences("mushaf_zoom", MODE_PRIVATE).getInt("mode", 0)

    private fun applyTurnPrefs() {
        pageView.vertical = turnVertical()
        pageView.showNeighbor = turnStyle() != 2
        // «انزلاق» (٢) = انزلاق كامل، «عادي» (٠) = تلاشي + إزاحة
        pageView.fadeMode = false          // انزلاق كامل: الصفحتين بيتشدوا مع بعض
        pageView.peelMode = false          // مفيش 3D ولا طيّة (طلب إسلام الأخير)
        // «كتاب 3D» بس (٣). الخفيف بالـCanvas اتشال لأن شكله مش طيّة ورق.
        // ٤ مقبول كمان لو حد حفظه من نسخة تجريبية.
        pageView.curlMode = false
        Log.i("mushaf", "[mushaf] turn prefs vertical=" + pageView.vertical +
            " anim=" + turnStyleAnim() + " style=" + turnStyle() +
            " curl2d=" + pageView.curlMode)
    }

    /** تثبيت الصفحة الجديدة بعد ما التقليب يخلص (من غير أي قفزة أو إعادة تحميل). */
    private fun commitPage(forward: Boolean) {
        val target = if (forward) page + 1 else page - 1
        if (target < 0 || target > PageStore.PAGE_COUNT + 1) { pageView.setTurn(0f); return }
        if (!pageView.commitTurn(forward)) { show(target); return }
        haptic(pageView)
        page = target
        clearSearchHighlight()
        clearBarActive()
        Log.i("mushaf", "[mushaf] turn done page=" + page + " vertical=" + pageView.vertical)
        bookmarks.saveLastPage(page)
        markWird()
        val (jz, hz) = juzHizb(page)
        juzTab.text = "جزء " + ar(jz) + "   حزب " + ar(hz)
        juzTab.contentDescription = juzTab.text + " — اضغط لفتح فهرس الأجزاء"
        updateMarks()
        val b = pageView.current()
        lastBmp = b
        if (b != null) updateBarBackdrop(b)
        prefetch()
    }

    // ======================= الفهرس / آية / التفسير / الإعراب =======================

    /** عدد صفحات الجزء اللي الصفحة دي فيه، من جدول الأجزاء الحقيقي. */
    private fun juzPageCount(p: Int): Int {
        var i = 0
        for (k in JUZ_PAGES.indices) if (p >= JUZ_PAGES[k]) i = k
        val start = JUZ_PAGES[i]
        val end = if (i + 1 < JUZ_PAGES.size) JUZ_PAGES[i + 1] - 1 else PageStore.PAGE_COUNT
        return (end - start + 1).coerceAtLeast(1)
    }

    /** عدد صفحات كل جزء — عشان «حزب» و«جزء» يتحسبوا صح. */
    private fun pagesPerJuz(): IntArray {
        val out = IntArray(JUZ_PAGES.size)
        for (i in JUZ_PAGES.indices) {
            val start = JUZ_PAGES[i]
            val end = if (i + 1 < JUZ_PAGES.size) JUZ_PAGES[i + 1] - 1 else PageStore.PAGE_COUNT
            out[i] = (end - start + 1).coerceAtLeast(1)
        }
        return out
    }

    /** تحديث خط تقدم الورد في الشريط (بدون أي أرقام أو عناصر زيادة). */
    private fun refreshWirdBar() {
        try {
            val line = wirdLine ?: return
            val barW = bottomBar.width
            if (barW <= 0) { line.postDelayed({ refreshWirdBar() }, 120); return }
            if (!wird.enabled()) { line.visibility = View.GONE; wirdLabel?.visibility = View.GONE; return }
            line.visibility = View.VISIBLE; wirdLabel?.visibility = View.VISIBLE
            val target = wird.pagesTarget(juzPageCount(page), pagesPerJuz()).coerceAtLeast(1)
            val done = wird.doneToday().coerceIn(0, target)
            val pct = done.toFloat() / target
            val lp = line.layoutParams as FrameLayout.LayoutParams
            lp.width = (barW * pct).toInt().coerceAtLeast(if (done > 0) dp(2) else 0)
            line.layoutParams = lp
            line.setBackgroundColor(if (done >= target) Color.rgb(0xB0, 0x8A, 0x2E)
                else Color.rgb(0xC8, 0xB4, 0x78))
            Log.i("mushaf", "[mushaf] wird bar done=" + done + " target=" + target +
                " pct=" + pct + " w=" + lp.width + "/" + barW)
        } catch (t: Throwable) { }
    }

    private fun markWird() {
        if (!::wird.isInitialized) return
        if (!wird.enabled()) { refreshWirdBar(); return }
        val target = wird.pagesTarget(juzPageCount(page), pagesPerJuz())
        wird.markRead(page, wird.startPage, target)
    }

    // ======================= الورد اليومي =======================

    private fun wirdDialog() {
        val kinds = arrayOf("صفحة", "حزب", "جزء")
        val daysNames = arrayOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val spKind = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, kinds)
            setSelection(wird.kind)
        }
        val etAmount = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(wird.amount.toString())
            hint = "الكمية في اليوم"
        }
        val etStart = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(wird.startPage.toString())
            hint = "ابدأ من صفحة"
        }
        box.addView(TextView(this).apply { text = "الكمية"; setTextColor(Color.DKGRAY) })
        box.addView(spKind)
        box.addView(etAmount)
        box.addView(TextView(this).apply { text = "البداية"; setTextColor(Color.DKGRAY) })
        box.addView(etStart)
        box.addView(TextView(this).apply { text = "الأيام"; setTextColor(Color.DKGRAY) })
        val checks = ArrayList<CheckBox>()
        for (i in 0 until 7) {
            val cb = CheckBox(this).apply {
                text = daysNames[i]
                isChecked = (wird.daysMask and (1 shl i)) != 0
            }
            checks.add(cb)
            box.addView(cb)
        }
        box.addView(TextView(this).apply {
            text = "اتقرأ النهارده: " + ar(wird.doneToday())
            setTextColor(Color.DKGRAY)
        })
        AlertDialog.Builder(this).setTitle("الورد اليومي").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("حفظ") { _, _ ->
                wird.kind = spKind.selectedItemPosition
                wird.amount = etAmount.text.toString().toIntOrNull()?.coerceIn(1, 100) ?: 1
                wird.startPage = etStart.text.toString().toIntOrNull()?.coerceIn(1, PageStore.PAGE_COUNT) ?: 1
                var mask = 0
                for (i in 0 until 7) if (checks[i].isChecked) mask = mask or (1 shl i)
                wird.daysMask = if (mask == 0) 0x7F else mask
                toast("اتحفظ الورد")
            }
            .setNeutralButton("ابدأ ورد اليوم") { _, _ -> show(wird.startPage) }
            .setNegativeButton("✕ إلغاء", null).show().also { d -> styleDialog(d) }
    }

    // ======================= التحفيظ =======================

    /** يقرا نطاق التحفيظ المحفوظ (surah/from/to) من mushaf_hifz — نفس مفاتيح شاشة التحفيظ. */
    private fun reloadHifzRange() {
        try {
            hifzSurah = hifzPrefs.getInt("surah", 1).coerceIn(1, 114)
            val ayatMax = data.surahList().firstOrNull { it.n == hifzSurah }?.ayat ?: 7
            hifzFrom = hifzPrefs.getInt("from", 1).coerceIn(1, ayatMax)
            hifzTo = hifzPrefs.getInt("to", ayatMax).coerceIn(hifzFrom, ayatMax)
            Log.i("mushaf", "[mushaf] teacher prefs loaded surah=" + hifzSurah +
                " from=" + hifzFrom + " to=" + hifzTo + " source=mushaf_hifz")
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] teacher prefs load failed", t)
        }
    }

    /** يدخل وضع اختيار المدى: يفتح صفحة بداية المحفوظ ويستقبل دوسة على أول آية وآخر آية. */
    private fun enterHifzPick() {
        try { closePanel() } catch (t: Throwable) { }
        try {
            val hs = hifzSheetView
            hifzSheetView = null
            if (hs != null && hs.parent === rootHost) rootHost.removeView(hs)
        } catch (t: Throwable) { }
        hifzPickMode = true
        hifzPickStart = 0
        hifzRangeSurah = 0
        hifzRangeFrom = 0
        hifzRangeTo = 0
        hifzRangePage = -1
        // نفتح على الصفحة اللي المستخدم واقف عليها، مش صفحة المدى المحفوظ
        val p = if (page in 2..PageStore.PAGE_COUNT && data.segsOf(page).isNotEmpty()) page
                else (data.pageOfAyah(hifzSurah, hifzFrom) ?: page)
        hifzPickPage = p
        Log.i("mushaf", "[mushaf] hifz pick start page=" + p + " surah=" + hifzSurah +
            " from=" + (if (p == page) "current" else "saved"))
        show(p)
        hifzBarText?.text = "دوس على أول آية في المدى"
        hifzBarToggle?.visibility = View.GONE
        hifzBar?.visibility = View.VISIBLE
        pageView.setHifzMarks(null, null, null)
    }

    private fun exitHifzMode() {
        hifzPickMode = false
        hifzPickStart = 0
        hifzBar?.visibility = View.GONE
        pageView.setHifzMarks(null, null, null)
        Log.i("mushaf", "[mushaf] hifz mode off")
    }

    /** كل آيات المدى بالترتيب: (سورة، آية) — عبر كل مقاطع الصفحة. */
    private fun hifzPairs(): ArrayList<IntArray> {
        val segs = if (hifzSegs.isNotEmpty()) hifzSegs
            else arrayListOf(intArrayOf(hifzRangeSurah,
                Math.min(hifzRangeFrom, hifzRangeTo), Math.max(hifzRangeFrom, hifzRangeTo)))
        val out = ArrayList<IntArray>()
        for (sg in segs) if (sg[0] > 0) for (a in sg[1]..sg[2]) out.add(intArrayOf(sg[0], a))
        return out
    }

    /** نص المدى: كل مداخل الصفحة، مثال «غافر ٨١–٨٥ + فصلت ١–٥». */
    private fun hifzRangeLabel(): String {
        val pg = if (hifzRangePage > 0) hifzRangePage else page
        val fromPage = try { data.segsOf(pg) } catch (t: Throwable) { emptyList() }
        val segs: List<IntArray> = if (fromPage.isNotEmpty())
            fromPage.map { intArrayOf(it.surah, it.from, it.to) }
            else if (hifzSegs.isNotEmpty()) hifzSegs
            else arrayListOf(intArrayOf(hifzRangeSurah,
                Math.min(hifzRangeFrom, hifzRangeTo), Math.max(hifzRangeFrom, hifzRangeTo)))
        val sb = StringBuilder()
        var i = 0
        for (sg in segs) {
            if (sg[0] <= 0) continue
            if (i > 0) sb.append("  +  ")
            i++
            val nm = try { data.surahName(sg[0]) } catch (t: Throwable) { "" }
            sb.append(nm).append(" ").append(ar(sg[1]))
            if (sg[2] != sg[1]) sb.append("–").append(ar(sg[2]))
        }
        return sb.toString()
    }

    /**
     * مدى الصفحة للتحفيظ: مفاتيح ayah_boxes_by_page: أي آية ليها مستطيل على الصفحة دي
     * ayah_boxes_by_page (زي ٤:٨٤ اللي بادئتها في آخر ص٧٥) — عشان آخر سطر يتغطى.
     */
    private fun pageRangeSegs(p: Int): ArrayList<IntArray> {
        val out = ArrayList<IntArray>()
        // المدى من ayah_boxes_by_page نفسه: أي آية ليها مستطيل على الصفحة p تبقى جوه مداها
        try {
            val n = AyahBoxes.pageRects(p)?.size ?: 0
            val keys = ArrayList<Int>()
            for (i in 0 until n) {
                val k = AyahBoxes.pageKeyAt(p, i)
                if (k > 0 && !keys.contains(k)) keys.add(k)
            }
            keys.sort()
            var i = 0
            while (i < keys.size) {
                val su = keys[i] / 1000
                var a1 = keys[i] % 1000
                var a2 = a1
                var j = i + 1
                while (j < keys.size && keys[j] / 1000 == su && keys[j] % 1000 == a2 + 1) {
                    a2 = keys[j] % 1000
                    j++
                }
                out.add(intArrayOf(su, a1, a2))
                i = j
            }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] pageRangeSegs failed", t) }
        Log.i("mushaf", "[mushaf] hifz page=" + p + " segs=" + out.size +
            " pageRects=" + (AyahBoxes.pageRects(p)?.size ?: -1) + " " + hifzSegsText(out))
        return out
    }

    private fun hifzSegsText(segs: List<IntArray>): String {
        val sb = StringBuilder()
        for (sg in segs) sb.append("[").append(sg[0]).append(":").append(sg[1]).append("-")
            .append(sg[2]).append("]")
        return sb.toString()
    }

    /** يحرّك الأصفر للآية اللي بعدها جوه المدى — وبيعدّي بين السور على نفس الصفحة. */
    private fun hifzCurNext() {
        if (hifzRangeSurah <= 0) return
        val all = hifzPairs()
        var idx = -1
        for (i in all.indices) if (all[i][0] == hifzRangeSurah && all[i][1] == hifzCurAyah) { idx = i; break }
        if (idx < 0 || idx == all.size - 1) {
            toast("خلصت آيات المدى")
            Log.i("mushaf", "[mushaf] hifz cur end=" + hifzCurAyah + " total=" + all.size)
            return
        }
        val nx = all[idx + 1]
        hifzRangeSurah = nx[0]
        hifzCurAyah = nx[1]
        val sg = hifzSegs.firstOrNull { it[0] == nx[0] }
        if (sg != null) { hifzRangeFrom = sg[1]; hifzRangeTo = sg[2] }
        applyHifzMarks()
        Log.i("mushaf", "[mushaf] hifz cur next=" + hifzCurAyah + " surah=" + hifzRangeSurah +
            " i=" + (idx + 1) + "/" + all.size)
    }

    /** للفيريفاير: يختار المدى كله على الصفحة، يحرّك الأصفر step آية، ويصوّر. */
    private fun debugHifzStep(step: Int) {
        try { closePanel() } catch (t: Throwable) { }
        val want = intent?.getIntExtra("page", 0) ?: 0
        if (want in 2..PageStore.PAGE_COUNT) show(want)
        val p = page
        val segs = data.segsOf(p)
        if (segs.isEmpty()) {
            // الخريطة لسه بتتحمّل: نستنى ونعيد، مش نرجع فاضيين
            if (!AyahBoxes.byPageTried) {
                Log.i("mushaf", "[mushaf] debug hifz step waiting for by-page map page=" + p)
                AyahBoxes.onByPage = { runOnUiThread { debugHifzStep(step) } }
                return
            }
            Log.i("mushaf", "[mushaf] debug hifz step: no segs page=" + p); return
        }
        val first = segs.first()
        hifzPickMode = false
        // المدى = كل مداخل الصفحة، مش أول سورة بس (ص٥٢٢ فيها ٣ سور)
        hifzSegs = pageRangeSegs(p)
        hifzRangeSurah = first.surah
        hifzRangeFrom = first.from
        hifzRangeTo = first.to
        hifzRangePage = p
        hifzCovered = true
        hifzCurAyah = Math.min(hifzRangeFrom + step, hifzRangeTo)
        hifzBar?.visibility = View.VISIBLE
        hifzBarToggle?.visibility = View.VISIBLE
        applyHifzMarks()
        Log.i("mushaf", "[mushaf] debug hifz step page=" + p + " surah=" + hifzRangeSurah +
            " from=" + hifzRangeFrom + " to=" + hifzRangeTo + " cur=" + hifzCurAyah + " step=" + step)
        rootHost.postDelayed({ debugSaveShot("hifz") }, 900)
    }

    private fun toggleHifzCover() {
        if (hifzRangeSurah <= 0) return
        hifzCovered = !hifzCovered
        applyHifzMarks()
        Log.i("mushaf", "[mushaf] hifz cover=" + hifzCovered)
    }

    /** يرسم المدى المختار: إطار + تغطية لوضع السماع من الحفظ. */
    private fun applyHifzMarks() {
        if (hifzRangeSurah <= 0 || hifzRangeFrom <= 0) { pageView.setHifzMarks(null, null, null); return }
        // خريطة الصفحات لسه بتتحمّل: مانرسمش تغطية ناقصة — بنستنى onByPage يعيد النداء
        if (!AyahBoxes.byPageTried) {
            pageView.setHifzMarks(null, null, null, null)
            Log.i("mushaf", "[mushaf] hifz waiting for by-page map page=" + page)
            return
        }
        val rs = ArrayList<android.graphics.RectF>()
        // المدى بيتقصر على مقطع السورة على الصفحة دي — صفحة فيها سورتين مش مدى واحد
        val segHere = data.segsOf(page).firstOrNull { it.surah == hifzRangeSurah }
        val lo = Math.max(Math.min(hifzRangeFrom, hifzRangeTo), segHere?.from ?: 1)
        val hi = Math.min(Math.max(hifzRangeFrom, hifzRangeTo), segHere?.to ?: 9999)
        if (lo > hi) { pageView.setHifzMarks(null, null, null, null); return }
        // الآية الحالية: لو خرجت عن المدى نرجّعها لأوله
        if (hifzCurAyah < lo || hifzCurAyah > hi) hifzCurAyah = lo
        // آيات الصفحة الحالية بس: آية في صفحة تانية مستحيل تترسم على الصفحة دي
        // المدى = كل مداخل الخريطة للصفحة (صفحة فيها ٣ سور مش مدى واحد)
        val rangeSegs = if (hifzSegs.isNotEmpty()) hifzSegs
            else arrayListOf(intArrayOf(hifzRangeSurah, lo, hi))
        for (rg in rangeSegs) {
            val sRg = rg[0]
            for (a in rg[1]..rg[2]) {
                // الآية الحالية مش بتتغطى: بتفضل ظاهرة وعليها الأصفر
                if (sRg == hifzRangeSurah && a == hifzCurAyah) continue
                AyahBoxes.getOnPage(sRg, a, page)?.let { list ->
                    for (r in list) {
                        // نوسّع المستطيل رأسياً لارتفاع السطر الكامل عشان التغطية تبان كتلة
                        // واحدة ومفيش أجزاء حروف بتطل من بين السطور
                        // الطرف اللي على حد الصفحة بيتمدد لآخرها، عشان السطر اللي كله
                        // جوّه المدى ما يبانش فيه نص مقطوع من الجناب
                        val l = if (r.left <= 110f) 0f else Math.max(0f, r.left - 6f)
                        val rr = if (r.right >= 1500f) 1600f else Math.min(1600f, r.right + 6f)
                        val e = android.graphics.RectF(l, Math.max(0f, r.top - 16f),
                            rr, Math.min(2498f, r.bottom + 16f))
                        rs.add(e)
                    }
                }
            }
        }
        // لو مفيش آية برّه المدى على نفس السطر، نمدّ التغطية لعرض النص كله:
        // المستطيلات كانت بتقف عند حدود الآية وبتسيّب أطراف حروف ظاهرة
        try {
            val outside = ArrayList<android.graphics.RectF>()
            for (sg in data.segsOf(page)) {
                for (a in sg.from..sg.to) {
                    val inRange = rangeSegs.any { it[0] == sg.surah && a in it[1]..it[2] }
                    if (inRange) {
                        // الآية الحالية مش بتتغطى — فمستطيلاتها تعتبر "برّه" ومايتوسّعش عليها
                        if (sg.surah == hifzRangeSurah && a == hifzCurAyah) {
                            AyahBoxes.getOnPage(sg.surah, a, page)?.forEach { outside.add(android.graphics.RectF(it)) }
                        }
                        continue
                    }
                    AyahBoxes.getOnPage(sg.surah, a, page)?.forEach { outside.add(android.graphics.RectF(it)) }
                }
            }
            for (q in rs) {
                var clash = false
                for (o in outside) {
                    if (o.bottom > q.top && o.top < q.bottom) { clash = true; break }
                }
                if (!clash) { q.left = 95f; q.right = 1515f }
            }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] hifz widen failed", t) }
        // نلزّق المستطيلات المتتالية رأسياً: الفراغ بين السطور كان بيسيب شرايح حروف ظاهرة
        rs.sortBy { it.top }
        for (i in 0 until rs.size - 1) {
            val a = rs[i]
            val b2 = rs[i + 1]
            val gap = b2.top - a.bottom
            val overlapX = Math.min(a.right, b2.right) - Math.max(a.left, b2.left)
            if (gap in 1f..80f && overlapX > 0f) {
                val mid = (a.bottom + b2.top) / 2f
                a.bottom = mid
                b2.top = mid
            }
        }
        // مستطيل مالوش نص فعلي على الصفحة مايتعرضش خالص (كان بيطلع مربع فاضي)
        var dropped = 0
        val kept = ArrayList<android.graphics.RectF>()
        for (q in rs) {
            if (pageView.rectHasInk(q)) kept.add(q) else dropped++
        }
        Log.i("mushaf", "[mushaf] hifz dropped blank rects=" + dropped +
            " kept=" + kept.size + " total=" + rs.size)
        val arr = if (kept.isEmpty()) null else kept.toTypedArray()
        val startArr = AyahBoxes.getOnPage(hifzRangeSurah, lo, page)
        // الأصفر على الآية الحالية — نفس مستطيلات البحث بالظبط (من غير أي توسيع)
        val curRaw = AyahBoxes.getOnPage(hifzRangeSurah, hifzCurAyah, page)
        curRaw?.forEachIndexed { i, q ->
            Log.i("mushaf", "[mushaf] cur rect " + i + ": " + q.left.toInt() + "," +
                q.top.toInt() + "," + q.right.toInt() + "," + q.bottom.toInt())
        }
        // شرايح الدواير: أول مستطيل في الآية اللي بيبدأ من آخر حرف في الآية اللي قبلها
        // هو دايرة الآية السابقة مش نص — بيتشال من الضوء (التغطية بتغطيه عادي)
        val prevLast = if (hifzCurAyah > lo)
            AyahBoxes.getOnPage(hifzRangeSurah, hifzCurAyah - 1, page)?.lastOrNull() else null
        val curArr = curRaw
            ?.filterIndexed { i, q ->
                val rosette = i == 0 && q.width() < 60f && prevLast != null &&
                    Math.abs(prevLast.left - q.right) <= 8f &&
                    Math.abs(prevLast.top - q.top) <= 8f
                pageView.rectHasInk(q) && !rosette
            }
            ?.toTypedArray()
        var clash = 0
        if (curArr != null) {
            for (h in curArr) for (c in kept) {
                if (h.left < c.right && h.right > c.left && h.top < c.bottom && h.bottom > c.top) clash++
            }
        }
        Log.i("mushaf", "[mushaf] cover rects=" + kept.size + " highlight rects=" +
            (curArr?.size ?: -1) + " overlap=" + clash + " cur=" + hifzCurAyah)
        pageView.setHifzMarks(startArr, arr, if (hifzCovered) arr else null, curArr)
        hifzBarToggle?.visibility = View.VISIBLE
        hifzBarToggle?.text = if (hifzCovered) "إظهار" else "إخفاء"
        hifzBarText?.maxLines = 2
        hifzBarText?.text = hifzRangeLabel() + "  ·  الآية " + ar(hifzCurAyah)
        Log.i("mushaf", "[mushaf] hifz range " + hifzRangeSurah + ":" + lo + "-" + hi +
            " segs=" + rangeSegs.size + " pageRects=" + (AyahBoxes.pageRects(page)?.size ?: -1) +
            " cur=" + hifzCurAyah + " curRects=" + (curArr?.size ?: -1) +
            " rects=" + (arr?.size ?: -1) + " covered=" + hifzCovered)
    }

    /** دوسة على الصفحة في وضع التحفيظ: أول آية تبدأ المدى، والتانية تقفله. */
    private fun hifzTap(x: Float, y: Float) {
        val sp = pageView.viewToSrc(x, y) ?: return
        var hitS = 0
        var hitA = 0
        val p = page
        for (sg in data.segsOf(p)) {
            for (a in sg.from..sg.to) {
                val rs = AyahBoxes.getOnPage(sg.surah, a, p) ?: continue
                for (r in rs) {
                    if (sp.x >= r.left && sp.x <= r.right && sp.y >= r.top && sp.y <= r.bottom) {
                        hitS = sg.surah; hitA = a; break
                    }
                }
                if (hitA > 0) break
            }
            if (hitA > 0) break
        }
        if (hitA == 0) {
            // مفيش إصابة مباشرة: ناخد أقرب آية على الصفحة (لحد ٢٠٠ بكسل)
            var bestD = Float.MAX_VALUE
            for (sg in data.segsOf(p)) {
                for (a in sg.from..sg.to) {
                    val rs = AyahBoxes.getOnPage(sg.surah, a, p) ?: continue
                    for (r in rs) {
                        val dx = Math.max(0f, Math.max(r.left - sp.x, sp.x - r.right))
                        val dy = Math.max(0f, Math.max(r.top - sp.y, sp.y - r.bottom))
                        val dd = dx * dx + dy * dy
                        if (dd < bestD) { bestD = dd; hitS = sg.surah; hitA = a }
                    }
                }
            }
            if (bestD > 40000f) { hitS = 0; hitA = 0 }
            Log.i("mushaf", "[mushaf] hifz tap nearest d=" +
                Math.sqrt(bestD.toDouble()).toInt() + " ayah=" + hitA)
        }
        if (hitA == 0) {
            toast("دوس على آية")
            Log.i("mushaf", "[mushaf] hifz tap miss x=" + x.toInt() + " y=" + y.toInt() +
                " src=" + sp.x.toInt() + "," + sp.y.toInt())
            return
        }
        Log.i("mushaf", "[mushaf] hifz tap hit " + hitS + ":" + hitA + " pickStart=" + hifzPickStart)
        if (hifzPickStart == 0) {
            hifzPickStart = hitA
            hifzRangeSurah = hitS
            hifzRangeFrom = hitA
            hifzRangeTo = hitA
            hifzRangePage = p
            pageView.setHifzMarks(AyahBoxes.getOnPage(hitS, hitA, p), null, null)
            hifzBarText?.text = "دوس على آخر آية في المدى"
            hifzBarToggle?.visibility = View.GONE
        } else {
            if (hitS != hifzRangeSurah) {
                toast("المدى لازم يكون في نفس السورة")
                return
            }
            hifzRangeFrom = Math.min(hifzPickStart, hitA)
            hifzRangeTo = Math.max(hifzPickStart, hitA)
            hifzSegs = arrayListOf(intArrayOf(hifzRangeSurah, hifzRangeFrom, hifzRangeTo))
            hifzPickMode = false
            hifzCovered = true
            // نحفظ المدى في إعدادات التحفيظ عشان شاشة التحفيظ تبنيه
            try {
                hifzSurah = hifzRangeSurah
                hifzFrom = hifzRangeFrom
                hifzTo = hifzRangeTo
                hifzPrefs.edit().putInt("surah", hifzSurah).putInt("from", hifzFrom)
                    .putInt("to", hifzTo).putInt("hifzPage", hifzRangePage).apply()
            } catch (t: Throwable) { }
            applyHifzMarks()
        }
    }

    private fun openHifz() {
        closePanel()
        // التحفيظ مستقل: السورة والمدى من mushaf_hifz، والصفحة تتبعهم
        hifzSurah = hifzPrefs.getInt("surah", 1).coerceIn(1, 114)
        val ayatMax = data.surahList().firstOrNull { it.n == hifzSurah }?.ayat ?: 7
        hifzFrom = hifzPrefs.getInt("from", 1).coerceIn(1, ayatMax)
        hifzTo = hifzPrefs.getInt("to", ayatMax).coerceIn(hifzFrom, ayatMax)
        val p = data.pageOfAyah(hifzSurah, hifzFrom) ?: 1
        Log.i("mushaf", "[mushaf] hifz open page=" + p + " segs=" + data.segsOf(p).size)
        val segs = data.segsOf(p)
        if (segs.isEmpty()) {
            Log.i("mushaf", "[mushaf] hifz refused: no ayahs on page=" + p)
            AlertDialog.Builder(this)
                .setMessage("التحفيظ للمصحف بس — افتح صفحة من المصحف الأول")
                .setPositiveButton("تمام", null).show().also { d -> styleDialog(d) }
            return
        }
        val pageFirst = segs.firstOrNull()?.from ?: 1
        val pageLast = segs.lastOrNull()?.to ?: pageFirst
        val savedHifzPage = hifzPrefs.getInt("hifzPage", -1)
        var rangeFrom = if (savedHifzPage == p) hifzPrefs.getInt("ayahFrom", pageFirst) else pageFirst
        var rangeTo = if (savedHifzPage == p) hifzPrefs.getInt("ayahTo", pageLast) else pageLast
        rangeFrom = rangeFrom.coerceIn(pageFirst, pageLast)
        rangeTo = rangeTo.coerceIn(rangeFrom, pageLast)
        // علامات الوقف اللي بنفضّل نقسم عندها
        val waqfChars = "\u06D6\u06D7\u06D8\u06D9\u06DA\u06DB\u06DC\u06DE\u06E9"
        fun wordsOf(t: String): List<String> =
            t.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        fun rebuildQueue() {
            hifzQueue = ArrayList()
            var split = 0
            var skipped = 0
            for (a in hifzFrom..hifzTo) {
                val ws = wordsOf(data.ayahText(hifzSurah, a))
                if (hifzSplit == 1 && ws.size >= 8) {
                    // القسمة على موضع وقف حقيقي من الخريطة (waqf_positions.json): الأقرب لمنتصف الآية
                    var cut = -1
                    var bestD = Int.MAX_VALUE
                    val hang = setOf("من", "على", "إلى", "الى", "عن", "في", "ب", "ل", "ك", "ما", "أن", "ان", "إن")
                    fun bareWord(x: String): String {
                        val sb = StringBuilder()
                        for (ch in x) {
                            val o = ch.code
                            if (o in 0x064B..0x065F || o == 0x0670 || o in 0x06D6..0x06ED) continue
                            sb.append(ch)
                        }
                        return sb.toString()
                    }
                    for (w in data.waqfOf(hifzSurah, a)) {
                        if (w < 3 || w > ws.size - 3) continue
                        // حاجز أمان: ممنوع القطع قبل واو/فاء عطف، ولا بعد كلمة معلّقة
                        val nxt = bareWord(ws[w])
                        val prv = bareWord(ws[w - 1])
                        if (nxt.startsWith("و") || nxt.startsWith("ف")) continue
                        if (hang.contains(prv)) continue
                        val d = Math.abs(w - ws.size / 2)
                        if (d < bestD) { bestD = d; cut = w }
                    }
                    // لو الخريطة مش موجودة، نرجع لكشف علامات الوقف في النص نفسه
                    if (cut < 0) {
                        for (i in 3 until ws.size - 2) {
                            if (ws[i].any { c -> waqfChars.indexOf(c) >= 0 }) {
                                val d = Math.abs(i + 1 - ws.size / 2)
                                if (d < bestD) { bestD = d; cut = i + 1 }
                            }
                        }
                    }
                    val waqf = cut > 0
                    if (waqf) {
                        Log.i("mushaf", "[mushaf] hifz split at word=" + cut + " of " + ws.size +
                            " waqf=true dist=" + bestD +
                            " part1=\"" + ws.subList(0, cut).joinToString(" ") + "\"" +
                            " part2=\"" + ws.subList(cut, ws.size).joinToString(" ") + "\"")
                    } else {
                        skipped++
                        Log.i("mushaf", "[mushaf] hifz split skipped ayah=" + a + " words=" + ws.size +
                            " reason=no-waqf")
                    }
                    if (waqf && cut >= 3 && ws.size - cut >= 3) {
                        hifzQueue.add(HifzSeg(hifzSurah, a, 1, 0, cut, ws.size))
                        hifzQueue.add(HifzSeg(hifzSurah, a, 2, cut, ws.size, ws.size))
                        split++
                    } else {
                        hifzQueue.add(HifzSeg(hifzSurah, a, 0, 0, ws.size, ws.size))
                    }
                } else {
                    hifzQueue.add(HifzSeg(hifzSurah, a, 0, 0, ws.size, ws.size))
                }
            }
            hifzIndex = 0
            hifzRepeatDone = 0
            if (skipped > 0) toast(ar(skipped) + " آية مش قابلة للتقسيم — مفيش فيها علامة وقف")
            Log.i("mushaf", "[mushaf] hifz surah=" + hifzSurah + " from=" + hifzFrom +
                " to=" + hifzTo + " count=" + hifzQueue.size + " splitAyat=" + split +
                " splitMode=" + hifzSplit + " skipped=" + skipped + " page=" + p)
        }
        rebuildQueue()
        if (audio == null) audio = AyaAudio(this)

        // ---------- كارت التحفيظ بالتصميم المعتمد (t4): شرائط + أسهم + الشيخ ----------
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0x30, 0xFF, 0xFF, 0xFF), Color.argb(0x14, 0xFF, 0xFF, 0xFF))).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(0x5A, 0xFF, 0xFF, 0xFF))
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        fun ar2(n: Int): String = ar(n)

        // ---------- هيدر بصورة المعلم الذكي (شكل t7 المعتمد) ----------
        val teacher = try {
            assets.open("teacher.png").use { android.graphics.BitmapFactory.decodeStream(it) }
        } catch (t: Throwable) {
            try { assets.open("teacher.jpg").use { android.graphics.BitmapFactory.decodeStream(it) } }
            catch (t2: Throwable) { null }
        }
        val headBand = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.argb(0x1A, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
        }
        if (teacher != null) {
            headBand.addView(android.widget.ImageView(this).apply {
                setImageBitmap(teacher)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(dp(76), dp(76)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
                setMargins(0, dp(4), dp(4), dp(4))
            })
        }
        val headTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), dp(8), dp(6))
        }
        headTexts.addView(TextView(this).apply {
            text = "التحفيظ"
            setTextColor(gold); textSize = 17f; typeface = Typeface.DEFAULT_BOLD
        })
        val segsNow0 = data.segsOf(p)
        val surahName = if (segsNow0.isNotEmpty()) data.surahName(segsNow0[0].surah) else ""
        val sub = TextView(this).apply {
            text = surahName + " · صفحة " + ar(p)
            setTextColor(Color.argb(0xCC, 0xC0, 0xD0, 0xD0)); textSize = 11f
        }
        headTexts.addView(sub)
        headTexts.addView(TextView(this).apply {
            text = "معلمك الذكي"
            setTextColor(Color.rgb(0xF2, 0xD0, 0x7A)); textSize = 10f
        })
        headBand.addView(headTexts, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_VERTICAL
            rightMargin = if (teacher != null) dp(84) else 0
        })
        val closeHifz = TextView(this).apply {
            text = "✕"
            setTextColor(labelGray)
            textSize = 18f
            setPadding(dp(10), dp(2), dp(10), dp(6))
            setOnClickListener { closePanel() }
        }
        headBand.addView(closeHifz, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
        })
        card.addView(headBand, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(72)).apply { bottomMargin = dp(6) })
        hifzStatus = sub

        // كارت الصفحة: الصفحة كاملة مصغّرة — مفيش حرف مقطوع
        val pageBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
            clipToOutline = true
        }
        val thumb = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        pageBox.addView(thumb, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lastBmp?.let { thumb.setImageBitmap(it) }
        // نحمّل الصفحة لو مش محمّلة (زي ما بتفتح التحفيظ من البوابة قبل ما الصفحة توصل)
        store.load(p) { b2, err ->
            if (b2 != null) {
                thumb.setImageBitmap(b2)
                Log.i("mushaf", "[mushaf] hifz thumb loaded page=" + p + " " + b2.width + "x" + b2.height)
            } else {
                Log.w("mushaf", "[mushaf] hifz thumb failed page=" + p + " err=" + err)
            }
        }
        card.addView(pageBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(170)).apply { bottomMargin = dp(6) })
        pageBox.post {
            Log.i("mushaf", "[mushaf] hifz thumb w=" + thumb.width + " h=" + thumb.height +
                " bmp=" + (thumb.drawable != null) + " box=" + pageBox.width + "x" + pageBox.height)
        }

        // ---- السورة والمدى: الصفحة تتبع السورة والآية ----
        card.addView(surahRangeRow(hifzSurah, hifzFrom, hifzTo) { sg, f2, t2 ->
            hifzSurah = sg; hifzFrom = f2; hifzTo = t2
            hifzPrefs.edit().putInt("surah", sg).putInt("from", f2).putInt("to", t2).apply()
            closePanel()
            openHifz()
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(6) })

        // اختيار المدى بالضغط على صفحة المصحف
        card.addView(TextView(this).apply {
            text = "اختار المدى من الصفحة (دوس على أول آية وآخر آية)"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 13.5f; typeface = cairoBold
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat(); setColor(Color.rgb(0x4F, 0xD8, 0xC4))
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            setOnClickListener { enterHifzPick() }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) })


        // صفوف التحكم: التكرار + التأخير (السرعة مش موجودة — مش هعرض زرار مش شغال)
        fun ctlRow(label: String, value: () -> String, minus: () -> Unit, plus: () -> Unit): LinearLayout {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                    setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
                }
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            val t = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val v = TextView(this).apply {
                text = value()
                setTextColor(gold); textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), 0)
            }
            fun circle(txt: String, fn: () -> Unit): TextView = TextView(this).apply {
                text = txt
                setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0x33, 0xFF, 0xFF, 0xFF)) }
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(6) }
                setOnClickListener { fn(); v.text = value() }
            }
            r.addView(t)
            r.addView(v)
            r.addView(circle("+", plus))
            r.addView(circle("−", minus))
            return r
        }

        card.addView(ctlRow("التكرار", { "x" + ar2(hifzRepeats) },
            { hifzRepeats = when (hifzRepeats) { 1 -> 1; 2 -> 1; 3 -> 2; 5 -> 3; 10 -> 5; else -> 1 }; saveHifzPrefs() },
            { hifzRepeats = when (hifzRepeats) { 1 -> 2; 2 -> 3; 3 -> 5; 5 -> 10; else -> 10 }; saveHifzPrefs() }),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        card.addView(ctlRow("السرعة", { String.format(java.util.Locale.US, "%.2fx", hifzSpeed).replace("1.00x","1.0x").replace("1.25x","1.25x").replace("1.50x","1.5x").replace("0.50x","0.5x").replace("0.75x","0.75x") },
            { hifzSpeed = (hifzSpeed - 0.25f).coerceAtLeast(0.5f); saveHifzPrefs() },
            { hifzSpeed = (hifzSpeed + 0.25f).coerceAtMost(1.5f); saveHifzPrefs() }),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        card.addView(ctlRow("التأخير", { ar2(hifzDelaySec) + " ث" },
            { hifzDelaySec = (hifzDelaySec - 1).coerceAtLeast(0); saveHifzPrefs() },
            { hifzDelaySec = (hifzDelaySec + 1).coerceAtMost(9); saveHifzPrefs() }),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        card.addView(ctlRow("تقسيم الآية", { if (hifzSplit == 1) "نصّين" else "كاملة" },
            {
                if (hifzSplit != 0) {
                    hifzSplit = 0; saveHifzPrefs(); rebuildQueue()
                    Log.i("mushaf", "[mushaf] hifz split=off count=" + hifzQueue.size)
                }
            },
            {
                if (hifzSplit != 1) {
                    hifzSplit = 1; saveHifzPrefs(); rebuildQueue()
                    Log.i("mushaf", "[mushaf] hifz split=on count=" + hifzQueue.size)
                }
            }),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // صف الشيخ: تغيير القارئ
        val sheikhRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isClickable = true
            setOnClickListener { sheikhDialog { name, key -> hifzReciter = key; saveHifzPrefs(); hifzStatus?.text = "الشيخ: " + name } }
        }
        val avatar = TextView(this).apply {
            text = "ش"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(gold) }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        }
        val shName = TextView(this).apply {
            text = if (hifzReciter.startsWith("Husary")) "الشيخ الحصري" else "الشيخ عبد الباسط"
            setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(10), 0, 0, 0)
        }
        val shChange = TextView(this).apply {
            text = "تغيير"
            setTextColor(Color.argb(0xCC, 0xC0, 0xD0, 0xD0)); textSize = 11.5f
        }
        sheikhRow.addView(avatar)
        sheikhRow.addView(shName)
        sheikhRow.addView(shChange)
        card.addView(sheikhRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        // زرار البدء
        val startBtn = TextView(this).apply {
            text = "ابدأ التحفيظ"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(Color.rgb(0x4F, 0xD8, 0xC4)) }
            gravity = Gravity.CENTER
            setOnClickListener { hifzRepeatDone = 0; playHifzAyah() }
        }
        card.addView(startBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        hifzSheikhName = shName
        // شاشة كاملة بثيم المعلم الذكي (زي الموك أب المعتمد) بدل كارت معلّق فوق الصفحة
        val sheet = FrameLayout(this).apply { background = Theme.glowBg(this@MainActivity) }
        val hifzScroll = ScrollView(this).apply {
            isFillViewport = false
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(card)
        }
        sheet.addView(hifzScroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        hifzSheetView = sheet
        rootHost.addView(sheet, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        sheet.bringToFront()
        animIn(sheet); wirePress(sheet)
        panelView = sheet
        Log.i("mushaf", "[mushaf] hifz card added queue=" + hifzQueue.size)
    }

    /** اختيار الشيخ بالكروت — التصميم المعتمد t3-اختيار-الشيخ. القرّاء المتاحين بس (مفيش اسم بلا صوت). */
    private fun sheikhDialog(onPick: (String, String) -> Unit) {
        val reciters = arrayOf(
            Triple("الشيخ الحصري", "مرتّل — المصحف المرتل", "Husary_64kbps"),
            Triple("الشيخ عبد الباسط", "مرتّل — مجوّد", "Abdul_Basit_Murattal_192kbps"))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        for (r in reciters) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.argb(0x14, 0xC8, 0xB4, 0x78))
                    setStroke(dp(1), Color.argb(0x55, 0xC8, 0xB4, 0x78))
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
            }
            val av = TextView(this).apply {
                text = "ش"
                setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 15f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(gold) }
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            }
            val tx = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(TextView(this@MainActivity).apply {
                    text = r.first; setTextColor(paper); textSize = 14f; typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(this@MainActivity).apply {
                    text = r.second; setTextColor(labelGray); textSize = 11f
                })
            }
            card.addView(av)
            card.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(card, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) })
            card.setOnClickListener {
                onPick(r.first, r.third)
                hifzSheikhName?.text = r.first
            }
        }
        AlertDialog.Builder(this).setTitle("اختيار الشيخ").setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("✕ إغلاق", null).show().also { d2 -> styleDialog(d2) }
    }

    private fun playHifzAyah() {
        if (hifzIndex >= hifzQueue.size) {
            hifzStatus?.text = "خلصت آيات الصفحة"
            hifzPlaying = false
            return
        }
        val seg = hifzQueue[hifzIndex]
        hifzPlaying = true
        val halfLabel = when (seg.half) { 1 -> " — النصف الأول (١/٢)"; 2 -> " — النصف التاني (٢/٢)"; else -> "" }
        hifzStatus?.text = "الآية " + ar(seg.ayah) + halfLabel + "  ·  " + ar(hifzIndex + 1) + " من " +
            ar(hifzQueue.size) + "  —  تكرار " + ar(hifzRepeatDone + 1) + "/" + ar(hifzRepeats)
        val total = if (seg.totalWords > 0) seg.totalWords.toFloat() else 1f
        val fromFrac = seg.fromWord / total
        val toFrac = seg.toWord / total
        audio?.play(hifzReciter, seg.surah, seg.ayah, globalAyah(seg.surah, seg.ayah), {
            if (!hifzPlaying) return@play
            hifzRepeatDone++
            val again = hifzRepeatDone < hifzRepeats
            if (hifzDelaySec > 0) {
                hifzHandler.postDelayed({
                    if (!hifzPlaying) return@postDelayed
                    if (again) playHifzAyah() else hifzNext()
                }, hifzDelaySec * 1000L)
            } else {
                if (again) playHifzAyah() else hifzNext()
            }
        }, { msg ->
            hifzStatus?.text = msg
            hifzPlaying = false
        }, hifzSpeed, fromFrac, toFrac)
    }

    /** رقم الآية في المصحف كله (١..٦٢٣٦) — بيستخدمه مصدر الصوت البديل. */
    private fun globalAyah(surah: Int, ayah: Int): Int {
        var n = 0
        for (s in data.surahList()) {
            if (s.n == surah) break
            n += s.ayat
        }
        return n + ayah
    }

    private fun hifzNext() {
        hifzRepeatDone = 0
        hifzIndex++
        if (hifzIndex >= hifzQueue.size) {
            hifzStatus?.text = "خلصت آيات الصفحة"
            hifzPlaying = false
        } else {
            playHifzAyah()
        }
    }

    // ======================= التسميع =======================

    /** آيات مدى التسميع بالترتيب: (سورة، آية) عبر كل مقاطع الصفحة. */
    private fun tasmi3Pairs(): ArrayList<IntArray> {
        val segs = if (tasmi3Segs.isNotEmpty()) tasmi3Segs
            else arrayListOf(intArrayOf(tasmi3Surah, tasmi3From, tasmi3To))
        val out = ArrayList<IntArray>()
        for (sg in segs) {
            if (sg[0] <= 0) continue
            val a1 = Math.min(sg[1], sg[2]); val a2 = Math.max(sg[1], sg[2])
            for (a in a1..a2) out.add(intArrayOf(sg[0], a))
        }
        return out
    }

    /** نص مدى التسميع: «غافر ٨١–٨٥ + فصلت ١–٥». */
    private fun tasmi3Label(): String {
        val segs = if (tasmi3Segs.isNotEmpty()) tasmi3Segs
            else arrayListOf(intArrayOf(tasmi3Surah, tasmi3From, tasmi3To))
        if (segs.size == 1) {
            val sg = segs[0]
            val nm = try { data.surahName(sg[0]) } catch (t: Throwable) { "" }
            return "سورة " + nm + "  ·  آية " + ar(Math.min(sg[1], sg[2])) +
                " لآية " + ar(Math.max(sg[1], sg[2]))
        }
        val sb = StringBuilder()
        var i = 0
        for (sg in segs) {
            if (sg[0] <= 0) continue
            if (i > 0) sb.append("  +  ")
            i++
            val nm = try { data.surahName(sg[0]) } catch (t: Throwable) { "" }
            sb.append(nm).append(" ").append(ar(Math.min(sg[1], sg[2])))
            if (sg[2] != sg[1]) sb.append("–").append(ar(Math.max(sg[1], sg[2])))
        }
        return sb.toString()
    }

    private fun openTasmi3() {
        // أول مرة: نوضّح إن التسميع تجريبي وبيتحسّن
        try {
            val prefs = getSharedPreferences("mushaf_tasmi3", MODE_PRIVATE)
            if (!prefs.getBoolean("intro_seen", false)) {
                prefs.edit().putBoolean("intro_seen", true).apply()
                val dlg = android.app.AlertDialog.Builder(this)
                    .setTitle("التسميع تجريبي")
                    .setMessage("التسميع في النسخة دي لسه بيتطوّر. بيسمع قراءتك ويحاول يطابقها مع الآيات، " +
                        "بس مش دقيق دايمًا، وممكن يفوّت كلمات أو يغلط فيها. الدقة بتتحسن مع كل تحديث.")
                    .setPositiveButton("تمام") { d, _ -> d.dismiss() }
                    .create()
                dlg.show()
                Log.i("mushaf", "[mushaf] tasmi3 intro shown")
            }
        } catch (t: Throwable) { }
        // نحمّل النموذج بدري عشان أول «ابدأ التسميع» يبقى سريع، واللوج يقول النموذج اللي اتحمّل
        Thread {
            try {
                AsrLive.load(this)
                Log.i("mushaf", "[mushaf] asr warmup ok")
            } catch (t: Throwable) {
                Log.w("mushaf", "[mushaf] asr warmup failed", t)
            }
        }.start()
        if (tasmi3 != null) return
        // المدى الافتراضي = كل مداخل الصفحة اللي واقف عليها (زي التحفيظ بالظبط).
        // لو المستخدم غيّر المدى بنفسه بنحترم اختياره.
        val pageSegs = if (tasmi3Manual) emptyList()
            else try { data.segsOf(page) } catch (t: Throwable) { emptyList() }
        if (pageSegs.isNotEmpty()) {
            tasmi3Segs = ArrayList()
            for (sg in pageSegs) tasmi3Segs.add(intArrayOf(sg.surah, sg.from, sg.to))
            val f0 = pageSegs.first()
            tasmi3Surah = f0.surah
            tasmi3From = f0.from
            tasmi3To = f0.to
            tasmi3Page = page
        } else {
            tasmi3Surah = tasmi3Prefs.getInt("surah", 1).coerceIn(1, 114)
            tasmi3Auto = tasmi3Prefs.getBoolean("auto", false)
            val tMax = data.surahList().firstOrNull { it.n == tasmi3Surah }?.ayat ?: 7
            tasmi3From = tasmi3Prefs.getInt("from", 1).coerceIn(1, tMax)
            tasmi3To = tasmi3Prefs.getInt("to", tMax).coerceIn(tasmi3From, tMax)
            tasmi3Page = data.pageOfAyah(tasmi3Surah, tasmi3From) ?: 1
            tasmi3Segs = arrayListOf(intArrayOf(tasmi3Surah, tasmi3From, tasmi3To))
        }
        Log.i("mushaf", "[mushaf] tasmi3 open segs=" + tasmi3Segs.size + " ayat=" +
            tasmi3Pairs().size + " first=" + tasmi3Surah + ":" + tasmi3From + "-" + tasmi3To +
            " page=" + tasmi3Page + " manual=" + tasmi3Manual)
        audio?.stop()
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // ثيم المعلم الذكي: خلفية غامقة متدرجة زي البوابة والتحفيظ
            background = Theme.glowBg(this@MainActivity)
            gravity = Gravity.TOP
        }
        val info = TextView(this).apply {
            text = "الصفحة متخفية. اقرأ من حفظك، وكل كلمة في الآية بتلوّن:\nخضرا لو صح، حمرا لو مش مطابقة."
            setTextColor(Color.rgb(0xC0, 0xD0, 0xD0))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        tasmi3Timer = TextView(this).apply {
            text = "٠٠:٠٠"
            setTextColor(gold)
            textSize = 34f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        fun mkBtn(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x40, 0xFF, 0xFF, 0xFF))
            }
            setOnClickListener { Log.i("mushaf", "[mushaf] tasmi3 btn=" + label + " tap"); onClick() }
        }
        // شكل التسميع: موجة صوت + زراير أوضح (المنطق زي ما هو)
        val wave = WaveBars(this, Color.rgb(0x4F, 0xD8, 0xC4)).apply {
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(46))
        }
        overlayWave = wave
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        fun bigBtn(label: String, fill: Int, textCol: Int, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            setTextColor(textCol)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(fill) }
            setOnClickListener { Log.i("mushaf", "[mushaf] tasmi3 btn=" + label + " tap"); onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(8) }
        }
        row.addView(bigBtn("● ابدأ التسميع", Color.rgb(0x4F, 0xD8, 0xC4), Color.rgb(0x0A, 0x0F, 0x24)) { startRecording() })
        row.addView(bigBtn("■ وقّف", Color.rgb(0xF2, 0x79, 0x6B), Color.WHITE) { stopRecording() })
        row.addView(bigBtn("▶ اسمع", Color.argb(0x40, 0xFF, 0xFF, 0xFF), Color.WHITE) { playRecording() })
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        row2.addView(mkBtn("راجع التسميع") { compare() })
        row2.addView(mkBtn("اكشف الصفحة") { showPagePeek() })
        val tasmi3Top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(10), dp(8), dp(10), 0)
        }
        tasmi3Top.addView(TextView(this).apply {
            text = "✕"
            setTextColor(Color.rgb(0xC0, 0xD0, 0xD0))
            textSize = 22f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { closeTasmi3() }
        })
        overlay.addView(tasmi3Top)
        // السورة والمدى — نفس شكل التحفيظ
        val tRow = surahRangeRow(tasmi3Surah, tasmi3From, tasmi3To, tasmi3Label()) { sg, f2, t2 ->
            tasmi3Surah = sg; tasmi3From = f2; tasmi3To = t2
            tasmi3Segs = arrayListOf(intArrayOf(sg, f2, t2))
            tasmi3Manual = true
            tasmi3Prefs.edit().putInt("surah", sg).putInt("from", f2).putInt("to", t2).apply()
            closeTasmi3()
            openTasmi3()
        }
        overlay.addView(tRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(10), 0, dp(10), dp(4)) })
        // اختيار الوضع: تحديد / أي وضع
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), dp(4))
        }
        fun modeChip(t: String, on: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = 12.5f; typeface = cairoBold; gravity = Gravity.CENTER
            setTextColor(if (on) Color.rgb(0x0A, 0x0F, 0x24) else Color.rgb(0xC0, 0xD0, 0xD0))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (on) Color.rgb(0x4F, 0xD8, 0xC4) else Color.argb(0x22, 0xFF, 0xFF, 0xFF))
            }
            setPadding(dp(14), dp(7), dp(14), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(6); marginEnd = dp(6) }
            isClickable = true
            setOnClickListener { onClick() }
        }
        modeRow.addView(modeChip("تحديد", !tasmi3Auto) {
            if (tasmi3Auto) {
                tasmi3Auto = false
                tasmi3Prefs.edit().putBoolean("auto", false).apply()
                closeTasmi3(); openTasmi3()
            }
        })
        modeRow.addView(modeChip("أي وضع", tasmi3Auto) {
            if (!tasmi3Auto) {
                tasmi3Auto = true
                tasmi3Prefs.edit().putBoolean("auto", true).apply()
                closeTasmi3(); openTasmi3()
            }
        })
        // الشيخ + التكرار + السماع
        modeRow.addView(modeChip("🎧 " + tasmi3ReciterName, false) {
            sheikhDialog { name, key ->
                tasmi3Reciter = key
                tasmi3ReciterName = if (name.contains("عبد")) "عبد الباسط" else "الحصري"
                closeTasmi3(); openTasmi3()
            }
        })
        modeRow.addView(modeChip("×" + ar(tasmi3Repeat), false) {
            tasmi3Repeat = when (tasmi3Repeat) { 1 -> 2; 2 -> 3; 3 -> 5; else -> 1 }
            closeTasmi3(); openTasmi3()
        })
        modeRow.addView(modeChip(if (tasmi3Playing) "⏹ وقف" else "▶ اسمع", tasmi3Playing) {
            if (tasmi3Playing) { try { audio?.stop() } catch (t: Throwable) { }; tasmi3Playing = false; closeTasmi3(); openTasmi3() }
            else playTasmi3Ayah()
        })
        overlay.addView(modeRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        overlay.addView(wave, LinearLayout.LayoutParams(dp(220), dp(46)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        })
        val note = TextView(this).apply {
            text = "التسميع بالمايك — بيسمعك ويعلّم الكلمات اللي محتاجة مراجعة"
            setTextColor(Color.argb(0xAA, 0xC0, 0xD0, 0xD0))
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(2), dp(16), dp(6))
        }
        val st = TextView(this).apply {
            text = "جاهز — اضغط «ابدأ التسميع»"
            setTextColor(Color.rgb(0xCF, 0xF7, 0xF1))
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(0x33, 0x4F, 0xD8, 0xC4))
                setStroke(dp(1), Color.argb(0x66, 0x4F, 0xD8, 0xC4))
            }
        }
        tasmi3Status = st
        overlay.addView(note, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        overlay.addView(st, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        overlay.addView(info, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        overlay.addView(tasmi3Timer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        levelMeter = LevelMeter(this)
        overlay.addView(levelMeter, LinearLayout.LayoutParams(dp(220), dp(10)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        })
        liveView = TextView(this).apply {
            textSize = 17f
            typeface = cairo
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(8), dp(18), dp(8))
            text = ""
        }
        // صفحة المصحف الحقيقية هي اللي تاخد أكبر مساحة، والغطاء بيتشال آية آية
        tasmi3PageView = Tasmi3Page(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) }
        }
        overlay.addView(tasmi3PageView)
        // الآية الطويلة تتقلّص لحد ما تبان كلها جوه الصندوق — مفيش قطع نص
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            try {
                liveView?.setAutoSizeTextTypeUniformWithConfiguration(9, 17, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP)
            } catch (t: Throwable) { }
        }
        overlay.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))
        overlay.addView(row2, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))
        tasmi3Result = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        val sc = android.widget.ScrollView(this)
        sc.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(Color.argb(0x1A, 0xFF, 0xFF, 0xFF))
            setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
        }
        sc.addView(tasmi3Result)
        // شيت النتيجة: مخفي لحد ما المستخدم يضغط «راجع التسميع»
        sc.visibility = View.GONE
        tasmi3ResultScroll = sc
        overlay.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        tasmi3Box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(18), dp(10), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
        }
        overlay.addView(tasmi3Box, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        rootHost.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applySafeTop(overlay)
        overlay.bringToFront()
        // صورة صفحة التسميع + مستطيلات آياتها
        try {
            val pr0 = tasmi3Pairs()
            val fs = pr0.firstOrNull()?.get(0) ?: tasmi3Surah
            val fa = pr0.firstOrNull()?.get(1) ?: tasmi3From
            val pg = data.pageOfAyah(fs, fa) ?: page
            store.load(pg) { bmp, err ->
                val rects = AyahBoxes.pageRects(pg)
                if (bmp == null || rects == null || rects.isEmpty()) {
                    Log.w("mushaf", "[mushaf] tasmi3 page pg=" + pg + " no cover err=" + err +
                        " rects=" + (rects?.size ?: -1))
                    return@load
                }
                val keys = IntArray(rects.size) { AyahBoxes.pageKeyAt(pg, it) }
                // مستطيلات الكلمات: توزيع كلمات الآية على مستطيلاتها السطرية بنسبة الحروف
                val wordMap = HashMap<Int, Array<android.graphics.RectF>>()
                val byKey = HashMap<Int, ArrayList<android.graphics.RectF>>()
                for (i in rects.indices) {
                    val k = keys[i]
                    byKey.getOrPut(k) { ArrayList() }.add(rects[i])
                }
                for ((k, rs) in byKey) {
                    val su = k / 1000
                    val ay = k % 1000
                    val ws = WordMatch.words(data.ayahText(su, ay))
                    if (ws.isEmpty() || rs.isEmpty()) continue
                    val tw = rs.sumOf { (it.right - it.left).toDouble() }
                    if (tw <= 0.0) continue
                    val tc = ws.sumOf { it.length + 1 }
                    var idx = 0
                    val cells = ArrayList<android.graphics.RectF>(ws.size)
                    for (r in rs.sortedWith(compareBy({ it.top }, { -it.right }))) {
                        val share = ((r.right - r.left) / tw) * tc
                        val take = ArrayList<String>()
                        var acc = 0.0
                        while (idx < ws.size && acc < share) {
                            take.add(ws[idx]); acc += ws[idx].length + 1; idx++
                        }
                        if (take.isEmpty()) continue
                        val csum = take.sumOf { it.length + 1 }.toFloat()
                        var x = r.right
                        for (w in take) {
                            val wpx = (r.right - r.left) * (w.length + 1) / csum
                            cells.add(android.graphics.RectF(x - wpx, r.top, x, r.bottom))
                            x -= wpx
                        }
                    }
                    if (cells.isNotEmpty()) wordMap[k] = cells.toTypedArray()
                }
                runOnUiThread {
                    tasmi3PageView?.setPage(bmp, rects, keys, wordMap)
                    Log.i("mushaf", "[mushaf] tasmi3 words pg=" + pg + " ayat=" + wordMap.size)
                    Log.i("mushaf", "[mushaf] tasmi3 page ready pg=" + pg +
                        " rects=" + rects.size + " ayat=" + pr0.size)
                }
            }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] tasmi3 page setup failed", t) }
        animIn(overlay); wirePress(overlay)
        tasmi3 = overlay
        placeCapsule(true)
        // جدول الصوتيات: نحمّله وقت فتح الشاشة (مش وقت «قارن») مع لوج واضح
        Log.i("mushaf", "[mushaf] phonemes request load path=asr/quran_phonemes.txt ready=" +
            QuranPhonemes.ready())
        QuranPhonemes.load(this)
        // إذن المايك يتطلب وقت الفتح بدل وقت الضغط
        try {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Log.i("mushaf", "[mushaf] tasmi3 request mic on open")
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7)
            } else {
                Log.i("mushaf", "[mushaf] tasmi3 mic already granted")
            }
        } catch (t: Throwable) { }
        // تحميل الموديل قبل ما التسجيل يبدأ: أول نتيجة كانت بتستنى تحميل ٣٦ ميجا
        Thread {
            val t0 = System.currentTimeMillis()
            try { AsrLive.load(this) } catch (t: Throwable) { }
            try { if (AsrLive.available(this)) AsrLive.load(this) } catch (t: Throwable) { }
            Log.i("mushaf", "[mushaf] asr preload ms=" + (System.currentTimeMillis() - t0))
        }.start()
        overlay.post {
            val hs = StringBuilder()
            for (i in 0 until overlay.childCount) hs.append(overlay.getChildAt(i).height).append(" ")
            Log.i("mushaf", "[mushaf] tasmi3 layout childHeights=" + hs)
            Log.i("mushaf", "[mushaf] tasmi3 shown children=" + overlay.childCount +
                " parent=" + (if (overlay.parent != null) "yes" else "no") +
                " h=" + overlay.height + " w=" + overlay.width +
                " vis=" + overlay.visibility + " top=" + (rootHost.indexOfChild(overlay)) +
                "/" + rootHost.childCount)
        }
    }

    /** آخر n بايت من تسجيل الـPCM (بعد هيدر الـ44). */
    private fun readTail(f: File, maxBytes: Int): ByteArray? = try {
        java.io.RandomAccessFile(f, "r").use { raf ->
            val total = (raf.length() - 44).coerceAtLeast(0)
            val n = Math.min(total, maxBytes.toLong()).toInt()
            if (n <= 0) null else {
                raf.seek(raf.length() - n)
                val b = ByteArray(n)
                raf.readFully(b)
                b
            }
        }
    } catch (t: Throwable) { null }

    /** يكتب wav صغير (هيدر + PCM) عشان المحرك يقراه. */
    private fun writeWav(out: File, pcm: ByteArray) {
        val rate = 16000
        val ch = 1
        val bits = 16
        val hdr = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray()); hdr.putInt(36 + pcm.size); hdr.put("WAVE".toByteArray())
        hdr.put("fmt ".toByteArray()); hdr.putInt(16); hdr.putShort(1); hdr.putShort(ch.toShort())
        hdr.putInt(rate); hdr.putInt(rate * ch * bits / 8); hdr.putShort((ch * bits / 8).toShort())
        hdr.putShort(bits.toShort()); hdr.put("data".toByteArray()); hdr.putInt(pcm.size)
        out.outputStream().use { os -> os.write(hdr.array()); os.write(pcm) }
    }

    /** تلوين الكلام المسموع: أخضر = مطابق، أحمر = مش مطابق. */
    private fun colorHeard(exp: List<String>, heard: List<String>): CharSequence {
        val ss = android.text.SpannableStringBuilder()
        // محاذاة على مستوى الكلمة: ٠ مطابقة، ١ قريبة، ٢ غلط — بدل مقارنة المكان بالمكان
        val st = WordMatch.alignHeard(exp, heard)
        for (i in heard.indices) {
            val k = if (i < st.size) st[i] else 2
            val start = ss.length
            ss.append(heard[i])
            val col = when (k) {
                0 -> Color.rgb(0x1E, 0x7A, 0x46)
                1 -> Color.rgb(0xB8, 0x86, 0x0B)
                else -> Color.rgb(0xB4, 0x4A, 0x2E)
            }
            ss.setSpan(android.text.style.ForegroundColorSpan(col),
                start, ss.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ss.append(" ")
            Log.i("mushaf", "[mushaf] tasmi3 word=" + i + " status=" +
                when (k) { 0 -> "green"; 1 -> "yellow"; else -> "red" } +
                " text=" + heard[i])
        }
        return ss
    }


    /**
     * تلوين نص الآية المتوقعة (مش مخرج الموديل): أخضر = مطابق، ذهبي = قريب، أحمر = غلط،
     * وأي كلمة لسه مااتقريتش بتفضل بلونها العادي. نفس alignStatus اللي النتيجة النهائية بتستخدمه.
     */
    private fun colorExpected(disp: List<String>, st: IntArray, expFrom: Int, expTo: Int, lastGood: Int): CharSequence {
        val ss = android.text.SpannableStringBuilder()
        val phN = Math.max(0, expTo - expFrom)
        for (d in disp.indices) {
            val ex = if (disp.isEmpty()) expFrom else expFrom + (d * phN / Math.max(1, disp.size))
            val k = if (ex <= lastGood && ex < st.size) st[ex] else -1
            val start = ss.length
            ss.append(disp[d])
            val col = when (k) {
                0 -> Color.rgb(0x4F, 0xD8, 0xC4)
                1 -> Color.rgb(0xF2, 0xD0, 0x7A)
                2 -> Color.rgb(0xF2, 0x79, 0x6B)
                else -> Color.WHITE
            }
            ss.setSpan(android.text.style.ForegroundColorSpan(col), start, ss.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ss.append(" ")
        }
        return ss
    }

    /**
     * تسميع لايف حقيقي: الصوت بيتغذى لمحرك الـstreaming على دفعات (~٠.٢ ثانية)،
     * والنص الجزئي بيظهر وهو بيتكلم — مش بنستنى التسجيل يخلص.
     */
    private fun liveLoop() {
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        catch (t: Throwable) { }
        val f = recFile ?: return
        QuranPhonemes.load(this)
        val useTiny = AsrTiny.available(this)
        val useOnline = AsrOnline.ENABLED && AsrOnline.online(this)
        val useAr = useTiny || useOnline
        if (!useTiny && !AsrLive.available(this)) {
            Log.w("mushaf", "[mushaf] asrlive model missing")
            runOnUiThread { tasmi3Status?.text = "موديل التسميع مش موجود في النسخة دي" }
            runOnUiThread { tasmi3Status?.text = "موديل التسميع اللايف مش متحمّل" }
            return
        }
        // المتوقع = نطاق التسميع اللي المستخدم اختاره (مش كل آيات الصفحة)
        // وفي وضع «أي وضع» = السورة كلها عشان نعرف نلقط الموقع من أي مكان
        val pairList: ArrayList<IntArray> = if (tasmi3Auto) {
            val n = data.surahList().firstOrNull { it.n == tasmi3Surah }?.ayat ?: 0
            val l = ArrayList<IntArray>()
            for (a in 1..n) l.add(intArrayOf(tasmi3Surah, a))
            l
        } else tasmi3Pairs()
        val exp = ArrayList<String>()
        val segStart = ArrayList<Int>()
        val segEnd = ArrayList<Int>()
        val segDisp = ArrayList<List<String>>()
        val expKey = ArrayList<Int>()
        val expIdx = ArrayList<Int>()
        for (pa in pairList) {
            val ph = QuranPhonemes.wordsOf(pa[0], pa[1], pa[1])
            val dw = WordMatch.stripBasmala(WordMatch.words(data.ayahText(pa[0], pa[1])))
            segStart.add(exp.size)
            // الأونلاين بيرجّع عربي مش صوتيات — فالمقارنة تبقى على نص الآية
            val add = if (useAr && dw.isNotEmpty()) dw else ph
            for (wi in add.indices) { expKey.add(pa[0] * 1000 + pa[1]); expIdx.add(wi) }
            exp.addAll(add)
            segEnd.add(exp.size)
            segDisp.add(if (dw.isEmpty()) ph else dw)
        }
        Log.i("mushaf", "[mushaf] tasmi3 live segs=" + tasmi3Segs.size +
            " expectedWords=" + exp.size + " ayat=" + segStart.size + " page=" + page)
        if (useOnline) {
            // النص المتوقع كامل (نطاق التسميع) كسياق للموديل — بيقلل الغلط كتير
            val expected = segDisp.joinToString(" ") { it.joinToString(" ") }
            AsrOnline.setPrompt(expected)
            Log.i("mushaf", "[mushaf] tasmi3 promptChars=" + expected.length)
        }
        val engName = if (useTiny) "tiny" else if (useOnline) "online" else "offline"
        Log.i("mushaf", "[mushaf] tasmi3 engine=" + engName)
        try {
            val ok = when {
                useTiny -> AsrTiny.start(this)
                useOnline -> { AsrOnline.start(this); true }
                else -> AsrLive.start(this)
            }
            if (!ok) {
                Log.w("mushaf", "[mushaf] asr start returned false engine=" + engName)
                return
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] asr start failed", t)
            return
        }
        var autoPos = -1
        var prevAutoPos = 0
        var lastSeen = ""
        tasmi3PageView?.reset()
        tasmi3Cursor = 0; tasmi3Miss = 0
        var off = 44L
        while (liveOn) {
            try { Thread.sleep(200) } catch (t: Throwable) { }
            if (!liveOn) break
            val len = try { f.length() } catch (t: Throwable) { break }
            if (len - off < 3200L) continue
            val chunk = try {
                java.io.RandomAccessFile(f, "r").use { raf ->
                    raf.seek(off)
                    val n = (len - off).toInt().coerceAtMost(16000 * 2)
                    val b = ByteArray(n)
                    raf.readFully(b)
                    b
                }
            } catch (t: Throwable) { continue }
            off += chunk.size
            // مؤشر مستوى الصوت من نفس الدفعة
            var sum = 0.0
            var n = 0
            var i = 0
            while (i + 1 < chunk.size) {
                val sv = ((chunk[i].toInt() and 0xFF) or (chunk[i + 1].toInt() shl 8)).toShort().toInt()
                sum += sv.toDouble() * sv
                n++
                i += 2
            }
            val rms = if (n > 0) Math.sqrt(sum / n) else 0.0
            val lvl = (rms / 3000.0).coerceIn(0.0, 1.0).toFloat()
            runOnUiThread { levelMeter?.level = lvl }
            val txt = when {
                useTiny -> AsrTiny.feed(chunk)
                useOnline -> AsrOnline.feed(chunk)
                else -> AsrLive.feed(AsrLive.pcm16ToFloat(chunk))
            }
            if (txt.isNotEmpty() && liveOn) {
                val heard = WordMatch.words(txt)
                // نفس الدالة ونفس الاتجاه اللي النتيجة النهائية بتستخدمهم
                val reachedW = BooleanArray(exp.size)
                val st = WordMatch.alignStatusReached(exp, heard, reachedW)
                // ---- وضع «أي وضع»: نلقط الموقع من آخر الكلمات اللي اتسمعت ----
                if (tasmi3Auto) {
                    if (autoPos < 0) {
                        if (heard.size >= 3) {
                            val win = heard.takeLast(3)
                            var best = -1
                            var bestScore = 0
                            var i = 0
                            while (i + 3 <= exp.size) {
                                var sc = 0
                                for (k in 0..2) if (WordMatch.similar(exp[i + k], win[k])) sc++
                                if (sc > bestScore) { bestScore = sc; best = i }
                                i++
                            }
                            if (bestScore >= 2 && best >= 0) {
                                autoPos = best + 3
                                Log.i("mushaf", "[mushaf] tasmi3 auto locate at=" + best +
                                    " score=" + bestScore + " win=" + win.joinToString(" "))
                            } else {
                                Log.i("mushaf", "[mushaf] tasmi3 auto no confident match best=" + bestScore)
                            }
                        }
                    } else {
                        val lastW = heard.last()
                        if (lastW != lastSeen) {
                            lastSeen = lastW
                            var j = autoPos
                            while (j < Math.min(autoPos + 12, exp.size)) {
                                if (WordMatch.similar(exp[j], lastW)) { autoPos = j + 1; break }
                                j++
                            }
                        }
                    }
                }
                // كشف الكلمات على صفحة المصحف
                try {
                    val pv0 = tasmi3PageView
                    if (pv0 != null) {
                        if (tasmi3Auto) {
                            if (autoPos > 0) {
                                var j = Math.max(0, prevAutoPos)
                                while (j < Math.min(autoPos, expKey.size)) {
                                    pv0.revealWord(expKey[j], expIdx[j], j < st.size && st[j] == 2); j++
                                }
                                prevAutoPos = autoPos
                            }
                        } else {
                            // متتبّع كلمة-بكلمة: كل كلمة جديدة بنحاول نلاقيها حوالين المؤشر،
                            // واللي يتخطّاه المؤشر بيتعلم أحمر. السكوت عمره ما بيتحسب غلط.
                            val lastW = heard.lastOrNull()
                            if (lastW != null) {
                                var best = -1
                                var k = Math.max(0, tasmi3Cursor - 4)
                                val hi = Math.min(exp.size, tasmi3Cursor + 7)
                                while (k < hi) {
                                    if (WordMatch.similar(exp[k], lastW)) { best = k; break }
                                    k++
                                }
                                if (best >= 0) {
                                    var j = tasmi3Cursor
                                    while (j < best) {
                                        if (j < expKey.size) pv0.revealWord(expKey[j], expIdx[j], true)
                                        j++
                                    }
                                    if (best < expKey.size) pv0.revealWord(expKey[best], expIdx[best], false)
                                    tasmi3Cursor = best + 1
                                    tasmi3Miss = 0
                                } else {
                                    tasmi3Miss++
                                    if (tasmi3Miss >= 3) {
                                        // خرج عن المدى: بحث ضبابي في السورة كلها وإعادة تحديد المكان
                                        var bi = -1
                                        var bj = 0
                                        while (bj < exp.size) {
                                            if (WordMatch.similar(exp[bj], lastW)) { bi = bj; break }
                                            bj++
                                        }
                                        if (bi >= 0) {
                                            if (bi < expKey.size) pv0.revealWord(expKey[bi], expIdx[bi], false)
                                            Log.i("mushaf", "[mushaf] tasmi3 relocate from=" + tasmi3Cursor + " to=" + bi)
                                            tasmi3Cursor = bi + 1
                                        }
                                        tasmi3Miss = 0
                                    }
                                }
                            }
                        }
                    }
                } catch (t: Throwable) { }
                // كشف الآيات (احتياطي لو مفيش مستطيلات كلمات)
                try {
                    val pv = tasmi3PageView
                    if (pv != null && pv.hasRects()) {
                        val prs = pairList
                        for (si in prs.indices) {
                            if (si >= segStart.size) break
                            val done = if (tasmi3Auto) autoPos >= segEnd[si]
                            else {
                                var all = segStart[si] < segEnd[si]
                                var k = segStart[si]
                                while (k < segEnd[si]) {
                                    if (k >= st.size || st[k] == 2) { all = false; break }
                                    k++
                                }
                                all
                            }
                            if (done) pv.reveal(prs[si][0] * 1000 + prs[si][1])
                        }
                    }
                } catch (t: Throwable) { }
                var lastGood = -1
                for (i in st.indices) if (st[i] != 2) lastGood = i
                // الآية اللي هو واقف عليها دلوقتي
                var cur = 0
                for (i in segStart.indices) if (lastGood >= segStart[i]) cur = i
                val shown = colorExpected(segDisp[cur], st, segStart[cur], segEnd[cur], lastGood)
                runOnUiThread { if (liveOn) liveView?.text = shown }
            }
        }
        val fin = when {
            useTiny -> AsrTiny.finish()
            useOnline -> AsrOnline.finish()
            else -> AsrLive.finish()
        }
        Log.i("mushaf", "[mushaf] tasmi3 live final engine=" + engName +
            " words=" + WordMatch.words(fin).size)
    }

    private fun startRecording() {
        // الصلاحية الأول: مفيش «بيسمعك» قبل ما المايك يبقى مفتوح فعلًا
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            tasmi3Status?.text = "محتاج إذن المايك — اضغط «ابدأ التسميع» تاني واسمح"
            Log.i("mushaf", "[mushaf] tasmi3 status=need_permission")
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7)
            return
        }
        // المحرك بيتحمّل أول مرة بس وبياخد وقت — لازم المستخدم يشوف إنه بيجهّز
        if (!AsrLive.isLoaded) {
            tasmi3Status?.text = "بجهّز التسميع… أول مرة بس، ثواني"
            Log.i("mushaf", "[mushaf] tasmi3 status=loading_engine")
            Thread {
                val ok = try { AsrLive.start(this) } catch (t: Throwable) { false }
                runOnUiThread {
                    if (ok) {
                        Log.i("mushaf", "[mushaf] tasmi3 engine ready -> restart")
                        startRecording()
                    } else {
                        tasmi3Status?.text = "مش قادر أحمّل محرك التسميع: " + AsrLive.lastError +
                            " — جرب تقفل التطبيق وتفتحه"
                        Log.w("mushaf", "[mushaf] tasmi3 status=engine_failed " + AsrLive.lastError)
                    }
                }
            }.start()
            return
        }
        // ما نبدأش التسجيل قبل ما جدول الصوتيات يبقى جاهز — التقييم كله عليه
        if (!QuranPhonemes.ready()) {
            QuranPhonemes.load(this)
            // ٣ محاولات بس: لو الملف مش موجود في النسخة دي، بنقول للمستخدم بدل ما نفضل نحاول
            if (QuranPhonemes.failed() || phonemeWait >= 3) {
                phonemeWait = 0
                tasmi3Status?.text = "ملفات التسميع مش موجودة في النسخة دي"
                Log.w("mushaf", "[mushaf] tasmi3 phonemes missing — stop retry attempts=" + phonemeWait)
                toast("ملفات التسميع مش موجودة في النسخة دي")
                return
            }
            if (QuranPhonemes.loading()) {
                phonemeWait++
                tasmi3Status?.text = "بيجهّز جدول الصوتيات…"
                Log.i("mushaf", "[mushaf] tasmi3 waiting phonemes try=" + phonemeWait)
                rootHost.postDelayed({
                    if (tasmi3 != null && liveOn.not() && phonemeWait <= 3) startRecording()
                }, 500)
                return
            }
        }
        phonemeWait = 0
        tasmi3Status?.text = "بيسمعك الآن…"
        Log.i("mushaf", "[mushaf] tasmi3 status=listening")
        try {
            val f = File(cacheDir, "tasmi3.wav")
            if (f.exists()) f.delete()
            recFile = f
            val pr = PcmRecorder(f)
            if (!pr.start()) { toast("مش قادر أفتح المايك"); return }
            pcm = pr
            liveOn = true
            liveStartMs = System.currentTimeMillis()
            liveFirstMs = -1L
            Thread { liveLoop() }.start()
            val t0 = System.currentTimeMillis()
            tasmi3Tick = object : Runnable {
                override fun run() {
                    val sec = (System.currentTimeMillis() - t0) / 1000
                    tasmi3Timer?.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                    ui.postDelayed(this, 500)
                }
            }
            ui.post(tasmi3Tick!!)
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] recording start failed", t)
            toast("مش قادر أفتح المايك. اتأكد إن الإذن مفتوح وجرّب تاني.")
        }
    }

    private fun stopRecording() {
        if (tasmi3Status?.text?.toString()?.startsWith("بيسمعك") == true)
            tasmi3Status?.text = "خلصت التسجيل — اضغط «قارن»"
        Log.i("mushaf", "[mushaf] tasmi3 status=stopped")
        liveOn = false
        levelMeter?.level = 0f
        pcm?.stop()
        pcm = null
        try { recorder?.stop() } catch (t: Throwable) { }
        try { recorder?.release() } catch (t: Throwable) { }
        recorder = null
        tasmi3Tick?.let { ui.removeCallbacks(it) }
        tasmi3Tick = null
    }

    private fun playRecording() {
        val f = recFile ?: return
        if (!f.exists() || f.length() < 1000) { toast("مفيش تسجيل"); return }
        stopRecording()
        toast("بشغّل التسجيل…")
        WavPlayer.play(f) { runOnUiThread { } }
    }

    /** مقارنة التسميع بكلام الآيات: بيعلّم الكلمة اللي مش متطابقة بلون مختلف. */
    private fun compare() {
        stopRecording()
        val f = recFile
        if (f == null || !f.exists() || f.length() < 20000L) { toast("سجّل الأول"); return }
        if (tasmi3Surah !in 1..114 || tasmi3Pairs().isEmpty()) {
            toast("اختار السورة والآيات الأول")
            return
        }
        tasmi3Result?.text = "بسمع التسجيل…"
        tasmi3ResultScroll?.visibility = View.VISIBLE
        Log.i("mushaf", "[mushaf] tasmi3 status=comparing segs=" + tasmi3Segs.size +
            " ayat=" + tasmi3Pairs().size)
        val pg = tasmi3Page
        Thread {
            var msg = ""
            try {
                // مستوى الصوت: لو التسجيل صامت، مفيش معنى نعلّم كل الكلمات
                val rmsAll = try {
                    val b = f.readBytes()
                    var sum = 0.0; var cnt = 0; var i = 44
                    while (i + 1 < b.size) {
                        val v = ((b[i].toInt() and 0xFF) or (b[i + 1].toInt() shl 8)).toShort().toInt()
                        sum += v.toDouble() * v; cnt++; i += 2
                    }
                    if (cnt > 0) Math.sqrt(sum / cnt) else 0.0
                } catch (t: Throwable) { 0.0 }
                Log.i("mushaf", "[mushaf] tasmi3 audio rms=" + rmsAll.toInt() + " bytes=" + f.length())
                if (rmsAll < 120.0) {
                    val secs0 = ((f.length() - 44) / 32000).toInt()
                    Log.i("mushaf", "[mushaf] tasmi3 status=silent rms=" + rmsAll.toInt() +
                        " secs=" + secs0)
                    runOnUiThread {
                        tasmi3Status?.text = "مسمعتش حاجة"
                        msgDialog("مسمعتش حاجة",
                            "التسجيل (" + ar(secs0) + " ثانية) مفيهوش صوت مسموع.\n" +
                            "قرّب الموبايل من بقك، اتأكد إن المايك مش متغطي، وابدأ تاني.")
                    }
                    return@Thread
                }
                val useTinyF = AsrTiny.available(this)
                val expArabic = ArrayList<String>()
                for (pa in tasmi3Pairs()) {
                    for (w in WordMatch.stripBasmala(WordMatch.words(data.ayahText(pa[0], pa[1])))) expArabic.add(w)
                }
                val heardRaw = if (useTinyF) AsrTiny.transcribeFile(this, f, expArabic)
                    else AsrLive.transcribeFile(this, f)
                val heard = WordMatch.words(heardRaw)
                val secs = ((f.length() - 44) / 32000).toInt()
                if (heard.isEmpty()) {
                    Log.i("mushaf", "[mushaf] tasmi3 status=empty correct=0 total=0 secs=" + secs)
                    msg = "مفيش كلام واضح في التسجيل (" + ar(secs) + " ثانية). " +
                        "اتأكد إنك قريب من المايك وإن إذن التسجيل مفتوح، وجرّب تاني."
                } else {
                    // التقييم على الصوتيات: مخرج الموديل أبجدية صوتية مش حروف عربية
                    val phW = ArrayList<String>()
                    for (pa in tasmi3Pairs()) phW.addAll(QuranPhonemes.wordsOf(pa[0], pa[1], pa[1]))
                    val usePh = !useTinyF && phW.isNotEmpty()
                    val allWords = ArrayList<String>()
                    val spans = ArrayList<IntArray>()
                    val disp = StringBuilder()
                    if (usePh) {
                        allWords.addAll(phW)
                        for (pa in tasmi3Pairs()) {
                            val txt = data.ayahText(pa[0], pa[1])
                            if (txt.isNotEmpty()) disp.append(txt).append("\n")
                        }
                    } else {
                        for (pa in tasmi3Pairs()) {
                            val txt = data.ayahText(pa[0], pa[1])
                            if (txt.isEmpty()) continue
                            for (w in WordMatch.stripBasmala(WordMatch.words(txt))) {
                                spans.add(intArrayOf(disp.length, disp.length + w.length))
                                disp.append(w).append(" ")
                                allWords.add(w)
                            }
                            disp.append("\n")
                        }
                    }
                    if (allWords.isEmpty()) {
                        msg = "مفيش نص للصفحة دي"
                    } else {
                        // 0 = مطابقة، 1 = مشكوك فيها (تشابه)، 2 = غلط/ناقصة
                        val st = WordMatch.alignStatus(allWords, heard)
                        val okW = ArrayList<String>()
                        val badW = ArrayList<String>()
                        val unsureW = ArrayList<String>()
                        for (i in allWords.indices) {
                            when (st[i]) {
                                0 -> okW.add(allWords[i])
                                1 -> unsureW.add(allWords[i])
                                else -> badW.add(allWords[i])
                            }
                        }
                        val n = badW.size
                        val ss = android.text.SpannableString(disp.toString())
                        for (i in if (usePh) 0 until 0 else allWords.indices) {
                            if (st[i] == 0) continue
                            ss.setSpan(android.text.style.ForegroundColorSpan(
                                if (st[i] == 1) Color.rgb(0xF2, 0xD0, 0x7A) else Color.rgb(0xB4, 0x4A, 0x2E)),
                                spans[i][0], spans[i][1], android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        if (okW.isEmpty()) {
                            Log.i("mushaf", "[mushaf] tasmi3 status=no-match ok=0 total=" +
                                allWords.size + " unsure=" + unsureW.size + " bad=" + badW.size)
                            runOnUiThread {
                                tasmi3Status?.text = "مسمعتش حاجة واضحة"
                                msgDialog("مسمعتش حاجة واضحة",
                                    "مفيش ولا كلمة اتطابقت مع الآيات (" + ar(secs) + " ثانية تسجيل).\n\n" +
                                    "جرّب: قرّب الموبايل، اتكلم بصوت أعلى شوية، وابدأ التسميع تاني.")
                            }
                            return@Thread
                        }
                        runOnUiThread {
                            tasmi3Status?.text = "كلمات صح: " + ar(okW.size) + " من " + ar(allWords.size)
                            showTasmi3Review(okW.size, allWords.size, unsureW, badW)
                            Log.i("mushaf", "[mushaf] tasmi3 status=compared ok=" + okW.size +
                                " bad=" + badW.size + " unsure=" + unsureW.size +
                                " total=" + allWords.size)
                            var dbg = 0
                            for (i in allWords.indices) {
                                if (dbg >= 8) break
                                val w = allWords[i]
                                val near = heard.minByOrNull { ww ->
                                    WordMatch.charCost(WordMatch.norm(w), WordMatch.norm(ww))
                                } ?: ""
                                val cost = if (near.isEmpty()) 9.9
                                    else WordMatch.charCost(WordMatch.norm(w), WordMatch.norm(near))
                                Log.i("mushaf", "[mushaf] tasmi3 word i=" + i + " st=" + st[i] +
                                    " exp=" + w + " near=" + near + " cost=" +
                                    String.format(Locale.US, "%.2f", cost))
                                dbg++
                            }
                        }
                        val head = "الصفحة " + ar(pg) + " — كلمات مطابقة: " + ar(allWords.size - n) +
                            " من " + ar(allWords.size) + " (تسجيل " + ar(secs) + " ثانية)\n"
                        val tail = if (n > 0)
                            "\n" + ar(n) + " كلمة مش متأكد منها (باللون). راجعها." else
                            "\nكل الكلمات مطابقة — ما شاء الله."
                        msg = head + tail
                        val full = android.text.SpannableStringBuilder()
                        full.append(msg).append("\n\n").append(ss)
                        runOnUiThread { tasmi3Result?.text = full }
                        return@Thread
                    }
                }
            } catch (t: Throwable) {
                Log.w("mushaf", "[mushaf] tasmi3 compare failed", t)
                msg = "مش قادر أكمّل التسميع على الصفحة دي. جرّب صفحة تانية، أو قولّي وحاول معاك."
            }
            val m = msg
            runOnUiThread { tasmi3Result?.text = m }
        }.start()
    }



    /** كشف الصفحة فوق شاشة التسميع (overlay) — بيتقفل بـ ✕ والتسميع بيفضل زي ما هو. */
    private fun showPagePeek() {
        val p = page
        if (p !in 1..PageStore.PAGE_COUNT) { toast("افتح صفحة من المصحف الأول"); return }
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.rgb(0x0B, 0x14, 0x18))
                setStroke(dp(1), Color.argb(0x66, 0xFF, 0xFF, 0xFF))
            }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "صفحة " + ar(p)
            setTextColor(tk.gold); textSize = 17f; typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Color.WHITE); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        })
        box.addView(head)
        val img = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        lastBmp?.let { img.setImageBitmap(it) }
        box.addView(img, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        store.load(p) { b, err ->
            if (b != null) runOnUiThread { img.setImageBitmap(b) }
            else Log.w("mushaf", "[mushaf] peek page failed p=" + p + " err=" + err)
        }
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.6f)
        dlg.show()
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight() - dp(40))
        Log.i("mushaf", "[mushaf] tasmi3 peek page=" + p)
    }

    /** مراجعة التسميع في شيت فوق الشاشة، بيتقفل بـ ✕. */
    private fun showTasmi3Review(ok: Int, total: Int, unsure: List<String>, bad: List<String>) {
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.rgb(0x0B, 0x14, 0x18))
                setStroke(dp(1), Color.argb(0x66, 0xFF, 0xFF, 0xFF))
            }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "مراجعة التسميع"
            setTextColor(tk.gold); textSize = 18f; typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(tk.textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        })
        box.addView(head)
        box.addView(TextView(this).apply {
            text = "كلمات صح: " + ar(ok) + " من " + ar(total)
            setTextColor(Color.WHITE); textSize = 16f; typeface = cairoBold
            setPadding(0, dp(6), 0, dp(6))
        })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun section(title: String, color: Int, list: List<String>) {
            body.addView(TextView(this).apply {
                text = title + " (" + ar(list.size) + ")"
                setTextColor(color); textSize = 15f; typeface = cairoBold
                setPadding(0, dp(10), 0, dp(2))
            })
            body.addView(TextView(this).apply {
                text = if (list.isEmpty()) "—" else list.joinToString(" ")
                setTextColor(Color.rgb(0xF2, 0xF7, 0xF8)); textSize = 16f; typeface = cairo
                setLineSpacing(dp(6).toFloat(), 1f)
                textDirection = View.TEXT_DIRECTION_RTL
            })
        }
        section("محتاجة مراجعة", Color.rgb(0xF2, 0xD0, 0x7A), unsure)
        section("متقالتش أو مختلفة", Color.rgb(0xFF, 0x8A, 0x7A), bad)
        val sc = android.widget.ScrollView(this).apply { addView(body) }
        box.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.5f)
        dlg.show()
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight() * 2 / 3)
        Log.i("mushaf", "[mushaf] tasmi3 review sheet ok=" + ok + " unsure=" + unsure.size +
            " bad=" + bad.size)
    }

    /** صندوق نتيجة التسميع: اللي سمعه التطبيق + كلمات صح/غلط/مشكوك فيها. */
    private fun fillTasmi3Box(heard: String, ok: List<String>, bad: List<String>,
                              unsure: List<String>, total: Int) {
        val box = tasmi3Box ?: return
        box.visibility = View.VISIBLE
        box.removeAllViews()
        fun section(title: String, color: Int, body: String) {
            box.addView(TextView(this).apply {
                text = title
                setTextColor(color)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(8), 0, dp(2))
            })
            box.addView(TextView(this).apply {
                text = body
                setTextColor(Color.rgb(0xE6, 0xEC, 0xF0))
                textSize = 14f
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(0, 0, 0, dp(2))
            })
        }
        section("اللي سمعه التطبيق", Color.rgb(0xC0, 0xD0, 0xD0),
            if (heard.isBlank()) "—" else heard)
        section("كلمات صح: " + ar(ok.size) + " من " + ar(total), Color.rgb(0x4F, 0xD8, 0xC4),
            if (ok.isEmpty()) "—" else ok.joinToString(" "))
        section("كلمات غلط: " + ar(bad.size), Color.rgb(0xF2, 0x79, 0x6B),
            if (bad.isEmpty()) "—" else bad.joinToString(" "))
        section("مشكوك فيها: " + ar(unsure.size), Color.rgb(0xF2, 0xD0, 0x7A),
            if (unsure.isEmpty()) "—" else unsure.joinToString(" "))
        Log.i("mushaf", "[mushaf] tasmi3 box ok=" + ok.size + " bad=" + bad.size +
            " unsure=" + unsure.size + " total=" + total)
    }

    /** سماع الآية الحالية بصوت الشيخ المختار، بعدد مرات التكرار. */
    private fun playTasmi3Ayah() {
        try {
            if (audio == null) audio = AyaAudio(this)
            val seg = tasmi3Segs.firstOrNull()
            val su = seg?.get(0) ?: tasmi3Surah
            val ay = seg?.get(1) ?: tasmi3From
            val glob = globalAyah(su, ay)
            var left = tasmi3Repeat
            tasmi3Playing = true
            fun once() {
                if (left <= 0 || !tasmi3Playing) { tasmi3Playing = false; return }
                left--
                audio?.play(tasmi3Reciter, su, ay, glob, onEnd = {
                    Log.i("mushaf", "[mushaf] tasmi3 hear end left=" + left)
                    rootHost.post { once() }
                }, onError = { m ->
                    tasmi3Playing = false
                    Log.w("mushaf", "[mushaf] tasmi3 hear error " + m)
                    toast("مش قادر أشغّل التلاوة: " + m)
                })
            }
            once()
            Log.i("mushaf", "[mushaf] tasmi3 hear start su=" + su + " ay=" + ay +
                " reciter=" + tasmi3Reciter + " repeat=" + tasmi3Repeat)
        } catch (t: Throwable) { tasmi3Playing = false; Log.w("mushaf", "[mushaf] tasmi3 hear failed", t) }
    }

    private fun closeTasmi3() {
        stopRecording()
        val v = tasmi3
        tasmi3 = null
        if (v != null) fadeOutRemove(v)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            Log.i("mushaf", "[mushaf] tasmi3 mic granted=" + granted)
            if (granted) {
                startRecording()
            } else {
                // أندرويد ١١+: بعد رفضين مفيش dialog تاني — لازم إعدادات التطبيق
                val hard = !shouldShowRequestPermissionRationale(
                    android.Manifest.permission.RECORD_AUDIO)
                Log.i("mushaf", "[mushaf] tasmi3 status=mic_denied hard=" + hard)
                tasmi3Status?.text = if (hard)
                    "المايك مرفوض نهائيًا — افتح إعدادات التطبيق ← الصلاحيات ← الميكروفون واسمح"
                else
                    "المايك مرفوض — التسميع محتاج إذن المايك"
                if (hard) {
                    try {
                        val it2 = android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + packageName))
                        startActivity(it2)
                        Log.i("mushaf", "[mushaf] tasmi3 opened app settings for mic")
                    } catch (t: Throwable) { Log.w("mushaf", "[mushaf] settings open failed", t) }
                }
            }
        }
        if (requestCode == 8 && grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Notices.check(this)
        }
    }

    /** تصنيف السور: 1 = مكية، 0 = مدنية (٨٦ مكية / ٢٨ مدنية). */
    private val MAKKI = intArrayOf(1, 0, 0, 0, 0, 1, 1, 0, 0, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 1, 1, 1, 1, 1, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 1)

    /**
     * فهرس السور بالتصميم المعتمد: هيدر + بحث + عدّاد + صفوف (رقم/اسم/مكية-مدنية/صفحة) + تبويبات.
     */
    private val JUZ_ORD = arrayOf(
        "الأول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر",
        "الحادي عشر", "الثاني عشر", "الثالث عشر", "الرابع عشر", "الخامس عشر", "السادس عشر", "السابع عشر",
        "الثامن عشر", "التاسع عشر", "العشرون", "الحادي والعشرون", "الثاني والعشرون", "الثالث والعشرون",
        "الرابع والعشرون", "الخامس والعشرون", "السادس والعشرون", "السابع والعشرون", "الثامن والعشرون",
        "التاسع والعشرون", "الثلاثون")

    /** صفوف فهرس الجزء بنفس شكل صفوف فهرس السور: نفس الكومبوننت ونفس البيانات */
    private fun juzRows(): List<SurahInfo> {
        val out = ArrayList<SurahInfo>()
        for (j in 1..30) out.add(SurahInfo(j, "الجزء " + JUZ_ORD[j - 1], JUZ_PAGES[j - 1], 0))
        return out
    }

    private fun juzSubText(j: Int): String {
        val from = JUZ_PAGES[j - 1]
        val to = if (j < 30) JUZ_PAGES[j] - 1 else PageStore.PAGE_COUNT
        return "من صفحة " + ar(from) + " إلى صفحة " + ar(to)
    }

    private fun surahIndex(initialQuery: String = "", juzMode: Boolean = false) {
        try { hideStatus() } catch (t: Throwable) { }
        val list = if (juzMode) juzRows() else data.surahList()
        if (list.isEmpty()) { toast("فهرس السور مش متحمّل"); return }
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tk.bg1)
        }

        // ---- الهيدر ----
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(tk.surface)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        head.addView(TextView(this).apply {
            text = if (juzMode) "فهرس الأجزاء" else "فهرس السور"
            setTextColor(tk.textPrimary)
            textSize = 20f
            typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"
            setTextColor(tk.textSecondary)
            textSize = 20f
            setPadding(dp(10), 0, dp(10), 0)
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // ---- تبويبا الفهرس: «السور» / «الأجزاء» — فوق، شكل تبويب واضح ----
        val tabNames = arrayOf("السور", "الأجزاء")
        val gc = tk.gold
        val goldTint = Color.argb(0x26, Color.red(gc), Color.green(gc), Color.blue(gc))
        val tabsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(tk.surface2)
                setStroke(dp(1), tk.stroke)
            }
        }
        for (i in tabNames.indices) {
            val on = if (juzMode) i == 1 else i == 0
            val t = TextView(this).apply {
                text = tabNames[i]
                setTextColor(if (on) gc else tk.textSecondary)
                textSize = 14.5f
                typeface = cairoBold
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                isClickable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    if (on) { setColor(goldTint); setStroke(dp(1), gc) } else { setColor(Color.TRANSPARENT) }
                }
                setOnClickListener {
                    Log.i("mushaf", "[mushaf] surah index tab=" + tabNames[i])
                    dlg.dismiss()
                    when (tabNames[i]) {
                        "الأجزاء" -> surahIndex("", true)
                        else -> surahIndex("", false)
                    }
                }
            }
            tabsBar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        root.addView(tabsBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(12), dp(16), 0)
        })

        // ---- البحث ----
        val search = android.widget.EditText(this).apply {
            hint = if (juzMode) "اكتب رقم الجزء أو اسمه" else "اكتب اسم السورة أو رقمها أو مكية/مدنية"
            setHintTextColor(tk.textSecondary)
            setTextColor(tk.textPrimary)
            textSize = 15f
            typeface = cairo
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setSingleLine(true)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(tk.surface2)
                setStroke(dp(1), tk.stroke)
            }
        }
        root.addView(search, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(12), dp(16), dp(8))
        })

        // ---- العدّاد ----
        val counter = TextView(this).apply {
            text = ar(list.size) + (if (juzMode) " جزء" else " سورة")
            setTextColor(tk.textPrimary)
            textSize = 13f
            typeface = cairoBold
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.END
            setPadding(dp(20), dp(2), dp(20), dp(6))
        }
        root.addView(counter, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---- القائمة: ListView حقيقي بيعيد استخدام صف واحد ----
        // ١١٤ صف مبنيين مرة واحدة كانوا ١٠.٧ ثانية. ListView بيبني الظاهر بس وبيعيد استخدامه.
        val hitsIdx = ArrayList<Int>()
        val curSurah = if (juzMode) (JUZ_PAGES.indexOfLast { it <= page } + 1) else (data.segsOf(page).firstOrNull()?.surah ?: 0)
        Log.i("mushaf", "[mushaf] surah index current=" + curSurah + " page=" + page)
        val lv = android.widget.ListView(this).apply {
            divider = null
            dividerHeight = 0
            setBackgroundColor(tk.bg1)
            isFastScrollEnabled = true
            setPadding(0, 0, 0, dp(6))
            clipToPadding = false
        }
        // خلفيات متكاشة: واحدة للدايرة، واحدة للشارة، بدل ٢٢٨ drawable
        val circleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(tk.surface2)
            setStroke(dp(1), tk.stroke)
        }
        val badgeBg = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(tk.surface2)
            setStroke(dp(1), tk.stroke)
        }
        val selBg = GradientDrawable().apply { setColor(tk.surface2) }
        val dividerColor = tk.stroke

        val ad = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = hitsIdx.size
            override fun getItem(position: Int): Any = hitsIdx[position]
            override fun getItemId(position: Int): Long = hitsIdx[position].toLong()
            override fun getView(position: Int, convert: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val row: LinearLayout
                val num: TextView
                val name: TextView
                val subTv: TextView
                val badge: TextView
                if (convert == null) {
                    row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutDirection = View.LAYOUT_DIRECTION_RTL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                    }
                    num = TextView(this@MainActivity).apply {
                        textSize = 14f
                        typeface = cairoBold
                        gravity = Gravity.CENTER
                        setTextColor(tk.textPrimary)
                    }
                    row.addView(num, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) })
                    val texts = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                    }
                    name = TextView(this@MainActivity).apply {
                        textSize = 19f
                        typeface = cairoBold
                        setTextColor(tk.textPrimary)
                        textDirection = View.TEXT_DIRECTION_RTL
                        gravity = Gravity.CENTER
                    }
                    subTv = TextView(this@MainActivity).apply {
                        textSize = 11.5f
                        setTextColor(tk.textSecondary)
                        textDirection = View.TEXT_DIRECTION_RTL
                        gravity = Gravity.CENTER
                    }
                    texts.addView(name)
                    texts.addView(subTv)
                    row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    badge = TextView(this@MainActivity).apply {
                        textSize = 12f
                        gravity = Gravity.CENTER
                        setTextColor(tk.textPrimary)
                        setPadding(dp(10), dp(5), dp(10), dp(5))
                    }
                    row.addView(badge)
                    row.tag = arrayOf(num, name, subTv, badge)
                } else {
                    row = convert as LinearLayout
                    @Suppress("UNCHECKED_CAST")
                    val t = row.tag as Array<TextView>
                    num = t[0]; name = t[1]; subTv = t[2]; badge = t[3]
                }
                val i = hitsIdx[position]
                val s = list[i]
                val makki = !juzMode && i < MAKKI.size && MAKKI[i] == 1
                val kind = if (makki) "مكية" else "مدنية"
                num.text = ar(s.n)
                num.background = circleBg
                name.text = s.name
                subTv.text = if (juzMode) juzSubText(s.n) else kind + " وعدد آياتها " + ar(s.ayat)
                badge.text = "صفحة " + ar(s.page)
                badge.background = badgeBg
                // تشخيص: اللي الصف بيقراه فعلًا من الـJSON (أول ٣ صفوف)
                if (position < 3) Log.i("mushaf", "[mushaf] surah index bind pos=" + position +
                    " n=" + s.n + " jsonPage=" + s.page + " badge=" + badge.text)
                row.background = if (s.n == curSurah) selBg else null
                name.setTextColor(if (s.n == curSurah) tk.gold else tk.textPrimary)
                row.setOnClickListener {
                    Log.i("mushaf", "[mushaf] surah index pick=" + s.n + " page=" + s.page)
                    dlg.dismiss()
                    show(s.page)
                }
                return row
            }
        }
        lv.adapter = ad
        root.addView(lv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun buildRows(q: String) {
            val tStart = System.currentTimeMillis()
            val query = q.trim()
            hitsIdx.clear()
            for (i in list.indices) {
                val s = list[i]
                val makki = !juzMode && i < MAKKI.size && MAKKI[i] == 1
                val kind = if (makki) "مكية" else "مدنية"
                val sub = if (juzMode) juzSubText(s.n) else kind + " وعدد آياتها " + ar(s.ayat)
                val hay = s.name + " " + ar(s.n) + " " + s.n + " " + kind + " " + sub
                if (query.isNotEmpty() && !hay.contains(query)) continue
                hitsIdx.add(i)
            }
            counter.text = ar(hitsIdx.size) + (if (juzMode) " جزء" else " سورة")
            ad.notifyDataSetChanged()
            lv.setSelection(0)
            Log.i("mushaf", "[mushaf] surah index built rows=" + hitsIdx.size +
                " ms=" + (System.currentTimeMillis() - tStart))
        }
        buildRows("")
        // نفتح الفهرس على السورة اللي المستخدم واقف فيها
        if (curSurah > 0) {
            val at = hitsIdx.indexOfFirst { list[it].n == curSurah }
            if (at > 0) lv.post { lv.setSelection(Math.max(0, at - 1)) }
            Log.i("mushaf", "[mushaf] surah index scroll to=" + at + " cur=" + curSurah)
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) { buildRows(e?.toString() ?: "") }
            override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) { }
            override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) { }
        })
        // حالة اختبار: البحث بنص محقون (الفيريفاير مش بيكتب عربي بـadb)
        // لازم بعد ما الـTextWatcher يتسجل، وإلا النص بيتحط من غير فلترة
        if (initialQuery.isNotEmpty()) {
            Log.i("mushaf", "[mushaf] surah index initial q=" + initialQuery)
            search.setText(initialQuery)
            search.post {
                if (hitsIdx.size == list.size) {
                    Log.i("mushaf", "[mushaf] surah index initial fallback q=" + initialQuery)
                    buildRows(initialQuery)
                }
            }
        }


        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.45f)
        dlg.show()
        dlg.window?.setGravity(Gravity.TOP)
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight())
        lastShotDialog = dlg
        Log.i("mushaf", "[mushaf] surah index open mode=" + (if (juzMode) "juz" else "surah") + " n=" + list.size +
            " visibleH=" + visibleHeight() + " makki=" + MAKKI.count { it == 1 })
    }

    private fun openSearch(prefill: String?) {
        closePanel()
        searchDone = false
        searchFirstClick = null
        val goldC = if (Theme.light) Color.rgb(0x8A, 0x68, 0x1C) else goldInk
        val tk0 = Palette.tokens(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // معتمة: نص المصحف اللي وراها مايتلخبطش مع النتايج
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(tk0.surface)
                setStroke(dp(1), tk0.stroke)
            }
            clipToOutline = true
            clipChildren = true
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        header.addView(TextView(this).apply {
            text = "بحث في القرآن"
            setTextColor(goldC); textSize = 17f; typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "✕"; setTextColor(ink); textSize = 18f
            setPadding(dp(14), dp(2), dp(4), dp(6))
            setOnClickListener { hideIme(); closePanel() }
        })
        val input = EditText(this).apply {
            hint = "اكتب كلمة…"
            setHintTextColor(Color.rgb(0xC2, 0xCE, 0xDA))
            setTextColor(Color.WHITE)
            textSize = 19f; typeface = cairoBold
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            setPadding(dp(16), 0, dp(16), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.rgb(0x0A, 0x11, 0x1F))
                setStroke(dp(2), Color.rgb(0x4F, 0xD8, 0xC4))
            }
        }
        val count = TextView(this).apply {
            setTextColor(inkSoft); textSize = 14f; typeface = cairo
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this).apply {
            addView(list)
            // مساحة سفلية = ارتفاع الشريط السفلي، عشان آخر نتيجة ماتدخلش تحته
            clipToPadding = false
            setPadding(0, 0, 0, dp(74))
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_MOVE) hideIme()
                false
            }
        }
        card.addView(header)
        card.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
            topMargin = dp(8)
        })
        card.addView(count)
        card.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val cardLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            gravity = Gravity.BOTTOM
            topMargin = dp(10)
            bottomMargin = dp(66)
        }
        rootHost.addView(card, cardLp)
        animIn(card); wirePress(card)
        panelView = card
        // الحافة السفلية للنافذة = أعلى الشريط السفلي الحقيقي (مقاس مش تخمين) أو أعلى الكيبورد لو أعلى منه،
        // عشان آخر نتيجة تفضل ظاهرة كلها لما نوصل آخر القايمة.
        val fit = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            try {
                val rl = IntArray(2); rootHost.getLocationOnScreen(rl)
                val rootBottom = rl[1] + rootHost.height
                var barMargin = dp(66)
                if (bottomBar.height > 0) {
                    val bl = IntArray(2); bottomBar.getLocationOnScreen(bl)
                    barMargin = Math.max(0, rootBottom - bl[1]) + dp(8)
                }
                val vis = android.graphics.Rect(); rootHost.getWindowVisibleDisplayFrame(vis)
                val kb = Math.max(0, rootBottom - vis.bottom)
                // ما نسيبش الكارت يتلخّص لسطر واحد: أقصى هامش سفلي = نص الشاشة
                val cap = Math.max(barMargin, rootBottom / 2)
                val want = Math.min(cap, Math.max(barMargin, if (kb > 0) kb + dp(8) else 0))
                // مفيش كتابة؟ اللوحة على قد الخانة. فيه نتايج؟ تاخد باقي الشاشة
                val h = if (input.text.isNullOrBlank()) ViewGroup.LayoutParams.WRAP_CONTENT
                        else ViewGroup.LayoutParams.MATCH_PARENT
                if (cardLp.height != h) {
                    cardLp.height = h
                    card.layoutParams = cardLp
                }
                if (cardLp.bottomMargin != want) {
                    cardLp.bottomMargin = want
                    card.layoutParams = cardLp
                    Log.i("mushaf", "[mushaf] search panel bottomMargin=" + want + " bar=" + barMargin + " kb=" + kb +
                        " rootBottom=" + rootBottom)
                }
            } catch (t: Throwable) { }
        }
        rootHost.viewTreeObserver.addOnGlobalLayoutListener(fit)
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { }
            override fun onViewDetachedFromWindow(v: View) {
                try { rootHost.viewTreeObserver.removeOnGlobalLayoutListener(fit) } catch (t: Throwable) { }
            }
        })
        rootHost.post { fit.onGlobalLayout() }
        var seq = 0
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var pending: Runnable? = null

        fun render(q: String, hits: List<Int>, total: Int) {
            list.removeAllViews()
            val idx = searchIndex ?: return
            val qn = normSearch(q)
            count.text = if (total == 0) "مفيش نتايج لـ «" + q + "»"
                else ar(total) + " نتيجة"
            var first = true
            val batch = 50
            var shownN = 0
            var moreBtn: TextView? = null
            fun addRow(i: Int) {
                val (sn, an, ayRaw) = idx[i]
                // علامة نهاية الآية (۝ + الرقم) بتتشال من العرض بس — مش من الملف.
                // ساعات بتترسم دايرة بتدخل جوّه الكلمة فتبوّظ شكلها، والرقم مكتوب فوق الكارت أصلاً.
                val ayText = stripAyahMark(ayRaw)
                val pg = data.pageOfAyah(sn, an) ?: return
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = glassSurface(13, 0xA8)
                    setPadding(dp(14), dp(10), dp(14), dp(12))
                    isClickable = true
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                }
                val top = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                }
                top.addView(TextView(this).apply {
                    text = "سورة " + data.surahName(sn) + "  ·  آية " + ar(an)
                    setTextColor(goldC); textSize = 15f; typeface = cairoBold
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                top.addView(TextView(this).apply {
                    text = "ص " + ar(pg)
                    setTextColor(inkSoft); textSize = 14f; typeface = cairo
                })
                row.addView(top)
                // تظليل الكلمة: نربط مواقع النص المطبّع بالنص الأصلي
                val sp = android.text.SpannableString(ayText)
                val keep = BooleanArray(ayText.length) { normSearch(ayText.substring(it, it + 1)).isNotEmpty() }
                val pos = ArrayList<Int>()
                for (k in ayText.indices) if (keep[k]) pos.add(k)
                val nt = normSearch(ayText)
                var from = nt.indexOf(qn)
                var lastEnd = 0
                while (from >= 0 && qn.isNotEmpty() && from + qn.length <= pos.size) {
                    // نلوّن الكلمة كاملة (من مسافة لمسافة) بالذهبي بس: من غير خلفية، ومن غير
                    // قطع جوه كلمة، عشان التشكيل يفضل متصل بحروفه والكلمة تتشكّل صح.
                    var a0 = pos[from]
                    var b0 = pos[from + qn.length - 1] + 1
                    while (a0 > 0 && ayText[a0 - 1] != ' ') a0--
                    while (b0 < ayText.length && ayText[b0] != ' ') b0++
                    if (a0 >= lastEnd) {
                        // لون بس، من غير خلفية ولا بولد: أي span تقيل جوه الكلمة بيقطع
                        // اتصال الحروف والتشكيل. الذهبي الفاتح واضح كفاية على الكحلي.
                        // خلفية ذهبية شبه شفافة والنص يفضل فاتح — تباين أقوى من لون نص غامق
                        sp.setSpan(android.text.style.BackgroundColorSpan(
                            Color.argb(0xB8, 0xF5, 0xCF, 0x5B)), a0, b0,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        lastEnd = b0
                    }
                    from = nt.indexOf(qn, from + qn.length)
                }
                row.addView(TextView(this).apply {
                    setText(sp)
                    // نفس خط كارت الآية (AmiriQuran) — KFGQPC بيرسم U+06ED/U+06DF
                    // دواير منقوطة فاضية جوه الكلام
                    setTextColor(Color.rgb(0xF4, 0xF8, 0xFF)); textSize = 23f; typeface = searchFace ?: quranFace
                    setLineSpacing(dp(6).toFloat(), 1.08f)
                    textDirection = View.TEXT_DIRECTION_RTL
                    setPadding(0, dp(6), 0, 0)
                })
                val go = {
                    hideIme()
                    Log.i("mushaf", "[mushaf] search open surah=" + sn + " ayah=" + an + " page=" + pg)
                    closePanel()
                    hlPage = pg; hlSurah = sn; hlAyah = an
                    show(pg)
                    // البحث بيفتح صفحة المصحف نفسها (مش كروت التفسير)
                    Unit
                }
                row.setOnClickListener { go() }
                if (first) { searchFirstClick = go; first = false }
                list.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                })
            }
            fun addBatch() {
                moreBtn?.let { list.removeView(it) }
                moreBtn = null
                val end = Math.min(hits.size, shownN + batch)
                val startChild = list.childCount
                while (shownN < end) { addRow(hits[shownN]); shownN++ }
                for (k in startChild until list.childCount) wirePress(list.getChildAt(k))
                if (shownN < hits.size) {
                    val left = hits.size - shownN
                    val btn = TextView(this).apply {
                        text = "عرض " + ar(Math.min(batch, left)) + " نتيجة تانية (" + ar(left) + " متبقي)"
                        setTextColor(goldC); textSize = 15f; typeface = cairoBold
                        gravity = Gravity.CENTER
                        background = glassSurface(13, 0xA8)
                        isClickable = true
                        setOnClickListener { addBatch() }
                    }
                    moreBtn = btn
                    list.addView(btn, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { bottomMargin = dp(6) })
                }
            }
            addBatch()
            searchDone = true
        }

        fun runSearch(q: String) {
            val my = ++seq
            val qn = normSearch(q.trim())
            if (qn.length < 2) {
                list.removeAllViews()
                count.text = if (q.isBlank()) "" else "اكتب حرفين على الأقل"
                clearSearchHighlight()
                return
            }
            Thread {
                try {
                    val hits = searchAyahHits(q.trim())
                    val total = hits.size
                    val mode = lastSearchMode
                    Log.i("mushaf", "[mushaf] search q=" + q + " mode=" + mode +
                        " total=" + total + " shown=" + hits.size)
                    runOnUiThread { if (my == seq && panelView === card) render(q.trim(), hits, total) }
                } catch (t: Throwable) {
                    Log.w("mushaf", "[mushaf] search failed", t)
                }
            }.start()
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(e: android.text.Editable?) {
                pending?.let { h.removeCallbacks(it) }
                val q = e?.toString() ?: ""
                val r = Runnable { runSearch(q) }
                pending = r
                h.postDelayed(r, 250)
            }
        })
        if (prefill != null) input.setText(prefill)
        else input.postDelayed({
            input.requestFocus()
            try {
                (getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager)
                    .showSoftInput(input, 0)
            } catch (t: Throwable) { }
        }, 250)
    }

    private fun hideIme() {
        try {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(rootHost.windowToken, 0)
        } catch (t: Throwable) { }
    }


    // ======================= شاشة التفسير والإعراب: كارت لكل آية (نسخة أ) =======================
    /** دمج لونين بنسبة — لتظليل خفيف من غير ما نغيّر هوية الكارت. */
    private fun fixPunctText(t: String): String =
        t.replace(',', '،').replace(';', '؛').replace('?', '؟')

    private fun blend(a: Int, b: Int, f: Float): Int {
        val ff = f.coerceIn(0f, 1f)
        val ar = ((a shr 16 and 0xFF) * (1 - ff) + (b shr 16 and 0xFF) * ff).toInt()
        val ag = ((a shr 8 and 0xFF) * (1 - ff) + (b shr 8 and 0xFF) * ff).toInt()
        val ab = ((a and 0xFF) * (1 - ff) + (b and 0xFF) * ff).toInt()
        return android.graphics.Color.argb(0xFF, ar, ag, ab)
    }

    /** يظلّل الكلمة المبحوث عنها جوه نص الآية (كل التطابقات) بخلفية خفيفة. */
    /** يشيل علامة نهاية الآية (۝ / ۞) والأرقام اللي بعدها من النص المعروض. */
    private fun stripAyahMark(t: String): String {
        if (t.indexOf('\u06DD') < 0 && t.indexOf('\u06DE') < 0) return t.trim()
        val sb = StringBuilder(t.length)
        var i = 0
        while (i < t.length) {
            val c = t[i]
            if (c == '\u06DD' || c == '\u06DE') {
                i++
                while (i < t.length) {
                    val d = t[i]
                    if (d in '\u0660'..'\u0669' || d in '0'..'9' || d in '\u06F0'..'\u06F9' || d == ' ' || d == '\u00A0') i++ else break
                }
                continue
            }
            sb.append(c); i++
        }
        return sb.toString().trim()
    }

    private fun markQuery(sp: android.text.SpannableString, ayText: String, q: String) {
        val qn = normSearch(q)
        if (qn.isEmpty() || ayText.isEmpty()) return
        val keep = BooleanArray(ayText.length) { normSearch(ayText.substring(it, it + 1)).isNotEmpty() }
        val pos = ArrayList<Int>()
        for (k in ayText.indices) if (keep[k]) pos.add(k)
        val nt = normSearch(ayText)
        var from = nt.indexOf(qn)
        while (from >= 0 && from + qn.length <= pos.size) {
            var a0 = pos[from]
            var b0 = pos[from + qn.length - 1] + 1
            while (a0 > 0 && ayText[a0 - 1] != ' ') a0--
            while (b0 < ayText.length && ayText[b0] != ' ') b0++
            sp.setSpan(android.text.style.BackgroundColorSpan(android.graphics.Color.argb(0x4D, 0xF2, 0xD0, 0x7A)),
                a0, b0, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            from = nt.indexOf(qn, from + qn.length)
        }
    }

    /**
     * التفسير والإعراب كقايمة كروت: كل كارت آية واحدة ومعاها تفسيرها وإعرابها.
     * focusSurah/focusAyah + highlightQuery: تفتح على آية معيّنة وتظلّل الكلمة المبحوث عنها.
     */
    private fun openAyahCards(pageOverride: Int = -1, focusSurah: Int = -1, focusAyah: Int = -1,
                              highlightQuery: String = "", mode: Int = 0) {
        val p = if (pageOverride in 1..PageStore.PAGE_COUNT) pageOverride else page
        if (p !in 1..PageStore.PAGE_COUNT || data.segsOf(p).isEmpty()) {
            toast("التفسير والإعراب للمصحف بس — افتح صفحة من المصحف الأول")
            return
        }
        try { hideStatus() } catch (t: Throwable) { }
        closePanel()
        val tStart = System.currentTimeMillis()
        val tk = Palette.tokens(this)
        val tealC = tk.teal
        val dlg = android.app.Dialog(this)
        val segs = data.segsOf(p)
        val all = ArrayList<IntArray>()
        for (sg in segs) for (a in sg.from..sg.to) all.add(intArrayOf(sg.surah, a))
        // لو الصفحة مالهاش مقاطع في الخريطة والآية محددة: نعرض الآية المطلوبة بدل «٠ آية»
        if (all.isEmpty() && focusSurah > 0 && focusAyah > 0) {
            all.add(intArrayOf(focusSurah, focusAyah))
            Log.w("mushaf", "[mushaf] cards empty segs page=" + p + " fallback=" + focusSurah + ":" + focusAyah)
        }
        val rows = ArrayList<IntArray>(all)
        var hlOn = highlightQuery.isNotEmpty() && focusSurah > 0
        Log.i("mushaf", "[mushaf] cards open page=" + p + " mode=" + mode + " rows=" + all.size +
            " focus=" + focusSurah + ":" + focusAyah + " q=" + highlightQuery)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tk.bg1)
        }

        // ---- الهيدر ----
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(tk.surface)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titles.addView(TextView(this).apply {
            text = if (mode == 1) "الإعراب" else "التفسير"
            setTextColor(tk.textPrimary); textSize = 20f; typeface = cairoBold
            textDirection = View.TEXT_DIRECTION_RTL
        })
        val names = segs.map { data.surahName(it.surah) }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")
        titles.addView(TextView(this).apply {
            text = (if (names.isEmpty()) "" else names + " · ") + "صفحة " + ar(p)
            setTextColor(tk.textSecondary); textSize = 12f; typeface = cairo
            textDirection = View.TEXT_DIRECTION_RTL
        })
        head.addView(titles)
        head.addView(TextView(this).apply {
            text = "✕"
            setTextColor(tk.textSecondary)
            textSize = 20f
            setPadding(dp(10), 0, dp(10), 0)
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---- جراب البحث ----
        val search = android.widget.EditText(this).apply {
            hint = "ابحث في الصفحة…"
            setHintTextColor(tk.textSecondary)
            setTextColor(tk.textPrimary)
            textSize = 15f
            typeface = cairo
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setSingleLine(true)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(tk.surface2)
                setStroke(dp(1), tk.stroke)
            }
        }
        root.addView(search, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(12), dp(16), dp(8))
        })

        // ---- العدّاد ----
        val counter = TextView(this).apply {
            text = ar(rows.size) + " آية"
            setTextColor(tk.textPrimary)
            textSize = 13f
            typeface = cairoBold
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.END
            setPadding(dp(20), dp(2), dp(20), dp(6))
        }
        root.addView(counter, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        fun labelRow(t: String, c: Int): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(6))
            }
            row.addView(View(this).apply { setBackgroundColor(c) },
                LinearLayout.LayoutParams(dp(3), dp(12)).apply { marginEnd = dp(6) })
            row.addView(TextView(this).apply {
                text = t; setTextColor(c); textSize = 12f; typeface = cairoBold
                textDirection = View.TEXT_DIRECTION_RTL
            })
            return row
        }

        fun cardFor(sn: Int, an: Int): View {
            val hl = hlOn && sn == focusSurah && an == focusAyah
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(if (hl) blend(tk.surface, tk.gold, 0.14f) else tk.surface)
                    setStroke(dp(1), if (hl) tk.gold else tk.stroke)
                }
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(TextView(this).apply {
                text = ar(an)
                setTextColor(tk.textPrimary)
                textSize = 14f
                typeface = cairoBold
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(tk.surface2)
                    setStroke(dp(1), tk.stroke)
                }
            }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) })
            val meta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            meta.addView(TextView(this).apply {
                text = data.surahName(sn)
                setTextColor(tk.gold); textSize = 13f; typeface = cairoBold
                textDirection = View.TEXT_DIRECTION_RTL
            })
            meta.addView(TextView(this).apply {
                text = "الآية " + ar(an)
                setTextColor(tk.textSecondary); textSize = 11f; typeface = cairo
                textDirection = View.TEXT_DIRECTION_RTL
            })
            top.addView(meta)
            top.addView(TextView(this).apply {
                text = "صفحة " + ar(p)
                setTextColor(tk.textPrimary)
                textSize = 11f
                typeface = cairo
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(tk.surface2)
                    setStroke(dp(1), tk.stroke)
                }
            })
            card.addView(top)

            // نص الآية بخط المصحف
            val ayText = data.ayahText(sn, an)
            val sp = android.text.SpannableString(ayText)
            if (hl) markQuery(sp, ayText, highlightQuery)
            card.addView(TextView(this).apply {
                setText(sp)
                setTextColor(tk.textPrimary)
                textSize = 22f
                // AmiriQuran: عنده جليفات حقيقية لـU+06ED وU+06DF (KFGQPC بيرسمهم placeholder)
                typeface = quranFace
                textDirection = View.TEXT_DIRECTION_RTL
                gravity = Gravity.CENTER
                setLineSpacing(dp(6).toFloat(), 1.12f)
                setPadding(dp(2), dp(10), dp(2), dp(12))
            })

            card.addView(View(this).apply { setBackgroundColor(tk.stroke) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    topMargin = dp(2); bottomMargin = dp(4)
                })

            if (mode == 0) {
                // التفسير
                card.addView(labelRow("التفسير", tk.gold))
                var taf = data.tafsirText(sn, an)
                if (taf.isEmpty() && an == 1) taf = data.surahIntro(sn)
                card.addView(TextView(this).apply {
                    val missing = taf.isEmpty() || taf == "غير متاح"
                    text = fixPunctText(if (missing) "غير متاح" else taf)
                    setTextColor(if (missing) tk.textSecondary else tk.textPrimary)
                    textSize = 15f
                    typeface = cairo
                    textDirection = View.TEXT_DIRECTION_RTL
                    setLineSpacing(dp(4).toFloat(), 1f)
                    setPadding(dp(2), 0, dp(2), dp(2))
                })
            } else {
                // الإعراب جوه صندوق بلمسة تركواز
                card.addView(labelRow("الإعراب", tealC))
                val irabBox = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(blend(tk.bg1, tealC, 0.07f))
                    }
                }
                val irb = data.irabText(sn, an)
                irabBox.addView(TextView(this).apply {
                    val missing = irb.isEmpty() || irb == "غير متاح"
                    text = fixPunctText(if (missing) "غير متاح" else irb)
                    setTextColor(if (missing) tk.textSecondary else tk.textPrimary)
                    textSize = 15f
                    typeface = cairo
                    textDirection = View.TEXT_DIRECTION_RTL
                    setLineSpacing(dp(4).toFloat(), 1f)
                })
                card.addView(irabBox)
            }
            return card
        }

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val lv = android.widget.ListView(this).apply {
            divider = null
            dividerHeight = 0
            setBackgroundColor(tk.bg1)
            isFastScrollEnabled = true
            clipToPadding = false
            setPadding(0, 0, 0, dp(8))
        }
        val ad = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = rows.size
            override fun getItem(position: Int): Any = rows[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convert: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val r = rows[position]
                val v = cardFor(r[0], r[1])
                return v
            }
        }
        lv.adapter = ad
        root.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun rebuild(q: String) {
            val query = q.trim()
            val qn = normSearch(query)
            rows.clear()
            if (qn.isEmpty()) {
                rows.addAll(all)
            } else {
                for (r in all) {
                    val extra = if (mode == 0) data.tafsirText(r[0], r[1]) else data.irabText(r[0], r[1])
                    val hay = normSearch(data.ayahText(r[0], r[1]) + " " + extra)
                    if (hay.contains(qn)) rows.add(r)
                }
            }
            counter.text = if (qn.isEmpty()) ar(rows.size) + " آية" else ar(rows.size) + " نتيجة"
            ad.notifyDataSetChanged()
            Log.i("mushaf", "[mushaf] cards filter q=" + query + " rows=" + rows.size +
                " ms=" + (System.currentTimeMillis() - tStart))
        }

        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(e: android.text.Editable?) { rebuild(e?.toString() ?: "") }
        })

        // أول لمسة في الشاشة تطفّي التظليل
        root.setOnTouchListener { _, ev ->
            if (hlOn && ev.actionMasked == MotionEvent.ACTION_DOWN) {
                hlOn = false
                ad.notifyDataSetChanged()
                Log.i("mushaf", "[mushaf] cards highlight cleared by touch")
            }
            false
        }

        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.45f)
        dlg.show()
        dlg.window?.setGravity(Gravity.TOP)
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight())
        lastShotDialog = dlg

        // ننزل على الآية المطلوبة
        if (focusSurah > 0) {
            val at = rows.indexOfFirst { it[0] == focusSurah && it[1] == focusAyah }
            if (at >= 0) lv.setSelection(at)
            Log.i("mushaf", "[mushaf] cards focus at=" + at + " rows=" + rows.size)
        }
        if (hlOn) {
            lv.postDelayed({
                if (hlOn) {
                    hlOn = false
                    ad.notifyDataSetChanged()
                    Log.i("mushaf", "[mushaf] cards highlight auto-cleared")
                }
            }, 4000)
        }
        Log.i("mushaf", "[mushaf] cards built rows=" + rows.size +
            " ms=" + (System.currentTimeMillis() - tStart))
    }

    private fun openTafsir() = openAyahCards(mode = 0)
    private fun openIrab() = openAyahCards(mode = 1)

    /** لوحة نصية فوق الشاشة: عنوان + نص طويل بيتحمّل على خيط خلفي. */
    private fun openTextPanel(title: String, kind: Int) {
        closePanel()
        val p = page
        Log.i("mushaf", "[mushaf] panel open kind=" + kind + " page=" + p)
        if (p !in 1..PageStore.PAGE_COUNT || data.segsOf(p).isEmpty()) {
            Log.w("mushaf", "[mushaf] panel refused: page=" + p + " segs=" + data.segsOf(p).size)
            toast("التفسير والإعراب للمصحف بس — افتح صفحة من المصحف الأول")
            return
        }
        // حاوية بدون أوزان: النص بيملأ الكارت، والهيدر فوقه — عشان مفيش أي احتمال
        // إن الـScrollView يتقاس بارتفاع صفر ويختفي النص.
        val card = FrameLayout(this).apply {
            background = glassSurface(24)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = TextView(this).apply {
            text = title + " — صفحة " + ar(p)
            setTextColor(gold)
            textSize = 17f
            typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = TextView(this).apply {
            text = "✕"
            setTextColor(labelGray)
            textSize = 18f
            setPadding(dp(14), dp(2), dp(4), dp(6))
            setOnClickListener { closePanel() }
        }
        header.addView(tvTitle)
        header.addView(close)
        val body = TextView(this).apply {
            textDirection = View.TEXT_DIRECTION_RTL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            textSize = 19f
            setTextColor(ink)
            typeface = cairo
            setLineSpacing(dp(10).toFloat(), 1f)
            setPadding(dp(2), dp(6), dp(2), dp(24))
            setText("بيتم التحميل…")
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val sv = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            addView(body, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // مساحة الهيدر فوق النص
            setPadding(0, dp(42), 0, 0)
        }
        card.addView(sv, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.addView(header, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP))
        rootHost.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT).apply {
            gravity = Gravity.BOTTOM
            topMargin = dp(10)
            // نسيب الشريط السفلي ظاهر وشغال واللوحة مفتوحة
            bottomMargin = dp(58) + dp(8)
        })
        animIn(card); wirePress(card)
        // لو الكارت اتقاس بارتفاع صغير (سطر واحد) ده بيبان كسطر غريب فوق الصفحة — نسجّله
        card.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val hh = bottom - top
            if (hh < dp(200)) Log.w("mushaf", "[mushaf] panel collapsed h=" + hh +
                " page=" + p + " kind=" + kind)
        }
        panelView = card
        Thread {
            val t0 = System.currentTimeMillis()
            Log.i("mushaf", "[mushaf] panel build start kind=" + kind + " page=" + p)
            val text = try {
                buildPanelText(kind, p)
            } catch (t: Throwable) {
                Log.w("mushaf", "[mushaf] panel build failed", t)
                "مش قادر أجهّز النص للصفحة دي. جرّب صفحة تانية."
            }
            Log.i("mushaf", "[mushaf] panel build done kind=" + kind + " chars=" + text.length +
                " ms=" + (System.currentTimeMillis() - t0))
            runOnUiThread {
                if (panelView === card) {
                    val t1 = System.currentTimeMillis()
                    body.text = text
                    Log.i("mushaf", "[mushaf] panel text applied ms=" +
                        (System.currentTimeMillis() - t1) + " chars=" + text.length)
                    body.post {
                        Log.i("mushaf", "[mushaf] panel geom card=" + card.width + "x" + card.height +
                            " sv=" + sv.width + "x" + sv.height +
                            " body=" + body.width + "x" + body.height +
                            " lines=" + body.lineCount + " vis=" + body.visibility +
                            " alpha=" + body.alpha +
                            " color=#" + Integer.toHexString(body.currentTextColor) +
                            " chars=" + body.text.length)
                        if (body.height <= 0 || body.width <= 0) {
                            Log.w("mushaf", "[mushaf] panel body has no size — retry as direct child")
                            try {
                                (body.parent as? ViewGroup)?.removeView(body)
                                card.addView(body, FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT))
                            } catch (t: Throwable) { }
                        }
                    }
                }
            }
        }.start()
    }

    private fun buildPanelText(kind: Int, p: Int): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        val surahs = data.surahList()
        val segs = data.segsOf(p)
        val goldC = if (Theme.light) Color.rgb(0x8A, 0x68, 0x1C) else goldInk
        val bodyC = Color.rgb(0xD9, 0xED, 0xE8)
        val softC = inkSoft
        fun add(text: String, color: Int, size: Float, bold: Boolean = false) {
            val from = sb.length
            sb.append(text)
            sb.setSpan(android.text.style.ForegroundColorSpan(color), from, sb.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.AbsoluteSizeSpan((size * resources.displayMetrics.scaledDensity).toInt()),
                from, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (bold) sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                from, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // الشرح نص عادي بخط واحد. أي اقتباس آية جواه (٣ كلمات متتالية أو أكتر من نص الآية)
        // بيتفصل في سطر لوحده بخط المصحف — مفيش خلط خطين جوه السطر.
        fun longestQuote(words: List<String>, at: Int, ayah: List<String>): Int {
            if (ayah.isEmpty() || at >= words.size) return 0
            var best = 0
            for (start in ayah.indices) {
                var k = 0
                while (at + k < words.size && start + k < ayah.size &&
                    WordMatch.norm(words[at + k]) == ayah[start + k]) k++
                if (k > best) best = k
            }
            return best
        }

        // ترقيم عربي في الشرح بس — نص القرآن مابنلمسوش
        fun fixPunct(t: String): String =
            t.replace(',', '،').replace(';', '؛').replace('?', '؟')

        fun addSmart(text0: String, ayahWords: List<String>, plainColor: Int, plainSize: Float) {
            val text = fixPunct(text0)
            val ws = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            var i = 0
            val buf = StringBuilder()
            while (i < ws.size) {
                val q = longestQuote(ws, i, ayahWords)
                if (q >= 3) {
                    if (buf.isNotEmpty()) {
                        add(buf.toString() + "\n", plainColor, plainSize)
                        buf.clear()
                    }
                    val quote = ws.subList(i, i + q).joinToString(" ")
                    val from = sb.length
                    add(quote + "\n", goldC, 19f)
                    sb.setSpan(TfSpan(quranFace), from, sb.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i += q
                } else {
                    buf.append(ws[i]).append(" ")
                    i++
                }
            }
            if (buf.isNotEmpty()) add(buf.toString(), plainColor, plainSize)
        }
        if (segs.isEmpty()) {
            add("مفيش بيانات للصفحة دي", softC, 17f)
            return sb
        }
        for (seg in segs) {
            val name = surahs.firstOrNull { it.n == seg.surah }?.name ?: ""
            add("سورة " + name + "  ·  الآيات " + ar(seg.from) + "–" + ar(seg.to) + "\n\n", softC, 14f, true)
            for (a in seg.from..seg.to) {
                // نص الآية بالذهبي
                val ayah = data.ayahText(seg.surah, a)
                add(ar(a) + ". ", goldC, 18f, true)
                if (ayah.isNotEmpty()) {
                    val ayFrom = sb.length
                    add(ayah, goldC, 20f, true)
                    // خط المصحف العثماني زي صفحة المصحف — مش خط عادي
                    sb.setSpan(TfSpan(quranFace), ayFrom, sb.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                add("\n", bodyC, 12f)
                add("────────────\n", Color.argb(0x66, 0xF2, 0xD0, 0x7A), 12f)
                if (kind == 0) {
                    if (a == 1) {
                        val intro = fixPunct(data.surahIntro(seg.surah))
                        add("تعريف السورة\n", softC, 14f, true)
                        add((if (intro.isNotEmpty()) intro else "مفيش تعريف للسورة في الملف") + "\n\n", bodyC, 17f)
                    } else {
                        val txt = data.tafsirText(seg.surah, a)
                        val aw = WordMatch.words(ayah).map { WordMatch.norm(it) }
                        addSmart((if (txt.isNotEmpty()) txt else "مفيش تفسير للآية دي في الملف") + "\n\n", aw, bodyC, 17f)
                    }
                } else {
                    val txt = data.irabText(seg.surah, a)
                    val aw2 = WordMatch.words(ayah).map { WordMatch.norm(it) }
                    addSmart((if (txt.isNotEmpty()) txt else "مفيش إعراب للآية دي في الملف") + "\n\n", aw2, bodyC, 17f)
                }
            }
        }
        return sb
    }

    private fun closePanel() {
        audio?.stop()
        hifzPlaying = false
        clearSearchHighlight()
        clearBarActive()
        val pv = panelView
        panelView = null
        if (pv != null) fadeOutRemove(pv)

    }

    private fun goToPageDialog() {
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkSurface()
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "انتقال لصفحة"
            setTextColor(ink); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Palette.tokens(this@MainActivity).textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextDirection(View.TEXT_DIRECTION_LTR)
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            hint = "0 = الغلاف · 1-522 = المصحف · 523 = الإهداء"
            setText(page.toString())
            setTextColor(goldInk)
            setHintTextColor(Color.argb(0x99, 0xC0, 0xD0, 0xD0))
            textSize = 17f
        }
        root.addView(input, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) })
        val go = TextView(this).apply {
            text = "روح"
            setTextColor(Color.rgb(0x0A, 0x0F, 0x24))
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat(); setColor(goldInk)
            }
            setOnClickListener {
                val n = input.text.toString().toIntOrNull()
                dlg.dismiss()
                if (n != null && n in 0..(PageStore.PAGE_COUNT + 1)) show(n) else toast("رقم غير صحيح")
            }
        }
        root.addView(go, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) })
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.6f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.88f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private var menuDialog: android.app.Dialog? = null

    private fun openMenu() {
        try { hideStatus() } catch (t: Throwable) { }
        if (menuDialog?.isShowing == true) {
            Log.i("mushaf", "[mushaf] menu toggle -> dismiss")
            try { menuDialog?.dismiss() } catch (t: Throwable) { }
            menuDialog = null
            return
        }
        // المزيد: سبعة صفوف بتصميم إسلام (التشخيص بيظهر في نسخة التصوير بس)
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        labels.add("§ القراءة والتنقل"); acts.add { }
        labels.add("المعلم الذكي"); acts.add { openSmartGateway() }
        labels.add("الفهرس"); acts.add { surahIndex() }
        labels.add("فهرس الأجزاء"); acts.add { indexScreen(0) }
        labels.add("انتقال لصفحة"); acts.add { goToPageDialog() }
        labels.add("اختيار آية (سورة ورقم)"); acts.add { ayahDialog() }
        labels.add("§ الحفظ والمتابعة"); acts.add { }
        labels.add("علامات الحفظ"); acts.add { bookmarksList() }
        labels.add("§ العبادة"); acts.add { }
        labels.add("أذكار الصباح والمساء"); acts.add { openAdhkar() }
        labels.add("مواقيت الصلاة"); acts.add { openPrayerTimes() }
        labels.add("إمساكية رمضان"); acts.add { openImsakiya() }
        labels.add("السيرة والأنبياء (صوت)"); acts.add { openAudioSeries() }
        labels.add("تراتيل · مختارات"); acts.add { playStream("https://qurango.net/radio/tarateel") }
        labels.add("إذاعة القرآن الكريم من القاهرة"); acts.add { toggleRadio() }
        labels.add("قصص الأنبياء والصحابة"); acts.add { openStories() }
        labels.add("§ التطبيق"); acts.add { }
        labels.add("الإعدادات"); acts.add { settingsScreen() }
        labels.add("حول"); acts.add { aboutScreen() }
        labels.add("تحديث النسخة"); acts.add { checkUpdate() }
        // التشخيص مش في قائمة المستخدم — بفلاج تصريح في التفضيلات
        if (debugEnabled() &&
            getSharedPreferences("mushaf_debug", MODE_PRIVATE).getBoolean("diag", false)) {
            labels.add("فحص التسميع (تشخيص)"); acts.add { asrSelfTest() }
            labels.add("فحص التسميع المباشر (ملف)"); acts.add { selfTestLive() }
        }
        showMoreMenu(labels.toTypedArray()) { which -> acts[which]() }
    }

    /** أذكار الصباح والمساء — شاشة كاملة بتصميم إسلام المعتمد (a/b). */
    private var adhkarView: View? = null

    private fun closeAdhkar() {
        val v = adhkarView ?: return
        adhkarView = null
        fadeOutRemove(v)
        try { bottomBar.visibility = View.VISIBLE } catch (t: Throwable) { }
        Log.i("mushaf", "[mushaf] adhkar closed")
    }

    private fun openAdhkar() {
        try { closePanel() } catch (t: Throwable) { }
        val items = Adhkar.all(this, data)
        if (items.isEmpty()) { toast("الأذكار مش متاحة"); return }
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        var period = if (hour < 12) "morning" else "evening"
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        val counts = Adhkar.loadCounts(this, day)
        var idx = 0
        var pending: Runnable? = null

        // ألوان التصميم المعتمد
        val bgC = Color.rgb(0x0C, 0x2A, 0x21)
        val cardC = Color.rgb(0xF7, 0xF1, 0xE1)
        val cardInk = Color.rgb(0x1B, 0x1B, 0x1B)
        val cardDim = Color.rgb(0x6B, 0x66, 0x58)
        val mintC = Color.rgb(0x5F, 0xD9, 0xB0)
        val mintInk = Color.rgb(0x07, 0x24, 0x1C)
        val panelC = Color.rgb(0x12, 0x33, 0x29)
        val goldC = Color.rgb(0xF5, 0xCF, 0x5B)
        val goldInk = Color.rgb(0x2A, 0x21, 0x09)
        val softInk = Color.rgb(0xD8, 0xE8, 0xE0)

        fun round(r: Int, c: Int): GradientDrawable = GradientDrawable().apply {
            cornerRadius = dp(r).toFloat(); setColor(c)
        }

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgC)
            setPadding(dp(16), dp(14), dp(16), dp(10))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            isClickable = true
        }

        // ── الهيدر: العنوان يمين، الفهرس في دايرة شمال
        // الهيدر سطرين: العنوان لوحده فوق (بيصغر لحد ما يدخل)،
        // وتحته الدايرة والمشاركة و× — كده التداخل مستحيل هندسيًا على أي مقياس خط
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val titleTv = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 20f; typeface = cairoBold
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        // العنوان بيصغر بدل ما يتقص لما مقياس خط النظام يبقى كبير
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            titleTv.setAutoSizeTextTypeUniformWithConfiguration(
                12, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val indexTv = TextView(this).apply {
            setTextColor(mintInk); textSize = 14f; typeface = cairoBold; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(mintC) }
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            indexTv.setAutoSizeTextTypeUniformWithConfiguration(
                9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val shareTv = TextView(this).apply {
            text = "مشاركة"; setTextColor(mintInk); textSize = 13f; typeface = cairoBold; gravity = Gravity.CENTER
            background = round(16, mintC)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(12); marginEnd = dp(4) }
            isClickable = true
        }
        val closeTv = TextView(this).apply {
            text = "×"; setTextColor(softInk); textSize = 24f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(10) }
            isClickable = true
            setOnClickListener { confirmExitAdhkar() }
        }
        head.addView(titleTv)
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(6), 0, 0)
        }
        tools.addView(indexTv)
        tools.addView(shareTv)
        // فاصل بيدفع × لآخر الشمال
        tools.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tools.addView(closeTv)
        head.addView(tools)
        overlay.addView(head)

        // ── التابات
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(14), 0, dp(12))
        }
        fun tabView(t: String): TextView = TextView(this).apply {
            text = t; textSize = 16f; typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(5); marginEnd = dp(5) }
            isClickable = true
        }
        val tabM = tabView("صباح")
        val tabE = tabView("مساء")
        tabs.addView(tabM); tabs.addView(tabE)
        overlay.addView(tabs)

        // ── الكارت الكريمي: المتن جواه بيسكرول لو مادخلش، وسطر العدد مثبّت تحت
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(24, cardC)
            setPadding(dp(18), dp(20), dp(18), dp(24))
            isClickable = true
            minimumHeight = dp(170)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val preTv = TextView(this).apply {
            setTextColor(cardDim); textSize = 13f; typeface = cairo; gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        }
        val bodyTv = TextView(this).apply {
            setTextColor(cardInk); textSize = 21f; gravity = Gravity.CENTER
            setLineSpacing(dp(7).toFloat(), 1.15f)
        }
        val capTv = TextView(this).apply {
            setTextColor(cardDim); textSize = 12.5f; typeface = cairo; gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        val bodyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bodyBox.addView(preTv); bodyBox.addView(bodyTv)
        val bodyScroll = ScrollView(this).apply {
            isFillViewport = true
            isClickable = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        bodyScroll.addView(bodyBox, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // سهم صغير بيظهر بس لو النص أطول من الكارت (يعني فيه سحب)
        val moreHint = TextView(this).apply {
            text = "⌄"; setTextColor(cardDim); textSize = 14f; gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(1)
            }
        }
        val bodyFrame = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        bodyFrame.addView(bodyScroll)
        bodyFrame.addView(moreHint)
        card.addView(bodyFrame)
        card.addView(capTv)
        overlay.addView(card)

        // ── صندوق الفايدة
        val benTv = TextView(this).apply {
            setTextColor(goldInk); textSize = 15f; typeface = cairoBold; gravity = Gravity.CENTER
            background = round(18, goldC)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setLineSpacing(dp(4).toFloat(), 1.1f)
        }
        val benWrap = LinearLayout(this).apply { setPadding(0, dp(10), 0, 0) }
        benWrap.addView(benTv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        overlay.addView(benWrap)

        // ── لوحة العدّاد: نقط (١٠ وأقل) أو شريط تقدّم، والرقم في دايرة
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(20, panelC)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
            isClickable = true
        }
        val dots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        }
        val prog = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { bottomMargin = dp(12) }
        }
        val ring = TextView(this).apply {
            setTextColor(mintC); textSize = 22f; typeface = cairoBold; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(66), dp(66))
        }
        val cntTv = TextView(this).apply {
            setTextColor(softInk); textSize = 17f; typeface = cairoBold; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val cntRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        cntRow.addView(ring); cntRow.addView(cntTv)
        panel.addView(dots); panel.addView(prog); panel.addView(cntRow)
        overlay.addView(panel)

        // ── السابق / التالي
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        fun navBtn(t: String, active: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = 16f; typeface = cairoBold; gravity = Gravity.CENTER
            setTextColor(if (active) mintInk else softInk)
            background = round(18, if (active) mintC else panelC)
            setPadding(0, dp(14), 0, dp(14))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(5); marginEnd = dp(5) }
            isClickable = true
            setOnClickListener { onClick() }
        }

        // ── الفوتر
        val foot = TextView(this).apply {
            text = "دوس في أي مكان على الشاشة لعدّ الذكر"
            setTextColor(Color.argb(0xB0, 0xD8, 0xE8, 0xE0)); textSize = 11.5f
            typeface = cairo; gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        overlay.addView(foot)

        fun list(): List<Adhkar.Item> = items.filter { it.period == period || it.period == "both" }
        fun keyOf(it: Adhkar.Item): Int = it.id * 10 + if (period == "morning") 1 else 2
        fun countLabel(n: Int): String = when {
            n <= 1 -> "مرة واحدة"
            n == 2 -> "مرتين"
            n <= 10 -> ar(n) + " مرات"
            else -> ar(n) + " مرة"
        }

        // تصغير خط المتن لحد ما يدخل في الكارت من غير قص (آية الكرسي أطول ذكر)
        var fitTries = 0
        fun fitBody(isQuran: Boolean) {
            try {
                val w = bodyScroll.width
                val avail = bodyScroll.height
                if (w <= 0 || avail <= 0) {
                    if (fitTries++ < 5) card.postDelayed({ fitBody(isQuran) }, 80)
                    return
                }
                val wSpec = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST)
                val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                var sz = if (isQuran) 25f else 21f
                var fits = false
                var guard = 0
                while (guard < 60) {
                    bodyTv.textSize = sz
                    bodyTv.measure(wSpec, hSpec)
                    preTv.measure(wSpec, hSpec)
                    capTv.measure(wSpec, hSpec)
                    val need = bodyTv.measuredHeight +
                        (if (preTv.visibility == View.VISIBLE) preTv.measuredHeight + dp(10) else 0)
                    if (need <= avail) { fits = true; break }
                    if (sz <= 9.5f) break
                    sz -= 0.5f
                    guard++
                }
                bodyTv.textSize = sz
                bodyTv.measure(wSpec, hSpec)
                preTv.measure(wSpec, hSpec)
                val needNow = bodyTv.measuredHeight +
                    (if (preTv.visibility == View.VISIBLE) preTv.measuredHeight + dp(10) else 0)
                val scrolls = needNow > avail
                moreHint.visibility = if (scrolls) View.VISIBLE else View.GONE
                Log.i("mushaf", "[mushaf] adhkar fit size=" + sz + " need=" + needNow +
                    " avail=" + avail + " scrolls=" + scrolls + " scale=" +
                    resources.displayMetrics.scaledDensity / resources.displayMetrics.density)
            } catch (t: Throwable) { }
        }

        /** تحديث العداد بس — من غير إعادة بناء الكارت (مفيش نتشة ولا تغيير مقاسات) */
        fun updateCounter() {
            val ls = list()
            val it = ls.getOrNull(idx) ?: return
        val k = keyOf(it)
        val c = counts[k] ?: 0
        dots.removeAllViews(); prog.removeAllViews()
        if (it.count <= 10) {
            dots.visibility = View.VISIBLE; prog.visibility = View.GONE
            for (i in 0 until it.count) {
                dots.addView(View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (i < c) mintC else Color.argb(0x44, 0xFF, 0xFF, 0xFF))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(9), dp(9))
                        .apply { marginStart = dp(4); marginEnd = dp(4) }
                })
            }
        } else {
            dots.visibility = View.GONE; prog.visibility = View.VISIBLE
            val done = c.coerceIn(0, it.count)
            prog.addView(View(this).apply {
                background = round(3, mintC)
                layoutParams = LinearLayout.LayoutParams(0, dp(6), done.toFloat())
            })
            prog.addView(View(this).apply {
                background = round(3, Color.argb(0x44, 0xFF, 0xFF, 0xFF))
                layoutParams = LinearLayout.LayoutParams(0, dp(6), (it.count - done).toFloat())
            })
        }
        val doneAll = c >= it.count && c > 0
        ring.text = ar(c)
        ring.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (doneAll) setColor(mintC) else { setColor(Color.TRANSPARENT); setStroke(dp(2), mintC) }
        }
        ring.setTextColor(if (doneAll) mintInk else mintC)
        cntTv.text = if (it.count <= 1) "مرة واحدة" else "من " + countLabel(it.count)
        }

        fun render() {
            val ls = list()
            if (ls.isEmpty()) { toast("مفيش أذكار في القسم ده"); return }
            if (idx >= ls.size) idx = ls.size - 1
            if (idx < 0) idx = 0
            val it = ls[idx]
            val morning = period == "morning"
            titleTv.text = if (morning) "أذكار الصباح" else "أذكار المساء"
            indexTv.text = ar(idx + 1) + " / " + ar(ls.size)
            tabM.setTextColor(if (morning) mintInk else softInk)
            tabM.background = round(16, if (morning) mintC else panelC)
            tabE.setTextColor(if (morning) softInk else mintInk)
            tabE.background = round(16, if (morning) panelC else mintC)
            preTv.text = it.prefix.replace("\n", "  ·  ")
            preTv.visibility = if (it.prefix.isEmpty()) View.GONE else View.VISIBLE
            val bodyText = it.textFor(period)
            if (!it.isQuran && it.quranSpans.isNotEmpty()) {
                // العبارات القرآنية جوه ذكر مكتوب بتتعرض بخط المصحف نفسه
                val ss = android.text.SpannableString(bodyText)
                for (sp in it.quranSpans) {
                    val a = sp[0].coerceIn(0, ss.length)
                    val b = sp[1].coerceIn(a, ss.length)
                    // TfSpan بتشتغل على كل الإصدارات (TypefaceSpan(Typeface) محتاجة API 28)
                    if (b > a) ss.setSpan(TfSpan(quranFace), a, b,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                bodyTv.text = ss
            } else bodyTv.text = bodyText
            bodyTv.typeface = if (it.isQuran) quranFace else cairo
            bodyTv.textSize = if (it.isQuran) 25f else 21f
            val q = it.isQuran
            bodyTv.post { fitBody(q) }
            capTv.text = countLabel(it.count) + "  ·  " + it.refShort
            benWrap.visibility = if (it.benefit.isEmpty()) View.GONE else View.VISIBLE
            benTv.text = it.benefit

            updateCounter()
        }


        fun advance() {
            val ls = list()
            if (idx < ls.size - 1) { idx++; render() }
        }

        fun tap() {
            val ls = list()
            val it = ls.getOrNull(idx) ?: return
            val k = keyOf(it)
            val c = (counts[k] ?: 0)
            if (it.count <= 1) { advance(); return }
            if (c >= it.count) { advance(); return }
            counts[k] = c + 1
            Adhkar.saveCounts(this, day, counts)
            updateCounter()
            Log.i("mushaf", "[mushaf] adhkar tap id=" + it.id + " count=" + (c + 1))
            if (c + 1 >= it.count) {
                pending?.let { rootHost.removeCallbacks(it) }
                val r = Runnable { advance() }
                pending = r
                rootHost.postDelayed(r, 900)
            }
        }

        fun shareCurrent() {
            try {
                val ls = list()
                val it = ls.getOrNull(idx) ?: return
                val sb = StringBuilder()
                sb.append(it.title).append("\n\n")
                if (it.prefix.isNotEmpty()) sb.append(it.prefix.replace("\n", " ")).append("\n")
                sb.append(it.textFor(period)).append("\n\n")
                sb.append(countLabel(it.count)).append("  ·  ").append(it.refShort).append("\n")
                if (it.source.isNotEmpty()) sb.append(it.source).append("\n")
                if (it.benefit.isNotEmpty()) sb.append("\n").append(it.benefit)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                send.type = "text/plain"
                send.putExtra(android.content.Intent.EXTRA_SUBJECT, it.title)
                send.putExtra(android.content.Intent.EXTRA_TEXT, sb.toString())
                // مفيش تطبيق يشارك؟ منعملش حاجة بدل ما التطبيق يقفل
                if (send.resolveActivity(packageManager) == null) {
                    toast("مفيش تطبيق مشاركة على الجهاز")
                    return
                }
                startActivity(android.content.Intent.createChooser(send, "مشاركة الذكر"))
                Log.i("mushaf", "[mushaf] adhkar share id=" + it.id)
            } catch (t: Throwable) { Log.w("mushaf", "[mushaf] adhkar share failed", t) }
        }
        shareTv.setOnClickListener { shareCurrent() }

        tabM.setOnClickListener { period = "morning"; idx = 0; render() }
        tabE.setOnClickListener { period = "evening"; idx = 0; render() }
        nav.addView(navBtn("السابق", false) { if (idx > 0) { idx--; render() } })
        nav.addView(navBtn("التالي", true) { advance() })
        overlay.addView(nav)

        val tapL = View.OnClickListener { tap() }
        card.setOnClickListener(tapL)
        bodyScroll.setOnClickListener(tapL)
        bodyTv.setOnClickListener(tapL)
        panel.setOnClickListener(tapL)
        overlay.setOnClickListener(tapL)

        adhkarView = overlay
        rootHost.addView(overlay, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applySafeTop(overlay)
        try { bottomBar.visibility = View.GONE } catch (t: Throwable) { }
        Log.i("mushaf", "[mushaf] adhkar open period=" + period + " items=" + items.size)
        render()
    }

    /** قائمة «المزيد» بسطور واضحة: نص أبيض على كحلي، فاصل رفيع، وزر ✕. */
    // ======================= قصص الأنبياء والصحابة =======================
    private var storiesTts: android.speech.tts.TextToSpeech? = null
    private var storiesTtsReady = false

    /** لفظ التعظيم بعد الاسم — نبي «عليه السلام»، محمد ﷺ «صلى الله عليه وسلم»، صحابي «رضي الله عنه/عنها». */
    private fun honorific(name: String, kind: String): String {
        if (kind == "prophet") {
            // «محمد ﷺ» اللفظ داخل الاسم أصلًا — مفيش داعي نكرره
            if (name.contains("ﷺ")) return ""
            return "عليه السلام"
        }
        val female = listOf("بنت", "الزهراء", "أم سلمة", "خديجة", "عائشة", "فاطمة", "حفصة",
            "أسماء", "سمية", "نسيبة")
        return if (female.any { name.contains(it) }) "رضي الله عنها" else "رضي الله عنه"
    }

    private fun openStories() {
        try {
            if (storiesTts == null) {
                storiesTts = android.speech.tts.TextToSpeech(this) { st ->
                    val ok = st == android.speech.tts.TextToSpeech.SUCCESS
                    if (ok) {
                        val r = storiesTts?.setLanguage(java.util.Locale("ar"))
                        storiesTtsReady = r == android.speech.tts.TextToSpeech.LANG_AVAILABLE ||
                            r == android.speech.tts.TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                            r == android.speech.tts.TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
                        Log.i("mushaf", "[mushaf] stories tts init=" + ok + " lang=" + r +
                            " ready=" + storiesTtsReady)
                    } else {
                        storiesTtsReady = false
                        Log.w("mushaf", "[mushaf] stories tts init failed st=" + st)
                    }
                }
            }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] stories tts init failed", t) }

        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tk.bg1)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(tk.surface)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        head.addView(TextView(this).apply {
            text = "قصص الأنبياء والصحابة"; setTextColor(tk.textPrimary); textSize = 19f
            typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(tk.textSecondary); textSize = 20f
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sc = android.widget.ScrollView(this).apply { isFillViewport = true }
        sc.addView(body)
        root.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val items: List<org.json.JSONObject> = try {
            val raw = assets.open("stories.json").bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { arr.getJSONObject(it) }
        } catch (t: Throwable) { Log.w("mushaf", "[mushaf] stories load failed", t); emptyList() }

        fun reader(o: org.json.JSONObject) {
            val name = o.optString("name")
            val src = o.optString("source")
            val txt = o.optString("text")
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(tk.bg1)
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            box.addView(TextView(this).apply {
                val honT = honorific(name, o.optString("kind"))
                val full = if (honT.isEmpty()) name else name + " " + honT
                val sp = android.text.SpannableString(full)
                if (honT.isNotEmpty()) {
                    sp.setSpan(android.text.style.RelativeSizeSpan(0.62f), name.length + 1, sp.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(android.text.style.ForegroundColorSpan(tk.textSecondary),
                        name.length + 1, sp.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                text = sp
                setTextColor(tk.textPrimary); textSize = 20f; typeface = cairoBold
            })
            if (src.isNotEmpty()) box.addView(TextView(this).apply {
                text = "المصدر: " + src; setTextColor(tk.textSecondary); textSize = 12f
                typeface = cairo; setPadding(0, dp(4), 0, dp(8))
            })
            if (txt.isEmpty()) {
                box.addView(TextView(this).apply {
                    text = "النص لسه مش متضاف — مستنيين نسخة نظيفة من المصدر."
                    setTextColor(tk.textPrimary); textSize = 16f; typeface = cairo
                })
            } else {
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                for (para in txt.split("\n").map { it.trim() }.filter { it.isNotEmpty() }) {
                    val tv = TextView(this).apply {
                        setTextColor(tk.textPrimary); textSize = 16f; typeface = cairo
                        setLineSpacing(dp(6).toFloat(), 1.2f)
                        setPadding(0, 0, 0, dp(9))
                    }
                    val cut = isnadCut(para)
                    if (cut > 0) {
                        val sp = android.text.SpannableString(para)
                        sp.setSpan(android.text.style.ForegroundColorSpan(
                            blend(tk.textSecondary, tk.bg1, 0.55f)), 0, cut,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp.setSpan(android.text.style.RelativeSizeSpan(0.82f), 0, cut,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        tv.text = sp
                    } else tv.text = para
                    col.addView(tv)
                }
                box.addView(col)
            }
            val play = TextView(this).apply {
                text = "▶ اسمع القصة"; setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 15f
                typeface = cairoBold; gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat(); setColor(tk.gold)
                }
                setOnClickListener {
                    if (txt.isEmpty()) { toast("مفيش نص يتقري"); return@setOnClickListener }
                    if (!storiesTtsReady) { toast("الصوت العربي مش متاح على الجهاز"); return@setOnClickListener }
                    storiesTts?.stop()
                    // TTS بيرفض أي نص أطول من getMaxSpeechInputLength — بنقسّمه ونبعته ورا بعضه
                    val limit = Math.min(
                        android.speech.tts.TextToSpeech.getMaxSpeechInputLength() - 200, 3500)
                    val chunks = ArrayList<String>()
                    var i = 0
                    while (i < txt.length) {
                        var end = Math.min(i + limit, txt.length)
                        if (end < txt.length) {
                            val cut = txt.lastIndexOfAny(
                                charArrayOf(' ', '\n', '.', '،', '؛', ':', '؟'), end)
                            if (cut > i + 200) end = cut + 1
                        }
                        chunks.add(txt.substring(i, end))
                        i = end
                    }
                    for ((idx, c) in chunks.withIndex()) {
                        storiesTts?.speak(c,
                            if (idx == 0) android.speech.tts.TextToSpeech.QUEUE_FLUSH
                            else android.speech.tts.TextToSpeech.QUEUE_ADD, null, "story" + idx)
                    }
                    Log.i("mushaf", "[mushaf] stories speak len=" + txt.length +
                        " chunks=" + chunks.size + " first=" + (chunks.firstOrNull()?.length ?: 0))
                }
            }
            val stop = TextView(this).apply {
                text = "⏹ وقف"; setTextColor(tk.textSecondary); textSize = 14f
                typeface = cairoBold; gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener { storiesTts?.stop() }
            }
            // الزرارين بره السكرول: ثابتين تحت الشاشة على طول، مش مستنيين المستخدم ينزل لآخر النص
            val footer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(tk.bg1)
                setPadding(dp(16), dp(6), dp(16), dp(16))
            }
            footer.addView(play, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            footer.addView(stop)
            val rd = android.app.Dialog(this)
            val outer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(tk.bg1)
            }
            // مساحة فاضية تحت آخر سطر جوه السكرول، عشان مفيش حرف يلزق في الشريط السفلي
            box.setPadding(box.paddingLeft, box.paddingTop, box.paddingRight, dp(14))
            val scR = android.widget.ScrollView(this).apply {
                isFillViewport = false
                clipToPadding = true
                addView(box)
            }
            outer.addView(scR, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            outer.addView(footer, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            rd.setContentView(outer)
            rd.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
            rd.setOnDismissListener { storiesTts?.stop() }
            rd.show()
            // مقاس النافذة بالبكسل: السكرول ياخد اللي فاضل والشريط السفلي ياخد طوله،
            // فمفيش أي تداخل بين آخر سطر والزرار
            try { rd.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight()) } catch (t: Throwable) { }
            Log.i("mushaf", "[mushaf] story reader open len=" + txt.length +
                " winH=" + (rd.window?.attributes?.height ?: -1))
            rd.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight())
        }

        fun fill(kind: String) {
            body.removeAllViews()
            val list = items.filter { it.optString("kind") == kind }
            Log.i("mushaf", "[mushaf] stories tab=" + kind + " items=" + list.size)
            if (list.isEmpty()) {
                body.addView(TextView(this).apply {
                    text = "مفيش محتوى"; setTextColor(tk.textSecondary); textSize = 15f
                    setPadding(dp(20), dp(20), dp(20), dp(20))
                })
                return
            }
            for (o in list) {
                val nm = o.optString("name")
                val hon = honorific(nm, kind)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    gravity = Gravity.CENTER_VERTICAL
                    textDirection = View.TEXT_DIRECTION_RTL
                    setPadding(dp(18), dp(14), dp(18), dp(14))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(tk.surface2); setStroke(dp(1), tk.stroke)
                    }
                    isClickable = true
                    setOnClickListener { reader(o) }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { setMargins(dp(12), dp(4), dp(12), dp(4)) }
                }
                row.addView(TextView(this).apply {
                    text = nm; setTextColor(tk.textPrimary); textSize = 16f; typeface = cairo
                    gravity = Gravity.CENTER_VERTICAL
                })
                if (hon.isNotEmpty()) row.addView(TextView(this).apply {
                    text = "  " + hon; setTextColor(tk.textSecondary); textSize = 11.5f
                    typeface = cairo; gravity = Gravity.CENTER_VERTICAL
                })
                body.addView(row)
            }
        }

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), dp(10), dp(12), dp(6))
        }
        val tabP = TextView(this).apply {
            text = "الأنبياء " + ar(items.count { it.optString("kind") == "prophet" })
            textSize = 14.5f; typeface = cairoBold; gravity = Gravity.CENTER
            setTextColor(tk.gold); setPadding(0, dp(10), 0, dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.argb(0x26, 0xF2, 0xD0, 0x7A)); setStroke(dp(1), tk.gold)
            }
            setOnClickListener { fill("prophet") }
        }
        val tabC = TextView(this).apply {
            text = "الصحابة " + ar(items.count { it.optString("kind") == "companion" })
            textSize = 14.5f; typeface = cairoBold; gravity = Gravity.CENTER
            setTextColor(tk.textSecondary); setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { fill("companion") }
        }
        tabs.addView(tabP, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { setMargins(dp(3), 0, dp(3), 0) })
        tabs.addView(tabC, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { setMargins(dp(3), 0, dp(3), 0) })
        // التابات ثابتة فوق القائمة (مش تحت السكرول) — تبان أول ما القسم يتفتح
        root.addView(tabs, 1)
        fun paintTabs(cur: String) {
            val on = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat(); setColor(Color.argb(0x26, 0xF2, 0xD0, 0x7A))
                setStroke(dp(1), tk.gold)
            }
            tabP.setTextColor(if (cur == "prophet") tk.gold else tk.textSecondary)
            tabP.background = if (cur == "prophet") on else null
            tabC.setTextColor(if (cur == "companion") tk.gold else tk.textSecondary)
            tabC.background = if (cur == "companion") on else null
        }
        tabP.setOnClickListener { fill("prophet"); paintTabs("prophet") }
        tabC.setOnClickListener { fill("companion"); paintTabs("companion") }
        paintTabs("prophet")
        fill("prophet")

        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.show()
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight())
        Log.i("mushaf", "[mushaf] stories open items=" + items.size + " tabs=2 current=prophets" +
            " prophets=" + items.count { it.optString("kind") == "prophet" } +
            " companions=" + items.count { it.optString("kind") == "companion" })
    }

    // ======================= مواقيت الصلاة + الإذاعة =======================
    private var radioMp: android.media.MediaPlayer? = null
    private val RADIO_URL = "https://stream.radiojar.com/8s5u5tpdtwzuv"
    /** احتياطي لو الأساسي فشل (zeno — icy-name بيرجع «Egypt Quran Radio»). */
    private val RADIO_FALLBACK = "https://stream.zeno.fm/tv0x28xvyc9uv"
    private var radioUsingFallback = false

    /** تشغيل/إيقاف إذاعة القرآن الكريم — بتفضل شغالة وانت بتقلب الصفح. */
    private fun toggleRadio() {
        try {
            val cur = radioMp
            if (cur != null && cur.isPlaying) {
                cur.stop(); cur.release(); radioMp = null
                toast("الإذاعة وقفت")
                Log.i("mushaf", "[mushaf] radio stop")
                return
            }
            startRadio(RADIO_URL, false)
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] radio failed", t); toast("مش قادر أشغّل الإذاعة")
        }
    }

    /** يشغّل بث مباشر (تراتيل/إذاعة) بعد ما يقفل أي بث شغال. */
    private fun playStream(url: String) {
        try {
            radioMp?.let { try { it.stop(); it.release() } catch (t: Throwable) { } }
            radioMp = null
            startRadio(url, false)
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] stream failed", t); toast("مش قادر أشغّل البث")
        }
    }

    private fun startRadio(url: String, fallback: Boolean) {
        val mp = android.media.MediaPlayer()
        mp.setAudioAttributes(android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
        mp.setDataSource(url)
        mp.setOnPreparedListener {
            it.start(); radioUsingFallback = fallback
            toast(if (fallback) "الإذاعة شغالة (مصدر احتياطي)" else "الإذاعة شغالة")
            Log.i("mushaf", "[mushaf] radio playing fallback=" + fallback)
        }
        mp.setOnErrorListener { _, w, e ->
            Log.w("mushaf", "[mushaf] radio error what=" + w + " extra=" + e + " fallback=" + fallback)
            try { mp.release() } catch (t: Throwable) { }
            radioMp = null
            if (!fallback) {
                Log.i("mushaf", "[mushaf] radio switching to fallback")
                startRadio(RADIO_FALLBACK, true)
            } else toast("مش قادر أشغّل الإذاعة")
            true
        }
        mp.prepareAsync()
        radioMp = mp
        Log.i("mushaf", "[mushaf] radio start url=" + url + " fallback=" + fallback)
    }

    private val prayerPrefs by lazy { getSharedPreferences("mushaf_prayer", MODE_PRIVATE) }

    /** دقايق الإقامة بعد الأذان لكل صلاة (قابلة للتعديل من الإعدادات). */
    private fun iqamaMin(name: String): Int {
        val def = when (name) {
            "الفجر" -> 20; "الظهر" -> 15; "العصر" -> 15; "المغرب" -> 5; "العشاء" -> 15; else -> 0
        }
        // ترحيل مرة واحدة: أي قيمة محفوظة مساوية للافتراضي القديم (١٠) بتتشال
        // عشان الافتراضي الصح (١٥) يبان، من غير ما نلمس أي تعديل عمله المستخدم بنفسه.
        val old = when (name) {
            "الظهر" -> 10; "العصر" -> 10; "العشاء" -> 10; else -> -1
        }
        val v = prayerPrefs.getInt("iq_" + name, def)
        if (old >= 0 && v == old && old != def) {
            prayerPrefs.edit().remove("iq_" + name).apply()
            Log.i("mushaf", "[mushaf] iqama migrate " + name + " 10 -> " + def)
            return def
        }
        return v
    }

    /** إحداثيات الحساب: موقع الجهاز لو الإذن متاح، وإلا الافتراضي/المكان اليدوي. */
    private fun prayerCoords(): Pair<Double, Double> {
        val manual = prayerPrefs.getBoolean("manual", false)
        val lat = prayerPrefs.getFloat("lat", Prayers.DEFAULT_LAT.toFloat()).toDouble()
        val lon = prayerPrefs.getFloat("lon", Prayers.DEFAULT_LON.toFloat()).toDouble()
        if (manual) return Pair(lat, lon)
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val lm = getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
                val loc = lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                if (loc != null) {
                    prayerPrefs.edit().putFloat("lat", loc.latitude.toFloat())
                        .putFloat("lon", loc.longitude.toFloat()).apply()
                    return Pair(loc.latitude, loc.longitude)
                }
            }
        } catch (t: Throwable) { }
        return Pair(lat, lon)
    }

    private fun askLocationForPrayers() {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,
                    android.Manifest.permission.ACCESS_FINE_LOCATION), 4242)
            }
        } catch (t: Throwable) { }
    }

    /** مواقيت الصلاة — حساب محلي (الهيئة المصرية) للموقع الافتراضي. */
    private fun openPrayerTimes() {
        askLocationForPrayers()
        val tk = Palette.tokens(this)
        val (lat, lon) = prayerCoords()
        val t = Prayers.times(lat, lon)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            background = glassSurface(24)
        }
        box.addView(TextView(this).apply {
            text = "مواقيت الصلاة"; setTextColor(tk.textPrimary); textSize = 20f; typeface = cairoBold
        })
        box.addView(TextView(this).apply {
            text = "شبرين / كفر الوكالة — الدقهلية"; setTextColor(tk.textSecondary)
            textSize = 12f; typeface = cairo; setPadding(0, dp(4), 0, dp(10))
        })
        val rows = listOf("الفجر" to t.fajr, "الشروق" to t.sunrise, "الظهر" to t.dhuhr,
            "العصر" to t.asr, "المغرب" to t.maghrib, "العشاء" to t.isha)
        for ((n, v) in rows) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(7), 0, dp(7))
            }
            r.addView(TextView(this).apply {
                text = n; setTextColor(tk.textPrimary); textSize = 15f; typeface = cairoBold
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val iq = iqamaMin(n)
            r.addView(TextView(this).apply {
                text = v; setTextColor(tk.gold); textSize = 15f; typeface = cairoBold
            })
            if (iq > 0) r.addView(TextView(this).apply {
                text = " · إقامة +" + ar(iq) + "د"
                setTextColor(tk.textSecondary); textSize = 12f; typeface = cairo
            })
            box.addView(r)
        }
        box.addView(TextView(this).apply {
            text = "القادمة: " + t.nextName + " بعد " + t.nextIn +
                (if (iqamaMin(t.nextName) > 0) " · الإقامة بعد " + ar(iqamaMin(t.nextName)) + " دقيقة" else "")
            setTextColor(tk.textSecondary); textSize = 13f; typeface = cairo
            setPadding(0, dp(10), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "الموقع — خط العرض: \u200E" + String.format("%.2f", lat) +
                "\u200E · خط الطول: \u200E" + String.format("%.2f", lon) + "\u200E" +
                (if (prayerPrefs.getBoolean("manual", false)) " (يدوي)" else "")
            setTextColor(tk.textSecondary); textSize = 11f; typeface = cairo
            setPadding(0, dp(6), 0, 0)
        })
        val dlg = android.app.Dialog(this)
        box.addView(TextView(this).apply {
            text = "⚙ تعديل الإقامة والمكان"; setTextColor(gold); textSize = 14f; typeface = cairoBold
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener { dlg.dismiss(); openPrayerSettings { openPrayerTimes() } }
        })
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        Log.i("mushaf", "[mushaf] prayers fajr=" + t.fajr + " maghrib=" + t.maghrib)
    }

    /** نهاية سلسلة الإسناد في الفقرة (0 لو مش إسناد) — تنسيق فقط، مفيش حذف نص. */
    private fun isnadCut(p: String): Int {
        val head = p.substring(0, Math.min(200, p.length))
        val chain = listOf(" عن ", "حدثنا", "أخبرنا", "أنبأنا", "سمعت ")
        if (chain.none { head.contains(it) }) return 0
        var cut = -1
        for (m in listOf("قال", "يقول", ":", "(")) {
            val i = p.indexOf(m)
            if (i in 12 until 220 && (cut < 0 || i < cut)) cut = i
        }
        if (cut <= 0) return 0
        val extra = if (p.startsWith("قال", cut)) 3 else 1
        return Math.min(cut + extra, p.length)
    }

    /** شاشة تعديل الإقامة والمكان اليدوي. */
    private fun openPrayerSettings(onDone: () -> Unit) {
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = glassSurface(24)
        }
        box.addView(TextView(this).apply {
            text = "تعديل الإقامة والمكان"; setTextColor(tk.textPrimary); textSize = 19f; typeface = cairoBold
        })
        box.addView(TextView(this).apply {
            text = "دقايق الإقامة بعد الأذان"; setTextColor(tk.textSecondary); textSize = 12f
            typeface = cairo; setPadding(0, dp(4), 0, dp(6))
        })
        val names = listOf("الفجر", "الظهر", "العصر", "المغرب", "العشاء")
        val vals = LinkedHashMap<String, Int>()
        for (n in names) vals[n] = iqamaMin(n)
        val labels = HashMap<String, TextView>()
        for (n in names) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            r.addView(TextView(this).apply {
                text = n; setTextColor(tk.textPrimary); textSize = 15f; typeface = cairoBold
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            fun stepBtn(t: String, d: Int) = TextView(this).apply {
                text = t; setTextColor(gold); textSize = 20f; typeface = cairoBold
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(36))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat(); setColor(tk.surface)
                }
                setOnClickListener {
                    vals[n] = ((vals[n] ?: 0) + d).coerceIn(0, 60)
                    labels[n]?.text = ar(vals[n] ?: 0) + " د"
                }
            }
            r.addView(stepBtn("−", -1))
            val lb = TextView(this).apply {
                text = ar(vals[n] ?: 0) + " د"; setTextColor(tk.textPrimary); textSize = 15f
                typeface = cairoBold; gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), 0)
            }
            labels[n] = lb
            r.addView(lb)
            r.addView(stepBtn("+", 1))
            box.addView(r)
        }

        box.addView(TextView(this).apply {
            text = "المكان"; setTextColor(tk.textPrimary); textSize = 16f; typeface = cairoBold
            setPadding(0, dp(12), 0, dp(4))
        })
        val auto = android.widget.CheckBox(this).apply {
            text = "استخدام موقع الجهاز"; setTextColor(tk.textSecondary); textSize = 14f
            typeface = cairo
            isChecked = !prayerPrefs.getBoolean("manual", false)
        }
        box.addView(auto)
        val latIn = android.widget.EditText(this).apply {
            setText(String.format("%.4f", prayerPrefs.getFloat("lat", Prayers.DEFAULT_LAT.toFloat()).toDouble()))
            setTextColor(tk.textPrimary); textSize = 14f; typeface = cairo
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setHint("خط العرض")
        }
        val lonIn = android.widget.EditText(this).apply {
            setText(String.format("%.4f", prayerPrefs.getFloat("lon", Prayers.DEFAULT_LON.toFloat()).toDouble()))
            setTextColor(tk.textPrimary); textSize = 14f; typeface = cairo
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setHint("خط الطول")
        }
        box.addView(latIn)
        box.addView(lonIn)
        fun syncEnabled() {
            val e = !auto.isChecked
            latIn.isEnabled = e; lonIn.isEnabled = e
            latIn.alpha = if (e) 1f else 0.4f
            lonIn.alpha = if (e) 1f else 0.4f
        }
        auto.setOnCheckedChangeListener { _, _ -> syncEnabled() }
        syncEnabled()

        val save = TextView(this).apply {
            text = "حفظ"; setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 15f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(11), 0, dp(11))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setColor(tk.gold)
            }
            setOnClickListener {
                val ed = prayerPrefs.edit()
                for (n in names) ed.putInt("iq_" + n, vals[n] ?: 0)
                val manual = !auto.isChecked
                ed.putBoolean("manual", manual)
                if (manual) {
                    val la = latIn.text.toString().trim().toDoubleOrNull()
                    val lo = lonIn.text.toString().trim().toDoubleOrNull()
                    if (la == null || lo == null || la < -90 || la > 90 || lo < -180 || lo > 180) {
                        toast("اكتب إحداثيات صحيحة (خط العرض −٩٠..٩٠، خط الطول −١٨٠..١٨٠)")
                        return@setOnClickListener
                    }
                    ed.putFloat("lat", la.toFloat()).putFloat("lon", lo.toFloat())
                }
                ed.apply()
                Log.i("mushaf", "[mushaf] prayer settings saved manual=" + manual +
                    " lat=" + prayerPrefs.getFloat("lat", 0f) + " lon=" + prayerPrefs.getFloat("lon", 0f))
                dlg.dismiss()
                onDone()
            }
        }
        box.addView(save, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        val sc = android.widget.ScrollView(this).apply { isFillViewport = true }
        sc.addView(box)
        dlg.setContentView(sc)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.show()
    }

    private fun showMoreMenu(items: Array<String>, onPick: (Int) -> Unit) {
        val dlg = android.app.Dialog(this)
        // خلفية النافذة كلها زجاج: بلور الصفحة + غشاوة، والكروت فوقه
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassSurface(22)
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(10))
        }
        head.addView(TextView(this).apply {
            text = "المزيد"
            setTextColor(ink)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"
            setTextColor(ink)
            textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (i in items.indices) {
            // «§» = عنوان مجموعة: سطر صغير ذهبي مش قابل للضغط
            if (items[i].startsWith("§")) {
                list.addView(TextView(this).apply {
                    text = items[i].removePrefix("§")
                    setTextColor(goldInk)
                    textSize = 12.5f
                    typeface = Typeface.DEFAULT_BOLD
                    textDirection = View.TEXT_DIRECTION_RTL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(18), dp(8), dp(18), dp(2))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                continue
            }
            list.addView(TextView(this).apply {
                text = items[i]
                setTextColor(ink)
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(dp(14), 0, dp(14), 0)
                // الكروت أفتح من خلفية اللوحة عشان تبان كروت مش قطعة واحدة
                background = glassSurface(13, 0xA8)
                if (i == 0 && items[0].startsWith("بحث")) setTextColor(goldInk)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(43)).apply { bottomMargin = dp(6) }
                isClickable = true
                setOnClickListener {
                    dlg.dismiss()
                    onPick(i)
                }
            })
        }
        val sc = ScrollView(this).apply { addView(list) }
        // ارتفاع النافذة: حد أقصى ٧٨٪ من الشاشة، والقائمة بتتمرر جوه
        val screenH = resources.displayMetrics.heightPixels
        val maxH = (screenH * 0.78f).toInt()
        val listH = Math.min(maxH - dp(46) - dp(22), dp(49) * items.size)
        root.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(dp(49) * 3, listH)))
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setDimAmount(0.35f)
        glassWindow(dlg, 26)
        dlg.show()
        // ملزوقة فوق الشريط السفلي بمسافة، مش في نص الشاشة
        dlg.window?.setGravity(Gravity.BOTTOM)
        dlg.window?.attributes?.let { at ->
            // مسافة الشريط السفلي الحقيقي + هامش، عشان النافذة متلمسوش
            val barH = try { if (bottomBar.height > 0) bottomBar.height else dp(58) }
                catch (t: Throwable) { dp(58) }
            at.y = barH + dp(12)
            dlg.window?.attributes = at
            Log.i("mushaf", "[mushaf] more dialog bottom offset=" + at.y +
                " bar=" + barH + " screen=" + screenH +
                " barTop=" + bottomBar.top + " barH=" + bottomBar.height +
                " barVis=" + bottomBar.visibility + " visibleH=" + visibleHeight() +
                " light=" + Theme.light)
        }
        // ارتفاع محدد بيقف على قاعدة الشريط — WRAP_CONTENT كان بيتمدّد لآخر الشاشة ويغطيه
        val menuBarH = try { if (bottomBar.height > 0) bottomBar.height else dp(58) }
            catch (t: Throwable) { dp(58) }
        dlg.window?.setGravity(Gravity.TOP)
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.926f).toInt(),
            (visibleHeight() - menuBarH - dp(16)).coerceAtLeast(dp(200)))
        menuDialog = dlg
        dlg.setOnDismissListener { if (menuDialog === dlg) menuDialog = null }
    }

    /** قائمة غامقة موحّدة: نص أبيض على سطح 0x0E142C + ✕. */
    private fun ayahDialog() {
        val list = data.surahList()
        if (list.isEmpty()) { toast("البيانات مش متحمّلة"); return }
        val names = list.map { "سورة " + it.name }.toTypedArray()
        // قائمة غامقة بنفس سطح باقي التطبيق: AlertDialog.setItems بيرسم نص غامق على خلفية غامقة
        val curSurah = try { data.segsOf(page).firstOrNull()?.surah ?: -1 } catch (t: Throwable) { -1 }
        val startAt = list.indexOfFirst { it.n == curSurah }
        Log.i("mushaf", "[mushaf] ayah dialog page=" + page + " curSurah=" + curSurah + " startAt=" + startAt)
        showDarkList("آية — اختار السورة", names, startAt) { w ->
            val s = list[w]
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = "رقم الآية (١ - ${s.ayat})"
                setTextColor(Color.WHITE)
                setHintTextColor(Color.rgb(0xC0, 0xD0, 0xD0))
            }
            AlertDialog.Builder(this).setTitle("سورة " + s.name).setView(input)
                .setPositiveButton("روح") { _, _ ->
                    val n = input.text.toString().toIntOrNull()
                    if (n == null || n < 1 || n > s.ayat) {
                        toast("رقم غير صحيح")
                    } else {
                        val p = data.pageOfAyah(s.n, n)
                        if (p == null) toast("مش لاقي الآية في الخريطة") else show(p)
                    }
                }
                .setNegativeButton("✕ إلغاء", null).show().also { d -> styleDialog(d) }
        }
    }


    // ---------- البحث في القرآن ----------
    @Volatile private var searchDone = false
    /** للتصوير بس: بيبدّل خط نتائج البحث لكايرو عشان نقارن تموضع التشكيل. */
    private var searchFace: Typeface? = null
    private var searchFirstClick: (() -> Unit)? = null

    private fun normSearch(t: String): String {
        val sb = StringBuilder()
        for (i in t.indices) {
            val ch = t[i]
            val c = ch.code
            if (c in 0x0610..0x061A || c in 0x064B..0x065F || c == 0x0670 ||
                c in 0x06D6..0x06ED || c == 0x0640 || c == 0x0621) continue
            // الواو اللي عليها ألف خنجرية بتتكتب ألف في الإملاء الحديث (الصلوٰة = الصلاة)
            val drawnAlef = ch == 'و' && i + 1 < t.length && t[i + 1].code == 0x0670
            sb.append(when {
                drawnAlef -> 'ا'
                ch == 'ٱ' || ch == 'أ' || ch == 'إ' || ch == 'آ' -> 'ا'
                ch == 'ى' -> 'ي'
                ch == 'ة' -> 'ه'
                else -> ch
            })
        }
        return sb.toString()
    }


    private fun ensureSearchIndex() {
        if (searchIndex != null) return
        val list = ArrayList<Triple<Int, Int, String>>(6300)
        for (sr in data.surahList()) for (a in 1..sr.ayat) {
            val t = data.ayahText(sr.n, a)
            if (t.isNotEmpty()) list.add(Triple(sr.n, a, t))
        }
        searchNorm = list.map { normSearch(it.third) }
        // هيكل الكلمة: بدون حروف المد — للبحث لما الكلمة متكتبة بالرسم العثماني (الصلوة/الزكوة)
        searchSkeleton = list.map { skelSearch(it.third) }
        searchIndex = list
    }


    /** مسار البحث الوحيد: تطبيع + skeleton fallback. البحث العادي وبحث النطاق بيمروا من هنا. */
    private var lastSearchMode = "exact"

    private fun searchAyahHits(q: String, limit: Int = 0): List<Int> {
        val out = ArrayList<Int>()
        val qn = normSearch(q.trim())
        if (qn.length < 2) return out
        ensureSearchIndex()
        val ns = searchNorm ?: return out
        lastSearchMode = "exact"
        for (i in ns.indices) {
            if (ns[i].contains(qn)) {
                out.add(i)
                if (limit > 0 && out.size >= limit) return out
            }
        }
        if (out.isEmpty()) {
            val sk = searchSkeleton
            val qs = skelSearch(q.trim())
            if (sk != null && qs.length >= 2) {
                for (i in sk.indices) {
                    if (sk[i].contains(qs)) {
                        out.add(i)
                        if (limit > 0 && out.size >= limit) break
                    }
                }
                if (out.isNotEmpty()) lastSearchMode = "skeleton"
            }
        }
        return out
    }

    /** نافذة بحث: كلمة ← الآيات المطابقة ← الضغط على آية بيفتح صفحتها في المصحف. */

    private var searchIndex: List<Triple<Int, Int, String>>? = null

    private var searchNorm: List<String>? = null
    private var searchSkeleton: List<String>? = null

    /** هيكل البحث: تطبيع عادي وبعدين شيل حروف المد (ا/و/ي) — الصلاة = الصلوة = الصلوه */
    private fun skelSearch(t: String): String {
        val b = normSearch(t)
        val sb = StringBuilder()
        for (ch in b) if (ch != 'ا' && ch != 'و' && ch != 'ي') sb.append(ch)
        return sb.toString()
    }
    private fun showDarkList(title: String, items: Array<String>, startAt: Int = -1,
                             markAt: Int = -1, onPick: (Int) -> Unit) {
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Palette.tokens(this@MainActivity).surface)
                setStroke(dp(1), Palette.tokens(this@MainActivity).stroke)
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        // نفس هيدر شاشة «الفهرس» بالظبط: عنوان + ✕
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = title
            setTextColor(ink)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"
            setTextColor(inkSoft)
            textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)
        val sc = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (i in items.indices) {
            val marked = i == markAt
            list.addView(TextView(this).apply {
                text = items[i]
                setTextColor(if (marked) goldInk else ink)
                if (marked) typeface = cairoBold
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                if (marked) background = android.graphics.drawable.ColorDrawable(
                    Color.argb(0x2E, 0xF2, 0xD0, 0x7A))
                isClickable = true
                // حالة ضغط واضحة: خلفية ذهبية شفافة وقت اللمس
                background = android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed),
                        android.graphics.drawable.ColorDrawable(Color.argb(0x33, 0xF2, 0xD0, 0x7A)))
                    addState(intArrayOf(),
                        android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                }
                setOnClickListener {
                    dlg.dismiss()
                    onPick(i)
                }
            })
            if (i < items.size - 1) list.addView(View(this).apply {
                setBackgroundColor(rowTint)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        }
        sc.addView(list)
        if (startAt >= 0 && items.isNotEmpty()) {
            val target = startAt.coerceIn(0, items.size - 1)
            sc.post {
                val ch = list.getChildAt(target)
                if (ch != null) sc.scrollTo(0, ch.top)
            }
        }
        root.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.55f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.9f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
        menuDialog = dlg
        dlg.setOnDismissListener { if (menuDialog === dlg) menuDialog = null }
    }

    /** قائمة الأجزاء كـView (تستخدم جوّه شاشة الفهرس). */
    private fun juzListView(onPick: (Int) -> Unit): View {
        val sc = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (i in JUZ_PAGES.indices) {
            list.addView(TextView(this).apply {
                text = "الجزء " + ar(i + 1) + " — صفحة " + ar(JUZ_PAGES[i])
                setTextColor(ink)
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                isClickable = true
                setOnClickListener { onPick(i) }
            })
            if (i < JUZ_PAGES.size - 1) list.addView(View(this).apply {
                setBackgroundColor(rowTint)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        }
        sc.addView(list)
        return sc
    }

    /** شبكة صور الصفحات كـView (نفس شبكة «اختار الصفحة»). */
    /** قائمة السور كـView (جوّه شاشة الفهرس). */
    private fun surahListView(onPick: (Int) -> Unit): View {
        val sc = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val surahs = data.surahList()
        for (i in surahs.indices) {
            val s = surahs[i]
            list.addView(TextView(this).apply {
                text = "سورة " + s.name + " — صفحة " + ar(s.page)
                setTextColor(ink)
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                isClickable = true
                setOnClickListener { onPick(i) }
            })
            if (i < surahs.size - 1) list.addView(View(this).apply {
                setBackgroundColor(rowTint)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        }
        sc.addView(list)
        return sc
    }

    private fun pageGridView(onPick: (Int) -> Unit): View {
        val cols = 4
        val cellW = (resources.displayMetrics.widthPixels * 0.9f / cols).toInt() - dp(8)
        return android.widget.GridView(this).apply {
            numColumns = cols
            horizontalSpacing = dp(6)
            verticalSpacing = dp(6)
            setPadding(0, dp(6), 0, dp(6))
            adapter = object : android.widget.BaseAdapter() {
                override fun getCount(): Int = PageStore.PAGE_COUNT
                override fun getItem(position: Int): Any = position + 1
                override fun getItemId(position: Int): Long = (position + 1).toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                    val pg = position + 1
                    val cell = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(android.widget.ImageView(this@MainActivity).apply {
                            id = 1
                            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            setBackgroundColor(rowTint2)
                        }, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                        addView(TextView(this@MainActivity).apply {
                            id = 2
                            setTextColor(goldInk)
                            textSize = 13f
                            gravity = Gravity.CENTER
                            typeface = Typeface.DEFAULT_BOLD
                            setPadding(0, dp(3), 0, dp(1))
                        }, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    }
                    cell.layoutParams = android.widget.AbsListView.LayoutParams(
                        cellW, (cellW * 1.55f).toInt())
                    val iv = cell.findViewById<android.widget.ImageView>(1)
                    val tv = cell.findViewById<TextView>(2)
                    tv.text = ar(pg)
                    iv.setImageDrawable(null)
                    if (pg == page) cell.setBackgroundColor(Color.argb(0x55, 0x4F, 0xD8, 0xC4))
                    else cell.setBackgroundColor(Color.TRANSPARENT)
                    if (cell.tag != pg) {
                        cell.tag = pg
                        store.thumb(pg, dp(160)) { b ->
                        // الخلية دي محمّلة بنفس الصفحة خلاص: مفيش داعي نعيد الضبط (GridView بيعيد
                        // الليّاوت بعد setImageBitmap فبينادي getView(0) تاني وده كان بيكرر صفحة ١)
                        if (iv.tag == pg) return@thumb
                        if (b == null) {
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " set=0 reason=null")
                        } else if (tv.text != ar(pg)) {
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " set=0 reason=stale")
                        } else if (iv.width <= 0 || iv.height <= 0) {
                            val st = Throwable().stackTrace
                            val caller = if (st.size > 2) st[2].methodName + ":" + st[2].lineNumber else "?"
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " set=0 reason=noview caller=" + caller)
                        } else {
                            iv.setImageBitmap(b)
                            iv.tag = pg
                            Log.i("mushaf", "[mushaf] thumb page=" + pg + " bmp=" + b.width + "x" +
                                b.height + " view=" + iv.width + "x" + iv.height + " set=1")
                        }
                    }
                    }
                    return cell
                }
            }
            setOnItemClickListener { _, _, position, _ ->
                Log.i("mushaf", "[mushaf] index pick page=" + (position + 1))
                onPick(position + 1)
            }
        }
    }

    /** خلفية الفهرس: الصفحة اللي وراه مبلورة — أشكال ناعمة مش نص مقروء. */
    private fun indexBackdrop(): View {
        val f = FrameLayout(this)
        val src = pageView.current() ?: lastBmp
        if (src != null) {
            try {
                val tw = (src.width / 10).coerceIn(48, 220)
                val th = (src.height * tw / src.width).coerceAtLeast(40)
                val tiny = Bitmap.createScaledBitmap(src, tw, th, true)
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.FIT_XY
                    setImageBitmap(tiny)
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                            18f, 18f, android.graphics.Shader.TileMode.CLAMP))
                    }
                }
                f.addView(iv, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                // بصمة بسيطة: مجموع ٦٤ بكسل موزّعة — تثبت إن اللي ورا اللوحة صورة صفحة حقيقية
                var sum = 0L
                var cnt = 0
                var yy = 0
                while (yy < tiny.height) {
                    var xx = 0
                    while (xx < tiny.width) {
                        sum += (tiny.getPixel(xx, yy).toLong() and 0xFFFFFFFFL)
                        cnt++
                        xx += Math.max(1, tiny.width / 8)
                    }
                    yy += Math.max(1, tiny.height / 8)
                }
                Log.i("mushaf", "[mushaf] index blur src=" + src.width + "x" + src.height +
                    " tiny=" + tiny.width + "x" + tiny.height + " samples=" + cnt +
                    " sum=" + sum + " api31=" + (android.os.Build.VERSION.SDK_INT >= 31))
            } catch (t: Throwable) {
                Log.w("mushaf", "[mushaf] index backdrop failed", t)
            }
        }
        f.addView(View(this).apply { setBackgroundColor(scrimC) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
        // إشعاع دافي من ورا اللوحة: أفتح في النص وبيروح قبل حواف الشاشة
        f.addView(object : View(this) {
            private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: Canvas) {
                val r = Math.max(width, height) * 0.52f
                gp.shader = android.graphics.RadialGradient(width / 2f, height / 2f, r,
                    intArrayOf(Color.argb(0x4A, 0xF2, 0xD0, 0x7A),
                        Color.argb(0x1E, 0xF2, 0xD0, 0x7A), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
                c.drawCircle(width / 2f, height / 2f, r, gp)
            }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT))
        return f
    }

    /** شاشة «الفهرس»: تابّين فوق — فهرس الأجزاء وفهرس الصور. فهرس السور ليه زرّه. */
    private fun indexScreen(initial: Int, pagesTab: Boolean = true) {
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkSurface()
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "الفهرس"
            setTextColor(ink); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Palette.tokens(this@MainActivity).textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)

        val content = FrameLayout(this)
        val labels = arrayOf("فهرس الأجزاء", "فهرس السور")
        val tabs = ArrayList<TextView>()
        fun paint(sel: Int) {
            for (i in tabs.indices) {
                val on = i == sel
                tabs[i].setTextColor(if (on) goldInk else inkSoft)
                tabs[i].typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                (tabs[i].background as? GradientDrawable)?.setStroke(dp(1),
                    if (on) goldInk else Color.argb(0x33, 0xFF, 0xFF, 0xFF))
            }
        }
        fun fill(sel: Int) {
            content.removeAllViews()
            val v: View = when (sel) {
                0 -> juzListView { i ->
                    Log.i("mushaf", "[mushaf] index juz pick=" + (i + 1))
                    dlg.dismiss(); show(JUZ_PAGES[i])
                }
                1 -> surahListView { p ->
                    Log.i("mushaf", "[mushaf] index surah pick page=" + p)
                    dlg.dismiss(); show(p)
                }
                else -> surahListView { p -> dlg.dismiss(); show(p) }
            }
            content.addView(v, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            paint(sel)
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(8), 0, dp(8))
        }
        for (i in labels.indices) {
            val t = TextView(this).apply {
                text = labels[i]
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(9), dp(6), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(rowTint)
                    setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
                }
                isClickable = true
                setOnClickListener { fill(i) }
            }
            tabs.add(t)
            tabRow.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (i > 0) marginEnd = dp(8) })
        }
        root.addView(tabRow)
        root.addView(content, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        fill(if (initial == 1) 1 else 0)
        wirePress(root)
        val host = FrameLayout(this)
        host.addView(indexBackdrop(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        host.addView(root, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.86f).toInt(), Gravity.CENTER))
        dlg.setContentView(host)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        Log.i("mushaf", "[mushaf] index panel rect=" +
            (resources.displayMetrics.widthPixels * 0.94f).toInt() + "x" +
            (resources.displayMetrics.heightPixels * 0.86f).toInt() +
            " screen=" + resources.displayMetrics.widthPixels + "x" +
            resources.displayMetrics.heightPixels)
        dlg.window?.setDimAmount(0.15f)
        dlg.show()
        // الفهرس بيسيب الشريط السفلي ظاهر وشغال زي المزيد: النافذة تقف فوقه مش تغطيه
        dlg.window?.setGravity(Gravity.TOP)
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight())
        root.post {
            Log.i("mushaf", "[mushaf] index bar probe top=" + bottomBar.top +
                " h=" + bottomBar.height + " vis=" + bottomBar.visibility +
                " visibleH=" + visibleHeight() + " dialogH=" + (dlg.window?.decorView?.height ?: -1))
        }
        // الشاشة بتطلع من الزرار اللي اتضغط، وبعدها المحتوى يدخل متتابع
        if (animationsOn()) {
            try {
                host.post {
                    val w = host.width.coerceAtLeast(1)
                    val h = host.height.coerceAtLeast(1)
                    // المركز: من زرار الشريط لو معروف، وإلا نص الشريط السفلي
                    var ccx = lastBarCx
                    var ccy = lastBarCy
                    if (ccx <= 0 || ccy <= 0) {
                        try {
                            if (::barRow.isInitialized && barRow.width > 0) {
                                val loc = IntArray(2)
                                barRow.getLocationOnScreen(loc)
                                ccx = loc[0] + barRow.width / 2
                                ccy = loc[1] + barRow.height / 2
                            }
                        } catch (t: Throwable) { }
                    }
                    val cx = if (ccx in 1..w) ccx else w / 2
                    val cy = if (ccy in 1..h) ccy else h - dp(40)
                    val endR = Math.hypot(Math.max(cx, w - cx).toDouble(),
                        Math.max(cy, h - cy).toDouble()).toFloat()
                    val anim = android.view.ViewAnimationUtils.createCircularReveal(
                        host, cx, cy, 0f, endR)
                    anim.duration = 220
                    anim.start()
                    Log.i("mushaf", "[mushaf] index reveal cx=" + cx + " cy=" + cy +
                        " r=" + endR.toInt())
                    for (i in 0 until minOf(root.childCount, 3)) {
                        val ch = root.getChildAt(i)
                        ch.alpha = 0f
                        ch.translationY = dp(6).toFloat()
                        ch.animate().alpha(1f).translationY(0f)
                            .setStartDelay((80 + i * 25).toLong()).setDuration(150).start()
                    }
                }
            } catch (t: Throwable) { }
        }
        lastShotDialog = dlg
        Log.i("mushaf", "[mushaf] index screen tab=" + initial)
    }

    /** يفتح واتساب برقم دولي ورسالة جاهزة (من غير فورم بيدّعي إنه بيبعت). */
    private fun openWhatsApp(intl: String, text: String) {
        try {
            val u = "https://wa.me/" + intl +
                (if (text.isEmpty()) "" else "?text=" + java.net.URLEncoder.encode(text, "UTF-8"))
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(u)))
            Log.i("mushaf", "[mushaf] open whatsapp " + intl)
        } catch (t: Throwable) {
            toast("مش قادر أفتح واتساب على الجهاز ده")
        }
    }

    private fun openUrl(u: String) {
        try {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(u)))
            Log.i("mushaf", "[mushaf] open url " + u)
        } catch (t: Throwable) {
            toast("مش قادر أفتح المتصفح")
        }
    }

    /** الإعدادات: الثيمات + الاهتزاز + الأنيميشن. */
    /**
     * ليكويد جلاس من غير أي مكتبة: ضبابية خلف النافذة (RenderEffect على أندرويد ١٢+)
     * + سطح شبه شفاف. على ما قبل ١٢ بيفضل سطح شبه شفاف من غير ضبابية.
     */
    private fun glassWindow(dlg: android.app.Dialog, radiusDp: Int) {
        try {
            val w = dlg.window ?: return
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                // نصف قطر أصغر = بلور أرخص؛ و١٣+ عشان المسار يبقى هاردوير
                val blurPx = dp(4 + glassLevel().coerceIn(0, 100) * 20 / 100)
                w.setBackgroundBlurRadius(blurPx)
                Log.i("mushaf", "[mushaf] glass blur radiusPx=" + blurPx +
                    " cornerR=" + radiusDp + " api=" + android.os.Build.VERSION.SDK_INT)
            } else {
                Log.i("mushaf", "[mushaf] glass blur unsupported api=" + android.os.Build.VERSION.SDK_INT)
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] glass blur failed", t)
        }
    }

    /** سطح زجاجي شبه شفاف للشاشات اللي عليها ضبابية. */
    private fun glassSurfaceAlpha(radius: Int = 28, alpha: Int = 0xE6): GradientDrawable {
        val p = Palette.tokens(this)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(alphaOf(p.surface, alpha), alphaOf(p.surface2, alpha))).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), p.stroke)
        }
    }

    private fun alphaOf(c: Int, a: Int): Int =
        Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    /** محرك الزجاج: مكتبة LiquidGlass لو الملف الأصلي اتحمّل، وإلا زجاج النظام. */
    /** الزجاج اختياري: افتراضيًا مقفول (نوافذ معتمة عادية). */
    private fun glassOn(): Boolean =
        getSharedPreferences("mushaf_glass", MODE_PRIVATE).getBoolean("on", false)
    /** شدة الزجاج ٠–١٠٠ — نفس مدى نسخة الويب. */
    private fun glassLevel(): Int =
        getSharedPreferences("mushaf_glass", MODE_PRIVATE).getInt("level", 55)

    private fun glassEngine(): String = try {
        System.loadLibrary("nativegauss")
        "library"
    } catch (t: Throwable) {
        "system"
    }

    /**
     * يحط المحتوى جوه LiquidGlassView لو المكتبة شغالة على الجهاز،
     * وإلا يرجّع المحتوى زي ما هو مع ضبابية نافذة النظام (زي v159).
     */
    /**
     * نوافذ الإعدادات والمزيد معتمة بلون الثيم — صفحة المصحف متبانش من وراها،
     * والزجاج إحساسه من حد رفيع فاتح + ظل خفيف، مش من الشفافية.
     * (مكتبة LiquidGlass مدموجة في البناء لكن مش مستخدمة هنا — الاعتام أهم.)
     */
    private fun wrapGlass(content: android.view.View, radiusDp: Int,
                          dlg: android.app.Dialog): android.view.View {
        if (!glassOn()) {
            // الافتراضي: نافذة معتمة عادية بلون الثيم — الزجاج اختياري
            Log.i("mushaf", "[mushaf] glass engine=plain opaque=1 r=" + radiusDp)
            (content as? android.widget.LinearLayout)?.background = darkSurface(radiusDp)
            dlg.window?.setDimAmount(0.6f)
            return content
        }
        val api31 = android.os.Build.VERSION.SDK_INT >= 31
        // على ٣١+: بلور حقيقي + شفافية معتدلة (٩٠٪). قبل كده: مفيش بلور فالعتامة أعلى.
        // بلور: ٨٨٪ كفاية مع البلور. من غير بلور: ٩٠٪ عشان النص يتقرأ.
        val lv = glassLevel().coerceIn(0, 100)
        val alpha = if (api31) (0xEC - lv * 0x3C / 100) else (0xF2 - lv * 0x28 / 100)
        if (api31) glassWindow(dlg, radiusDp)
        (content as? android.widget.LinearLayout)?.background = glassSurfaceAlpha(radiusDp, alpha)
        dlg.window?.setDimAmount(0.45f)
        Log.i("mushaf", "[mushaf] glass engine=glass api33=" +
            (android.os.Build.VERSION.SDK_INT >= 33) +
            " blurApplied=" + api31 + " alpha=" + Integer.toHexString(alpha) +
            " r=" + radiusDp + " lib=" + glassEngine())
        return content
    }

    /** مسح بيانات المستخدم: علامات الحفظ + نتائج التسميع + الإمساكية (بعد تأكيد). */
    private fun clearUserData() {
        android.app.AlertDialog.Builder(this)
            .setTitle("مسح البيانات")
            .setMessage("هيتشال: علامات الحفظ، آخر صفحة، ونتائج التسميع، وبيانات الإمساكية. متأكد؟")
            .setPositiveButton("امسح") { _, _ ->
                try {
                    getSharedPreferences("mushaf", MODE_PRIVATE).edit().remove("bookmarks").apply()
                    getSharedPreferences("mushaf_teacher", MODE_PRIVATE).edit().clear().apply()
                    getSharedPreferences("mushaf_tasmi3", MODE_PRIVATE).edit().clear().apply()
                    getSharedPreferences("mushaf_ims", MODE_PRIVATE).edit().clear().apply()
                    toast("اتمسحت البيانات")
                    Log.i("mushaf", "[mushaf] user data cleared")
                } catch (t: Throwable) {
                    Log.w("mushaf", "[mushaf] clear failed", t)
                }
            }
            .setNegativeButton("رجوع", null)
            .show()
    }

    private fun settingsScreen() {
        try { hideStatus() } catch (t: Throwable) { }
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // معتم بلون الثيم — الزجاج على الحدود بس
            background = darkSurface(28)
            clipToOutline = true
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "الإعدادات"
            setTextColor(Palette.tokens(this@MainActivity).textPrimary)
            textSize = 18f; typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Palette.tokens(this@MainActivity).textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        fun label(t: String) {
            body.addView(TextView(this).apply {
                text = t
                setTextColor(Palette.tokens(this@MainActivity).gold)
                textSize = 14f
                typeface = cairoBold
                setPadding(0, dp(12), 0, dp(6))
            })
        }
        val tkCard = Palette.tokens(this@MainActivity)
        fun cardBg(): GradientDrawable = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(tkCard.surface2)
            setStroke(dp(1), tkCard.stroke)
        }
        fun cardBox(v: View) {
            val box = LinearLayout(this).apply { background = cardBg() }
            box.addView(v, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            body.addView(box, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) })
        }

        fun switchRow(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = title
                setTextColor(Palette.tokens(this@MainActivity).textPrimary)
                textSize = 15f
            })
            texts.addView(TextView(this).apply {
                text = sub
                setTextColor(Palette.tokens(this@MainActivity).textSecondary)
                textSize = 12f
            })
            r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = android.widget.Switch(this).apply {
                isChecked = value
                setOnCheckedChangeListener { _, v -> onChange(v) }
            }
            r.addView(sw)
            cardBox(r)
        }

        label("الثيم")
        // الثيم يدوي بس — مفيش «حسب النظام» ولا تلقائي (قرار إسلام ٣:٤٢)
        val names = arrayOf("كحلي", "كريمي", "ليلي")
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val cur = Palette.mode(this)
        for (i in names.indices) {
            val on = i == cur
            val t = TextView(this).apply {
                text = names[i]
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
                val tk = Palette.tokens(this@MainActivity)
                setTextColor(if (on) tk.bg1 else tk.textPrimary)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (on) tk.gold else tk.surface2)
                    setStroke(dp(1), tk.stroke)
                }
                isClickable = true
                setOnClickListener {
                    Palette.setMode(this@MainActivity, i)
                    Log.i("mushaf", "[mushaf] settings theme=" + i)
                    dlg.dismiss()
                    recreate()
                }
            }
            chips.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (i > 0) marginEnd = dp(6) })
        }
        cardBox(chips)

        // اختيارات أفقية موحّدة (نفس شكل شرائح الثيم)
        fun chipsRow(names: Array<String>, cur: Int, pref: String, key: String,
                     onChange: () -> Unit) {
            val rowV = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            for (i in names.indices) {
                val on = i == cur
                val t = TextView(this).apply {
                    text = names[i]
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    val tk = Palette.tokens(this@MainActivity)
                    setTextColor(if (on) tk.bg1 else tk.textPrimary)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (on) tk.gold else tk.surface2)
                        setStroke(dp(1), tk.stroke)
                    }
                    isClickable = true
                    setOnClickListener {
                        getSharedPreferences(pref, MODE_PRIVATE).edit().putInt(key, i).apply()
                        Log.i("mushaf", "[mushaf] settings " + key + "=" + i)
                        onChange()
                        dlg.dismiss()
                        recreate()
                    }
                }
                rowV.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { if (i > 0) marginEnd = dp(6) })
            }
            cardBox(rowV)
        }

        // التقليب اتوحّد على وضع واحد طبيعي — اتشالت كل الثيمات والأوضاع من الإعدادات
        // (قرار إسلام: «الغي كل ثيمات التقليب وخلي التقليب طبيعي»)

        switchRow("الزجاج (Liquid Glass)", "شفافية وبلور في نوافذ الإعدادات والمزيد — يفضّل أندرويد ١٢+",
            glassOn()) { v ->
            getSharedPreferences("mushaf_glass", MODE_PRIVATE).edit().putBoolean("on", v).apply()
            Log.i("mushaf", "[mushaf] settings glass=" + v)
        }

        // شدة الزجاج — سلايدر ٠..١٠٠ زي نسخة الويب
        val glLbl = TextView(this).apply {
            text = "شدة الزجاج · " + glassLevel() + "٪"
            setTextColor(Palette.tokens(this@MainActivity).textSecondary)
            textSize = 12f
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(dp(10), dp(2), dp(10), 0)
        }
        body.addView(glLbl)
        val glSeek = android.widget.SeekBar(this).apply {
            max = 100
            progress = glassLevel()
            setPadding(dp(10), 0, dp(10), dp(8))
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                    glLbl.text = "شدة الزجاج · " + p + "٪"
                    getSharedPreferences("mushaf_glass", MODE_PRIVATE).edit().putInt("level", p).apply()
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) { }
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                    Log.i("mushaf", "[mushaf] settings glassLevel=" + (sb?.progress ?: -1))
                }
            })
        }
        body.addView(glSeek, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        label("التكبير")
        chipsRow(arrayOf("بإصبعين", "بضغطتين على الشاشة"),
            getSharedPreferences("mushaf_zoom", MODE_PRIVATE).getInt("mode", 0),
            "mushaf_zoom", "mode") { }

        label("الحركة والصوت")
        switchRow("الاهتزاز", "هزة خفيفة عند اللمس وأقوى عند فتح الشاشة", hapticsOn) { v ->
            hapticsOn = v
            Palette.setHaptics(this, v)
            Log.i("mushaf", "[mushaf] settings haptics=" + v)
        }
        switchRow("الأنيميشن", "الكشف والانتقالات — اقفله لو الموبايل ضعيف",
            Palette.anim(this)) { v ->
            Palette.setAnim(this, v)
            Log.i("mushaf", "[mushaf] settings anim=" + v)
        }
        label("مشاركة التطبيق")
        val shareBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = null
        }
        shareBox.addView(TextView(this).apply {
            text = "«الدال على الخير كفاعله» — رواه الترمذي"
            setTextColor(Palette.tokens(this@MainActivity).gold)
            textSize = 14f
            typeface = cairoBold
            textDirection = View.TEXT_DIRECTION_RTL
        })
        shareBox.addView(TextView(this).apply {
            text = "انشر التطبيق بين أهلك وأصحابك، فلك مثل أجر كل من قرأ فيها أو استمع بإذن الله"
            setTextColor(Palette.tokens(this@MainActivity).textPrimary)
            textSize = 13f
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(0, dp(6), 0, dp(8))
        })
        shareBox.addView(TextView(this).apply {
            text = "قريباً"
            setTextColor(Palette.tokens(this@MainActivity).bg1)
            textSize = 12f
            typeface = cairoBold
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Palette.tokens(this@MainActivity).gold)
            }
        }, LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT))
        cardBox(shareBox)

        label("أدوات")
        fun plainRow(title: String, sub: String, act: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                isClickable = true
                setOnClickListener { act() }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = title
                setTextColor(Palette.tokens(this@MainActivity).textPrimary)
                textSize = 15f
                textDirection = View.TEXT_DIRECTION_RTL
            })
            if (sub.isNotEmpty()) col.addView(TextView(this).apply {
                text = sub
                setTextColor(Palette.tokens(this@MainActivity).textSecondary)
                textSize = 12f
                textDirection = View.TEXT_DIRECTION_RTL
            })
            r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cardBox(r)
        }
        plainRow("علامات الحفظ",
            if (bookmarks.all().isEmpty()) "مفيش علامات" else bookmarks.all().size.toString() + " علامة",
            { dlg.dismiss(); bookmarksList() })
        plainRow("اختار صفحة", "انتقال سريع لأي صفحة", { dlg.dismiss(); goToPageDialog() })
        plainRow("تحديث النسخة", "يفحص لو فيه نسخة جديدة", { dlg.dismiss(); checkUpdate() })
        plainRow("حول", "مصحف الشمرلي · نسخة الأندرويد", { dlg.dismiss(); aboutScreen() })
        plainRow("مسح البيانات", "علامات الحفظ ونتائج التسميع", { dlg.dismiss(); clearUserData() })

        val bodyScroll = android.widget.ScrollView(this).apply { isFillViewport = true }
        bodyScroll.addView(body)
        root.addView(bodyScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        wirePress(root)
        dlg.setContentView(wrapGlass(root, 28, dlg))
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.7f).toInt())
        lastShotDialog = dlg
        Log.i("mushaf", "[mushaf] settings screen theme=" + cur)
    }

    /** شاشة «حول»: مراجعة المصحف (٣٠ جزء) + تواصل مباشر + صفحة الشركة. */
    private fun aboutScreen() {
        try { hideStatus() } catch (t: Throwable) { }
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkSurface()
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "حول"
            setTextColor(Color.WHITE); textSize = 18f; typeface = cairoBold
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"; setTextColor(Palette.tokens(this@MainActivity).textSecondary); textSize = 20f
            setPadding(dp(12), dp(2), dp(12), dp(6))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(head)

        // سطر أرقام الشاشة: بيتصوّر بسكرين شوت من غير لوج (مش زرار ولا إعداد)
        try {
            val m = StringBuilder()
            m.append("metrics: ")
            m.append("dm=").append(resources.displayMetrics.widthPixels).append("x")
                .append(resources.displayMetrics.heightPixels)
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val wm = getSystemService(android.view.WindowManager::class.java)
                m.append(" cur=").append(wm.currentWindowMetrics.bounds.toShortString())
                m.append(" max=").append(wm.maximumWindowMetrics.bounds.toShortString())
                val wi = wm.currentWindowMetrics.windowInsets
                m.append(" nav=").append(wi.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom)
                m.append(" cut=").append(wi.getInsets(android.view.WindowInsets.Type.displayCutout()).bottom)
                m.append(" status=").append(wi.getInsets(android.view.WindowInsets.Type.statusBars()).top)
            }
            m.append(" root=")
            try { m.append(root.height) } catch (t: Throwable) { }
            m.append(" bar=")
            try {
                val loc = IntArray(2); bottomBar.getLocationOnScreen(loc)
                m.append(loc[1]).append("+").append(bottomBar.height)
            } catch (t: Throwable) { }
            m.append(" e2e=").append(edgeToEdge)
            root.addView(TextView(this).apply {
                text = m.toString()
                setTextColor(Palette.tokens(this@MainActivity).textSecondary)
                textSize = 9f
                setPadding(dp(2), dp(2), dp(2), dp(6))
            })
        } catch (t: Throwable) { }

        val sc = android.widget.ScrollView(this).apply {
            isFillViewport = true
            isNestedScrollingEnabled = true
            isVerticalScrollBarEnabled = true
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(this).apply {
            text = "النص: مشروع تنزيل (tanzil.net) — CC-BY 3.0"
            setTextColor(Palette.tokens(this@MainActivity).textSecondary)
            textSize = 11.5f
            typeface = cairo
            setPadding(dp(4), dp(2), dp(4), dp(2))
        })

        fun title(t: String) {
            body.addView(TextView(this).apply {
                text = t
                setTextColor(goldInk)
                textSize = 14f
                typeface = cairoBold
                setPadding(dp(4), dp(14), dp(4), dp(6))
            })
        }
        fun row(name: String, sub: String, onClick: (() -> Unit)?) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(rowTint)
                    setStroke(dp(1), Palette.tokens(this@MainActivity).stroke)
                }
                if (onClick != null) {
                    isClickable = true
                    setOnClickListener { onClick() }
                }
            }
            card.addView(TextView(this).apply {
                text = name
                setTextColor(if (onClick != null) ink else inkSoft)
                textSize = 15f
                textDirection = View.TEXT_DIRECTION_RTL
            })
            card.addView(TextView(this).apply {
                text = sub
                setTextColor(inkSoft)
                textSize = 12f
                textDirection = View.TEXT_DIRECTION_RTL
            })
            body.addView(card, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            })
        }

        fun para(text: String, color: Int, size: Float, top: Int = 0, bold: Boolean = false) {
            body.addView(TextView(this).apply {
                this.text = text
                setTextColor(color)
                textSize = size
                if (bold) typeface = cairoBold else typeface = cairo
                textDirection = View.TEXT_DIRECTION_RTL
                gravity = Gravity.START
                setLineSpacing(0f, 1.4f)
                setPadding(dp(6), dp(top), dp(6), 0)
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // صندوق مرتب: نفس ستايل زرار المشاركة (خلفية ناعمة + حد + زوايا)
        fun box(text: String, color: Int, size: Float, bold: Boolean = false,
                center: Boolean = false, top: Int = 6) {
            body.addView(TextView(this).apply {
                this.text = text
                setTextColor(color)
                textSize = size
                if (bold) typeface = cairoBold else typeface = cairo
                textDirection = View.TEXT_DIRECTION_RTL
                gravity = if (center) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Palette.tokens(this@MainActivity).surface2)
                    setStroke(dp(1), Palette.tokens(this@MainActivity).stroke)
                }
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(top)
            })
        }

        para("مصحف الشمرلي (مصحفي)", goldInk, 20f, 6, true)
        para("منذ ٢٠٢٦", inkSoft, 12f, 2)
        para("المصحف مصمم صدقة جارية على روح", ink, 14f, 14, true)
        for (n in listOf(
            "الحاج عبد المؤمن السبع",
            "الشيخ علي حسن إبراهيم مكاوي",
            "الحاج محمد عبد المؤمن السبع",
            "الأستاذ أحمد عبد المؤمن السبع",
            "الأستاذ أحمد محمد عبد المؤمن السبع",
            "الحاجة هنية مصطفى حسن الدنف")) {
            box(n, ink, 13.5f, true, true, 5)
        }
        para("مجاني بالكامل للأبد", goldInk, 14f, 16, true)
        box("بلا إعلانات", ink, 13f, false, true, 6)
        box("يعمل بدون إنترنت", ink, 13f, false, true, 5)
        para("رقم الإصدار: " + ar(Updater.currentVersion(this)), inkSoft, 12.5f, 12)
        para("«الدال على الخير كفاعله» — رواه الترمذي", goldInk, 13.5f, 16, true)
        val shareBtn = TextView(this).apply {
            text = "مشاركة التطبيق"
            setTextColor(Palette.tokens(this@MainActivity).bg1)
            textSize = 13.5f
            typeface = cairoBold
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Palette.tokens(this@MainActivity).gold)
            }
            isClickable = true
            setOnClickListener {
                Log.i("mushaf", "[mushaf] about share tapped")
                try {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT,
                            "انشر التطبيق بين أهلك وأصحابك، فلك مثل أجر كل من قرأ فيها أو استمع بإذن الله.")
                    }
                    startActivity(android.content.Intent.createChooser(i, "مشاركة التطبيق"))
                } catch (t: Throwable) {
                    Log.w("mushaf", "[mushaf] share failed", t)
                }
            }
        }
        body.addView(shareBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        para("إنتاج شركة شو", goldInk, 14f, 18, true)
        box("متخصصين في تصميم برامج الحسابات والكاشير ومواقع الويب سايت", ink, 13f, false, true, 6)
        box("تطوير إسلام طارق عبد المؤمن", ink, 13f, true, true, 5)
        // «المراجعين» في كارت مقفول بنفس ستايل زرار المشاركة
        val revCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Palette.tokens(this@MainActivity).surface2)
                setStroke(dp(1), Palette.tokens(this@MainActivity).stroke)
            }
        }
        revCard.addView(TextView(this).apply {
            text = "المراجعين"
            setTextColor(goldInk)
            textSize = 14f
            typeface = cairoBold
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(0, 0, 0, dp(6))
        })
        revCard.addView(TextView(this).apply {
            text = "هذه النسخة تجريبية خاصة بالمراجعين والمتخصصين فقط، يُرجى عدم تداولها حتى تتم المراجعة واعتمادها، ثم نزول النسخة الأخيرة بكامل المميزات."
            setTextColor(ink)
            textSize = 13f
            typeface = cairo
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.4f)
        })
        body.addView(revCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(18)
        })
        // زرار «صفحة الشركة» — بيفتح الرابط على طول، مفيش رابط مكتوب
        val siteBtn = TextView(this).apply {
            text = "صفحة الشركة"
            setTextColor(Palette.tokens(this@MainActivity).bg1)
            textSize = 13.5f
            typeface = cairoBold
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Palette.tokens(this@MainActivity).gold)
            }
            isClickable = true
            setOnClickListener {
                Log.i("mushaf", "[mushaf] about site tapped")
                openUrl("https://sho-system.pages.dev")
            }
        }
        body.addView(siteBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(14)
        })
        val contactBtn = TextView(this).apply {
            text = "راسلنا على واتساب"
            setTextColor(Palette.tokens(this@MainActivity).textPrimary)
            textSize = 13.5f
            typeface = cairoBold
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Palette.tokens(this@MainActivity).surface2)
                setStroke(dp(1), Palette.tokens(this@MainActivity).stroke)
            }
            isClickable = true
            setOnClickListener {
                Log.i("mushaf", "[mushaf] about contact tapped")
                openWhatsApp("201050545561", "")
            }
        }
        body.addView(contactBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        sc.addView(body)
        root.addView(sc, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        wirePress(root)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setDimAmount(0.35f)
        dlg.show()
        // زي المزيد والفهرس: النافذة تقف على قاعدة الشريط مش تغطيه
        dlg.window?.setGravity(Gravity.TOP)
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (visibleHeight() * 0.9f).toInt())
        lastShotDialog = dlg
        Log.i("mushaf", "[mushaf] about screen visibleH=" + visibleHeight() +
            " barTop=" + bottomBar.top + " barH=" + bottomBar.height)
    }

    /** فهرس الأجزاء: ٣٠ جزء، والضغط ينقلك لأول صفحة في الجزء. */
    /** شاشة التسميع/التحفيظ مفتوحة؟ (عشان «فهرس الصور» يختفي جواها) */
    private fun tasmi3Visible(): Boolean = try {
        (tasmi3Box?.visibility == View.VISIBLE) || (adhkarView != null && false)
    } catch (t: Throwable) { false }

    private fun juzIndex() {
        val items = ArrayList<String>()
        for (i in JUZ_PAGES.indices) items.add("الجزء " + ar(i + 1) + " — صفحة " + ar(JUZ_PAGES[i]))
        // الجزء اللي الصفحة الحالية جواه = آخر جزء بدايته ≤ الصفحة
        val curJuz = JUZ_PAGES.indexOfLast { it <= page }
        Log.i("mushaf", "[mushaf] juz index current=" + (curJuz + 1) + " page=" + page)
        showDarkList("فهرس الأجزاء", items.toTypedArray(), Math.max(0, curJuz), Math.max(0, curJuz)) { which ->
            show(JUZ_PAGES[which])
        }
    }

    /**
     * فحص التسميع المباشر من غير مايك: بيمرّر asr/test.wav قطعة قطعة على نفس مسار
     * التفريغ المباشر ويكتب في اللوج المستوى وعدد الكلمات — عشان يتحقق على المحاكي.
     */
    private fun selfTestLive() {
        toast("بفحص التسميع المباشر على ملف…")
        Thread {
            try {
                val f = File(cacheDir, "selftest.wav")
                assets.open("asr/test.wav").use { ins -> f.outputStream().use { ins.copyTo(it) } }
                val all = f.readBytes()
                val chunk = 16000 * 2 * 2
                val maxChunks = 6
                Log.i("mushaf", "[mushaf] selftest start bytes=" + all.size +
                    " chunks=" + Math.min(maxChunks, (all.size - 44 + chunk - 1) / chunk))
                var off = 44
                var i = 0
                var total = 0
                val heardAll = ArrayList<String>()
                while (off < all.size && i < maxChunks) {
                    val end = Math.min(all.size, off + chunk)
                    val pcm = all.copyOfRange(off, end)
                    var sum = 0.0
                    var n = 0
                    var k = 0
                    while (k + 1 < pcm.size) {
                        val v = ((pcm[k].toInt() and 0xFF) or (pcm[k + 1].toInt() shl 8)).toShort().toInt()
                        sum += v.toDouble() * v; n++; k += 2
                    }
                    val rms = if (n > 0) Math.sqrt(sum / n) else 0.0
                    val tmp = File(cacheDir, "selftest_chunk.wav")
                    writeWav(tmp, pcm)
                    val heard = synchronized(asrLock) { WordMatch.words(AsrLive.transcribeFile(this, tmp)) }
                    total += heard.size
                    heardAll.addAll(heard)
                    Log.i("mushaf", "[mushaf] selftest chunk=" + i + " rms=" + rms.toInt() +
                        " words=" + heard.size + " text=" + heard.joinToString(" "))
                    off = end; i++
                }
                Log.i("mushaf", "[mushaf] selftest done chunks=" + i + " totalWords=" + total)
                // نفس سطر العدّاد اللي بيتطبع في «قارن» — عشان يبان في اللوج بعد الفحص كمان
                val allWords = ArrayList<String>()
                val pg = page
                if (pg in 1..PageStore.PAGE_COUNT) {
                    for (sg in data.segsOf(pg)) for (a in sg.from..sg.to) {
                        val txt = data.ayahText(sg.surah, a)
                        if (txt.isEmpty()) continue
                        for (w in WordMatch.stripBasmala(WordMatch.words(txt))) allWords.add(w)
                    }
                }
                val bad = WordMatch.mismatch(allWords, heardAll)
                val wrong = bad.count { it }
                val okN = allWords.size - wrong
                Log.i("mushaf", "[mushaf] tasmi3 status=compared correct=" + okN +
                    " total=" + allWords.size + " source=selftest")
                runOnUiThread {
                    tasmi3Status?.text = "كلمات صح: " + ar(okN) + " من " + ar(allWords.size)
                    tasmi3Result?.text = "فحص بملف — كلمات مطابقة: " + ar(okN) + " من " +
                        ar(allWords.size) + "\n" + ar(wrong) + " كلمة مش متأكد منها."
                }
            } catch (t: Throwable) {
                Log.w("mushaf", "[mushaf] selftest failed", t)
            }
        }.start()
    }

    private fun bookmarksList() {
        val pages = bookmarks.all()
        if (pages.isEmpty()) { toast("مفيش علامات حفظ"); return }
        showDarkList("علامات الحفظ", pages.map { "★  صفحة " + ar(it) }.toTypedArray()) { which ->
            show(pages[which])
        }
    }

    private fun installStatusText(status: Int, msg: String): String = when (status) {
        android.content.pm.PackageInstaller.STATUS_SUCCESS -> "اتثبتت بنجاح."
        android.content.pm.PackageInstaller.STATUS_FAILURE_BLOCKED -> "المثبّت رفضها (BLOCKED) — غالبًا Play Protect. افتح Play Protect واسمح بالتثبيت."
        android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED -> "التثبيت اتلغى (ABORTED)."
        android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT -> "تعارض توقيع (CONFLICT) — في نسخة متثبتة بتوقيع مختلف."
        android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "النسخة مش متوافقة مع الجهاز (INCOMPATIBLE)."
        android.content.pm.PackageInstaller.STATUS_FAILURE_STORAGE -> "مساحة التخزين مش كافية (STORAGE)."
        android.content.pm.PackageInstaller.STATUS_FAILURE_INVALID -> "الملف تالف أو مش APK صالح (INVALID)."
        else -> "حالة غير معروفة (" + status + ")"
    } + (if (msg.isNotEmpty()) "\n\n" + msg else "")

    /** لما يرجع من شاشة إذن التثبيت: يكمّل التنزيل اللي كان مستني. */
    override fun onResume() {
        super.onResume()
        val sp = getSharedPreferences("mushaf_update", MODE_PRIVATE)
        val st = sp.getInt("lastStatus", -999)
        val stAt = sp.getLong("lastAt", 0L)
        if (st != -999 && System.currentTimeMillis() - stAt < 120000) {
            sp.edit().putInt("lastStatus", -999).apply()
            Log.i("mushaf", "[mushaf] update session result=" + st + " msg=" + sp.getString("lastMsg", ""))
            if (st != android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                msgDialog("نتيجة التثبيت", installStatusText(st, sp.getString("lastMsg", "") ?: ""))
            }
        }
        val p = pendingUpdate ?: return
        val ok = Updater.canInstall(this)
        Log.i("mushaf", "[mushaf] update resume pending=" + p.version + " canInstall=" + ok)
        if (ok) {
            pendingUpdate = null
            downloadUpdate(p)
        }
    }

    /** زرار التحديث: بيدوّر على أحدث إصدار وينزّله ويفتح شاشة التثبيت. */
    // ======================= المعلم الذكي: البوابة + مسار الورد =======================

    private var smartOverlay: View? = null

    /** آخر بكسل مرئي فعلي: قاعدة الشريط السفلي. لو الشريط مش متحسب بعد، بنرجع لارتفاع الشاشة. */
    private fun visibleHeight(): Int {
        val barBottom = try { bottomBar.top + bottomBar.height } catch (t: Throwable) { 0 }
        return if (barBottom > 0) barBottom else resources.displayMetrics.heightPixels
    }

    private fun closeSmart() {
        val v = smartOverlay ?: return
        smartOverlay = null
        fadeOutRemove(v)
        try { bottomBar.visibility = View.VISIBLE } catch (t: Throwable) { }
        Log.i("mushaf", "[mushaf] smart closed barBack=1")
    }

    /** البوابة بالكروت المرصوصة — التصميم المعتمد g-البوابة-جريد. */

    // ======================= المعلم الذكي: الاسم + الإشعارات + تأكيد الخروج =======================
    private val teacherPrefs by lazy { getSharedPreferences("mushaf_teacher", MODE_PRIVATE) }

    private fun teacherName(): String = teacherPrefs.getString("name", "") ?: ""

    /** إشعارات المعلم الذكي: من بيانات حقيقية بس (الورد + آخر نطاق حفظ). */
    private fun teacherNotices(): List<String> {
        val out = ArrayList<String>()
        try {
            val target = wird.amount.coerceAtLeast(1)
            val done = wird.doneToday()
            out.add(if (done < target) "وردك النهاردة فاضل " + ar(target - done) + " صفحة"
            else "ورد النهاردة خلص — ما شاء الله")
            val sName = data.surahName(hifzSurah)
            if (sName.isNotEmpty()) out.add("آخر نطاق حفظ: " + sName + " · آية " +
                ar(hifzFrom) + "–" + ar(hifzTo))
        } catch (t: Throwable) { }
        return out
    }

    /** إشعار نظام واحد في اليوم لو الورد لسه ناقص — بس لو السويتش مفتوح. */
    private fun teacherNotifyOnOpen() {
        try {
            if (!teacherPrefs.getBoolean("notif", true)) return
            val target = wird.amount.coerceAtLeast(1)
            val done = wird.doneToday()
            if (done >= target) return
            val day = android.text.format.DateFormat.format("yyyyMMdd",
                System.currentTimeMillis()).toString()
            if (teacherPrefs.getString("notifDay", "") == day) return
            teacherPrefs.edit().putString("notifDay", day).apply()
            Notices.teacherNotify(this, "wird_" + day,
                "وردك النهاردة فاضل " + ar(target - done) + " صفحة — المعلم الذكي مستنيك")
            Log.i("mushaf", "[mushaf] teacher notify wird day=" + day + " left=" + (target - done))
        } catch (t: Throwable) { }
    }

    private fun askTeacherName() {
        val dlg = android.app.Dialog(this)
        val tk = Palette.tokens(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = glassSurface(24)
        }
        box.addView(TextView(this).apply {
            text = "اسمك إيه؟"; setTextColor(tk.textPrimary); textSize = 20f; typeface = cairoBold
        })
        box.addView(TextView(this).apply {
            text = "عشان المعلم الذكي يسلّم عليك باسمك في كل مرة."
            setTextColor(tk.textSecondary); textSize = 13f; typeface = cairo
            setPadding(0, dp(6), 0, dp(10))
        })
        val input = EditText(this).apply {
            hint = "اكتب اسمك…"; setHintTextColor(tk.textSecondary); setTextColor(tk.textPrimary)
            textSize = 17f; typeface = cairo; isSingleLine = true
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(tk.surface2); setStroke(dp(1), tk.stroke)
            }
        }
        box.addView(input)
        val ok = TextView(this).apply {
            text = "تمام"; setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 16f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat(); setColor(tk.gold)
            }
            isClickable = true
            setOnClickListener {
                val n = input.text.toString().trim()
                if (n.isEmpty()) { toast("اكتب اسمك الأول"); return@setOnClickListener }
                teacherPrefs.edit().putString("name", n).apply()
                Log.i("mushaf", "[mushaf] teacher name saved len=" + n.length)
                hideIme(); dlg.dismiss(); openSmartGateway()
            }
        }
        box.addView(ok, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) })
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.6f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
        input.postDelayed({
            input.requestFocus()
            try {
                (getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager).showSoftInput(input, 0)
            } catch (t: Throwable) { }
        }, 200)
    }

    /** شاشة أول مرة: مميزات المعلم الذكي — بتظهر مرة واحدة بس. */
    private fun showTeacherOnboard() {
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = glassSurface(24)
        }
        box.addView(TextView(this).apply {
            text = "ده اللي المعلم الذكي بيعمله معاك"
            setTextColor(tk.textPrimary); textSize = 19f; typeface = cairoBold
        })
        val feats = arrayOf(
            "التسميع|يسمعك ويعلّم الكلمات اللي محتاجة مراجعة",
            "التحفيظ|يقرأ عليك ويكرّر لحد ما تثبت",
            "الورد اليومي|كمية محددة كل يوم وتتابع إنجازك",
            "اختيار الشيخ|الحصري · عبد الباسط",
            "تقدّم الحفظ|تشوف انت وصلت فين")
        for (f in feats) {
            val parts = f.split('|')
            box.addView(TextView(this).apply {
                text = parts[0]; setTextColor(tk.gold); textSize = 14f; typeface = cairoBold
                setPadding(0, dp(10), 0, 0)
            })
            box.addView(TextView(this).apply {
                text = parts.getOrElse(1) { "" }; setTextColor(tk.textSecondary)
                textSize = 12.5f; typeface = cairo
            })
        }
        val rowB = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(14), 0, 0)
        }
        val start = TextView(this).apply {
            text = "ابدأ"; setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 15f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(tk.gold)
            }
            isClickable = true
            setOnClickListener {
                teacherPrefs.edit().putBoolean("onboarded", true).apply()
                Log.i("mushaf", "[mushaf] teacher onboard=start")
                dlg.dismiss(); openSmartGateway()
            }
        }
        val skip = TextView(this).apply {
            text = "تخطي"; setTextColor(tk.textPrimary); textSize = 15f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF)); setStroke(dp(1), tk.stroke)
            }
            isClickable = true
            setOnClickListener {
                teacherPrefs.edit().putBoolean("onboarded", true).apply()
                Log.i("mushaf", "[mushaf] teacher onboard=skip")
                dlg.dismiss(); openSmartGateway()
            }
        }
        rowB.addView(start, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        rowB.addView(skip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = dp(10) })
        box.addView(rowB)
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.6f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** قايمة إشعارات المعلم + سويتش إشعارات النظام. */
    private fun teacherNoticesDialog() {
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = glassSurface(24)
        }
        box.addView(TextView(this).apply {
            text = "إشعارات المعلم"; setTextColor(tk.textPrimary); textSize = 19f; typeface = cairoBold
        })
        val list = teacherNotices()
        if (list.isEmpty()) box.addView(TextView(this).apply {
            text = "مفيش إشعارات"; setTextColor(tk.textSecondary); textSize = 13f
            setPadding(0, dp(10), 0, 0)
        })
        for (t in list) box.addView(TextView(this).apply {
            text = "• " + t; setTextColor(tk.textPrimary); textSize = 13.5f; typeface = cairo
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(0, dp(10), 0, 0)
        })
        val swRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        swRow.addView(TextView(this).apply {
            text = "إشعار يومي لما يحين وردك"
            setTextColor(tk.textPrimary); textSize = 13.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val sw = android.widget.Switch(this).apply {
            isChecked = teacherPrefs.getBoolean("notif", true)
            setOnCheckedChangeListener { _, v ->
                teacherPrefs.edit().putBoolean("notif", v).apply()
                Log.i("mushaf", "[mushaf] teacher notif=" + v)
            }
        }
        swRow.addView(sw)
        box.addView(swRow)
        val close = TextView(this).apply {
            text = "تمام"; setTextColor(Color.rgb(0x0A, 0x0F, 0x24)); textSize = 15f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(tk.gold)
            }
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        }
        box.addView(close, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(14) })
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.6f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** تأكيد الخروج من شاشة الأذكار — زي المعلم الذكي بالظبط. */
    private fun confirmExitAdhkar() {
        confirmExit("هل تريد الخروج من الأذكار؟",
            "هترجع لصفحة المصحف اللي انت واقف عليها.") { closeAdhkar() }
    }

    /** تأكيد الخروج من المعلم الذكي. */
    private fun confirmExitTeacher() {
        confirmExit("هل تريد الخروج من المعلم الذكي؟",
            "هترجع لصفحة المصحف اللي انت واقف عليها.") { closeSmart() }
    }

    /** دايلوج تأكيد الخروج — نفس الشكل في كل الشاشات. */
    private fun confirmExit(title: String, sub: String, onYes: () -> Unit) {
        val tk = Palette.tokens(this)
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = glassSurface(24)
        }
        box.addView(TextView(this).apply {
            text = title
            setTextColor(tk.textPrimary); textSize = 18f; typeface = cairoBold
        })
        box.addView(TextView(this).apply {
            text = sub
            setTextColor(tk.textSecondary); textSize = 13f; typeface = cairo
            setPadding(0, dp(8), 0, 0)
        })
        val rowB = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(16), 0, 0)
        }
        val yes = TextView(this).apply {
            text = "نعم، اخرج"; setTextColor(Color.rgb(0xF2, 0x79, 0x6B)); textSize = 15f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x2E, 0xF2, 0x79, 0x6B))
                setStroke(dp(1), Color.argb(0x88, 0xF2, 0x79, 0x6B))
            }
            isClickable = true
            setOnClickListener {
                Log.i("mushaf", "[mushaf] exit dialog yes")
                dlg.dismiss(); onYes()
            }
        }
        val no = TextView(this).apply {
            text = "لا، خليك"; setTextColor(tk.textPrimary); textSize = 15f
            typeface = cairoBold; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0x1F, 0xFF, 0xFF, 0xFF)); setStroke(dp(1), tk.stroke)
            }
            isClickable = true
            setOnClickListener {
                Log.i("mushaf", "[mushaf] teacher exit=no")
                dlg.dismiss()
            }
        }
        rowB.addView(yes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        rowB.addView(no, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = dp(10) })
        box.addView(rowB)
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tk.bg1))
        dlg.window?.setDimAmount(0.6f)
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun openSmartGateway() {
        if (smartOverlay != null) return
        if (teacherName().isEmpty()) {
            Log.i("mushaf", "[mushaf] teacher gate=name")
            askTeacherName()
            return
        }
        if (!teacherPrefs.getBoolean("onboarded", false)) {
            Log.i("mushaf", "[mushaf] teacher gate=onboard")
            showTeacherOnboard()
            return
        }
        teacherNotifyOnOpen()
        // نطاق التحفيظ يتقرا من التخزين كل مرة (مش قيمة محفوظة في الذاكرة من بداية التشغيل)
        loadHifzPrefs()
        reloadHifzRange()
        val visH = visibleHeight()
        bottomBar.visibility = View.GONE
        val segsG = data.segsOf(page)
        val sNameG = segsG.firstOrNull()?.let { data.surahName(it.surah) } ?: ""
        val startLineG = if (sNameG.isEmpty()) "من آخر وقفة وقفت عندها"
        else "سورة " + sNameG + " · صفحة " + ar(page)
        val hifzLineG = data.surahName(hifzSurah) + " · آية " + ar(hifzFrom) + "–" + ar(hifzTo)
        val noticesG = teacherNotices()
        Log.i("mushaf", "[mushaf] teacher gateway name=" + teacherName().length +
            " notices=" + noticesG.size + " hifzLine=" + hifzLineG)
        val wTarget = wird.amount.coerceAtLeast(1)
        val wDone = wird.doneToday()
        val wPct = (wDone.toFloat() / wTarget).coerceIn(0f, 1f)
        val hifzRatioG = run {
            val tot = data.surahList().firstOrNull { it.n == hifzSurah }?.ayat ?: 7
            ((hifzTo - hifzFrom + 1).toFloat() / tot.coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        val v = TeacherUi(this, Palette.tokens(this)).build(
            visibleH = visH,
            userName = teacherName(),
            notices = noticesG,
            startLine = startLineG,
            ayatLine = if (sNameG.isEmpty()) "" else "سورة " + sNameG,
            hifzLine = hifzLineG,
            hifzRatio = hifzRatioG,
            wirdDone = wDone,
            wirdTarget = wTarget,
            wirdPct = wPct,
            reciters = listOf("الحصري", "عبد الباسط", "المنشاوي"),
            onStart = { closeSmart(); show(page) },
            onWird = { closeSmart(); openWirdPath() },
            onTasmi3 = { closeSmart(); openTasmi3() },
            onHifz = { closeSmart(); openHifz() },
            onSheikh = { closeSmart(); sheikhDialog { name, reciter ->
                hifzReciter = reciter
                saveHifzPrefs()
                toast("الشيخ: " + name)
            } },
            onProgress = { closeSmart(); openHifz() },
            onIndex = { closeSmart(); surahIndex() },
            onBell = { teacherNoticesDialog() },
            onClose = { confirmExitTeacher() })
        smartOverlay = v
        rootHost.addView(v, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applySafeTop(v)
        v.bringToFront()
        animIn(v); wirePress(v)
        Log.i("mushaf", "[mushaf] smart gateway H=" + visH + " page=" + page +
            " barHidden=1 oldBarTop=" + bottomBar.top)
    }

    /** مسار الورد في ٤ خطوات — التصميم المعتمد g-مسار-الورد. */
    private fun openWirdPath() {
        if (smartOverlay != null) return
        val visH = visibleHeight()
        bottomBar.visibility = View.GONE
        val v = SmartUi(this, wird).wirdPath(visH,
            onBegin = { p -> closeSmart(); show(p) },
            onBack = { closeSmart() })
        smartOverlay = v
        rootHost.addView(v, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        v.bringToFront()
        animIn(v); wirePress(v)
        Log.i("mushaf", "[mushaf] wird path H=" + visH +
            " period=" + wird.period + " amount=" + wird.amount + " start=" + wird.startPage)
    }

    private fun checkUpdate() {
        toast("بدوّر على تحديث…")
        Thread {
            val info = Updater.latest()
            val cur = Updater.currentVersion(this)
            runOnUiThread {
                if (info == null) {
                    msgDialog("تحديث النسخة", "مش قادر أوصل للسيرفر")
                    return@runOnUiThread
                }
                if (info.version <= cur) {
                    msgDialog("تحديث النسخة", "انت على أحدث نسخة (" + ar(cur) + ")")
                    return@runOnUiThread
                }
                // فحوصات ما قبل التثبيت: إصدار أندرويد → مساحة → إذن التثبيت
                val blk = Updater.precheck(this, info)
                if (blk != null) {
                    Log.i("mushaf", "[mushaf] update precheck blocked=" + blk.title +
                        " installSettings=" + blk.installSettings)
                    msgDialog(blk.title, blk.body,
                        if (blk.installSettings) "افتح الإعداد" else "تمام") {
                        if (blk.installSettings) {
                            pendingUpdate = info
                            Updater.openInstallSettings(this)
                        }
                    }
                    return@runOnUiThread
                }
                val netWarn = if (!Updater.online(this))
                    "\n\n⚠ مفيش اتصال بالإنترنت دلوقتي — التنزيل هيستنى لحد ما يرجع." else ""
                AlertDialog.Builder(this).setTitle("نسخة جديدة")
                    .setMessage("فيه نسخة " + ar(info.version) + "، وعندك " + ar(cur) +
                        ". هتنزّل " + ar((info.size / (1024 * 1024)).toInt()) + " ميجا وتفتح شاشة التثبيت." + netWarn)
                    .setPositiveButton("نزّل") { _, _ -> downloadUpdate(info) }
                    .setNegativeButton("✕ بعدين", null).show().also { d -> styleDialog(d) }
            }
        }.start()
    }

    private fun downloadUpdate(info: Updater.Info) {
        if (downloading) return
        // نسخة نازلة ومتحققة من مرة فاتت؟ نثبّتها على طول بدل ما ننزّل تاني
        val ready = Updater.readyFile(this, info)
        if (ready != null) {
            Log.i("mushaf", "[mushaf] update reuse path=" + ready.absolutePath + " bytes=" + ready.length())
            if (!Updater.install(this, ready)) {
                msgDialog("تحديث النسخة",
                    "النسخة نازلة وجاهزة. فعّل «تثبيت تطبيقات غير معروفة» للتطبيق وبعدها اضغط تحديث تاني — مش هينزّل من الأول.")
            }
            return
        }
        // نسخة قديمة في الكاش متتحسبش ولا تتثبت أبدًا
        try { File(cacheDir, "update.apk").delete() } catch (t: Throwable) { }
        try { File(cacheDir, "update.apk.part").delete() } catch (t: Throwable) { }
        // مساحة كافية؟ التطبيق ٣٢٣ ميجا + هامش
        val free = try { updateDir(this).usableSpace } catch (t: Throwable) { 0L }
        val need = info.size + 120L * 1024 * 1024
        Log.i("mushaf", "[mushaf] update space free=" + free + " need=" + need)
        if (info.size > 0 && free in 1 until need) {
            msgDialog("مساحة مش كافية",
                "محتاج " + ar(((need - free) / (1024 * 1024)).toInt()) + " ميجا زيادة عشان ينزّل التحديث. " +
                "فضّي شوية صور أو تطبيقات وجرّب تاني — مفيش أي حاجة اتنزّلت.")
            return
        }
        downloading = true
        // لو فيه جزء نازل من مرة فاتت، النسبة تبدأ من مكانه مش من صفر
        val part = File(cacheDir, "update.apk.part")
        val already = if (part.exists() && info.size > 0)
            (part.length() * 100 / info.size).toInt().coerceIn(0, 100) else 0
        val bar = android.app.ProgressDialog(this).apply {
            setTitle("بنزّل النسخة الجديدة")
            setMessage(ar(already) + "٪" + if (already > 0) " (بيكمّل من مكان ما وقف)" else "")
            setCancelable(false)
            show()
        }
        Thread {
            val resuming = already > 0
            val f = Updater.download(this, info) { p ->
                runOnUiThread {
                    bar.setMessage(ar(p) + "٪" + if (resuming) " (بيكمّل من مكان ما وقف)" else "")
                }
            }
            runOnUiThread {
                downloading = false
                try { bar.dismiss() } catch (t: Throwable) { }
                if (f == null) {
                    Log.w("mushaf", "[mushaf] update error=download returned null")
                    AlertDialog.Builder(this).setTitle("التنزيل ما كمّلش")
                        .setMessage("التنزيل وقف قبل ما يخلص (شوف اللوج: update error=). " +
                            "اضغط «حاول تاني» وهيكمّل من المكان اللي وقف عنده، مش من الأول.")
                        .setPositiveButton("حاول تاني") { _, _ -> downloadUpdate(info) }
                        .setNegativeButton("✕ بعدين", null).show().also { d -> styleDialog(d) }
                    return@runOnUiThread
                }
                Log.i("mushaf", "[mushaf] update ready path=" + f.absolutePath + " bytes=" + f.length())
                val r = Updater.installViaSession(this, f)
                if (r != "ok") {
                    Log.w("mushaf", "[mushaf] update error=install " + r)
                    AlertDialog.Builder(this).setTitle("التثبيت ما اشتغلش")
                        .setMessage("النسخة اتنزّلت وتحققت، بس المثبّت رفضها:\n" + r +
                            "\n\nالملف محفوظ، فلو ضغطت «حاول تاني» مش هينزّل من الأول.")
                        .setPositiveButton("حاول تاني") { _, _ -> downloadUpdate(info) }
                        .setNegativeButton("✕ بعدين", null).show().also { d -> styleDialog(d) }
                }
            }
        }.start()
    }

    /** فحص تشخيصي: بيشغّل محرك التسميع على مقطع جوه التطبيق، من غير مايك. */
    private fun asrSelfTest() {
        toast("بجرّب المحرك…")
        Thread {
            var msg: String
            try {
                val f = File(cacheDir, "asr_test.wav")
                assets.open("asr/test.wav").use { ins ->
                    f.outputStream().use { out -> ins.copyTo(out) }
                }
                val t0 = System.currentTimeMillis()
                AsrLive.load(this)                    // تحميل المحرك والموديل
                val loadMs = System.currentTimeMillis() - t0
                val t1 = System.currentTimeMillis()
                val heard = AsrLive.transcribeFile(this, f)
                val ms = System.currentTimeMillis() - t1
                val expPh = QuranPhonemes.wordsOf(1, 1, 1)
                val exp = if (expPh.isNotEmpty()) expPh else WordMatch.words(data.ayahText(1, 1))
                val bad = WordMatch.mismatch(exp, WordMatch.words(heard))
                val wrong = bad.count { it }
                msg = "سمع: " + heard +
                    "\n\nالمتوقع: " + exp.joinToString(" ") +
                    "\n\nكلمات مش متطابقة: " + ar(wrong) + " من " + ar(exp.size) +
                    "\nوقت التحميل: " + ar((loadMs / 1000).toInt()) + " ثانية" +
                    "\nوقت التعرّف: " + ar((ms / 1000).toInt()) + " ثانية" +
                    "\nعدد المعالجات: " + ar(Runtime.getRuntime().availableProcessors())
            } catch (t: Throwable) {
                Log.w("mushaf", "[mushaf] asr self-test failed", t)
                msg = "المحرك مش شغال على الجهاز ده. التسميع محتاج يتجرّب على موبايل تاني."
            }
            val m = msg
            runOnUiThread {
                AlertDialog.Builder(this).setTitle("فحص التسميع").setMessage(m)
                    .setPositiveButton("تمام", null).show().also { d -> styleDialog(d) }
            }
        }.start()
    }

    /**
     * صفحة صورة بتتفتح فوق كل حاجة (الغلاف / الضهر) — الصورة زي ما هي بنسبتها، من غير قص.
     */
    private fun showSheet(asset: String, onClose: () -> Unit) {
        val box = FrameLayout(this).apply { setBackgroundColor(Color.rgb(9, 31, 29)) }
        val bmp = try {
            val ins = assets.open(asset)
            val b = android.graphics.BitmapFactory.decodeStream(ins)
            ins.close()
            b
        } catch (t: Throwable) { null }
        if (bmp != null) {
            val iv = android.widget.ImageView(this).apply {
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setImageBitmap(bmp)
            }
            box.addView(iv, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val hint = TextView(this).apply {
            text = "اضغط في أي مكان"
            setTextColor(Color.rgb(0xC8, 0xB4, 0x78))
            textSize = 13f
            gravity = Gravity.CENTER
            alpha = 0.8f
        }
        box.addView(hint, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM
            bottomMargin = dp(30)
        })
        box.isClickable = true
        box.setOnClickListener {
            closeSheet()
            onClose()
        }
        sheetView = box
        // الشاشة تفضل مفتوحة طول ما الغلاف/الضهر مفتوحين
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        rootHost.addView(box, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        animIn(box); wirePress(box)
    }

    private fun closeSheet() {
        val sv = sheetView
        sheetView = null
        if (sv != null) fadeOutRemove(sv)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** زر الرجوع يقفل الغلاف/الضهر بدل ما يقفل التطبيق. */
    override fun onBackPressed() {
        if (adhkarView != null) {
            confirmExitAdhkar()
            return
        }
        if (smartOverlay != null) {
            Log.i("mushaf", "[mushaf] back -> close smart overlay")
            closeSmart()
            return
        }
        if (menuDialog?.isShowing == true) {
            try { menuDialog?.dismiss() } catch (t: Throwable) { }
            menuDialog = null
            return
        }
        if (sheetView != null) {
            closeSheet()
            return
        }
        if (panelView != null) {
            closePanel()
            return
        }
        if (tasmi3 != null) {
            closeTasmi3()
            return
        }
        // ضغطة رجوع واحدة بتسأل قبل الخروج
        AlertDialog.Builder(this)
            .setMessage("انت فعلاً عايز تخرج من المصحف؟")
            .setPositiveButton("أيوة اخرج") { _, _ ->
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
            .setNegativeButton("لأ", null)
            .show().also { d -> styleDialog(d) }
    }

    /** أول ما التطبيق يفتح: الغلاف، وبعدين الضهر، وبعدين المصحف. */
    private fun showCover() {
        showSheet("cover.jpg") {
            showSheet("back.jpg") { }
        }
    }

    /** رسالة مقروءة (Dialog) بدل Toast — عشان تتقرا على الشاشات الكبيرة وفي الفحص الآلي. */
    private fun msgDialog(title: String, body: String, positive: String, onOk: () -> Unit) {
        try {
            AlertDialog.Builder(this).setTitle(title).setMessage(body)
                .setPositiveButton(positive) { _, _ -> onOk() }
                .setNegativeButton("إلغاء", null)
                .show().also { d -> styleDialog(d) }
        } catch (t: Throwable) {
            toast(body)
        }
    }

    private fun msgDialog(title: String, body: String) {
        try {
            AlertDialog.Builder(this).setTitle(title).setMessage(body)
                .setPositiveButton("تمام", null).show().also { d -> styleDialog(d) }
        } catch (t: Throwable) {
            toast(body)
        }
    }

    /**
     * الإشعارات: نطلب إذن الإشعارات أول تشغيل (أندرويد ١٣+)، وبعدها فحص يومي
     * لملف الرسائل — مرة واحدة كل ٢٤ ساعة عند فتح التطبيق.
     */
    private fun setupNotices() {
        val np = getSharedPreferences("mushaf", MODE_PRIVATE)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !np.getBoolean("notif_asked", false)) {
            np.edit().putBoolean("notif_asked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8)
            return
        }
        if (Notices.canNotify(this) && Notices.shouldCheck(np)) Notices.check(this)
    }
    // ---------- شاشتا أول تشغيل: تعريف بالمصحف + دعاء. مرة واحدة بس بعد التثبيت ----------
    private fun firstRunDone(): Boolean =
        getSharedPreferences("mushaf_first", MODE_PRIVATE).getBoolean("first_run_done", false)

    private fun markFirstRunDone() {
        getSharedPreferences("mushaf_first", MODE_PRIVATE).edit()
            .putBoolean("first_run_done", true).apply()
        Log.i("mushaf", "[mushaf] first_run_done=1")
    }

    private fun obText(t: String, size: Float, col: Int, bold: Boolean = false,
                       gravity: Int = Gravity.CENTER, lh: Float = 1.35f): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            typeface = if (bold) cairoBold else cairo
            setTextColor(col)
            this.gravity = gravity
            setLineSpacing(0f, lh)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    private fun obButton(t: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = t
        textSize = 17.5f
        typeface = cairoBold
        gravity = Gravity.CENTER
        // نص الزرار غامق دايمًا: الخلفية ذهبية في كل الثيمات
        setTextColor(Color.rgb(0x0A, 0x0F, 0x24))
        background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(Palette.tokens(this@MainActivity).gold)
        }
        setPadding(dp(12), 0, dp(12), 0)
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54))
    }

    private fun showOnboarding(startScreen: Int = 1) {
        // ألوان الأونبوردينج من الباليت
        val navy = Palette.tokens(this).bg1
        val gold = goldInk
        val soft = inkSoft

        val overlay = FrameLayout(this).apply { setBackgroundColor(navy) }
        // الأونبوردينج على الارتفاع المرئي بالظبط (من غير شريط النظام)
        val visH = resources.displayMetrics.heightPixels
        val obH = if (visH > 0 && visH <= rootHost.height) visH else (rootHost.height - navInsetPx())
        rootHost.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { gravity = Gravity.TOP })
        // الارتفاع النهائي = قاعدة الشريط السفلي (آخر بكسل مرئي فعلي)، مش تخمين
        overlay.post {
            val barBottom = bottomBar.top + bottomBar.height
            if (false) {
                (overlay.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                    lp.height = barBottom
                    overlay.layoutParams = lp
                    overlay.requestLayout()
                }
            }
            overlay.post {
                val b1 = overlay.findViewWithTag<View>("obBtn")
                Log.i("mushaf", "[mushaf] onboarding overlay H=" + overlay.height + " visible=" + obH +
                    " barBottom=" + barBottom + " btnBottom=" + ((b1?.top ?: -1) + (b1?.height ?: 0)))
            }
        }

        fun col(top: Int = 0, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
                weight: Float = 0f): LinearLayout.LayoutParams =
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h, weight).apply {
                topMargin = dp(top)
            }

        fun close() {
            markFirstRunDone()
            try { rootHost.removeView(overlay) } catch (t: Throwable) { }
            show(0)
        }

        // ---------- الشاشة الأولى ----------
        val one = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // البادنج بقى على عمود المحتوى، عشان الزرار ياخد عرض الشاشة كامل
            setBackgroundColor(navy)
        }
        val oneCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(6))
        }
        val cover = try {
            assets.open("cover.jpg").use { android.graphics.BitmapFactory.decodeStream(it) }
        } catch (t: Throwable) { null }
        if (cover != null) {
            oneCol.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageBitmap(cover)
            }, col(0, dp(196)))
        }
        oneCol.addView(obText("مصحف الشمرلي (مصحفي)", 26f, gold, true), col(8))
        oneCol.addView(obText("كل اللي موجود فيه:", 15.5f, soft), col(4))

        val feats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val features = listOf(
            "الصفحة كاملة زي المطبوع، من غير قص ولا قطع سطر",
            "فهرس الأجزاء وفهرس السور",
            "علامة حفظ لكل صفحة",
            "التفسير والإعراب لكل آية",
            "التحفيظ: تكرار، سرعة، وتأخير بين الآيات",
            "التسميع بالمايك مع تلوين الكلمات (تجريبي)",
            "الورد اليومي ومتابعة الإنجاز",
            "تحديث النسخة من جوه التطبيق")
        for (f in features) feats.addView(obText("• " + f, 13.5f, soft, gravity = Gravity.START), col(4))
        oneCol.addView(feats, col(4))
        oneCol.addView(obText("المصحف ده نسخة تجريبية", 15.5f, gold, true), col(10))
        oneCol.addView(obText("إنتاج شركة شو (متخصصين في تصميم برامج الحسابات والكاشير ومواقع الويب سايت)", 10.5f, gold, true), col(2))
        oneCol.addView(obText("تطوير إسلام طارق عبد المؤمن", 10.5f, soft), col(1))

        // ---------- الشاشة التانية ----------
        val two = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // البادنج على عمود المحتوى
            setBackgroundColor(navy)
        }
        val twoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(6))
        }
        twoCol.addView(obText("برجاء الدعاء", 30f, gold, true), col(0))
        twoCol.addView(obText("اللهم ارحم موتانا", 17.5f, soft), col(10))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(0x22, 0xC8, 0xB4, 0x78))
                setStroke(dp(1), Color.argb(0x66, 0xC8, 0xB4, 0x78))
            }
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        card.addView(obText("صدقة جارية على روح", 20f, gold, true), col(0))
        val names = listOf(
            "الحاج عبد المؤمن السبع",
            "الشيخ علي حسن إبراهيم مكاوي",
            "الحاج محمد عبد المؤمن السبع",
            "الأستاذ أحمد عبد المؤمن السبع",
            "الأستاذ أحمد محمد عبد المؤمن السبع",
            "الحاجة هنية مصطفى حسن الدنف")
        for (n in names) card.addView(obText(n, 15.5f, soft, gravity = Gravity.START), col(8))
        twoCol.addView(card, col(16))
        twoCol.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }, col(0, 0, 1f))

        // ---------- الشاشة التالتة: كلام المراجعين ----------
        val three = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(navy)
        }
        val threeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(30), dp(22), dp(10))
        }
        threeCol.addView(obText(
            "هذه النسخة تجريبية خاصة بالمراجعين والمتخصصين فقط، يُرجى عدم تداولها حتى تتم المراجعة واعتمادها، ثم نزول النسخة الأخيرة بكامل المميزات.",
            18f, soft), col(0))
        threeCol.addView(obText("إنتاج شركة شو (متخصصين في تصميم برامج الحسابات والكاشير ومواقع الويب سايت)", 13.5f, gold, true), col(28))
        threeCol.addView(obText("تطوير إسلام طارق عبد المؤمن", 13.5f, soft), col(4))
        threeCol.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }, col(0, 0, 1f))
        three.addView(threeCol, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun swap(next: LinearLayout) {
            overlay.removeAllViews()
            overlay.addView(next, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            next.post {
                Log.i("mushaf", "[mushaf] onboarding screen " + next.width + "x" + next.height)
            }
        }

        val b1 = obButton("فهمت كل المميزات اللي موجودة فيه") {
            Log.i("mushaf", "[mushaf] onboarding next -> dua")
            swap(two)
        }
        val b2 = obButton("متابعة") {
            Log.i("mushaf", "[mushaf] onboarding next -> reviewers")
            swap(three)
        }
        val b3 = obButton("ادخل المصحف") {
            Log.i("mushaf", "[mushaf] onboarding done -> cover")
            close()
        }
        val oneScroll = ScrollView(this).apply { addView(oneCol) }
        one.addView(oneScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // الشاشة بتقبل تمرير لو الكلام مش داخل على شاشة صغيرة
        val twoScroll = ScrollView(this).apply { addView(twoCol) }
        two.addView(twoScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        b1.tag = "obBtn"
        one.addView(b1, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply { bottomMargin = dp(8) })
        two.addView(b2, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply { bottomMargin = dp(8) })
        three.addView(b3, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply { bottomMargin = dp(8) })

        when (startScreen) {
            2 -> swap(two)
            3 -> swap(three)
            else -> swap(one)
        }
        one.post {
            Log.i("mushaf", "[mushaf] onboarding btn1=" + b1.width + "x" + b1.height +
                " top=" + b1.top + " screen=" + one.width + "x" + one.height)
        }
        Log.i("mushaf", "[mushaf] onboarding shown (first run)")
    }

    /** ارتفاع شريط تنقل النظام بالبكسل: فرق مقاس الشاشة الكامل عن مقاس النافذة المرئي. */
    private fun navInsetPx(): Int = try {
        var d = 0
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val wm = getSystemService(android.view.WindowManager::class.java)
            val full = wm.currentWindowMetrics.bounds.height()
            val vis = resources.displayMetrics.heightPixels
            d = full - vis
            if (d <= 0) {
                d = wm.currentWindowMetrics.windowInsets
                    .getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            }
        }
        if (d < 0) 0 else d
    } catch (t: Throwable) { 0 }

    /** يضمن إن ضلع الروت السفلي = آخر بكسل مرئي، مهما كانت حسابات النظام. */
    private var navInsetApplied = -1
    /** ارتفاع شريط الحالة — الشاشات الكاملة بتزقّ محتواها تحته بدل ما يتاكل */
    private var statusInsetTop = 0

    /**
     * مساحة آمنة أعلى الشاشات الكاملة بعد edge-to-edge.
     * لو الجذر FrameLayout (زي المعلم الذكي بخلفيته المتدرجة) بنزوّد حشوة الـScrollView جوّاه
     * عشان الخلفية تفضل مالية الشاشة من أول بكسل. غير كده الحشوة على الجذر نفسه.
     */
    private fun applySafeTop(v: android.view.View) {
        try {
            val t = if (statusInsetTop > 0) statusInsetTop else dp(24)
            if (v is android.widget.FrameLayout) {
                val sv = findScroll(v)
                if (sv != null) {
                    sv.setPadding(sv.paddingLeft, sv.paddingTop + t, sv.paddingRight, sv.paddingBottom)
                    if (sv is android.widget.ScrollView) sv.clipToPadding = false
                    Log.i("mushaf", "[mushaf] safeTop scroll pad=" + t)
                    return
                }
            }
            v.setPadding(v.paddingLeft, t, v.paddingRight, v.paddingBottom)
            Log.i("mushaf", "[mushaf] safeTop root pad=" + t)
        } catch (th: Throwable) { }
    }

    private fun findScroll(v: android.view.View): android.view.View? {
        if (v is android.widget.ScrollView) return v
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) findScroll(v.getChildAt(i))?.let { return it }
        }
        return null
    }
    /** true لما نكون بنرسم ورا شريط النظام (edge-to-edge) */
    private var edgeToEdge = false
    /** الآية المظللة على الصفحة الحالية (٠ = مفيش). */
    private var hlPage = -1
    private var hlSurah = 0
    private var hlAyah = 0

    /** الشريط السفلي يمتد جوه منطقة شريط تنقل النظام: ارتفاعه + الحشوة = نفس المساحة */
    private fun applyNavToBar(nav: Int) {
        navInsetApplied = nav
        if (::root.isInitialized && root.paddingBottom != 0) root.setPadding(0, root.paddingTop, 0, 0)
        if (!::bottomBar.isInitialized) return
        val lp = bottomBar.layoutParams
        lp.height = dp(58) + nav + dp(6)
        bottomBar.layoutParams = lp
        bottomBar.setPadding(0, 0, 0, nav)
        bottomBar.requestLayout()
        // آخر سطر بكسل: بنقيس مكان آخر الشريط على الشاشة بالبكسل ونكمّل الفرق
        bottomBar.post {
            try {
                val loc = IntArray(2)
                bottomBar.getLocationOnScreen(loc)
                val bottom = loc[1] + bottomBar.height
                val sh = realScreenHeight()
                val gap = sh - bottom
                if (gap > 0) {
                    val lp2 = bottomBar.layoutParams
                    lp2.height = lp2.height + gap
                    bottomBar.layoutParams = lp2
                    bottomBar.requestLayout()
                    Log.i("mushaf", "[mushaf] bar fill gap=" + gap + " h=" + lp2.height +
                        " screen=" + sh + " bottom=" + bottom)
                } else {
                    Log.i("mushaf", "[mushaf] bar fill gap=" + gap + " screen=" + sh + " bottom=" + bottom)
                }
            } catch (t: Throwable) { }
        }
        // أي سطر بكسل تحت الشريط يبقى بلون الشريط نفسه، مش لون الورق
        try { root.setBackgroundColor(Palette.tokens(this).barBg) } catch (t: Throwable) { }
        syncBarFill()
        Log.i("mushaf", "[mushaf] bar bg=0x" + Integer.toHexString(
            Palette.tokens(this).barBg) + " navInset=" + nav + " barH=" + lp.height)
    }

    private fun enforceBottomInset() {
        if (!::rootHost.isInitialized || !::root.isInitialized) return
        val vis = resources.displayMetrics.heightPixels
        val diff = rootHost.height - vis
        Log.i("mushaf", "[mushaf] bar fix rootHost=" + rootHost.height + " visible=" + vis +
            " diff=" + diff + " pad=" + root.paddingBottom)
        if (diff > 0 && navInsetApplied != diff) {
            applyNavToBar(diff)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun oval(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

}

/** علامة الحفظ: شكل ribbon بسنّة تحت. */
class BookmarkMark(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(214, 51, 108) }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        path.reset()
        path.moveTo(0f, 0f)
        path.lineTo(w, 0f)
        path.lineTo(w, h)
        path.lineTo(w / 2f, h * 0.74f)
        path.lineTo(0f, h)
        path.close()
        canvas.drawPath(path, paint)
    }
}
