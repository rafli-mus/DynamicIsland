package com.kamu.island;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.app.ActivityOptions;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.Typeface;
import android.hardware.camera2.CameraManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamic Island untuk Poco F7 (v12) - disamakan dengan Hyper Island bawaan.
 *
 * - Diam: pil hitam pendek.
 * - Notifikasi: melebar seukuran pulau Poco (ikon kiri, teks kanan), bisa ditekan.
 * - Pulau Poco aktif (cas, senyap, Bluetooth, hotspot+perangkat, transfer file, timer,
 *   perekam, telepon, senter, musik, navigasi, ojol): pil kita melebur ke pulau Poco.
 * - Chat masuk saat pulau Poco aktif: tampil sebentar di atasnya, lalu kembali ke Poco.
 * - Layar penuh (game/video): sembunyi; muncul lagi saat status bar ditarik.
 * - Panel notifikasi ditarik: menyusut jadi titik lalu masuk ke kamera (seperti Poco),
 *   panel ditutup: tumbuh lagi dari titik. (Butuh Aksesibilitas.)
 * - Log kejadian untuk diagnosis (tombol "Bagikan log" di aplikasi).
 */
public class IslandService extends NotificationListenerService {
    static IslandService instance;

    // ===== PENGATURAN (diukur dari screenshot & video Poco F7) =====
    // Ukuran pulau Poco diukur dalam piksel (1 dp = 3,2 px di Poco F7), termasuk cincin luar:
    // lebar 622 px, tinggi 115 px, tepi atas di y = 27 px.
    private static final float LEBAR_KECIL = 100f;      // dp, saat diam
    private static final float LEBAR_BESAR = 622 / 3.2f; // dp, = lebar pulau Poco
    private static final float TINGGI = 115 / 3.2f;      // dp, = tinggi pulau Poco
    private static final float TITIK_W = 67 / 3.2f;      // dp, titik saat panel ditarik
    private static final float TITIK_H = 66 / 3.2f;      //     (= lubang kamera, 67x66 px)
    private static final float JARAK_ATAS = 27 / 3.2f;   // dp, = posisi pulau Poco
    private static final float TEPI = 2 / 3.2f;          // dp, tebal tiap cincin tepi (2 px)
    private static final float TEKS_SP = 13f;            // tinggi angka = 32 px seperti Poco
    private static final float IKON = 22f;               // dp
    private static final float PAD_KIRI = 28 / 3.2f;     // tengah ikon di 63 px dari tepi kiri
    private static final float PAD_KANAN = 38 / 3.2f;    // ujung teks 40 px dari tepi kanan
    private static final int DURASI_MS = 5000;    // lama notifikasi tampil (5 detik, permintaan pengguna)
    private static final int CEK_ULANG_MS = 1000;
    private static final int LAMA_CAS = 4000;
    private static final int LAMA_SENYAP = 2500;
    private static final int LAMA_BLUETOOTH = 3000;
    // ===============================================================

    private WindowManager wm;          // pengelola jendela pil (aksesibilitas / biasa)
    private WindowManager wmApp;       // pengelola jendela detektor (selalu biasa)
    private boolean pakaiA11y = false;
    private WindowManager.LayoutParams lp;
    private LinearLayout pill;
    private ImageView icon;
    private TextView text;
    private IslandDrawable bg;
    private ValueAnimator anim, winAnim;

    private boolean expanded = false;
    private boolean yielded = false;     // mengalah ke pulau Poco
    private String alasanYield = "-";
    private boolean fullscreen = false;  // status bar tersembunyi
    private boolean peeking = false;     // notif tampil sebentar di atas pulau Poco
    private boolean shadeOpen = false;   // panel notifikasi terbuka
    private boolean pernahLihatStatusBar = false;

    private View detector;
    private PendingIntent bukaIntent;
    private String bukaKey;
    private boolean bukaAutoCancel;

    private BroadcastReceiver netReceiver;
    private boolean apOn = false, tetherOn = false;
    private long sementaraSampai = 0;
    private final Set<String> senterNyala = new HashSet<>();
    private AudioDeviceCallback btCb;
    private boolean btAwal = true;
    private CameraManager.TorchCallback torchCb;
    private final Handler h = new Handler(Looper.getMainLooper());

    private final Runnable collapse = new Runnable() {
        @Override public void run() {
            if (fullscreen && chatLayarPenuh) { hilangKeKamera(); return; }
            animateTo(false);
        }
    };

    /** Chat sedang tampil di atas game (status bar sudah tersembunyi lagi). */
    private boolean chatLayarPenuh = false;

