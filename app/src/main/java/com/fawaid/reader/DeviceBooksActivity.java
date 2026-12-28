package com.fawaid.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Lists the PDFs on the device and makes a clearer copy of the one you pick. */
public class DeviceBooksActivity extends Activity {
    LinearLayout list, permBox;
    TextView status;
    EditText search;
    List<File> pdfs = new ArrayList<>();
    int level = 1;
    Button[] levelBtns = new Button[2];
    final Handler ui = new Handler(Looper.getMainLooper());
    final Runnable tick = new Runnable() {
        @Override public void run() {
            String s = StrengthenService.status;
            status.setText(StrengthenService.busy ? "⏳ " + s : s);
            ui.postDelayed(this, 1500);
        }
    };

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
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(16), dp(20), dp(16), dp(20));
        sv.addView(root);

        root.addView(text("تقوية كتاب", 26, true));
        root.addView(text("اختر كتاب باهت، ويسوي لك نسخة جديدة بخط أسود وأعرض، جنب الأصلي وباسم «… - واضح.pdf». "
                + "الأصلي ما يتغيّر. افتح النسخة الجديدة في القارئ عادي.", 14, false));

        permBox = new LinearLayout(this);
        permBox.setOrientation(LinearLayout.VERTICAL);
        permBox.addView(text("عشان يشوف ملفات الجهاز، اسمح لـ«فوائد» بالوصول لكل الملفات:", 15, true));
        permBox.addView(btn("السماح بالوصول للملفات", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        }));
        root.addView(permBox);

        root.addView(text("القوة", 16, true));
        LinearLayout lv = new LinearLayout(this);
        String[] names = {"قوي", "أقوى"};
        for (int i = 0; i < 2; i++) {
            final int l = i + 1;
            levelBtns[i] = btn(names[i], v -> { level = l; markLevel(); });
            lv.addView(levelBtns[i], new LinearLayout.LayoutParams(0, -2, 1f));
        }
        root.addView(lv);
        markLevel();

        status = text("", 14, true);
        root.addView(status);
        root.addView(btn("إيقاف التقوية الجارية", v -> StrengthenService.cancel = true));

        search = new EditText(this);
        search.setHint("ابحث باسم الكتاب");
        search.setTextSize(16);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            public void onTextChanged(CharSequence a, int b, int c, int d) { }
            public void afterTextChanged(Editable e) { render(); }
        });
        root.addView(search);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(sv);
    }

    void markLevel() {
        for (int i = 0; i < 2; i++) {
            String t = levelBtns[i].getText().toString().replace("✓ ", "");
            levelBtns[i].setText((i + 1 == level ? "✓ " : "") + t);
            levelBtns[i].setTypeface(null, i + 1 == level ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        ui.post(tick);
        boolean ok = Environment.isExternalStorageManager();
        permBox.setVisibility(ok ? View.GONE : View.VISIBLE);
        if (ok) scan();
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    void scan() {
        list.removeAllViews();
        list.addView(text("يدوّر على الكتب…", 14, false));
        new Thread(() -> {
            List<File> found = new ArrayList<>();
            walk(Environment.getExternalStorageDirectory(), found, 0);
            found.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            runOnUiThread(() -> { pdfs = found; render(); });
        }).start();
    }

    static void walk(File dir, List<File> out, int depth) {
        if (dir == null || depth > 7 || out.size() > 3000) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth == 0 && n.equals("Android")) continue;
                walk(f, out, depth + 1);
            } else if (n.toLowerCase().endsWith(".pdf") && !n.endsWith(" - واضح.pdf") && !n.endsWith(" - فوائد.pdf")
                    && !n.equals("كل الفوائد.pdf")) {
                out.add(f);
            }
        }
    }

    void render() {
        list.removeAllViews();
        String q = search.getText().toString().trim();
        int shown = 0;
        for (File f : pdfs) {
            if (!q.isEmpty() && !f.getName().contains(q)) continue;
            if (++shown > 300) break;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(10), dp(6), dp(10), dp(6));
            GradientDrawable bd = new GradientDrawable();
            bd.setStroke(dp(1), Color.BLACK);
            bd.setColor(Color.WHITE);
            row.setBackground(bd);
            String name = f.getName().replaceAll("(?i)\\.pdf$", "");
            row.addView(text(name, 16, true));
            boolean done = new File(f.getParentFile(), StrengthenService.outName(f)).exists();
            row.addView(text(f.getParentFile().getName() + "  •  " + (f.length() / (1024 * 1024)) + " ميجا"
                    + (done ? "  •  ✓ عنده نسخة واضحة" : ""), 13, false));
            row.setOnClickListener(v -> confirm(f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            list.addView(row, lp);
        }
        if (shown == 0) list.addView(text(pdfs.isEmpty() ? "ما لقيت ملفات PDF في الجهاز." : "ما فيه كتاب بهذا الاسم.", 15, false));
    }

    void confirm(File f) {
        if (StrengthenService.busy) {
            Toast.makeText(this, "فيه كتاب ثاني يتقوّى الحين، انتظر لين يخلص", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("أقوّي «" + f.getName() + "» (" + (level == 1 ? "قوي" : "أقوى") + ")؟\n"
                        + "تقدر تطلع من التطبيق وتقرأ، والتقدّم يطلع في الإشعارات.")
                .setPositiveButton("ابدأ", (d, w) -> {
                    StrengthenService.status = "يبدأ…";
                    StrengthenService.start(this, f, level);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
