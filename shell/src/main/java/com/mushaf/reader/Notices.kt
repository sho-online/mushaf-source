package com.mushaf.reader

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * إشعارات الرسائل: ملف notices.json عندنا، التطبيق بيقراه مرة كل يوم (عند الفتح).
 *
 * قواعد متفق عليها:
 * - كل رسالة ليها id ونص وتاريخ، والملف مرتّب من الأقدم للأحدث.
 * - لو فيه رسائل id بتاعها ما اتعرضش → **آخر رسالة واحدة بس** هي اللي تطلع إشعار،
 *   والباقي بيتعلّم كمقروء (مفيش رشة إشعارات قديمة).
 * - أي فشل (مفيش نت، الملف مش موجود، صيغة غلط) → مفيش أي حاجة بتحصل، والمصحف شغال عادي.
 */
object Notices {

    const val JSON_URL =
        "https://raw.githubusercontent.com/sho-online/sho-downloads/main/notices.json"

    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun shouldCheck(p: SharedPreferences): Boolean =
        System.currentTimeMillis() - p.getLong("notices_checked", 0L) > DAY_MS

    fun canNotify(ctx: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33)
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        else true

    /** بيقرا الملف، ولو فيه جديد بيطلع إشعار لآخر رسالة. بيرجع بسرعة، والشغل على خيط خلفي. */
    fun check(ctx: Context) {
        val p = ctx.getSharedPreferences("mushaf", Context.MODE_PRIVATE)
        p.edit().putLong("notices_checked", System.currentTimeMillis()).apply()
        if (!canNotify(ctx)) return
        Thread {
            val body = fetch() ?: return@Thread
            val list = try {
                JSONArray(body)
            } catch (t: Throwable) {
                return@Thread
            }
            val seen = p.getStringSet("notices_seen", emptySet()) ?: emptySet()
            val unseen = ArrayList<Pair<String, String>>()
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                val text = o.optString("text", "")
                if (id.isEmpty() || text.isEmpty()) continue
                if (!seen.contains(id)) unseen.add(Pair(id, text))
            }
            if (unseen.isEmpty()) return@Thread
            val newest = unseen[unseen.size - 1]
            notifyNow(ctx, newest.first, newest.second)
            val all = HashSet(seen)
            for (u in unseen) all.add(u.first)
            p.edit().putStringSet("notices_seen", all).apply()
        }.start()
    }

    private fun fetch(): String? {
        var c: HttpURLConnection? = null
        try {
            var u = URL(JSON_URL)
            var hops = 0
            while (true) {
                c = (u.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 10000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "mushaf-android")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val code = c.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = c.getHeaderField("Location") ?: return null
                    if (hops++ > 3) return null
                    u = URL(loc)
                    continue
                }
                if (code != 200) return null
                return c.inputStream.bufferedReader().use { it.readText() }
            }
        } catch (t: Throwable) {
            return null
        } finally {
            try { c?.disconnect() } catch (t: Throwable) { }
        }
    }

    /** إشعار من برّه (المعلم الذكي) — نفس القناة والنمط. */
    fun teacherNotify(ctx: Context, id: String, text: String) = notifyNow(ctx, id, text)

    private fun notifyNow(ctx: Context, id: String, text: String) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel("mushaf_notice", "إشعارات المصحف",
                        NotificationManager.IMPORTANCE_DEFAULT))
            }
            val b = if (android.os.Build.VERSION.SDK_INT >= 26)
                android.app.Notification.Builder(ctx, "mushaf_notice")
            else
                @Suppress("DEPRECATION") android.app.Notification.Builder(ctx)
            b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("مصحف الشمرلي")
                .setContentText(text)
                .setStyle(android.app.Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
            // الضغط على الإشعار يفتح التطبيق على المصحف
            val intent = android.content.Intent(ctx, MainActivity::class.java).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = android.app.PendingIntent.getActivity(
                ctx, 0, intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE)
            b.setContentIntent(pi)
            nm.notify(id.hashCode(), b.build())
        } catch (t: Throwable) {
        }
    }
}
