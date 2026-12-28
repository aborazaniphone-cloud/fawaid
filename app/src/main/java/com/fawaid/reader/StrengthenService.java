package com.fawaid.reader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaScannerConnection;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;

import java.io.File;
import java.io.FileOutputStream;

/** Rewrites a faded PDF as a new one with black, thicker text. Runs in the background with a progress notification. */
public class StrengthenService extends Service {
    static volatile String status = "";      // shown in the books screen
    static volatile boolean busy = false;
    static volatile boolean cancel = false;

    static String outName(File in) {
        String n = in.getName();
        if (n.toLowerCase().endsWith(".pdf")) n = n.substring(0, n.length() - 4);
        return n + " - واضح.pdf";
    }

    static void start(Context c, File pdf, int level) {
        Intent i = new Intent(c, StrengthenService.class).putExtra("path", pdf.getAbsolutePath()).putExtra("level", level);
        c.startForegroundService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    NotificationManager nm;

    Notification note(String text, int done, int total) {
        PendingIntent pi = PendingIntent.getActivity(this, 1, new Intent(this, DeviceBooksActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, "s")
                .setContentTitle("تقوية الكتاب")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentIntent(pi)
                .setOnlyAlertOnce(true)
                .setOngoing(total > 0 && done < total);
        if (total > 0) b.setProgress(total, done, false);
        return b.build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("s", "تقوية الكتب", NotificationManager.IMPORTANCE_LOW));
        try {
            startForeground(2, note("يبدأ…", 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (Exception e) { App.log(this, e); stopSelf(); return START_NOT_STICKY; }
        if (intent == null || busy) return START_NOT_STICKY;
        String path = intent.getStringExtra("path");
        int level = intent.getIntExtra("level", 1);
        busy = true;
        cancel = false;
        new Thread(() -> {
            PowerManager.WakeLock wl = ((PowerManager) getSystemService(POWER_SERVICE))
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fawaid:strengthen");
            wl.acquire(3 * 60 * 60 * 1000L);
            try {
                run(new File(path), level);
            } catch (Throwable t) {
                App.log(this, t);
                status = "ما تمت التقوية: " + t.getMessage();
                nm.notify(3, note(status, 0, 0));
            } finally {
                wl.release();
                busy = false;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        }).start();
        return START_NOT_STICKY;
    }

    void run(File in, int level) throws Exception {
        File out = new File(in.getParentFile(), outName(in));
        File tmp = new File(in.getParentFile(), "." + out.getName() + ".tmp");
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(in, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(fd)) {
            int n = r.getPageCount();
            PdfDocument doc = new PdfDocument();
            Paint draw = new Paint(Paint.FILTER_BITMAP_FLAG);
            Bitmap bmp = null;
            int[] px = null;
            for (int i = 0; i < n; i++) {
                if (cancel) { doc.close(); status = "انلغت التقوية"; nm.notify(3, note(status, 0, 0)); return; }
                status = in.getName() + ": صفحة " + (i + 1) + " من " + n;
                if (i % 2 == 0) nm.notify(2, note(status, i, n));
                try (PdfRenderer.Page p = r.openPage(i)) {
                    int pw = p.getWidth(), ph = p.getHeight();
                    int W = 1400, H = Math.max(1, Math.round(W * (float) ph / pw));
                    if (bmp == null || bmp.getWidth() != W || bmp.getHeight() != H) {
                        if (bmp != null) bmp.recycle();
                        bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                        px = new int[W * H];
                    }
                    bmp.eraseColor(Color.WHITE);
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    bmp.getPixels(px, 0, W, 0, 0, W, H);
                    strengthen(px, W, H, level);
                    bmp.setPixels(px, 0, W, 0, 0, W, H);
                    PdfDocument.Page op = doc.startPage(new PdfDocument.PageInfo.Builder(pw, ph, i + 1).create());
                    Canvas cv = op.getCanvas();
                    cv.drawColor(Color.WHITE);
                    cv.drawBitmap(bmp, null, new Rect(0, 0, pw, ph), draw);
                    doc.finishPage(op);
                }
            }
            status = "يحفظ الملف…";
            nm.notify(2, note(status, n, n));
            try (FileOutputStream os = new FileOutputStream(tmp)) { doc.writeTo(os); }
            doc.close();
            if (bmp != null) bmp.recycle();
        }
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) throw new Exception("ما قدرت أحفظ الملف");
        MediaScannerConnection.scanFile(this, new String[]{out.getAbsolutePath()}, new String[]{"application/pdf"}, null);
        status = "تم ✓ " + out.getName();
        nm.notify(3, note("تم ✓ الملف الجديد: " + out.getName(), 0, 0));
    }

    /** grey + strong contrast (paper stays white), then thicken dark strokes with a min filter */
    static void strengthen(int[] px, int W, int H, int level) {
        float k = level >= 2 ? 3.0f : 2.0f;
        int[] lut = new int[256];
        for (int g = 0; g < 256; g++) lut[g] = Math.max(0, Math.min(255, Math.round(k * g + (1 - k) * 235)));
        int[] g = new int[W * H];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            g[i] = lut[(((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8];
        }
        int lo = level >= 2 ? -1 : 0, hi = 1;     // window: 2 px (strong) or 3 px (stronger)
        int[] t = new int[W * H];
        for (int y = 0; y < H; y++) {
            int row = y * W;
            for (int x = 0; x < W; x++) {
                int m = 255;
                for (int d = lo; d <= hi; d++) {
                    int xx = x + d;
                    if (xx >= 0 && xx < W) { int v = g[row + xx]; if (v < m) m = v; }
                }
                t[row + x] = m;
            }
        }
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int m = 255;
                for (int d = lo; d <= hi; d++) {
                    int yy = y + d;
                    if (yy >= 0 && yy < H) { int v = t[yy * W + x]; if (v < m) m = v; }
                }
                px[y * W + x] = 0xFF000000 | (m << 16) | (m << 8) | m;
            }
        }
    }
}
