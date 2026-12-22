package com.mushaf.coretest;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mushaf.reader.core.MushafCore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class ProbeActivity extends Activity {
    private static final String TAG = "MUSHAF_PROBE";
    private final StringBuilder log = new StringBuilder();

    private void say(String s) {
        Log.i(TAG, s);
        log.append(s).append("\n\n");
    }

    private void unpack(String name, File dir) throws Exception {
        InputStream in = getAssets().open(name);
        File out = new File(dir, name);
        OutputStream os = new FileOutputStream(out);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        os.close();
        in.close();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        File dir = new File(getFilesDir(), "data");
        dir.mkdirs();
        try {
            System.loadLibrary("mushaf_core_jni");
            say("load=ok");
            say("version=" + MushafCore.version());
            unpack("quran_uthmani.txt", dir);
            unpack("surah_pages.json", dir);
            long h = MushafCore.open(dir.getAbsolutePath());
            say("open=" + h);
            say("state=" + MushafCore.call(h, "GET", "/api/state", ""));
            String q = MushafCore.call(h, "GET", "/api/quran/1", "");
            say("quran1=" + (q.length() > 300 ? q.substring(0, 300) : q));
            say("prayers=" + MushafCore.call(h, "GET",
                "/api/prayers?lat=30.68&lon=31.30&tz=2&y=2026&m=12&d=22&now=13.9", ""));
            say("hijri=" + MushafCore.call(h, "GET", "/api/hijri?y=2026&m=12&d=22", ""));
            say("imsakiya=" + MushafCore.call(h, "GET",
                "/api/imsakiya?city=1&method=0&off=0&tz=2&y=2026&m=12&d=22&now=13.9", ""));
            say("tasmee=" + MushafCore.call(h, "POST", "/api/tasmee/align",
                "\u0625\u0650\u064a\u0651\u064e\u0627\u0643\u064e \u0646\u064e\u0639\u0652\u0628\u064f\u062f\u064f \u0648\u064e\u0625\u0650\u064a\u0651\u064e\u0627\u0643\u064e \u0646\u064e\u0633\u0652\u062a\u064e\u0639\u0650\u064a\u0646\u064f\n---\n\u0625\u064a\u0627\u0643 \u0646\u0639\u0628\u062f"));
            MushafCore.close(h);
            say("after_close=" + MushafCore.call(h, "GET", "/api/health", ""));
        } catch (Throwable t) {
            say("FAILED " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        TextView tv = new TextView(this);
        tv.setTextSize(13);
        tv.setGravity(Gravity.START);
        tv.setText(log.toString());
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        setContentView(sv);
    }
}
