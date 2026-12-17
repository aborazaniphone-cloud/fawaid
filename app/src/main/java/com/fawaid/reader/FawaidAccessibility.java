package com.fawaid.reader;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import android.view.WindowManager;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Preferred mode: Android keeps accessibility services alive, and they can take screenshots
 *  without asking for screen-capture consent each time (Android 11+). */
public class FawaidAccessibility extends AccessibilityService {
    static volatile FawaidAccessibility instance;
    Overlay overlay;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        if (Build.VERSION.SDK_INT < 30) return;
        // the screen-capture mode is not needed while this one runs
        BubbleService.stop(this);
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlay = new Overlay(this, wm, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, this::shot);
        overlay.detector = this::detect;
        try { overlay.showBubble(); } catch (Exception e) { App.log(this, e); }
    }

    void shot(Overlay.Callback cb) {
        if (Build.VERSION.SDK_INT < 30) { cb.done(null); return; }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    Bitmap out = null;
                    try (HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) { out = hw.copy(Bitmap.Config.ARGB_8888, true); hw.recycle(); }
                    } catch (Exception e) { App.log(FawaidAccessibility.this, e); }
                    cb.done(out);
                }
                @Override public void onFailure(int code) {
                    App.logText(FawaidAccessibility.this, "takeScreenshot failed: " + code);
                    cb.done(null);
                }
            });
        } catch (Exception e) {
            App.log(this, e);
            cb.done(null);
        }
    }

    // ---------- reading the book name and page number from the reader's screen ----------
    static final Pattern FILE = Pattern.compile("^(.+?)\\.(pdf|epub|djvu|mobi|azw3?|fb2|txt|docx?|cbz|cbr|chm)$", Pattern.CASE_INSENSITIVE);
    static final Pattern[] PAGE = {
            Pattern.compile("^\\s*(\\d{1,5})\\s*/\\s*\\d{1,5}\\s*$"),
            Pattern.compile("(?:الصفحة|صفحة|ص\\.?|page|pg\\.?|p\\.)\\s*:?\\s*(\\d{1,5})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("^\\s*(\\d{1,5})\\s*(?:of|من)\\s*\\d{1,5}\\s*$", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(\\d{1,5})\\s*/\\s*\\d{1,5}")};
    final Map<String, String> titleByApp = new HashMap<>();
    long lastScan = 0;

    static class Item { String s; int top; String id; }

    static String digits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= '\u0660' && ch <= '\u0669') b.append((char) ('0' + ch - '\u0660'));
            else if (ch >= '\u06F0' && ch <= '\u06F9') b.append((char) ('0' + ch - '\u06F0'));
            else b.append(ch);
        }
        return b.toString();
    }

    void collect(AccessibilityNodeInfo n, List<Item> out, int depth) {
        if (n == null || out.size() > 600 || depth > 40) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        for (CharSequence cs : new CharSequence[]{n.getText(), n.getContentDescription()}) {
            if (cs == null) continue;
            String t = cs.toString().trim();
            if (t.isEmpty() || t.length() > 200) continue;
            Item it = new Item();
            it.s = digits(t);
            it.top = r.top;
            it.id = n.getViewIdResourceName();
            out.add(it);
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo ch = null;
            try { ch = n.getChild(i); } catch (Exception ignored) { }
            collect(ch, out, depth + 1);
        }
    }

    /** texts of the reader app on screen (not ours, not the system bars), and its package */
    String readerTexts(List<Item> items) {
        String pkg = null;
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || root.getPackageName() == null) continue;
                String p = root.getPackageName().toString();
                if (p.equals(getPackageName())) continue;
                if (pkg == null) pkg = p;
                collect(root, items, 0);
            }
        } catch (Exception ignored) { }
        if (pkg == null) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null && !root.getPackageName().toString().equals(getPackageName())) {
                pkg = root.getPackageName().toString();
                collect(root, items, 0);
            }
        }
        return pkg;
    }

    static String findTitle(List<Item> items) {
        for (Item it : items) {
            String t = it.s;
            int slash = t.lastIndexOf('/');
            if (slash >= 0) t = t.substring(slash + 1);
            Matcher m = FILE.matcher(t);
            if (m.find()) return m.group(1).replace('_', ' ').trim();
        }
        for (Item it : items) {
            if (it.id == null) continue;
            String id = it.id.toLowerCase();
            if ((id.contains("title") || id.contains("book_name") || id.contains("bookname") || id.contains("doc_name"))
                    && it.s.length() >= 2 && !it.s.matches("[\\d\\s/%:.]+")) return it.s;
        }
        return null;
    }

    static String findPage(List<Item> items) {
        for (Pattern p : PAGE)
            for (Item it : items) {
                Matcher m = p.matcher(it.s);
                if (m.find()) {
                    int v = Integer.parseInt(m.group(1));
                    if (v > 0 && v < 100000) return String.valueOf(v);
                }
            }
        return null;
    }

    /** {title, page}: a title seen earlier in the same reader app is kept, since readers often hide it */
    String[] detect() {
        List<Item> items = new ArrayList<>();
        String pkg = readerTexts(items);
        String title = findTitle(items), page = findPage(items);
        if (pkg != null) {
            if (title != null) remember(pkg, title);
            else title = titleByApp.containsKey(pkg) ? titleByApp.get(pkg)
                    : getSharedPreferences(Store.PREFS, 0).getString("t_" + pkg, null);
        }
        StringBuilder dump = new StringBuilder("التطبيق: " + pkg + "\nالكتاب: " + title + "  الصفحة: " + page + "\n");
        for (int i = 0; i < Math.min(items.size(), 40); i++)
            dump.append("• ").append(items.get(i).s.replace('\n', ' ')).append('\n');
        getSharedPreferences(Store.PREFS, 0).edit().putString("lastScan", dump.toString()).apply();
        return new String[]{title, page};
    }

    void remember(String pkg, String title) {
        titleByApp.put(pkg, title);
        getSharedPreferences(Store.PREFS, 0).edit().putString("t_" + pkg, title).apply();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        // catch the book name whenever the reader shows it (opening a book, menus), at most every 3 s
        if (e == null || e.getPackageName() == null || getPackageName().contentEquals(e.getPackageName())) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 3000) return;
        lastScan = now;
        try {
            List<Item> items = new ArrayList<>();
            String pkg = readerTexts(items);
            String title = findTitle(items);
            if (pkg != null && title != null) remember(pkg, title);
        } catch (Exception ignored) { }
    }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        instance = null;
        if (overlay != null) overlay.destroy();
        super.onDestroy();
    }
}
