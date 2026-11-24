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

    // ---------------------------------------------------------------- tes

    /** Memasang satu pulau uji: ikon di kiri, "Tes / Halo dari Dynamic Island" di kanan. */
    static void tes(Context c) {
        try {
            log("Tes dimulai. " + statusTeks(c).replace('\n', ';'));
            if (!bolehNotif(c)) log("PERINGATAN: notifikasi app dimatikan, pulau tidak akan muncul");
            buatKanal(c);
            Bitmap ikon = ikonTes();
            Intent buka = new Intent(c, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, ID_TES, buka,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = buat(c, "tes_island", "Tes", "Halo dari Dynamic Island", ikon, pi, 10, 5);
            c.getSystemService(NotificationManager.class).notify(ID_TES, n);
            log("Notifikasi pulau uji dipasang (id " + ID_TES + "). Kalau pulau Poco tidak muncul, "
                    + "berarti HyperOS menolak / izin unggulan belum aktif.");
        } catch (Throwable t) {
            log("GAGAL tes: " + android.util.Log.getStackTraceString(t));
        }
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
                             PendingIntent ketuk, int timeoutDetik, int lebarDetik) throws Exception {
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
        JSONObject island = new JSONObject()
                .put("islandProperty", 1)
                .put("islandPriority", 2)
                .put("islandTimeout", timeoutDetik)
                .put("islandOrder", false)
                .put("dismissIsland", true)
                .put("maxSize", false)
                .put("needCloseAnimation", true)
                .put("expandedTime", lebarDetik)
                .put("bigIslandArea", new JSONObject().put("imageTextInfoLeft", kiri)
                        .put("imageTextInfoRight", kanan))
                .put("smallIslandArea", new JSONObject().put("picInfo",
                        new JSONObject().put("type", 1).put("pic", PIC + kunciIkon)));
        int prot = protokol(c);
        JSONObject v2 = new JSONObject()
                .put("protocol", prot > 0 ? prot : 1)
                .put("business", bisnis)
                .put("updatable", true)
                .put("ticker", judul)
                .put("enableFloat", false)
                .put("isShowNotification", false)
                .put("islandFirstFloat", false)
                .put("reopen", true)
                .put("baseInfo", new JSONObject().put("type", 2).put("title", judul).put("content", isi))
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
                .setTimeoutAfter(timeoutDetik * 1000L + 2000L);
        Bundle ex = new Bundle();
        ex.putBundle("miui.focus.pics", pics);
        ex.putBundle("miui.focus.actions", new Bundle());
        b.addExtras(ex);
        Notification n = b.build();
        n.extras.putString("miui.focus.param", json);
        log("JSON pulau (" + json.length() + " huruf): " + json);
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
