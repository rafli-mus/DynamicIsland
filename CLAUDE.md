# Dynamic Island untuk Poco F7: panduan untuk Claude Code

Pemilik proyek berbahasa Indonesia, jadi selalu balas dalam **Bahasa Indonesia** yang santai dan jelas.
Pengguna bukan programmer. Jelaskan langkah yang perlu ia lakukan di HP dengan singkat dan konkret.

## Tujuan
Aplikasi Android (Java, tanpa library tambahan) yang membuat pil hitam ala Dynamic Island iPhone
di sekitar kamera depan **Poco F7 (HyperOS 3, Android 16, layar 1280x2772)**. Pil ini harus hidup
berdampingan dengan **Hyper Island bawaan Poco**, dan pengguna ingin hasilnya "perfect":
ukuran, posisi, warna, dan animasi harus terasa menyatu dengan pulau asli Poco.

## Perilaku yang diinginkan (sudah disepakati pengguna)
0. **Prinsip utama (permintaan pengguna)**: kita "membantu Poco" menambahkan pulau ke semua aplikasi.
   Semua animasi & perilaku HARUS sama dengan pulau Poco asli. Pergantian isi apa pun =
   menyusut ke titik kamera dulu, lalu tumbuh pegas ke bentuk baru (seperti HyperOS).
   Titik di kamera TETAP BERCINCIN (lingkaran kecil bertepi terlihat ~0,2 detik), kecuali saat panel
   ditarik. Tanpa cincin titik hitam tak terlihat di lubang kamera = terlihat "tidak ada animasi".
1. **Diam**: pil hitam kecil (100x35 dp) di sekitar kamera, ukurannya TETAP. Kalau ikon status bar
   sampai dekat kamera (mis. ikon senyap), ikon yang tidak muat DISEMBUNYIKAN seperti HyperOS dengan
   pulau Poco (pengguna menunjukkan screenshot: pulau tetap, ikon link hilang). `perbaruiTutupDiam()`:
   TutupIkon permanen, latar diperbarui tiap 3 detik / ganti aplikasi; dilepas saat panel, layar penuh,
   berputar, pulau Poco (LANGSUNG, tanpa animasi: jendelanya di atas pulau Poco, animasinya
   menimpa isi pulau). Penutup lama saat diperbarui disimpan di `tutupDiamLama` & selalu ikut dilepas.
   Tanpa jarak tambahan di sisi pil (ikon hotspot normalnya hanya 4 px dari pil).
   Penutup disiapkan 220 ms setelah pulau Poco hilang (`siapkanTutupDiamAwal`), jendelanya di BAWAH pil
   (pil dipasang ulang selagi titik/tak terlihat), lalu ikon bergeser keluar tepat saat pil tumbuh.
   Kalau penutup dipotong di tepi pil, ikon terlihat "bertindih" dengan pil yang tumbuh (pengguna protes).
   Posisi ikon bisa bergeser 1-2 px saat HyperOS merapikannya (`dekat()`). Screenshot terlalu rapat
   ditolak (kode 3): coba lagi 380 ms kemudian.
   v27: SATU jendela penutup permanen (`tutupTetap`) dipasang SEBELUM pil (selalu di bawah pil);
   isinya diganti (`isiUlangDengan`), dijeda saat panel dibuka (gambar disimpan, dipakai lagi saat
   panel ditutup, muncul memudar 220 ms). Sesaat setelah panel ditutup ikon status bar terbaca KOSONG
   (~0,1 detik): jangan dianggap "muat" (`waktuPanelTutup`). Pil di screenshot dihapus dari salinan
   ikon & latar (`setPil`), kalau tidak cincin pil tersalin jadi bayangan ")". Pemrosesan screenshot
   di thread latar (`IslandA11y.KERJA`), hardware bitmap dipotong dulu sebelum disalin.
   Notif: titik kamera menunggu (maks 0,3 detik) sampai gambar ikon siap, supaya ikon bergeser
   BERSAMAAN dengan pil tumbuh.
2. **Notifikasi asli** (chat, DM, email, dari aplikasi apa saja): pil melebar seukuran pulau Poco
   (195x35 dp), ikon aplikasi di kiri dan judul (nama pengirim) di kanan, tampil 5 detik (v27.6, dulu 7).
   **Bisa ditekan** untuk membuka sumber notifikasinya, lalu kembali ke pil kecil.
   Notifikasi senyap, ongoing, layanan latar, sistem, dan ringkasan grup diabaikan.
3. **Saat Hyper Island Poco aktif**, pil kita mengalah: menyusut ke kamera, lalu pulau Poco tumbuh.
   Pemicunya: cas dicolok (sekilas), mode senyap/getar/dering (sekilas), Bluetooth/TWS tersambung
   (sekilas), hotspot **hanya kalau ada perangkat tersambung** ("1 perangkat"), transfer file
   (Xiaomi Share), timer/stopwatch, perekam suara, telepon, senter, musik/media diputar,
   navigasi, dan ojol/pengantaran (focus notification `miui.focus.*`).
   Untuk pemicu sesaat (cas, mode senyap, Bluetooth) pil menyusut SEBELUM pulau Poco muncul
   (`antisipasiPoco()`; batal setelah 1,2 detik). Juga untuk notifikasi BARU pembuat pulau
   (`bakalPulauPoco()`: musik, timer, telepon, navigasi, perekam, miui.focus) dan senter.
   Pulau Poco muncul ~0,1 detik setelah mode senyap, tapi ~1,4 detik setelah notifikasi musik (tunggu 2,5 detik).
   Susut antisipasi harus ~110 ms, cincin ikut pudar.
   Tanpa antisipasi (pulau sudah tumbuh): pil langsung lebur tanpa cincin (jangan menempel di atasnya).
   "Pulau Poco bisa dibaca" disimpan permanen (prefs `pulau_terbaca`) supaya antisipasi jalan setelah restart.
   Setelah pulau Poco menyusut ke kamera, pil kita tumbuh dari kamera.
