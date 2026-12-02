package com.kamu.island;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.view.Display;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Layanan aksesibilitas (opsional tapi disarankan):
 * - Memberi jendela "accessibility overlay": tampil di atas status bar & panel notifikasi,
 *   hitam pekat 100%, dan tidak menghalangi sentuhan.
 * - Mendeteksi panel notifikasi ditarik / ditutup.
 * - Membaca posisi & ukuran Hyper Island bawaan (miui.systemui.plugin) supaya pil kita
 *   tahu pasti kapan pulau Poco aktif dan bisa menempel tepat di posisinya.
 * Tidak membaca isi aplikasi lain.
 */
public class IslandA11y extends AccessibilityService {
    static IslandA11y instance;
    static final String PKG_PULAU = "miui.systemui.plugin";

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable cek = this::cekSemua;
    private final Rect tmp = new Rect();

    @Override
    public void onCreate() {
        super.onCreate();
        Penjaga.mulai(this, "aksesibilitas");
        DebugLog.add("Aksesibilitas dibuat (proses " + android.os.Process.myPid() + ")");
        km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        // Layar mati/nyala tidak selalu memicu kejadian aksesibilitas: cek sendiri.
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        try { registerReceiver(layar, f); } catch (Exception ignored) { }
        try {
            ((android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE))
                    .registerAvailabilityCallback(kameraCb, h);
            ((android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE))
                    .registerTorchCallback(senterCb, h);
        } catch (Exception ignored) { }
    }

