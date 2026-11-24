package com.kamu.island;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView status, log, statusJaga;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            perbarui();
            h.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        Penjaga.mulai(this, "layar app");
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(40, 60, 40, 40);

        TextView info = new TextView(this);
        info.setText("Tekan tombol 1, 2, lalu 3.\n"
                + "Kalau izin abu-abu: Info aplikasi > titik tiga > Allow restricted settings.\n"
                + "Tombol 3 (Aksesibilitas) disarankan: pil hitam pekat, di atas status bar, "
                + "dan ikut animasi saat panel notifikasi ditarik.");
        info.setPadding(0, 0, 0, 24);
        l.addView(info);

        l.addView(tombol("1. Izin tampil di atas aplikasi", () -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())))));
        l.addView(tombol("2. Izin akses notifikasi", () -> startActivity(new Intent(
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));
        l.addView(tombol("3. Aksesibilitas (disarankan)", () -> startActivity(new Intent(
                Settings.ACTION_ACCESSIBILITY_SETTINGS))));

        // v28 Bagian 2: supaya tidak mati
        TextView judulJaga = new TextView(this);
        judulJaga.setText("Supaya tidak mati:");
        judulJaga.setTypeface(Typeface.DEFAULT_BOLD);
        judulJaga.setPadding(0, 24, 0, 4);
        l.addView(judulJaga);
        statusJaga = new TextView(this);
        statusJaga.setPadding(0, 0, 0, 8);
        l.addView(statusJaga);
        l.addView(tombol("Perbaiki aksesibilitas", () -> {
            if (Penjaga.a11yDiizinkan(this) && !Penjaga.a11yBerjalan()
                    && Penjaga.pulihkanA11y(this, "tombol Perbaiki")) return;
            startActivity(Penjaga.intentA11y(this));
        }));
        l.addView(tombol("Autostart: nyalakan untuk Dynamic Island",
                () -> startActivity(Penjaga.intentAutostart(this))));
        l.addView(tombol("Baterai: pilih \"Tidak ada batasan\"",
                () -> startActivity(Penjaga.intentBaterai(this))));

        // v27.1 (A1): uji kirim ke pulau ASLI Poco
        TextView judulPoco = new TextView(this);
        judulPoco.setText("Pulau Poco asli (uji A1):");
        judulPoco.setTypeface(Typeface.DEFAULT_BOLD);
        judulPoco.setPadding(0, 24, 0, 4);
        l.addView(judulPoco);
        l.addView(tombol("A. Izinkan notifikasi app", () -> {
            if (PulauPoco.perluMintaIzinNotif() && checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                bukaSetelan = true;
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else {
                startActivity(PulauPoco.intentSetelan(this));
            }
        }));
        l.addView(tombol("B. Setelan notifikasi app (nyalakan 'unggulan')",
                () -> startActivity(PulauPoco.intentSetelan(this))));
        l.addView(tombol("C. Tes pulau Poco", () -> PulauPoco.tes(this)));
        final android.content.SharedPreferences prefAsli = getSharedPreferences("pengaturan", MODE_PRIVATE);
        android.widget.CheckBox cbAsli = new android.widget.CheckBox(this);
        cbAsli.setText("Chat tampil di pulau ASLI Poco (kalau gagal, pakai pil sendiri)");
        cbAsli.setChecked(prefAsli.getBoolean("pulau_asli", true));
        cbAsli.setOnCheckedChangeListener((b, on) -> {
            prefAsli.edit().putBoolean("pulau_asli", on).apply();
            DebugLog.add("Pengaturan: pulau asli " + (on ? "DIPAKAI" : "dimatikan"));
        });
        l.addView(cbAsli);
        TextView infoPopup = new TextView(this);
        infoPopup.setText("Supaya hanya pulau yang muncul (tanpa pop-up dari atas): buka setelan app chat, "
                + "lalu matikan \"Notifikasi mengambang\".");
        infoPopup.setPadding(0, 8, 0, 4);
        l.addView(infoPopup);
        String[][] appChat = {{"com.whatsapp", "WhatsApp"}, {"com.whatsapp.w4b", "WA Business"},
                {"com.instagram.android", "Instagram"}, {"org.telegram.messenger", "Telegram"},
                {"com.facebook.orca", "Messenger"}};
        for (String[] a : appChat) {
            try { getPackageManager().getPackageInfo(a[0], 0); } catch (Exception e) { continue; }
            l.addView(tombol("Pop-up " + a[1] + ": buka setelan notifikasinya", () -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, a[0]));
                } catch (Exception e) {
                    DebugLog.add("Gagal buka setelan notif " + a[0] + ": " + e);
                }
            }));
        }
        l.addView(tombol("Hapus pulau uji", () -> PulauPoco.hapusTes(this)));

        // v28 Bagian 5: ketuk pulau & app yang ditampilkan
        TextView judulKetuk = new TextView(this);
        judulKetuk.setText("Saat pulau chat diketuk:");
        judulKetuk.setTypeface(Typeface.DEFAULT_BOLD);
        judulKetuk.setPadding(0, 24, 0, 4);
        l.addView(judulKetuk);
        final android.content.SharedPreferences prefKetuk = getSharedPreferences("pengaturan", MODE_PRIVATE);
        android.widget.RadioGroup rgKetuk = new android.widget.RadioGroup(this);
        android.widget.RadioButton rBuka = new android.widget.RadioButton(this);
        rBuka.setText("Langsung buka chat (seperti Poco)");
        rBuka.setId(201);
        android.widget.RadioButton rPerluas = new android.widget.RadioButton(this);
        rPerluas.setText("Perluas dulu (kartu notifikasi)");
        rPerluas.setId(202);
        rgKetuk.addView(rBuka);
        rgKetuk.addView(rPerluas);
        rgKetuk.check("perluas".equals(prefKetuk.getString("ketuk", "buka")) ? 202 : 201);
        rgKetuk.setOnCheckedChangeListener((g, id) -> {
            String m = id == 202 ? "perluas" : "buka";
            prefKetuk.edit().putString("ketuk", m).apply();
            DebugLog.add("Pengaturan: ketuk pulau = " + m);
        });
        l.addView(rgKetuk);

        TextView judulApp = new TextView(this);
        judulApp.setText("App yang ditampilkan di pulau:");
        judulApp.setTypeface(Typeface.DEFAULT_BOLD);
        judulApp.setPadding(0, 24, 0, 4);
        l.addView(judulApp);
        java.util.Set<String> terlihat = new java.util.TreeSet<>(prefKetuk.getStringSet("app_terlihat",
                java.util.Collections.<String>emptySet()));
        for (String c : new String[]{"com.whatsapp", "com.whatsapp.w4b", "com.instagram.android",
                "org.telegram.messenger", "com.facebook.orca"}) {
            try { getPackageManager().getPackageInfo(c, 0); terlihat.add(c); } catch (Exception ignored) { }
        }
        if (terlihat.isEmpty()) {
            TextView kosong = new TextView(this);
            kosong.setText("(app muncul di sini setelah mengirim notifikasi)");
            l.addView(kosong);
        }
        for (final String pkgApp : terlihat) {
            android.widget.CheckBox cb = new android.widget.CheckBox(this);
            String label = pkgApp;
            try {
                label = getPackageManager().getApplicationLabel(
                        getPackageManager().getApplicationInfo(pkgApp, 0)).toString();
            } catch (Exception ignored) { }
            cb.setText(label);
            cb.setChecked(!prefKetuk.getStringSet("app_mati", java.util.Collections.<String>emptySet())
                    .contains(pkgApp));
            cb.setOnCheckedChangeListener((b, on) -> {
                java.util.Set<String> mati = new java.util.HashSet<>(prefKetuk.getStringSet("app_mati",
                        java.util.Collections.<String>emptySet()));
                if (on) mati.remove(pkgApp); else mati.add(pkgApp);
                prefKetuk.edit().putStringSet("app_mati", mati).apply();
                DebugLog.add("Pengaturan: " + pkgApp + (on ? " DITAMPILKAN" : " dimatikan"));
            });
            l.addView(cb);
        }

        // v28 Bagian 3: perilaku saat main game / layar penuh
        TextView judulGame = new TextView(this);
        judulGame.setText("Saat main game (layar penuh):");
        judulGame.setTypeface(Typeface.DEFAULT_BOLD);
        judulGame.setPadding(0, 24, 0, 4);
        l.addView(judulGame);
        final android.content.SharedPreferences prefGame = getSharedPreferences("pengaturan", MODE_PRIVATE);
        android.widget.RadioGroup rgGame = new android.widget.RadioGroup(this);
        String[][] pilihanGame = {{"poco", "Seperti Poco (muncul saat status bar digeser turun)"},
                {"kecil", "Pil kecil selalu tampil"},
                {"normal", "Pil kecil + chat langsung tampil 3 detik"}};
        String modeSekarang = prefGame.getString("mode_game2", "poco");
        for (int i = 0; i < pilihanGame.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(pilihanGame[i][1]);
            rb.setId(100 + i);
            rgGame.addView(rb);
            if (pilihanGame[i][0].equals(modeSekarang)) rgGame.check(100 + i);
        }
        rgGame.setOnCheckedChangeListener((g, id) -> {
            String m = pilihanGame[id - 100][0];
            prefGame.edit().putString("mode_game2", m).apply();
            DebugLog.add("Pengaturan: saat main game = " + m);
        });
        l.addView(rgGame);

        // Pengaturan: cara chat tampil saat pulau Poco aktif
        TextView judulMode = new TextView(this);
        judulMode.setText("Chat masuk saat pulau Poco aktif:");
        judulMode.setPadding(0, 24, 0, 4);
        l.addView(judulMode);
        final android.content.SharedPreferences pref = getSharedPreferences("pengaturan", MODE_PRIVATE);
        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        android.widget.RadioButton rKamera = new android.widget.RadioButton(this);
        rKamera.setText("Mengecil ke kamera, lalu tampil chat (utama)");
        rKamera.setId(1);
        android.widget.RadioButton rGelembung = new android.widget.RadioButton(this);
        rGelembung.setText("Gelembung di samping pulau Poco");
        rGelembung.setId(2);
        rg.addView(rKamera);
        rg.addView(rGelembung);
        rg.check("gelembung".equals(pref.getString("mode_chat_poco", "kamera")) ? 2 : 1);
        rg.setOnCheckedChangeListener((g, id) -> pref.edit()
                .putString("mode_chat_poco", id == 2 ? "gelembung" : "kamera").apply());
        l.addView(rg);

        status = new TextView(this);
        status.setPadding(0, 24, 0, 16);
        status.setTypeface(Typeface.MONOSPACE);
        status.setTextSize(12);
        l.addView(status);

        l.addView(tombol("Bagikan log (kirim ke Claude)", () -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, statusTeks() + "\n----- LOG -----\n" + DebugLog.all());
            startActivity(Intent.createChooser(i, "Bagikan log"));
        }));
        l.addView(tombol("Hapus log", DebugLog::clear));

        log = new TextView(this);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextSize(10);
        log.setTextIsSelectable(true);
        l.addView(log);

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        setContentView(sv);
    }

    private Button tombol(String t, Runnable r) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    private String statusTeks() {
        IslandService s = IslandService.instance;
        String st = "Versi 27.11 (pengaturan per app)\n"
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
        status.setText(statusTeks());
        Boolean as = Penjaga.autostart(this);
        boolean a11yOk = Penjaga.a11yBerjalan();
        statusJaga.setText((a11yOk ? "\u2705 " : "\u274C ") + "Aksesibilitas: " + Penjaga.statusA11y(this) + "\n"
                + (Boolean.TRUE.equals(as) ? "\u2705 " : "\u274C ") + "Autostart: "
                + (as == null ? "tidak terbaca" : as ? "sudah" : "BELUM") + "\n"
                + (Penjaga.bebasBaterai(this) ? "\u2705 " : "\u274C ") + "Baterai tanpa batasan: "
                + (Penjaga.bebasBaterai(this) ? "sudah" : "BELUM") + "\n"
                + (Penjaga.bisaPulihkanSendiri(this) ? "\u2705 " : "\u26A0 ")
                + "Pulih otomatis aksesibilitas: " + (Penjaga.bisaPulihkanSendiri(this) ? "siap" : "belum (perlu izin ADB)"));
        log.setText(DebugLog.all());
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
