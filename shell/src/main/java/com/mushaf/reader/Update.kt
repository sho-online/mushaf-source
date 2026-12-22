package com.mushaf.reader

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * بيقدّم ملف الـAPK المنزّل لمُثبّت أندرويد.
 * من غير androidx (مفيش Gradle)، فبنعمل provider صغير بدل FileProvider.
 */
/** بيستقبل نتيجة جلسة PackageInstaller ويكتبها عشان الواجهة تعرضها. */
class InstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra("android.content.pm.extra.STATUS", -999)
        val msg = intent.getStringExtra("android.content.pm.extra.STATUS_MESSAGE") ?: ""
        android.util.Log.i("mushaf", "[mushaf] update session status=" + status + " msg=" + msg)
        ctx.getSharedPreferences("mushaf_update", Context.MODE_PRIVATE).edit()
            .putInt("lastStatus", status).putString("lastMsg", msg)
            .putLong("lastAt", System.currentTimeMillis()).apply()
    }
}

/** مجلد التحديث الدائم: بيتفضّى بس لما التطبيق يتمسح، مش زي الكاش. */
fun updateDir(ctx: Context): File {
    val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
    val d = File(base, "update")
    if (!d.exists()) d.mkdirs()
    return d
}

class ApkProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("no context")
        val name = uri.lastPathSegment ?: "update.apk"
        val primary = File(updateDir(ctx), name)
        val f = if (primary.exists()) primary else File(ctx.cacheDir, name)
        android.util.Log.i("mushaf", "[mushaf] update provider open=" + f.absolutePath +
            " exists=" + f.exists() + " bytes=" + f.length())
        if (!f.exists()) throw FileNotFoundException(f.absolutePath)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0
}

/** زرار التحديث: بيقرا أحدث إصدار منشور على GitHub، ينزّله، ويفتح مُثبّت أندرويد. */
object Updater {

    // لينك ثابت: أي إصدار جديد بيتعلن بإنه ينزل كـrelease في المستودع ده
    private const val API =
        "https://api.github.com/repos/sho-online/sho-downloads/releases/latest"

    class Info(val version: Int, val url: String, val size: Long, val sha256: String,
               val name: String = "")