    /** Chat di atas game selesai: mengecil ke titik kamera lalu hilang (layar penuh). */
    private void hilangKeKamera() {
        chatLayarPenuh = false;
        if (pill == null) return;
        expanded = false;
        updateTouch();
        showContent(false);
        animateTepi(0f, 0);
        animate(dp(TITIK_W), dp(TITIK_H), 1f, 350, new DecelerateInterpolator(1.5f), () ->
                animate(dp(TITIK_W), dp(TITIK_H), 0f, 50, null, () -> {
                    if (pill == null) return;
                    instantCollapse();
                    if (fullscreen) { lp.alpha = 0f; update(); }
                    pill.setAlpha(1f);
                    animateTepi(1f, 0);
                    updateTouch();
                    perbaruiPilKamera();
                }));
    }
    private final Runnable refreshNow = new Runnable() {
        @Override public void run() { refresh(); }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            h.postDelayed(this, CEK_ULANG_MS);   // dijadwalkan DULU: error di bawah tidak menghentikan pemeriksaan
            try {
                IslandA11y a = IslandA11y.instance;
                if (a != null) a.bacaPulau();   // juga menangkap pergeseran anti burn-in
                refresh();
                perbaruiLebarDiam();
                perbaruiPilKamera();
            } catch (Throwable t) {
                DebugLog.error("poll", t);
            }
        }
    };

    // ===== Pulau Poco dibaca langsung lewat aksesibilitas =====
    private static final int JEDA_HILANG_MS = 400; // pulau harus hilang selama ini dulu
    private static final int JEDA_HILANG_KITA_MS = 120; // pulau chat kita sendiri yang selesai
    private boolean pulauPernahTerbaca = false;    // pembacaan terbukti jalan
    private final Rect pulauA11y = new Rect();     // kosong = pulau Poco tidak tampil
    private String descA11y = "-";
    private long pulauHilangSejak = 0;
    private long pulauTerakhirTerlihat = 0;
    /** Pulau Poco memang tampil di sekitar sesi game ini (bukan cuma ditebak dari notifikasi). */
    private boolean pocoAdaDiGame = false;
    private int lebarPocoPx = 0;                   // lebar luar pulau Poco terakhir
    private int geserX = 0, geserY = 0;            // pergeseran anti burn-in (px)

    // ===== Lebar pil diam: tidak boleh menutupi ikon status bar =====
    // Pulau Poco asli tidak punya pil diam, jadi ikon status bar boleh sampai dekat kamera
    // (mis. saat ada ikon getar tambahan). Pil kecil kita menyempit supaya ikon tidak tertutup.
    private int lebarDiamPx = 0;

    private int lebarDiam() {
        return dp(LEBAR_KECIL);   // tetap, seperti pulau Poco (ikon yang tidak muat disembunyikan)
    }

    // ===== Pil diam & ikon status bar =====
    // Seperti HyperOS dengan pulau Poco: ukuran pulau TETAP, ikon status bar yang tidak muat
    // (menabrak pil) disembunyikan; ikon lain tetap di tempatnya. Disembunyikan dengan latar
    // tiruan di SATU jendela permanen yang dipasang SEBELUM pil (selalu di bawah pil), jadi ikon
    // bisa ditutup utuh sampai di bawah ujung bulat pil tanpa menimpa pil.
    private TutupIkon tutupTetap;
    private Rect[] kotakTutupDiam;        // ikon yang sedang disembunyikan (null = tidak ada)
    private long tutupDiamDibuat = 0;
    private String aplikasiTutupDiam = null;
    private boolean siapkanAwal = false;
    private boolean sedangAmbilDiam = false;
    private long waktuPanelTutup = 0;

    private void perbaruiLebarDiam() { perbaruiTutupDiam(false); }

    private boolean dekat(Rect a, Rect b) {
        if (a.isEmpty() || b.isEmpty()) return a.isEmpty() == b.isEmpty();
        int t = dp(2);
        return Math.abs(a.left - b.left) <= t && Math.abs(a.right - b.right) <= t
                && Math.abs(a.top - b.top) <= t && Math.abs(a.bottom - b.bottom) <= t;
    }

    /** Kotak pil saat ini (px layar). */
    private RectF kotakPilSekarang() {
        if (pill == null || pill.getVisibility() != View.VISIBLE || lp.alpha <= 0f) return null;
        android.graphics.Point uk = new android.graphics.Point();
        wm.getDefaultDisplay().getRealSize(uk);
        float l = uk.x / 2f + lp.x - lp.width / 2f;
        return new RectF(l, lp.y, l + lp.width, lp.y + lp.height);
    }

    private void pasangTutupTetap(Context ctx) {
        if (!pakaiA11y || Build.VERSION.SDK_INT < 30 || tutupTetap != null) return;
        android.graphics.Point uk = new android.graphics.Point();
        wm.getDefaultDisplay().getRealSize(uk);
        TutupIkon t = new TutupIkon(ctx, wm, Math.max(uk.x, uk.y), 0,
                dp(JARAK_ATAS) + dp(TINGGI) + dp(10));
        t.jadikanTetap();
        if (t.pasang()) tutupTetap = t;
    }

    private void lepasTutupTetap() {
        if (tutupTetap != null) { tutupTetap.lepas(); tutupTetap = null; }
        kotakTutupDiam = null;
    }

    private void hapusTutupDiam(boolean animasi) {
        kotakTutupDiam = null;
        if (tutupTetap == null) return;
        if (animasi) tutupTetap.kembalikan(); else tutupTetap.kosongkan();
    }

    /**
     * Pulau Poco baru hilang (pil kembali ~0,4 detik lagi): siapkan penutup ikon sekarang,
     * supaya ikon bergeser tepat saat pil mulai tumbuh (tanpa menunggu screenshot).
     */
    private void siapkanTutupDiamAwal() {
        if (pill == null || shadeOpen || fullscreen || peekWin != null) return;
        if (getResources().getConfiguration().orientation
                != android.content.res.Configuration.ORIENTATION_PORTRAIT) return;
        hapusTutupDiam(false);
        siapkanAwal = true;
        try { perbaruiTutupDiam(true); } finally { siapkanAwal = false; }
    }

    /** paksa: dipanggil saat pil mulai tumbuh (belum selesai animasinya). */
    private void perbaruiTutupDiam(boolean paksa) {
        IslandA11y a = IslandA11y.instance;
        if (a == null || pill == null || tutupTetap == null) return;
        boolean diam = (!yielded || siapkanAwal) && !shadeOpen && !fullscreen && statusBarA11y
                && getResources().getConfiguration().orientation
                        == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        if (!diam) {
            // Penutup yang disiapkan saat pulau Poco hilang disimpan sampai pil kembali
            // (kalau pulau Poco muncul lagi / panel dibuka, dilepas oleh yieldToPoco / setShadeOpen).
            // Panel mulai ditarik dll.: gambar ikon disimpan (jeda), dipakai lagi saat kembali.
            if (!siapkanAwal && kotakTutupDiam != null && tutupTetap.sudahKeluar()) tutupTetap.jeda();
            return;
        }
        // Saat notif tampil, ikon diurus penutup notif (di atasnya); penutup diam tetap.
        if (!siapkanAwal && (expanded || peeking || peekWin != null)) return;
        if (!paksa && (pill.getVisibility() != View.VISIBLE || (anim != null && anim.isRunning()))) return;
        android.graphics.Point uk = new android.graphics.Point();
        wm.getDefaultDisplay().getRealSize(uk);
        // Tanpa jarak tambahan: batas elemen ikon sudah berisi ruang kosong (ikon hotspot normalnya
        // hanya 4 px dari pil dan tidak boleh ikut disembunyikan).
        float cx = uk.x / 2f + geserX, jangkau = dp(LEBAR_KECIL) / 2f;
        Rect[] kk = a.ikonTertabrak(cx - jangkau, cx + jangkau);
        // Sesaat setelah panel ditutup, isi status bar belum lengkap terbaca (ikon "hilang").
        // Jangan dianggap muat: pakai posisi ikon terakhir.
        if (kk[0].isEmpty() && kk[1].isEmpty() && kotakTutupDiam != null
                && SystemClock.uptimeMillis() - waktuPanelTutup < 1200) kk = kotakTutupDiam;
        final Rect[] k = kk;
        if (k[0].isEmpty() && k[1].isEmpty()) {
            if (kotakTutupDiam != null) {
                log("Ikon status bar muat lagi: ikon kembali");
                hapusTutupDiam(true);
            }
            return;
        }
        boolean sama = kotakTutupDiam != null && dekat(k[0], kotakTutupDiam[0])
                && dekat(k[1], kotakTutupDiam[1]);
        // Sudah disiapkan saat pulau Poco hilang: sekarang pil tumbuh, ikon bergeser keluar.
        String aktif = a.paketAplikasiAktif();
        boolean appSama = aktif == null || aktif.equals(aplikasiTutupDiam);
        if (sama && appSama && !siapkanAwal && !tutupTetap.sudahKeluar()) {
            tutupTetap.lanjut();
            tutupTetap.keluar();
            return;
        }
        final long now = SystemClock.uptimeMillis();
        boolean segarkan = sama && (now - tutupDiamDibuat > 3000
                || (aktif != null && !aktif.equals(aplikasiTutupDiam)));
        if (sama && !segarkan) return;
        if (sedangAmbilDiam) return;
        final boolean awal = siapkanAwal;
        final boolean baruTertabrak = !sama;
        if (baruTertabrak) log("Ikon status bar tidak muat: disembunyikan seperti Poco"
                + (awal ? " (disiapkan)" : ""));
        final String app = aktif;
        sedangAmbilDiam = true;
        a.ambilLayar(dp(JARAK_ATAS) + dp(TINGGI) + dp(14), layar -> {
            sedangAmbilDiam = false;
            if (layar == null) {
                // Screenshot ditolak (terlalu rapat): coba lagi sebentar lagi.
                h.postDelayed(() -> { try { perbaruiTutupDiam(true); } catch (Exception ignored) { } }, 380);
                return;
            }
            final TutupIkon t = tutupTetap;
            if (t == null) { layar.recycle(); return; }
            t.setPil(kotakPilSekarang());
            // Bagian berat di thread latar supaya animasi pil tidak tersendat.
            IslandA11y.KERJA.execute(() -> {
                final Object hasil = t.buat(layar, k);
                layar.recycle();
                h.post(() -> {
                    if (tutupTetap != t || shadeOpen || fullscreen || (yielded && !awal)
                            || (antisipasi && !awal) || expanded) return;
                    // Penyegaran: tetap tersembunyi. Baru tertabrak: bergeser keluar (kalau
                    // disiapkan, nanti saat pil tumbuh).
                    t.isiUlangDengan(hasil, !awal && !baruTertabrak);
                    kotakTutupDiam = k;
                    tutupDiamDibuat = now;
                    aplikasiTutupDiam = app;
                    if (!awal && baruTertabrak) t.keluar();
                });
            });
        });
    }

    /** Lebar luar pulau Poco (termasuk cincin tepi), terakhir yang terbaca. */
    private int lebarPoco() {
        return lebarPocoPx > 0 ? lebarPocoPx : dp(LEBAR_BESAR);
    }

    /**
     * Dari IslandA11y. r = kotak big_island_view (tanpa cincin tepi), null = tidak tampil.
     * Cincin tepi Poco digambar 4 px (1,25 dp) di luar kotak ini.
     */
    void setPulauPoco(boolean jendelaAda, Rect r, String desc, List<Rect> gelembung) {
        gelembungPoco = gelembung == null ? new ArrayList<>() : gelembung;
        if (peekWin != null && r != null && desc != null && descPeekAwal != null
                && !desc.equals(descPeekAwal)) {
            peekWin.pocoBerubah();
            descPeekAwal = null;
        }
        if (r == null && peekWin != null && !pulauA11y.isEmpty()) peekWin.pocoHilang();
        if (r != null && !pulauPernahTerbaca) {
            pulauPernahTerbaca = true;
            Pengaturan.ambil(this).edit()
                    .putBoolean("pulau_terbaca", true).apply();
            log("Pembacaan pulau Poco lewat aksesibilitas berfungsi");
        }
        boolean adaSebelum = !pulauA11y.isEmpty();
        if (r == null) {
            if (adaSebelum) pulauHilangSejak = SystemClock.uptimeMillis();
            pulauA11y.setEmpty();
        } else {
            pulauA11y.set(r);
            descA11y = desc;
            pulauTerakhirTerlihat = SystemClock.uptimeMillis();
            if (sesiGame) pocoAdaDiGame = true;
            int cincin = dp(1.25f);
            int tinggiLuar = r.height() + 2 * cincin;
            // Ambil posisi/lebar hanya saat pulau Poco diam (tinggi normal),
            // bukan di tengah animasinya.
            if (Math.abs(tinggiLuar - dp(TINGGI)) <= 2) {
                int W = getResources().getDisplayMetrics().widthPixels;
                int gx = (r.left + r.right) / 2 - W / 2;
                int gy = (r.top - cincin) - dp(JARAK_ATAS);
                int lebar = r.width() + 2 * cincin;
                if (Math.abs(gx) <= dp(6) && Math.abs(gy) <= dp(6)) {
                    if (gx != geserX || gy != geserY) {
                        geserX = gx;
                        geserY = gy;
                        log("Posisi pulau Poco bergeser: x " + gx + " px, y " + gy + " px");
                        terapkanGeser();
                    }
                }
                if (lebar != lebarPocoPx) {
                    lebarPocoPx = lebar;
                    // Sedang menutupi pulau Poco: ikut lebarnya
                    if (peeking && pill != null && (anim == null || !anim.isRunning())) {
                        lp.width = lebar;
                        update();
                    }
                }
            }
        }
        if (adaSebelum != (r != null)) {
            log(r != null ? "Pulau Poco tampil: " + desc : "Pulau Poco hilang");
            // Setelah ikon HyperOS selesai kembali (~0,2 detik), sebelum pil kita kembali (0,4 detik).
            if (r == null && yielded) h.postDelayed(this::siapkanTutupDiamAwal, 220);
            h.post(refreshNow);
        }
    }

    private void terapkanGeser() {
        if (pill == null || lp == null) return;
        lp.x = geserX;
        lp.y = dp(JARAK_ATAS) + geserY;
        update();
    }
    private final Runnable endPeek = new Runnable() {
        @Override public void run() {
            if (!peeking || pill == null) return;
            peeking = false;
            h.removeCallbacks(this);
            log("Selesai tampil di atas pulau Poco");
            if (peekWin != null && peekWin.aktif()) { akhiriPeekKamera(); return; }
            if (!yielded) { animateTo(false); return; }
            updateTouch();
            // Pudar bersama isinya, supaya berganti mulus ke isi pulau Poco di bawahnya.
            animate(lebarPoco(), dp(TINGGI), 0f, 250, new DecelerateInterpolator(), () -> {
                if (pill != null && yielded && !peeking) pill.setVisibility(View.INVISIBLE);
            });
        }
    };

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static void log(String s) { DebugLog.add(s); }

    // =================================================================
    //  Siklus hidup
    // =================================================================

    @Override
    public void onCreate() {
        super.onCreate();
        Penjaga.mulai(this, "layanan notifikasi");
        log("Layanan notifikasi dibuat (proses " + android.os.Process.myPid() + ")");
    }

    /** v28: tiap 30 detik cek aksesibilitas "diizinkan tapi tidak berjalan". */
    private final Runnable jagaA11y = new Runnable() {
        @Override public void run() {
            try { Penjaga.pulihkanA11y(IslandService.this, "pemeriksaan berkala"); }
            catch (Throwable t) { DebugLog.error("jagaA11y", t); }
            h.postDelayed(this, 30000);
        }
    };

    @Override
    public void onListenerConnected() {
        IslandService lama = instance;
        if (lama != null && lama != this) {
            // Sistem kadang membuat layanan dua kali saat app dihidupkan ulang: bereskan yang lama,
            // kalau tidak pilnya dobel.
            log("Layanan notifikasi lama masih ada: jendelanya dilepas");
            try { lama.bereskan(); } catch (Throwable t) { DebugLog.error("bereskan layanan lama", t); }
        }
        instance = this;
        log("Layanan notifikasi tersambung");
        log("Status: " + Penjaga.statusTeks(this).replace('\n', ';'));
        // Proses baru dihidupkan (mis. setelah dimatikan HyperOS): aksesibilitas biasanya
        // "Crashed" dan tidak pulih sendiri. Beri waktu tersambung sendiri dulu.
        h.postDelayed(() -> Penjaga.pulihkanA11y(this, "layanan notifikasi baru tersambung"), 2500);
        h.postDelayed(jagaA11y, 30000);
        // Diingat walau HP restart: supaya pil bisa menyusut duluan sebelum pulau Poco muncul.
        if (Pengaturan.ambil(this).getBoolean("pulau_terbaca", false))
            pulauPernahTerbaca = true;
        // Notifikasi yang sudah ada sebelum layanan jalan bukan pemicu baru.
        try { for (StatusBarNotification n : getActiveNotifications()) kunciPulau.add(n.getKey()); }
        catch (Exception ignored) { }
        if (!Settings.canDrawOverlays(this)) {
            log("GAGAL: izin 'tampil di atas aplikasi' belum diberikan");
            return;
        }
        wmApp = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (IslandA11y.instance == null && Penjaga.a11yDiizinkan(this)) {
            // Proses baru hidup: aksesibilitas biasanya tersambung ~0,2 detik lagi. Tunggu, supaya
            // tidak sempat memakai jendela biasa (= notifikasi sistem 'ditampilkan di atas aplikasi lain').
            log("Menunggu aksesibilitas tersambung sebelum memasang pil");
            h.postDelayed(() -> {
                if (instance != this || pill != null) return;
                log("Aksesibilitas belum tersambung 2 detik: pil dipasang dengan jendela biasa");
                pasangJendela();
                pasangDetektorLayarPenuh();
            }, 2000);
        } else {
            pasangJendela();
            pasangDetektorLayarPenuh();
        }
        pasangPantauPutar();
        pasangPantauJaringan();
        pasangPantauBluetoothDanSenter();
        pasangModeTes();
        h.post(poll);
    }

    /** Lepas semua jendela & jadwal milik layanan ini (dipakai saat ada layanan baru). */
    void bereskan() { bersihkan(); }

    private BroadcastReceiver penerimaTes;

    @Override
    public void onListenerDisconnected() {
        log("Layanan notifikasi terputus: minta disambungkan ulang");
        try {
            requestRebind(new android.content.ComponentName(this, IslandService.class));
        } catch (Throwable t) {
            DebugLog.error("requestRebind", t);
        }
        bersihkan();
    }

    @Override
    public void onDestroy() {
        log("Layanan notifikasi dihancurkan");
        bersihkan();
        super.onDestroy();
    }

    /** Lepas SEMUA milik layanan ini: jendela, jadwal, penerima siaran, pemantau. */
    private void bersihkan() {
        h.removeCallbacksAndMessages(null);
        if (penerimaTes != null) {
            try { unregisterReceiver(penerimaTes); } catch (Exception ignored) { }
            penerimaTes = null;
        }
        if (anim != null) anim.cancel();
        if (winAnim != null) winAnim.cancel();
        if (netReceiver != null) {
            try { unregisterReceiver(netReceiver); } catch (Exception ignored) { }
            netReceiver = null;
        }
        if (pantauPutar != null) {
            try {
                ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                        .unregisterDisplayListener(pantauPutar);
            } catch (Exception ignored) { }
            pantauPutar = null;
        }
        try {
            if (btCb != null) ((AudioManager) getSystemService(AUDIO_SERVICE))
                    .unregisterAudioDeviceCallback(btCb);
            if (torchCb != null) ((CameraManager) getSystemService(CAMERA_SERVICE))
                    .unregisterTorchCallback(torchCb);
        } catch (Exception ignored) { }
        lepasDetektor();
        lepasJendela();
        // Layanan lama yang terputus SETELAH layanan baru tersambung tidak boleh menghapus yang baru.
        if (instance == this) instance = null;
    }

    // =================================================================
    //  Jendela pil
    // =================================================================

    /** Pakai jendela aksesibilitas kalau aktif (lebih bagus), kalau tidak jendela biasa. */
    private void pasangJendela() {
        IslandA11y a = IslandA11y.instance;
        pakaiA11y = a != null;
        Context ctx = pakaiA11y ? a : this;
        wm = (WindowManager) ctx.getSystemService(WINDOW_SERVICE);
        buatPil(ctx);

        int type = pakaiA11y
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        lp = new WindowManager.LayoutParams(lebarDiam(), dp(TINGGI), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.x = geserX;
        lp.y = dp(JARAK_ATAS) + geserY;
        lp.alpha = fullscreen ? 0f : 1f;
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setFitInsetsTypes(0);
        }
        // Penutup ikon permanen dipasang DULU supaya selalu berada di bawah pil.
        pasangTutupTetap(ctx);
        if (pilKamera != null) pilKamera.lepas();
        pilKamera = new PilKamera(ctx);
        try {
            wm.addView(pill, lp);
            log("Pil dipasang, mode: " + (pakaiA11y ? "AKSESIBILITAS" : "biasa"));
        } catch (Exception e) {
            log("GAGAL pasang pil: " + e);
            pill = null;
            return;
        }
        expanded = false;
        peeking = false;
        if (yielded || shadeOpen) pill.setVisibility(View.INVISIBLE);
        updateTouch();
    }

    private void lepasJendela() {
        hapusTutupIkon();
        lepasTutupTetap();
        if (peekWin != null) { peekWin.hapus(); peekWin = null; }
        if (pilKamera != null) { pilKamera.lepas(); pilKamera = null; }
        if (pill != null) {
            try { wm.removeView(pill); } catch (Exception ignored) { }
            pill = null;
        }
    }

    /** Dipanggil saat aksesibilitas dinyalakan / dimatikan. */
    void pasangUlangJendela() {
        h.post(() -> {
            if (wmApp == null) return;
            if (anim != null) anim.cancel();
            if (winAnim != null) winAnim.cancel();
            lepasJendela();
            pasangJendela();
            // Detektor ikut pindah jenis jendela (aksesibilitas = tanpa notifikasi sistem
            // "ditampilkan di atas aplikasi lain").
            lepasDetektor();
            pasangDetektorLayarPenuh();
        });
    }

    private void buatPil(Context ctx) {
        float d = getResources().getDisplayMetrics().density;
        bg = new IslandDrawable(TEPI * d, TEPI * d);

        pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(PAD_KIRI), 0, dp(PAD_KANAN), 0);
        pill.setBackground(bg);

        icon = new ImageView(ctx);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(IKON), dp(IKON)));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setAlpha(0f);

        text = new TextView(ctx);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(10);
        text.setLayoutParams(tp);
        text.setTextColor(Color.WHITE);
        // DIP (bukan SP) supaya tidak ikut berubah kalau ukuran huruf sistem diubah,
        // sama seperti pulau Poco.
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, TEKS_SP);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setAlpha(0f);

        pill.addView(icon);
        pill.addView(text);

        // Tekan = buka notifikasi. Geser ke bawah = buka panel notifikasi.
        pill.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            boolean swiped;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        swiped = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!swiped && e.getRawY() - downY > dp(16)) {
                            swiped = true;
                            bukaPanelNotifikasi();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!swiped && Math.abs(e.getRawY() - downY) < dp(10)) tekanPil();
                        return true;
                }
                return true;
            }
        });
    }

    private void update() {
        if (pill == null) return;
        // Tengah vertikal selalu tetap (di tengah kamera), seperti pulau Poco:
        // saat menyusut, pil mengecil ke arah kamera, bukan ke atas.
        lp.y = dp(JARAK_ATAS) + geserY + (dp(TINGGI) - lp.height) / 2 + turunY;
        try { wm.updateViewLayout(pill, lp); } catch (Exception ignored) { }
        cekTutupIkon();
    }

    // ===== Ikon status bar disembunyikan saat pil melebar (seperti HyperOS) =====
    private TutupIkon tutupIkon;

    private boolean pilPerluNaik = false;

    private void mulaiTutupIkon() {
        final TutupIkon t = pasangTutupIkon();
        if (t == null) return;
        pilPerluNaik = true;   // pil dipasang ulang di atasnya saat sedang jadi titik kamera
        final android.graphics.Rect[] kotak = kotakTutup;
        IslandA11y a = IslandA11y.instance;
        t.setPil(kotakPilSekarang());
        a.ambilLayar(tutupY1 + dp(4), layar -> {
            if (layar == null) return;
            IslandA11y.KERJA.execute(() -> {
                final Object hasil = t.buat(layar, kotak);
                layar.recycle();
                h.post(() -> { if (tutupIkon == t) t.pakai(hasil); });
            });
        });
    }

    private android.graphics.Rect[] kotakTutup;
    private int tutupY1;

    /** Pasang jendela penutup ikon (belum terlihat). null = tidak ada ikon yang tertabrak. */
    private TutupIkon pasangTutupIkon() {
        IslandA11y a = IslandA11y.instance;
        if (!pakaiA11y || a == null || Build.VERSION.SDK_INT < 30) return null;
        if (tutupIkon != null && !tutupIkon.memudar) return null;
        if (fullscreen || shadeOpen) return null;
        final int y0 = dp(JARAK_ATAS) + geserY - dp(1);
        final int y1 = dp(JARAK_ATAS) + geserY + dp(TINGGI) + dp(1);
        android.graphics.Point uk = new android.graphics.Point();
        wm.getDefaultDisplay().getRealSize(uk);
        // Seperti Poco: hanya ikon yang menabrak / terlalu dekat dengan pil lebar yang bergeser
        // keluar; ikon yang masih muat (mis. sinyal SIM kedua di samping baterai) tetap tampil.
        // Saat HP miring layar sangat lebar: ikon jauh di pinggir, tidak tersentuh sama sekali.
        float cx = uk.x / 2f + geserX, jangkau = dp(LEBAR_BESAR) / 2f + dp(8);
        final android.graphics.Rect[] kotak = a.ikonTertabrak(cx - jangkau, cx + jangkau);
        if (kotak[0].isEmpty() && kotak[1].isEmpty()) return null;
        final TutupIkon t = new TutupIkon(a, wm, uk.x, y0, y1);
        if (!t.pasang()) return null;
        if (tutupIkon != null) tutupIkon.hapus();
        tutupIkon = t;
        kotakTutup = kotak;
        tutupY1 = y1;
        return t;
    }

    /** Pasang ulang jendela pil supaya berada di atas jendela penutup ikon. */
    private void naikkanPil() {
        // Pil mulai melebar: ikon status bar bergeser keluar (seperti HyperOS).
        if (tutupIkon != null && expanded) tutupIkon.keluar();
        if (!pilPerluNaik || pill == null) return;
        pilPerluNaik = false;
        try {
            wm.removeViewImmediate(pill);
            wm.addView(pill, lp);
        } catch (Exception e) {
            log("Pasang ulang pil gagal: " + e);
        }
    }

    private void cekTutupIkon() {
        if (tutupIkon == null) return;
        if (fullscreen || pill == null) { tutupIkon.hapus(); tutupIkon = null; return; }
        // Chat di atas pulau Poco (jendela PeekKamera): dilepas sendiri saat chat mulai mengecil.
        if (peekWin != null && !shadeOpen) return;
        if (!expanded || shadeOpen || yielded || pill.getVisibility() != View.VISIBLE) {
            tutupIkon.pudar();
            tutupIkon = null;
            return;
        }
    }

    private void hapusTutupIkon() {
        if (tutupIkon != null) { tutupIkon.hapus(); tutupIkon = null; }
    }

    private ValueAnimator tepiAnim;

    /** Memudarkan garis tepi pil ke nilai t (0..1) dalam ms milidetik (0 = langsung). */
    private void animateTepi(float t, long ms) {
        if (bg == null) return;
        if (tepiAnim != null) tepiAnim.cancel();
        if (ms <= 0) { bg.setTepi(t); return; }
        tepiAnim = ValueAnimator.ofFloat(bg.getTepi(), t);
        tepiAnim.setDuration(ms);
        tepiAnim.addUpdateListener(v -> { if (bg != null) bg.setTepi((float) v.getAnimatedValue()); });
        tepiAnim.start();
    }

    /** Gerak pegas teredam (seperti animasi pulau Poco). T = lama total dalam detik. */
    static final class Pegas implements TimeInterpolator {
        private final double z, wn, wd, T;
        Pegas(float redaman, float frekuensi, float lamaDetik) {
            z = redaman; wn = frekuensi; T = lamaDetik;
            wd = wn * Math.sqrt(1 - z * z);
        }
        @Override public float getInterpolation(float x) {
            if (x >= 1f) return 1f;
            double t = x * T;
            return (float) (1 - Math.exp(-z * wn * t)
                    * (Math.cos(wd * t) + (z * wn / wd) * Math.sin(wd * t)));
        }
    }

    private void tekanPil() {
        if (!(expanded || peeking) || (fullscreen && !chatLayarPenuh)) return;
        log("Pil ditekan");
        PendingIntent pi = bukaIntent;
        if (pi != null) {
            try {
                Bundle opt = null;
                if (Build.VERSION.SDK_INT >= 34) {
                    ActivityOptions ao = ActivityOptions.makeBasic();
                    ao.setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    opt = ao.toBundle();
                }
                pi.send(this, 0, null, null, null, null, opt);
                if (bukaAutoCancel && bukaKey != null) cancelNotification(bukaKey);
            } catch (Exception e) {
                log("Gagal membuka notifikasi: " + e);
            }
        }
        h.removeCallbacks(collapse);
        if (peeking) endPeek.run();
        else animateTo(false);
    }

    private void bukaPanelNotifikasi() {
        try {
            Object sb = getSystemService("statusbar");
            Class<?> c = Class.forName("android.app.StatusBarManager");
            c.getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Throwable ignored) { }
    }

    /**
     * Mode aksesibilitas: hanya bisa disentuh saat menampilkan notifikasi
     * (jendela aksesibilitas tetap pekat walau tembus sentuh).
     * Mode biasa: bisa disentuh selama terlihat, karena jendela tembus sentuh
     * dipaksa sistem jadi transparan 80%.
     */
    private void updateTouch() {
        if (peekWin != null) { setTouchable(false); return; } // jendela peek yang menerima sentuhan
        boolean terlihat = (!fullscreen || chatLayarPenuh) && !shadeOpen && (!yielded || peeking);
        setTouchable(pakaiA11y ? terlihat && (expanded || peeking) : terlihat);
    }

    private void setTouchable(boolean on) {
        if (pill == null) return;
        int f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        int baru = on ? (lp.flags & ~f) : (lp.flags | f);
        if (baru == lp.flags) return;
        lp.flags = baru;
        update();
    }

    // =================================================================
    //  Layar penuh (game / video)
    // =================================================================

    /** Sinyal paling cepat layar mulai berputar: arah layar berubah (sebelum animasinya). */
    private android.hardware.display.DisplayManager.DisplayListener pantauPutar;
    private Boolean layarMiring = null;
    private long waktuLayarBerubah = 0;

    private void pasangPantauPutar() {
        if (pantauPutar != null) return;
        final android.hardware.display.DisplayManager dm =
                (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
        pantauPutar = new android.hardware.display.DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayRemoved(int id) { }
            @Override public void onDisplayChanged(int id) {
                if (id != android.view.Display.DEFAULT_DISPLAY) return;
                android.graphics.Point uk = new android.graphics.Point();
                try { dm.getDisplay(id).getRealSize(uk); } catch (Exception e) { return; }
                boolean m = uk.x > uk.y;
                if (layarMiring == null || layarMiring != m) waktuLayarBerubah = SystemClock.uptimeMillis();
                layarMiring = m;
                setInfoLayar(m, m, null);
            }
        };
        try { dm.registerDisplayListener(pantauPutar, h); } catch (Exception ignored) { }
    }

    private WindowManager wmDetektor;

    private void lepasDetektor() {
        if (detector != null && wmDetektor != null) {
            try { wmDetektor.removeView(detector); } catch (Exception ignored) { }
        }
        detector = null;
    }

    private void pasangDetektorLayarPenuh() {
        IslandA11y a = IslandA11y.instance;
        Context ctx = a != null ? a : this;
        wmDetektor = (WindowManager) ctx.getSystemService(WINDOW_SERVICE);
        detector = new View(ctx);
        WindowManager.LayoutParams dl = new WindowManager.LayoutParams(1, 1,
                a != null ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                        : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        dl.gravity = Gravity.TOP | Gravity.START;
        dl.alpha = 0f;
        if (Build.VERSION.SDK_INT >= 30) dl.setFitInsetsTypes(0);

        detector.setOnApplyWindowInsetsListener((v, ins) -> {
            boolean sbTampil;
            if (Build.VERSION.SDK_INT >= 30) {
                sbTampil = ins.isVisible(WindowInsets.Type.statusBars());
            } else {
                sbTampil = ins.getSystemWindowInsetTop() > 0;
            }
            if (sbTampil != insetsSbTampil) {
                if (!sbTampil) insetsHilangSejak = SystemClock.uptimeMillis();
                if (DEBUG_SB) log("[sb] insets status bar " + (sbTampil ? "tampil" : "hilang"));
            }
            insetsSbTampil = sbTampil;
            if (sbTampil && !pernahLihatStatusBar) {
                pernahLihatStatusBar = true;
                log("Detektor layar penuh berfungsi");
            }
            // Aksesibilitas yang menentukan (lebih andal untuk status bar sementara di game).
            if (IslandA11y.instance != null && statusBarPernahTerbaca) return ins;
            // Pengaman: kalau detektor tidak pernah melihat status bar,
            // jangan pernah anggap layar penuh (supaya pil tidak hilang selamanya).
            setFullscreen(pernahLihatStatusBar && !sbTampil);
            return ins;
        });
        try {
            wmDetektor.addView(detector, dl);
            log("Detektor layar penuh dipasang, mode: " + (a != null ? "AKSESIBILITAS" : "biasa"));
        } catch (Exception e) {
            log("Detektor layar penuh gagal: " + e);
            detector = null;
        }
    }

    // ===== Main game (layar penuh) =====
    private static final long SISA_GAME_MS = 3000;   // chat masih tampil setelah status bar hilang
    private static final long BATAS_INTIP_MS = 5000; // status bar terlihat lebih lama = bukan game lagi
    private static final long PUDAR_INTIP_MS = 2150;
    private final Runnable pudarIntip = new Runnable() {
        @Override public void run() {
            if (pill == null || !intipGame || fullscreen || expanded || peeking || shadeOpen
                    || peekWin != null) return;
            // HP tegak (mis. keluar dari video/foto layar penuh): status bar biasanya tetap
            // terlihat, jangan menebak. Pil sempat hilang 1,3 detik / terlihat terlalu tinggi
            // (terekam). Kalau status bar memang hilang, aksesibilitas yang melaporkan.
            if (!layarMiring()) return;
            naikBersamaStatusBar();
            h.removeCallbacks(pulihIntip);
            h.postDelayed(pulihIntip, 1300);
        }
    };
    /** Ternyata status bar masih terlihat (mis. sedang disentuh): pil tampil lagi. */
    private final Runnable pulihIntip = new Runnable() {
        @Override public void run() {
            if (pill == null || fullscreen || shadeOpen || !statusBarA11y || lp.alpha >= 1f) return;
            if (!yielded && !expanded && !peeking) tumbuhDariKamera();
            animateWindowAlpha(1f, 120);
        }
    };
    private boolean sesiGame = false;   // pernah layar penuh, belum keluar dari game
    private boolean intipGame = false;  // status bar sedang ditarik saat main game
    private StatusBarNotification chatTertunda;
    private final Runnable akhirSesiGame = new Runnable() {
        @Override public void run() {
            if (!intipGame) return;
            // Status bar tetap terlihat: sudah keluar dari game, kembali normal.
            sesiGame = false;
            intipGame = false;
            log("Keluar dari layar penuh (status bar tetap terlihat)");
            lanjutkanHitungMundur();
        }
    };

    // Status bar sementara saat main game tidak mengubah insets jendela detektor,
    // jadi dibaca dari jendela StatusBar lewat aksesibilitas.
    // Sumber utama layar penuh (kalau aksesibilitas aktif): jendela StatusBar terlihat atau tidak.
    private boolean statusBarA11y = true;
    private boolean statusBarPernahTerbaca = false;
    private boolean insetsSbTampil = true;
    private long statusBarHilangSejak = 0;
    private String alasanLayarPenuh = "detektor";
    private long insetsHilangSejak = 0;
    private long waktuGantiAplikasi = 0;
    private static final long STATUS_BAR_HILANG_MIN_MS = 650;
    static boolean DEBUG_SB = false;
    // Layar penuh yang hanya sekejap saat HP tegak (mis. membuka aplikasi, splash screen)
    // bukan game: jangan sampai pil memakai perilaku "status bar ditarik di game"
    // (turun/naik bersama status bar), yang membuat pil terlihat terlalu tinggi.
    private static final long LAYAR_PENUH_PALSU_MS = 1500;
    private long layarPenuhSejak = 0;
    private boolean layarPenuhSesiBaru = false;
    private final Runnable cekLayarPenuhA11y = new Runnable() {
        @Override public void run() {
            if (statusBarA11y || shadeOpen || fullscreen) return;
            // Saat membuka aplikasi, jendela status bar sempat tidak terbaca sebentar padahal
            // tidak layar penuh. Pastikan juga dari insets sistem (game benar-benar menyembunyikan
            // status bar). Kalau insets tidak pernah berubah, setelah 1 detik tetap dianggap layar penuh.
            long lama = SystemClock.uptimeMillis() - statusBarHilangSejak;
            if (pernahLihatStatusBar && insetsSbTampil && lama < 1000) {
                h.postDelayed(this, 100);
                return;
            }
            // Saat PINDAH APLIKASI (buka app / Home) aksesibilitas kehilangan status bar 380-500 ms
            // padahal status bar tetap terlihat (pil sempat berkedip): tunggu >= 650 ms.
            // Layar penuh di aplikasi yang sama (video, foto, game): cukup 200 ms seperti dulu.
            // (Insets jendela detektor tidak dipakai di sini: bisa macet "hilang" di HyperOS 3.)
            // Hanya saat HP tegak: di game miring, status bar yang hilang sendiri (setelah panel
            // ditutup) sempat tertahan 650 ms -> pil terlihat sendirian di atas game (terukur).
            boolean pindahApp = !layarMiring() && waktuGantiAplikasi >= statusBarHilangSejak - 600;
            if (pindahApp && lama < STATUS_BAR_HILANG_MIN_MS) {
                h.postDelayed(this, 50);
                return;
            }
            alasanLayarPenuh = (pindahApp ? "pindah aplikasi, " : "") + "status bar tak terbaca "
                    + lama + " ms";
            setFullscreen(true);
        }
    };

    void setStatusBarA11y(boolean terlihat) {
        if (terlihat && !statusBarPernahTerbaca) {
            statusBarPernahTerbaca = true;
            log("Deteksi status bar lewat aksesibilitas berfungsi");
            h.post(refreshNow);
        }
        if (!statusBarPernahTerbaca || terlihat == statusBarA11y) return;
        statusBarA11y = terlihat;
        if (DEBUG_SB) log("[sb] a11y status bar " + (terlihat ? "tampil" : "hilang"));
        h.removeCallbacks(cekLayarPenuhA11y);
        if (terlihat) {
            if (fullscreen) setFullscreen(false);
        } else if (!shadeOpen) {
            // Tunggu sebentar: saat panel mulai ditarik, status bar hilang sebelum panel terbaca.
            statusBarHilangSejak = SystemClock.uptimeMillis();
            h.postDelayed(cekLayarPenuhA11y, 200);
        }
    }

    private long tundaTampilMulai = 0;
    private boolean segeraTampil = false;
    private final Runnable tundaTampil = new Runnable() {
        @Override public void run() {
            if (fullscreen || pill == null) return;
            boolean segera = segeraTampil;
            segeraTampil = false;
            IslandA11y a = IslandA11y.instance;
            // Membaca jendela lewat aksesibilitas bisa tertahan ~0,25 detik saat layar berputar.
            if (a != null && !segera) a.bacaPulau();
            refresh();
            if (yielded) {
                // Ada pulau Poco: pil kita langsung tersembunyi (tanpa animasi pudar di atasnya).
                if (anim != null) anim.cancel();
                if (!peeking) pill.setVisibility(View.INVISIBLE);
                if (winAnim != null) winAnim.cancel();
                lp.alpha = 1f;
                update();
                return;
            }
            long now = SystemClock.uptimeMillis();
            long lama = now - tundaTampilMulai;
            if (lama < 1500) {
                // Pemicu pulau Poco masih ada (hotspot tersambung, musik, ...): pulau Poco
                // akan muncul sebentar lagi, tunggu supaya pil tidak sempat menumpuk.
                StatusBarNotification[] list = null;
                try { list = getActiveNotifications(); } catch (Exception ignored) { }
                // Hanya kalau pulau Poco memang terlihat sebelum/selama game; HyperOS kadang
                // tidak menampilkan pulau hotspot, jangan sampai pil ikut menunggu lama.
                boolean tungguPoco = pocoAdaDiGame || IslandA11y.instance == null;
                if (tungguPoco && alasanCadangan(list) != null) {
                    if (lama < 1000) { h.postDelayed(this, 60); return; }
                    pocoAdaDiGame = false; // ditunggu tapi tidak muncul: lain kali tidak menunggu
                }
                // Keluar dari game: layar masih miring dan sedang pindah aplikasi. Status bar
                // baru tergambar setelah layar berputar, jadi tunggu sampai tegak.
                if (sedangPindahAplikasi()) { h.postDelayed(this, 40); return; }
                // Status bar belum terlihat: kemungkinan layar penuh sebentar lagi.
                if (statusBarPernahTerbaca && !statusBarA11y) { h.postDelayed(this, 40); return; }
                // Insets sistem sudah bilang status bar disembunyikan (game baru dibuka):
                // layar penuh sebentar lagi terbaca, jangan sempat muncul di atas game.
                if (pernahLihatStatusBar && !insetsSbTampil && !intipGame) {
                    
                    h.postDelayed(this, 40);
                    return;
                }
                // Baru berputar: status bar tegak sudah tergambar saat konfigurasi berubah, tunggu sekejap saja.
                long sejakPutar = now - waktuPutar;
                if (sejakPutar < 50 && !segera) { h.postDelayed(this, 50 - sejakPutar); return; }
            }
            // Pil muncul seperti pulau Poco: tumbuh dari titik kamera bersama status bar.
            if (winAnim != null) winAnim.cancel();
            boolean diam = !expanded && !peeking && !shadeOpen;
            if (diam && intipGame) {
                // Status bar ditarik saat main game: pil ikut turun BERSAMA status bar
                // (status bar meluncur dari atas ~0,3 detik), langsung terlihat sejak frame pertama.
                turunBersamaStatusBar();
            } else if (diam) {
                // Kecilkan ke titik dulu selagi jendela masih tak terlihat, baru tampilkan
                // sesudah titik tergambar (kalau bersamaan, 1 frame pil besar sempat terlihat).
                tumbuhDariKamera();
                h.postDelayed(() -> {
                    if (pill == null || fullscreen) return;
                    lp.alpha = 1f;
                    update();
                }, 34);
            } else {
                animateWindowAlpha(1f);
            }
        }
    };

    private Boolean miringTerakhir = null;
    private String paketAktifTerakhir = null;

    /**
     * Dari aksesibilitas: arah layar & aplikasi aktif. Dipakai untuk menyembunyikan pil
     * PERSIS saat HyperOS memudarkan status bar + pulau Poco (buka game, Home dari game,
     * layar berputar), bukan menunggu layar penuh terdeteksi.
     */
    void setInfoLayar(boolean miringLayar, boolean miringJendela, String aktif) {
        long now = SystemClock.uptimeMillis();
        // Pindah aplikasi (aplikasi aktif berganti / sedang tak terbaca): status bar bisa
        // tak terbaca sesaat walau tetap terlihat (lihat cekLayarPenuhA11y).
        if (aktif == null || !aktif.equals(paketAktifTerakhir)) {
            if (DEBUG_SB && now - waktuGantiAplikasi > 300) log("[sb] aplikasi aktif: " + aktif);
            waktuGantiAplikasi = now;
        }
        if (pill == null) return;
        // Bentuk jendela aplikasi lebih cepat dari putaran layar, tapi sesaat setelah layar
        // berputar jendela lama kadang masih terbaca: saat itu pakai arah layar saja.
        boolean miring = now - waktuLayarBerubah < 700 ? miringLayar : miringJendela;
        boolean putar = miringTerakhir != null && miringTerakhir != miring;
        boolean gantiAplikasi = miring && sesiGame && paketLayarPenuh != null && aktif != null
                && !aktif.equals(paketLayarPenuh) && !aktif.equals(paketAktifTerakhir);
        miringTerakhir = miring;
        if (aktif != null) paketAktifTerakhir = aktif;
        if (!putar && !gantiAplikasi) return;
        if (expanded || peeking || peekWin != null || shadeOpen) return;
        if (lp.alpha <= 0f && (winAnim == null || !winAnim.isRunning())) return;
        log(putar ? "Layar mulai berputar: pil memudar" : "Keluar dari game: pil memudar");
        animateWindowAlpha(0f, 90);
        // Muncul lagi dari kamera setelah layar selesai berputar (kalau tidak layar penuh).
        h.removeCallbacks(tundaTampil);
        tundaTampilMulai = SystemClock.uptimeMillis();
        h.postDelayed(tundaTampil, 100);
    }

    /** Masih miring, tapi aplikasi aktif sudah bukan game tadi (mis. tombol Home ditekan). */
    private boolean sedangPindahAplikasi() {
        IslandA11y a = IslandA11y.instance;
        if (a == null || paketLayarPenuh == null) return false;
        android.graphics.Point uk = new android.graphics.Point();
        try {
            ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                    .getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealSize(uk);
        } catch (Exception e) { return false; }
        if (uk.x <= uk.y) return false;
        // Konfigurasi sudah tegak (lebih cepat dari ukuran layar): bukan sedang pindah lagi.
        if (getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_PORTRAIT) return false;
        String aktif = a.paketAplikasiAktif();
        return aktif != null && !aktif.equals(paketLayarPenuh);
    }

    private String paketLayarPenuh = null;

    private boolean layarMiring() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        waktuPutar = SystemClock.uptimeMillis();
        log("Konfigurasi berubah: " + (c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                ? "MIRING" : "TEGAK") + ", layar penuh " + fullscreen);
        for (int t : new int[]{150, 500, 1000}) h.postDelayed(this::perbaruiPilKamera, t);
        hapusTutupIkon();
        hapusTutupDiam(false);
        // Layar berputar: posisi pulau Poco berubah, baca ulang beberapa kali.
        if (c.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT && sesiGame) {
            // Kembali tegak = keluar dari game.
            sesiGame = false;
            intipGame = false;
            h.removeCallbacks(akhirSesiGame);
            log("Layar tegak: sesi game selesai");
            // Keluar dari game: status bar tegak sudah tergambar. Pil langsung tumbuh dari kamera
            // sekarang juga (jangan menunggu antrean yang tertahan selama layar berputar).
            if (Build.VERSION.SDK_INT >= 29 && h.hasCallbacks(tundaTampil) && !pocoAdaDiGame) {
                h.removeCallbacks(tundaTampil);
                segeraTampil = true;
                tundaTampil.run();
            }
        }
        IslandA11y a = IslandA11y.instance;
        if (a == null) return;
        for (int t : new int[]{100, 300, 600, 1000}) h.postDelayed(() -> { a.bacaPulau(); refresh(); }, t);
        if (peekWin != null) {
            // Layar berputar saat chat tampil: chat diakhiri. Animasi putar layar HyperOS
            // memudarkan pil chat (posisi lama) ke pulau Poco (posisi baru) dengan mulus.
            peekWin.hapus();
            peekWin = null;
            peeking = false;
            chatLayarPenuh = false;
            h.removeCallbacks(endPeek);
            log("Layar berputar: chat diakhiri");
            updateTouch();
        } else if (expanded) {
            chatLayarPenuh = false;
            h.removeCallbacks(collapse);
            instantCollapse();
            log("Layar berputar: chat diakhiri");
        }
    }

    /** Sesi game selesai: hitung mundur chat yang sedang tampil berjalan normal lagi. */
    private void lanjutkanHitungMundur() {
        if (peekWin != null && peeking) { h.removeCallbacks(endPeek); h.postDelayed(endPeek, DURASI_MS); }
        else if (expanded) { h.removeCallbacks(collapse); h.postDelayed(collapse, DURASI_MS); }
    }

    private void setFullscreen(boolean fs) {
        if (pill == null || fs == fullscreen) return;
        boolean dariIntip = intipGame;
        fullscreen = fs;
        if (fs && dariIntip && (expanded || (peekWin != null && peeking))) {
            // Status bar hilang lagi saat chat tampil: chat TETAP tampil di atas game,
            // hitung mundur 7 detik dilanjutkan, lalu mengecil ke kamera.
            intipGame = false;
            sesiGame = true;
            h.removeCallbacks(akhirSesiGame);
            chatLayarPenuh = true;
            hapusTutupIkon();   // status bar sudah hilang: tiruan ikonnya juga
            log("Status bar disembunyikan: chat tetap tampil " + (SISA_GAME_MS / 1000) + " detik lagi");
            if (peekWin != null) {
                peekWin.pocoHilang();
                h.removeCallbacks(endPeek);
                h.postDelayed(endPeek, SISA_GAME_MS);
            } else {
                h.removeCallbacks(collapse);
                h.postDelayed(collapse, SISA_GAME_MS);
            }
            updateTouch();
            return;
        }
        if (!fs && chatLayarPenuh) {
            // Status bar ditarik lagi: tahan hitung mundur selama status bar terlihat.
            chatLayarPenuh = false;
            h.removeCallbacks(collapse);
            if (peekWin != null) h.removeCallbacks(endPeek);
            log("Hitung mundur ditahan selama status bar terlihat");
        }
        if (fs) {
            IslandA11y a11y = IslandA11y.instance;
            paketLayarPenuh = a11y != null ? a11y.paketAplikasiAktif() : null;
            if (!sesiGame) pocoAdaDiGame = yielded
                    || SystemClock.uptimeMillis() - pulauTerakhirTerlihat < 3000;
            layarPenuhSesiBaru = !sesiGame;
            layarPenuhSejak = SystemClock.uptimeMillis();
            sesiGame = true;
            intipGame = false;
            h.removeCallbacks(akhirSesiGame);
        } else if (sesiGame && layarPenuhSesiBaru && !layarMiring()
                && SystemClock.uptimeMillis() - layarPenuhSejak < LAYAR_PENUH_PALSU_MS) {
            // Layar penuh hanya sekejap di HP tegak: bukan game, kembali normal.
            log("Layar penuh hanya " + (SystemClock.uptimeMillis() - layarPenuhSejak)
                    + " ms (HP tegak): bukan game, pil normal");
            sesiGame = false;
            intipGame = false;
            layarPenuhSesiBaru = false;
            h.removeCallbacks(akhirSesiGame);
            h.removeCallbacks(pudarIntip);
            h.removeCallbacks(pulihIntip);
        } else if (sesiGame) {
            layarPenuhSesiBaru = false;
            intipGame = true;
            h.removeCallbacks(akhirSesiGame);
            h.postDelayed(akhirSesiGame, BATAS_INTIP_MS);
            // Status bar di game hilang sendiri ~2,2 detik kemudian (pengatur waktu Android),
            // tapi baru terbaca hilang ~0,5 detik setelah animasinya selesai: pil ikut memudar
            // tepat waktu bersama status bar.
            h.removeCallbacks(pudarIntip);
            h.removeCallbacks(pulihIntip);
            h.postDelayed(pudarIntip, PUDAR_INTIP_MS);
        }
        if (fs) {
            h.removeCallbacks(pudarIntip);
            h.removeCallbacks(pulihIntip);
            // Pil sudah tak terlihat: kembalikan posisinya (sempat ikut naik bersama status bar).
            if (turunAnim != null) turunAnim.cancel();
            turunY = 0;
        }
        log(fs ? "Layar penuh (" + alasanLayarPenuh + "): pil utama disembunyikan, mode game = "
                + modeGame() : "Status bar tampil: pil ditampilkan");
        alasanLayarPenuh = "detektor";
        h.post(this::perbaruiPilKamera);
        if (fs) { hapusTutupIkon(); hapusTutupDiam(false); }
        if (fs) {
            h.removeCallbacks(collapse);
            if (peekWin != null) {
                // Mengecil ke kamera seperti pulau Poco, lalu hilang
                final PeekKamera pk = peekWin;
                peekWin = null;
                pk.batalPanel(pk::hapus);
            }
            if (expanded) instantCollapse();
            if (peeking) {
                peeking = false;
                h.removeCallbacks(endPeek);
                if (anim != null) anim.cancel();
                if (yielded) pill.setVisibility(View.INVISIBLE);
            }
        }
        updateTouch();
        if (!fs && IslandA11y.instance != null) {
            // Keluar dari layar penuh / status bar ditarik / layar berputar: pulau Poco bisa
            // muncul bersamaan tapi baru terbaca sesaat kemudian. Cek tiap 100 ms dulu supaya
            // pil kecil tidak sempat tampil menumpuk di atas pulau Poco.
            final long mulai = SystemClock.uptimeMillis();
            h.removeCallbacks(tundaTampil);
            tundaTampilMulai = mulai;
            h.postDelayed(tundaTampil, pocoAdaDiGame ? 50 : 0);
        } else {
            if (!fs) tampilkanPilKecil();
            animateWindowAlpha(fs ? 0f : 1f);
        }
        if (!fs && chatTertunda != null) {
            // Chat yang masuk saat main game: tampil begitu status bar ditarik.
            StatusBarNotification n = chatTertunda;
            chatTertunda = null;
            log("Menampilkan chat yang tertunda");
            // Tunggu pulau Poco terbaca dulu (ikut muncul bersama status bar), supaya
            // aturan pulau Poco langsung dipakai kalau ada aktivitas Poco.
            h.postDelayed(() -> {
                if (fullscreen) { chatTertunda = n; return; }
                IslandA11y a = IslandA11y.instance;
                if (a != null) a.bacaPulau();
                refresh();
                tampilkanChat(n);
            }, 300);
        }
    }

    private long waktuPutar = 0;
    private long tundaKembaliMulai = 0;
    private final Runnable tundaKembali = new Runnable() {
        @Override public void run() {
            if (pill == null || yielded || fullscreen || shadeOpen) return;
            IslandA11y a = IslandA11y.instance;
            if (a != null) a.bacaPulau();
            refresh();
            if (yielded) return; // pulau Poco muncul lagi: pil tetap tersembunyi
            if (SystemClock.uptimeMillis() - tundaKembaliMulai < 1500) {
                h.postDelayed(this, 100);
                return;
            }
            // Pulau Poco benar-benar selesai: pil kecil muncul lembut.
            if (peeking || expanded || pill.getVisibility() == View.VISIBLE) return;
            tumbuhDariKamera();
        }
    };

    /** Pil kecil disembunyikan saat layar penuh (lihat returnFromPoco): tampilkan lagi. */
    private void tampilkanPilKecil() {
        if (pill == null || yielded || peeking || expanded || shadeOpen) return;
        if (pill.getVisibility() == View.VISIBLE) return;
        if (anim != null) anim.cancel();
        lp.width = lebarDiam();
        lp.height = dp(TINGGI);
        icon.setAlpha(0f);
        text.setAlpha(0f);
        pill.setAlpha(1f);
        pill.setVisibility(View.VISIBLE);
        update();
        updateTouch();
    }

    private void animateWindowAlpha(float to) {
        animateWindowAlpha(to, to > lp.alpha ? 220 : 120);
    }

    private void animateWindowAlpha(float to, long dur) {
        if (winAnim != null) winAnim.cancel();
        winAnim = ValueAnimator.ofFloat(lp.alpha, to);
        winAnim.setDuration(dur);
        winAnim.addUpdateListener(v -> {
            if (pill == null) return;
            lp.alpha = (float) v.getAnimatedValue();
            update();
        });
        winAnim.start();
    }

    // =================================================================
    //  Panel notifikasi ditarik (dari aksesibilitas)
    // =================================================================

    // v28.2: layar kunci (sebelum PIN/sidik jari/wajah) = pil tampil seperti biasa.
    private boolean layarKunci = false;
    private String alasanSembunyi = null;

    void setLayarKunci(boolean kunci) {
        if (kunci == layarKunci) return;
        layarKunci = kunci;
        log(kunci ? "Layar kunci terlihat (pil tetap tampil)" : "Layar kunci tidak terlihat");
    }

    private static final long REAKSI_KUNCI_MS = 1500;

    /**
     * HP dibuka kuncinya (wajah, sidik jari, PIN, pola): seperti pulau Poco "sekilas",
     * pil menyusut ke kamera lalu tumbuh menampilkan gembok yang terbuka, lalu kembali kecil.
     */
    void kunciDibuka() {
        log("Kunci HP dibuka");
        if (pill == null || yielded || shadeOpen || fullscreen || expanded || peeking
                || peekWin != null || antisipasi) {
            log("Reaksi buka kunci dilewati (" + (pill == null ? "pil belum ada" : yielded ? "pulau Poco"
                    : shadeOpen ? alasanSembunyi : fullscreen ? "layar penuh" : "pil sedang dipakai") + ")");
            return;
        }
        final GembokDrawable g = new GembokDrawable();
        icon.setImageDrawable(g);
        text.setText("Terbuka");
        bukaIntent = null;
        bukaKey = null;
        animateTo(true);
        // Gembok terbuka setelah isi pulau muncul.
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setStartDelay(SUSUT_MS + TITIK_DIAM_MS + 380);
        va.setDuration(320);
        va.setInterpolator(new DecelerateInterpolator(1.5f));
        va.addUpdateListener(v -> g.setBuka((float) v.getAnimatedValue()));
        va.start();
        h.removeCallbacks(collapse);
        h.postDelayed(collapse, REAKSI_KUNCI_MS + SUSUT_MS + TITIK_DIAM_MS);
    }

    void setShadeOpen(boolean open, String alasan) {
        if (pill == null) return;
        if (open && shadeOpen && alasan != null && !alasan.equals(alasanSembunyi)) {
            log("Pil tetap tersembunyi: " + alasan);
            alasanSembunyi = alasan;
        }
        if (open == shadeOpen) return;
        shadeOpen = open;
        if (open) log("Pil disembunyikan: " + alasan);
        else log("Pil ditampilkan lagi (" + alasanSembunyi + " selesai)");
        alasanSembunyi = open ? alasan : null;
        perbaruiPilKamera();
        // Gambar ikon disimpan selama panel terbuka: saat ditutup, ikon langsung bergeser
        // bersama pil yang tumbuh (tanpa menunggu screenshot baru).
        if (open && tutupTetap != null) {
            if (kotakTutupDiam != null) tutupTetap.jeda(); else tutupTetap.kosongkan();
        }
        if (!open) waktuPanelTutup = SystemClock.uptimeMillis();
        cekTutupIkon();
        if (open) {
            h.removeCallbacks(collapse);
            if (peekWin != null) {
                // Seperti pulau Poco: menyusut ke kamera lalu hilang
                final PeekKamera pk = peekWin;
                peekWin = null;
                pk.batalPanel(pk::hapus);
            }
            if (peeking) { peeking = false; h.removeCallbacks(endPeek); }
            expanded = false;
            updateTouch();
            if (yielded || pill.getVisibility() != View.VISIBLE) {
                if (anim != null) anim.cancel();
                pill.setVisibility(View.INVISIBLE);
                return;
            }
            // Seperti Poco (diukur dari video 20 fps): tepi langsung hilang, isi memudar,
            // menyusut ke titik seukuran lubang kamera dalam ~350 ms, lalu hilang ~50 ms.
            animateTepi(0f, 0);
            showContent(false);
            animate(dp(TITIK_W), dp(TITIK_H), 1f, 350, new DecelerateInterpolator(1.5f), () ->
                    animate(dp(TITIK_W), dp(TITIK_H), 0f, 50, null, () -> {
                        if (shadeOpen && pill != null) pill.setVisibility(View.INVISIBLE);
                    }));
        } else {
            updateTouch();
            // Pulau Poco butuh sebentar untuk muncul lagi setelah panel ditutup;
            // jangan langsung dianggap sudah selesai.
            pulauHilangSejak = SystemClock.uptimeMillis();
            h.postDelayed(refreshNow, JEDA_HILANG_MS + 50);
            if (yielded) { animateTepi(1f, 0); return; }
            tumbuhDariKamera();
        }
    }

    /**
     * Seperti Poco: titik hitam tanpa tepi di kamera, lalu melebar seperti pegas
     * (kebablasan ~4,7%, tenang dalam ~600 ms) sambil tepinya muncul.
     */
    private int turunY = 0;
    private ValueAnimator turunAnim;

    private void turunBersamaStatusBar() {
        if (pill == null) return;
        if (anim != null) anim.cancel();
        if (turunAnim != null) turunAnim.cancel();
        lp.width = lebarDiam();
        lp.height = dp(TINGGI);
        pill.setAlpha(1f);
        icon.setAlpha(0f);
        text.setAlpha(0f);
        animateTepi(1f, 0);
        pill.setVisibility(View.VISIBLE);
        final int awal = -(dp(JARAK_ATAS) + dp(TINGGI) + dp(4));
        turunY = awal;
        lp.alpha = 1f;
        update();
        updateTouch();
        turunAnim = ValueAnimator.ofFloat(1f, 0f);
        turunAnim.setDuration(200);
        turunAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        turunAnim.addUpdateListener(v -> {
            if (pill == null) return;
            turunY = Math.round(awal * (float) v.getAnimatedValue());
            update();
        });
        turunAnim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(Animator a) { turunY = 0; update(); }
        });
        turunAnim.start();
    }

    /** Status bar game menghilang (memudar sambil naik): pil ikut. */
    private void naikBersamaStatusBar() {
        if (turunAnim != null) turunAnim.cancel();
        final int akhir = -dp(14);
        turunAnim = ValueAnimator.ofFloat(0f, 1f);
        turunAnim.setDuration(150);
        turunAnim.setInterpolator(new AccelerateInterpolator(1.2f));
        turunAnim.addUpdateListener(v -> {
            if (pill == null) return;
            turunY = Math.round(akhir * (float) v.getAnimatedValue());
            update();
        });
        turunAnim.start();
        animateWindowAlpha(0f, 150);
    }

    private void tumbuhDariKamera() {
        if (turunAnim != null) turunAnim.cancel();
        turunY = 0;
        try { perbaruiLebarDiam(); } catch (Exception ignored) { }
        if (pill == null) return;
        if (anim != null) anim.cancel();
        lp.width = dp(TITIK_W);
        lp.height = dp(TITIK_H);
        pill.setAlpha(1f);
        animateTepi(1f, 0);   // titik bercincin di kamera, seperti Poco
        pill.setVisibility(View.VISIBLE);
        update();
        tumbuhKe(lebarDiam(), false);
    }

    // =================================================================
    //  Animasi
    // =================================================================

    private void animate(final int w1, final int h1, final float a1, long dur,
                         TimeInterpolator in, final Runnable onEnd) {
        if (pill == null) return;
        if (anim != null) anim.cancel();
        final int w0 = lp.width, h0 = lp.height;
        final float a0 = pill.getAlpha();

        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(dur);
        anim.setInterpolator(in);
        anim.addUpdateListener(v -> {
            if (pill == null) return;
            float t = (float) v.getAnimatedValue();
            lp.width = Math.max(dp(8), (int) (w0 + (w1 - w0) * t));
            lp.height = Math.max(dp(8), (int) (h0 + (h1 - h0) * Math.min(1f, t)));
            float ct = Math.max(0f, Math.min(1f, t));
            pill.setAlpha(a0 + (a1 - a0) * ct);
            update();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            boolean cancelled = false;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (!cancelled && onEnd != null) onEnd.run();
            }
        });
        anim.start();
    }

    private void showContent(boolean show) {
        float to = show ? 1f : 0f;
        long d = show ? 160 : 50;
        // setStartDelay(0): pengaturan ViewPropertyAnimator menempel dari animasi sebelumnya.
        icon.animate().setStartDelay(0).alpha(to).setDuration(d).start();
        text.animate().setStartDelay(0).alpha(to).setDuration(d).start();
    }

    private void animateTo(final boolean expand) {
        if (pill == null || yielded || shadeOpen) return;
        animateTepi(1f, 0);
        expanded = expand;
        updateTouch();
        // Seperti HyperOS saat isi pulau berganti: isi lama memudar, pil menyusut ke titik
        // kamera, lalu tumbuh seperti pegas ke bentuk barunya.
        final int lebar = expand ? dp(LEBAR_BESAR) : lebarDiam();
        showContent(false);
        if (expand && !fullscreen) mulaiTutupIkon();
        susutLaluTumbuh(lebar, expand);
    }

    /** Menyusut ke titik kamera (kalau belum), lalu tumbuh pegas ke lebar w. */
    private void susutLaluTumbuh(final int w, final boolean isi) {
        if (pill == null) return;
        boolean terlihat = pill.getVisibility() == View.VISIBLE && pill.getAlpha() > 0.05f
                && lp.width > dp(TITIK_W) + dp(4);
        if (!terlihat) { naikkanPil(); tumbuhKe(w, isi); return; }
        // Seperti Poco: titik di kamera tetap BERCINCIN (terlihat sebagai lingkaran kecil),
        // berhenti sekejap, lalu tumbuh ke bentuk baru. Tanpa cincin, titik hitam tak terlihat
        // di atas lubang kamera dan pil seperti hilang lalu muncul lagi.
        animateTepi(1f, 0);
        animate(dp(TITIK_W), dp(TITIK_H), 1f, SUSUT_MS, new DecelerateInterpolator(1.5f),
                () -> h.postDelayed(new Runnable() {
                    final long mulai = SystemClock.uptimeMillis();
                    @Override public void run() {
                        if (pill == null || shadeOpen || yielded) return;
                        // Seperti HyperOS: ikon status bar bergeser BERSAMAAN dengan pil tumbuh.
                        // Kalau gambar ikon belum siap, titik menunggu sebentar (maks 0,3 detik).
                        if (isi && tutupIkon != null && !tutupIkon.siap() && !tutupIkon.memudar
                                && SystemClock.uptimeMillis() - mulai < 300) {
                            h.postDelayed(this, 16);
                            return;
                        }
                        naikkanPil();
                        tumbuhKe(w, isi);
                    }
                }, TITIK_DIAM_MS));
    }

    private static final long SUSUT_MS = 230;
    private static final long TITIK_DIAM_MS = 70;

    /** Dari titik kamera tumbuh seperti pegas ke lebar w (isi muncul menjelang akhir). */
    private void tumbuhKe(int w, final boolean isi) {
        if (pill == null) return;
        if (anim != null) anim.cancel();
        if (pill.getVisibility() != View.VISIBLE || pill.getAlpha() < 0.05f) {
            lp.width = dp(TITIK_W);
            lp.height = dp(TITIK_H);
            pill.setAlpha(1f);
            pill.setVisibility(View.VISIBLE);
            update();
        }
        icon.setAlpha(0f);
        text.setAlpha(0f);
        animateTepi(1f, 150);
        animate(w, dp(TINGGI), 1f, 600, new Pegas(0.7f, 16.3f, 0.6f), null);
        // Pil kecil tumbuh: ikon status bar yang tidak muat bergeser keluar bersamaan.
        if (!isi && !expanded) h.post(() -> { try { perbaruiTutupDiam(true); } catch (Exception ignored) { } });
        if (isi) h.postDelayed(() -> { if (expanded && pill != null) showContent(true); }, 220);
        updateTouch();
    }

    private void instantCollapse() {
        if (pill == null) return;
        if (anim != null) anim.cancel();
        expanded = false;
        updateTouch();
        icon.setAlpha(0f);
        text.setAlpha(0f);
        lp.width = lebarDiam();
        lp.height = dp(TINGGI);
        update();
    }

    // Pemicu pulau Poco (cas, mode senyap, Bluetooth) terdeteksi ~0,3 detik SEBELUM pulau Poco
    // tampil. Seperti HyperOS mengganti isi pulau: pil kita menyusut ke kamera dulu, lalu pulau
    // Poco tumbuh dari sana. Kalau ternyata pulau Poco tidak muncul, pil tumbuh lagi.
    private boolean antisipasi = false;
    private final Runnable batalAntisipasi = new Runnable() {
        @Override public void run() {
            if (!antisipasi) return;
            antisipasi = false;
            titikMenunggu = false;
            if (pill == null || yielded || expanded || peeking || shadeOpen || fullscreen) return;
            log("Pulau Poco tidak muncul: pil kembali");
            tumbuhDariKamera();
        }
    };

    private void antisipasiPoco() { antisipasiPoco(1200); }

    /** batasMs: berapa lama menunggu pulau Poco (musik bisa ~1,5 detik, mode senyap ~0,1 detik). */
    private void antisipasiPoco(long batasMs) {
        if (pill == null || yielded || expanded || peeking || shadeOpen || fullscreen
                || peekWin != null || tesAbaikanPoco) return;
        if (pill.getVisibility() != View.VISIBLE || lp.alpha <= 0f) return;
        if (IslandA11y.instance == null || !pulauPernahTerbaca) return;
        antisipasi = true;
        log("Pemicu pulau Poco: pil menyusut ke kamera dulu");
        hapusTutupDiam(false);
        susutHilang();
        h.removeCallbacks(batalAntisipasi);
        h.postDelayed(batalAntisipasi, batasMs);
    }

    /**
     * Menyusut ke titik kamera lalu tak terlihat. Pulau Poco muncul hanya ~0,1 detik setelah
     * pemicunya, jadi harus cepat: sudah jadi titik saat pulau Poco mulai tumbuh, cincinnya
     * memudar bersamaan supaya tidak menempel di atas pulau Poco.
     */
    private void susutHilang() {
        showContent(false);
        animateTepi(1f, 0);
        animateTepi(0f, 110);
        animate(dp(TITIK_W), dp(TITIK_H), 1f, 110, new AccelerateDecelerateInterpolator(), () ->
                animate(dp(TITIK_W), dp(TITIK_H), 0f, 40, null, () -> {
                    if (pill != null && (yielded || antisipasi) && !peeking && !expanded)
                        pill.setVisibility(View.INVISIBLE);
                }));
    }

    private void yieldToPoco() {
        yielded = true;
        hapusTutupDiam(false);  // pulau Poco: HyperOS sendiri yang mengatur ikon (jangan menimpa pulaunya)
        h.removeCallbacks(collapse);
        log("Mengalah ke pulau Poco (" + alasanYield + ")");
        if (pill == null) return;
        if (shadeOpen) {
            expanded = false;
            pill.setVisibility(View.INVISIBLE);
            updateTouch();
            return;
        }
        if (expanded) {
            // Notifikasi sedang tampil: selesaikan sebentar, lalu melebur ke pulau Poco
            expanded = false;
            peeking = true;
            updateTouch();
            h.removeCallbacks(endPeek);
            h.postDelayed(endPeek, 1500);
            return;
        }
        expanded = false;
        updateTouch();
        // Sudah menyusut duluan (antisipasi): biarkan animasinya selesai.
        if (antisipasi) {
            antisipasi = false;
            h.removeCallbacks(batalAntisipasi);
            if (titikMenunggu) {
                // Pulau asli mulai tumbuh dari kamera: titik kita lebur ke dalamnya.
                titikMenunggu = false;
                log("Titik lebur ke pulau asli (tepi=" + (bg == null ? -1 : bg.getTepi()) + ", lebar=" + lp.width
                        + ", alpha=" + pill.getAlpha() + "/" + lp.alpha + ")");
                if (anim != null) anim.cancel();
                // Transparan DULU: kalau langsung INVISIBLE, animasi keluar jendela masih
                // menampilkan gambar terakhir (titik bercincin) ~0,3 detik di atas pulau asli.
                pill.setAlpha(0f);
                h.postDelayed(() -> {
                    if (pill != null && yielded && !peeking && !expanded) pill.setVisibility(View.INVISIBLE);
                }, 50);
            }
            return;
        }
        // Pulau Poco sudah keburu tumbuh (tanpa antisipasi): pil kita langsung lebur ke kamera,
        // tanpa cincin, supaya tidak terlihat menumpuk di atas isi pulau Poco.
        showContent(false);
        animateTepi(0f, 80);
        animate(dp(TITIK_W), dp(TITIK_H), 0f, 160, new DecelerateInterpolator(1.5f), () -> {
            if (pill != null && yielded && !peeking && !expanded) pill.setVisibility(View.INVISIBLE);
        });
    }

    private void peekOverPoco() {
        if (pill == null) return;
        if (peekWin != null && peekWin.aktif()) {
            // Chat baru selagi tampil: ganti isinya, hitung ulang 7 detik
            peekWin.gantiIsi(ikonPeek, judulPeek);
            peeking = true;
            h.removeCallbacks(endPeek);
            if (!intipGame) h.postDelayed(endPeek, DURASI_MS);
            return;
        }
        IslandA11y a = IslandA11y.instance;
        boolean bisa = pakaiA11y && a != null && Build.VERSION.SDK_INT >= 30
                && pulauPernahTerbaca && !pulauA11y.isEmpty();
        if (!bisa) { peekLama(); return; }
        peeking = true;
        h.removeCallbacks(endPeek);
        String mode = modeChatPoco();
        if ("gelembung".equals(mode)) {
            RectF bulat = kotakGelembung();
            if (bulat != null) {
                PeekKamera pk = new PeekKamera(a, wm, aksiPeek);
                peekWin = pk;
                updateTouch();
                log("Notifikasi tampil sebagai gelembung di samping pulau Poco");
                pk.mulaiGelembung(bulat, ikonPeek);
                h.postDelayed(endPeek, DURASI_MS + 300);
                return;
            }
            // Tidak ada tempat di samping: pakai mode kamera
        }
        final Drawable ik = ikonPeek;
        final String jd = judulPeek;
        // Ikon status bar yang tertabrak chat bergeser keluar (jendelanya dipasang sebelum
        // jendela chat, jadi berada di bawahnya).
        final TutupIkon ti = pasangTutupIkon();
        final android.graphics.Rect[] kotakTi = kotakTutup;
        a.ambilLayar(dp(110), layar -> {
            if (!peeking || shadeOpen || fullscreen || !yielded || pill == null
                    || pulauA11y.isEmpty() || peekWin != null) {
                if (ti != null && tutupIkon == ti) hapusTutupIkon();
                if (layar != null) layar.recycle();
                if (peeking && peekWin == null && !shadeOpen && !fullscreen && yielded) peekLama();
                return;
            }
            if (layar == null) { peekLama(); return; }
            PeekKamera pk = new PeekKamera(a, wm, aksiPeek);
            peekWin = pk;
            updateTouch();
            log("Notifikasi tampil di atas pulau Poco (mengecil ke kamera)");
            descPeekAwal = descA11y;
            pk.mulai(pocoLuar(), kotakChat(), gelLuar(), layar, ik, jd, sesiGame);
            if (ti != null && tutupIkon == ti) {
                final Bitmap pita = Bitmap.createBitmap(layar, 0, 0, layar.getWidth(),
                        Math.min(layar.getHeight(), tutupY1 + dp(4)));
                IslandA11y.KERJA.execute(() -> {
                    final Object hasil = ti.buat(pita, kotakTi);
                    pita.recycle();
                    h.post(() -> { if (tutupIkon == ti) ti.pakai(hasil); });
                });
                // Ikon bergeser saat chat mulai tumbuh (setelah pulau Poco menyusut ke kamera).
                h.postDelayed(ti::keluar, PeekKamera.SUSUT_MS);
            }
            layar.recycle();
            // 7 detik dihitung setelah chat selesai muncul (~1 detik animasi)
            h.removeCallbacks(endPeek);
            if (intipGame) log("Hitung mundur ditahan selama status bar terlihat");
            else h.postDelayed(endPeek, DURASI_MS + PeekKamera.SUSUT_MS + 400);
        });
    }

    // ===== Alur "mengecil ke kamera" / gelembung =====
    private PeekKamera peekWin;
    private String descPeekAwal;   // isi pulau Poco saat chat mulai menutupinya
    private Drawable ikonPeek;
    private String judulPeek = "";
    private List<Rect> gelembungPoco = new ArrayList<>();

    private final PeekKamera.Aksi aksiPeek = new PeekKamera.Aksi() {
        @Override public void tekan() { tekanPil(); }
        @Override public void geserBawah() { bukaPanelNotifikasi(); }
    };

    String modeChatPoco() {
        return Pengaturan.ambil(this).getString("mode_chat_poco", "kamera");
    }

    /** Kotak luar gelembung aktivitas Poco yang terlihat (termasuk cincin tepi). */
    private List<Rect> gelLuar() {
        List<Rect> l = new ArrayList<>();
        int c = dp(1.25f);
        for (Rect g : gelembungPoco) {
            Rect r = new Rect(g);
            r.inset(-c, -c);
            l.add(r);
        }
        return l;
    }

    /** Kotak luar pulau Poco (termasuk cincin tepi 4 px). */
    private Rect pocoLuar() {
        Rect r = new Rect(pulauA11y);
        int c = dp(1.25f);
        r.inset(-c, -c);
        return r;
    }

    /** Kotak chat: menutupi pulau Poco, minimal selebar pil notifikasi, tidak menutupi gelembung Poco. */
    private RectF kotakChat() {
        Rect p = pocoLuar();
        // Ada gelembung aktivitas Poco: pil chat tepat di posisi pulau utama.
        if (!gelembungPoco.isEmpty()) return new RectF(p);
        float cx = p.exactCenterX();
        float setengah = Math.max(dp(LEBAR_BESAR), p.width()) / 2f;
        int jarak = dp(4);
        for (Rect g : gelembungPoco) {
            if (g.left >= p.right - 2) setengah = Math.min(setengah, Math.max(p.width() / 2f, g.left - jarak - cx));
            if (g.right <= p.left + 2) setengah = Math.min(setengah, Math.max(p.width() / 2f, cx - g.right - jarak));
        }
        return new RectF(cx - setengah, p.top, cx + setengah, p.bottom);
    }

    /** Bulatan di kanan pulau Poco (atau kiri kalau kanan sudah ada gelembung Poco). */
    private RectF kotakGelembung() {
        Rect p = pocoLuar();
        float d = p.height(), jarak = dp(5);
        int W = getResources().getDisplayMetrics().widthPixels;
        RectF kanan = new RectF(p.right + jarak, p.top, p.right + jarak + d, p.bottom);
        RectF kiri = new RectF(p.left - jarak - d, p.top, p.left - jarak, p.bottom);
        if (bebas(kanan) && kanan.right <= W) return kanan;
        if (bebas(kiri) && kiri.left >= 0) return kiri;
        return null;
    }

    private boolean bebas(RectF r) {
        for (Rect g : gelembungPoco) if (RectF.intersects(r, new RectF(g))) return false;
        return true;
    }

    private RectF kotakDiam() {
        int W = getResources().getDisplayMetrics().widthPixels;
        float cx = W / 2f + geserX, top = dp(JARAK_ATAS) + geserY;
        return new RectF(cx - lebarDiam() / 2f, top, cx + lebarDiam() / 2f, top + dp(TINGGI));
    }

    private void akhiriPeekKamera() {
        final PeekKamera pk = peekWin;
        if (fullscreen) {
            chatLayarPenuh = false;
            peekWin = null;
            pk.batalPanel(pk::hapus);
            updateTouch();
            return;
        }
        IslandA11y a = IslandA11y.instance;
        boolean adaPoco = yielded && !pulauA11y.isEmpty();
        if (adaPoco && a != null) {
            // 1) Potret jendela pulau Poco saja (tampilan Poco saat ini, walau tertutup pil kita),
            // 2) screenshot layar untuk latar tiruan (latar bisa sudah berubah selama chat tampil).
            a.ambilPulau((jendela, batas) -> h.postDelayed(() ->
                    a.ambilLayar(dp(110), layar -> selesaikanPeek(pk, layar, jendela, batas)),
                    jendela != null ? 350 : 0));
        } else {
            selesaikanPeek(pk, null, null, null);
        }
    }

    private void selesaikanPeek(PeekKamera pk, Bitmap layar, Bitmap jendela, Rect batas) {
        // Chat mulai mengecil: ikon status bar kembali ke tempatnya.
        if (tutupIkon != null) { tutupIkon.pudar(); tutupIkon = null; }
        if (pk != peekWin || !pk.aktif()) {
            if (layar != null) layar.recycle();
            if (jendela != null) jendela.recycle();
            return;
        }
        final boolean adaPoco = yielded && !pulauA11y.isEmpty();
        RectF tujuan = adaPoco ? new RectF(pocoLuar()) : kotakDiam();
        pk.selesai(tujuan, adaPoco ? pocoLuar() : null, gelLuar(), layar, jendela, batas, adaPoco, () -> {
            if (!adaPoco && !yielded && !shadeOpen && !fullscreen && pill != null) {
                // Serah terima ke pil biasa di posisi yang sama, lalu jendela peek dilepas.
                if (anim != null) anim.cancel();
                expanded = false;
                lp.width = lebarDiam();
                lp.height = dp(TINGGI);
                pill.setAlpha(1f);
                icon.setAlpha(0f);
                text.setAlpha(0f);
                animateTepi(1f, 0);
                pill.setVisibility(View.VISIBLE);
                update();
                h.postDelayed(pk::hapus, 64);
            } else {
                pk.hapus();
            }
            if (peekWin == pk) peekWin = null;
            updateTouch();
        });
        if (layar != null) layar.recycle();
        if (jendela != null) jendela.recycle();
    }

    /** Cara lama (tanpa screenshot): pil memudar masuk di atas pulau Poco. */
    private void peekLama() {
        if (pill == null) return;
        animateTepi(1f, 0);
        boolean sudahTampil = peeking && pill.getVisibility() == View.VISIBLE;
        peeking = true;
        log("Notifikasi tampil di atas pulau Poco");
        if (!sudahTampil) {
            if (anim != null) anim.cancel();
            lp.width = lebarPoco();
            lp.height = dp(TINGGI);
            pill.setAlpha(0f);
            icon.setAlpha(1f);
            text.setAlpha(1f);
            pill.setVisibility(View.VISIBLE);
            update();
            animate(lebarPoco(), dp(TINGGI), 1f, 200, new DecelerateInterpolator(), null);
        } else {
            text.setAlpha(0f);
            text.animate().alpha(1f).setDuration(160).start();
        }
        updateTouch();
        h.removeCallbacks(endPeek);
        h.postDelayed(endPeek, DURASI_MS);
    }

    private void returnFromPoco() {
        yielded = false;
        log("Pulau Poco selesai, pil kita kembali");
        if (pill == null) return;
        animateTepi(1f, 0);
        if (shadeOpen) {
            peeking = false;
            pill.setVisibility(View.INVISIBLE);
            updateTouch();
            return;
        }
        if (peekWin != null) {
            // Biarkan alur peek selesai; di akhir pil kembali ke ukuran diam.
            updateTouch();
            return;
        }
        if (peeking) {
            peeking = false;
            h.removeCallbacks(endPeek);
            expanded = true;
            updateTouch();
            h.removeCallbacks(collapse);
            h.postDelayed(collapse, 1500);
            return;
        }
        if (anim != null) anim.cancel();
        if (fullscreen || sesiGame || intipGame
                || SystemClock.uptimeMillis() - waktuPutar < 1500) {
            // Main game / layar berputar: pulau Poco "hilang" sesaat (jendelanya dipasang ulang)
            // lalu muncul lagi di orientasi baru. Jangan langsung animasi kembali (bisa sempat
            // terlihat menimpa pulau Poco). Pil tetap tersembunyi; tundaKembali memastikan
            // dulu pulau Poco benar-benar selesai.
            h.removeCallbacks(tundaKembali);
            tundaKembaliMulai = SystemClock.uptimeMillis();
            h.postDelayed(tundaKembali, 100);
            log("Pulau Poco hilang saat game/berputar: tunggu dulu sebelum pil kembali");
            lp.width = lebarDiam();
            lp.height = dp(TINGGI);
            icon.setAlpha(0f);
            text.setAlpha(0f);
            pill.setAlpha(1f);
            pill.setVisibility(View.INVISIBLE);
            update();
            updateTouch();
            return;
        }
        // Pulau Poco sudah menyusut ke kamera: pil kita tumbuh dari sana.
        tumbuhDariKamera();
    }

    // =================================================================
    //  Deteksi pulau Poco
    // =================================================================

    private void pasangPantauJaringan() {
        netReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if ("android.net.wifi.WIFI_AP_STATE_CHANGED".equals(a)) {
                    int st = i.getIntExtra("wifi_state", 0);
                    apOn = (st == 12 || st == 13);
                    log("Hotspot " + (apOn ? "nyala" : "mati"));
                } else if (Intent.ACTION_POWER_CONNECTED.equals(a)) {
                    log("Kabel cas dicolok");
                    pocoSebentar(LAMA_CAS);
                    return;
                } else if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(a)) {
                    if (!isInitialStickyBroadcast()) {
                        log("Mode suara berubah");
                        pocoSebentar(LAMA_SENYAP);
                    }
                    return;
                } else if ("android.net.conn.TETHER_STATE_CHANGED".equals(a)) {
                    ArrayList<String> act = i.getStringArrayListExtra("tetherArray");
                    tetherOn = act != null && !act.isEmpty();
                }
                refresh();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction("android.net.wifi.WIFI_AP_STATE_CHANGED");
        f.addAction("android.net.conn.TETHER_STATE_CHANGED");
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(netReceiver, f, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(netReceiver, f);
            }
        } catch (Exception e) {
            log("Gagal pantau jaringan: " + e);
        }
    }

    private void pocoSebentar(long ms) {
        sementaraSampai = Math.max(sementaraSampai, SystemClock.uptimeMillis() + ms);
        antisipasiPoco();
        refresh();
        h.removeCallbacks(refreshNow);
        h.postDelayed(refreshNow, ms + 50);
    }

    private void pasangPantauBluetoothDanSenter() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            btCb = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                    if (btAwal) { btAwal = false; return; }
                    for (AudioDeviceInfo d : added) {
                        int t = d.getType();
                        boolean bt = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                                || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
                        if (Build.VERSION.SDK_INT >= 31) {
                            bt = bt || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                                    || t == AudioDeviceInfo.TYPE_BLE_SPEAKER;
                        }
                        if (bt) {
                            log("Bluetooth audio tersambung");
                            pocoSebentar(LAMA_BLUETOOTH);
                            break;
                        }
                    }
                }
            };
            am.registerAudioDeviceCallback(btCb, h);
        } catch (Exception ignored) { }

        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            torchCb = new CameraManager.TorchCallback() {
                @Override public void onTorchModeChanged(String id, boolean on) {
                    if (on && senterNyala.isEmpty()) antisipasiPoco();
                    if (on) senterNyala.add(id); else senterNyala.remove(id);
                    refresh();
                }
            };
            cm.registerTorchCallback(torchCb, h);
        } catch (Exception ignored) { }
    }

    private boolean hotspotAktif() {
        if (apOn || tetherOn) return true;
        try {
            WifiManager wf = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            Method m = wf.getClass().getMethod("isWifiApEnabled");
            if (Boolean.TRUE.equals(m.invoke(wf))) return true;
        } catch (Throwable ignored) { }
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            while (en != null && en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName();
                boolean khusus = n.startsWith("ap") || n.startsWith("swlan")
                        || n.startsWith("softap") || n.startsWith("rndis")
                        || n.startsWith("ncm") || n.startsWith("usb");
                if (!khusus && !n.startsWith("wlan")) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (!(a instanceof Inet4Address)) continue;
                    if (khusus) return true;
                    byte[] b = a.getAddress();
                    if ((b[3] & 0xFF) == 1) return true;
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static final Pattern ANGKA = Pattern.compile(
            "(?<![\\d.,A-Za-z])(\\d+)(?![\\d.,A-Za-z%])(?!\\s*(?:[KMGTkmgt]?[Bb]\\b|%|[Gg][Hh]z))");

    private static String str(CharSequence c) { return c == null ? "" : c.toString(); }

    /** null = hotspot tidak tampil di pulau Poco; selain itu = alasan. */
    private String alasanHotspot(StatusBarNotification[] list) {
        if (!hotspotAktif()) return null;
        if (list != null) {
            for (StatusBarNotification sbn : list) {
                try {
                    Bundle ex = sbn.getNotification().extras;
                    if (ex == null) continue;
                    String pkg = sbn.getPackageName().toLowerCase();
                    String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
                    if (!pkg.contains("tether") && !title.toLowerCase().contains("hotspot")) continue;
                    String isi = str(ex.getCharSequence(Notification.EXTRA_TEXT)) + " "
                            + str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT)) + " "
                            + str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT)) + " " + title;
                    Matcher m = ANGKA.matcher(isi);
                    while (m.find()) {
                        try {
                            if (Integer.parseInt(m.group(1)) > 0) return "hotspot: " + isi.trim();
                        } catch (NumberFormatException ignored) { }
                    }
                    return null; // belum ada perangkat tersambung
                } catch (Exception ignored) { }
            }
        }
        return "hotspot (notif tidak terbaca)";
    }

    /** null = pulau Poco tidak aktif; selain itu = alasan. */
    // ===== Mode tes (hanya versi debug, dipicu lewat ADB) =====
    // adb shell am broadcast -a com.kamu.island.TES --ez abaikan_poco true
    private boolean tesAbaikanPoco = false;

    private void pasangModeTes() {
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String m = i.getStringExtra("mode_chat_poco");
                if (m != null) {
                    Pengaturan.ambil(IslandService.this).edit()
                            .putString("mode_chat_poco", m).apply();
                    log("MODE TES: chat saat Poco aktif = " + m);
                    return;
                }
                if (i.hasExtra("prioritas")) {
                    PulauPoco.prioritas = i.getIntExtra("prioritas", 2);
                    log("MODE TES: prioritas pulau = " + PulauPoco.prioritas);
                    return;
                }
                if (i.getBooleanExtra("tes_pulau", false)) {
                    String j = i.getStringExtra("judul");
                    PulauPoco.tes(IslandService.this, i.getIntExtra("varian", 1), j == null ? "Tes" : j);
                    return;
                }
                String ketuk = i.getStringExtra("ketuk");
                String mati = i.getStringExtra("app_mati");
                if (ketuk != null || mati != null) {
                    android.content.SharedPreferences p = Pengaturan.ambil(IslandService.this);
                    if (ketuk != null) p.edit().putString("ketuk", ketuk).apply();
                    if (mati != null) {
                        java.util.Set<String> ms = new java.util.HashSet<>();
                        if (!mati.isEmpty()) ms.add(mati);
                        p.edit().putStringSet("app_mati", ms).apply();
                    }
                    log("MODE TES: ketuk = " + p.getString("ketuk", "buka") + ", app_mati = "
                            + p.getStringSet("app_mati", null));
                    return;
                }
                String cek = i.getStringExtra("cek_chat");   // "paket|judul|judulPercakapan"
                if (cek != null) {
                    String[] b = cek.split("[|]", -1);
                    Bundle ex = new Bundle();
                    ex.putCharSequence(Notification.EXTRA_TITLE, b.length > 1 ? b[1] : "");
                    if (b.length > 2 && !b[2].isEmpty()) ex.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, b[2]);
                    IslandA11y a = IslandA11y.instance;
                    String[] t = a == null ? null : a.chatTerbuka();
                    log("TES cek_chat '" + cek + "': layar = " + (t == null ? "bukan app chat" : java.util.Arrays.toString(t))
                            + " -> " + (chatSedangDibuka(b[0], ex) != null ? "DISEMBUNYIKAN" : "tampil"));
                    return;
                }
                if (i.getBooleanExtra("dump_app", false)) {
                    IslandA11y a = IslandA11y.instance;
                    if (a != null) a.dumpAtasAplikasi();
                    return;
                }
                if (i.hasExtra("debug_sb")) {
                    DEBUG_SB = i.getBooleanExtra("debug_sb", false);
                    log("MODE TES: debug status bar = " + DEBUG_SB);
                    return;
                }
                if (i.getBooleanExtra("dump_jendela", false)) {
                    IslandA11y a = IslandA11y.instance;
                    if (a != null) a.dumpJendela();
                    return;
                }
                if (i.getBooleanExtra("dump_sb", false)) {
                    IslandA11y a = IslandA11y.instance;
                    if (a != null) a.dumpStatusBar();
                    return;
                }
                tesAbaikanPoco = i.getBooleanExtra("abaikan_poco", false);
                log("MODE TES: abaikan pulau Poco = " + tesAbaikanPoco);
                refresh();
            }
        };
        try {
            IntentFilter f = new IntentFilter("com.kamu.island.TES");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(r, f);
            penerimaTes = r;
        } catch (Exception ignored) { }
    }

    private String alasanPoco() {
        if (tesAbaikanPoco) return null;
        StatusBarNotification[] list;
        try {
            list = getActiveNotifications();
        } catch (Exception e) {
            list = null;
        }
        // Cara utama: baca pulau Poco langsung (aksesibilitas). Pasti benar untuk semua
        // pemicu, termasuk yang tidak kita kenal.
        // Aksesibilitas terbukti bisa membaca jendela sistem (pulau Poco atau status bar):
        // percayai hasilnya. Tebakan dari notifikasi bisa salah (mis. notifikasi hotspot
        // "2 perangkat" tapi HyperOS sedang tidak menampilkan pulaunya).
        if (IslandA11y.instance != null && (pulauPernahTerbaca || statusBarPernahTerbaca)) {
            if (!pulauA11y.isEmpty()) return "pulau Poco: " + descA11y;
            long sejak = SystemClock.uptimeMillis() - pulauHilangSejak;
            // v27.8: pulau chat KITA yang selesai pasti tidak berkedip: pil langsung tumbuh dari titik
            // kamera begitu titik pulau asli hilang (tanpa frame kosong di antaranya).
            int jeda = descA11y != null && descA11y.startsWith(getString(R.string.app_name))
                    ? JEDA_HILANG_KITA_MS : JEDA_HILANG_MS;
            if (yielded && sejak < jeda) {
                h.removeCallbacks(refreshNow);
                h.postDelayed(refreshNow, jeda - sejak + 20);
                return alasanYield;
            }
            // Pulau Poco hilang tapi pemicunya masih ada (hotspot tersambung, musik, dll.):
            // biasanya HyperOS sedang menyembunyikannya sementara (ganti aplikasi, masuk/keluar
            // game, layar berputar). Tunggu sampai 2 detik sebelum pil kita kembali.
            // Hanya saat masuk/keluar game atau layar berputar (HyperOS menyembunyikan pulaunya
            // sementara). Di luar itu, pulau hilang = selesai (HyperOS kadang tidak menampilkan
            // pulau hotspot walau masih tersambung, jangan sampai pil ikut menunggu).
            boolean masaTransisi = sesiGame || fullscreen || Boolean.TRUE.equals(miringTerakhir)
                    || SystemClock.uptimeMillis() - waktuPutar < 1500;
            String pemicu = yielded && masaTransisi && sejak < TUNGGU_PEMICU_MS
                    ? alasanCadangan(list) : null;
            // Pemicu sesaat (cas/senyap/bluetooth) selesai sendiri: pulau hilang = memang selesai.
            if (pemicu != null && !pemicu.startsWith("cas/senyap")) {
                h.removeCallbacks(refreshNow);
                h.postDelayed(refreshNow, 150);
                return alasanYield;
            }
            return null;
        }
        return alasanCadangan(list);
    }

    private static final int TUNGGU_PEMICU_MS = 2000;

    /** Tebakan pulau Poco dari keadaan HP (tanpa aksesibilitas). */
    private String alasanCadangan(StatusBarNotification[] list) {
        if (tesAbaikanPoco) return null;
        if (SystemClock.uptimeMillis() < sementaraSampai) return "cas/senyap/bluetooth";
        if (!senterNyala.isEmpty()) return "senter";
        String hs = alasanHotspot(list);
        if (hs != null) return hs;

        try {
            MediaSessionManager msm =
                    (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            for (MediaController c : msm.getActiveSessions(
                    new ComponentName(this, IslandService.class))) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    return "musik: " + c.getPackageName();
                }
            }
        } catch (Exception ignored) { }

        if (list == null) return null;
        for (StatusBarNotification sbn : list) {
            try {
                if (!sbn.isOngoing()) continue;
                Notification n = sbn.getNotification();
                String pkg = sbn.getPackageName();
                String cat = n.category;
                if (Notification.CATEGORY_CALL.equals(cat)) return "telepon: " + pkg;
                if (Notification.CATEGORY_NAVIGATION.equals(cat)) return "navigasi: " + pkg;
                if ("stopwatch".equals(cat)) return "stopwatch: " + pkg;
                if (pkg.equals("com.android.deskclock")) return "timer/stopwatch";
                if (pkg.contains("recorder")) return "perekam: " + pkg;
                if (pkg.contains("mishare")) return "transfer file";
                Bundle ex = n.extras;
                if (ex != null) {
                    for (String k : ex.keySet()) {
                        if (k.startsWith("miui.focus")) return "focus: " + pkg;
                    }
                }
            } catch (Exception ignored) { }
        }
        return null;
    }

    private void refresh() {
        if (pill == null) return;
        // Saat panel terbuka pulau Poco ikut tersembunyi; jangan ubah keadaan dulu.
        if (shadeOpen) return;
        String alasan = alasanPoco();
        boolean poco = alasan != null;
        if (poco) alasanYield = alasan;
        if (poco && !yielded) yieldToPoco();
        else if (!poco && yielded) returnFromPoco();
    }

    // =================================================================
    //  Notifikasi
    // =================================================================

    /** null = boleh tampil; selain itu = alasan ditolak. */
    private String alasanTolak(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (sbn.isOngoing()) return "notif berjalan (ongoing)";
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return "ringkasan grup";
        if ((n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) return "layanan latar";
        String cat = n.category;
        if (cat != null && (cat.equals(Notification.CATEGORY_SERVICE)
                || cat.equals(Notification.CATEGORY_PROGRESS)
                || cat.equals(Notification.CATEGORY_STATUS)
                || cat.equals(Notification.CATEGORY_SYSTEM)
                || cat.equals(Notification.CATEGORY_TRANSPORT)
                || cat.equals(Notification.CATEGORY_RECOMMENDATION))) {
            return "kategori " + cat;
        }
        try {
            Ranking r = new Ranking();
            if (getCurrentRanking().getRanking(sbn.getKey(), r)
                    && r.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) {
                return "senyap (importance " + r.getImportance() + ")";
            }
        } catch (Exception ignored) { }
        return null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try { notifMasuk(sbn); } catch (Throwable t) { DebugLog.error("onNotificationPosted", t); }
    }

    private void notifMasuk(StatusBarNotification sbn) {
        if (pill == null || sbn.getPackageName().equals(getPackageName())) return;
        // Notifikasi BARU yang memunculkan pulau Poco (musik, timer, telepon, ojol, ...):
        // pil menyusut ke kamera duluan, pulau Poco tumbuh dari sana.
        if (kunciPulau.add(sbn.getKey()) && bakalPulauPoco(sbn)) antisipasiPoco(2500);
        refresh();
        String pkg = sbn.getPackageName();
        String tolak = alasanTolak(sbn);
        if (tolak != null) { log("Notif " + pkg + " diabaikan: " + tolak); return; }
        if (shadeOpen) { log("Notif " + pkg + " diabaikan: panel terbuka"); return; }

        Notification nn = sbn.getNotification();
        Bundle ex = nn.extras;
        CharSequence title = ex == null ? null : ex.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null) { log("Notif " + pkg + " diabaikan: tanpa judul"); return; }
        // v28 Bagian 5: pengaturan per app
        catatAppTerlihat(pkg);
        if (appDimatikan(pkg)) { log("Notif " + pkg + " diabaikan: app dimatikan di pengaturan"); return; }
        String dibuka = chatSedangDibuka(sbn.getPackageName(), ex);
        if (dibuka != null) { log("Notif disembunyikan: chat sedang dibuka (" + dibuka + ")"); return; }
        if (fullscreen && !chatLayarPenuh && "normal".equals(modeGame()) && !yielded
                && peekWin == null && !peeking) {
            chatDiGame(sbn);
            return;
        }
        if (fullscreen && !chatLayarPenuh)
            log("Chat saat game disimpan (mode " + modeGame() + (yielded ? ", pulau Poco aktif" : "")
                    + "): tampil saat status bar ditarik");
        if (fullscreen && !chatLayarPenuh) {
            // Main game: simpan dulu, tampil begitu status bar ditarik.
            chatTertunda = sbn;
            log("Notif " + pkg + " disimpan (layar penuh), tampil saat status bar ditarik");
            return;
        }
        if (kirimKePulauAsli(sbn, title.toString())) return;
        tampilkanChat(sbn);
    }

    // ---------------------------------------------------------------- v28: Bagian 5 (per app)

    private long bukaTerakhir = 0;

    /**
     * Pulau chat KITA melebar jadi kartu (pengguna mengetuknya). Mode "buka" (bawaan): langsung buka
     * chatnya & tutup pulau. Mode "perluas": biarkan kartu (ketuk kartu = buka chat, bawaan HyperOS).
     */
    void pulauKitaDiperluas(Rect r) {
        try {
            String mode = Pengaturan.ambil(this).getString("ketuk", "buka");
            long now = SystemClock.uptimeMillis();
            if (now - bukaTerakhir < 1500) return;
            bukaTerakhir = now;
            log("Pulau chat diketuk (melebar " + r.toShortString() + "), mode ketuk = " + mode);
            if (!"buka".equals(mode)) return;
            PendingIntent pi = PulauPoco.ketukTerakhir;
            if (pi == null) { log("Tidak ada chat untuk dibuka"); return; }
            Bundle opt = null;
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions ao = ActivityOptions.makeBasic();
                ao.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                opt = ao.toBundle();
            }
            pi.send(this, 0, null, null, null, null, opt);
            PulauPoco.hapusChat(this);
            try { getSystemService(NotificationManager.class).cancel(PulauPoco.ID_TES); } catch (Throwable ignored) { }
            log("Chat dibuka langsung, pulau ditutup");
        } catch (Throwable t) {
            DebugLog.error("pulauKitaDiperluas", t);
        }
    }

    /** App yang pernah mengirim notif yang lolos filter (untuk daftar di layar app). */
    private void catatAppTerlihat(String pkg) {
        android.content.SharedPreferences p = Pengaturan.ambil(this);
        java.util.Set<String> s = p.getStringSet("app_terlihat", new java.util.HashSet<>());
        if (s.contains(pkg)) return;
        java.util.Set<String> baru = new java.util.HashSet<>(s);
        baru.add(pkg);
        p.edit().putStringSet("app_terlihat", baru).apply();
        log("App baru di daftar pengaturan: " + pkg);
    }

    private boolean appDimatikan(String pkg) {
        return Pengaturan.ambil(this)
                .getStringSet("app_mati", java.util.Collections.<String>emptySet()).contains(pkg);
    }

    // ---------------------------------------------------------------- v28: Bagian 4

    /**
     * Notif ini dari chat yang SEDANG dibuka di layar? Kembalikan nama chatnya, null = tidak.
     * App sama tapi nama chat tidak terbaca -> null (notif tetap tampil).
     */
    private String chatSedangDibuka(String pkgNotif, Bundle ex) {
        try {
            IslandA11y a = IslandA11y.instance;
            if (a == null) return null;
            String[] t = a.chatTerbuka();
            if (t == null || !t[0].equals(pkgNotif)) return null;
            if (t.length < 2) {
                log("Chat " + pkgNotif + " sedang dibuka tapi namanya tidak terbaca: notif tetap tampil");
                return null;
            }
            java.util.List<String> calon = new java.util.ArrayList<>();
            for (String k : new String[]{Notification.EXTRA_CONVERSATION_TITLE, Notification.EXTRA_TITLE,
                    Notification.EXTRA_SUB_TEXT}) {
                CharSequence v = ex == null ? null : ex.getCharSequence(k);
                if (v != null) calon.add(v.toString());
            }
            for (int i = 1; i < t.length; i++) {
                String chat = normal(t[i]);
                if (chat.isEmpty()) continue;
                for (String c : calon) {
                    String n = normal(c);
                    // Pribadi: "Nama". Grup WA: "Grup: Pengirim" / "Pengirim @ Grup" / judul percakapan = grup.
                    if (n.equals(chat) || n.startsWith(chat + ":") || n.endsWith("@ " + chat)
                            || n.endsWith("@" + chat)) return t[i];
                }
            }
            log("Chat terbuka di " + pkgNotif + " (" + t[1] + ") bukan pengirim notif ini: tetap tampil");
        } catch (Throwable e) {
            DebugLog.error("chatSedangDibuka", e);
        }
        return null;
    }

    /** Huruf kecil, tanpa tanda arah teks / '@' di depan / "(2 pesan)" di belakang, spasi dirapikan. */
    static String normal(String s) {
        if (s == null) return "";
        String t = s.replaceAll("[\u200E\u200F\u202A-\u202E\u2066-\u2069]", "")
                .replaceAll("\\s*\\(\\d+\\s*[^)]*\\)\\s*$", "")
                .replaceAll("\\s+", " ").trim().toLowerCase(java.util.Locale.ROOT);
        while (t.startsWith("@")) t = t.substring(1);
        return t;
    }

    // ---------------------------------------------------------------- v28: mode game (Bagian 3)

    private PilKamera pilKamera;

    /**
     * "poco" (bawaan, seperti pulau Poco asli: tak terlihat saat game, muncul bersama status bar
     * yang digeser turun; chat disimpan & tampil saat itu), "kecil" (pil kecil selalu tampil),
     * "normal" (pil kecil + chat langsung tampil 3 detik).
     */
    String modeGame() {
        return Pengaturan.ambil(this).getString("mode_game2", "poco");
    }

    /** Pil di lubang kamera saat layar penuh (posisi dari DisplayCutout, ikut rotasi). */
    private void perbaruiPilKamera() {
        try {
            if (pilKamera == null) return;
            String alasan = null;
            if (!fullscreen) alasan = "tidak layar penuh";
            else if ("poco".equals(modeGame())) alasan = "mode seperti Poco: tampil saat status bar ditarik";
            else if (shadeOpen) alasan = "panel notifikasi terbuka";
            else if (chatLayarPenuh || expanded || peeking || peekWin != null) alasan = "chat sedang tampil";
            else if (!pulauA11y.isEmpty()) alasan = "pulau Poco terlihat";
            if (alasan == null) pilKamera.munculkan("layar penuh, mode " + modeGame());
            else pilKamera.sembunyikan(alasan, !fullscreen);
        } catch (Throwable t) {
            log("Pil kamera error: " + android.util.Log.getStackTraceString(t));
        }
    }

    /** Chat masuk saat game (mode normal): tumbuh di tengah atas 3 detik, lalu kembali ke kamera. */
    private void chatDiGame(StatusBarNotification sbn) {
        log("Chat " + sbn.getPackageName() + " saat game: tampil " + (SISA_GAME_MS / 1000)
                + " detik di tengah atas");
        if (pilKamera != null) pilKamera.sembunyikan("chat masuk", false);
        chatLayarPenuh = true;
        if (anim != null) anim.cancel();
        if (turunAnim != null) turunAnim.cancel();
        turunY = 0;
        lp.width = dp(TITIK_W);
        lp.height = dp(TITIK_H);
        pill.setAlpha(1f);
        pill.setVisibility(View.VISIBLE);
        lp.alpha = 1f;
        update();
        tampilkanChat(sbn);
        h.removeCallbacks(collapse);
        h.postDelayed(collapse, SISA_GAME_MS);
    }

    // ---------------------------------------------------------------- v28: pulau ASLI Poco

    private StatusBarNotification cekSbn;
    private long cekT0;
    private String kunciChatAsli;
    private String chatAsliTerakhir;
    private long chatAsliTerakhirMs;

    /** true = chat sudah dikirim ke pulau asli Poco (pil kita tidak melebar). */
    private boolean kirimKePulauAsli(StatusBarNotification sbn, String judul) {
        try {
            String alasan = PulauPoco.alasanTidakSiap(this);
            // Pulau asli tidak tampil di dalam game (terbukti di Clash of Clans): pakai pil sendiri.
            if (alasan == null && (fullscreen || sesiGame || intipGame || getResources().getConfiguration()
                    .orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE))
                alasan = "sedang main game / layar miring";
            // Pulau asli tidak menampilkan chat di layar kunci (terukur v28.2): langsung pil sendiri.
            if (alasan == null && layarKunci) alasan = "layar kunci";
            if (alasan != null) {
                log("Pulau asli tidak dipakai (" + alasan + "): pakai pil sendiri");
                return false;
            }
            // Pulau asli baru mulai tumbuh ~0,4 detik setelah notifikasi dipasang. Pil menyusut
            // (~0,11 detik) menjelang saat itu supaya tidak ada jeda kosong di antaranya.
            // WhatsApp dkk. kadang memasang notifikasi yang sama 2x dalam ~20 ms: jangan kirim ulang.
            String kunci = sbn.getPackageName() + "|" + judul;
            long now = android.os.SystemClock.uptimeMillis();
            if (kunci.equals(chatAsliTerakhir) && now - chatAsliTerakhirMs < 1500) {
                log("Chat " + sbn.getPackageName() + " sama dengan barusan: tidak dikirim ulang");
                return true;
            }
            chatAsliTerakhir = kunci;
            chatAsliTerakhirMs = now;
            antisipasiTitik(1500);
            Bundle exs = sbn.getNotification().extras;
            CharSequence isiPesan = exs == null ? null : exs.getCharSequence(Notification.EXTRA_TEXT);
            if (!PulauPoco.kirimChat(this, sbn.getPackageName(), judul,
                    isiPesan == null ? "" : isiPesan.toString(), sbn.getNotification().contentIntent))
                return false;
            kunciChatAsli = sbn.getKey();
            cekSbn = sbn;
            cekT0 = android.os.SystemClock.uptimeMillis();
            h.removeCallbacks(cekPulauAsli);
            h.postDelayed(cekPulauAsli, 1500);
            return true;
        } catch (Throwable t) {
            log("Pulau asli error, pakai pil sendiri: " + android.util.Log.getStackTraceString(t));
            return false;
        }
    }

    /** Pil sudah jadi titik bercincin di kamera, menunggu pulau asli tumbuh dari situ. */
    private boolean titikMenunggu = false;

    /**
     * Seperti HyperOS saat isi pulau berganti: pil menyusut jadi titik bercincin di kamera dan
     * BERHENTI di situ sampai pulau asli mulai tumbuh (HyperOS butuh 0,25-0,4 detik, berubah-ubah),
     * lalu titik lebur ke dalam pulau asli. Tanpa jeda kosong dan tanpa bertindih.
     */
    private void antisipasiTitik(long batasMs) {
        if (pill == null || yielded || expanded || peeking || shadeOpen || fullscreen
                || peekWin != null || tesAbaikanPoco) return;
        if (pill.getVisibility() != View.VISIBLE || lp.alpha <= 0f) return;
        if (IslandA11y.instance == null || !pulauPernahTerbaca) return;
        antisipasi = true;
        titikMenunggu = true;
        log("Chat ke pulau asli: pil jadi titik bercincin, menunggu pulau asli tumbuh");
        hapusTutupDiam(false);
        showContent(false);
        animateTepi(1f, 0);
        animate(dp(TITIK_W), dp(TITIK_H), 1f, 150, new DecelerateInterpolator(1.5f), null);
        h.removeCallbacks(batalAntisipasi);
        h.postDelayed(batalAntisipasi, batasMs);
        // Baca pulau asli tiap frame selama menunggu (event aksesibilitas telat ~0,1 detik),
        // supaya titik kita hilang begitu pulau asli mulai tumbuh.
        h.removeCallbacks(pantauTitik);
        h.postDelayed(pantauTitik, 120);
        // Cincin titik terlihat ~0,2 detik (seperti Poco), lalu memudar: titik hitam polos tidak
        // terlihat di atas lubang kamera maupun di dalam pulau asli yang tumbuh (sama-sama hitam).
        // Aksesibilitas baru melaporkan pulau asli saat hampir penuh, jadi jangan menunggu itu.
        h.removeCallbacks(pudarCincinTitik);
        h.postDelayed(pudarCincinTitik, 300);
    }

    private final Runnable pudarCincinTitik = () -> {
        log("Cincin titik memudar (menunggu=" + titikMenunggu + ", tepi=" + (bg == null ? -1 : bg.getTepi())
                + ", lebar=" + lp.width + ", terlihat=" + (pill != null && pill.getVisibility() == View.VISIBLE) + ")");
        if (titikMenunggu) animateTepi(0f, 80);
    };

    private final Runnable pantauTitik = new Runnable() {
        @Override public void run() {
            if (!titikMenunggu || yielded) return;
            IslandA11y a = IslandA11y.instance;
            if (a == null) return;
            a.bacaPulau();
            refresh();
            if (titikMenunggu && !yielded) h.postDelayed(this, 16);
        }
    };

    /** Pulau asli ternyata tidak muncul (ditolak HyperOS)? Tampilkan lewat pil sendiri. */
    private final Runnable cekPulauAsli = new Runnable() {
        @Override public void run() {
            StatusBarNotification s = cekSbn;
            cekSbn = null;
            if (s == null) return;
            if (IslandA11y.instance == null || !pulauPernahTerbaca) {
                log("Pulau asli: tidak bisa dicek (aksesibilitas mati), dianggap tampil");
                return;
            }
            if (IslandA11y.pulauKitaMs >= cekT0) { log("Pulau asli tampil (terbaca)"); return; }
            if (IslandA11y.pulauBaruMs >= cekT0) { log("Pulau asli tampil (ada pulau Poco baru)"); return; }
            log("Pulau asli TIDAK terlihat 1,5 detik: cadangan pil sendiri");
            PulauPoco.hapusChat(IslandService.this);
            tampilkanChat(s);
        }
    };

    private final Set<String> kunciPulau = new HashSet<>();

    /** Notifikasi ini biasanya memunculkan pulau Poco? (sama dengan aturan alasanCadangan) */
    private boolean bakalPulauPoco(StatusBarNotification sbn) {
        try {
            if (!sbn.isOngoing()) return false;
            Notification n = sbn.getNotification();
            String pkg = sbn.getPackageName();
            String cat = n.category;
            if (Notification.CATEGORY_CALL.equals(cat) || Notification.CATEGORY_NAVIGATION.equals(cat)
                    || "stopwatch".equals(cat) || pkg.equals("com.android.deskclock")
                    || pkg.contains("recorder") || pkg.contains("mishare")) return true;
            Bundle ex = n.extras;
            if (ex != null) {
                String tpl = ex.getString(Notification.EXTRA_TEMPLATE);
                if (tpl != null && tpl.contains("MediaStyle")) return true;
                for (String k : ex.keySet()) if (k.startsWith("miui.focus")) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** Tampilkan chat di pil (atau di atas pulau Poco kalau sedang aktif). */
    private StatusBarNotification chatTerakhir;

    private void tampilkanChat(StatusBarNotification sbn) {
        if (pill == null) return;
        chatTerakhir = sbn;
        String pkg = sbn.getPackageName();
        Notification nn = sbn.getNotification();
        Bundle ex = nn.extras;
        CharSequence title = ex == null ? null : ex.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null) return;

        log("Notif " + pkg + " DITAMPILKAN" + (yielded ? " (di atas pulau Poco)" : ""));
        text.setText(title.toString());
        judulPeek = title.toString();
        try {
            icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));
            ikonPeek = getPackageManager().getApplicationIcon(pkg);
        } catch (Exception e) {
            icon.setImageDrawable(null);
            ikonPeek = null;
        }
        bukaIntent = nn.contentIntent;
        bukaKey = sbn.getKey();
        bukaAutoCancel = (nn.flags & Notification.FLAG_AUTO_CANCEL) != 0;

        if (yielded) {
            peekOverPoco();
            return;
        }
        if (antisipasi) { antisipasi = false; titikMenunggu = false; h.removeCallbacks(batalAntisipasi); }
        if (!expanded) {
            animateTo(true);
        } else {
            text.setAlpha(0f);
            text.animate().alpha(1f).setDuration(160).start();
        }
        h.removeCallbacks(collapse);
        // Status bar sedang diintip saat main game: tahan selama status bar terlihat.
        if (intipGame) log("Hitung mundur ditahan selama status bar terlihat");
        else h.postDelayed(collapse, DURASI_MS);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        try { notifHilang(sbn); } catch (Throwable t) { DebugLog.error("onNotificationRemoved", t); }
    }

    private void notifHilang(StatusBarNotification sbn) {
        kunciPulau.remove(sbn.getKey());
        // Chat aslinya sudah dibaca/dihapus: pulau asli kita ikut ditutup.
        if (sbn.getKey().equals(kunciChatAsli)) {
            kunciChatAsli = null;
            PulauPoco.hapusChat(this);
            log("Chat asli dihapus: pulau asli ditutup");
        }
        refresh();
    }

    // =================================================================
    //  Status untuk layar aplikasi / log
    // =================================================================

    String statusTeks() {
        return "Mode jendela        : " + (pill == null ? "TIDAK ADA" : pakaiA11y ? "aksesibilitas" : "biasa") + "\n"
                + "Detektor layar penuh: " + (pernahLihatStatusBar ? "berfungsi" : "belum terbukti") + "\n"
                + "Layar penuh         : " + fullscreen + "\n"
                + "Panel notif terbuka : " + shadeOpen + "\n"
                + "Mengalah ke Poco    : " + yielded + (yielded ? " (" + alasanYield + ")" : "") + "\n"
                + "Notif tampil        : " + expanded + " / di atas Poco: " + peeking + "\n"
                + "Baca pulau Poco     : " + (pulauPernahTerbaca ? "berfungsi" : "belum terbukti")
                + (pulauA11y.isEmpty() ? "" : " " + pulauA11y.toShortString()) + "\n"
                + "Geser anti burn-in  : x " + geserX + ", y " + geserY + " px\n"
                + "Chat saat Poco aktif: " + modeChatPoco() + "\n"
                + "Gelembung Poco lain : " + gelembungPoco.size() + "\n";
    }
}
