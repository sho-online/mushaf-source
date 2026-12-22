package com.mushaf.reader

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/**
 * الصوتيات: السيرة النبوية وقصص الأنبياء بصوت د. طارق السويدان.
 * البيانات من assets/audio_series.json — نفس ملف نسخة الويب بالحرف.
 */
object AudioSeries {

    class Ep(val n: Int, val title: String, val url: String, val minutes: Int)

    private var cache: Map<String, List<Ep>>? = null

    fun all(ctx: Context): Map<String, List<Ep>> {
        cache?.let { return it }
        val out = HashMap<String, List<Ep>>()
        try {
            val raw = ctx.assets.open("audio_series.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            for (key in root.keys()) {
                val arr = root.optJSONArray(key) ?: continue
                val list = ArrayList<Ep>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url", "")
                    if (url.isEmpty()) continue
                    list.add(Ep(o.optInt("n", i + 1), o.optString("title", ""), url,
                        o.optInt("minutes", 0)))
                }
                out[key] = list
            }
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] audio_series load failed", t)
        }
        cache = out
        Log.i("mushaf", "[mushaf] audio_series loaded " +
            out.entries.joinToString { it.key + "=" + it.value.size })
        return out
    }
}

/** شاشة الصوتيات — السيرة / الأنبياء. */
fun MainActivity.openAudioSeries() {
    val host = window.decorView.findViewById<ViewGroup>(android.R.id.content) ?: return
    fun px(v: Int) = (v * resources.displayMetrics.density).toInt()
    val boldFace: android.graphics.Typeface = try {
        android.graphics.Typeface.create(
            android.graphics.Typeface.createFromAsset(assets, "fonts/Cairo.ttf"),
            android.graphics.Typeface.BOLD)
    } catch (t: Throwable) { android.graphics.Typeface.DEFAULT_BOLD }

    val data = AudioSeries.all(this)
    val seerah = data["seerah"] ?: emptyList()
    val prophets = data["prophets"] ?: emptyList()
    if (seerah.isEmpty() && prophets.isEmpty()) {
        android.widget.Toast.makeText(this, "الصوتيات مش متاحة", android.widget.Toast.LENGTH_SHORT).show()
        return
    }

    val bg = Color.rgb(0x0C, 0x2A, 0x21)
    val panel = Color.rgb(0x12, 0x33, 0x29)
    val card = Color.rgb(0xF7, 0xF1, 0xE1)
    val ink = Color.rgb(0x1B, 0x1B, 0x1B)
    val dim = Color.rgb(0x6B, 0x66, 0x58)
    val mint = Color.rgb(0x5F, 0xD9, 0xB0)
    val mintInk = Color.rgb(0x07, 0x24, 0x1C)
    val soft = Color.rgb(0xD8, 0xE8, 0xE0)

    fun round(r: Int, c: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = px(r).toFloat(); setColor(c)
    }

    fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t; textSize = size; setTextColor(color)
            textDirection = View.TEXT_DIRECTION_RTL
            if (bold) typeface = boldFace
            includeFontPadding = false
        }

    var tab = 0
    var playing: String = ""
    var player: android.media.MediaPlayer? = null

    val overlay = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(bg)
        setPadding(px(14), px(14), px(14), px(10))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        isClickable = true
    }

    val head = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(tv("السيرة والأنبياء · صوت", 18f, Color.WHITE, true),
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val close = tv("✕", 20f, soft, true).apply {
        gravity = Gravity.CENTER
        background = round(14, panel)
        setPadding(px(10), px(4), px(10), px(4))
        isClickable = true
        setOnClickListener {
            try { player?.stop(); player?.release() } catch (t: Throwable) { }
            player = null
            try { host.removeView(overlay) } catch (t: Throwable) { }
            Log.i("mushaf", "[mushaf] audio series closed")
        }
    }
    head.addView(close, LinearLayout.LayoutParams(px(42), px(38)))
    overlay.addView(head)

    val sub = tv("د. طارق السويدان · " + Imsakiya.arNum(seerah.size) + " حلقة سيرة · " +
        Imsakiya.arNum(prophets.size) + " حلقة أنبياء", 12f, soft)
    sub.setPadding(0, px(6), 0, px(8))
    overlay.addView(sub)

    val tabsRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(0, 0, 0, px(8))
    }
    val tabViews = ArrayList<TextView>()
    var paintTabs: () -> Unit = { }
    var render: () -> Unit = { }

    for ((i, name) in arrayOf("السيرة", "الأنبياء").withIndex()) {
        val t = tv(name, 13f, soft, true).apply {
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

    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, px(2), 0, px(10))
    }
    overlay.addView(ScrollView(this).apply { isFillViewport = true; addView(content) },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    fun play(ep: AudioSeries.Ep) {
        try {
            if (playing == ep.url) {
                player?.stop(); player?.release(); player = null; playing = ""
                render(); return
            }
            player?.let { try { it.stop(); it.release() } catch (t: Throwable) { } }
            val mp = android.media.MediaPlayer()
            mp.setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(ep.url)
            mp.setOnPreparedListener {
                it.start()
                playing = ep.url
                android.widget.Toast.makeText(this, "بيشتغل: " + ep.title,
                    android.widget.Toast.LENGTH_SHORT).show()
                Log.i("mushaf", "[mushaf] audio play n=" + ep.n + " url=" + ep.url)
                render()
            }
            mp.setOnCompletionListener { playing = ""; render() }
            mp.setOnErrorListener { _, w, e ->
                Log.w("mushaf", "[mushaf] audio error what=" + w + " extra=" + e)
                playing = ""
                android.widget.Toast.makeText(this, "مش قادر أشغّل الحلقة",
                    android.widget.Toast.LENGTH_SHORT).show()
                render(); true
            }
            mp.prepareAsync()
            player = mp
        } catch (t: Throwable) {
            Log.w("mushaf", "[mushaf] audio play failed", t)
        }
    }

    render = {
        content.removeAllViews()
        val list = if (tab == 0) seerah else prophets
        val cardBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(20, card)
            setPadding(px(12), px(8), px(12), px(8))
        }
        for (ep in list) {
            val on = playing == ep.url
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(2), px(10), px(2), px(10))
                isClickable = true
                if (on) background = round(12, Color.rgb(0xE4, 0xF7, 0xEF))
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(Imsakiya.arNum(ep.n) + ". " + ep.title, 13f, ink, true))
            if (ep.minutes > 0) col.addView(tv(Imsakiya.arNum(ep.minutes) + " دقيقة", 11f, dim))
            r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(tv(if (on) "■" else "▶", 15f, if (on) mintInk else dim, true))
            r.setOnClickListener { play(ep) }
            cardBox.addView(r)
        }
        content.addView(cardBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    paintTabs()
    render()
    host.addView(overlay, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    Log.i("mushaf", "[mushaf] audio series open")
}
