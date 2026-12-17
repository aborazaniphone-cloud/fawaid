package com.fawaid.reader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Shows the captured page. Finger drags a box around the useful part (select mode)
 *  or draws like a highlighter pen (pen mode). */
public class CropView extends View {
    final Bitmap src;
    final Matrix m = new Matrix(), inv = new Matrix();
    RectF sel = null;
    boolean pen = false;
    final List<Path> paths = new ArrayList<>();
    Path cur;
    float sx, sy, lx, ly;

    final Paint penP = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dim = new Paint();
    final Paint frame = new Paint();

    public CropView(Context c, Bitmap b) {
        super(c);
        src = b;
        penP.setStyle(Paint.Style.STROKE);
        penP.setStrokeCap(Paint.Cap.ROUND);
        penP.setStrokeJoin(Paint.Join.ROUND);
        penP.setColor(0x66000000);
        penP.setStrokeWidth(Math.max(14, b.getWidth() / 70f));
        dim.setColor(0x77000000);
        frame.setStyle(Paint.Style.STROKE);
        frame.setColor(Color.BLACK);
        frame.setStrokeWidth(Math.max(4, b.getWidth() / 300f));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float s = Math.min(w / (float) src.getWidth(), h / (float) src.getHeight());
        m.reset();
        m.postScale(s, s);
        m.postTranslate((w - src.getWidth() * s) / 2f, (h - src.getHeight() * s) / 2f);
        m.invert(inv);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float[] p = {e.getX(), e.getY()};
        inv.mapPoints(p);
        float x = clamp(p[0], src.getWidth()), y = clamp(p[1], src.getHeight());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                sx = x; sy = y; lx = x; ly = y;
                if (pen) { cur = new Path(); cur.moveTo(x, y); paths.add(cur); }
                else sel = new RectF(x, y, x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                if (pen && cur != null) {
                    cur.quadTo(lx, ly, (x + lx) / 2, (y + ly) / 2);
                    lx = x; ly = y;
                } else if (sel != null) {
                    sel.set(Math.min(sx, x), Math.min(sy, y), Math.max(sx, x), Math.max(sy, y));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (pen && cur != null) { cur.lineTo(x, y); cur = null; }
                else if (sel != null && (sel.width() < 20 || sel.height() < 20)) sel = null;
                break;
        }
        invalidate();
        return true;
    }

    static float clamp(float v, int max) { return Math.max(0, Math.min(max, v)); }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(Color.WHITE);
        c.save();
        c.concat(m);
        c.drawBitmap(src, 0, 0, null);
        for (Path p : paths) c.drawPath(p, penP);
        if (sel != null) {
            int W = src.getWidth(), H = src.getHeight();
            c.drawRect(0, 0, W, sel.top, dim);
            c.drawRect(0, sel.bottom, W, H, dim);
            c.drawRect(0, sel.top, sel.left, sel.bottom, dim);
            c.drawRect(sel.right, sel.top, W, sel.bottom, dim);
            c.drawRect(sel, frame);
        }
        c.restore();
    }

    void undo() {
        if (!paths.isEmpty() && (pen || sel == null)) paths.remove(paths.size() - 1);
        else if (sel != null) sel = null;
        else if (!paths.isEmpty()) paths.remove(paths.size() - 1);
        invalidate();
    }

    /** The chosen part (or the whole page if nothing was boxed), with pen marks burned in. */
    Bitmap result() {
        Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(out);
        for (Path p : paths) c.drawPath(p, penP);
        if (sel == null) return out;
        int l = (int) sel.left, t = (int) sel.top;
        int w = Math.max(1, Math.min(out.getWidth() - l, (int) sel.width()));
        int h = Math.max(1, Math.min(out.getHeight() - t, (int) sel.height()));
        Bitmap crop = Bitmap.createBitmap(out, l, t, w, h);
        if (crop != out) out.recycle();
        return crop;
    }
}