    fun currentVersion(ctx: Context): Int = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode
    } catch (t: Throwable) {
        0
    }

    /**
     * أحدث نسخة منشورة. بندوّر في قائمة الإصدارات كلها (٣٠ الأخيرة) وناخد أعلى version
     * بين اللي مش draft ومش prerelease — مش بس /releases/latest، لأن جيت هَب ساعات
     * بيرجّع نسخة قديمة في latest (created_at بتاع التاج مش وقت النشر).
     */
    fun latest(): Info? = fromVersionJson() ?: fromList() ?: fromLatest()

    private fun infoFrom(o: org.json.JSONObject): Info? {
        val tag = o.optString("tag_name", "")
        val ver = Regex("(\\d+)").findAll(tag).lastOrNull()?.value?.toIntOrNull() ?: 0
        if (ver <= 0) return null
        val arr = o.optJSONArray("assets") ?: return null
        if (arr.length() == 0) return null
        // الاسم المتوقع للنسخة الكاملة. أي أصل تاني (-debug / -uicheck / -asrcheck)
        // بيتشال خالص — قبل كده كان بياخد آخر أصل مش debug، ولو الترتيب اتغيّر
        // كان ممكن ينزّل نسخة الفحص (بدون موديل تسميع) بدل النسخة الكاملة.
        val want = "mushaf-v" + ver + ".apk"
        var exact: Info? = null
        var biggest: Info? = null
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val name = a.optString("name", "")
            if (!name.endsWith(".apk", true)) continue
            val low = name.lowercase()
            if (low.contains("-debug") || low.contains("-uicheck") ||
                low.contains("-asrcheck") || low.contains("-preview")) continue
            val url = a.optString("browser_download_url", "")
            if (url.isEmpty()) continue
            val size = a.optLong("size", 0L)
            val digest = a.optString("digest", "")
            val sha = if (digest.startsWith("sha256:")) digest.substring(7) else ""
            val info = Info(ver, url, size, sha, name)
            if (name.equals(want, true)) exact = info
            else if (biggest == null || size > biggest.size) biggest = info
        }
        val pick = exact ?: biggest
        android.util.Log.i("mushaf", "[mushaf] update asset tag=" + tag +
            " pick=" + (pick?.name ?: "-") + " size=" + (pick?.size ?: 0) +
            " exact=" + (exact != null))
        return pick
    }

    private fun get(url: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("User-Agent", "mushaf-android")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (c.responseCode != 200) null
            else c.inputStream.bufferedReader().use { it.readText() }
        } catch (t: Throwable) {
            null
        } finally {
            try { c?.disconnect() } catch (t: Throwable) { }
        }
    }

    /**
     * القناة الرسمية: إصدار غير prerelease فيه أصل `version.json`.
     * الرقم بيتقرأ من الملف نفسه مش من التاج — تاج القناة `mushaf` من غير رقم،
     * وقراءة الرقم من التاج كانت بتخلي القناة تتحسب نسخة ٠ وتتجاهل خالص.
     * الأرقام جوه الملف بتتولد من الـAPK نفسه (versionCode + الحجم + sha256).
     */
    private fun fromVersionJson(): Info? {
        val body = get("https://api.github.com/repos/sho-online/sho-downloads/releases?per_page=30")
            ?: return null
        return try {
            val arr = org.json.JSONArray(body)
            var best: Info? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optBoolean("draft")) continue
                if (o.optBoolean("prerelease")) continue
                val assets = o.optJSONArray("assets") ?: continue
                var metaUrl: String? = null
                val apks = HashMap<String, org.json.JSONObject>()
                for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    val nm = a.optString("name", "")
                    if (nm.equals("version.json", true)) {
                        metaUrl = a.optString("browser_download_url", "")
                    } else if (nm.endsWith(".apk", true)) {
                        apks[nm.lowercase()] = a
                    }
                }
                val mu = metaUrl ?: continue
                if (mu.isEmpty()) continue
                val meta = get(mu) ?: continue
                val mo = org.json.JSONObject(meta)
                val ver = mo.optInt("versionCode", 0)
                if (ver <= 0) continue
                val apkName = mo.optString("apk", "").ifEmpty { "mushaf.apk" }
                val a = apks[apkName.lowercase()] ?: apks["mushaf.apk"] ?: continue
                val url = a.optString("browser_download_url", "")
                if (url.isEmpty()) continue
                val size = mo.optLong("size", 0L).takeIf { it > 0 } ?: a.optLong("size", 0L)
                val sha = mo.optString("sha256", "").lowercase()
                val info = Info(ver, url, size, sha, a.optString("name", apkName))
                android.util.Log.i("mushaf", "[mushaf] update channel json ver=" + ver +
                    " apk=" + info.name + " size=" + size +
                    " sha=" + (if (sha.isEmpty()) "-" else sha.take(12)))
                if (best == null || info.version > best.version) best = info
            }
            best
        } catch (t: Throwable) {
            null
        }
    }

    private fun fromList(): Info? {
        val body = get("https://api.github.com/repos/sho-online/sho-downloads/releases?per_page=30")
            ?: return null
        return try {
            val arr = org.json.JSONArray(body)
            var best: Info? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optBoolean("draft")) continue
                // prerelease بتوصل بس لو في وصفها علامة BETA-OK — تحكم كامل في اللي يتنزّل للمستخدم
                if (o.optBoolean("prerelease") &&
                    !o.optString("body", "").contains("BETA-OK")) continue
                val info = infoFrom(o) ?: continue
                if (best == null || info.version > best.version) best = info
            }
            android.util.Log.i("mushaf", "[mushaf] update list best=" + (best?.version ?: -1))
            best
        } catch (t: Throwable) {
            null
        }
    }

    private fun fromLatest(): Info? {
        val body = get(API) ?: return null
        return try {
            infoFrom(org.json.JSONObject(body))
        } catch (t: Throwable) {
            null
        }
    }

    /** رقم النسخة جوه ملف الـAPK نفسه (مش من الاسم ولا من الـAPI). */
    fun archiveVersion(ctx: Context, f: File): Int = try {
        @Suppress("DEPRECATION")
        val pi = ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)
        if (pi == null || pi.packageName != ctx.packageName) -1
        else pi.versionCode
    } catch (t: Throwable) {
        -1
    }

    fun md5(f: File): String {
        val md = MessageDigest.getInstance("MD5")
        f.inputStream().use { ins ->
            val b = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(b)
                if (n <= 0) break
                md.update(b, 0, n)
            }
        }
        val sb = StringBuilder()
        for (x in md.digest()) sb.append(String.format(java.util.Locale.US, "%02x", x))
        return sb.toString()
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val b = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(b)
                if (n <= 0) break
                md.update(b, 0, n)
            }
        }
        val sb = StringBuilder()
        for (x in md.digest()) sb.append(String.format(java.util.Locale.US, "%02x", x))
        return sb.toString()
    }

    /** بينزّل الـAPK في الكاش ويتأكد من البصمة. بيرجّع null لو فشل. */
    /** عائق قبل التثبيت: عنوان + رسالة بأرقام حقيقية + هل الحل في إعدادات التثبيت */
    class Blocker(val title: String, val body: String, val installSettings: Boolean)

    private fun arNum(n: Long): String {
        val d = "٠١٢٣٤٥٦٧٨٩"
        val sb = StringBuilder()
        for (c in n.toString()) sb.append(if (c in '0'..'9') d[c - '0'] else c)
        return sb.toString()
    }

    private fun mb(b: Long): String = arNum(Math.max(0L, b / (1024L * 1024L)))

    /**
     * فحوصات ما قبل التثبيت — بترجع أول عائق بلغة واضحة وأرقام حقيقية، أو null لو كله تمام.
     * الترتيب: إصدار أندرويد → مساحة → إذن التثبيت.
     */
    fun precheck(ctx: Context, info: Info): Blocker? {
        // ١) أقل إصدار أندرويد مدعوم
        if (android.os.Build.VERSION.SDK_INT < 24) {
            return Blocker("إصدار أندرويد قديم",
                "التطبيق محتاج أندرويد ٧٫٠ (API ٢٤) أو أحدث.\n" +
                "جهازك: أندرويد " + android.os.Build.VERSION.RELEASE +
                " (API " + arNum(android.os.Build.VERSION.SDK_INT.toLong()) + ").\n" +
                "مش هينفع يثبّت التحديث على الإصدار ده.", false)
        }
        // ٢) مساحة فاضية كافية: حجم الملف + هامش ١٢٠ ميجا
        val free = try { updateDir(ctx).usableSpace } catch (t: Throwable) { 0L }
        val need = if (info.size > 0) info.size + 120L * 1024L * 1024L else 0L
        android.util.Log.i("mushaf", "[mushaf] update precheck space free=" + free +
            " need=" + need + " apk=" + info.size)
        if (need > 0 && free in 1 until need) {
            return Blocker("مساحة مش كافية",
                "محتاج " + mb(need) + " ميجا فاضية (التحديث " + mb(info.size) + " ميجا + هامش).\n" +
                "المتاح عندك: " + mb(free) + " ميجا.\n" +
                "فضّي " + mb(need - free) + " ميجا وجرّب تاني — مفيش أي حاجة اتنزّلت.", false)
        }
        // ٣) إذن التثبيت من مصادر غير معروفة
        if (!canInstall(ctx)) {
            return Blocker("محتاج إذن التثبيت",
                "قبل التنزيل لازم تسمح للمصحف إنه يثبّت: فعّل «تثبيت تطبيقات غير معروفة» للمصحف.\n" +
                "بعد ما ترجع اضغط «تحديث» تاني — هيكمّل من مكان ما وقف مش من الأول.", true)
        }
        return null
    }

    /** الاتصال متاح؟ تحذير بس، مش منع. */
    fun online(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val n = cm.activeNetwork
        n != null && (cm.getNetworkCapabilities(n)?.hasCapability(
            android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
    } catch (t: Throwable) { true }

    /** هل التطبيق مسموح له يفتح شاشة التثبيت؟ */
    fun canInstall(ctx: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 26) ctx.packageManager.canRequestPackageInstalls() else true

    /** يودّي المستخدم على شاشة «تثبيت تطبيقات غير معروفة» للتطبيق ده. */
    fun openInstallSettings(ctx: Context) {
        try {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (t: Throwable) { }
    }

    /** ملف نازل قبل كده ومطابق للحجم والبصمة — يتستخدم بدل تنزيل جديد. */
    fun readyFile(ctx: Context, info: Info): File? {
        val out = File(updateDir(ctx), "update-v" + info.version + ".apk")
        if (!out.exists()) return null
        if (info.size > 0 && out.length() != info.size) return null
        if (info.sha256.isNotEmpty() && !sha256(out).equals(info.sha256, true)) return null
        return out
    }

    /**
     * بينزّل الـAPK في الكاش.
     * - لو الملف نازل كامل ومطابق → بيرجّعه على طول (مفيش تنزيل تاني).
     * - لو نازل نصّه → بيكمّل بـRange من المكان اللي وقف عنده.
     */
    fun download(ctx: Context, info: Info, onProgress: (Int) -> Unit): File? {
        readyFile(ctx, info)?.let { return it }
        val dir = updateDir(ctx)
        // اسم الملف مربوط بالنسخة: ملف ناقص من نسخة قديمة مايخلطش مع الجديدة
        val out = File(dir, "update-v" + info.version + ".apk")
        val part = File(dir, "update-v" + info.version + ".apk.part")
        try {
            dir.listFiles()?.forEach { f ->
                val n = f.name
                if (n.startsWith("update") && !n.contains("v" + info.version)) f.delete()
            }
        } catch (t: Throwable) { }
        var start = if (part.exists()) part.length() else 0L
        if (info.size > 0 && start >= info.size) { part.delete(); start = 0 }
        var c: HttpURLConnection? = null
        try {
            fun open(u: String): HttpURLConnection =
                (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "mushaf-android")
                    if (start > 0) setRequestProperty("Range", "bytes=" + start + "-")
                }
            var conn = open(info.url)
            c = conn
            var code = conn.responseCode
            var hops = 0
            while ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && hops < 5) {
                val loc = conn.getHeaderField("Location") ?: return null
                conn = open(loc)
                code = conn.responseCode
                hops++
            }
            val resuming = (code == 206 && start > 0)
            if (code != 200 && code != 206) return null
            if (!resuming) start = 0
            val total = info.size.takeIf { it > 0 } ?: (conn.contentLengthLong + start)
            FileOutputStream(part, resuming).use { fos ->
                conn.inputStream.use { ins ->
                    val b = ByteArray(1 shl 16)
                    var done = start
                    var last = -1
                    while (true) {
                        val n = ins.read(b)
                        if (n <= 0) break
                        fos.write(b, 0, n)
                        done += n
                        if (total > 0) {
                            val pc = (done * 100 / total).toInt()
                            if (pc != last) { last = pc; onProgress(pc) }
                        }
                    }
                }
            }
            if (total > 0 && part.length() != total) {
                android.util.Log.w("mushaf", "[mushaf] update error=size mismatch got=" +
                    part.length() + " want=" + total)
                return null
            }
            if (out.exists()) out.delete()
            if (!part.renameTo(out)) {
                android.util.Log.w("mushaf", "[mushaf] update error=rename failed " + part.absolutePath)
                return null
            }
            android.util.Log.i("mushaf", "[mushaf] update download path=" + out.absolutePath +
                " bytes=" + out.length() + " md5=" + md5(out))
            if (info.size > 0 && out.length() != info.size) {
                android.util.Log.w("mushaf", "[mushaf] update verify fail size")
                out.delete()
                return null
            }
            if (info.sha256.isNotEmpty() && !sha256(out).equals(info.sha256, true)) {
                android.util.Log.w("mushaf", "[mushaf] update verify fail sha256")
                out.delete()
                return null
            }
            android.util.Log.i("mushaf", "[mushaf] update verify ok bytes=" + out.length() +
                " sha256=" + (info.sha256.isNotEmpty()))
            // أهم فحص: الملف اللي نزل فعلًا لازم يكون نفس رقم النسخة المعلن
            val av = archiveVersion(ctx, out)
            android.util.Log.i("mushaf", "[mushaf] update apk version want=" + info.version +
                " got=" + av + " name=" + info.name)
            if (av > 0 && av != info.version) {
                android.util.Log.w("mushaf", "[mushaf] update verify fail version got=" + av +
                    " want=" + info.version)
                out.delete()
                return null
            }
            return out
        } catch (t: Throwable) {
            return null
        } finally {
            try { c?.disconnect() } catch (t: Throwable) { }
        }
    }

    /** بيفتح شاشة التثبيت. بيرجّع false لو الإذن مش متاح. */
    /** تثبيت بجلسة PackageInstaller — بيرجّع نتيجة مفصّلة بدل intent أعمى. */
    fun installViaSession(ctx: Context, apk: File): String {
        return try {
            val pi = ctx.packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            val id = pi.createSession(params)
            pi.openSession(id).use { session ->
                apk.inputStream().use { ins ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        ins.copyTo(out, 1 shl 16)
                        session.fsync(out)
                    }
                }
                val cb = Intent(ctx, InstallReceiver::class.java)
                val flags = if (android.os.Build.VERSION.SDK_INT >= 31)
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                else android.app.PendingIntent.FLAG_UPDATE_CURRENT
                val pend = android.app.PendingIntent.getBroadcast(ctx, id, cb, flags)
                session.commit(pend.intentSender)
            }
            android.util.Log.i("mushaf", "[mushaf] update install session committed apk=" +
                apk.absolutePath + " bytes=" + apk.length())
            "ok"
        } catch (t: Throwable) {
            android.util.Log.w("mushaf", "[mushaf] update error=session " + t, t)
            t.javaClass.simpleName + ": " + (t.message ?: "")
        }
    }

    /** SHA-256 لشهادة توقيع التطبيق الشغّال أو لملف APK — نفس الدالة للاتنين. */
    private fun signerSha(ctx: Context, path: String?): String {
        val pm = ctx.packageManager
        val flags = 0x08000000 // GET_SIGNING_CERTIFICATES
        try {
            val pi = if (path == null) pm.getPackageInfo(ctx.packageName, flags)
                     else pm.getPackageArchiveInfo(path, flags)
            val si = pi?.signingInfo
            val certs = si?.apkContentsSigners
            if (certs != null && certs.isNotEmpty()) {
                val d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(certs[0].toByteArray())
                val sb = StringBuilder()
                for (x in d) sb.append(String.format(java.util.Locale.US, "%02x", x))
                return sb.toString()
            }
        } catch (t: Throwable) { }
        return ""
    }

    /**
     * التوقيع لازم يطابق اللي متسطّب، وإلا التركيب هيفشل — أو الأسوأ، المستخدم
     * يمسح التطبيق ويخسر حفظه. بنتحقق بعد التنزيل وقبل فتح المثبّت.
     */
    fun signatureOk(ctx: Context, apk: File): Boolean {
        val mine = signerSha(ctx, null)
        val theirs = signerSha(ctx, apk.absolutePath)
        android.util.Log.i("mushaf", "[mushaf] update sign mine=" + mine + " apk=" + theirs)
        return mine.isNotEmpty() && mine == theirs
    }

    fun install(ctx: Context, apk: File): Boolean {
        // ١) التوقيع: نفس مفتاح التطبيق الشغّال
        if (!signatureOk(ctx, apk)) {
            android.util.Log.w("mushaf", "[mushaf] update refused: signature mismatch " + apk.name)
            try { apk.delete() } catch (t: Throwable) { }
            return false
        }
        // ٢) رقم النسخة جوه الملف أعلى من الحالي
        val av = archiveVersion(ctx, apk)
        val cv = currentVersion(ctx)
        if (av <= cv) {
            android.util.Log.w("mushaf", "[mushaf] update refused: version " + av + " <= " + cv)
            try { apk.delete() } catch (t: Throwable) { }
            return false
        }
        if (!canInstall(ctx)) {
            android.util.Log.w("mushaf", "[mushaf] update error=no install permission")
            openInstallSettings(ctx)
            return false
        }
        val uri = Uri.parse("content://com.mushaf.reader.apk/" + apk.name)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            android.util.Log.i("mushaf", "[mushaf] update install intent=" + uri +
                " file=" + apk.absolutePath + " bytes=" + apk.length())
            ctx.startActivity(i)
            true
        } catch (t: Throwable) {
            android.util.Log.w("mushaf", "[mushaf] update error=" + t, t)
            false
        }
    }
}
