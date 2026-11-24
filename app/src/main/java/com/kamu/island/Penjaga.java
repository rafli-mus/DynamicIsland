package com.kamu.island;

import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

/**
 * v28 Bagian 2: menjaga supaya island tidak mati dan pulih sendiri.
 * - Penangkap crash (stack trace ke log file).
 * - Aksesibilitas "diizinkan tapi tidak berjalan" (HyperOS menandainya "Crashed" setelah proses
 *   dimatikan; TIDAK pulih sendiri) -> disalakan ulang lewat Settings.Secure
 *   (butuh WRITE_SECURE_SETTINGS, diberikan sekali lewat ADB).
 * - Status Autostart (MIUI op 10008) & penghemat baterai, plus intent ke setelannya.
 */
final class Penjaga {
    private Penjaga() { }

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static boolean penangkapTerpasang = false;
    private static long pemulihanTerakhir = 0;

    private static void log(String s) { DebugLog.add("[Penjaga] " + s); }

    static void mulai(Context c, String siapa) {
        DebugLog.init(c);
        if (penangkapTerpasang) return;
        penangkapTerpasang = true;
        final Thread.UncaughtExceptionHandler lama = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, e) -> {
            try { DebugLog.crash("thread " + th.getName(), e); } catch (Throwable ignored) { }
            if (lama != null) lama.uncaughtException(th, e);
        });
        log("Penangkap crash dipasang (oleh " + siapa + ")");
    }

    // ---------------------------------------------------------------- aksesibilitas

    static ComponentName komponenA11y(Context c) {
        return new ComponentName(c.getPackageName(), IslandA11y.class.getName());
    }

    /** Aksesibilitas kita dinyalakan di Setelan (belum tentu berjalan). */
    static boolean a11yDiizinkan(Context c) {
        String v = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (v == null) return false;
        ComponentName k = komponenA11y(c);
        for (String s : v.split(":")) {
            ComponentName n = ComponentName.unflattenFromString(s.trim());
            if (k.equals(n)) return true;
        }
        return false;
    }

    static boolean a11yBerjalan() { return IslandA11y.instance != null; }

    static boolean bisaPulihkanSendiri(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    static String statusA11y(Context c) {
        if (a11yBerjalan()) return "AKTIF (berjalan)";
        if (a11yDiizinkan(c)) return "diizinkan tapi TIDAK berjalan";
        return "mati";
    }

    /**
     * Aksesibilitas diizinkan tapi tidak berjalan: matikan lalu nyalakan lagi (seperti pengguna
     * mematikan & menyalakan izinnya). Maks sekali per 20 detik.
     * @return true kalau pemulihan dijalankan.
     */
    static boolean pulihkanA11y(Context c, String sebab) {
        try {
            if (a11yBerjalan() || !a11yDiizinkan(c)) return false;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - pemulihanTerakhir < 20000) return false;
            if (!bisaPulihkanSendiri(c)) {
                log("Aksesibilitas diizinkan tapi tidak berjalan (" + sebab + "). Tidak bisa pulih sendiri: "
                        + "izin WRITE_SECURE_SETTINGS belum diberikan lewat ADB");
                return false;
            }
            pemulihanTerakhir = now;
            final android.content.ContentResolver cr = c.getContentResolver();
            final String asli = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            final String kita = komponenA11y(c).flattenToString();
            StringBuilder tanpa = new StringBuilder();
            for (String s : asli.split(":")) {
                ComponentName n = ComponentName.unflattenFromString(s.trim());
                if (komponenA11y(c).equals(n)) continue;
                if (tanpa.length() > 0) tanpa.append(':');
                tanpa.append(s.trim());
            }
            log("Aksesibilitas diizinkan tapi tidak berjalan (" + sebab + "): dinyalakan ulang otomatis");
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, tanpa.toString());
            H.postDelayed(() -> {
                try {
                    String sekarang = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                    String baru = (sekarang == null || sekarang.isEmpty()) ? kita : sekarang + ":" + kita;
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, baru);
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                    log("Aksesibilitas dinyalakan lagi, menunggu tersambung");
                    H.postDelayed(() -> log(a11yBerjalan() ? "Pemulihan aksesibilitas BERHASIL"
                            : "Pemulihan aksesibilitas belum tersambung setelah 3 detik"), 3000);
                } catch (Throwable t) {
                    DebugLog.error("pulihkanA11y (nyalakan)", t);
                }
            }, 600);
            return true;
        } catch (Throwable t) {
            DebugLog.error("pulihkanA11y", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- layanan notifikasi

    /**
     * Layanan notifikasi diizinkan tapi tidak tersambung (proses sempat dimatikan): HyperOS tidak
     * menyambungkannya lagi dan requestRebind() diabaikan (terbukti). Komponennya dimatikan lalu
     * dinyalakan lagi -> sistem terpaksa menyambungkan ulang.
     */
    static void sambungUlangNotif(Context c, String sebab) {
        try {
            if (IslandService.instance != null) return;
            ComponentName k = new ComponentName(c, IslandService.class);
            log("Layanan notifikasi tidak tersambung (" + sebab + "): komponen dinyalakan ulang");
            PackageManager pm = c.getPackageManager();
            pm.setComponentEnabledSetting(k, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(k, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            try { android.service.notification.NotificationListenerService.requestRebind(k); }
            catch (Throwable ignored) { }
            H.postDelayed(() -> log(IslandService.instance != null ? "Layanan notifikasi tersambung lagi"
                    : "Layanan notifikasi BELUM tersambung setelah 3 detik"), 3000);
        } catch (Throwable t) {
            DebugLog.error("sambungUlangNotif", t);
        }
    }

    /** Membuka halaman aksesibilitas app kita (atau daftar aksesibilitas). */
    static Intent intentA11y(Context c) {
        Intent i = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, komponenA11y(c).flattenToString());
        if (i.resolveActivity(c.getPackageManager()) == null)
            i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        return i;
    }

    // ---------------------------------------------------------------- supaya tidak mati

    /** Autostart HyperOS (MIUI op 10008). null = tidak bisa dibaca. */
    static Boolean autostart(Context c) {
        try {
            AppOpsManager ao = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            java.lang.reflect.Method m = AppOpsManager.class.getMethod("checkOpNoThrow",
                    int.class, int.class, String.class);
            int mode = (Integer) m.invoke(ao, 10008, android.os.Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean bebasBaterai(Context c) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    static Intent intentAutostart(Context c) {
        Intent i = new Intent().setComponent(new ComponentName("com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"));
        if (i.resolveActivity(c.getPackageManager()) == null) i = intentInfoApp(c);
        return i;
    }

    /** Setelan baterai app HyperOS ("Tidak ada batasan"). */
    static Intent intentBaterai(Context c) {
        Intent i = new Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
                .putExtra("package_name", c.getPackageName())
                .putExtra("package_label", c.getString(R.string.app_name));
        if (i.resolveActivity(c.getPackageManager()) == null) i = intentInfoApp(c);
        return i;
    }

    static Intent intentInfoApp(Context c) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + c.getPackageName()));
    }

    static String statusTeks(Context c) {
        Boolean as = autostart(c);
        return "Aksesibilitas       : " + statusA11y(c) + "\n"
                + "Pulih otomatis      : " + (bisaPulihkanSendiri(c) ? "SIAP" : "belum (perlu izin ADB)") + "\n"
                + "Autostart           : " + (as == null ? "tidak terbaca" : as ? "YA" : "BELUM") + "\n"
                + "Baterai tanpa batas : " + (bebasBaterai(c) ? "YA" : "BELUM") + "\n";
    }
}
