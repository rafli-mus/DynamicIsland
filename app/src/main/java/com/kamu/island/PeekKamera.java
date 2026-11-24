package com.kamu.island;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Notifikasi saat pulau Poco aktif, dengan alur "mengecil ke kamera":
 *
 *  A. Menutup pulau Poco persis (pulau utama + gelembung yang terlihat): potongan screenshot
 *     + latar tiruan di bawahnya. Isi memudar, tepi hilang, semuanya mengecil ke lubang kamera.
 *  B. Dari titik, pil chat membesar seperti pegas ke posisi pulau utama (ikon kiri, nama kanan);
 *     gelembung Poco ikut membesar kembali ke tempatnya lalu diserahkan ke gelembung asli.
 *  C. Selesai: semuanya mengecil lagi ke kamera, membesar kosong ke posisi pulau Poco saat itu
 *     (gelembung juga), lalu memudar sehingga pulau Poco asli terlihat lagi.
 *
 * Kecepatan & lengkung diukur dari animasi asli HyperOS saat panel ditarik (video 20 fps):
 *  - menyusut: ukuran mendekat secara eksponensial, k ~ 12/detik (~400 ms sampai titik)
 *  - titik = lubang kamera 67x66 px
 *  - membesar: pegas teredam (redaman 0,7, ~600 ms, kebablasan ~26 px pada lebar 622)
 *
 * Semua digambar di SATU jendela berukuran tetap (tidak ada ubah ukuran jendela per frame),
 * supaya tidak ada celah sekejap atau tepi dobel.
 *
 * Mode "gelembung" (opsional): chat tampil sebagai gelembung bulat di samping pulau Poco.
 */
class PeekKamera {

    interface Aksi {
        void tekan();
        void geserBawah();
    }

    // ===== Waktu & lengkung (dari pengukuran video pulau Poco) =====
    static final long PUDAR_ISI_MS = 50;     // isi memudar 1 frame
    static final long SUSUT_MS = 400;        // ke titik kamera
    static final long TUMBUH_MS = 600;       // pegas sampai tenang
    static final long TEPI_MUNCUL_MS = 150;
    static final long ISI_MUNCUL_TUNDA = 100;
    static final long ISI_MUNCUL_MS = 150;
    static final long AKHIR_PUDAR_MS = 60;   // serah terima ke pulau Poco asli (gambar sama)
    static final TimeInterpolator SUSUT = new Eksponensial(12.2f, 0.4f);
    static final TimeInterpolator TUMBUH = new IslandService.Pegas(0.7f, 16.3f, 0.6f);

    /** Satu bagian pulau Poco (pulau utama atau gelembung) yang ditutup & ikut animasi. */
    private static final class Lapis {
        final RectF rumah;    // posisi aslinya (kotak luar)
        final Rect area;      // = rumah, dibulatkan
        final Rect areaTutup; // sedikit lebih lebar (tepi halus pulau Poco ikut tertutup)
        Bitmap tutup;         // latar tiruan di bawahnya
        Bitmap potong;        // potongan dari screenshot
        Lapis(Rect r, int lebih) {
            area = new Rect(r);
            rumah = new RectF(r);
            areaTutup = new Rect(r);
            areaTutup.inset(-lebih, -lebih);
        }
        void buang() {
            if (tutup != null) { tutup.recycle(); tutup = null; }
            if (potong != null) { potong.recycle(); potong = null; }
        }
    }

    private final Context ctx;
    private final WindowManager wm;
    private final float k;            // skala px pengukuran (3,2 px/dp) ke px layar ini
    private final Aksi aksi;
    private final Jendela view;
    private WindowManager.LayoutParams lp;
    private boolean terpasang = false;
    private final Rect win = new Rect(); // posisi jendela di layar

    // Keadaan gambar (koordinat layar)
    private final RectF pil = new RectF();
    private float aTepi = 1f, aIsi = 0f, aPotong = 0f, aTutup = 0f, aSemua = 1f;
    private Lapis utama;                          // pulau utama Poco
    private final List<Lapis> gel = new ArrayList<>(); // gelembung Poco yang terlihat
    private float sGel = 0f;                      // 0 = gelembung di rumah, 1 = di titik kamera
    private float aGelTepi = 1f, aGelPotong = 1f;
    private boolean gelTampil = false;            // gambar gelembung tiruan
    private Drawable ikon;
    private String judul = "";
    private boolean modeGelembung = false;

