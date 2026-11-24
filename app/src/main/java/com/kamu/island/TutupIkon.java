package com.kamu.island;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

/**
 * Seperti HyperOS saat pulau melebar: jam & baterai diam, ikon di antaranya (notifikasi,
 * hotspot, sinyal) BERGESER ke luar sambil kabur & memudar, lalu kembali saat pulau mengecil.
 * Ikon sistem tidak bisa kita gerakkan, jadi: tempat ikon asli ditutup latar tiruan (tiap kolom =
 * gradasi dari latar tepat di atas & di bawah pita ikon), lalu potongan gambar ikon dari screenshot
 * digambar di atasnya dan digerakkan. Jendela ini dipasang di BAWAH pil (pil dipasang ulang saat
 * sedang jadi titik kamera), jadi tidak perlu dilubangi.
 */
class TutupIkon {
    static final long KELUAR_MS = 220;
    static final long MASUK_MS = 260;

    private static final class Grup {
        Rect r;            // kotak ikon (px layar)
        int arah;          // -1 = bergeser ke kiri (ke jam), +1 = ke kanan (ke baterai)
        Bitmap latar, tajam, kabur;
    }

    private final WindowManager wm;
    private final View view;
    private final WindowManager.LayoutParams lp;
    private final int atas;
    private final Grup[] grup = new Grup[2];
    private final Paint cat = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private float p = 0f;              // 0 = ikon di tempat asli, 1 = sudah bergeser & hilang
    private ValueAnimator anim;
    private boolean terpasang = false, siap = false, mintaKeluar = false;
    boolean memudar = false;

    TutupIkon(Context ctx, WindowManager wm, int W, int y0, int y1) {
        this.wm = wm;
        this.atas = y0;
        view = new View(ctx) {
            @Override protected void onDraw(Canvas c) { gambar(c); }
        };
        lp = new WindowManager.LayoutParams(W, y1 - y0,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = y0;
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setFitInsetsTypes(0);
        }
    }

    boolean pasang() {
        try { wm.addView(view, lp); terpasang = true; } catch (Exception e) {
            DebugLog.add("Tutup ikon gagal: " + e);
            return false;
        }
        return true;
    }

    /** Screenshot & kotak ikon siap. Belum terlihat beda (ikon tiruan tepat di tempat aslinya). */
    void siapkan(Bitmap layar, Rect[] kotak) {
        if (memudar || !terpasang || layar == null) return;
        pakai(buat(layar, kotak));
    }

    /** Bagian berat (boleh di thread latar): potongan ikon, versi kabur, latar tiruan. */
    Object buat(Bitmap layar, Rect[] kotak) {
        Grup[] hasil = new Grup[2];
        if (layar == null) return hasil;
        int H = layar.getHeight(), Wl = layar.getWidth();
        for (int k = 0; k < 2 && k < kotak.length; k++) {
            if (kotak[k].isEmpty()) continue;
            Rect r = new Rect(kotak[k]);
            r.inset(-3, -3);
            // Jangan sampai menutupi jam (kiri) / baterai (kanan).
            if (k == 0) { r.left = kotak[0].left; r.right = (int) Math.min(r.right, Math.floor(kiriMaks)); }
            else { r.right = kotak[1].right; r.left = (int) Math.max(r.left, Math.ceil(kananMin)); }
            r.left = Math.max(0, r.left);
            r.right = Math.min(Wl, r.right);
            r.top = Math.max(4, r.top);
            r.bottom = Math.min(H - 5, r.bottom);
            if (r.width() < 4 || r.height() < 4) continue;
            Grup g = new Grup();
            g.r = r;
            g.arah = k == 0 ? -1 : 1;
            g.latar = buatLatar(layar, r, pil);
            g.tajam = Bitmap.createBitmap(layar, r.left, r.top, r.width(), r.height())
                    .copy(Bitmap.Config.ARGB_8888, true);
            if (pil != null) hapusPil(g.tajam, g.latar, r, pil);
            Bitmap kecil = Bitmap.createScaledBitmap(g.tajam,
                    Math.max(1, r.width() / 6), Math.max(1, r.height() / 6), true);
            g.kabur = Bitmap.createScaledBitmap(kecil, r.width(), r.height(), true);
            kecil.recycle();
            hasil[k] = g;
        }
        return hasil;
    }

    /** Pakai hasil buat() (di thread utama). */
    void pakai(Object hasil) {
        if (memudar || !terpasang || hasil == null) return;
        Grup[] g = (Grup[]) hasil;
        grup[0] = g[0];
        grup[1] = g[1];
        siap = true;
        view.invalidate();
        if (mintaKeluar && p < 1f) keluar();
    }

