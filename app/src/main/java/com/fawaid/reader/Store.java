package com.fawaid.reader;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Saves clips into Pictures/Fawaid/<book>/ and merges a book into Documents/Fawaid/<book> - فوائد.pdf */
public class Store {
    static final String ROOT = "Fawaid";
    static final String PREFS = "fawaid";

    static class Clip {
        Uri uri; String name; int page; int order;
    }

    static int pageOf(String name) {
        if (name == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_p(\\d+)_").matcher(name);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    static List<String> recentBooks(Context c) {
        String r = c.getSharedPreferences(PREFS, 0).getString("recent", "");
        List<String> out = new ArrayList<>();
        for (String x : r.split("\n")) if (!x.trim().isEmpty()) out.add(x.trim());
        return out;
    }

    static String imgDir() { return Environment.DIRECTORY_PICTURES + "/" + ROOT + "/"; }
    static String pdfDir() { return Environment.DIRECTORY_DOCUMENTS + "/" + ROOT + "/"; }

    static String clean(String s) {
        if (s == null) return "";
        s = s.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", " ").trim();
        while (s.startsWith(".")) s = s.substring(1);
        return s.isEmpty() ? "" : s;
    }

    static String currentBook(Context c) {
        String b = c.getSharedPreferences(PREFS, 0).getString("book", "");
        return b.isEmpty() ? "كتاب بدون اسم" : b;
    }

    static void setCurrentBook(Context c, String b) {
        b = clean(b);
        if (b.isEmpty()) return;
        List<String> rec = recentBooks(c);
        rec.remove(b);
        rec.add(0, b);
        while (rec.size() > 8) rec.remove(rec.size() - 1);
        c.getSharedPreferences(PREFS, 0).edit().putString("book", b).putString("recent", String.join("\n", rec)).apply();
    }

    static Uri saveClip(Context c, Bitmap bmp, String book) throws Exception { return saveClip(c, bmp, book, 0); }

    static Uri saveClip(Context c, Bitmap bmp, String book, int page) throws Exception {
        book = clean(book);
        if (book.isEmpty()) book = "كتاب بدون اسم";
        String name = "faida_" + (page > 0 ? "p" + page + "_" : "") + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".png";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, imgDir() + book);
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        ContentResolver r = c.getContentResolver();
        Uri col = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = r.insert(col, cv);
        if (uri == null) throw new Exception("insert failed");
        try (OutputStream os = r.openOutputStream(uri)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
        }
        cv.clear();
        cv.put(MediaStore.Images.Media.IS_PENDING, 0);
        r.update(uri, cv, null, null);
        return uri;
    }

    /** book name -> clips, ordered by page (clips without a page keep the order they were saved in) */
    static Map<String, List<Clip>> books(Context c) {
        Map<String, List<Clip>> out = new TreeMap<>();
        Uri col = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String[] proj = {MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.DISPLAY_NAME};
        String prefix = imgDir();
        try (Cursor cur = c.getContentResolver().query(col, proj,
                MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?", new String[]{prefix + "%"},
                MediaStore.Images.Media.DATE_ADDED + " ASC, " + MediaStore.Images.Media._ID + " ASC")) {
            if (cur == null) return out;
            int order = 0;
            while (cur.moveToNext()) {
                long id = cur.getLong(0);
                String rel = cur.getString(1);
                if (rel == null || rel.length() <= prefix.length()) continue;
                String b = rel.substring(prefix.length());
                if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
                if (b.isEmpty() || b.contains("/")) continue;
                List<Clip> l = out.get(b);
                if (l == null) { l = new ArrayList<>(); out.put(b, l); }
                Clip k = new Clip();
                k.uri = ContentUris.withAppendedId(col, id);
                k.name = cur.getString(2);
                k.page = pageOf(k.name);
                k.order = order++;
                l.add(k);
            }
        } catch (Exception ignored) { }
        for (List<Clip> l : out.values())
            l.sort((a, b) -> {
                int pa = a.page > 0 ? a.page : Integer.MAX_VALUE, pb = b.page > 0 ? b.page : Integer.MAX_VALUE;
                return pa != pb ? Integer.compare(pa, pb) : Integer.compare(a.order, b.order);
            });
        return out;
    }

