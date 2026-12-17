package com.fawaid.reader;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.nio.ByteBuffer;

/** Fallback mode (no accessibility): screen capture through MediaProjection. */
public class BubbleService extends Service {
    static volatile boolean running = false;

    WindowManager wm;
    Handler ui;
    HandlerThread bg;
    Handler bgH;
    MediaProjection mp;
    VirtualDisplay vd;
    ImageReader reader;
    final Object lock = new Object();
    Image latest;
    Overlay overlay;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        ui = new Handler(Looper.getMainLooper());
        bg = new HandlerThread("cap");
        bg.start();
        bgH = new Handler(bg.getLooper());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } catch (Exception e) {
            App.log(this, e);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null || mp != null) return START_NOT_STICKY;
        int code = intent.getIntExtra("code", Activity.RESULT_CANCELED);
        Intent data = intent.getParcelableExtra("data");
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY; }
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mp = mpm.getMediaProjection(code, data);
            mp.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() {
                    App.logText(BubbleService.this, "screen capture was stopped by the system");
                    ui.post(BubbleService.this::stopSelf);
                }
            }, ui);
            startCapture();
            overlay = new Overlay(this, wm, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, this::grabAsync);
            overlay.showBubble();
            running = true;
        } catch (Exception e) {
            App.log(this, e);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    Notification note() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("b", "الفقاعة", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "b")
                .setContentTitle("فوائد شغّال")
                .setContentText("اضغط الفقاعة لحفظ فائدة")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    void startCapture() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(r -> {
            Image img = null;
            try { img = r.acquireLatestImage(); } catch (Exception ignored) { }
            if (img == null) return;
            synchronized (lock) {
                if (latest != null) latest.close();
                latest = img;
            }
        }, bgH);
        vd = mp.createVirtualDisplay("fawaid", dm.widthPixels, dm.heightPixels, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, bgH);
    }

    void grabAsync(Overlay.Callback cb) {
        Bitmap b = null;
        try { b = grab(); } catch (Exception e) { App.log(this, e); }
        cb.done(b);
    }

    Bitmap grab() {
        synchronized (lock) {
            if (latest == null) return null;
            Image.Plane p = latest.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            buf.rewind();
            int ps = p.getPixelStride(), rs = p.getRowStride();
            int w = latest.getWidth(), h = latest.getHeight();
            Bitmap full = Bitmap.createBitmap(rs / ps, h, Bitmap.Config.ARGB_8888);
            full.copyPixelsFromBuffer(buf);
            if (full.getWidth() == w) return full;
            Bitmap out = Bitmap.createBitmap(full, 0, 0, w, h);
            full.recycle();
            return out;
        }
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // keep running when the app is swiped away from recents
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        running = false;
        if (overlay != null) overlay.destroy();
        if (vd != null) vd.release();
        synchronized (lock) { if (latest != null) { latest.close(); latest = null; } }
        if (reader != null) reader.close();
        if (mp != null) { try { mp.stop(); } catch (Exception ignored) { } mp = null; }
        bg.quitSafely();
        super.onDestroy();
    }

    static void stop(Context c) { c.stopService(new Intent(c, BubbleService.class)); }
}
