package com.clockalarm.app;

import android.app.Application;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 記錄當機原因：下次打開 App 時會顯示，方便回報 */
public class App extends Application {
    static File crashFile(android.content.Context c) { return new File(c.getFilesDir(), "crash.txt"); }

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                    + "  Android " + Build.VERSION.RELEASE + " (" + Build.VERSION.SDK_INT + ")  " + Build.MANUFACTURER + " " + Build.MODEL
                    + "  thread=" + t.getName());
                e.printStackTrace(pw);
                pw.flush();
                try (FileOutputStream o = new FileOutputStream(crashFile(this))) { o.write(sw.toString().getBytes("UTF-8")); }
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
        });
    }
}
