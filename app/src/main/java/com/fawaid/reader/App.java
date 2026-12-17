package com.fawaid.reader;

import android.app.Application;
import android.content.Context;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Keeps the last error so the app can show it, since we can't read the device's logs. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            log(this, e);
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    static void log(Context c, Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        logText(c, sw.toString());
    }

    static void logText(Context c, String s) {
        String stamp = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US).format(new Date());
        String msg = stamp + "\n" + s;
        if (msg.length() > 3000) msg = msg.substring(0, 3000);
        c.getSharedPreferences(Store.PREFS, 0).edit().putString("lastError", msg).commit();
    }
}