    /** isiUlang dengan hasil buat() yang sudah jadi. */
    void isiUlangDengan(Object hasil, boolean tersembunyi) {
        if (anim != null) anim.cancel();
        if (view.getVisibility() != View.VISIBLE) lanjut();
        versi++;
        for (int i = 0; i < grup.length; i++) grup[i] = null;
        siap = false;
        memudar = false;
        mintaKeluar = tersembunyi;
        p = tersembunyi ? 1f : 0f;
        pakai(hasil);
        view.invalidate();
    }

    /** Langsung dalam keadaan ikon tersembunyi (tanpa animasi), mis. saat latar diperbarui. */
    void tersembunyi() {
        if (anim != null) anim.cancel();
        mintaKeluar = true;
        p = 1f;
        view.invalidate();
    }

    boolean siap() { return siap; }
    boolean sudahKeluar() { return mintaKeluar; }

    // Penutup tidak boleh menimpa pil (jendela ini bisa berada di atas pil).
    private float kiriMaks = Float.MAX_VALUE, kananMin = -Float.MAX_VALUE;
    void setBatasPil(float kiri, float kanan) { kiriMaks = kiri; kananMin = kanan; }

    /** Pulau mulai melebar: ikon bergeser keluar & hilang. */
    void keluar() {
        mintaKeluar = true;
        if (!siap || memudar) return;
        ke(1f, KELUAR_MS, null);
    }

    /** Pulau mengecil: ikon kembali ke tempatnya, lalu jendela dilepas. */
    void pudar() {
        if (memudar) return;
        memudar = true;
        if (!siap || p <= 0f) { hapus(); return; }
        ke(0f, MASUK_MS, this::hapus);
    }

    // ===== Mode permanen: satu jendela (di bawah pil) yang isinya diganti-ganti =====
    private boolean tetap = false;
    private int versi = 0;

    void jadikanTetap() { tetap = true; }

    /** Panel dibuka: simpan gambar ikon, sembunyikan jendela; ikon kembali normal di tempatnya. */
    void jeda() {
        if (anim != null) anim.cancel();
        versi++;
        memudar = false;
        mintaKeluar = false;
        p = 0f;
        view.setVisibility(View.INVISIBLE);
    }

    /** Panel ditutup: tampilkan lagi (ikon tiruan tepat di tempat aslinya, siap bergeser). */
    void lanjut() {
        if (view.getVisibility() == View.VISIBLE) return;
        // Muncul memudar (panel di atasnya masih memudar keluar): tidak ada kotak latar mendadak.
        view.setAlpha(0f);
        view.setVisibility(View.VISIBLE);
        view.animate().alpha(1f).setDuration(220).start();
    }

    /** Kosongkan isi (ikon asli terlihat lagi apa adanya); jendela tetap terpasang. */
    void kosongkan() {
        view.animate().cancel();
        view.setAlpha(1f);
        view.setVisibility(View.VISIBLE);
        if (anim != null) anim.cancel();
        versi++;
        for (int i = 0; i < grup.length; i++) grup[i] = null;
        siap = false;
        mintaKeluar = false;
        memudar = false;
        p = 0f;
        view.invalidate();
    }

    boolean aktif() { return siap && !memudar; }

    /** Ganti isi dengan screenshot baru. tersembunyi: langsung dalam keadaan ikon hilang. */
    void isiUlang(Bitmap layar, Rect[] kotak, boolean tersembunyi) {
        if (anim != null) anim.cancel();
        versi++;
        for (int i = 0; i < grup.length; i++) grup[i] = null;
        siap = false;
        memudar = false;
        mintaKeluar = tersembunyi;
        p = tersembunyi ? 1f : 0f;
        siapkan(layar, kotak);
        view.invalidate();
    }

    /** Ikon kembali ke tempatnya (animasi), lalu isi dikosongkan. */
    void kembalikan() {
        if (!siap || memudar) { kosongkan(); return; }
        memudar = true;
        final int v = versi;
        ke(0f, MASUK_MS, () -> { if (versi == v) kosongkan(); });
    }

    /** Lepas jendela permanen (layanan berhenti). */
    void lepas() {
        tetap = false;
        hapus();
    }

    void hapus() {
        if (tetap) { kosongkan(); return; }
        if (anim != null) anim.cancel();
        if (terpasang) {
            try { wm.removeViewImmediate(view); } catch (Exception ignored) { }
            terpasang = false;
        }
        memudar = true;
    }

