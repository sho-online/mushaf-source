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
