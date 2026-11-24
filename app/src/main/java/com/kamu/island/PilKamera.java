package com.kamu.island;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

import java.util.List;

/**
 * v28 Bagian 3: pil kecil di lubang kamera saat layar penuh (game / video), juga saat HP miring
 * (kamera ada di samping layar). Satu jendela aksesibilitas berukuran tetap, tembus sentuh,
 * menggambar kapsulnya sendiri (tumbuh dari titik kamera / menyusut ke kamera seperti pulau Poco).
 * Posisi dari DisplayCutout + rotasi layar, bukan posisi tetap di atas.
 */
final class PilKamera {
    // Ukuran sama dengan pil diam (dp) dan pulau Poco (3,2 px/dp)
    private static final float PANJANG = 100f;
    private static final float TEBAL = 115 / 3.2f;
    private static final float JARAK_TEPI = 27 / 3.2f;
    private static final float TITIK_W = 67 / 3.2f;
    private static final float TITIK_H = 66 / 3.2f;
    private static final float TEPI = 2 / 3.2f;
    private static final float MARGIN = 6f;

    private final Context ctx;
    private final WindowManager wm;
    private final float d;
    private Gambar view;
    private WindowManager.LayoutParams lp;
    private ValueAnimator anim;
    private boolean tampil = false;
    private int rotasiPasang = -1;
    /** 0 = belum, 1..0 = ukuran kapsul relatif (0 = titik kamera). */
    private float skala = 0f;
    private float alpha = 0f;

    PilKamera(Context ctx) {
        this.ctx = ctx;
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        this.d = ctx.getResources().getDisplayMetrics().density;
    }

    private static void log(String s) { DebugLog.add("[PilKamera] " + s); }

    boolean tampil() { return tampil; }

    /** Tumbuh dari titik kamera ke pil kecil. */
    void munculkan(String alasan) {
        try {
            int rot = rotasi();
            if (view != null && rot != rotasiPasang) lepas();  // layar berputar: pasang ulang
            if (view == null && !pasang()) return;
            if (tampil) return;
            tampil = true;
            log("Tampil (" + alasan + ")");
            animasikan(1f, 1f, 600, new IslandService.Pegas(0.7f, 16.3f, 0.6f));
        } catch (Throwable t) {
            log("GAGAL tampil: " + android.util.Log.getStackTraceString(t));
        }
    }

    /** Menyusut ke titik kamera lalu hilang. langsung = tanpa animasi. */
    void sembunyikan(String alasan, boolean langsung) {
        try {
            if (!tampil && !langsung) return;
            if (tampil) log("Disembunyikan: " + alasan);
            tampil = false;
            if (view == null) return;
            if (langsung) {
                if (anim != null) anim.cancel();
                skala = 0f;
                alpha = 0f;
                view.invalidate();
                return;
            }
            animasikan(0f, 0f, 260, new DecelerateInterpolator(1.5f));
        } catch (Throwable t) {
            log("GAGAL sembunyi: " + t);
        }
    }

    void lepas() {
        if (anim != null) anim.cancel();
        if (view != null) {
            try { wm.removeView(view); } catch (Throwable ignored) { }
        }
        view = null;
        tampil = false;
        skala = 0f;
        alpha = 0f;
        rotasiPasang = -1;
    }

    // ---------------------------------------------------------------- posisi

    private int rotasi() {
        try {
            return wm.getDefaultDisplay().getRotation();
        } catch (Throwable t) {
            return Surface.ROTATION_0;
        }
    }

    /**
     * Pusat lubang kamera di layar saat ini dan sisi tempatnya menempel:
     * 0 = atas, 1 = kiri, 2 = bawah, 3 = kanan.
     */
    private int[] posisiKamera(Point layar) {
        Display dsp = wm.getDefaultDisplay();
        dsp.getRealSize(layar);
        int rot = dsp.getRotation();
        Rect lubang = null;
        if (Build.VERSION.SDK_INT >= 29) {
            DisplayCutout c = dsp.getCutout();
            if (c != null) {
                List<Rect> r = c.getBoundingRects();
                if (!r.isEmpty()) lubang = r.get(0);
            }
        }
        int cx, cy, sisi;
        if (lubang != null) {
            cx = lubang.centerX();
            cy = lubang.centerY();
            int keAtas = lubang.top, keKiri = lubang.left;
            int keBawah = layar.y - lubang.bottom, keKanan = layar.x - lubang.right;
            int min = Math.min(Math.min(keAtas, keKiri), Math.min(keBawah, keKanan));
            sisi = min == keAtas ? 0 : min == keKiri ? 1 : min == keBawah ? 2 : 3;
        } else {
            // Cadangan: kamera di tengah tepi atas HP (Poco F7: y = 83,5 px saat tegak).
            sisi = rot == Surface.ROTATION_90 ? 1 : rot == Surface.ROTATION_270 ? 3
                    : rot == Surface.ROTATION_180 ? 2 : 0;
            int jarak = Math.round(83.5f);
            cx = sisi == 1 ? jarak : sisi == 3 ? layar.x - jarak : layar.x / 2;
            cy = sisi == 0 ? jarak : sisi == 2 ? layar.y - jarak : layar.y / 2;
        }
        return new int[]{cx, cy, sisi, lubang == null ? 0 : 1};
    }