    private void gambar(Canvas c) {
        if (!siap) return;
        for (Grup g : grup) {
            if (g == null) continue;
            float L = g.r.left, T = g.r.top - atas, w = g.r.width(), h = g.r.height();
            c.save();
            c.clipRect(L, T, L + w, T + h);
            cat.setAlpha(255);
            c.drawBitmap(g.latar, L, T, cat);
            float geser = g.arah * p * w * 0.55f;
            float hilang = Math.min(1f, p * 1.25f);
            float aKabur = Math.min(1f, p * 3f);
            dst.set(L + geser, T, L + geser + w, T + h);
            src.set(0, 0, (int) w, (int) h);
            cat.setAlpha(Math.round(255 * (1f - hilang) * (1f - aKabur)));
            c.drawBitmap(g.tajam, src, dst, cat);
            cat.setAlpha(Math.round(255 * (1f - hilang) * aKabur));
            c.drawBitmap(g.kabur, src, dst, cat);
            c.restore();
        }
    }

    private void ke(float to, long ms, Runnable akhir) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(p, to);
        anim.setDuration(ms);
        anim.setInterpolator(new DecelerateInterpolator(1.2f));
        anim.addUpdateListener(v -> { p = (float) v.getAnimatedValue(); view.invalidate(); });
        if (akhir != null) {
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                boolean batal;
                @Override public void onAnimationCancel(android.animation.Animator a) { batal = true; }
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (!batal) akhir.run();
                }
            });
        }
        anim.start();
    }

    /** Latar tiruan untuk kotak r: tiap kolom gradasi dari baris tepat di atas & di bawah r. */
    // Pil kita yang ikut terekam di screenshot (px layar); bagiannya tidak boleh tersalin.
    private RectF pil;
    void setPil(RectF r) { pil = r == null ? null : new RectF(r); }

    private static Bitmap buatLatar(Bitmap layar, Rect r, RectF pil) {
        int W = layar.getWidth(), H = layar.getHeight();
        int[] a = baris(layar, r.top - 4, r.top - 1, W);
        int[] b = baris(layar, r.bottom, r.bottom + 3, W);
        int[] a2 = a, b2 = b;
        if (pil != null) {
            // Kolom yang dilewati pil: ambil warna latar di atas & di bawah pil.
            int pa = (int) Math.floor(pil.top) - 3, pb = (int) Math.ceil(pil.bottom) + 2;
            if (pa - 3 >= 0) a2 = baris(layar, pa - 3, pa, W);
            if (pb + 3 < H) b2 = baris(layar, pb, pb + 3, W);
        }
        int w = r.width(), h = r.height();
        int[] px = new int[w * h];
        for (int i = 0; i < w; i++) {
            int x = r.left + i;
            boolean diPil = pil != null && x >= pil.left - 6 && x <= pil.right + 6;
            int ca = diPil ? a2[x] : a[x], cb = diPil ? b2[x] : b[x];
            for (int j = 0; j < h; j++) px[j * w + i] = campur(ca, cb, (j + 0.5f) / h);
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Ganti piksel di dalam kapsul pil (+ tepi halus) dengan latar tiruan. */
    private static void hapusPil(Bitmap tajam, Bitmap latar, Rect r, RectF pil) {
        float rad = pil.height() / 2f, cy = pil.centerY();
        float m = 3f;
        for (int j = 0; j < tajam.getHeight(); j++) {
            float y = r.top + j + 0.5f;
            if (y < pil.top - m || y > pil.bottom + m) continue;
            for (int i = 0; i < tajam.getWidth(); i++) {
                float x = r.left + i + 0.5f;
                float kx = Math.max(pil.left + rad, Math.min(pil.right - rad, x));
                float dx = x - kx, dy = y - cy;
                if (dx * dx + dy * dy <= (rad + m) * (rad + m)) tajam.setPixel(i, j, latar.getPixel(i, j));
            }
        }
    }

    /** Rata-rata baris ya..yb, dihaluskan mendatar (kotak 9 px) supaya tidak berbintik. */
    private static int[] baris(Bitmap b, int ya, int yb, int W) {
        int n = yb - ya + 1;
        long[] r = new long[W], g = new long[W], bl = new long[W];
        int[] tmp = new int[W];
        for (int y = ya; y <= yb; y++) {
            b.getPixels(tmp, 0, W, 0, Math.max(0, Math.min(b.getHeight() - 1, y)), W, 1);
            for (int i = 0; i < W; i++) {
                r[i] += Color.red(tmp[i]); g[i] += Color.green(tmp[i]); bl[i] += Color.blue(tmp[i]);
            }
        }
        int[] out = new int[W];
        int k = 4;
        for (int i = 0; i < W; i++) {
            long sr = 0, sg = 0, sb = 0; int c = 0;
            for (int d = -k; d <= k; d++) {
                int x = i + d;
                if (x < 0 || x >= W) continue;
                sr += r[x]; sg += g[x]; sb += bl[x]; c++;
            }
            c *= n;
            out[i] = Color.rgb((int) (sr / c), (int) (sg / c), (int) (sb / c));
        }
        return out;
    }

    private static int campur(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
}
