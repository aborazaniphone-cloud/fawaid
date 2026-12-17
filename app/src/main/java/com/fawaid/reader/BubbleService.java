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
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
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
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.ByteBuffer;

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

    TextView bubble;
    WindowManager.LayoutParams bp;
    View cropRoot;
    boolean busy = false;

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
        startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        if (intent == null || mp != null) return START_NOT_STICKY;
        int code = intent.getIntExtra("code", Activity.RESULT_CANCELED);
        Intent data = intent.getParcelableExtra("data");
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY; }
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mp = mpm.getMediaProjection(code, data);
            mp.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { ui.post(BubbleService.this::stopSelf); }
            }, ui);
            startCapture();
            showBubble();
            running = true;
        } catch (Exception e) {
            toast("ما قدرت أشغل التصوير: " + e.getMessage());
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

    DisplayMetrics metrics() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    void startCapture() {
        DisplayMetrics dm = metrics();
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

    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    // ---------- floating bubble ----------
    void showBubble() {
        bubble = new TextView(this);
        bubble.setText("✎");
        bubble.setTextSize(26);
        bubble.setTextColor(Color.BLACK);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setShape(GradientDrawable.OVAL);
        bgd.setColor(Color.WHITE);
        bgd.setStroke(dp(3), Color.BLACK);
        bubble.setBackground(bgd);

        int size = dp(58);
        bp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        int[] pos = {getSharedPreferences(Store.PREFS, 0).getInt("bx", dp(8)),
                getSharedPreferences(Store.PREFS, 0).getInt("by", dp(200))};
        bp.x = pos[0]; bp.y = pos[1];

        bubble.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int ox, oy; long t0; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY(); ox = bp.x; oy = bp.y;
                        t0 = SystemClock.uptimeMillis(); moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float mx = e.getRawX() - dx, my = e.getRawY() - dy;
                        if (Math.abs(mx) > dp(8) || Math.abs(my) > dp(8)) moved = true;
                        if (moved) { bp.x = ox + (int) mx; bp.y = oy + (int) my; wm.updateViewLayout(bubble, bp); }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            getSharedPreferences(Store.PREFS, 0).edit().putInt("bx", bp.x).putInt("by", bp.y).apply();
                        } else if (SystemClock.uptimeMillis() - t0 > 600) {
                            Intent i = new Intent(BubbleService.this, MainActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(i);
                        } else capture();
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bp);
    }

    void capture() {
        if (busy) return;
        busy = true;
        bubble.setVisibility(View.INVISIBLE);
        // e-ink needs a moment to redraw the page without the bubble
        ui.postDelayed(() -> {
            Bitmap b = null;
            try { b = grab(); } catch (Exception ignored) { }
            if (b == null) {
                bubble.setVisibility(View.VISIBLE);
                busy = false;
                toast("ما وصلت صورة الشاشة، حرّك الصفحة شوي وجرّب مرة ثانية");
                return;
            }
            showCrop(b);
        }, 700);
    }

    // ---------- crop screen ----------
    void showCrop(Bitmap shot) {
        FrameLayout root = new FrameLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                    closeCrop(); return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        CropView cv = new CropView(this, shot);
        root.addView(cv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(Color.WHITE);
        bd.setStroke(dp(2), Color.BLACK);
        bar.setBackground(bd);

        TextView hint = new TextView(this);
        hint.setText("اسحب بإصبعك مربع حول الفائدة، أو شغّل القلم وظلّل عليها");
        hint.setTextColor(Color.BLACK);
        hint.setTextSize(14);
        bar.addView(hint);

        EditText book = new EditText(this);
        book.setSingleLine(true);
        book.setTextSize(17);
        book.setTextColor(Color.BLACK);
        book.setHint("اسم الكتاب");
        String cur = getSharedPreferences(Store.PREFS, 0).getString("book", "");
        book.setText(cur);
        bar.addView(book);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button save = btn("حفظ"), penB = btn("قلم"), undo = btn("تراجع"), move = btn("↕"), cancel = btn("إلغاء");
        save.setTypeface(null, android.graphics.Typeface.BOLD);
        for (Button b : new Button[]{save, penB, undo, move, cancel})
            row.addView(b, new LinearLayout.LayoutParams(0, dp(52), b == move ? 0.6f : 1f));
        bar.addView(row);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(bar, blp);

        penB.setOnClickListener(v -> {
            cv.pen = !cv.pen;
            penB.setText(cv.pen ? "تحديد" : "قلم");
            hint.setText(cv.pen ? "القلم شغّال: ظلّل بإصبعك على الكلام" : "اسحب بإصبعك مربع حول الفائدة");
        });
        undo.setOnClickListener(v -> cv.undo());
        move.setOnClickListener(v -> {
            blp.gravity = blp.gravity == Gravity.BOTTOM ? Gravity.TOP : Gravity.BOTTOM;
            bar.setLayoutParams(blp);
        });
        cancel.setOnClickListener(v -> closeCrop());
        save.setOnClickListener(v -> {
            String name = Store.clean(book.getText().toString());
            if (name.isEmpty()) { book.setError("اكتب اسم الكتاب"); return; }
            Store.setCurrentBook(this, name);
            Bitmap out = cv.result();
            closeCrop();
            bgH.post(() -> {
                try {
                    Store.saveClip(this, out, name);
                    int n = 0;
                    java.util.List<android.net.Uri> l = Store.books(this).get(name);
                    if (l != null) n = l.size();
                    toast("انحفظت ✓ " + name + " (" + n + ")");
                } catch (Exception e) {
                    toast("ما انحفظت: " + e.getMessage());
                } finally { out.recycle(); }
            });
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        cropRoot = root;
        wm.addView(root, lp);
    }

    Button btn(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(Color.BLACK);
        return b;
    }

    void closeCrop() {
        if (cropRoot != null) {
            try { wm.removeView(cropRoot); } catch (Exception ignored) { }
            cropRoot = null;
        }
        if (bubble != null) bubble.setVisibility(View.VISIBLE);
        busy = false;
    }

    void toast(String s) {
        ui.post(() -> Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show());
    }

    @Override public void onDestroy() {
        running = false;
        closeCrop();
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) { } bubble = null; }
        if (vd != null) vd.release();
        synchronized (lock) { if (latest != null) { latest.close(); latest = null; } }
        if (reader != null) reader.close();
        if (mp != null) { try { mp.stop(); } catch (Exception ignored) { } mp = null; }
        bg.quitSafely();
        super.onDestroy();
    }

    static void stop(Context c) { c.stopService(new Intent(c, BubbleService.class)); }
}
