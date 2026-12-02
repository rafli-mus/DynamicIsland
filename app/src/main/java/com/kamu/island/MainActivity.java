package com.kamu.island;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * v28.2: layar aplikasi bertema gelap (permintaan pengguna: "baguskan biar enak dilihat").
 * Isinya sama seperti sebelumnya, dikelompokkan dalam kartu; bagian teknis di "Untuk pengembang".
 */
public class MainActivity extends Activity {
    static final String VERSI = "28.2";

    // Warna
    private static final int LATAR = 0xFF0B0B0F;
    private static final int KARTU = 0xFF17171D;
    private static final int GARIS = 0xFF26262E;
    private static final int TEKS = 0xFFF2F2F5;
    private static final int TEKS2 = 0xFF9A9AA6;
    private static final int AKSEN = 0xFF5B8CFF;
    private static final int HIJAU = 0xFF34C759;
    private static final int MERAH = 0xFFFF5A5F;
    private static final int KUNING = 0xFFFFB340;

    private TextView status, log;
    private LinearLayout isiDev;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            perbarui();
            h.postDelayed(this, 700);
        }
    };

    /** Baris izin/ketahanan: status diperbarui tiap 0,7 detik. */
    private static final class BarisStatus {
        TextView ikon, sub;
    }
    private BarisStatus bIzinAtas, bIzinNotif, bA11y, bAutostart, bBaterai, bPulih;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        Penjaga.mulai(this, "layar app");
        Window w = getWindow();
        w.setStatusBarColor(LATAR);
        w.setNavigationBarColor(LATAR);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(28), dp(16), dp(32));
        l.setBackgroundColor(LATAR);

        // ===== Kepala: pratinjau pil + judul =====
        l.addView(pratinjau());
        TextView judul = teks("Dynamic Island", 28, TEKS, true);
        judul.setGravity(Gravity.CENTER_HORIZONTAL);
        judul.setPadding(0, dp(18), 0, 0);
        l.addView(judul);
        TextView sub = teks("untuk Poco F7 · HyperOS 3 · versi " + VERSI, 13, TEKS2, false);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        sub.setPadding(0, dp(4), 0, dp(8));
        l.addView(sub);

        // ===== Izin & ketahanan =====
        LinearLayout kIzin = kartu(l, "Izin & ketahanan",
                "Semua harus hijau supaya pil selalu tampil. Ketuk baris yang merah.");
        bIzinAtas = baris(kIzin, "Tampil di atas aplikasi", () -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        bIzinNotif = baris(kIzin, "Akses notifikasi", () -> startActivity(new Intent(
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        bA11y = baris(kIzin, "Aksesibilitas", () -> {
            if (Penjaga.a11yDiizinkan(this) && !Penjaga.a11yBerjalan()
                    && Penjaga.pulihkanA11y(this, "tombol Perbaiki")) return;
            startActivity(Penjaga.intentA11y(this));
        });
        bAutostart = baris(kIzin, "Autostart", () -> startActivity(Penjaga.intentAutostart(this)));
        bBaterai = baris(kIzin, "Baterai tanpa batasan", () -> startActivity(Penjaga.intentBaterai(this)));
        bPulih = baris(kIzin, "Pulih otomatis", null);
        TextView catatan = teks("Izin abu-abu? Info aplikasi › titik tiga › Izinkan setelan terbatas.",
                12, TEKS2, false);
        catatan.setPadding(0, dp(8), 0, 0);
        kIzin.addView(catatan);

        // ===== Chat =====
        final SharedPreferences pref = Pengaturan.ambil(this);
        LinearLayout kChat = kartu(l, "Chat", null);
        sakelar(kChat, "Tampil di pulau asli Poco",
                "Kalau pulau asli tidak muncul, pil sendiri yang dipakai",
                pref.getBoolean("pulau_asli", true), on -> {
                    pref.edit().putBoolean("pulau_asli", on).apply();
                    DebugLog.add("Pengaturan: pulau asli " + (on ? "DIPAKAI" : "dimatikan"));
                });
        subjudul(kChat, "Saat pulau chat diketuk");
        pilihan(kChat, new String[][]{{"buka", "Langsung buka chat (seperti Poco)"},
                {"perluas", "Perluas dulu jadi kartu notifikasi"}},
                pref.getString("ketuk", "buka"), m -> {
                    pref.edit().putString("ketuk", m).apply();
                    DebugLog.add("Pengaturan: ketuk pulau = " + m);
                });
        subjudul(kChat, "Chat masuk saat pulau Poco aktif");
        pilihan(kChat, new String[][]{{"kamera", "Mengecil ke kamera, lalu tampil chat"},
                {"gelembung", "Gelembung di samping pulau Poco"}},
                pref.getString("mode_chat_poco", "kamera"),
                m -> pref.edit().putString("mode_chat_poco", m).apply());

        // ===== App yang ditampilkan =====
        LinearLayout kApp = kartu(l, "App yang ditampilkan", "Matikan app yang tidak ingin muncul di pulau.");
        java.util.Set<String> terlihat = new java.util.TreeSet<>(pref.getStringSet("app_terlihat",
                java.util.Collections.<String>emptySet()));
        String[] appChat = {"com.whatsapp", "com.whatsapp.w4b", "com.instagram.android",
                "org.telegram.messenger", "com.facebook.orca"};
        for (String c : appChat) {
            try { getPackageManager().getPackageInfo(c, 0); terlihat.add(c); } catch (Exception ignored) { }
        }
        if (terlihat.isEmpty()) kApp.addView(teks("App muncul di sini setelah mengirim notifikasi.", 14, TEKS2, false));
        // Urutkan berdasarkan nama app (bukan nama paket).
        java.util.List<String[]> daftar = new java.util.ArrayList<>();
        for (String pkgApp : terlihat) {
            String label = pkgApp;
            try {
                label = getPackageManager().getApplicationLabel(
                        getPackageManager().getApplicationInfo(pkgApp, 0)).toString();
            } catch (Exception ignored) { }
            daftar.add(new String[]{label, pkgApp});
        }
        java.util.Collections.sort(daftar, (x, y) -> x[0].compareToIgnoreCase(y[0]));
        for (String[] item : daftar) {
            final String pkgApp = item[1];
            String label = item[0];
            android.graphics.drawable.Drawable ikon = null;
            try { ikon = getPackageManager().getApplicationIcon(pkgApp); } catch (Exception ignored) { }
            boolean nyala = !pref.getStringSet("app_mati", java.util.Collections.<String>emptySet()).contains(pkgApp);
            Switch sw = sakelar(kApp, label, null, nyala, on -> {
                java.util.Set<String> mati = new java.util.HashSet<>(pref.getStringSet("app_mati",
                        java.util.Collections.<String>emptySet()));
                if (on) mati.remove(pkgApp); else mati.add(pkgApp);
                pref.edit().putStringSet("app_mati", mati).apply();
                DebugLog.add("Pengaturan: " + pkgApp + (on ? " DITAMPILKAN" : " dimatikan"));
            });
            if (ikon != null) {
                ikon.setBounds(0, 0, dp(28), dp(28));
                sw.setCompoundDrawablesRelative(ikon, null, null, null);
                sw.setCompoundDrawablePadding(dp(12));
            }
        }
        subjudul(kApp, "Tanpa pop-up dari atas");
        TextView infoPopup = teks("Supaya hanya pulau yang muncul, matikan \"Notifikasi mengambang\" di setelan app chat.",
                13, TEKS2, false);
        infoPopup.setPadding(0, 0, 0, dp(4));
        kApp.addView(infoPopup);
        String[][] namaChat = {{"com.whatsapp", "WhatsApp"}, {"com.whatsapp.w4b", "WA Business"},
                {"com.instagram.android", "Instagram"}, {"org.telegram.messenger", "Telegram"},
                {"com.facebook.orca", "Messenger"}};
        for (String[] a : namaChat) {
            try { getPackageManager().getPackageInfo(a[0], 0); } catch (Exception e) { continue; }
            barisTautan(kApp, "Pop-up " + a[1], () -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, a[0]));
                } catch (Exception e) {
                    DebugLog.add("Gagal buka setelan notif " + a[0] + ": " + e);
                }
            });
        }

        // ===== Game =====
        LinearLayout kGame = kartu(l, "Saat main game", "Game, video, atau aplikasi layar penuh lainnya.");
        pilihan(kGame, new String[][]{{"poco", "Seperti Poco (muncul saat status bar digeser turun)"},
                {"kecil", "Pil kecil selalu tampil"},
                {"normal", "Pil kecil + chat langsung tampil 3 detik"}},
                pref.getString("mode_game2", "poco"), m -> {
                    pref.edit().putString("mode_game2", m).apply();
                    DebugLog.add("Pengaturan: saat main game = " + m);
                });

        // ===== Pengembang (tersembunyi) =====
        final LinearLayout kDev = kartu(l, null, null);
        final TextView kepalaDev = teks("Untuk pengembang  ›", 16, TEKS, true);
        kepalaDev.setPadding(0, dp(4), 0, dp(4));
        kDev.addView(kepalaDev);
        isiDev = new LinearLayout(this);
        isiDev.setOrientation(LinearLayout.VERTICAL);
        isiDev.setVisibility(View.GONE);
        kDev.addView(isiDev);
        kepalaDev.setOnClickListener(v -> {
            boolean buka = isiDev.getVisibility() != View.VISIBLE;
            isiDev.setVisibility(buka ? View.VISIBLE : View.GONE);
            kepalaDev.setText(buka ? "Untuk pengembang  ⌄" : "Untuk pengembang  ›");
        });
        tombol(isiDev, "Bagikan log (kirim ke Claude)", true, () -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, statusTeks() + "\n----- LOG -----\n" + DebugLog.all());
            startActivity(Intent.createChooser(i, "Bagikan log"));
        });
        tombol(isiDev, "Izinkan notifikasi app", false, () -> {
            if (PulauPoco.perluMintaIzinNotif() && checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                bukaSetelan = true;
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else {
                startActivity(PulauPoco.intentSetelan(this));
            }
        });
        tombol(isiDev, "Setelan notifikasi app (nyalakan 'unggulan')", false,
                () -> startActivity(PulauPoco.intentSetelan(this)));
        tombol(isiDev, "Tes pulau Poco", false, () -> PulauPoco.tes(this));
        tombol(isiDev, "Hapus pulau uji", false, () -> PulauPoco.hapusTes(this));
        tombol(isiDev, "Hapus log", false, DebugLog::clear);
        status = teks("", 11, TEKS2, false);
        status.setTypeface(Typeface.MONOSPACE);
        status.setPadding(0, dp(12), 0, dp(8));
        isiDev.addView(status);
        log = teks("", 10, TEKS2, false);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextIsSelectable(true);
        isiDev.addView(log);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(LATAR);
        sv.setFillViewport(true);
        sv.addView(l);
        setContentView(sv);
    }

    // ================================================================ komponen

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private TextView teks(String t, float sp, int warna, boolean tebal) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(warna);
        v.setTypeface(Typeface.create(tebal ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return v;
    }

    private GradientDrawable bentuk(int warna, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(warna);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private RippleDrawable riak(int warna, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), bentuk(warna, radius),
                bentuk(Color.WHITE, radius));
    }

    /** Kartu bersudut membulat dengan judul & keterangan (opsional). Mengembalikan isinya. */
    private LinearLayout kartu(LinearLayout induk, String judul, String ket) {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setBackground(bentuk(KARTU, 22));
        k.setPadding(dp(18), dp(16), dp(18), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        induk.addView(k, lp);
        if (judul != null) k.addView(teks(judul, 17, TEKS, true));
        if (ket != null) {
            TextView t = teks(ket, 13, TEKS2, false);
            t.setPadding(0, dp(3), 0, dp(6));
            k.addView(t);
        }
        return k;
    }

    private void subjudul(LinearLayout k, String t) {
        View garis = new View(this);
        garis.setBackgroundColor(GARIS);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        gp.topMargin = dp(12);
        gp.bottomMargin = dp(10);
        k.addView(garis, gp);
        TextView v = teks(t.toUpperCase(java.util.Locale.ROOT), 11, TEKS2, true);
        v.setLetterSpacing(0.08f);
        v.setPadding(0, 0, 0, dp(2));
        k.addView(v);
    }

    /** Baris status dengan tanda ✓ / ✕ di kanan; bisa diketuk. */
    private BarisStatus baris(LinearLayout k, String judul, Runnable aksi) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(4), dp(10), dp(4), dp(10));
        r.setMinimumHeight(dp(52));
        if (aksi != null) {
            r.setBackground(riak(KARTU, 12));
            r.setOnClickListener(v -> aksi.run());
        }
        LinearLayout kiri = new LinearLayout(this);
        kiri.setOrientation(LinearLayout.VERTICAL);
        kiri.addView(teks(judul, 15, TEKS, false));
        BarisStatus b = new BarisStatus();
        b.sub = teks("", 12, TEKS2, false);
        b.sub.setSingleLine(true);
        b.sub.setEllipsize(TextUtils.TruncateAt.END);
        kiri.addView(b.sub);
        r.addView(kiri, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        b.ikon = teks("", 13, Color.WHITE, true);
        b.ikon.setGravity(Gravity.CENTER);
        b.ikon.setPadding(dp(10), dp(3), dp(10), dp(3));
        r.addView(b.ikon);
        k.addView(r);
        return b;
    }

    private void setBaris(BarisStatus b, int keadaan, String sub) {
        // keadaan: 1 = baik, 0 = peringatan, -1 = belum
        int warna = keadaan > 0 ? HIJAU : keadaan == 0 ? KUNING : MERAH;
        b.ikon.setText(keadaan > 0 ? "✓" : keadaan == 0 ? "!" : "✕");
        b.ikon.setBackground(bentuk((warna & 0x00FFFFFF) | 0x33000000, 12));
        b.ikon.setTextColor(warna);
        b.sub.setText(sub);
    }

    private void barisTautan(LinearLayout k, String judul, Runnable aksi) {
        TextView v = teks(judul + "  ›", 15, AKSEN, false);
        v.setPadding(dp(4), dp(10), dp(4), dp(10));
        v.setBackground(riak(KARTU, 12));
        v.setOnClickListener(x -> aksi.run());
        k.addView(v);
    }

    interface Saat<T> { void ubah(T nilai); }

    private Switch sakelar(LinearLayout k, String judul, String ket, boolean nyala, Saat<Boolean> cb) {
        Switch sw = new Switch(this);
        sw.setText(ket == null ? judul : judul + "\n" + ket);
        sw.setTextColor(TEKS);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        if (ket != null) {
            android.text.SpannableString ss = new android.text.SpannableString(judul + "\n" + ket);
            ss.setSpan(new android.text.style.ForegroundColorSpan(TEKS2), judul.length() + 1, ss.length(), 0);
            ss.setSpan(new android.text.style.AbsoluteSizeSpan(12, true), judul.length() + 1, ss.length(), 0);
            sw.setText(ss);
        }
        sw.setChecked(nyala);
        sw.setPadding(dp(4), dp(10), dp(4), dp(10));
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(st, new int[]{Color.WHITE, 0xFFBDBDC6}));
        sw.setTrackTintList(new ColorStateList(st, new int[]{AKSEN, 0xFF3A3A44}));
        sw.setOnCheckedChangeListener((CompoundButton b, boolean on) -> cb.ubah(on));
        k.addView(sw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return sw;
    }

    private void pilihan(LinearLayout k, String[][] opsi, String sekarang, Saat<String> cb) {
        RadioGroup rg = new RadioGroup(this);
        int[][] st = {{android.R.attr.state_checked}, {}};
        for (int i = 0; i < opsi.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(opsi[i][1]);
            rb.setTextColor(TEKS);
            rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            rb.setButtonTintList(new ColorStateList(st, new int[]{AKSEN, 0xFF6A6A76}));
            rb.setPadding(dp(8), dp(8), 0, dp(8));
            rb.setId(View.generateViewId());
            rb.setTag(opsi[i][0]);
            rg.addView(rb);
            if (opsi[i][0].equals(sekarang)) rg.check(rb.getId());
        }
        rg.setOnCheckedChangeListener((g, id) -> {
            View v = g.findViewById(id);
            if (v != null) cb.ubah((String) v.getTag());
        });
        k.addView(rg);
    }

    private void tombol(LinearLayout k, String t, boolean utama, Runnable r) {
        TextView b = teks(t, 15, utama ? Color.WHITE : TEKS, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setBackground(riak(utama ? AKSEN : 0xFF24242C, 14));
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        k.addView(b, lp);
    }

    /** Pratinjau: "layar HP" kecil dengan pil yang bergantian kecil <-> melebar seperti aslinya. */
    private View pratinjau() {
        FrameLayout layar = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF262A38, 0xFF101015});
        g.setCornerRadius(dp(26));
        layar.setBackground(g);
        layar.setClipToOutline(true);

        final LinearLayout pil = new LinearLayout(this);
        pil.setOrientation(LinearLayout.HORIZONTAL);
        pil.setGravity(Gravity.CENTER_VERTICAL);
        pil.setBackground(new IslandDrawable(dp(0.6f), dp(0.6f)));
        pil.setPadding(dp(9), 0, dp(12), 0);
        final ImageView ikon = new ImageView(this);
        GembokDrawable gembok = new GembokDrawable();
        gembok.setBuka(1f);
        ikon.setImageDrawable(gembok);
        pil.addView(ikon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        final TextView judul = teks("Terbuka", 13, Color.WHITE, true);
        judul.setGravity(Gravity.END);
        judul.setSingleLine(true);
        pil.addView(judul, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(100), dp(32),
                Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        pp.topMargin = dp(14);
        layar.addView(pil, pp);
        ikon.setAlpha(0f);
        judul.setAlpha(0f);

        // Jam & ikon status bar tiruan
        TextView jam = teks("9:41", 12, Color.WHITE, true);
        FrameLayout.LayoutParams jp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.TOP);
        jp.leftMargin = dp(22);
        jp.topMargin = dp(20);
        layar.addView(jam, jp);
        TextView bat = teks("▮▮▮", 9, Color.WHITE, false);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.TOP);
        bp.rightMargin = dp(22);
        bp.topMargin = dp(22);
        layar.addView(bat, bp);

        // Animasi: susut ke titik kamera -> tumbuh pegas ke lebar baru (seperti HyperOS).
        final boolean[] lebar = {false};
        final Runnable[] siklus = new Runnable[1];
        siklus[0] = () -> {
            if (isFinishing()) return;
            lebar[0] = !lebar[0];
            final int w0 = pp.width;
            ikon.animate().alpha(0f).setDuration(60).start();
            judul.animate().alpha(0f).setDuration(60).start();
            ValueAnimator susut = ValueAnimator.ofFloat(0f, 1f);
            susut.setDuration(230);
            susut.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
            susut.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                pp.width = (int) (w0 + (dp(22) - w0) * t);
                pp.height = (int) (dp(32) + (dp(22) - dp(32)) * t);
                pp.topMargin = dp(14) + (dp(32) - pp.height) / 2;
                pil.setLayoutParams(pp);
            });
            susut.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    final int target = lebar[0] ? dp(210) : dp(100);
                    ValueAnimator tumbuh = ValueAnimator.ofFloat(0f, 1f);
                    tumbuh.setDuration(600);
                    tumbuh.setStartDelay(70);
                    tumbuh.setInterpolator(t -> {
                        // Pegas teredam (redaman 0,7) seperti pulau Poco
                        double z = 0.7, wn = 16.3, wd = wn * Math.sqrt(1 - z * z), x = t * 0.6;
                        return (float) (1 - Math.exp(-z * wn * x)
                                * (Math.cos(wd * x) + (z * wn / wd) * Math.sin(wd * x)));
                    });
                    tumbuh.addUpdateListener(v -> {
                        float t = (float) v.getAnimatedValue();
                        pp.width = (int) (dp(22) + (target - dp(22)) * t);
                        pp.height = (int) (dp(22) + (dp(32) - dp(22)) * Math.min(1f, t));
                        pp.topMargin = dp(14) + (dp(32) - pp.height) / 2;
                        pil.setLayoutParams(pp);
                    });
                    tumbuh.start();
                    if (lebar[0]) {
                        h.postDelayed(() -> {
                            ikon.animate().alpha(1f).setDuration(160).start();
                            judul.animate().alpha(1f).setDuration(160).start();
                        }, 290);
                    }
                    h.postDelayed(siklus[0], lebar[0] ? 3200 : 2200);
                }
            });
            susut.start();
        };
        h.postDelayed(siklus[0], 900);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(118));
        layar.setLayoutParams(lp);
        return layar;
    }

    // ================================================================ status

    private String statusTeks() {
        IslandService s = IslandService.instance;
        String st = "Versi " + VERSI + "\n"
                + "Izin tampil di atas : " + (Settings.canDrawOverlays(this) ? "YA" : "BELUM") + "\n"
                + "Akses notifikasi    : " + (s != null ? "AKTIF" : "BELUM / mati") + "\n"
                + Penjaga.statusTeks(this)
                + "Island jalan lewat  : " + (IslandA11y.instance != null ? "Aksesibilitas (tanpa notifikasi)"
                        : s != null ? "jendela biasa (ada notifikasi sistem)" : "-") + "\n"
                + PulauPoco.statusTeks(this);
        if (s != null) st += s.statusTeks();
        return st;
    }

    private void perbarui() {
        boolean atas = Settings.canDrawOverlays(this);
        setBaris(bIzinAtas, atas ? 1 : -1, atas ? "Diizinkan" : "Ketuk untuk mengizinkan");
        boolean notif = IslandService.instance != null;
        setBaris(bIzinNotif, notif ? 1 : -1, notif ? "Aktif" : "Ketuk untuk mengizinkan");
        boolean a11yOk = Penjaga.a11yBerjalan();
        setBaris(bA11y, a11yOk ? 1 : -1, Penjaga.statusA11y(this));
        Boolean as = Penjaga.autostart(this);
        setBaris(bAutostart, as == null ? 0 : as ? 1 : -1,
                as == null ? "Tidak terbaca" : as ? "Menyala" : "Ketuk lalu nyalakan Dynamic Island");
        boolean bat = Penjaga.bebasBaterai(this);
        setBaris(bBaterai, bat ? 1 : -1, bat ? "Tidak ada batasan" : "Ketuk lalu pilih \"Tidak ada batasan\"");
        boolean pulih = Penjaga.bisaPulihkanSendiri(this);
        setBaris(bPulih, pulih ? 1 : 0, pulih ? "Siap" : "Perlu izin lewat ADB (sekali)");
        if (isiDev.getVisibility() == View.VISIBLE) {
            status.setText(statusTeks());
            log.setText(DebugLog.all());
        }
    }

    @Override protected void onResume() {
        super.onResume();
        bukaSetelan = false;
        h.post(tick);
        // v28: membuka app = memperbaiki island yang mati (aksesibilitas Crashed / layanan notifikasi lepas).
        try {
            Penjaga.pulihkanA11y(this, "layar app dibuka");
            Penjaga.sambungUlangNotif(this, "layar app dibuka");
        } catch (Throwable t) {
            DebugLog.error("onResume pemulihan", t);
        }
    }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    /** true = kita sendiri yang membuka layar lain (setelan izin, bagikan log): jangan tutup kartu. */
    private boolean bukaSetelan = false;

    @Override public void startActivity(Intent intent) { bukaSetelan = true; super.startActivity(intent); }

    @Override public void startActivity(Intent intent, Bundle options) {
        bukaSetelan = true;
        super.startActivity(intent, options);
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] r) { bukaSetelan = false; }

    @Override protected void onStop() {
        super.onStop();
        // v28: app tidak tinggal di recent apps, supaya tidak bisa "dihapus" (yang mematikan proses
        // dan membuat aksesibilitas "Tidak berfungsi"). Pil tetap jalan di layanan.
        if (!bukaSetelan && !isChangingConfigurations()) {
            DebugLog.add("Layar app ditinggalkan: kartu recent ditutup");
            finishAndRemoveTask();
        }
    }
}