4. **Chat masuk saat pulau Poco aktif**: pil kita tampil 7 detik **di atas** pulau Poco
   (ukuran sama), bisa ditekan, lalu memudar dan pulau Poco terlihat lagi. Ini sudah terbukti jalan di v11.
5. **Layar penuh (game/video)**: pil sembunyi, lalu muncul lagi (kecil) saat status bar ditarik dari atas.
   Chat masuk saat status bar sedang terlihat: pil melebar, hitung mundur DITAHAN selama status bar
   terlihat, lalu kembali kecil saat status bar hilang. Chat yang masuk saat layar penuh disimpan;
   begitu status bar ditarik, pil langsung melebar menampilkan chat terakhir itu. Ada aktivitas
   Poco: ikuti aturan pulau Poco. (Status bar terlihat > 5 detik = sudah keluar dari game.)
   Setelah status bar hilang, chat masih tampil 3 detik (SISA_GAME_MS) lalu mengecil ke kamera.
   Di game, gelembung Poco tiruan tetap di samping pil kita dan ikut mengecil bersamanya.
   Layar berputar saat chat tampil: jendela chat dilepas lalu chat ditampilkan ulang di orientasi
   baru; kembali tegak = sesi game selesai (hitung mundur normal lagi).
   Panel notifikasi biasa (HP tegak) TIDAK menahan: pil mengecil ke kamera seperti pulau Poco.
   Pulau Poco 3 aktivitas = pulau utama + 1 gelembung terlihat: keduanya ditutup & mengecil ke
   kamera, pil chat di posisi pulau utama, gelembung kembali di sampingnya.
6. **Panel notifikasi ditarik**: seperti Poco, isi memudar, pil menyusut jadi titik (~22 dp)
   lalu hilang ke dalam kamera (sekitar 0,35 detik). Saat panel ditutup, titik tumbuh lagi jadi pil.
   Pulau Poco mengikuti jari secara bertahap. Punya kita saat ini hanya bereaksi ke status buka/tutup.
7. Setelah HP restart, pil muncul sendiri setelah HP dibuka kuncinya.

## Ukuran hasil pengukuran (dari screenshot & video layar HP pengguna)
- Pulau Poco: lebar ~195 dp, tinggi ~35 dp, tepi atas ~9 dp dari atas layar, tengah horizontal.
- Garis tepi pulau Poco: rata, abu-abu ~rgb(60,60,60), tebal ~1 dp. Isi hitam pekat #000.
- Teks pulau Poco (misal "1 perangkat"): putih, ~15 sp, medium, rata kanan. Ikon di kiri.
- Animasi panel (video 20 fps): isi pudar 1 frame, lalu menyusut ke titik dalam ~7 frame (~350 ms).
  Saat panel ditutup: titik bertepi, lalu pil, lalu lebar penuh, dan isi muncul (~200 ms).

## Struktur kode (`app/src/main/java/com/kamu/island/`)
- `IslandService.java`: NotificationListenerService. Semua logika: jendela pil, animasi,
  deteksi pulau Poco (`alasanPoco()`), filter notifikasi (`alasanTolak()`), layar penuh, panel, log.
  Pengaturan ukuran/durasi ada di konstanta paling atas.
- `IslandA11y.java`: AccessibilityService (opsional tapi disarankan). Memberi jendela
  `TYPE_ACCESSIBILITY_OVERLAY` dan mendeteksi panel notifikasi lewat `getWindows()`
  (jendela TYPE_SYSTEM besar milik `com.android.systemui`).
- `PeekKamera.java` (v13): chat saat pulau Poco aktif. Satu jendela aksesibilitas berukuran TETAP
  yang menggambar sendiri (tanpa ubah ukuran jendela per frame): latar tiruan dari screenshot
  aksesibilitas (gradasi warna kiri-kanan pulau, bentuk kapsul) supaya pulau Poco di bawah
  "hilang", potongan pulau Poco untuk frame pertama, pil yang mengecil ke lubang kamera
  (67x66 px, tengah y=83,5 px) lalu membesar seperti pegas. Juga mode "gelembung" (opsional,
  dipilih di layar aplikasi, disimpan di SharedPreferences "pengaturan" kunci "mode_chat_poco").
  Kurva HyperOS terukur: menyusut eksponensial k~12/detik; membesar pegas redaman 0,7 (~600 ms,
  kebablasan ~26 px pada lebar 622).
- `TutupIkon.java` (v16): penutup ikon status bar saat pil notif melebar.
- `IslandDrawable.java`: latar pil (hitam + garis tepi rata).
- `DebugLog.java`: log kejadian di memori, dibagikan dari layar aplikasi.
- `MainActivity.java`: tombol izin 1–3, status langsung, log, dan tombol "Bagikan log".

