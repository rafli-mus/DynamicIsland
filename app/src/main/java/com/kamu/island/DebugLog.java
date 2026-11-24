package com.kamu.island;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Catatan kejadian (maks 600 baris di memori) untuk dikirim saat ada masalah.
 * v28: juga disimpan ke file, supaya kejadian sebelum app dimatikan / crash tetap ada.
 */
public final class DebugLog {
    private static final int MAKS = 600;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat F =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static final ExecutorService TULIS = Executors.newSingleThreadExecutor();
    private static File berkas;

    private DebugLog() { }

    /** Muat log lama dari file (sekali per proses). */
    public static synchronized void init(Context c) {
        if (berkas != null) return;
        try {
            berkas = new File(c.getApplicationContext().getFilesDir(), "log.txt");
            ArrayDeque<String> lama = new ArrayDeque<>();
            if (berkas.exists()) {
                try (BufferedReader r = new BufferedReader(new FileReader(berkas))) {
                    String l;
                    while ((l = r.readLine()) != null) {
                        lama.addLast(l);
                        while (lama.size() > MAKS) lama.removeFirst();
                    }
                }
            }
            // Baris yang sudah tercatat di proses ini (sebelum init) ditaruh setelah log lama.
            lama.addLast("----- proses app dimulai -----");
            for (String l : LINES) lama.addLast(l);
            LINES.clear();
            LINES.addAll(lama);
            while (LINES.size() > MAKS) LINES.removeFirst();
            tulisUlangSemua();
        } catch (Throwable t) {
            android.util.Log.w("DynamicIsland", "Log file gagal: " + t);
        }
    }

    public static synchronized void add(String msg) {
        android.util.Log.d("DynamicIsland", msg);
        final String baris = F.format(new Date()) + "  " + msg;
        LINES.addLast(baris);
        while (LINES.size() > MAKS) LINES.removeFirst();
        if (berkas != null) {
            final File b = berkas;
            TULIS.execute(() -> {
                try (FileWriter w = new FileWriter(b, true)) { w.write(baris + "\n"); }
                catch (Throwable ignored) { }
            });
            // File dipangkas sesekali supaya tidak membesar terus.
            if (LINES.size() == MAKS && Math.random() < 0.02) tulisUlangSemua();
        }
    }

    /** Crash: tulis LANGSUNG (proses akan mati, antrean penulis tidak sempat jalan). */
    public static synchronized void crash(String di, Throwable t) {
        String baris = F.format(new Date()) + "  CRASH di " + di + ": "
                + android.util.Log.getStackTraceString(t).replace('\n', '|');
        android.util.Log.e("DynamicIsland", baris);
        LINES.addLast(baris);
        if (berkas != null) {
            try (FileWriter w = new FileWriter(berkas, true)) { w.write(baris + "\n"); }
            catch (Throwable ignored) { }
        }
    }

    /** Error yang tertangkap (layanan tetap jalan), dengan stack trace. */
    public static void error(String di, Throwable t) {
        add("ERROR di " + di + " (ditangkap, layanan tetap jalan): "
                + android.util.Log.getStackTraceString(t).replace('\n', '|'));
    }

    private static void tulisUlangSemua() {
        if (berkas == null) return;
        final File b = berkas;
        final String isi = gabung();
        TULIS.execute(() -> {
            try (FileWriter w = new FileWriter(b, false)) { w.write(isi); }
            catch (Throwable ignored) { }
        });
    }

    private static String gabung() {
        StringBuilder sb = new StringBuilder();
        for (String l : LINES) sb.append(l).append('\n');
        return sb.toString();
    }

    public static synchronized String all() { return gabung(); }

    public static synchronized void clear() {
        LINES.clear();
        tulisUlangSemua();
    }
}