    private final android.content.BroadcastReceiver layar = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            DebugLog.add("Layar: " + i.getAction().replace("android.intent.action.", ""));
            cekSemua();
            cekCepat(30);
            h.removeCallbacks(cek);
            h.postDelayed(cek, 600);
            if (Intent.ACTION_USER_PRESENT.equals(i.getAction())) {
                IslandService s = IslandService.instance;
                if (s != null) s.kunciDibuka();
            }
        }
    };

    private long kameraDipakaiSejak = -100000;
    private final android.hardware.camera2.CameraManager.AvailabilityCallback kameraCb =
            new android.hardware.camera2.CameraManager.AvailabilityCallback() {
        @Override public void onCameraUnavailable(String id) {
            // Kamera depan dipakai buka-kunci-wajah saat HP terkunci: bukan aplikasi kamera.
            if (km != null && km.isKeyguardLocked()) return;
            kameraDipakaiSejak = android.os.SystemClock.uptimeMillis();
            if (DEBUG_KAMERA) android.util.Log.d("IslandDbg", "kamera dipakai " + id + " atas=" + paketAplikasiPalingAtas());
            cekCepat(30);
            h.removeCallbacks(cek);
            h.postDelayed(cek, 2050);
        }
        @Override public void onCameraAvailable(String id) { }
    };

    // Senter "tidak tersedia" = kamera sedang dibuka aplikasi lain (AvailabilityCallback tidak
    // pernah terpanggil di HyperOS 3 untuk aplikasi tanpa izin kamera).
    private final android.hardware.camera2.CameraManager.TorchCallback senterCb =
            new android.hardware.camera2.CameraManager.TorchCallback() {
        @Override public void onTorchModeUnavailable(String id) {
            if (DEBUG_KAMERA) android.util.Log.d("IslandDbg", "senter tak tersedia " + id);
            kameraCb.onCameraUnavailable(id);
        }
        @Override public void onTorchModeChanged(String id, boolean nyala) {
            if (DEBUG_KAMERA) android.util.Log.d("IslandDbg", "senter tersedia " + id + " nyala=" + nyala);
            kameraCb.onCameraAvailable(id);
        }
    };

    @Override
    public void onDestroy() {
        try { unregisterReceiver(layar); } catch (Exception ignored) { }
        try {
            ((android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE))
                    .unregisterAvailabilityCallback(kameraCb);
            ((android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE))
                    .unregisterTorchCallback(senterCb);
        } catch (Exception ignored) { }
        DebugLog.add("Aksesibilitas dihancurkan");
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        DebugLog.add("Aksesibilitas tersambung");
        IslandService s = IslandService.instance;
        if (s != null) s.pasangUlangJendela();
        cekSemua();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        // v28: satu error tidak boleh mematikan seluruh layanan.
        try { prosesEvent(e); } catch (Throwable t) { DebugLog.error("aksesibilitas onAccessibilityEvent", t); }
    }

    private void prosesEvent(AccessibilityEvent e) {
        int t = e.getEventType();
        if (DEBUG) {
            CharSequence p = e.getPackageName();
            if (p != null && p.toString().contains("systemui")) {
                android.util.Log.d("IslandDbg", AccessibilityEvent.eventTypeToString(t)
                        + " pkg=" + p + " ch=" + e.getContentChangeTypes()
                        + " cls=" + e.getClassName() + " txt=" + e.getText()
                        + " wch=" + (Build.VERSION.SDK_INT >= 28 ? e.getWindowChanges() : 0)
                        + " " + ringkasJendela());
            }
        }
        CharSequence p = e.getPackageName();
        if (DEBUG_KAMERA) android.util.Log.d("IslandDbg", AccessibilityEvent.eventTypeToString(t) + " pkg=" + p
                + " atas=" + paketAplikasiPalingAtas() + " aktif=" + paketAplikasiAktif());
        if (t == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (p == null) return;
            if (PKG_PULAU.contentEquals(p)) { bacaPulauNanti(); return; }
            // SystemUI berubah isi = sering tanda panel mulai ditarik. Cek cepat,
            // tapi hanya selama panel belum terbuka (supaya animasi tidak tersendat).
            if (PKG_SYSUI.contentEquals(p) && !panelBuka) cekCepat(10);
            return;
        }
        // Aplikasi kamera dibuka: kejadian jendelanya datang ~0,7 detik lebih cepat daripada
        // jendela aktif yang terbaca (pil sempat terlihat di atas kamera).
        if (t == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && p != null && aplikasiKamera(p.toString())) {
            String a = paketAplikasiAktif();
            if (!aplikasiKamera(a)) {
                kameraEventMs = android.os.SystemClock.uptimeMillis();
                aktifSebelumKamera = a;
                h.postDelayed(cek, 1550);
            }
        }
        cekSemua();
        // Daftar jendela sistem kadang baru diperbarui 100-300 ms setelah kejadian:
        // cek berkali-kali dengan cepat supaya reaksi pil secepat pulau Poco.
        cekCepat(30);
        // cek ulang setelah animasi panel / pulau selesai
        h.removeCallbacks(cek);
        h.postDelayed(cek, 600);
    }

    static final String PKG_SYSUI = "com.android.systemui";
    static boolean DEBUG = false;
    static boolean DEBUG_KAMERA = false;
    private int sisaCepat = 0;
    private boolean panelBuka = false;
    private final Runnable cepat = new Runnable() {
        @Override public void run() {
            boolean sebelum = panelBuka;
            cekPanel();
            // Begitu status panel berubah, berhenti: sisa waktu thread untuk animasi.
            if (panelBuka != sebelum) sisaCepat = 0;
            if (--sisaCepat > 0) h.postDelayed(this, 16);
            else sisaCepat = 0;
        }
    };

    // Pembacaan pulau Poco digabung: paling sering sekali tiap 60 ms.
    private boolean bacaTertunda = false;
    private final Runnable baca = () -> { bacaTertunda = false; bacaPulau(); };

    private void bacaPulauNanti() {
        if (bacaTertunda) return;
        bacaTertunda = true;
        h.postDelayed(baca, 60);
    }

    /** Cek panel tiap 16 ms sebanyak n kali. */
    private void cekCepat(int n) {
        if (n <= sisaCepat) return;
        boolean jalan = sisaCepat > 0;
        sisaCepat = n;
        if (!jalan) h.postDelayed(cepat, 16);
    }

    private String ringkasJendela() {
        StringBuilder sb = new StringBuilder();
        try {
            Rect r = new Rect();
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                w.getBoundsInScreen(r);
                sb.append("[").append(w.getTitle()).append(" ").append(r.toShortString()).append("]");
            }
        } catch (Exception ignored) { }
        return sb.toString();
    }

    /** Paket jendela aplikasi paling atas (getWindows() berurutan dari atas), aktif atau belum. */
    String paketAplikasiPalingAtas() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = w.getRoot();
                return root != null && root.getPackageName() != null ? root.getPackageName().toString() : null;
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Paket aplikasi di jendela aplikasi yang sedang aktif (null kalau tidak terbaca). */
    String paketAplikasiAktif() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive()) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root != null && root.getPackageName() != null) return root.getPackageName().toString();
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ---------------------------------------------------------------- Bagian 4: chat yang sedang dibuka

    /** App chat yang didukung -> ID elemen judul percakapan (null = cari teks paling atas di header). */
    private static final String[][] APP_CHAT = {
            {"com.whatsapp", "com.whatsapp:id/conversation_contact_name"},
            {"com.whatsapp.w4b", "com.whatsapp.w4b:id/conversation_contact_name"},
            {"com.instagram.android", "com.instagram.android:id/header_title|com.instagram.android:id/header_subtitle"},
            {"org.telegram.messenger", null},
            {"org.telegram.messenger.web", null},
            {"com.facebook.orca", null},
    };

    /**
     * Chat yang sedang terbuka di layar: {paket, nama1, nama2...}. null = tidak ada app chat di depan.
     * Kalau app chat di depan tapi nama tidak terbaca: {paket} saja (jangan sembunyikan notif).
     */
    String[] chatTerbuka() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive()) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || root.getPackageName() == null) continue;
                String pkg = root.getPackageName().toString();
                String ids = null;
                boolean dikenal = false;
                for (String[] a : APP_CHAT) if (a[0].equals(pkg)) { dikenal = true; ids = a[1]; }
                if (!dikenal) return null;
                java.util.List<String> nama = new java.util.ArrayList<>();
                nama.add(pkg);
                if (ids != null) {
                    for (String id : ids.split("[|]")) {
                        for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(id)) {
                            if (!n.isVisibleToUser()) continue;
                            CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                            if (t != null && t.toString().trim().length() > 0) nama.add(t.toString().trim());
                        }
                    }
                } else {
                    String t = judulHeader(root);
                    if (t != null) nama.add(t);
                }
                return nama.toArray(new String[0]);
            }
        } catch (Throwable t) {
            DebugLog.error("chatTerbuka", t);
        }
        return null;
    }

    /**
     * Telegram / Messenger (tanpa ID elemen): teks paling atas di header, hanya kalau ada tombol
     * Kembali (= sedang di dalam percakapan, bukan daftar chat).
     */
    private String judulHeader(AccessibilityNodeInfo root) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int batas = 400;
        boolean adaKembali = false;
        String terbaik = null;
        int atasTerbaik = Integer.MAX_VALUE;
        Rect b = new Rect();
        while (!q.isEmpty() && batas-- > 0) {
            AccessibilityNodeInfo n = q.poll();
            n.getBoundsInScreen(b);
            if (b.top < 360 && b.bottom > 0) {
                CharSequence cd = n.getContentDescription();
                if (cd != null) {
                    String d = cd.toString().toLowerCase(java.util.Locale.ROOT);
                    if (d.equals("kembali") || d.equals("back") || d.equals("navigate up")
                            || d.equals("kembali ke atas")) adaKembali = true;
                }
                CharSequence tx = n.getText();
                if (tx != null && "android.widget.TextView".contentEquals(n.getClassName() == null ? "" : n.getClassName())
                        && tx.toString().trim().length() > 0 && b.left > 150 && b.top < atasTerbaik) {
                    atasTerbaik = b.top;
                    terbaik = tx.toString().trim();
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return adaKembali ? terbaik : null;
    }

    /** Debug Bagian 4: tulis elemen di bagian ATAS jendela app aktif (judul chat), bukan isi pesan. */
    void dumpAtasAplikasi() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                boolean pulau = root.getPackageName() != null && PKG_PULAU.contentEquals(root.getPackageName());
                if (!pulau && (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive())) continue;
                DebugLog.add("DUMP " + (pulau ? "jendela pulau" : "app aktif") + ": " + root.getPackageName());
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.add(root);
                int batas = 600;
                Rect b = new Rect();
                while (!q.isEmpty() && batas-- > 0) {
                    AccessibilityNodeInfo n = q.poll();
                    n.getBoundsInScreen(b);
                    if (b.top < 420) {
                        String id = n.getViewIdResourceName();
                        CharSequence tx = n.getText(), cd = n.getContentDescription();
                        if (id != null || tx != null || cd != null)
                            DebugLog.add("  " + n.getClassName() + " id=" + id + " txt=" + tx + " desc=" + cd
                                    + " " + b.toShortString());
                    }
                    for (int i = 0; i < n.getChildCount(); i++) {
                        AccessibilityNodeInfo c = n.getChild(i);
                        if (c != null) q.add(c);
                    }
                }
            }
        } catch (Throwable t) {
            DebugLog.error("dumpAtasAplikasi", t);
        }
    }

    private void cekSemua() {
        cekPanel();
        bacaPulauNanti();
    }

    /**
     * Kelompok ikon status bar yang ikut bergeser saat pulau melebar (seperti HyperOS):
     * [0] = ikon antara jam dan tengah, [1] = ikon antara tengah dan baterai. Jam & baterai diam.
     * Kotak kosong = tidak ada.
     */
    Rect[] grupIkonStatusBar() {
        Rect kiri = new Rect(), kanan = new Rect();
        try {
            android.graphics.Point uk = new android.graphics.Point();
            ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                    .getDisplay(Display.DEFAULT_DISPLAY).getRealSize(uk);
            int W = uk.x;
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                Rect r = new Rect();
                w.getBoundsInScreen(r);
                if (r.top > 0 || r.width() < W * 0.8f || r.height() > uk.y * 0.2f) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                int batasKiri = 0, batasKanan = W;
                java.util.List<Rect> ikon = new java.util.ArrayList<>();
                for (int i = 0; i < root.getChildCount(); i++) {
                    AccessibilityNodeInfo n = root.getChild(i);
                    if (n == null || !n.isVisibleToUser()) continue;
                    Rect b = new Rect();
                    n.getBoundsInScreen(b);
                    if (b.isEmpty()) continue;
                    String id = n.getViewIdResourceName();
                    if (id != null && id.endsWith("/clock")) { batasKiri = Math.max(batasKiri, b.right); continue; }
                    if (id != null && id.endsWith("/battery")) { batasKanan = Math.min(batasKanan, b.left); continue; }
                    if (id != null && id.endsWith("/privacy_container")) continue;
                    ikon.add(b);
                }
                for (Rect b : ikon) {
                    if (b.centerX() < W / 2) {
                        if (b.left >= batasKiri - 2) kiri.union(b);
                    } else if (b.right <= batasKanan + 2) {
                        kanan.union(b);
                    }
                }
                if (!kiri.isEmpty()) kiri.left = Math.max(kiri.left, batasKiri);
                if (!kanan.isEmpty()) kanan.right = Math.min(kanan.right, batasKanan);
                break;
            }
        } catch (Exception ignored) { }
        return new Rect[]{kiri, kanan};
    }

    /**
     * Seperti HyperOS: hanya ikon yang menabrak / terlalu dekat dengan pulau [kiri, kanan] (px)
     * yang disembunyikan; ikon yang masih muat (mis. sinyal SIM kedua di samping baterai) tetap.
     * Hasil: [0] = gabungan ikon tersembunyi di kiri pulau, [1] = di kanan.
     */
    Rect[] ikonTertabrak(float kiri, float kanan) {
        Rect ki = new Rect(), ka = new Rect();
        try {
            android.graphics.Point uk = new android.graphics.Point();
            ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                    .getDisplay(Display.DEFAULT_DISPLAY).getRealSize(uk);
            int W = uk.x;
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                Rect r = new Rect();
                w.getBoundsInScreen(r);
                if (r.top > 0 || r.width() < W * 0.8f || r.height() > uk.y * 0.2f) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                for (int i = 0; i < root.getChildCount(); i++) {
                    AccessibilityNodeInfo n = root.getChild(i);
                    if (n == null || !n.isVisibleToUser()) continue;
                    String id = n.getViewIdResourceName();
                    if (id != null && (id.endsWith("/clock") || id.endsWith("/battery")
                            || id.endsWith("/privacy_container"))) continue;
                    Rect b = new Rect();
                    n.getBoundsInScreen(b);
                    if (b.isEmpty() || b.right <= kiri || b.left >= kanan) continue;
                    if (b.centerX() < W / 2) ki.union(b); else ka.union(b);
                }
                break;
            }
        } catch (Exception ignored) { }
        return new Rect[]{ki, ka};
    }

    /** Debug: semua jendela + ID elemen terlihat (jendela SystemUI besar), dan status keyguard. */
    void dumpJendela() {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            DebugLog.add("DUMP JENDELA keyguardLocked=" + km.isKeyguardLocked() + " deviceLocked=" + km.isDeviceLocked());
            Rect r = new Rect();
            for (AccessibilityWindowInfo w : getWindows()) {
                w.getBoundsInScreen(r);
                AccessibilityNodeInfo root = w.getRoot();
                String pkg = root == null || root.getPackageName() == null ? "-" : root.getPackageName().toString();
                DebugLog.add("J type=" + w.getType() + " layer=" + w.getLayer() + " '" + w.getTitle() + "' "
                        + r.toShortString() + " pkg=" + pkg + " aktif=" + w.isActive());
                if (root == null || r.height() < 1000) continue;
                java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.add(root);
                int batas = 1500;
                while (!q.isEmpty() && batas-- > 0) {
                    AccessibilityNodeInfo n = q.poll();
                    if (!n.isVisibleToUser()) continue;
                    String id = n.getViewIdResourceName();
                    if (id != null) ids.add(id.substring(id.indexOf('/') + 1));
                    for (int i = 0; i < n.getChildCount(); i++) {
                        AccessibilityNodeInfo c = n.getChild(i);
                        if (c != null) q.add(c);
                    }
                }
                DebugLog.add("  ids: " + ids);
            }
        } catch (Throwable t) { DebugLog.error("dumpJendela", t); }
    }

    /** Debug: tulis semua elemen jendela status bar ke log. */
    void dumpStatusBar() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                Rect r = new Rect();
                w.getBoundsInScreen(r);
                DebugLog.add("JENDELA " + w.getTitle() + " " + r.toShortString());
                AccessibilityNodeInfo root = w.getRoot();
                if (root != null && r.top <= 0 && r.height() < 400) dumpNode(root, 0);
            }
        } catch (Exception e) { DebugLog.add("dump gagal " + e); }
    }

    private void dumpNode(AccessibilityNodeInfo n, int d) {
        if (n == null || d > 25) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        DebugLog.add("  ".repeat(Math.min(d, 12)) + n.getClassName() + " id=" + n.getViewIdResourceName()
                + " " + r.toShortString() + " vis=" + n.isVisibleToUser()
                + " t=" + n.getText() + " d=" + n.getContentDescription());
        for (int i = 0; i < n.getChildCount(); i++) dumpNode(n.getChild(i), d + 1);
    }

    private android.app.KeyguardManager km;
    private android.os.PowerManager pm;
    private static final String[] ID_PANEL_KUNCI = {
            "com.android.systemui:id/notification_shade_shortcut_top",
            "com.android.systemui:id/big_time",
    };

    private static final String[] ID_LAYAR_PIN = {"com.android.systemui:id/keyguard_security_container"};
    private static final long TUNGGU_WAJAH_MS = 400;
    private boolean wajahPernahAda = false, layarNyala = true;
    private long waktuNyala = 0;
    private static final String[] ID_IKON_WAJAH = {"com.android.systemui:id/miui_keyguard_face_unlock_view"};

    /** Jendela SystemUI saat HP terkunci: panel/pusat kontrol ditarik (true) atau layar kunci biasa. */
    private boolean panelDiLayarKunci(AccessibilityWindowInfo w) {
        return adaTerlihat(w, ID_PANEL_KUNCI);
    }

    private boolean adaTerlihat(AccessibilityWindowInfo w, String[] ids) {
        try {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null) return false;
            for (String id : ids) {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(id)) {
                    if (n.isVisibleToUser()) return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private java.util.Set<String> kameraApps;
    private long kameraEventMs = -100000;
    private String aktifSebelumKamera;

    /** Aplikasi kamera (apa pun yang menangani intent kamera) sedang di depan. */
    boolean aplikasiKamera(String pkg) {
        if (pkg == null) return false;
        if (kameraApps == null) {
            java.util.Set<String> set = new java.util.HashSet<>();
            set.add("com.android.camera");
            String[] aksi = {android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
                    android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE,
                    android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA,
                    android.provider.MediaStore.ACTION_IMAGE_CAPTURE};
            try {
                for (String a : aksi) {
                    for (android.content.pm.ResolveInfo ri : getPackageManager()
                            .queryIntentActivities(new android.content.Intent(a), 0)) {
                        set.add(ri.activityInfo.packageName);
                    }
                }
            } catch (Exception ignored) { }
            kameraApps = set;
            DebugLog.add("Aplikasi kamera: " + set);
        }
        return kameraApps.contains(pkg);
    }

    /** Panel notifikasi terbuka = ada jendela sistem yang hampir selebar & setinggi layar. */
    private void cekPanel() {
        boolean buka = false;
        boolean statusBar = false;
        boolean kunci = false;
        boolean layarPin = false;
        boolean ikonWajah = false;
        try {
            // v28.2: layar kunci memakai jendela SystemUI besar yang SAMA dengan panel notifikasi.
            // Bedanya dari isinya: panel (juga pusat kontrol) di layar kunci punya big_time /
            // notification_shade_shortcut_top, layar kunci biasa tidak.
            boolean terkunci = km != null && km.isKeyguardLocked();
            // Ukuran layar sesuai arah HP saat ini (tegak / miring).
            android.graphics.Point uk = new android.graphics.Point();
            ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                    .getDisplay(Display.DEFAULT_DISPLAY).getRealSize(uk);
            int W = uk.x, H = uk.y;
            List<AccessibilityWindowInfo> ws = getWindows();
            Rect r = new Rect();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                w.getBoundsInScreen(r);
                // Status bar: jendela sistem selebar layar, menempel di atas, pendek.
                // Saat main game, ini baru muncul ketika status bar ditarik.
                if (r.top <= 0 && r.width() >= W * 0.8f && r.height() > 0 && r.height() < H * 0.2f) {
                    statusBar = true;
                    continue;
                }
                if (r.width() < W * 0.8f || r.height() < H * 0.6f) continue;
                // Hanya panel milik SystemUI (bukan tampilan screenshot, dll)
                String pkg = "";
                try {
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null && root.getPackageName() != null) {
                        pkg = root.getPackageName().toString();
                    }
                } catch (Exception ignored) { }
                if (!pkg.isEmpty() && !pkg.equals("com.android.systemui")) continue;
                // Layar PIN / pola / sandi: permintaan pengguna = pil disembunyikan (bawaan Poco saja).
                if (terkunci && adaTerlihat(w, ID_LAYAR_PIN)) { layarPin = true; statusBar = true; continue; }
                if (terkunci && !panelDiLayarKunci(w)) {
                    // Layar kunci: status bar-nya bagian dari jendela ini (bukan layar penuh).
                    kunci = true;
                    // Saran pengguna: selama ikon wajah Poco tampil (memindai / centang), pil menunggu.
                    if (adaTerlihat(w, ID_IKON_WAJAH)) ikonWajah = true;
                    statusBar = true;
                    continue;
                }
                buka = true;
            }
        } catch (Exception ignored) { }
        // Arah layar & aplikasi aktif: sinyal paling awal untuk buka/keluar game.
        // Ukuran layar sudah berubah saat animasi putar BARU mulai (bersamaan pulau Poco memudar).
        boolean miring = false, miringJendela = false;
        String aktif = paketAplikasiAktif();
        try {
            android.graphics.Point uk = new android.graphics.Point();
            ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                    .getDisplay(Display.DEFAULT_DISPLAY).getRealSize(uk);
            miring = uk.x > uk.y;
            miringJendela = miring;
            // Jendela aplikasi aktif yang memenuhi layar sudah berbentuk miring/tegak sebelum
            // sistem memutar layar (mis. game baru dibuka): pakai bentuknya, lebih cepat.
            Rect r = new Rect();
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive()) continue;
                w.getBoundsInScreen(r);
                if (Math.max(r.width(), r.height()) >= Math.max(uk.x, uk.y) * 0.9f
                        && Math.min(r.width(), r.height()) >= Math.min(uk.x, uk.y) * 0.9f
                        && r.width() != r.height()) {
                    miringJendela = r.width() > r.height();
                }
                break;
            }
        } catch (Exception ignored) { }
        panelBuka = buka;
        // Kondisi lain yang menyembunyikan pil dengan animasi yang sama seperti panel:
        // layar mati / AOD, dan aplikasi kamera di depan (pulau Poco juga tidak tampil).
        String alasan = buka ? "panel notifikasi" : layarPin ? "layar PIN"
                : ikonWajah ? "ikon wajah Poco tampil" : null;
        if (ikonWajah) wajahPernahAda = true;
        // Layar baru menyala di layar kunci: ikon wajah Poco baru terbaca ~0,2 detik kemudian.
        // Pil menunggu sebentar supaya tidak sempat muncul sekejap lalu hilang lagi.
        boolean nyala = pm != null && pm.isInteractive();
        long now = android.os.SystemClock.uptimeMillis();
        if (nyala && !layarNyala) waktuNyala = now;
        layarNyala = nyala;
        if (alasan == null && kunci && wajahPernahAda && now - waktuNyala < TUNGGU_WAJAH_MS) {
            alasan = "menunggu ikon wajah Poco";
            h.postDelayed(cek, TUNGGU_WAJAH_MS - (now - waktuNyala) + 20);
        }
        if (alasan == null && pm != null && !pm.isInteractive()) alasan = "layar mati";
        if (alasan == null && aplikasiKamera(aktif)) alasan = "aplikasi kamera " + aktif;
        // Jendela kamera sudah paling atas sebelum dianggap "aktif" (~0,4 detik lebih cepat).
        if (alasan == null) {
            String atas = paketAplikasiPalingAtas();
            if (aplikasiKamera(atas)) alasan = "aplikasi kamera " + atas;
            // Paling cepat: kamera mulai dipakai saat belum ada jendela aplikasi yang terbaca
            // (aplikasi kamera sedang dibuka; status bar sudah disembunyikan ~0,25 detik sebelum
            // jendelanya terbaca). Video call dll. tidak kena: jendela aplikasinya terbaca di atas.
            if (alasan == null && atas == null && !kunci
                    && android.os.SystemClock.uptimeMillis() - kameraDipakaiSejak < 2000)
                alasan = "kamera dipakai, aplikasi kamera dibuka";
        }
        // Baru dibuka, jendela aktif belum berganti (masih aplikasi sebelumnya / tak terbaca).
        // Begitu jendela aktif berganti (kamera atau aplikasi lain), jendela aktif yang dipakai.
        if (alasan == null && android.os.SystemClock.uptimeMillis() - kameraEventMs < 1500
                && (aktif == null || aktif.equals(aktifSebelumKamera))) alasan = "aplikasi kamera dibuka";
        IslandService s = IslandService.instance;
        if (s != null) {
            s.setLayarKunci(kunci);
            s.setShadeOpen(alasan != null, alasan);
            s.setInfoLayar(miring, miringJendela, aktif);
            s.setStatusBarA11y(statusBar);
        }
    }

    /**
     * Cari pulau Poco: elemen ber-ID "...island_view" (mis. big_island_view) milik
     * miui.systemui.plugin yang sedang terlihat. Hasil dikirim ke IslandService.
     */
    void bacaPulau() {
        boolean jendelaAda = false;
        Rect hasil = null;
        String desc = null;
        List<Rect> semua = new ArrayList<>();
        List<String> descs = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                CharSequence p = root.getPackageName();
                if (p == null || !PKG_PULAU.contentEquals(p)) continue;
                jendelaAda = true;
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.add(root);
                int batas = 300;
                while (!q.isEmpty() && batas-- > 0) {
                    AccessibilityNodeInfo n = q.poll();
                    String id = n.getViewIdResourceName();
                    // Pulau utama & gelembung aktivitas lain: "...island_view"
                    // (mis. big_island_view, small_island_view). Isinya tidak perlu ditelusuri.
                    if (id != null && (id.endsWith("island_view") || id.endsWith("expanded_view"))) {
                        if (n.isVisibleToUser()) {
                            n.getBoundsInScreen(tmp);
                            if (tmp.width() > 20 && tmp.height() > 20) {
                                semua.add(new Rect(tmp));
                                CharSequence cd = n.getContentDescription();
                                descs.add(cd == null ? id : cd.toString());
                                if (idBaru.add(id)) DebugLog.add("Elemen pulau Poco: " + id + " " + tmp.toShortString());
                            }
                        }
                        continue;
                    }
                    for (int i = 0; i < n.getChildCount(); i++) {
                        AccessibilityNodeInfo c = n.getChild(i);
                        if (c != null) q.add(c);
                    }
                }
            }
        } catch (Exception ignored) { }
        // Pulau utama = yang melingkupi kamera (tengah layar); sisanya gelembung.
        int cx = getResources().getDisplayMetrics().widthPixels / 2;
        int utama = -1;
        for (int i = 0; i < semua.size(); i++) {
            Rect r = semua.get(i);
            if (r.left <= cx && r.right >= cx) { utama = i; break; }
        }
        if (utama < 0 && !semua.isEmpty()) utama = 0;
        List<Rect> gelembung = new ArrayList<>();
        for (int i = 0; i < semua.size(); i++) {
            if (i == utama) { hasil = semua.get(i); desc = descs.get(i); }
            else gelembung.add(semua.get(i));
        }
        // Ada pulau BARU (bukan sekadar pulau lain yang hilang)?
        java.util.Set<String> sekarang = new java.util.HashSet<>(descs);
        for (String d : sekarang) {
            if (!pulauSebelum.contains(d)) { pulauBaruMs = android.os.SystemClock.uptimeMillis(); break; }
        }
        pulauSebelum = sekarang;
        String label = getString(R.string.app_name);
        for (int i = 0; i < descs.size(); i++) {
            String d = descs.get(i);
            if (d != null && d.startsWith(label)) {
                pulauKitaMs = android.os.SystemClock.uptimeMillis();
                // Pulau melebar jadi kartu (tinggi pulau biasa 107 px) = pengguna mengetuknya.
                Rect r = semua.get(i);
                IslandService sv = IslandService.instance;
                if (r.height() > 180 && sv != null) sv.pulauKitaDiperluas(new Rect(r));
                break;
            }
        }
        IslandService s = IslandService.instance;
        if (s != null) s.setPulauPoco(jendelaAda, hasil, desc, gelembung);
    }

    /** v28: kapan terakhir pulau Poco berisi notifikasi dari app KITA terlihat (uptime ms). */
    static volatile long pulauKitaMs;
    /** v28: kapan terakhir muncul pulau Poco BARU (gelembung kecil bisa tanpa nama app). */
    static volatile long pulauBaruMs;
    private java.util.Set<String> pulauSebelum = new java.util.HashSet<>();

    private final java.util.Set<String> idBaru = new java.util.HashSet<>();

    interface TerimaLayar { void terima(Bitmap b); }

    interface TerimaJendela { void terima(Bitmap b, Rect batas); }

    /**
     * Potret JENDELA pulau Poco saja (Android 14+), tanpa jendela pil kita di atasnya.
     * Dipakai untuk mendapat tampilan asli pulau Poco walau sedang tertutup pil kita.
     * batas = posisi jendela itu di layar. null kalau tidak bisa.
     */
    void ambilPulau(TerimaJendela cb) {
        if (Build.VERSION.SDK_INT < 34) { cb.terima(null, null); return; }
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || root.getPackageName() == null
                        || !PKG_PULAU.contentEquals(root.getPackageName())) continue;
                // Batas jendela penuh = batas elemen akarnya (getBoundsInScreen jendela hanya
                // area sentuhnya, bukan seluruh jendela).
                final Rect batas = new Rect();
                root.getBoundsInScreen(batas);
                takeScreenshotOfWindow(w.getId(), getMainExecutor(), new TakeScreenshotCallback() {
                    @Override public void onSuccess(ScreenshotResult r) {
                        Bitmap out = null;
                        try {
                            HardwareBuffer hb = r.getHardwareBuffer();
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                            if (hw != null) {
                                out = hw.copy(Bitmap.Config.ARGB_8888, false);
                                hw.recycle();
                            }
                            hb.close();
                        } catch (Throwable t) { out = null; }
                        cb.terima(out, batas);
                    }
                    @Override public void onFailure(int code) {
                        DebugLog.add("Potret jendela pulau gagal (kode " + code + ")");
                        cb.terima(null, null);
                    }
                });
                return;
            }
        } catch (Throwable t) {
            DebugLog.add("Potret jendela pulau tidak bisa: " + t);
        }
        cb.terima(null, null);
    }

    /**
     * Screenshot layar (Android 11+), dipotong setinggi 'tinggi' px dari atas.
     * Dipakai untuk meniru latar di sekitar pulau Poco. null kalau gagal
     * (misal aplikasi yang melarang screenshot).
     */
    static final java.util.concurrent.ExecutorService KERJA =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    void ambilLayar(int tinggi, TerimaLayar cb) {
        if (Build.VERSION.SDK_INT < 30) { cb.terima(null); return; }
        try {
            // Diproses di thread latar (menyalin layar penuh itu berat): animasi pil tidak tersendat.
            takeScreenshot(Display.DEFAULT_DISPLAY, KERJA, new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    Bitmap out = null;
                    try {
                        HardwareBuffer hb = r.getHardwareBuffer();
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) {
                            // Potong dulu bagian atas saja (jauh lebih cepat daripada menyalin layar penuh).
                            Bitmap atas = hw;
                            try {
                                atas = Bitmap.createBitmap(hw, 0, 0, hw.getWidth(),
                                        Math.min(tinggi, hw.getHeight()));
                            } catch (Throwable t2) { atas = hw; }
                            Bitmap sw = atas.copy(Bitmap.Config.ARGB_8888, false);
                            if (atas != hw) atas.recycle();
                            hw.recycle();
                            if (sw != null) {
                                out = Bitmap.createBitmap(sw, 0, 0, sw.getWidth(),
                                        Math.min(tinggi, sw.getHeight()));
                                if (out != sw) sw.recycle();
                            }
                        }
                        hb.close();
                    } catch (Throwable t) {
                        out = null;
                    }
                    final Bitmap hasil = out;
                    h.post(() -> cb.terima(hasil));
                }
                @Override public void onFailure(int code) {
                    h.post(() -> {
                        DebugLog.add("Screenshot gagal (kode " + code + ")");
                        cb.terima(null);
                    });
                }
            });
        } catch (Throwable t) {
            DebugLog.add("Screenshot tidak bisa: " + t);
            cb.terima(null);
        }
    }

    @Override public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        DebugLog.add("Aksesibilitas terputus");
        IslandService s = IslandService.instance;
        if (s != null) s.pasangUlangJendela();
        return super.onUnbind(intent);
    }
}
