package com.kamu.island;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import org.json.JSONObject;

/**
 * v28 (A1): mengirim isi ke pulau ASLI Poco (HyperOS "focus notification").
 * App kita memasang notifikasinya sendiri dengan extras "miui.focus.param" (JSON template pulau)
 * dan "miui.focus.pics" (gambar). Format diadaptasi dari proyek HyperIsland-ToolKit/HyperBridge
 * karya D4vidDf (Apache License 2.0), ditulis ulang di Java tanpa library.
 */
public final class PulauPoco {
    private PulauPoco() { }

    static final String KANAL = "pulau_poco";
    static final int ID_TES = 7701;
    private static final String PIC = "miui.focus.pic_";

    private static void log(String s) { DebugLog.add("[PulauPoco] " + s); }

    // ---------------------------------------------------------------- dukungan & izin

    /** Fitur pulau ada di ROM ini (persist.sys.feature.island). */
    static boolean didukung() {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            return (Boolean) c.getMethod("getBoolean", String.class, boolean.class)
                    .invoke(null, "persist.sys.feature.island", false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Versi format pulau: 1 = HyperOS 1, 2 = HyperOS 2, 3 = HyperOS 3, 0 = tidak ada. */
    static int protokol(Context c) {
        try { return Settings.System.getInt(c.getContentResolver(), "notification_focus_protocol", 0); }
        catch (Throwable t) { return 0; }
    }

    /** Izin "notifikasi unggulan" untuk app kita. null = tidak bisa ditanyakan. */
    static Boolean izin(Context c) {
        try {
            Bundle ex = new Bundle();
            ex.putString("package", c.getPackageName());
            Bundle b = c.getContentResolver().call(
                    Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", null, ex);
            return b == null ? null : b.getBoolean("canShowFocus", false);
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean bolehNotif(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    static String statusTeks(Context c) {
        Boolean iz = izin(c);
        return "Pulau Poco (ROM)    : " + (didukung() ? "didukung" : "TIDAK terdeteksi")
                + ", protokol " + protokol(c) + "\n"
                + "Izin notifikasi app : " + (bolehNotif(c) ? "YA" : "BELUM") + "\n"
                + "Izin notif unggulan : " + (iz == null ? "tidak bisa dicek" : iz ? "YA" : "BELUM") + "\n";
    }

    /** Membuka setelan notifikasi app kita (tempat sakelar "notifikasi unggulan"). */
    static Intent intentSetelan(Context c) {
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, c.getPackageName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    // ---------------------------------------------------------------- chat (A2)

    static final int ID_CHAT = 7702;
    static final int DURASI_DETIK = 5;
    /** Prioritas pulau (debug: diubah lewat broadcast TES --ei prioritas N). */
    static int prioritas = 1;
    private static boolean perluasBerikut = false;   // 1 = chat jadi pulau utama di atas pulau Poco lain (2 = gelembung kecil)

    /** Pengaturan pengguna: chat lewat pulau asli Poco (bawaan: ya). */
    static boolean dipakai(Context c) {
        return c.getSharedPreferences("pengaturan", Context.MODE_PRIVATE).getBoolean("pulau_asli", true);
    }

    /** null = siap mengirim ke pulau asli; selain itu alasan memakai pil sendiri. */
    static String alasanTidakSiap(Context c) {
        if (!dipakai(c)) return "dimatikan di pengaturan";
        if (!didukung()) return "ROM tidak mendukung pulau";
        if (protokol(c) <= 0) return "protokol pulau 0";
        if (!bolehNotif(c)) return "notifikasi app dimatikan";
        Boolean iz = izin(c);
        if (iz == null) return "izin unggulan tidak bisa dicek";
        if (!iz) return "izin notifikasi unggulan BELUM";
        return null;
    }

    /** Kirim chat ke pulau asli: ikon app pengirim + nama pengirim, ketuk = buka chatnya. */
    /** Kartu saat pulau diketuk/melebar: nama asli + potongan pesan (bukan teks berspasi). */
    private static String kartuJudul, kartuIsi;
    /** Untuk mode "langsung buka": intent chat terakhir yang dikirim ke pulau asli. */
    static PendingIntent ketukTerakhir;
    static long waktuKirimTerakhir;

    static boolean kirimChat(Context c, String pkg, String nama, String isi, PendingIntent ketuk) {
        try {
            buatKanal(c);
            Bitmap ikon = ikonApp(c, pkg);
            String teks = samakanLebar(c, nama);
            // Bagian 5: "perluas" = ketuk pulau membuka kartu notifikasi melayang (HyperOS), bukan chat.
            boolean perluas = "perluas".equals(c.getSharedPreferences("pengaturan", Context.MODE_PRIVATE)
                    .getString("ketuk", "buka"));
            perluasBerikut = perluas;
            kartuJudul = nama;
            kartuIsi = isi == null ? "" : isi;
            Notification n = buat(c, "chat", teks, "", ikon, ketuk, DURASI_DETIK, DURASI_DETIK, 2);
            perluasBerikut = false;
            kartuJudul = null;
            kartuIsi = null;
            ketukTerakhir = ketuk;
            waktuKirimTerakhir = android.os.SystemClock.uptimeMillis();
            // ID bergantian: kalau pulau chat sebelumnya sedang menutup, memperbarui ID yang sama
            // diabaikan HyperOS (terbukti). Pulau lama ditutup setelah yang baru dipasang.
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            int lama = idChat;
            idChat = lama == ID_CHAT ? ID_CHAT + 1 : ID_CHAT;
            nm.notify(idChat, n);
            nm.cancel(lama);
            log("Chat " + pkg + " dikirim ke pulau asli Poco (id " + idChat + ")");
            return true;
        } catch (Throwable t) {
            log("GAGAL kirim chat ke pulau asli: " + android.util.Log.getStackTraceString(t));
            return false;
        }
    }

    private static int idChat = ID_CHAT + 1;

    static void hapusChat(Context c) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.cancel(ID_CHAT);
            nm.cancel(ID_CHAT + 1);
        }
        catch (Throwable ignored) { }
    }

    private static Bitmap ikonApp(Context c, String pkg) {
        try {
            android.graphics.drawable.Drawable d = c.getPackageManager().getApplicationIcon(pkg);
            int s = 144;
            Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            d.setBounds(0, 0, s, s);
            d.draw(cv);
            return bm;
        } catch (Throwable t) {
            log("Ikon " + pkg + " tidak terbaca, pakai ikon uji");
            return ikonTes();
        }
    }

    // ---------------------------------------------------------------- tes

    /** Memasang satu pulau uji: ikon di kiri, "Tes / Halo dari Dynamic Island" di kanan. */
    static void tes(Context c) { tes(c, 7, "Tes"); }

    /** varian (debug): susunan isi pulau yang dicoba untuk mencari ukuran yang sama dengan pulau Poco. */
    static void tes(Context c, int varian, String judulTes) {
        try {
            log("Tes dimulai. " + statusTeks(c).replace('\n', ';'));
            if (!bolehNotif(c)) log("PERINGATAN: notifikasi app dimatikan, pulau tidak akan muncul");
            buatKanal(c);
            Bitmap ikon = ikonTes();
            Intent buka = new Intent(c, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, ID_TES, buka,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            if (varian >= 7) { judulTes = samakanLebar(c, judulTes); varian = 2; }
            Notification n = buat(c, "tes_island", judulTes, varian == 1 ? "Halo dari Dynamic Island" : "",
                    ikon, pi, 10, 5, varian);
            c.getSystemService(NotificationManager.class).notify(ID_TES, n);
            ketukTerakhir = pi;
            log("Notifikasi pulau uji dipasang (id " + ID_TES + "). Kalau pulau Poco tidak muncul, "
                    + "berarti HyperOS menolak / izin unggulan belum aktif.");
        } catch (Throwable t) {
            log("GAGAL tes: " + android.util.Log.getStackTraceString(t));
        }
    }

    /**
     * Pulau Poco melebar mengikuti panjang teks. Supaya pulau chat selebar pulau hotspot
     * ("3 perangkat" = 622 px), teks diberi spasi tipis di depan (rata kanan) atau dipotong "…".
     */
    static String samakanLebar(Context c, String nama) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(15 * c.getResources().getDisplayMetrics().scaledDensity);
        float target = p.measureText("3 perangkat");
        String t = nama == null ? "" : nama.trim();
        if (p.measureText(t) > target) {
            while (t.length() > 1 && p.measureText(t + "…") > target) t = t.substring(0, t.length() - 1);
            t = t.trim() + "…";
        }
        StringBuilder sb = new StringBuilder(t);
        while (p.measureText(" " + sb) <= target) sb.insert(0, ' ');
        while (p.measureText(" " + sb) <= target) sb.insert(0, ' ');
        // Pilih yang paling dekat target (boleh sedikit lebih), supaya tidak selalu kurang.
        if (Math.abs(p.measureText(" " + sb) - target) < Math.abs(p.measureText(sb.toString()) - target))
            sb.insert(0, ' ');
        log("Lebar teks: '" + nama + "' " + Math.round(p.measureText(nama == null ? "" : nama))
                + " -> " + Math.round(p.measureText(sb.toString())) + " (target " + Math.round(target) + ")");
        return sb.toString();
    }

    static void hapusTes(Context c) {
        try { c.getSystemService(NotificationManager.class).cancel(ID_TES); }
        catch (Throwable ignored) { }
    }

    // ---------------------------------------------------------------- pembuat notifikasi

    private static void buatKanal(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(KANAL) != null) return;
        NotificationChannel ch = new NotificationChannel(KANAL, "Pulau Poco",
                NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        log("Kanal notifikasi '" + KANAL + "' dibuat");
    }

    /**
     * @param timeoutDetik pulau hilang sendiri setelah sekian detik
     * @param lebarDetik   berapa lama pulau tampil melebar sebelum mengecil
     */
    static Notification buat(Context c, String bisnis, String judul, String isi, Bitmap ikon,
                             PendingIntent ketuk, int timeoutDetik, int lebarDetik, int v) throws Exception {
        String kunciIkon = "ikon";
        String kunciKosong = "kosong";

        JSONObject teksKanan = new JSONObject().put("title", judul).put("content", isi)
                .put("showHighlightColor", false);
        JSONObject kiri = new JSONObject().put("type", 1)
                .put("picInfo", new JSONObject().put("type", 1).put("pic", PIC + kunciIkon))
                .put("textInfo", new JSONObject().put("title", "").put("content", ""));
        JSONObject kanan = new JSONObject().put("type", 2)
                .put("picInfo", new JSONObject().put("type", 1).put("pic", PIC + kunciKosong))
                .put("textInfo", teksKanan);
        JSONObject area = new JSONObject().put("imageTextInfoLeft", kiri).put("imageTextInfoRight", kanan);
        if (v == 2) {            // kanan: teks saja tanpa gambar
            kanan.remove("picInfo");
        } else if (v == 3) {     // kiri gambar + teks tengah
            area = new JSONObject().put("imageTextInfoLeft", kiri)
                    .put("textInfo", new JSONObject().put("title", judul).put("showHighlightColor", false));
        } else if (v == 4) {     // kiri gambar saja (tanpa textInfo), kanan teks tanpa gambar
            kiri.remove("textInfo");
            kanan.remove("picInfo");
        } else if (v == 6) {     // seperti 2 + maxSize
            kanan.remove("picInfo");
        } else if (v == 5) {     // kiri gambar+judul, tanpa kanan
            kiri.put("textInfo", new JSONObject().put("title", judul));
            area = new JSONObject().put("imageTextInfoLeft", kiri);
        }
        JSONObject island = new JSONObject()
                .put("islandProperty", 1)
                .put("islandPriority", prioritas)
                .put("islandTimeout", timeoutDetik)
                .put("islandOrder", false)
                .put("dismissIsland", true)
                .put("maxSize", v == 6)
                .put("needCloseAnimation", true)
                .put("expandedTime", lebarDetik)
                .put("bigIslandArea", area)
                .put("smallIslandArea", new JSONObject().put("picInfo",
                        new JSONObject().put("type", 1).put("pic", PIC + kunciIkon)));
        int prot = protokol(c);
        JSONObject v2 = new JSONObject()
                .put("protocol", prot > 0 ? prot : 1)
                .put("business", bisnis)
                .put("updatable", true)
                .put("ticker", judul)
                .put("enableFloat", perluasBerikut)
                .put("isShowNotification", perluasBerikut)
                .put("islandFirstFloat", false)
                .put("reopen", true)
                .put("baseInfo", new JSONObject().put("type", 2)
                        .put("title", kartuJudul != null ? kartuJudul : judul.trim())
                        .put("content", kartuIsi != null ? kartuIsi : isi))
                .put("param_island", island);
        String json = new JSONObject().put("param_v2", v2).put("isShowNotification", false).toString();

        Bundle pics = new Bundle();
        pics.putParcelable(PIC + kunciIkon, Icon.createWithBitmap(ikon));
        pics.putParcelable(PIC + kunciKosong, Icon.createWithBitmap(
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)));

        Notification.Builder b = new Notification.Builder(c, KANAL)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(judul)
                .setContentText(isi)
                .setAutoCancel(true)
                .setContentIntent(ketuk)
                .setTimeoutAfter(timeoutDetik * 1000L + 500L);
        Bundle ex = new Bundle();
        ex.putBundle("miui.focus.pics", pics);
        ex.putBundle("miui.focus.actions", new Bundle());
        b.addExtras(ex);
        Notification n = b.build();
        n.extras.putString("miui.focus.param", json);
        if (bisnis.startsWith("tes")) log("JSON pulau (" + json.length() + " huruf): " + json);
        return n;
    }

    /** Ikon uji: lingkaran hijau dengan huruf "D". */
    static Bitmap ikonTes() {
        int s = 96;
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.rgb(37, 211, 102));
        cv.drawCircle(s / 2f, s / 2f, s / 2f, p);
        p.setColor(Color.WHITE);
        p.setTextSize(s * 0.55f);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText("D", s / 2f, s / 2f - (p.descent() + p.ascent()) / 2f, p);
        return bm;
    }

    static boolean perluMintaIzinNotif() {
        return Build.VERSION.SDK_INT >= 33;
    }
}
