package com.fawaid.reader;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Downloads the latest build from the GitHub release and installs it if it is newer. */
public class Updater {
    static final String URL_APK =
            "https://github.com/aborazaniphone-cloud/fawaid/releases/download/fawaid-latest/Fawaid.apk";

    static void check(Activity a) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "اسمح لـ«فوائد» بتثبيت التطبيقات، وارجع اضغط تحديث", Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.getPackageName())));
            return;
        }
        Toast.makeText(a, "جاري البحث عن تحديث…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File f = new File(a.getCacheDir(), "update.apk");
                download(f);
                PackageInfo neu = a.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                PackageInfo cur = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
                if (neu == null) throw new Exception("الملف ما انقرأ");
                if (neu.getLongVersionCode() <= cur.getLongVersionCode()) {
                    a.runOnUiThread(() -> Toast.makeText(a, "عندك آخر نسخة ✓ (" + cur.versionName + ")", Toast.LENGTH_LONG).show());
                    return;
                }
                a.runOnUiThread(() -> Toast.makeText(a, "فيه نسخة جديدة " + neu.versionName + "، جاري التثبيت…", Toast.LENGTH_LONG).show());
                install(a, f);
            } catch (Exception e) {
                App.log(a, e);
                a.runOnUiThread(() -> Toast.makeText(a, "ما قدرت أحدّث: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    static void download(File out) throws Exception {
        String u = URL_APK;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                u = new URL(new URL(u), c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            return;
        }
        throw new Exception("too many redirects");
    }

    static void install(Context c, File apk) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream os = s.openWrite("fawaid.apk", 0, apk.length())) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                s.fsync(os);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent done = PendingIntent.getBroadcast(c, id,
                    new Intent(c, Result.class).setPackage(c.getPackageName()), flags);
            s.commit(done.getIntentSender());
        }
    }

    /** Gets the installer's answer: asks the user to confirm, or reports a failure. */
    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(confirm);
                }
            } else if (st != PackageInstaller.STATUS_SUCCESS) {
                String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                App.logText(c, "update failed: " + st + " " + m);
                Toast.makeText(c, "ما تم التحديث: " + m, Toast.LENGTH_LONG).show();
            }
        }
    }
}
