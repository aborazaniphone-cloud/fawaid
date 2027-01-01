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
        Uri uri; String name; int page; int pageEnd; int order;
        String pages() { return page <= 0 ? "" : pageEnd > page ? page + "–" + pageEnd : String.valueOf(page); }
    }

    static int pageOf(String name) {
        if (name == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_p(\\d+)[-_]").matcher(name);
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

    static Uri saveClip(Context c, Bitmap bmp, String book, int page) throws Exception { return saveClip(c, bmp, book, page, 0); }

    static int pageEndOf(String name) {
        if (name == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_p\\d+-(\\d+)_").matcher(name);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** two pieces of one faida, one under the other */
    static Bitmap stitch(Bitmap a, Bitmap b) {
        int w = Math.max(a.getWidth(), b.getWidth()), gap = 14;
        Bitmap out = Bitmap.createBitmap(w, a.getHeight() + gap + b.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.WHITE);
        cv.drawBitmap(a, (w - a.getWidth()) / 2f, 0, null);
        cv.drawBitmap(b, (w - b.getWidth()) / 2f, a.getHeight() + gap, null);
        return out;
    }

    static Uri saveClip(Context c, Bitmap bmp, String book, int page, int pageEnd) throws Exception {
        book = clean(book);
        if (book.isEmpty()) book = "كتاب بدون اسم";
        String name = "faida_" + (page > 0 ? "p" + page + (pageEnd > page ? "-" + pageEnd : "") + "_" : "") + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".png";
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
                k.pageEnd = pageEndOf(k.name);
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
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o2); }
        return darken(c, b);
    }

    /** the saved picture as it is, at full size (for joining) */
    static Bitmap loadRaw(Context c, Uri u) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            Bitmap b = BitmapFactory.decodeStream(in);
            if (b == null) throw new Exception("الصورة ما انقرأت");
            return b;
        }
    }

    static int darkLevel(Context c) { return c.getSharedPreferences(PREFS, 0).getInt("dark", 0); }

    static void setDarkLevel(Context c, int l) { c.getSharedPreferences(PREFS, 0).edit().putInt("dark", l).apply(); }

    /** Makes the text blacker while keeping the paper white (the saved picture is not changed). */
    static Bitmap darken(Context c, Bitmap src) {
        int level = darkLevel(c);
        if (src == null || level <= 0) return src;
        float k = level == 1 ? 1.7f : 2.6f;        // contrast
        float paper = 238f;                         // this grey stays where it is: the page
        float t = (1 - k) * paper;
        float lr = 0.299f * k, lg = 0.587f * k, lb = 0.114f * k;
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix(new float[]{
                lr, lg, lb, 0, t,
                lr, lg, lb, 0, t,
                lr, lg, lb, 0, t,
                0, 0, 0, 1, 0});
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.WHITE);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
        cv.drawBitmap(src, 0, 0, p);
        src.recycle();
        return out;
    }

    /** Merges all clips of a book into one A4 PDF, stacked one after another. */
    static Uri mergePdf(Context c, String book, List<Clip> clips) throws Exception {
        if (clips.isEmpty()) throw new Exception("no clips");
        return savePdf(c, PdfMaker.book(c, book, clips), clean(book) + " - فوائد.pdf");
    }

    static Uri savePdf(Context c, PdfDocument doc, String name) throws Exception {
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


    static Uri exportAll(Context c, Map<String, List<Clip>> books) throws Exception {
        return savePdf(c, PdfMaker.all(c, books), "كل الفوائد.pdf");
    }
}