    static Bitmap load(Context c, Uri u) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
        int s = 1;
        while (o.outWidth / s > 2200) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        try (InputStream in = c.getContentResolver().openInputStream(u)) { return BitmapFactory.decodeStream(in, null, o2); }
    }

    /** Merges all clips of a book into one A4 PDF, stacked one after another. */
    static Uri mergePdf(Context c, String book, List<Clip> clips) throws Exception {
        final int PW = 595, PH = 842, M = 36;
        PdfDocument doc = new PdfDocument();
        Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
        title.setColor(Color.BLACK); title.setTextSize(22); title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextAlign(Paint.Align.RIGHT);
        Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
        small.setColor(Color.DKGRAY); small.setTextSize(10); small.setTextAlign(Paint.Align.RIGHT);
        Paint line = new Paint();
        line.setColor(Color.LTGRAY); line.setStrokeWidth(1);

        List<Bitmap> onPage = new ArrayList<>();
        PdfDocument.Page page = null;
        Canvas cv = null;
        int pageNo = 0, n = 0;
        float y = M;

        for (Clip k : clips) {
            Bitmap b;
            try { b = load(c, k.uri); } catch (Exception e) { continue; }
            if (b == null) continue;
            n++;
            float availW = PW - 2 * M, availH = PH - 2 * M - 20;
            float s = availW / b.getWidth();
            if (b.getHeight() * s > availH) s = availH / b.getHeight();
            float dw = b.getWidth() * s, dh = b.getHeight() * s;
            if (page == null || y + dh + 16 > PH - M) {
                if (page != null) { doc.finishPage(page); for (Bitmap x : onPage) x.recycle(); onPage.clear(); }
                pageNo++;
                page = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, pageNo).create());
                cv = page.getCanvas();
                y = M;
                if (pageNo == 1) {
                    cv.drawText(book, PW - M, y + 20, title);
                    cv.drawText(clips.size() + " فائدة • " +
                            new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date()), PW - M, y + 38, small);
                    y += 56;
                    cv.drawLine(M, y - 8, PW - M, y - 8, line);
                }
                cv.drawText(String.valueOf(pageNo), PW / 2f + 4, PH - 14, small);
            }
            cv.drawText(k.page > 0 ? n + "  •  ص " + k.page : String.valueOf(n), PW - M, y + 10, small);
            y += 14;
            float x = M + (availW - dw) / 2;
            cv.drawBitmap(b, null, new RectF(x, y, x + dw, y + dh), img);
            onPage.add(b);
            y += dh + 8;
            cv.drawLine(M + 40, y, PW - M - 40, y, line);
            y += 10;
        }
        if (page == null) { doc.close(); throw new Exception("no clips"); }
        doc.finishPage(page);
        for (Bitmap x : onPage) x.recycle();

        String name = clean(book) + " - فوائد.pdf";
        ContentResolver r = c.getContentResolver();
        Uri col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try {
            r.delete(col, MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                    new String[]{name, pdfDir()});
        } catch (Exception ignored) { }
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, pdfDir());
        Uri uri = r.insert(col, v);
        if (uri == null) { doc.close(); throw new Exception("insert failed"); }
        try (OutputStream os = r.openOutputStream(uri)) { doc.writeTo(os); }
        doc.close();
        return uri;
    }


    /** Every book in one PDF: cover, contents, then each book's fawaid with page numbers. */
    static Uri exportAll(Context c, Map<String, List<Clip>> books) throws Exception {
        final int PW = 595, PH = 842, M = 40;
        PdfDocument doc = new PdfDocument();
        Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
        big.setColor(Color.BLACK); big.setTextSize(40); big.setTypeface(Typeface.DEFAULT_BOLD); big.setTextAlign(Paint.Align.CENTER);
        Paint h = new Paint(Paint.ANTI_ALIAS_FLAG);
        h.setColor(Color.BLACK); h.setTextSize(22); h.setTypeface(Typeface.DEFAULT_BOLD); h.setTextAlign(Paint.Align.RIGHT);
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(Color.BLACK); body.setTextSize(14); body.setTextAlign(Paint.Align.RIGHT);
        Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
        small.setColor(Color.DKGRAY); small.setTextSize(10); small.setTextAlign(Paint.Align.RIGHT);
        Paint mid = new Paint(small); mid.setTextAlign(Paint.Align.CENTER);
        Paint line = new Paint(); line.setColor(Color.LTGRAY); line.setStrokeWidth(1);
        Paint thick = new Paint(); thick.setColor(Color.BLACK); thick.setStrokeWidth(2);

        int total = 0;
        for (List<Clip> l : books.values()) total += l.size();
        String today = new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date());
        int pageNo = 0;

        // cover
        PdfDocument.Page pg = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
        Canvas cv = pg.getCanvas();
        cv.drawLine(PW / 2f - 60, PH / 2f - 90, PW / 2f + 60, PH / 2f - 90, thick);
        cv.drawText("فوائدي", PW / 2f, PH / 2f - 30, big);
        Paint sub = new Paint(body); sub.setTextAlign(Paint.Align.CENTER); sub.setTextSize(16);
        cv.drawText(books.size() + " كتاب  •  " + total + " فائدة", PW / 2f, PH / 2f + 10, sub);
        cv.drawText(today, PW / 2f, PH / 2f + 34, mid);
        cv.drawLine(PW / 2f - 60, PH / 2f + 60, PW / 2f + 60, PH / 2f + 60, thick);
        doc.finishPage(pg);

        // contents
        pg = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
        cv = pg.getCanvas();
        float y = M + 24;
        cv.drawText("الفهرس", PW - M, y, h);
        y += 30;
        int n = 1;
        for (Map.Entry<String, List<Clip>> e : books.entrySet()) {
            if (y > PH - M - 20) {
                cv.drawText(String.valueOf(pageNo), PW / 2f + 4, PH - 16, small);
                doc.finishPage(pg);
                pg = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
                cv = pg.getCanvas(); y = M + 24;
            }
            cv.drawText(n++ + ".  " + e.getKey(), PW - M, y, body);
            Paint left = new Paint(small); left.setTextAlign(Paint.Align.LEFT);
            cv.drawText(e.getValue().size() + " فائدة", M, y, left);
            y += 8;
            cv.drawLine(M, y, PW - M, y, line);
            y += 20;
        }
        cv.drawText(String.valueOf(pageNo), PW / 2f + 4, PH - 16, small);
        doc.finishPage(pg);

        // books
        for (Map.Entry<String, List<Clip>> e : books.entrySet()) {
            pg = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
            cv = pg.getCanvas();
            y = M + 24;
            cv.drawText(e.getKey(), PW - M, y, h);
            y += 18;
            cv.drawText(e.getValue().size() + " فائدة", PW - M, y, small);
            y += 10;
            cv.drawLine(M, y, PW - M, y, thick);
            y += 18;
            int k = 0;
            for (Clip clip : e.getValue()) {
                Bitmap b;
                try { b = load(c, clip.uri); } catch (Exception ex) { continue; }
                if (b == null) continue;
                k++;
                float availW = PW - 2 * M, availH = PH - 2 * M - 40;
                float s = availW / b.getWidth();
                if (b.getHeight() * s > availH) s = availH / b.getHeight();
                float dw = b.getWidth() * s, dh = b.getHeight() * s;
                if (y + dh + 30 > PH - M) {
                    cv.drawText(String.valueOf(pageNo), PW / 2f + 4, PH - 16, small);
                    doc.finishPage(pg);
                    pg = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, ++pageNo).create());
                    cv = pg.getCanvas();
                    y = M;
                    cv.drawText(e.getKey(), PW - M, y, small);
                    y += 16;
                }
                cv.drawText(clip.page > 0 ? k + "  •  ص " + clip.page : String.valueOf(k), PW - M, y + 10, small);
                y += 14;
                float x = M + (availW - dw) / 2;
                cv.drawBitmap(b, null, new RectF(x, y, x + dw, y + dh), img);
                b.recycle();
                y += dh + 8;
                cv.drawLine(M + 40, y, PW - M - 40, y, line);
                y += 12;
            }
            cv.drawText(String.valueOf(pageNo), PW / 2f + 4, PH - 16, small);
            doc.finishPage(pg);
        }

        String name = "كل الفوائد.pdf";
        ContentResolver r = c.getContentResolver();
        Uri col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try {
            r.delete(col, MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                    new String[]{name, pdfDir()});
        } catch (Exception ignored) { }
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, pdfDir());
        Uri uri = r.insert(col, v);
        if (uri == null) { doc.close(); throw new Exception("insert failed"); }
        try (OutputStream os = r.openOutputStream(uri)) { doc.writeTo(os); }
        doc.close();
        return uri;
    }
}