## Temuan penting (jangan diulang salahnya)
- **v12: pulau Poco bisa dibaca lewat aksesibilitas.** Jendela `DynamicIslandWindow` milik
  `miui.systemui.plugin`, elemen `miui.systemui.plugin:id/big_island_view` (content-desc misal
  "Sistem Android:2 perangkat"). Batasnya [333,31]–[947,138] px; cincin tepi digambar 4 px di luar
  kotak itu. Ini dipakai sebagai sumber utama "pulau Poco aktif" + posisi (butuh `flagReportViewIds`).
- **Ukuran pasti pulau Poco (px, 3,2 px/dp)**: luar 622x115, atas y=27, tengah x=640.
  Tepi = 2 px rgb(31) di luar + 2 px rgb(58) di dalam. Teks: tinggi angka 32 px (= 13 dp), ujung
  kanan teks 40 px dari tepi luar kanan. Tengah ikon 63 px dari tepi luar kiri.
- Gelembung aktivitas Poco kedua = `miui.systemui.plugin:id/small_island_view` (mis. perekam suara),
  di kanan pulau utama. Pil/chat kita tidak boleh menutupinya (`kotakChat()` membatasi lebar).
- **Layar penuh dideteksi dari jendela StatusBar lewat aksesibilitas** (selebar layar, menempel di atas,
  pendek). Status bar sementara di game (usap dari atas) TIDAK mengubah insets jendela detektor,
  jadi detektor insets hanya cadangan. Saat miring, usapan kedua saat status bar terlihat membuka panel.
- **Keluar dari game (miring ke tegak) saat pulau Poco tampil**: jendela Poco hilang ~1 detik selama
  layar berputar lalu muncul lagi. v14: `returnFromPoco()` saat game/layar penuh/baru berputar
  tidak langsung animasi kembali, tapi menunggu (`tundaKembali`, maks 1,5 detik) dulu.
  Pulau Poco juga hilang ~0,5 detik saat MASUK game: kalau pemicunya masih ada
  (`alasanCadangan()`, mis. hotspot tersambung), pil menunggu sampai 2 detik (`TUNGGU_PEMICU_MS`).
- **Masuk/keluar game tanpa pulau Poco (v14)**: sinyal tercepat = bentuk jendela aplikasi aktif
  (game sudah miring sebelum layar berputar) + DisplayListener + aplikasi aktif berganti saat miring
  (`setInfoLayar()`): pil memudar bersama status bar. Setelah tegak/status bar terlihat, pil
  TUMBUH DARI KAMERA (`tumbuhDariKamera()`), ukuran titik dipasang dulu, alpha jendela 1 frame
  kemudian (kalau bersamaan, 1 frame pil besar terlihat). Keluar game: status bar terbaca
  aksesibilitas ~0,9 detik sebelum layar berputar, jadi tunggu tegak (`sedangPindahAplikasi()`).
- **v15: semua pergantian seperti HyperOS = menyusut ke titik kamera lalu tumbuh pegas**
  (`susutLaluTumbuh()`/`tumbuhKe()`): diam ↔ notif, mengalah ke Poco (pil menyusut ke kamera
  saat Poco tumbuh), Poco selesai (pil tumbuh dari kamera). Menunggu pemicu Poco (`TUNGGU_PEMICU_MS`,
  tunggu di `tundaTampil`) hanya saat game/berputar dan kalau pulau Poco memang terlihat di sesi
  game itu (`pocoAdaDiGame`), supaya pil tidak telat muncul.
- **v17: ikon status bar saat pil notif melebar = seperti Poco asli**: jam & baterai DIAM, ikon di
  antaranya bergeser ke luar sambil kabur & memudar (kembali saat pil mengecil). Posisi dibaca lewat
  aksesibilitas (`IslandA11y.grupIkonStatusBar()`: id `clock`, `battery`, sisanya ikon). `TutupIkon.java`
  menutup tempat ikon asli dengan latar tiruan lalu menggerakkan potongan ikon dari screenshot.
  Jendelanya harus di BAWAH pil: pil dipasang ulang (`naikkanPil()`) saat jadi titik kamera.
  Cara "lubang" di jendela atas GAGAL (dua jendela tidak tergambar di frame yang sama).
  Debug: `am broadcast -a com.kamu.island.TES --ez dump_sb true` menulis isi status bar ke log.
  Hanya ikon yang menabrak pil lebar + 8 dp yang bergeser (`IslandA11y.ikonTertabrak()`); ikon yang
  muat tetap tampil (pengguna: di Poco tetap ada 1 sinyal + baterai saat pulau melebar).
- **Membuka aplikasi biasa: jendela status bar sempat tak terbaca aksesibilitas** (>200 ms). Jangan langsung
  dianggap layar penuh: harus dikonfirmasi insets detektor (`insetsSbTampil`), maks 1 detik. Insets
  juga sinyal PALING CEPAT masuk game (~0,45 detik sebelum aksesibilitas).
- Status bar ditarik di game: aksesibilitas baru tahu saat status bar mulai meluncur (~0,1 detik telat,
  tidak bisa lebih cepat). Pil meluncur turun bersama status bar (`turunBersamaStatusBar()`), bukan tumbuh.
- Keluar game: status bar tegak sudah tergambar saat `onConfigurationChanged`, tapi antrean main thread
  tertahan ~0,25 detik (panggilan aksesibilitas). Pil langsung ditampilkan dari `onConfigurationChanged`.
