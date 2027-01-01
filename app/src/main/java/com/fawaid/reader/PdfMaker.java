package com.fawaid.reader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Draws the fawaid PDFs: a cover, then each faida in its own coloured card. */
public class PdfMaker {
    static final int PW = 595, PH = 842, M = 36;
    static final int INK = 0xFF1E2A2F;
    static final int TEAL = 0xFF1F5662;
    static final int TEAL_SOFT = 0xFFE4EEF0;
    static final int GOLD = 0xFFC8963E;
    static final int PAPER = 0xFFFBF8F1;
    static final int CARD = 0xFFFFFFFF;
    static final int LINE = 0xFFDCD4C3;

    final Context c;
    final PdfDocument doc = new PdfDocument();
    PdfDocument.Page page;
    Canvas cv;
    int pageNo = 0;
    float y;
    String runHead = "";
    final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    PdfMaker(Context c) {
        this.c = c;
        stroke.setStyle(Paint.Style.STROKE);
    }

    static String today() { return new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date()); }

    TextPaint tp(float size, int color, boolean bold) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setColor(color);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return p;
    }

    /** wrapped right-to-left text; returns its height */
    float text(String s, TextPaint p, float x, float top, int width, Layout.Alignment al) {
        StaticLayout sl = StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(1, width))
                .setAlignment(al).setTextDirection(TextDirectionHeuristics.RTL)
                .setLineSpacing(0, 1.15f).build();
        cv.save();
        cv.translate(x, top);
        sl.draw(cv);
        cv.restore();
        return sl.getHeight();
    }

    float measure(String s, TextPaint p, int width) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(1, width))
                .setTextDirection(TextDirectionHeuristics.RTL).setLineSpacing(0, 1.15f).build().getHeight();
    }

    void finishPage() {
        if (page == null) return;
        doc.finishPage(page);
        page = null;
    }

    /** a plain page with running header and page number */
    void newPage() {
        finishPage();
        page = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
        cv = page.getCanvas();
        cv.drawColor(PAPER);
        // header
        TextPaint h = tp(10, TEAL, true);
        float hw = PW - 2 * M - 70;
        String head = runHead.length() > 70 ? runHead.substring(0, 70) + "…" : runHead;
        text(head, h, M + 70, M - 6, (int) hw, Layout.Alignment.ALIGN_NORMAL);
        text("فوائد", tp(10, GOLD, true), M, M - 6, 60, Layout.Alignment.ALIGN_OPPOSITE);
        fill.setColor(TEAL);
        cv.drawRect(M, M + 12, PW - M, M + 13.5f, fill);
        // footer page number in a small gold circle
        fill.setColor(GOLD);
        cv.drawCircle(PW / 2f, PH - 22, 11, fill);
        TextPaint n = tp(9, Color.WHITE, true);
        n.setTextAlign(Paint.Align.CENTER);
        cv.drawText(String.valueOf(pageNo), PW / 2f, PH - 19, n);
        y = M + 30;
    }

    float room() { return PH - 44 - y; }

    /** the cover: big title on a coloured field, details below */
    void cover(String label, String title, String[][] facts, String foot) {
        finishPage();
        page = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
        cv = page.getCanvas();
        cv.drawColor(PAPER);
        int w = PW - 2 * 56;
        TextPaint tl = tp(titleSize(title), Color.WHITE, true);
        float th = measure(title, tl, w);
        float bandH = Math.max(PH * 0.46f, th + 200);
        fill.setColor(TEAL);
        cv.drawRect(0, 0, PW, bandH, fill);
        // gold corner ornaments
        fill.setColor(GOLD);
        Path p = new Path();
        p.moveTo(PW, 0); p.lineTo(PW - 90, 0); p.lineTo(PW, 90); p.close();
        cv.drawPath(p, fill);
        p.reset();
        p.moveTo(0, bandH); p.lineTo(70, bandH); p.lineTo(0, bandH - 70); p.close();
        cv.drawPath(p, fill);

        float top = bandH / 2f - th / 2f - 18;
        text(label, tp(15, GOLD, true), 56, top - 34, w, Layout.Alignment.ALIGN_CENTER);
        text(title, tl, 56, top, w, Layout.Alignment.ALIGN_CENTER);
        fill.setColor(GOLD);
        cv.drawRect(PW / 2f - 40, top + th + 18, PW / 2f + 40, top + th + 21, fill);

        // facts as boxes
        float fy = bandH + 50;
        int n = facts.length;
        float gap = 14, bw = (PW - 2 * 56 - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            float x = PW - 56 - (i + 1) * bw - i * gap;   // right to left
            RectF r = new RectF(x, fy, x + bw, fy + 86);
            fill.setColor(CARD);
            cv.drawRoundRect(r, 12, 12, fill);
            stroke.setColor(LINE); stroke.setStrokeWidth(1);
            cv.drawRoundRect(r, 12, 12, stroke);
            fill.setColor(GOLD);
            cv.drawRect(x + bw / 2 - 14, fy, x + bw / 2 + 14, fy + 3, fill);
            text(facts[i][0], tp(22, TEAL, true), x + 6, fy + 18, (int) bw - 12, Layout.Alignment.ALIGN_CENTER);
            text(facts[i][1], tp(11, 0xFF6B6B6B, false), x + 6, fy + 54, (int) bw - 12, Layout.Alignment.ALIGN_CENTER);
        }
        text(foot, tp(10, 0xFF8A8A8A, false), 56, PH - 60, w, Layout.Alignment.ALIGN_CENTER);
    }

    static float titleSize(String t) {
        int n = t.length();
        return n <= 18 ? 38 : n <= 36 ? 32 : n <= 70 ? 26 : 22;
    }

    /** a coloured banner that opens a book inside the all-books export */
    void bookBanner(String name, int count, int index) {
        newPage();
        int w = PW - 2 * M - 70;
        TextPaint t = tp(20, Color.WHITE, true);
        float th = measure(name, t, w);
        RectF r = new RectF(M, y, PW - M, y + th + 48);
        fill.setColor(TEAL);
        cv.drawRoundRect(r, 14, 14, fill);
        fill.setColor(GOLD);
        cv.drawCircle(PW - M - 30, y + 30, 17, fill);
        TextPaint num = tp(14, Color.WHITE, true);
        num.setTextAlign(Paint.Align.CENTER);
        cv.drawText(String.valueOf(index), PW - M - 30, y + 35, num);
        text(name, t, M + 16, y + 14, w - 4, Layout.Alignment.ALIGN_NORMAL);
        text(count + " فائدة", tp(11, 0xFFE9D7B5, false), M + 16, y + 20 + th, w - 4, Layout.Alignment.ALIGN_NORMAL);
        y = r.bottom + 22;
    }

    /** one faida in a card: gold tab with its number and page, then the clip */
    void card(Bitmap b, int n, String pg) {
        float inner = PW - 2 * M - 24;
        float maxH = PH - 44 - (M + 30) - 60;
        float s = inner / b.getWidth();
        if (b.getHeight() * s > maxH) s = maxH / b.getHeight();
        float dw = b.getWidth() * s, dh = b.getHeight() * s;
        float need = 34 + dh + 24;
        if (page == null || room() < need) newPage();

        RectF r = new RectF(M, y, PW - M, y + need - 8);
        fill.setColor(CARD);
        cv.drawRoundRect(r, 12, 12, fill);
        stroke.setColor(LINE); stroke.setStrokeWidth(1);
        cv.drawRoundRect(r, 12, 12, stroke);
        // right accent bar
        fill.setColor(GOLD);
        cv.drawRoundRect(new RectF(PW - M - 5, y + 10, PW - M, r.bottom - 10), 3, 3, fill);
        // header row
        fill.setColor(TEAL_SOFT);
        RectF tag = new RectF(PW - M - 96, y + 9, PW - M - 14, y + 29);
        cv.drawRoundRect(tag, 10, 10, fill);
        TextPaint tt = tp(11, TEAL, true);
        tt.setTextAlign(Paint.Align.CENTER);
        cv.drawText("فائدة " + n, tag.centerX(), tag.centerY() + 4, tt);
        if (pg != null && !pg.isEmpty()) {
            fill.setColor(TEAL);
            RectF pt = new RectF(M + 12, y + 9, M + 100, y + 29);
            cv.drawRoundRect(pt, 10, 10, fill);
            TextPaint pp = tp(11, Color.WHITE, true);
            pp.setTextAlign(Paint.Align.CENTER);
            cv.drawText("صفحة " + pg, pt.centerX(), pt.centerY() + 4, pp);
        }
        float x = M + 12 + (inner - dw) / 2;
        cv.drawBitmap(b, null, new RectF(x, y + 36, x + dw, y + 36 + dh), img);
        y = r.bottom + 14;
    }

    void clips(List<Store.Clip> clips) {
        int n = 0;
        for (Store.Clip k : clips) {
            Bitmap b;
            try { b = Store.load(c, k.uri); } catch (Exception e) { continue; }
            if (b == null) continue;
            card(b, ++n, k.pages());
            b.recycle();
        }
    }

    static String[] range(List<Store.Clip> clips) {
        int lo = Integer.MAX_VALUE, hi = 0;
        for (Store.Clip k : clips) if (k.page > 0) { lo = Math.min(lo, k.page); hi = Math.max(hi, Math.max(k.page, k.pageEnd)); }
        if (hi == 0) return new String[]{"—", "الصفحات"};
        return new String[]{lo == hi ? String.valueOf(lo) : lo + " – " + hi, "الصفحات"};
    }

    /** one book's fawaid */
    static PdfDocument book(Context c, String name, List<Store.Clip> clips) {
        PdfMaker m = new PdfMaker(c);
        m.cover("فوائد ومختارات من كتاب", name,
                new String[][]{{String.valueOf(clips.size()), "فائدة"}, range(clips), {today(), "تاريخ الجمع"}},
                "جُمعت بتطبيق فوائد");
        m.runHead = name;
        m.finishPage();
        m.clips(clips);
        m.finishPage();
        return m.doc;
    }

    /** every book: cover, contents, then each book */
    static PdfDocument all(Context c, Map<String, List<Store.Clip>> books) {
        PdfMaker m = new PdfMaker(c);
        int total = 0;
        for (List<Store.Clip> l : books.values()) total += l.size();
        m.cover("مجموع الفوائد", "فوائدي",
                new String[][]{{String.valueOf(books.size()), "كتاب"}, {String.valueOf(total), "فائدة"}, {today(), "تاريخ الجمع"}},
                "جُمعت بتطبيق فوائد");
        // contents
        m.runHead = "الفهرس";
        m.newPage();
        m.text("الفهرس", m.tp(24, TEAL, true), M, m.y, PW - 2 * M, Layout.Alignment.ALIGN_NORMAL);
        m.y += 44;
        int i = 0;
        for (Map.Entry<String, List<Store.Clip>> e : books.entrySet()) {
            i++;
            int w = PW - 2 * M - 120;
            TextPaint t = m.tp(14, INK, true);
            float h = Math.max(24, m.measure(e.getKey(), t, w));
            if (m.room() < h + 20) { m.newPage(); }
            m.fill.setColor(i % 2 == 0 ? TEAL_SOFT : CARD);
            m.cv.drawRoundRect(new RectF(M, m.y - 6, PW - M, m.y + h + 8), 8, 8, m.fill);
            m.fill.setColor(GOLD);
            m.cv.drawCircle(PW - M - 18, m.y + h / 2 + 1, 11, m.fill);
            TextPaint num = m.tp(11, Color.WHITE, true);
            num.setTextAlign(Paint.Align.CENTER);
            m.cv.drawText(String.valueOf(i), PW - M - 18, m.y + h / 2 + 5, num);
            m.text(e.getKey(), t, M + 90, m.y + 2, w, Layout.Alignment.ALIGN_NORMAL);
            m.text(e.getValue().size() + " فائدة", m.tp(11, TEAL, false), M + 10, m.y + 4, 76, Layout.Alignment.ALIGN_OPPOSITE);
            m.y += h + 20;
        }
        i = 0;
        for (Map.Entry<String, List<Store.Clip>> e : books.entrySet()) {
            m.runHead = e.getKey();
            m.bookBanner(e.getKey(), e.getValue().size(), ++i);
            m.clips(e.getValue());
        }
        m.finishPage();
        return m.doc;
    }
}
