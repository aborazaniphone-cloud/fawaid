package com.fawaid.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.Collections;
import java.util.List;

/** One book: all its fawaid in page order, with open, delete and merge. */
public class BookActivity extends Activity {
    static final int REQ_DELETE = 9;
    String book;
    LinearLayout list;
    TextView head;
    volatile int loadGen = 0;

    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    TextView text(String s, float size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.BLACK);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    Button btn(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(Color.BLACK);
        b.setOnClickListener(l);
        return b;
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        book = getIntent().getStringExtra("book");
        if (book == null) { finish(); return; }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(16), dp(20), dp(16), dp(20));
        sv.addView(root);

        root.addView(text(book, 26, true));
        head = text("", 15, false);
        root.addView(head);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(btn("دمج PDF", v -> merge()), new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(btn("أقرأ فيه الحين", v -> {
            Store.setCurrentBook(this, book);
            Toast.makeText(this, "الكتاب الحالي: " + book, Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(btn("رجوع", v -> finish()), new LinearLayout.LayoutParams(0, -2, 0.7f));
        root.addView(row);
        root.addView(text("اضغط على الفائدة تفتحها كبيرة، وضغطة طويلة تحذفها.", 13, false));

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); load(); }

    List<Store.Clip> clips() {
        List<Store.Clip> l = Store.books(this).get(book);
        return l == null ? Collections.emptyList() : l;
    }

    void load() {
        List<Store.Clip> l = clips();
        head.setText(l.size() + " فائدة");
        list.removeAllViews();
        int gen = ++loadGen;
        int width = getResources().getDisplayMetrics().widthPixels - dp(40);
        int n = 0;
        for (Store.Clip k : l) {
            n++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(8), dp(6), dp(8), dp(8));
            GradientDrawable bd = new GradientDrawable();
            bd.setStroke(dp(1), Color.BLACK);
            bd.setColor(Color.WHITE);
            card.setBackground(bd);
            card.addView(text(n + (k.page > 0 ? "  •  صفحة " + k.pages() : ""), 15, true));
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            iv.setMinimumHeight(dp(60));
            card.addView(iv, new LinearLayout.LayoutParams(-1, -2));
            View.OnClickListener open = v -> {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(k.uri, "image/*");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(i); } catch (Exception e) { Toast.makeText(this, "ما فيه تطبيق يفتح الصور", Toast.LENGTH_SHORT).show(); }
            };
            card.setOnClickListener(open);
            iv.setOnClickListener(open);
            final int idx = n - 1;
            View.OnLongClickListener del = v -> { actions(l, idx); return true; };
            card.setOnLongClickListener(del);
            iv.setOnLongClickListener(del);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(10);
            list.addView(card, lp);
            new Thread(() -> {
                Bitmap b = thumb(k.uri, width);
                if (b != null) runOnUiThread(() -> { if (gen == loadGen) iv.setImageBitmap(b); });
            }).start();
        }
        if (l.isEmpty()) list.addView(text("ما بقى فيه فوائد في هذا الكتاب.", 15, false));
    }

    Bitmap thumb(Uri u, int width) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (o.outWidth / (s * 2) >= width) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            Bitmap b;
            try (InputStream in = getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o2); }
            return Store.darken(this, b);
        } catch (Exception e) { return null; }
    }

    void actions(List<Store.Clip> l, int i) {
        Store.Clip k = l.get(i);
        boolean hasNext = i + 1 < l.size(), many = l.size() > 1;
        List<String> items = new java.util.ArrayList<>();
        if (hasNext) items.add("اربطها مع الفائدة اللي بعدها");
        if (many) items.add("اربطها مع فائدة ثانية…");
        items.add("حذف");
        new AlertDialog.Builder(this)
                .setTitle("فائدة " + (i + 1) + (k.page > 0 ? " • صفحة " + k.pages() : ""))
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    String it = items.get(w);
                    if (it.startsWith("اربطها مع الفائدة اللي")) link(k, l.get(i + 1));
                    else if (it.startsWith("اربطها مع فائدة ثانية")) pickOther(l, i);
                    else askDelete(k);
                })
                .show();
    }

    void pickOther(List<Store.Clip> l, int i) {
        List<String> names = new java.util.ArrayList<>();
        List<Integer> idx = new java.util.ArrayList<>();
        for (int j = 0; j < l.size(); j++) {
            if (j == i) continue;
            Store.Clip c = l.get(j);
            names.add("فائدة " + (j + 1) + (c.page > 0 ? "  •  صفحة " + c.pages() : ""));
            idx.add(j);
        }
        new AlertDialog.Builder(this)
                .setTitle("تربطها مع أي فائدة؟ (الأقدم في الكتاب تصير فوق)")
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    int j = idx.get(w);
                    if (j < i) link(l.get(j), l.get(i)); else link(l.get(i), l.get(j));
                })
                .show();
    }

    List<Uri> toRemove;

    /** joins a faida with the next one into one picture, then removes the two pieces */
    void link(Store.Clip a, Store.Clip b) {
        new Thread(() -> {
            try {
                Bitmap ba = Store.loadRaw(this, a.uri), bb = Store.loadRaw(this, b.uri);
                Bitmap j = Store.stitch(ba, bb);
                ba.recycle(); bb.recycle();
                int first = a.page > 0 ? a.page : b.page;
                int last = Math.max(Math.max(a.pageEnd, b.pageEnd), b.page);
                Store.saveClip(this, j, book, first, last > first ? last : 0);
                j.recycle();
                runOnUiThread(() -> {
                    Toast.makeText(this, "انربطت ✓", Toast.LENGTH_SHORT).show();
                    removeAll(java.util.Arrays.asList(a.uri, b.uri));
                });
            } catch (Exception e) {
                App.log(this, e);
                runOnUiThread(() -> Toast.makeText(this, "ما انربطت: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    void removeAll(List<Uri> uris) {
        List<Uri> left = new java.util.ArrayList<>();
        for (Uri u : uris) {
            try { getContentResolver().delete(u, null, null); } catch (SecurityException se) { left.add(u); } catch (Exception ignored) { }
        }
        if (!left.isEmpty() && Build.VERSION.SDK_INT >= 30) {
            try {
                startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(), left).getIntentSender(),
                        REQ_DELETE, null, 0, 0, 0);
                return;
            } catch (Exception e) { App.log(this, e); }
        }
        load();
    }

    void askDelete(Store.Clip k) {
        new AlertDialog.Builder(this)
                .setMessage("تحذف هذي الفائدة" + (k.page > 0 ? " (صفحة " + k.pages() + ")" : "") + "؟ ما تقدر ترجعها.")
                .setPositiveButton("حذف", (d, w) -> delete(k))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    void delete(Store.Clip k) {
        try {
            getContentResolver().delete(k.uri, null, null);
            load();
        } catch (SecurityException se) {
            // a clip saved by an earlier install: Android asks the user to confirm
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(),
                            Collections.singletonList(k.uri)).getIntentSender(), REQ_DELETE, null, 0, 0, 0);
                } catch (Exception e) { App.log(this, e); }
            } else Toast.makeText(this, "ما قدرت أحذفها، احذفها من مدير الملفات", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            App.log(this, e);
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DELETE) load();
    }

    void merge() {
        List<Store.Clip> l = clips();
        if (l.isEmpty()) return;
        Toast.makeText(this, "جاري دمج " + l.size() + " فائدة…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                Uri pdf = Store.mergePdf(this, book, l);
                runOnUiThread(() -> {
                    Toast.makeText(this, "تم: Documents/Fawaid/" + book + " - فوائد.pdf", Toast.LENGTH_LONG).show();
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(pdf, "application/pdf");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(i);
                    } catch (Exception ignored) { }
                });
            } catch (Exception ex) {
                App.log(this, ex);
                runOnUiThread(() -> Toast.makeText(this, "ما تم الدمج: " + ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