- Saat miring, ikon status bar jauh dari pil (layar 2772 px): jangan ditutup/digeser.
- **Status bar di game hilang sendiri ~2,2 detik setelah muncul**, tapi aksesibilitas baru melaporkan
  ~0,5 detik setelah animasinya selesai. Pil memudar dengan pengatur waktu (`PUDAR_INTIP_MS`),
  muncul lagi kalau status bar ternyata masih ada (`pulihIntip`).
- HyperOS kadang TIDAK menampilkan pulau hotspot walau notifikasi "2 perangkat terhubung".
  Karena itu, begitu aksesibilitas terbukti membaca jendela sistem, tebakan notifikasi tidak dipakai.
- **Chat di atas pulau Poco (v23)**: ikon status bar yang tertabrak juga bergeser (TutupIkon dipasang SEBELUM
  jendela PeekKamera supaya di bawahnya; dilepas di `selesaikanPeek`). Latar tiruan akhir peek diambil dari
  screenshot yang berisi pil chat kita: warna latar harus diambil DI LUAR pil chat (`hindari`), kalau tidak
  tepi pil chat tersalin jadi garis abu-abu. Tutup pulau Poco dilebarkan 5 px (cincin Poco bisa bergeser).
- Pulau musik (Spotify) lebih kecil (~347 px), jadi ikon status bar asli lebih dekat ke tengah.
- Saat HP miring, pulau Poco tampil di TENGAH ATAS layar (bukan di samping kamera), bisa dengan gelembung.
- Latar tiruan: HP tegak + status bar polos = gradasi kiri-kanan per baris. HP miring / latar bertekstur
  = pantulan gambar di bawah pulau, kecerahan per baris disamakan dengan latar asli (bayangan gelap
  status bar), dihaluskan antar baris. Tambalan dilebarkan 2 px supaya tepi halus Poco tertutup.
- Ukuran layar untuk deteksi panel harus sesuai arah HP (`Display.getRealSize`), bukan DisplayMetrics.
- Screenshot aksesibilitas (`takeScreenshot`, butuh `canTakeScreenshot`) ~100-150 ms, minimal
  jeda ~333 ms antar panggilan; gagal di aplikasi FLAG_SECURE, maka dipakai cara lama (memudar).
- **HyperOS menggeser pulau Poco ±4 px secara berkala (anti burn-in OLED)**, x maupun y.
  Pil kita ikut menggeser dari hasil baca aksesibilitas (`geserX/geserY`).
- **Jendela `TYPE_APPLICATION_OVERLAY` yang `FLAG_NOT_TOUCHABLE` dipaksa sistem tampil 80% opaque**
  (terukur dari screenshot: tepat 0,80). Di mode biasa, pil dibuat bisa disentuh supaya pekat.
- **Di mode biasa, jendela aplikasi ada di BAWAH pulau Poco**, sehingga tampilan "di atas pulau Poco"
  tidak terlihat. Mode aksesibilitas (`TYPE_ACCESSIBILITY_OVERLAY`) ada di atasnya dan pekat 100%.
- Deteksi hotspot: broadcast `WIFI_AP_STATE_CHANGED` tidak selalu sampai di HyperOS. Ada cadangan
  (reflection `isWifiApEnabled`, antarmuka jaringan). Jumlah perangkat dibaca dari angka di
  notifikasi hotspot ("Tidak ada perangkat..." = 0, "1 perangkat terhubung..." = 1).
- Tampilan screenshot HyperOS (`com.miui.screenshot`) sempat terbaca sebagai panel notifikasi.
  Sudah difilter dengan nama paket.
- Deteksi layar penuh memakai jendela detektor 1x1 px (alpha 0) + `WindowInsets.isVisible(statusBars())`.
  Ada pengaman supaya tidak pernah dianggap layar penuh sebelum detektor terbukti jalan.

## Build & tes (pakai ADB, HP tersambung USB)
- Build: `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`). Kalau Gradle wrapper
  belum ada, buat dulu (Gradle 8.7+, JDK 17 dari Android Studio). AGP 8.5.2, compileSdk 34.
- Install: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
  Kalau gagal karena beda tanda tangan (versi lama dibuild di CodeAssist), uninstall dulu
  `adb uninstall com.kamu.island`. Setelah itu izin 1–3 harus diberikan ulang oleh pengguna.
- Lihat layar: `adb exec-out screencap -p > shot.png` (lalu baca gambarnya).
  Rekam: `adb shell screenrecord --time-limit 10 /sdcard/rec.mp4` lalu `adb pull`, dan pecah jadi
  frame dengan ffmpeg kalau tersedia.
- Urutan lapisan jendela: `adb shell dumpsys window windows` (cari pulau Poco vs jendela kita).
- Notifikasi aktif: `adb shell dumpsys notification --noredact`.
- Log aplikasi:
  `adb logcat -s DynamicIsland` (DebugLog sudah meneruskan ke logcat dengan tag DynamicIsland).