    private boolean pasang() {
        Point layar = new Point();
        int[] k = posisiKamera(layar);
        int cx = k[0], cy = k[1], sisi = k[2];
        // Seperti pulau Poco asli: saat HP miring pulau tampil di TENGAH ATAS layar (bukan di samping
        // kamera), ukuran & jarak atas sama dengan saat tegak (diukur dari pulau hotspot di game).
        if (sisi != 0) {
            log("Kamera di sisi " + sisi + " (" + cx + "," + cy + "): pil dipindah ke tengah atas seperti Poco");
            sisi = 0;
            cx = layar.x / 2;
        }
        boolean tegak = sisi == 1 || sisi == 3;    // kamera di samping: kapsul berdiri
        int panjang = Math.round(PANJANG * d), tebal = Math.round(TEBAL * d);
        int w = tegak ? tebal : panjang, h = tegak ? panjang : tebal;
        int m = Math.round(MARGIN * d);   // ruang untuk pegas yang sedikit kebablasan
        int jarak = Math.round(JARAK_TEPI * d);
        int x, y;
        if (sisi == 0)      { x = cx - w / 2; y = jarak; }
        else if (sisi == 2) { x = cx - w / 2; y = layar.y - jarak - h; }
        else if (sisi == 1) { x = jarak; y = cy - h / 2; }
        else                { x = layar.x - jarak - w; y = cy - h / 2; }

        view = new Gambar(ctx, tegak);
        int type = ctx instanceof android.accessibilityservice.AccessibilityService
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        lp = new WindowManager.LayoutParams(w + 2 * m, h + 2 * m, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = x - m;
        lp.y = y - m;
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setFitInsetsTypes(0);
        }
        try {
            wm.addView(view, lp);
        } catch (Throwable t) {
            log("GAGAL pasang jendela: " + t);
            view = null;
            return false;
        }
        rotasiPasang = rotasi();
        String[] namaSisi = {"atas", "kiri", "bawah", "kanan"};
        log("Dipasang: rotasi " + (rotasiPasang * 90) + " derajat, layar " + layar.x + "x" + layar.y
                + ", kamera (" + cx + "," + cy + ") di sisi " + namaSisi[sisi]
                + (k[3] == 1 ? " [DisplayCutout]" : " [cadangan, cutout tidak terbaca]")
                + ", pil " + w + "x" + h + " di (" + x + "," + y + ")");
        return true;
    }

    private void animasikan(float keSkala, float keAlpha, long ms, android.animation.TimeInterpolator in) {
        if (anim != null) anim.cancel();
        final float s0 = skala, a0 = alpha;
        if (keSkala > 0f && s0 <= 0.001f) alpha = 1f;   // titik bercincin terlihat sejak awal
        final float a0b = alpha;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(ms);
        anim.setInterpolator(in);
        anim.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            skala = s0 + (keSkala - s0) * t;
            float ta = Math.max(0f, Math.min(1f, t));
            alpha = keSkala > 0f ? a0b : (ta < 0.8f ? a0 : a0 * (1f - (ta - 0.8f) / 0.2f));
            if (view != null) view.invalidate();
        });
        anim.start();
    }

    /** Kapsul yang ukurannya mengikuti 'skala' (0 = titik kamera, 1 = pil kecil). */
    private final class Gambar extends View {
        private final boolean tegak;
        private final IslandDrawable bg;

        Gambar(Context c, boolean tegak) {
            super(c);
            this.tegak = tegak;
            bg = new IslandDrawable(TEPI * d, TEPI * d);
        }

        @Override protected void onDraw(Canvas c) {
            if (alpha <= 0f) return;
            float s = Math.max(0f, skala);
            int m = Math.round(MARGIN * d);
            int W = getWidth() - 2 * m, H = getHeight() - 2 * m;
            float titikW = (tegak ? TITIK_H : TITIK_W) * d, titikH = (tegak ? TITIK_W : TITIK_H) * d;
            float w = titikW + (W - titikW) * s, h = titikH + (H - titikH) * Math.min(1.08f, s);
            w = Math.max(titikW * 0.6f, w);
            h = Math.max(titikH * 0.6f, h);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            bg.setBounds(Math.round(cx - w / 2), Math.round(cy - h / 2),
                    Math.round(cx + w / 2), Math.round(cy + h / 2));
            int simpan = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * Math.min(1f, alpha)));
            bg.draw(c);
            c.restoreToCount(simpan);
        }
    }
}
