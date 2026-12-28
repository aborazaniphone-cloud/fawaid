package com.fawaid.reader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    static final int REQ_CAPTURE = 7;
    LinearLayout list;
    TextView status;
    EditText bookEt;
    Button startB;
    TextView errTv;

    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    TextView text(String s, float size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.BLACK);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    Button btn(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(17);
        b.setAllCaps(false);
        b.setTextColor(Color.BLACK);
        b.setOnClickListener(l);
        return b;
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));
        sv.addView(root);

        root.addView(text("فوائد", 32, true));
        root.addView(text("اضغط الفقاعة وأنت تقرأ وحدد الفائدة بإصبعك. اسم الكتاب ورقم الصفحة ينحفظون تلقائي. "
                + "ضغطة طويلة على الفقاعة ترجعك هنا.", 15, false));

        status = text("", 15, true);
        root.addView(status);
        root.addView(btn("تحديث التطبيق", v -> Updater.check(this)));
        root.addView(btn("تقوية كتاب (توضيح الخط الباهت)", v -> startActivity(new Intent(this, DeviceBooksActivity.class))));

        root.addView(text("مكتبتي", 24, true));
        root.addView(btn("تصدير كل الفوائد في ملف PDF واحد", v -> exportAll()));

        root.addView(text("وضوح النص (للعرض والـ PDF)", 16, true));
        LinearLayout darkRow = new LinearLayout(this);
        darkRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"عادي", "غامق", "غامق جداً"};
        Button[] dbs = new Button[3];
        for (int i = 0; i < 3; i++) {
            final int lvl = i;
            dbs[i] = btn(names[i], v -> {
                Store.setDarkLevel(this, lvl);
                markDark(dbs);
                Toast.makeText(this, "وضوح النص: " + names[lvl], Toast.LENGTH_SHORT).show();
            });
            darkRow.addView(dbs[i], new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        markDark(dbs);
        root.addView(darkRow);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        root.addView(text("تشغيل الفقاعة", 20, true));

        if (Build.VERSION.SDK_INT >= 30) {
            root.addView(text("تشغيل الفقاعة (الطريقة الثابتة، ما تنطفي):", 16, true));
            root.addView(text("اضغط الزر، وفي القائمة ادخل على «فوائد - الفقاعة» وشغّله. "
                    + "إذا طلع لك إنه «إعداد مقيّد» أو رمادي، اضغط زر «معلومات التطبيق» تحت، "
                    + "ومن النقاط الثلاث فوق اختر «السماح بالإعدادات المقيّدة»، وارجع جرّب.", 14, false));
            root.addView(btn("تشغيل الفقاعة", v -> {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                Toast.makeText(this, "شغّل «فوائد - الفقاعة»", Toast.LENGTH_LONG).show();
            }));
            root.addView(btn("معلومات التطبيق", v -> startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))));
            root.addView(text("طريقة بديلة (تصوير الشاشة):", 15, true));
        }
        root.addView(btn("السماح بالظهور فوق التطبيقات", v ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())))));
        startB = btn("تشغيل بتصوير الشاشة", v -> start());
        root.addView(startB);
        root.addView(btn("إيقاف تصوير الشاشة", v -> { BubbleService.stop(this); refresh(); }));

        root.addView(text("الكتاب الحالي (إذا ما انلقط تلقائي)", 16, true));
        bookEt = new EditText(this);
        bookEt.setSingleLine(true);
        bookEt.setTextSize(18);
        bookEt.setTextColor(Color.BLACK);
        bookEt.setHint("اكتب اسم الكتاب اللي تقرأه");
        bookEt.setText(getSharedPreferences(Store.PREFS, 0).getString("book", ""));
        root.addView(bookEt);
        root.addView(btn("حفظ الاسم", v -> {
            String b = Store.clean(bookEt.getText().toString());
            if (b.isEmpty()) { bookEt.setError("اكتب اسم"); return; }
            Store.setCurrentBook(this, b);
            Toast.makeText(this, "الكتاب الحالي: " + b, Toast.LENGTH_SHORT).show();
        }));

        root.addView(text("الصور في: Pictures/Fawaid/اسم الكتاب\nملفات الدمج في: Documents/Fawaid", 13, false));

        errTv = text("", 12, false);
        root.addView(errTv);
        root.addView(btn("مسح سجل الأخطاء", v -> {
            getSharedPreferences(Store.PREFS, 0).edit().remove("lastError").apply();
            refresh();
        }));

        setContentView(sv);

        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
            perms.add(Manifest.permission.READ_MEDIA_IMAGES);
        } else perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        requestPermissions(perms.toArray(new String[0]), 1);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { refresh(); }

    void refresh() {
        if (FawaidAccessibility.instance != null) status.setText("• الفقاعة شغّالة ✓ (الطريقة الثابتة) افتح كتابك");
        else if (BubbleService.running) status.setText("• الفقاعة شغّالة ✓ (تصوير الشاشة) افتح كتابك");
        else status.setText("• الفقاعة طافية، شغّلها من الزر تحت");
        String err = getSharedPreferences(Store.PREFS, 0).getString("lastError", "");
        String scan = getSharedPreferences(Store.PREFS, 0).getString("lastScan", "");
        errTv.setText((scan.isEmpty() ? "" : "آخر قراءة من شاشة القارئ:\n" + scan + "\n")
                + (err.isEmpty() ? "" : "آخر خطأ (صوّره وأرسله):\n" + err));

        list.removeAllViews();
        Map<String, List<Store.Clip>> books = Store.books(this);
        if (books.isEmpty()) {
            list.addView(text("ما فيه فوائد محفوظة للحين.", 15, false));
            return;
        }
        for (Map.Entry<String, List<Store.Clip>> e : books.entrySet()) {
            String name = e.getKey();
            List<Store.Clip> clips = e.getValue();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(6), dp(10), dp(6));
            GradientDrawable bd = new GradientDrawable();
            bd.setStroke(dp(1), Color.BLACK);
            bd.setColor(Color.WHITE);
            row.setBackground(bd);
            int maxPage = 0;
            for (Store.Clip k : clips) maxPage = Math.max(maxPage, k.page);
            TextView t = text(name, 18, true);
            TextView sub = text(clips.size() + " فائدة" + (maxPage > 0 ? "  •  وصلت صفحة " + maxPage : ""), 14, false);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(t);
            col.addView(sub);
            row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(text("‹", 26, true));
            row.setOnClickListener(v -> startActivity(new Intent(this, BookActivity.class).putExtra("book", name)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            list.addView(row, lp);
        }
    }

    void merge(String name, List<Store.Clip> clips) {
        Toast.makeText(this, "جاري دمج " + clips.size() + " فائدة…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                Uri pdf = Store.mergePdf(this, name, clips);
                runOnUiThread(() -> {
                    Toast.makeText(this, "تم: Documents/Fawaid/" + name + " - فوائد.pdf", Toast.LENGTH_LONG).show();
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(pdf, "application/pdf");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(i);
                    } catch (Exception ignored) { }
                });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this, "ما تم الدمج: " + ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    void start() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "اسمح بالظهور فوق التطبيقات أول", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (BubbleService.running) { Toast.makeText(this, "الفقاعة شغّالة", Toast.LENGTH_SHORT).show(); return; }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_CAPTURE) return;
        if (res != RESULT_OK || data == null) {
            Toast.makeText(this, "لازم توافق على تصوير الشاشة عشان تشتغل الفقاعة", Toast.LENGTH_LONG).show();
            return;
        }
        Intent s = new Intent(this, BubbleService.class);
        s.putExtra("code", res);
        s.putExtra("data", data);
        startForegroundService(s);
        Toast.makeText(this, "الفقاعة شغّالة، افتح كتابك", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
    }

    void exportAll() {
        Map<String, List<Store.Clip>> books = Store.books(this);
        if (books.isEmpty()) { Toast.makeText(this, "ما فيه فوائد للحين", Toast.LENGTH_SHORT).show(); return; }
        Toast.makeText(this, "جاري تجهيز الملف…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                Uri pdf = Store.exportAll(this, books);
                runOnUiThread(() -> {
                    Toast.makeText(this, "تم: Documents/Fawaid/كل الفوائد.pdf", Toast.LENGTH_LONG).show();
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("application/pdf");
                    send.putExtra(Intent.EXTRA_STREAM, pdf);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(pdf, "application/pdf");
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent chooser = Intent.createChooser(send, "افتح أو أرسل ملف الفوائد");
                    chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{view});
                    try { startActivity(chooser); } catch (Exception ignored) { }
                });
            } catch (Exception ex) {
                App.log(this, ex);
                runOnUiThread(() -> Toast.makeText(this, "ما تم التصدير: " + ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    void markDark(Button[] bs) {
        int l = Store.darkLevel(this);
        for (int i = 0; i < bs.length; i++) {
            bs[i].setTypeface(null, i == l ? Typeface.BOLD : Typeface.NORMAL);
            bs[i].setText((i == l ? "✓ " : "") + bs[i].getText().toString().replace("✓ ", ""));
        }
    }
}