- Simulasi: `adb shell cmd notification post -S bigtext -t "Tes" tag "Halo"` untuk notifikasi uji.
- Tarik panel simulasi: `adb shell input swipe 500 10 500 1400 1500` lalu `adb shell cmd statusbar collapse`.
- Mode tes (hanya build debug): `adb shell am broadcast -a com.kamu.island.TES --ez abaikan_poco true`
  membuat pil kita mengabaikan pulau Poco (pil kecil tetap tampil), supaya animasi bisa dites
  tanpa pengguna mematikan hotspot. `false` untuk mematikan; hilang sendiri saat layanan restart.
  `--es mode_chat_poco kamera|gelembung` mengganti mode chat saat pulau Poco aktif.
- Di Git Bash, set `MSYS_NO_PATHCONV=1` supaya `/sdcard/...` tidak diubah jadi path Windows.
  JAVA_HOME harus path Windows: `C:\Program Files\Android\Android Studio\jbr`.
- Jangan minta pengguna mencabut kabel USB saat merekam: kabel cas = kabel ADB, rekaman putus.
- Setiap rilis: naikkan `versionCode`/`versionName` di `app/build.gradle` dan teks versi di
  `MainActivity`.

## Cara kerja dengan pengguna
- Pengguna yang memicu kejadian nyata (hotspot + HP lain, chat dari teman, cas, game).
  Minta dengan jelas apa yang harus ia lakukan, lalu cek hasilnya sendiri lewat screenshot/rekaman ADB.
- Bandingkan selalu dengan pulau asli Poco (ukuran, posisi, warna, waktu animasi) dari screenshot,
  bukan dari tebakan.

## Riset HyperBridge (rencana v28, Bagian 1, 24-11-2026)
- HyperBridge (github.com/D4vidDf/HyperBridge, **Apache 2.0**: boleh ditiru/diadaptasi asal
  mencantumkan atribusi & lisensi) meneruskan notifikasi app lain ke pulau ASLI Xiaomi: ia memasang
  notifikasi BARU dari app-nya sendiri dengan extras `miui.focus.param` (JSON template pulau: bigIsland
  kiri/kanan, smallIsland, timeout, dll.) + bundle gambar (`miui.focus.pics`). Dibuat dengan library
  `hyperisland_kit` (Kotlin); kita cukup menulis JSON-nya sendiri di Java (tanpa library).
- Cek dukungan: `getprop persist.sys.feature.island`, `settings get system notification_focus_protocol`
  (3 = HyperOS 3), izin app: `content call --uri content://miui.statusbar.notification.public
  --method canShowFocus --extra package:s:<pkg>`. Izin "notifikasi unggulan" dibuka lewat
  `Settings.ACTION_APP_NOTIFICATION_SETTINGS`. ROM China butuh trik XMSF + Shizuku (ROM global tidak).
- Pulau Poco yang disembunyikan dengan geser TIDAK memberi callback; HyperBridge membatalkan
  notifikasinya sendiri setelah batas waktu.
- **Keputusan pengguna (24-11-2026): pendekatan A** = app KITA sendiri mengirim chat ke pulau asli
  Poco (focus notification). Pengguna TIDAK mau memasang/memakai app atau library orang lain
  (jangan sarankan pasang HyperBridge). Pil buatan sendiri (B) jadi cadangan.
- Data HP (ADB 24-11-2026): POCO F7 `25053PC47G` (onyx_global), HyperOS `OS3.0.303.0.WOLIDXM`,
  region ID (ROM global, tanpa trik XMSF), Android 16, `persist.sys.feature.island=1`, protokol pulau 3.
  `content call canShowFocus` dari adb shell ditolak (uid 2000); izin hanya bisa dicek dari dalam app.
- Kabel/port USB sempat terbaca "Unknown USB Device (Device Descriptor Request Failed)" = masalah fisik.
- v27.1 (A1): `PulauPoco.java` (cek dukungan/izin + `tes()` memasang pulau uji), tombol A/B/C di layar
  app. Butuh izin `POST_NOTIFICATIONS` (targetSdk 34).
- **A1 TERBUKTI (24-11-2026)**: pulau asli Poco tampil dari app kita (ikon kiri + judul kanan;
  `content` di textInfo kanan TIDAK terlihat, hanya `title`). Lebar pulau menyesuaikan isi
  (judul pendek: [257,31]–[1022,138] px). Pil kita otomatis mengalah (a11y membaca `big_island_view`,
  content-desc = nama app kita "Dynamic Island"). Saat pulau hotspot sudah aktif, pulau kita tampil
  sebagai gelembung `small_island_view` di sampingnya. Uji via ADB:
  `am broadcast -a com.kamu.island.TES --ez tes_pulau true`.
- **Lebar pulau asli = mengikuti panjang teks** (template sama dengan pulau hotspot). Supaya chat
  selebar pulau hotspot (622 px), `PulauPoco.samakanLebar()` menambah spasi (rata kanan) / memotong "…"
  sampai lebar teks = "3 perangkat" (15 sp medium). Hasil 614–622 px (font HyperOS sedikit beda).
  Kanan TANPA picInfo (varian 2); dengan gambar 1x1 + content pulau jadi terlalu lebar (~785 px).
  `maxSize` tidak berpengaruh.
- **v27.2 (A2)**: chat (non layar penuh) dikirim ke pulau asli (`kirimKePulauAsli()`), satu ID (7702),
  5 detik, ketuk = contentIntent asli. Cadangan: kalau 1,5 detik tidak terbaca di aksesibilitas
  (`IslandA11y.pulauKitaMs` / `pulauBerubahMs`) -> pil sendiri. Chat asli dihapus -> pulau ditutup.
  Pop-up (heads-up) WA TIDAK bisa diblok dari app; pengguna mematikan "Notifikasi mengambang" per app
  (tombol di layar app). Layar penuh/game masih memakai pil sendiri (Bagian 3).
