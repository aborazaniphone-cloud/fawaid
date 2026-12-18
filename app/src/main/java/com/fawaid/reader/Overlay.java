package com.fawaid.reader;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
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

import java.util.List;

/** The floating bubble and the crop screen. Shared by the accessibility service and the screen-capture service. */
public class Overlay {
    public interface Grabber { void grab(Callback cb); }
    public interface Callback { void done(Bitmap b); }
    /** returns {book title or null, page or null} read from the reader's screen */
    public interface Detector { String[] detect(); }
    public interface TextCallback { void done(String s); }
    public interface PageReader { void read(Bitmap shot, TextCallback cb); }

    final Context ctx;
    final WindowManager wm;
    final int type;
    final Grabber grabber;
    final Handler ui = new Handler(Looper.getMainLooper());
    final HandlerThread bg = new HandlerThread("save");
    final Handler bgH;

    TextView bubble;
    WindowManager.LayoutParams bp;
    View cropRoot;
    boolean busy = false;
    Detector detector;
    String detTitle, detPage, detSrc;
    PageReader pageReader;

    Overlay(Context ctx, WindowManager wm, int type, Grabber grabber) {
        this.ctx = ctx;
        this.wm = wm;
        this.type = type;
        this.grabber = grabber;
        bg.start();
        bgH = new Handler(bg.getLooper());
    }

    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    void showBubble() {
        if (bubble != null) return;
        bubble = new TextView(ctx);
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
        bp = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = ctx.getSharedPreferences(Store.PREFS, 0).getInt("bx", dp(8));
        bp.y = ctx.getSharedPreferences(Store.PREFS, 0).getInt("by", dp(200));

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
                            ctx.getSharedPreferences(Store.PREFS, 0).edit().putInt("bx", bp.x).putInt("by", bp.y).apply();
                        } else if (SystemClock.uptimeMillis() - t0 > 600) {
                            Intent i = new Intent(ctx, MainActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            ctx.startActivity(i);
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
        detTitle = null; detPage = null; detSrc = null;
        if (detector != null) {
            try {
                String[] d = detector.detect();
                if (d != null) { detTitle = d[0]; detPage = d[1]; detSrc = d.length > 2 ? d[2] : null; }
            } catch (Exception e) { App.log(ctx, e); }
        }
        bubble.setVisibility(View.INVISIBLE);
        // e-ink needs a moment to redraw the page without the bubble
        ui.postDelayed(() -> grabber.grab(b -> ui.post(() -> {
            if (b == null) {
                if (bubble != null) bubble.setVisibility(View.VISIBLE);
                busy = false;
                toast("ما وصلت صورة الشاشة، جرّب مرة ثانية");
                return;
            }
            try { showCrop(b); } catch (Exception e) { App.log(ctx, e); closeCrop(); toast("صار خطأ: " + e); }
        })), 600);
    }

    void showCrop(Bitmap shot) {
        FrameLayout root = new FrameLayout(ctx) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                    closeCrop(); return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        CropView cv = new CropView(ctx, shot);
        root.addView(cv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(Color.WHITE);
        bd.setStroke(dp(2), Color.BLACK);
        bar.setBackground(bd);

        TextView hint = new TextView(ctx);
        hint.setText("اسحب بإصبعك مربع حول الفائدة، أو شغّل القلم وظلّل عليها");
        hint.setTextColor(Color.BLACK);
        hint.setTextSize(14);
        bar.addView(hint);

        LinearLayout info = new LinearLayout(ctx);
        info.setOrientation(LinearLayout.HORIZONTAL);
        EditText book = new EditText(ctx);
        book.setSingleLine(true);
        book.setTextSize(17);
        book.setTextColor(Color.BLACK);
        book.setHint("اسم الكتاب");
        String autoBook = detTitle != null ? detTitle : ctx.getSharedPreferences(Store.PREFS, 0).getString("book", "");
        book.setText(autoBook);
        EditText page = new EditText(ctx);
        page.setSingleLine(true);
        page.setTextSize(17);
        page.setTextColor(Color.BLACK);
        page.setHint("صفحة");
        page.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if (detPage != null) page.setText(detPage);
        info.addView(book, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(page, new LinearLayout.LayoutParams(dp(90), ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.addView(info);
        String bookNote = detTitle == null ? "اكتب اسم الكتاب أو اختره تحت"
                : "remembered".equals(detSrc) ? "⚠ تأكد إن هذا هو الكتاب" : "الكتاب انلقط ✓";
        hint.setText(bookNote + "  •  اسحب مربع حول الفائدة، أو شغّل القلم");
        if (detPage == null && pageReader != null) {
            page.setHint("يقرأ…");
            pageReader.read(shot, p -> ui.post(() -> {
                page.setHint("صفحة");
                if (p != null && page.getText().toString().trim().isEmpty()) page.setText(p);
            }));
        }

        // one-tap switch between the books you read lately
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(ctx);
        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (String r : Store.recentBooks(ctx)) {
            if (r.equals(autoBook)) continue;
            Button chip = btn(r.length() > 22 ? r.substring(0, 22) + "…" : r);
            chip.setTextSize(14);
            chip.setOnClickListener(v -> book.setText(r));
            chips.addView(chip);
        }
        if (chips.getChildCount() > 0) { hs.addView(chips); bar.addView(hs); }

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button save = btn("حفظ"), penB = btn("قلم"), undo = btn("تراجع"), move = btn("↕"), cancel = btn("إلغاء");
        save.setTypeface(null, Typeface.BOLD);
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
            if (name.isEmpty()) name = Store.currentBook(ctx);
            Store.setCurrentBook(ctx, name);
            Bitmap out = cv.result();
            closeCrop();
            final String fname = name;
            int pg = 0;
            try { pg = Integer.parseInt(page.getText().toString().trim()); } catch (Exception ignored) { }
            final int fpage = pg;
            bgH.post(() -> {
                try {
                    Store.saveClip(ctx, out, fname, fpage);
                    List<Store.Clip> l = Store.books(ctx).get(fname);
                    toast("انحفظت ✓ " + fname + (fpage > 0 ? " • ص " + fpage : "") + " (" + (l == null ? 1 : l.size()) + ")");
                } catch (Exception e) {
                    App.log(ctx, e);
                    toast("ما انحفظت: " + e.getMessage());
                } finally { out.recycle(); }
            });
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        cropRoot = root;
        wm.addView(root, lp);
    }

    Button btn(String t) {
        Button b = new Button(ctx);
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
        ui.post(() -> Toast.makeText(ctx.getApplicationContext(), s, Toast.LENGTH_SHORT).show());
    }

    void destroy() {
        closeCrop();
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) { } bubble = null; }
        bg.quitSafely();
    }
}
