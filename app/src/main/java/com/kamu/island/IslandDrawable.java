package com.kamu.island;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Latar pil, disamakan piksel demi piksel dengan Hyper Island Poco F7
 * (diukur dari screenshot v12, kepadatan 3,2 px/dp):
 *   - cincin luar samar 2 px, rgb(31,31,31)
 *   - cincin dalam 2 px, rgb(58,58,58)
 *   - isi hitam pekat
 * Bentuk: kapsul (radius = setengah tinggi).
 */
public class IslandDrawable extends Drawable {
    static final int TEPI_LUAR = 31;
    static final int TEPI_DALAM = 58;

    private final Paint luar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dalam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint isi = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float tebalLuar, tebalDalam;

    public IslandDrawable(float tebalLuar, float tebalDalam) {
        this.tebalLuar = tebalLuar;
        this.tebalDalam = tebalDalam;
        luar.setColor(Color.rgb(TEPI_LUAR, TEPI_LUAR, TEPI_LUAR));
        dalam.setColor(Color.rgb(TEPI_DALAM, TEPI_DALAM, TEPI_DALAM));
        isi.setColor(Color.BLACK);
    }

    private float tepi = 1f; // 0 = tanpa garis tepi (titik saat panel ditarik), 1 = penuh

    /** Kekuatan garis tepi 0..1. Pulau Poco menghilangkan tepinya saat menyusut ke kamera. */
    public void setTepi(float t) {
        t = Math.max(0f, Math.min(1f, t));
        if (t == tepi) return;
        tepi = t;
        invalidateSelf();
    }

    public float getTepi() { return tepi; }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        if (tepi >= 1f) {
            luar.setAlpha(255);
            dalam.setAlpha(255);
            kapsul(c, b, 0f, luar);
            kapsul(c, b, tebalLuar, dalam);
            kapsul(c, b, tebalLuar + tebalDalam, isi);
        } else {
            // dasar hitam penuh, lalu tepi yang memudar di atasnya
            kapsul(c, b, 0f, isi);
            if (tepi > 0f) {
                luar.setAlpha(Math.round(255 * tepi));
                dalam.setAlpha(Math.round(255 * tepi));
                kapsul(c, b, 0f, luar);
                kapsul(c, b, tebalLuar, dalam);
                kapsul(c, b, tebalLuar + tebalDalam, isi);
            }
        }
    }

    private void kapsul(Canvas c, Rect b, float inset, Paint p) {
        r.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        if (r.width() <= 0 || r.height() <= 0) return;
        float rad = Math.min(r.width(), r.height()) / 2f;
        c.drawRoundRect(r, rad, rad, p);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