- **Notif "Dynamic Island ditampilkan di atas aplikasi lain"** = notifikasi SISTEM untuk jendela
  `TYPE_APPLICATION_OVERLAY`. Penyebab terakhir: detektor layar penuh 1x1. v27.3: detektor juga
  `TYPE_ACCESSIBILITY_OVERLAY` saat aksesibilitas aktif (dipasang ulang di `pasangUlangJendela`) ->
  notifikasi hilang. Tanpa aksesibilitas notifikasi itu tetap ada (tidak bisa dihindari).
- **Recent apps**: `excludeFromRecents` + `finishAndRemoveTask()` di `onStop` (kecuali sedang membuka
  setelan dari tombol app). Terbukti: geser kartu / tombol X tidak mematikan proses (layanan terikat).
- **Proses mati (kill -9)** -> aksesibilitas masuk "Crashed services" (= "Tidak berfungsi" di Setelan)
  dan TIDAK pulih sendiri; layanan notifikasi juga tidak langsung bangkit. Pulih dengan menulis ulang
  `settings secure enabled_accessibility_services` (butuh WRITE_SECURE_SETTINGS) -> Bagian 2.
- **Bagian 3 (v27.4)**: pulau asli Poco TIDAK tampil di game layar penuh (dites
  CoC). `PilKamera.java` = pil kecil saat layar penuh; saat miring di TENGAH ATAS (permintaan pengguna:
  ikut pulau Poco miring = horizontal, y 27 px, tengah x), bukan di samping kamera. Pengaturan
  `mode_game` normal/kecil/sembunyi. Chat saat game (normal) = pil utama tengah atas 3 detik
  (`chatDiGame`). Selama sesi game chat tidak dikirim ke pulau asli. Cek pulau asli tampil memakai
  `IslandA11y.pulauBaruMs` (pulau BARU), bukan sekadar berubah.
- **v27.5: pengguna minta mode game = PERSIS Poco**: pulau Poco di game TIDAK tampil terus, hanya terlihat
  bersama status bar yang digeser turun (tengah atas). Bawaan sekarang `mode_game2` = "poco" (pil tak
  terlihat saat layar penuh, chat disimpan lalu tampil saat status bar ditarik; perilaku lama v14+).
  Pil kamera selalu tampil ("kecil") & chat 3 detik ("normal") hanya pilihan tambahan. Terbukti di CoC.
- **Prioritas pulau (`islandPriority`)**: 2 = chat hanya jadi gelembung ikon kecil di samping pulau
  hotspot; **1 = chat jadi pulau UTAMA** (selebar hotspot, dengan nama), hotspot pindah ke gelembung,
  lalu kembali sendiri (animasi asli HyperOS, terekam mulus). 3 = tidak tampil. Bawaan v27.7: 1.
  Debug: `am broadcast -a com.kamu.island.TES --ei prioritas N`.
- **Animasi pil kecil <-> pulau asli (v27.8, terekam 30 fps)**: HyperOS mulai menumbuhkan pulau chat
  0,25-0,4 detik setelah notifikasi (berubah-ubah) -> menebak waktu GAGAL (jeda kosong / bertindih).
  Solusi `antisipasiTitik()`: pil langsung jadi titik bercincin dan MENUNGGU; saat pulau terbaca,
  pil dibuat alpha 0 DULU lalu INVISIBLE 50 ms kemudian. Langsung INVISIBLE = animasi keluar jendela
  menampilkan gambar terakhir (cincin) ~0,3 detik di atas pulau asli (terbukti). Aksesibilitas baru
  melaporkan pulau saat sudah hampir penuh (~0,1-0,15 detik telat), baca tiap 16 ms tidak membantu.
  Balik: jeda pulau kita hilang -> pil tumbuh 120 ms (`JEDA_HILANG_KITA_MS`), pulau lain tetap 400 ms.
- **ID notifikasi bergantian (7702/7703)**: memperbarui ID yang sama saat pulau chat lama sedang menutup
  DIABAIKAN HyperOS (terbukti, cadangan pil sendiri sempat terpakai).
- **Bagian 2 (v27.9)**: setelah proses dimatikan (kill -9), HyperOS TIDAK menghidupkan app lagi
  (`appops MIUIOP(10008) AUTO_START: ignore`, ditolak). Aksesibilitas jadi "Crashed services" dan
  layanan notifikasi tidak tersambung; `requestRebind()` DIABAIKAN. `Penjaga.java`:
  aksesibilitas dinyalakan ulang via `Settings.Secure` (izin WRITE_SECURE_SETTINGS, sekali lewat
  `adb shell pm grant com.kamu.island android.permission.WRITE_SECURE_SETTINGS`; hilang kalau uninstall),
  layanan notifikasi dipaksa sambung ulang dengan mematikan+menyalakan komponen `IslandService`.
  Terbukti pulih <1 detik saat layar app dibuka; juga dicek saat layanan notifikasi tersambung & tiap 30 dtk.
  Autostart (op 10008) dibaca lewat refleksi `checkOpNoThrow`. Baterai = `isIgnoringBatteryOptimizations`.
  Log disimpan ke `files/log.txt` (bertahan saat proses mati), crash ditulis langsung dgn stack trace.
  WhatsApp memasang notifikasi yang sama 2x dalam ~20 ms: chat sama < 1,5 dtk tidak dikirim ulang.
  Foreground service cadangan TIDAK dibuat: layanan notifikasi sudah diikat sistem (tidak butuh FGS),
  dan notifikasi overlay sistem tetap muncul tanpa aksesibilitas apa pun caranya.
