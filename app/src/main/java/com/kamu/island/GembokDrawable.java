package com.kamu.island;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** v28.2: ikon gembok putih untuk reaksi buka kunci. buka 0 = terkunci, 1 = terbuka. */
final class GembokDrawable extends Drawable {
    private final Paint isi = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint garis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float buka = 0f;

    GembokDrawable() {
        isi.setColor(0xFFFFFFFF);
        garis.setColor(0xFFFFFFFF);
        garis.setStyle(Paint.Style.STROKE);
        garis.setStrokeCap(Paint.Cap.ROUND);
    }

    void setBuka(float b) {
        buka = b;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) * 0.78f;
        float cx = b.exactCenterX(), cy = b.exactCenterY();
        float left = cx - s * 0.36f, right = cx + s * 0.36f;
        float top = cy - s * 0.02f, bottom = cy + s * 0.46f;
        // Badan gembok
        c.drawRoundRect(new RectF(left, top, right, bottom), s * 0.1f, s * 0.1f, isi);
        // Lengkung (shackle): terangkat & bergeser ke kanan saat terbuka (seperti gembok iPhone)
        float tebal = s * 0.11f;
        garis.setStrokeWidth(tebal);
        float r = s * 0.22f;
        float naik = s * 0.16f * buka;
        float geser = s * 0.30f * buka;
        float lx = cx - r + geser, rx = cx + r + geser;
        float atas = top - s * 0.40f - naik;
        c.drawArc(new RectF(lx, atas, rx, atas + 2 * r), 180, 180, false, garis);
        float bawahKaki = top + tebal * 0.3f;
        // Kaki kanan selalu masuk ke badan; kaki kiri terlepas saat terbuka.
        c.drawLine(rx, atas + r, rx, bawahKaki - naik, garis);
        c.drawLine(lx, atas + r, lx, bawahKaki - naik - s * 0.14f * buka, garis);
        // Lubang kunci
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF000000);
        c.drawCircle(cx, top + (bottom - top) * 0.45f, s * 0.06f, p);
    }

    @Override public void setAlpha(int a) { isi.setAlpha(a); garis.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter cf) { isi.setColorFilter(cf); garis.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
