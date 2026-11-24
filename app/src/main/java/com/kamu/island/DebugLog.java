package com.kamu.island;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Catatan kejadian (maks 400 baris) untuk dikirim saat ada masalah. */
public final class DebugLog {
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat F =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private DebugLog() { }

    public static synchronized void add(String msg) {
        android.util.Log.d("DynamicIsland", msg);
        LINES.addLast(F.format(new Date()) + "  " + msg);
        while (LINES.size() > 400) LINES.removeFirst();
    }

    public static synchronized String all() {
        StringBuilder sb = new StringBuilder();
        for (String l : LINES) sb.append(l).append('\n');
        return sb.toString();
    }

    public static synchronized void clear() { LINES.clear(); }
}