- **Autostart DINYALAKAN pengguna (24-11-2026)**: setelah kill -9, app hidup sendiri ~5 detik kemudian,
  aksesibilitas tersambung sendiri (tidak Crashed). Pil MENUNGGU aksesibilitas (maks 2 dtk) sebelum
  dipasang, supaya tidak sempat memakai jendela biasa (notifikasi sistem). Sistem kadang membuat
  IslandService 2x saat bangkit: instance lama dibereskan (`bereskan()`); terbukti selalu 3 jendela.
- **Bagian 4 (v27.10)**: notif dari chat yang SEDANG dibuka tidak ditampilkan (`chatSedangDibuka()` +
  `IslandA11y.chatTerbuka()`). Nama chat (diukur di HP pengguna): WA/WA Business
  `:id/conversation_contact_name` (juga grup); IG DM `:id/header_title` (+ `header_subtitle` = username;
  JANGAN `igds_action_bar_title` = akun sendiri di inbox); Telegram/Messenger tanpa ID -> TextView
  paling atas di header (top<360, left>150) HANYA kalau ada tombol "Kembali". Cocok kalau judul /
  judul percakapan / subteks sama, "Nama:..." atau "...@ Nama"; dinormalisasi (huruf kecil, tanpa '@',
  tanpa "(2 pesan)", tanpa tanda arah teks). Nama tak terbaca = notif tetap tampil. Terbukti dengan
  `am broadcast -a com.kamu.island.TES --es cek_chat "paket|judul|judulPercakapan"` (WA, IG, Telegram).
  Debug judul: `--ez dump_app true` (hanya area atas layar, bukan isi pesan).
- **Bagian 5 (v28.0, dites)**: pengaturan per app (`app_terlihat` = app yang pernah lolos filter
  + app chat terpasang; `app_mati` = dimatikan; dicek di `notifMasuk`). Pilihan ketuk pulau
  (`ketuk` = "buka" bawaan / "perluas": `enableFloat` & `isShowNotification` = true, efeknya di HyperOS
  belum diukur). Sisanya (ukuran, warna, animasi, 2 aktivitas, geser) otomatis dari pulau asli, perlu
  dicek di pemeriksaan menyeluruh: tap pulau -> chat terbuka, geser, panel dibuka, game, rotasi.
- Setelah pemeriksaan menyeluruh lolos: naikkan ke versi 28.0.
- **Ketuk pulau asli (diukur)**: HyperOS sendiri MELEBARKAN pulau jadi kartu (`expanded_view` berisi
  `big_island_view` tinggi ~200 px + `focus_title`/`focus_content` = baseInfo), ketuk kartu = contentIntent.
  Mode "buka" (bawaan): begitu pulau kita terbaca tinggi > 180 px -> `pulauKitaDiperluas()` kirim
  contentIntent + tutup pulau (terbukti membuka app). Mode "perluas": kartu berisi nama + pesan.
  `expanded_view` dihitung sebagai pulau (kalau tidak, pil kita muncul di atas kartu).
- Dua salinan IslandService bisa hidup bersamaan setelah pemulihan: `bersihkan()` melepas SEMUA
  (termasuk penerima siaran tes); `instance` hanya dikosongkan oleh salinan yang aktif.
- **v28.0 (24-11-2026)**: Bagian 1-5 selesai. Uji regresi: panel, chat, 3 jendela, tanpa crash.
- **v28.1 (24-11-2026): pil "naik" / berkedip di aplikasi biasa (screenshot 17.08 pengguna)**. Penyebab:
  (1) insets jendela detektor (TYPE_ACCESSIBILITY_OVERLAY) MACET "status bar hilang" -> tidak bisa jadi
  konfirmasi; (2) saat PINDAH APLIKASI aksesibilitas kehilangan status bar 380-500 ms padahal status bar
  tetap terlihat -> dianggap layar penuh -> status bar "ditarik di game" -> pil turun lalu `pudarIntip`
  menaikkannya keluar layar. Perbaikan: `cekLayarPenuhA11y` menunggu >= 650 ms (HANYA HP tegak) kalau aplikasi aktif
  berganti/null di sekitar itu (`waktuGantiAplikasi` dari `setInfoLayar`), 200 ms kalau aplikasi sama
  (layar penuh asli); layar penuh < 1,5 dtk di HP tegak = bukan game (`LAYAR_PENUH_PALSU_MS`);
  `pudarIntip` hanya saat HP MIRING (tegak: tunggu laporan a11y). Terbukti: 5x buka app 0 kedipan
  (861 frame), layar penuh Chrome (halaman tes data: URL + requestFullscreen) masuk/intip/keluar OK.
  Debug: `DEBUG_SB = true` menulis `[sb]` (insets, a11y status bar, aplikasi aktif) ke log.
  Sisa: masuk layar penuh di HP tegak, pil masih terlihat ~0,5 dtk setelah status bar hilang (a11y telat).
