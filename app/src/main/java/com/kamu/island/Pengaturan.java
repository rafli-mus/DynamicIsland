package com.kamu.island;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * v28.2: pengaturan disimpan di penyimpanan "device protected" supaya bisa dibaca SEBELUM HP
 * dibuka kuncinya pertama kali setelah restart (direct boot). Pengaturan lama (penyimpanan
 * biasa) dipindahkan sekali saat penyimpanan biasa sudah bisa dibaca.
 */
final class Pengaturan {
    static final String NAMA = "pengaturan";
    private static boolean sudahPindah = false;

    private Pengaturan() { }

    static Context dp(Context c) {
        Context a = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        return a.isDeviceProtectedStorage() ? a : a.createDeviceProtectedStorageContext();
    }

    static synchronized SharedPreferences ambil(Context c) {
        Context d = dp(c);
        if (!sudahPindah && terbuka(c)) {
            sudahPindah = true;
            try {
                // Hanya memindahkan kalau di penyimpanan biasa masih ada berkasnya.
                d.moveSharedPreferencesFrom(c.getApplicationContext(), NAMA);
            } catch (Throwable ignored) { }
        }
        return d.getSharedPreferences(NAMA, Context.MODE_PRIVATE);
    }

    /** Penyimpanan biasa (credential encrypted) sudah bisa dipakai = HP pernah dibuka kuncinya. */
    static boolean terbuka(Context c) {
        try {
            android.os.UserManager um = (android.os.UserManager) c.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Throwable t) {
            return true;
        }
    }
}