    private ValueAnimator anim;
    private boolean bisaSentuh = false;

    // Tampilan pulau Poco sebelum chat kita menutupinya. Dipakai saat kembali ke Poco:
    // pil langsung membesar dengan isi Poco (tanpa jeda pil kosong).
    private Bitmap pocoAwal;
    private final RectF pocoAwalRumah = new RectF();

    /** Isi pulau Poco berubah selama chat tampil: gambar lama tidak boleh dipakai. */
    void pocoBerubah() {
        if (pocoAwal != null) { pocoAwal.recycle(); pocoAwal = null; }
    }

    PeekKamera(Context ctx, WindowManager wm, Aksi aksi) {
        this.ctx = ctx;
        this.wm = wm;
        this.aksi = aksi;
        this.k = ctx.getResources().getDisplayMetrics().density / 3.2f;
        this.view = new Jendela(ctx);
    }

    // =================================================================
    //  Geometri & jendela
    // =================================================================

    /** Titik kamera (67x66 px pengukuran), tengah lubang kamera. */
    RectF titikKamera() {
        float cx = ctx.getResources().getDisplayMetrics().widthPixels / 2f;
        float cy = 83.5f * k;
        float w = 67 * k, h = 66 * k;
        return new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
    }

    /** Pasang jendela tetap yang melingkupi semua kotak yang akan dipakai. */
    private void pasang(List<RectF> kotak) {
        RectF u = new RectF(kotak.get(0));
        for (RectF r : kotak) u.union(r);
        int mx = Math.round(18 * k), my = Math.round(6 * k); // ruang untuk kebablasan pegas
        win.set((int) Math.floor(u.left) - mx, Math.max(0, (int) Math.floor(u.top) - my),
                (int) Math.ceil(u.right) + mx, (int) Math.ceil(u.bottom) + my);
        if (lp == null) {
            lp = new WindowManager.LayoutParams(win.width(), win.height(),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (Build.VERSION.SDK_INT >= 30) {
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                lp.setFitInsetsTypes(0);
            }
        }
        lp.x = win.left;
        lp.y = win.top;
        lp.width = win.width();
        lp.height = win.height();
        try {
            if (!terpasang) { wm.addView(view, lp); terpasang = true; }
            else wm.updateViewLayout(view, lp);
        } catch (Exception e) {
            DebugLog.add("Jendela peek gagal: " + e);
        }
    }

    void hapus() {
        if (anim != null) anim.cancel();
        pocoBerubah();
        if (terpasang) {
            try { wm.removeViewImmediate(view); } catch (Exception ignored) { }
            terpasang = false;
        }
        buangLapis();
    }

    private void buangLapis() {
        if (utama != null) { utama.buang(); utama = null; }
        for (Lapis l : gel) l.buang();
        gel.clear();
    }

    boolean aktif() { return terpasang; }

    private void setSentuh(boolean on) {
        bisaSentuh = on;
        if (lp == null || !terpasang) return;
        int f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        int baru = on ? (lp.flags & ~f) : (lp.flags | f);
        if (baru == lp.flags) return;
        lp.flags = baru;
        try { wm.updateViewLayout(view, lp); } catch (Exception ignored) { }
    }

    // =================================================================
    //  Latar tiruan & potongan dari screenshot
    // =================================================================

    /**
     * Siapkan lapisan pulau utama + gelembung dari screenshot. Latar tiruan tiap lapisan:
     * tiap baris diisi gradasi antara warna tepat di kiri dan kanannya (status bar /
     * wallpaper); sisi yang bersebelahan dengan bagian pulau lain tidak dipakai.
     */
    private void siapkanLapis(Bitmap layar, Rect pocoLuar, List<Rect> gelLuar) {
        siapkanLapis(layar, pocoLuar, gelLuar, null);
    }

    /** hindari: kotak pil chat kita yang ikut ada di screenshot; warna latar diambil di luarnya. */
    private void siapkanLapis(Bitmap layar, Rect pocoLuar, List<Rect> gelLuar, Rect hindari) {
        buangLapis();
        List<Rect> semua = new ArrayList<>();
        semua.add(pocoLuar);
        if (gelLuar != null) semua.addAll(gelLuar);
        // Cincin pulau Poco asli bisa bergeser/berdenyut beberapa px: tutup lebih lebar.
        int lebih = Math.max(1, Math.round(5 * k));
        utama = new Lapis(pocoLuar, lebih);
        if (gelLuar != null) for (Rect g : gelLuar) gel.add(new Lapis(g, lebih));
        List<Lapis> lapis = new ArrayList<>();
        lapis.add(utama);
        lapis.addAll(gel);
        // Satu keputusan untuk semua bagian: diukur di sekitar pulau utama (area terbesar).
        // HP miring (game/video): status bar transparan di atas gambar -> selalu pantulan.
        android.graphics.Point uk = new android.graphics.Point();
        ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealSize(uk);
        boolean miring = uk.x > uk.y;
        boolean tekstur = layar != null && (miring || bertekstur(layar, pocoLuar));
        for (Lapis l : lapis) {
            if (layar == null) continue;
            l.tutup = buatTutup(layar, l.areaTutup, semua, tekstur, hindari);
            l.potong = buatPotong(layar, l.area);
        }
    }

    private static Bitmap buatTutup(Bitmap layar, Rect area, List<Rect> semua, boolean tekstur,
                                    Rect hindari) {
        if (layar == null || area.isEmpty()) return null;
        int W = layar.getWidth(), H = layar.getHeight();
        boolean kiriOk = true, kananOk = true;
        for (Rect g : semua) {
            if (area.contains(g)) continue; // dirinya sendiri
            if (g.right <= area.left + 2 && g.right > area.left - 60) kiriOk = false;
            if (g.left >= area.right - 2 && g.left < area.right + 60) kananOk = false;
        }
        int w = area.width(), h = area.height();
        int[] px = new int[w * h];
        if (tekstur) {
            // Latar bertekstur (misal game): pantulkan gambar tepat di bawah pulau ke atas,
            // dicampur pantulan dari atas di bagian tepi atas. Hasilnya tetap bertekstur.
            int[] baris = new int[w];
            int[] atas = new int[w];
            int top = area.top, bot = area.bottom;
            float[] gain = new float[h];
            for (int j = 0; j < h; j++) {
                int y = top + j;
                int yB = Math.min(H - 1, Math.max(0, 2 * bot - 1 - y));
                layar.getPixels(baris, 0, w, clampX(area.left, W, w), yB, w, 1);
                float wA = 0f;
                int yA = 2 * top - 1 - y;
                if (yA >= 0 && top > 0) {
                    wA = Math.max(0f, 1f - j / (float) top);
                    layar.getPixels(atas, 0, w, clampX(area.left, W, w), yA, w, 1);
                }
                for (int i = 0; i < w; i++) {
                    px[j * w + i] = wA > 0f ? campur(baris[i], atas[i], wA) : (baris[i] | 0xFF000000);
                }
                // Kecerahan latar asli di baris ini vs di baris sumber pantulan (bayangan
                // gelap status bar hanya bergantung pada tinggi baris). Diukur lebar supaya
                // tekstur ter-rata-rata.
                float asli = terang(layar, area, y, kiriOk, kananOk);
                float sumber = (1f - wA) * terang(layar, area, yB, kiriOk, kananOk)
                        + (wA > 0f ? wA * terang(layar, area, Math.max(0, yA), kiriOk, kananOk) : 0f);
                gain[j] = Math.max(0.3f, Math.min(2f, (asli + 2f) / (sumber + 2f)));
            }
            // Haluskan antar baris supaya tidak bergaris
            float[] halus = new float[h];
            for (int j = 0; j < h; j++) {
                float s = 0f; int n = 0;
                for (int d = -6; d <= 6; d++) {
                    int jj = j + d;
                    if (jj >= 0 && jj < h) { s += gain[jj]; n++; }
                }
                halus[j] = s / n;
            }
            for (int j = 0; j < h; j++) {
                float g = halus[j];
                for (int i = 0; i < w; i++) {
                    int v = px[j * w + i];
                    px[j * w + i] = Color.rgb(
                            Math.min(255, Math.round(Color.red(v) * g)),
                            Math.min(255, Math.round(Color.green(v) * g)),
                            Math.min(255, Math.round(Color.blue(v) * g)));
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        }
        for (int j = 0; j < h; j++) {
            int y = Math.min(H - 1, Math.max(0, area.top + j));
            int xk = area.left - 5, xn = area.right + 2;
            if (hindari != null) {
                // Jangan ambil warna dari pil chat kita sendiri (tepinya akan tersalin jadi garis).
                if (xk + 2 >= hindari.left && xk <= hindari.right) xk = hindari.left - 5;
                if (xn <= hindari.right && xn + 2 >= hindari.left) xn = hindari.right + 2;
            }
            int kiri = rata(layar, xk, xk + 2, y, W);
            int kanan = rata(layar, xn, xn + 2, y, W);
            if (!kiriOk && kananOk) kiri = kanan;
            if (!kananOk && kiriOk) kanan = kiri;
            for (int i = 0; i < w; i++) {
                float t = w <= 1 ? 0f : i / (float) (w - 1);
                px[j * w + i] = campur(kiri, kanan, t);
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Rata-rata kecerahan latar asli di baris y, 60 px di kiri & kanan area. */
    private static float terang(Bitmap b, Rect a, int y, boolean kiriOk, boolean kananOk) {
        int W = b.getWidth(), H = b.getHeight();
        if (y < 0 || y >= H) return 0f;
        float s = 0f; int n = 0;
        if (kiriOk) for (int x = a.left - 60; x <= a.left - 4; x += 2) {
            if (x < 0 || x >= W) continue;
            int c = b.getPixel(x, y);
            s += (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10f; n++;
        }
        if (kananOk) for (int x = a.right + 3; x <= a.right + 60; x += 2) {
            if (x < 0 || x >= W) continue;
            int c = b.getPixel(x, y);
            s += (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10f; n++;
        }
        return n == 0 ? 0f : s / n;
    }

    private static int clampX(int x, int W, int w) {
        return Math.max(0, Math.min(W - w, x));
    }

    /** Latar di sekitar pulau berpola (bukan warna polos/gradasi halus)? */
    private static boolean bertekstur(Bitmap b, Rect a) {
        int W = b.getWidth(), H = b.getHeight();
        float total = 0f;
        int n = 0;
        int[] ys = {a.top - 3, a.bottom + 3};
        for (int y : ys) {
            if (y < 0 || y >= H) continue;
            int prev = -1;
            for (int x = Math.max(0, a.left); x < Math.min(W, a.right); x += 3) {
                int c = b.getPixel(x, y);
                int l = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10;
                if (prev >= 0) { total += Math.abs(l - prev); n++; }
                prev = l;
            }
        }
        return n > 0 && total / n > 6f;
    }

    private static int rata(Bitmap b, int x0, int x1, int y, int W) {
        int r = 0, g = 0, bl = 0, n = 0;
        for (int x = x0; x <= x1; x++) {
            int xx = Math.min(W - 1, Math.max(0, x));
            int c = b.getPixel(xx, y);
            r += Color.red(c); g += Color.green(c); bl += Color.blue(c); n++;
        }
        return Color.rgb(r / n, g / n, bl / n);
    }

    private static int campur(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    /** Potong area (koordinat layar) dari potret jendela yang berada di 'batas'. */
    private static Bitmap potongJendela(Bitmap jendela, Rect batas, Rect area) {
        Rect a = new Rect(area);
        a.offset(-batas.left, -batas.top);
        if (!a.intersect(0, 0, jendela.getWidth(), jendela.getHeight())) return null;
        return Bitmap.createBitmap(jendela, a.left, a.top, a.width(), a.height());
    }

    private static Bitmap buatPotong(Bitmap layar, Rect area) {
        if (layar == null) return null;
        Rect a = new Rect(area);
        if (!a.intersect(0, 0, layar.getWidth(), layar.getHeight())) return null;
        return Bitmap.createBitmap(layar, a.left, a.top, a.width(), a.height());
    }

    private List<RectF> semuaKotak(RectF... tambahan) {
        List<RectF> l = new ArrayList<>();
        for (RectF r : tambahan) if (r != null) l.add(r);
        if (utama != null) l.add(utama.rumah);
        for (Lapis g : gel) l.add(g.rumah);
        return l;
    }

    // =================================================================
    //  Alur
    // =================================================================

    /**
     * A + B: tutup pulau Poco (utama + gelembung), mengecil ke kamera, lalu membesar jadi chat.
     * pocoLuar & gelLuar = kotak luar (dengan cincin tepi), chat = kotak chat.
     */
    /** Main game: gelembung tiruan tetap di samping pil & hilang bersamanya. */
    private boolean tahanGel = false;

    void mulai(Rect pocoLuar, RectF chat, List<Rect> gelLuar, Bitmap layar,
               Drawable ikon, String judul, boolean tahanGelembung) {
        this.tahanGel = tahanGelembung;
        this.modeGelembung = false;
        this.ikon = ikon;
        this.judul = judul == null ? "" : judul;
        RectF titik = titikKamera();
        siapkanLapis(layar, pocoLuar, gelLuar);
        pocoBerubah();
        if (utama.potong != null) {
            pocoAwal = utama.potong.copy(Bitmap.Config.ARGB_8888, false);
            pocoAwalRumah.set(utama.rumah);
        }

        // Frame pertama = persis yang sedang terlihat (dari screenshot).
        pil.set(utama.rumah);
        aTutup = 1f; aPotong = 1f; aTepi = 1f; aIsi = 0f; aSemua = 1f;
        gelTampil = !gel.isEmpty(); sGel = 0f; aGelTepi = 1f; aGelPotong = 1f;
        pasang(semuaKotak(chat, titik));
        view.invalidate();

        final RectF dari = new RectF(utama.rumah);
        jalankan(SUSUT_MS, t -> {
            float p = SUSUT.getInterpolation(t);
            lerp(pil, dari, titik, p);
            sGel = p;
            float q = Math.min(1f, t * SUSUT_MS / (float) PUDAR_ISI_MS);
            aPotong = 1f - q;   // isi pulau Poco memudar sambil ikut mengecil
            aTepi = 1f - q;     // tepi hilang
            aGelPotong = 1f - q;
            aGelTepi = 1f - q;
        }, () -> tumbuhKe(chat, true, () -> {
            // Pil & gelembung sudah di tempatnya: latar tiruan dan gelembung tiruan tidak
            // diperlukan lagi -> gelembung asli Poco yang terlihat.
            aTutup = 0f;
            // Main game: gelembung tetap milik kita (ikut hilang bersama pil nanti).
            if (!tahanGel) gelTampil = false;
            view.invalidate();
            setSentuh(true);
        }));
    }

    /** Ditampilkan langsung (tanpa animasi pembuka), misal setelah layar berputar. */
    boolean langsung = false;

    void tampilLangsung(RectF chat, Drawable ikon, String judul) {
        this.langsung = true;
        this.modeGelembung = false;
        this.tahanGel = false;
        this.ikon = ikon;
        this.judul = judul == null ? "" : judul;
        buangLapis();
        aTutup = 0f; aPotong = 0f; gelTampil = false;
        aTepi = 1f; aIsi = 1f; aSemua = 1f;
        pil.set(chat);
        List<RectF> l = new ArrayList<>();
        l.add(chat);
        l.add(titikKamera());
        pasang(l);
        view.invalidate();
        setSentuh(true);
    }

    /** Memudar keluar sehingga pulau Poco di bawahnya terlihat. */
    void pudarKeluar(Runnable selesai) {
        setSentuh(false);
        jalankan(250, t -> aSemua = 1f - t, selesai);
    }

    /** Mode gelembung: bulatan di samping pulau Poco. */
    void mulaiGelembung(RectF bulat, Drawable ikon) {
        this.modeGelembung = true;
        this.ikon = ikon;
        this.judul = "";
        buangLapis();
        gelTampil = false;
        aTutup = 0f; aPotong = 0f; aTepi = 0f; aIsi = 0f; aSemua = 1f;
        float cx = bulat.centerX(), cy = bulat.centerY();
        RectF kecil = new RectF(cx - bulat.width() * 0.3f, cy - bulat.height() * 0.3f,
                cx + bulat.width() * 0.3f, cy + bulat.height() * 0.3f);
        pil.set(kecil);
        List<RectF> l = new ArrayList<>();
        l.add(bulat);
        pasang(l);
        tumbuhKe(bulat, true, () -> setSentuh(true));
    }

    /** Ganti isi saat ada chat baru selama tampil. */
    void gantiIsi(Drawable ikon, String judul) {
        this.ikon = ikon;
        this.judul = judul == null ? "" : judul;
        view.invalidate();
    }

    /** Pulau Poco hilang / panel ditarik: latar tiruan tidak boleh tampil. */
    void pocoHilang() {
        aTutup = 0f;
        view.invalidate();
    }

    /** Panel notifikasi ditarik saat tampil: menyusut ke kamera seperti pulau Poco lalu hilang. */
    void batalPanel(Runnable selesai) {
        setSentuh(false);
        aTutup = 0f;   // pulau Poco ikut sembunyi sendiri; latar tiruan tidak boleh tampil
        aPotong = 0f;
        RectF titik = titikKamera();
        final RectF dari = new RectF(pil);
        final float isi0 = aIsi;
        final float sGel0 = sGel, gPot0 = aGelPotong, gTepi0 = aGelTepi;
        jalankan(SUSUT_MS, t -> {
            float p = SUSUT.getInterpolation(t);
            lerp(pil, dari, titik, p);
            float q = Math.min(1f, t * SUSUT_MS / (float) PUDAR_ISI_MS);
            aIsi = isi0 * (1f - q);
            aTepi = 1f - q;
            // gelembung (kalau masih digambar) ikut mengecil ke kamera dengan cara sama
            sGel = sGel0 + (1f - sGel0) * p;
            aGelPotong = gPot0 * (1f - q);
            aGelTepi = gTepi0 * (1f - q);
        }, () -> jalankan(50, t -> aSemua = 1f - t, selesai));
    }

    /**
     * C: mengecil ke titik kamera, lalu membesar kosong ke 'tujuan' (pulau utama; gelembung
     * ikut ke tempatnya), lalu (kalau memudar) menghilang sehingga pulau Poco asli terlihat.
     * layar = screenshot baru untuk latar tiruan (latar bisa sudah berubah selama 7 detik).
     */
    void selesai(RectF tujuan, Rect pocoLuar, List<Rect> gelLuar, Bitmap layar,
                 Bitmap jendelaPoco, Rect batasJendela,
                 boolean pudarDiAkhir, Runnable selesai) {
        setSentuh(false);
        if (modeGelembung) {
            final RectF dari = new RectF(pil);
            float cx = dari.centerX(), cy = dari.centerY();
            final RectF kecil = new RectF(cx - 1, cy - 1, cx + 1, cy + 1);
            jalankan(250, t -> {
                float p = SUSUT.getInterpolation(t);
                lerp(pil, dari, kecil, p * 0.7f);
                aSemua = 1f - Math.min(1f, t * 1.4f);
            }, selesai);
            return;
        }
        RectF titik = titikKamera();
        if (pocoLuar != null && layar != null) {
            Rect chat = new Rect();
            new RectF(pil).roundOut(chat);
            chat.inset(-Math.round(2 * k), -Math.round(2 * k));
            siapkanLapis(layar, pocoLuar, gelLuar, chat);
            aTutup = 1f;
            gelTampil = !gel.isEmpty();
            // Screenshot baru berisi chat kita (menutupi Poco). Pakai tampilan Poco dari awal
            // kalau ukurannya masih sama.
            if (utama.potong != null) { utama.potong.recycle(); utama.potong = null; }
            if (jendelaPoco != null && batasJendela != null) {
                // Tampilan Poco SAAT INI dari jendelanya sendiri (tidak tertutup pil kita).
                utama.potong = potongJendela(jendelaPoco, batasJendela, utama.area);
                for (Lapis g2 : gel) {
                    if (g2.potong != null) g2.potong.recycle();
                    g2.potong = potongJendela(jendelaPoco, batasJendela, g2.area);
                }
            } else if (pocoAwal != null && Math.abs(pocoAwalRumah.width() - utama.rumah.width()) <= 12 * k
                    && Math.abs(pocoAwalRumah.height() - utama.rumah.height()) <= 6 * k) {
                utama.potong = pocoAwal.copy(Bitmap.Config.ARGB_8888, false);
            }
        } else {
            buangLapis();
            aTutup = 0f;
            gelTampil = false;
        }
        sGel = 0f; aGelTepi = 1f; aGelPotong = 1f;
        aPotong = 0f;
        // Ubah ukuran jendela hanya kalau perlu (biasanya semua sudah di dalamnya).
        List<RectF> butuh = semuaKotak(tujuan, titik, new RectF(pil));
        boolean muat = true;
        for (RectF r : butuh) if (!new RectF(win).contains(r)) muat = false;
        if (!muat) pasang(butuh);

        final RectF dari = new RectF(pil);
        final float isi0 = aIsi;
        jalankan(SUSUT_MS, t -> {
            float p = SUSUT.getInterpolation(t);
            lerp(pil, dari, titik, p);
            sGel = p;
            float q = Math.min(1f, t * SUSUT_MS / (float) PUDAR_ISI_MS);
            aIsi = isi0 * (1f - q);
            aTepi = 1f - q;
            aGelPotong = 1f - q;
            aGelTepi = 1f - q;
        }, () -> tumbuhKe(tujuan, false, () -> {
            if (!pudarDiAkhir) { selesai.run(); return; }
            aTutup = 0f; // pil (berisi tampilan Poco) & gelembung tiruan menutupi Poco persis
            jalankan(AKHIR_PUDAR_MS, t -> aSemua = 1f - t, selesai);
        }));
    }

    /** Dari keadaan sekarang (titik), membesar seperti pegas ke 'tujuan' (gelembung juga). */
    private void tumbuhKe(RectF tujuan, boolean denganIsi, Runnable selesai) {
        final RectF dari = new RectF(pil);
        final float isi0 = aIsi;
        jalankan(TUMBUH_MS, t -> {
            float p = TUMBUH.getInterpolation(t);
            lerp(pil, dari, tujuan, p);
            sGel = 1f - p;
            float ms = t * TUMBUH_MS;
            aTepi = Math.min(1f, ms / TEPI_MUNCUL_MS);
            aGelTepi = aTepi;
            float muncul = Math.max(0f, Math.min(1f, (ms - ISI_MUNCUL_TUNDA) / ISI_MUNCUL_MS));
            aGelPotong = muncul; // isi gelembung Poco muncul lagi
            if (denganIsi) aIsi = Math.max(isi0, muncul);
            else aPotong = muncul; // kembali ke Poco: isi Poco muncul seperti aslinya
        }, selesai);
    }

    private interface Langkah { void di(float t); }

    private void jalankan(long ms, Langkah l, Runnable akhir) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(ms);
        anim.setInterpolator(new android.view.animation.LinearInterpolator());
        anim.addUpdateListener(v -> {
            l.di((float) v.getAnimatedValue());
            view.invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            boolean batal = false;
            @Override public void onAnimationCancel(Animator a) { batal = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (batal) return;
                l.di(1f);
                view.invalidate();
                if (akhir != null) akhir.run();
            }
        });
        anim.start();
    }

    private static void lerp(RectF out, RectF a, RectF b, float p) {
        out.set(a.left + (b.left - a.left) * p, a.top + (b.top - a.top) * p,
                a.right + (b.right - a.right) * p, a.bottom + (b.bottom - a.bottom) * p);
    }

    /** Ukuran mendekat secara eksponensial (seperti pulau Poco), dinormalkan ke 0..1. */
    static final class Eksponensial implements TimeInterpolator {
        private final double kT, akhir;
        Eksponensial(float kPerDetik, float lamaDetik) {
            kT = kPerDetik * lamaDetik;
            akhir = 1 - Math.exp(-kT);
        }
        @Override public float getInterpolation(float x) {
            return (float) ((1 - Math.exp(-kT * x)) / akhir);
        }
    }

    // =================================================================
    //  Tampilan
    // =================================================================

    private class Jendela extends View {
        private final Paint pLuar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pDalam = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pHitam = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pBmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final TextPaint pTeks = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final RectF g = new RectF();
        private final Path klip = new Path();
        private final Rect tb = new Rect();
        private float downY;
        private boolean geser;

        Jendela(Context c) {
            super(c);
            pLuar.setColor(Color.rgb(IslandDrawable.TEPI_LUAR, IslandDrawable.TEPI_LUAR, IslandDrawable.TEPI_LUAR));
            pDalam.setColor(Color.rgb(IslandDrawable.TEPI_DALAM, IslandDrawable.TEPI_DALAM, IslandDrawable.TEPI_DALAM));
            pHitam.setColor(Color.BLACK);
            pTeks.setColor(Color.WHITE);
            pTeks.setTextSize(13f * c.getResources().getDisplayMetrics().density);
            pTeks.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            pTeks.setTextAlign(Paint.Align.RIGHT);
        }

        private void kapsul(Canvas c, RectF b, float inset, Paint p) {
            r.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            if (r.width() <= 0 || r.height() <= 0) return;
            float rad = Math.min(r.width(), r.height()) / 2f;
            c.drawRoundRect(r, rad, rad, p);
        }

        /** Latar tiruan berbentuk kapsul: sudut-sudutnya tetap latar asli. */
        private void gambarTutup(Canvas c, Lapis l) {
            if (l == null || l.tutup == null) return;
            c.save();
            r.set(l.areaTutup);
            float rt = Math.min(r.width(), r.height()) / 2f;
            klip.reset();
            klip.addRoundRect(r, rt, rt, Path.Direction.CW);
            c.clipPath(klip);
            pBmp.setAlpha(Math.round(255 * aTutup));
            c.drawBitmap(l.tutup, l.areaTutup.left, l.areaTutup.top, pBmp);
            c.restore();
        }

        /** Kapsul hitam + tepi + potongan screenshot (diskalakan ke kotak sekarang). */
        private void gambarBagian(Canvas c, RectF kotak, float tepi, Bitmap potong, float aPot) {
            if (kotak.width() <= 0) return;
            float t2 = 2 * k;
            kapsul(c, kotak, 0f, pHitam);
            if (tepi > 0f) {
                int a = Math.round(255 * Math.min(1f, tepi));
                pLuar.setAlpha(a);
                pDalam.setAlpha(a);
                kapsul(c, kotak, 0f, pLuar);
                kapsul(c, kotak, t2, pDalam);
                kapsul(c, kotak, 2 * t2, pHitam);
            }
            if (aPot > 0f && potong != null) {
                float rad = Math.min(kotak.width(), kotak.height()) / 2f;
                c.save();
                klip.reset();
                klip.addRoundRect(kotak, rad, rad, Path.Direction.CW);
                c.clipPath(klip);
                pBmp.setAlpha(Math.round(255 * Math.min(1f, aPot)));
                c.drawBitmap(potong, null, kotak, pBmp);
                c.restore();
            }
        }

        @Override protected void onDraw(Canvas c) {
            c.translate(-win.left, -win.top);

            if (aTutup > 0f) {
                gambarTutup(c, utama);
                for (Lapis l : gel) gambarTutup(c, l);
            }
            if (aSemua <= 0f || pil.width() <= 0) return;
            int lapis = aSemua < 1f ? c.saveLayerAlpha(null, Math.round(255 * aSemua)) : -1;

            // gelembung Poco tiruan (ikut mengecil ke kamera / membesar kembali)
            if (gelTampil && !gel.isEmpty()) {
                RectF titik = titikKamera();
                for (Lapis l : gel) {
                    lerp(g, l.rumah, titik, sGel);
                    gambarBagian(c, g, aGelTepi, l.potong, aGelPotong);
                }
            }

            // pil utama
            gambarBagian(c, pil, aTepi, utama == null ? null : utama.potong, aPotong);

            // isi chat
            if (aIsi > 0f) {
                float rad = Math.min(pil.width(), pil.height()) / 2f;
                c.save();
                klip.reset();
                klip.addRoundRect(pil, rad, rad, Path.Direction.CW);
                c.clipPath(klip);
                int a = Math.round(255 * aIsi);
                float cy = pil.centerY();
                float d = getResources().getDisplayMetrics().density;
                if (modeGelembung) {
                    float s = Math.min(pil.width(), pil.height()) * 0.6f;
                    if (ikon != null) {
                        ikon.setBounds(Math.round(pil.centerX() - s / 2), Math.round(cy - s / 2),
                                Math.round(pil.centerX() + s / 2), Math.round(cy + s / 2));
                        ikon.setAlpha(a);
                        ikon.draw(c);
                    }
                } else {
                    float ikonPx = 22f * d;
                    float icx = pil.left + 63 * k;
                    if (ikon != null) {
                        ikon.setBounds(Math.round(icx - ikonPx / 2), Math.round(cy - ikonPx / 2),
                                Math.round(icx + ikonPx / 2), Math.round(cy + ikonPx / 2));
                        ikon.setAlpha(a);
                        ikon.draw(c);
                    }
                    float kanan = pil.right - 38 * k;
                    float kiri = icx + ikonPx / 2 + 10f * d;
                    if (kanan > kiri) {
                        CharSequence s = TextUtils.ellipsize(judul, pTeks, kanan - kiri,
                                TextUtils.TruncateAt.END);
                        pTeks.getTextBounds("H", 0, 1, tb);
                        pTeks.setAlpha(a);
                        c.drawText(s, 0, s.length(), kanan, cy + tb.height() / 2f, pTeks);
                    }
                }
                c.restore();
            }
            if (lapis >= 0) c.restoreToCount(lapis);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!bisaSentuh) return false;
            float d = getResources().getDisplayMetrics().density;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = e.getRawY(); geser = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!geser && e.getRawY() - downY > 16 * d) {
                        geser = true;
                        aksi.geserBawah();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!geser && Math.abs(e.getRawY() - downY) < 10 * d
                            && pil.contains(e.getRawX(), e.getRawY())) {
                        aksi.tekan();
                    }
                    return true;
            }
            return true;
        }
    }
}