- JANGAN membuka chat pribadi pengguna lewat `adb input` untuk tes (pengguna keberatan). Pakai app
  non-pribadi (Setelan, Kalkulator, Chrome halaman tes) atau minta pengguna.
- "Notifikasi mengambang" dimatikan untuk 47 app (kecuali Telepon, Jam, app kita) lewat skrip
  uiautomator di halaman `APP_NOTIFICATION_SETTINGS` (force-stop `com.miui.notification` dulu, kalau tidak
  halaman app sebelumnya yang terbuka). Setelan ini tidak terbaca di dumpsys/settings.
- **v28.2 (25-11-2026): aturan tampil/sembunyi pil (permintaan pengguna)**:
  - Layar kunci = jendela SystemUI besar yang SAMA dengan panel. Bedakan dari isi: panel/pusat kontrol di
    layar kunci punya `notification_shade_shortcut_top` / `big_time` terlihat; layar kunci biasa punya
    `keyguard_root_view`. Layar kunci: pil tampil, status bar dianggap terlihat (tak ada jendela status bar).
    `cmd statusbar collapse` TIDAK menutup panel di layar kunci (usap ke atas).
  - Disembunyikan lewat jalur "panel" (`setShadeOpen(open, alasan)`): panel, layar mati/AOD
    (`!isInteractive`, sudah false saat layar kunci memudar ke AOD), aplikasi kamera.
  - Kamera: paket dari intent kamera (`com.android.camera`). Sinyal tercepat = `TorchCallback.onTorchModeUnavailable`
    (kamera dibuka; `AvailabilityCallback` TIDAK pernah terpanggil di HyperOS 3) + belum ada jendela aplikasi
    terbaca (jendela kamera baru terbaca ~0,45 dtk SETELAH status bar disembunyikan). Diabaikan kalau HP
    terkunci (buka-kunci-wajah memakai kamera depan). Lalu jendela aplikasi PALING ATAS (bukan aktif).
  - Buka kunci (USER_PRESENT, wajah/sidik jari/PIN): pil "Terbuka" + gembok membuka (`GembokDrawable`).
  - Buka-kunci-wajah: ikon wajah Poco (`miui_keyguard_face_unlock_view`, [569,132]-[711,228]) TIDAK bisa
    dihapus (SystemUI). Sempat dicoba: ikon wajah di dalam pil + ikon Poco ditutup tambalan screenshot.
    GAGAL & dibuang atas keputusan pengguna: ikon Poco beranimasi/bergeser keluar dari batas a11y (bekas
    terlihat di screenshot pengguna), layar PIN tak bisa di-screenshot. Pengguna juga TIDAK mau kotak besar.
    **Saran pengguna (dipakai)**: selama ikon wajah Poco terlihat (memindai ~5 dtk / centang menunggu usap),
    pil DISEMBUNYIKAN; setelah ikon hilang pil tumbuh dari kamera. Ikon baru terbaca ~0,2 dtk setelah layar
    menyala: kalau buka-kunci-wajah pernah terlihat, pil menunggu 400 ms setelah layar nyala (`TUNGGU_WAJAH_MS`).
    Reaksi gembok "Terbuka" saat kunci terbuka tetap ada.
  - Pulau asli Poco tidak menampilkan chat di layar kunci: di layar kunci chat langsung pakai pil sendiri.
  - Direct boot: layanan `directBootAware`, pengaturan & log di penyimpanan device-protected (`Pengaturan.java`;
    log di `/data/user_de/0/com.kamu.island/files/log.txt`, baca `run-as`). **TERBUKTI (25-11-2026)**: setelah
    restart, app hidup ~beberapa detik setelah boot, aksesibilitas tersambung, pil tampil di layar kunci
    SEBELUM buka kunci pertama (`sys.user.0.ce_available` kosong). Setelah restart tidak ada ikon wajah (PIN dulu).
  - ViewPropertyAnimator: `setStartDelay` MENEMPEL ke animasi berikutnya (ikon telat memudar) -> selalu reset.
  - Debug: `--ez dump_jendela true` = semua jendela + ID elemen terlihat + status keyguard.
  - Layar PIN/pola/sandi (`keyguard_security_container` terlihat): pengguna minta pil DISEMBUNYIKAN (bawaan
    Poco saja). Layar PIN FLAG_SECURE: screenshot (adb & aksesibilitas) hitam, warna latar tak terbaca.
    Usap ke atas (640,2500->1000) membuka layar PIN.
  - Logo: pengguna minta TRANSPARAN/kosong (adaptive icon, semua lapisan transparan).
  - Uji ulang 25-11-2026 (setelah restart): panel, pusat kontrol, chat (pulau asli), pindah app (tanpa kedip),
    layar penuh Chrome (halaman `data:` harus dibuka dengan `-n com.android.chrome/com.google.android.apps.chrome.Main`),
    kamera, layar PIN, layar kunci, buka kunci PIN -> "Terbuka": OK. `cmd audio set-ringer-mode` TIDAK memunculkan
    pulau Poco (pil menyusut lalu kembali setelah 1,2 dtk). Masuk layar penuh HP tegak: status bar hilang di
    sistem, a11y baru melapor +0,36 dtk, +0,2 dtk jeda pengaman = pil telat ~0,57 dtk (jeda tidak diubah:
    mencegah kedip pindah app). Debug: `--ez debug_sb true`.
