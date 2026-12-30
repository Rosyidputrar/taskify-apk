# Taskify Android

Versi Android native dari Taskify — Kotlin + Jetpack Compose, offline dulu, tersinkron dengan
webapp lewat Supabase + PowerSync. Rencana lengkap: [docs/PLAN.md](docs/PLAN.md).

## Build

Butuh JDK 21 dan Android SDK (platform 37).

```bash
./gradlew :app:assembleDebug      # APK di app/build/outputs/apk/debug/
./gradlew test                    # semua tes unit
./gradlew :app:recordRoborazziDebug   # rekam ulang tangkapan layar di app/screenshots/
```

### Konfigurasi server

Dibaca saat build dari environment variable (CI: GitHub Secrets) atau `local.properties`
(lokal, tidak di-commit). Tidak ada nilai yang disimpan di repo.

| Nama | Wajib | Fungsi |
| --- | --- | --- |
| `SUPABASE_URL` | ya | Auth & database |
| `SUPABASE_PUBLISHABLE_KEY` | ya | Kunci publik Supabase |
| `POWERSYNC_URL` | ya | Sinkronisasi offline |
| `TIKTOK_API_URL` | tidak | Unduh TikTok (kosong = disembunyikan) |
| `PUBLIC_WEB_ORIGIN` | tidak | Tautan publik Berkas & header `Origin` ke Worker |

### APK rilis bertanda tangan

APK rilis (`versionName` 1.0.0, `versionCode` = nomor run GitHub Actions) dibuat otomatis bila
empat secret ini diisi: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Buat keystore sekali saja dan SIMPAN BAIK-BAIK —
kehilangan keystore = pembaruan APK tidak bisa dipasang menimpa versi lama:

```bash
keytool -genkeypair -keystore taskify-release.jks -alias taskify -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 taskify-release.jks   # isi untuk secret RELEASE_KEYSTORE_BASE64
```

Langkah CI "Sidik jari sertifikat rilis" menulis SHA-256 sertifikat ke ringkasan run; itulah
nilai `sha256_cert_fingerprints` untuk `assetlinks.json` (lihat bagian App Link di bawah,
format huruf besar dipisah titik dua).

CI juga selalu menghasilkan APK debug yang ditandatangani kunci debug tetap
(`app/debug.keystore`, bukan rahasia), sehingga build debug berikutnya bisa dipasang menimpa yang
lama tanpa uninstall. Karena kunci itu publik, APK debug memakai paket terpisah
`com.rosyidputrar.taskify.debug` (nama "Taskify Debug", bisa `debuggable`): ia terpasang
berdampingan dengan versi rilis, tidak bisa menimpanya, dan tidak bisa membaca datanya.
**Untuk pemakaian sehari-hari pasang APK rilis.** APK debug versi lama (sebelum pemisahan paket)
memakai paket `com.rosyidputrar.taskify`; unggah dulu semua perubahan (Pengaturan › Sinkronisasi),
lalu uninstall sebelum memasang APK rilis.

### Unduh APK (GitHub Releases)

Setiap push ke `main` yang lulus tes unit, build rilis bertanda tangan, dan uji asap di emulator
otomatis diterbitkan sebagai **GitHub Release** (`v1.0.0-build.<nomor run>`) berisi satu berkas
`taskify-<versi>-build<N>.apk` — unduh di HP lalu pasang; versi baru menimpa yang lama tanpa
menghapus data. Bisa juga dipicu manual dari tab Actions (Run workflow, branch `main`). Butuh
keempat secret keystore rilis; tanpa itu job rilis gagal dengan pesan yang jelas.

### Uji asap APK rilis

Setiap push, CI membangun APK rilis (R8 full mode, sama persis dengan yang dibagikan) dengan
keystore SEMENTARA — tidak butuh secret keystore — lalu memasangnya di emulator Android 8.0
(API 26, minSdk) dan Android 14 (API 34). `tools/smoke-test.sh` membuka aplikasi lewat launcher,
shortcut (Tangkap/Cari/Kalender), Bagikan teks, ke latar & kembali, dan memutar layar; job gagal
bila proses mati atau ada `FATAL EXCEPTION` (logcat & screenshot terakhir jadi artifact
`smoke-api…`). Bisa juga dijalankan lokal ke emulator/HP yang terhubung:

```bash
tools/smoke-test.sh app/build/outputs/apk/release/app-release.apk
```

## Struktur

```
app/                 Gerbang (konfigurasi → masuk → MFA → database → PIN), shell navigasi,
                     Pengaturan (akun, keamanan, sinkronisasi), koordinator sesi
core/common          Utilitas murni: rupiah, UUIDv7, tanggal WIB, timestamp ISO, batas teks, hash
core/domain          Logika murni teruji JVM: aturan upload, rotasi brankas, gerbang MFA, PIN,
                     RRULE, Markdown, simpan otomatis, insight mood, periode & ringkasan Review, kripto Sandi (PBKDF2/HKDF/AES-GCM,
                     diuji dua arah melawan crypto.ts webapp), TOTP RFC 6238, generator, parser .env/JSON
core/store           Skema PowerSync (identik webapp) + repository Tugas, Tag, Beranda, Kalender,
                     Jurnal, Catatan, Keuangan, Vault, Lampiran, Berkas, Review, Sampah, Tautan, pencarian FTS5
                     — diuji di JVM
                     terhadap PowerSync sungguhan (SQLite + ekstensi PowerSync)
core/data            Database Android, Supabase client, connector upload
core/auth            AuthRepository (login, MFA aal2, ingat 30 hari), kunci PIN (Keystore)
core/designsystem    "Kertas & Tinta": palet, tipografi, kartu indeks, Dok
core/ui              Editor Markdown kertas bergaris + pratinjau native, indikator simpan, tag & tanggal,
                     heatmap aktivitas 26 minggu
core/files           Lampiran: presign Edge Function `files`, unggah R2 via WorkManager (outbox),
                     salinan offline, kompres foto, baca ZIP. Berkas publik: Edge Function `tempfiles`,
                     unggah streaming langsung dari content:// (sampai 1 GB) dengan progres & batal
core/sandi           Sesi brankas (DEK hanya di memori, kunci otomatis), ingat perangkat 30 hari
                     (kunci Android Keystore yang hanya terbuka lewat sidik jari / kunci layar),
                     papan klip yang dibersihkan sendiri, rotasi kunci atomik
core/media           Musik (Worker music-taskify + Media3: putar di latar, notifikasi, layar kunci; now-playing
                     satu panggilan, fallback otomatis opus → konverter MP3, seek hanya untuk direct/R2,
                     URL kedaluwarsa diminta ulang, arsip R2, SponsorBlock, volume rata, pewaktu tidur,
                     antrean tersimpan lintas proses, sesi 401 di-refresh sekali) dan TikTok (Worker
                     ttdl-taskify dengan header Origin); simpan unduhan ke Download/Taskify
core/ai              Klien AI: OpenAI-compatible (OpenAI, OpenRouter, Groq, Gemini, DeepSeek, Mistral, …)
                     & Anthropic, streaming SSE + pemanggilan alat, ambil daftar model, kunci API di Keystore
core/reminders       Pengingat tugas sebagai alarm lokal + notifikasi (Selesai / Tunda 10 mnt)
feature/auth         Layar Masuk, verifikasi dua langkah (kode & daftar QR), kunci PIN
feature/tasks        Tugas: quick add bahasa natural, subtask, prioritas, tag, daftar, RRULE, pengingat
feature/calendar     Kalender: grid bulan + strip minggu, agenda gabungan semua modul, kejadian virtual
feature/journal      Jurnal: rak entri, editor + penggeser mood, insight (grafik, sebaran, streak), templat
feature/notes        Catatan: grid staggered, catatan bebas / ditempel ke tanggal, sematkan, Sampah
feature/attachments  Bagian lampiran (foto/file) di Tugas, Jurnal, dan Transaksi
feature/vault        Vault Kode: snippet ber-template, project dengan versi ZIP, penampil isi ZIP,
                     berkas konfigurasi .env/JSON terenkripsi berversi (nilai tersamar, banding, pulihkan)
feature/files        Berkas: kuota 1 GB, unggah dengan masa berlaku, tautan publik (salin/bagikan,
                     privat, cabut & buat baru), ganti nama, unduh, hapus; halaman unduh publik
                     `/unduh/<token>` sebagai App Link tanpa login
feature/review       Review mingguan/bulanan: ringkasan kalimat, statistik + delta vs periode lalu,
                     grafik per hari dengan mood, kategori pengeluaran, sorotan, heatmap, tulis refleksi
feature/links        Bagian "Tertaut" (tautan silang dua arah) di Tugas, Jurnal, Catatan, Transaksi
feature/organize     Halaman Tag (ganti nama/warna, hapus, item per tag) dan Sampah lintas modul
                     (pulihkan, hapus permanen, kosongkan, bersih otomatis 30 hari setelah sinkron)
feature/media        Musik: Jelajah (beranda, tangga lagu Indonesia, rilis baru, mood & genre, radio
                     langsung), pencarian lengkap (hasil teratas, lagu, album, artis, playlist, podcast,
                     episode + saran ketik), halaman album/playlist/artis/podcast, link YouTube ditempel
                     atau dibagikan, mix radio, lirik bergulir, pengaturan kualitas; "Musik fokus" di Mode
                     Fokus. TikTok (ambil link, carousel foto, unduh video/foto/audio)
feature/sandi        Sandi: buat brankas + kunci pemulihan, buka/pulihkan, daftar sandi, kode 2FA dengan
                     cincin hitung mundur + riwayat, cek kunci cepat, generator, ganti master password
feature/finance      Keuangan: saldo & karusel dompet, 6 tab (Ringkasan, Transaksi, Anggaran, Berulang,
                     Hutang, Kelola), editor transaksi, grafik, ekspor CSV, transaksi berulang otomatis
feature/ai           Asisten AI: sesi chat lokal, streaming halus (per kalimat, fade-in), Markdown lengkap +
                     kode berwarna, alat baca & tulis data Taskify dengan konfirmasi
build-logic/         Convention plugin Gradle
tools/sandi-vectors  Skrip Node untuk membangkitkan & memverifikasi vektor uji kripto Sandi
```

### Alur saat aplikasi dibuka

1. Konfigurasi server kosong → layar penjelasan (bukan crash).
2. Belum masuk → layar Masuk (sapaan memakai nama tersimpan, bisa dimatikan).
3. Sesi belum aal2 → verifikasi dua langkah: kode authenticator, atau daftar authenticator baru
   (QR + tombol buka langsung di aplikasi authenticator). "Ingat perangkat ini 30 hari".
4. Database lokal disiapkan: bila akun berbeda dari pemilik sebelumnya, isinya dikosongkan dulu,
   lalu sinkronisasi PowerSync dimulai.
5. PIN aktif → layar kunci (5 percobaan → jeda 30 detik; Lupa PIN = verifikasi password akun).
   Selama PIN aktif, pratinjau Taskify di layar Terkini dikosongkan.
6. Keluar akun membersihkan SEMUA sisa di HP: database, lampiran, Sandi, unggahan Berkas, notifikasi
   yang tampil, kotak masuk Bagikan, PIN, dan widget — tiap langkah berdiri sendiri, sesi selalu keluar.

### Notifikasi & HyperIsland

- Semua notifikasi memakai satu kartu ([rancangan Figma](https://www.figma.com/design/c5iahNIMtQge3SJzjl3Jwi?node-id=14-425)): tab modul, gambar
  yang bergerak, angka besar, dan tombol. Kodenya di `core/data`: `NotificationCard` (isi & tampilan), `CardArt` (gambar), `HyperIsland` (data Xiaomi).
- HP Xiaomi dengan HyperIsland: kartunya tampil di island, panel, dan layar kunci. HP lain: di notifikasi yang dibuka, dengan tombol
  Android. Android 16+ non-Xiaomi memakai Live Update untuk yang berjalan. Pemutar musik tetap memakai kontrol media bawaan.
- "Sembunyikan isi" dan setelan layar kunci sistem berlaku untuk kartunya. Coba bentuknya di Pengaturan › Notifikasi › Coba tampilan.
- Aplikasi uji terpisah untuk resep island: `island/lab`.

### Widget, shortcut & aksesibilitas

- Sembilan widget layar utama ([rancangan Figma](https://www.figma.com/design/c5iahNIMtQge3SJzjl3Jwi)): **Hari ini**,
  **Tangkap**, **Fokus**, **Kebiasaan minggu ini**, **Satu kebiasaan**, **Keuangan**, **Mood**, **Jurnal**, dan **Catatan**.
  Dipasang dan diatur di **Pengaturan › Widget** atau lewat ikon di pojok widget. Selagi aplikasi tertutup data disinkronkan
  sekitar tiap 30 menit (`WidgetSync`). Uji di layar utama emulator: `tools/widget-test.py` (workflow Widget).
  Bila kunci PIN aktif, judul, isi, dan nominal tidak ditampilkan. Kodenya di `app/.../widget` (daftar: `WidgetKind`);
  tampilannya digambar `WidgetRenderTest` ke `app/build/outputs/widgets`, sumber gambar pratinjau `widget_preview_*`.
- Tekan lama ikon: Tangkap, Cari, Kalender, dan modul yang paling sering dibuka (shortcut dinamis).
- Aksesibilitas diuji otomatis (`AccessibilityTest`): setiap elemen yang bisa diketuk wajib punya
  nama untuk TalkBack, dan layar utama direkam pada ukuran huruf 160% (`a11y_font160_*.png`).
  Label tab, angka uang, dan ubin statistik mengecil sendiri alih-alih terpotong.

### Tema

Pengaturan › Tampilan: mode Terang/Gelap/Ikuti sistem, **palet warna**, dan **kontras** (Standar/Sedang/Tinggi).
- Palet siap pakai: Kertas & Tinta (desain asli), Laut, Hutan, Senja, Lavender, Sakura, Grafit, dan
  Material You (warna wallpaper, Android 12+).
- **Kustom** lewat Studio tema: warna dasar (contoh cepat, hue + kekuatan warna, atau hex), gaya palet
  (Seimbang, Cerah, Ekspresif, Kalem, Setia warna, Monokrom), dan "nuansa kertas" (permukaan krem/arang
  khas Taskify). Pratinjau terang & gelap langsung, plus strip palet tonal.
- Semua peran warna diturunkan dari satu warna dasar lewat ruang warna HCT (port material-color-utilities);
  warna modul diselaraskan ke warna utama dengan tone terkunci. ThemeEngineTest memeriksa setiap palet ×
  kontras × terang/gelap dan ratusan tema kustom dari warna ekstrem: teks/latar utama & warna modul ≥ 4.5:1.

### Mode Fokus & Beranda

- **Mode Fokus (Pomodoro)** — dari tombol *Mulai fokus* di kartu Fokus Beranda, tombol *Fokus* di
  detail tugas, atau tile Quick Settings *Fokus*. Fokus 15/25/45/60 menit → istirahat 5 menit,
  istirahat panjang 15 menit tiap 4 putaran. Checklist subtask tampil di layar fokus; layar tetap
  menyala selama hitung mundur.
- Tanpa foreground service: notifikasi berjalan memakai hitung mundur bawaan sistem dan akhir fase
  dibangunkan AlarmManager (Jeda/Lanjut, Lewati, Berhenti langsung dari notifikasi). Status disimpan
  sebagai jam dinding, jadi tetap benar walau aplikasi ditutup paksa.
- Opsional **Jangan Ganggu** selama fase fokus (perlu akses di Setelan sistem). Hanya dimatikan lagi
  bila Taskify yang menyalakannya.
- Riwayat fokus disimpan di tabel lokal `focus_sessions` (tidak disinkronkan; ikut terhapus saat
  Keluar) dan tampil di Review sebagai *Waktu fokus*.
- **Susun Beranda** (ikon di samping sapaan): urutkan atau sembunyikan pita minggu, Fokus, Ringkasan,
  dan Aktivitas; pilih ubin ringkasan (termasuk *Saldo semua dompet* dan *Masuk bulan ini*). Pita
  minggu menampilkan titik tugas/jurnal/catatan/transaksi per hari.
- **Pintasan di Hari ini**: baris kartu yang langsung membuka *isi* modul, bukan halaman depannya.
  - *Disematkan* (maks. 12): catatan, jurnal, snippet, project, konfigurasi, chat asisten, daftar
    tugas, dompet, tag, dan *tampilan cepat* (Tugas terlambat, Kode 2FA, Anggaran, Tulis jurnal, …).
    Sematkan lewat kartu "Tambah pintasan" (ada pencarian), menu ⋮ di layar isi (*Sematkan ke
    Hari ini*), atau tekan lama kartu "Lanjutkan".
  - *Lanjutkan* otomatis: isi yang terakhir dibuka di HP ini atau diubah, bisa dimatikan.
  - Tekan lama kartu → lepas / geser kiri-kanan; semuanya juga bisa diatur di Susun Beranda.
  - Disimpan di tabel lokal `home_pins` & `home_recent` (tidak disinkronkan; ikut terhapus saat Keluar).
  - Ubin ringkasan membuka tampilan yang relevan (mis. "2 terlambat" → filter Terlambat).

### Agen AI (MCP)

Pengaturan › Agen AI mengelola token agen lewat Edge Function `agents` (repo webapp, `docs/mcptaskify.md`).
Datanya hanya ada di server dan tidak ikut sinkron. Token asli hanya tampil sekali, tidak pernah disimpan di HP,
dan jendelanya memakai `FLAG_SECURE`.

### Jenis notifikasi

Semuanya diatur di Pengaturan › Notifikasi (per perangkat, jam WIB) dan disusun dari data di HP:

- **Aktivitas agen AI** (bawaannya mati): sekali sehari, dibaca dari server, jadi dilewati tanpa internet.
- **Ringkasan pagi**, **pengingat kebiasaan malam**, **ringkasan mingguan** (Senin): `DigestWorker`. Tidak
  tampil bila kosong atau sudah terlalu terlambat. Isi tersembunyi hanya menampilkan jumlah.
- **Batas kebiasaan** hampir habis / terlewati: pemakaian dibaca tiap jam, dan dimajukan bila jatahnya bisa
  tinggal 10 menit sebelum itu (`LimitWatch`).
- **Tagihan**, **anggaran**, **streak jurnal**: `ContextCheckWorker` dan `JournalNudgeWorker`.
- **Jam tenang** menunda tagihan & anggaran dan menahan peringatan batas. Pengingat tugas, Mode Fokus, dan
  notifikasi yang jamnya dipilih sendiri tetap tampil.

### HyperIsland (Xiaomi, HyperOS 3)

Mode Fokus dan transfer berkas tampil di HyperIsland lewat `core/data/HyperIsland.kt`. Resepnya dari aplikasi uji di
folder `island/` dan sudah tampil di HP Redmi. Percobaan dengan data `miui.focus.*` yang hampir sama tetapi lewat
notifikasi biasa, gaya progres Android 16, dan `setSilent` tidak tampil, jadi pertahankan foreground service dan
bentuk polosnya. HP lain tetap memakai notifikasi hidup.

### Notifikasi hidup

Mode Fokus (hitung mundur, ruas fokus & istirahat), pengingat tugas yang tenggatnya kurang dari 12 jam
(hitung mundur ke tenggat), dan transfer berkas (persen) meminta status *Live Update* Android 16+:
diutamakan di panel dan layar kunci, dengan kapsul di status bar bila sistem HP menampilkannya. Di bawah
Android 16 tetap notifikasi biasa. Format khusus HyperIsland Xiaomi sudah dicoba dan tidak dipakai:
tidak tampil di Redmi Note 13 Pro 5G, dan jalur resminya butuh persetujuan Xiaomi.

### Isi otomatis Sandi

Sandi bisa dijadikan layanan Isi Otomatis Android (Sandi → Pengaturan brankas → *Jadikan Sandi
layanan isi otomatis*).

- **Cocok berdasarkan alamat**: di browser dicocokkan dengan domain situs (persis, atau domain
  induk yang sama: `accounts.google.com` ↔ `google.com`); di aplikasi dengan paket
  (`androidapp://com.bca`) atau domain terbalik (`tokopedia.com` ↔ `com.tokopedia.tkpd`). Domain
  mirip seperti `google.com.evil.io` tidak dianggap cocok. Item lain bisa dipilih manual lewat
  *Cari di Sandi…*, dengan peringatan "Alamat tidak cocok" lebih dulu.
- **Brankas terkunci**: hanya baris *Buka Sandi* yang ditawarkan, tanpa isi brankas. Brankas dibuka
  dengan sidik jari / kunci layar (bila perangkat diingat) atau master password, lalu pilih item.
  Brankas yang sudah lewat batas kunci otomatis dikunci, bukan dipakai, walau Taskify di latar.
- **Simpan sandi baru**: setelah masuk di aplikasi lain, sistem menawarkan *Simpan ke Taskify
  Sandi*. Item dengan nama pengguna sama diperbarui; selain itu dibuat item baru. Saat terkunci,
  kredensial hanya dititipkan di memori proses sampai brankas dibuka.
- Jendela isi otomatis memakai `FLAG_SECURE` dan tidak muncul di Recents.

### Cek sandi bocor

Sandi › Pengaturan brankas › *Cek sandi bocor* mencocokkan semua sandi dengan Pwned Passwords. Hanya 5
karakter awal hash SHA-1 yang dikirim; pencocokan di HP, hasilnya hanya di memori sampai brankas
dikunci. Satu permintaan gagal = pemeriksaan dianggap gagal, bukan aman.

### Notifikasi & Kesehatan Digital

Dua modul yang membaca data perangkat. Datanya **hanya di HP ini** (tabel lokal, tidak pernah
disinkronkan), terkunci di balik PIN aplikasi (kunci tampilan, bukan enkripsi data), dan terhapus saat Keluar.

**Notifikasi** (izin *Akses notifikasi*; APK dari GitHub di Android 13+ perlu *Izinkan setelan terbatas* dulu)
- Lini waktu per jam, ringkasan + grafik 24 jam, pita hari sesuai masa simpan (1–30 hari), saringan
  kategori & "Perlu ditindak", per aplikasi, pencarian (juga di Spotlight).
- Percakapan beruntun digabung; geser kanan = jadikan tugas (tenggat dibaca dari teks), geser kiri =
  sembunyikan; detail: buka di aplikasi, jadikan tugas/catatan, catat transaksi, salin, kecualikan.
- **Draf transaksi** dari notifikasi bank & e-wallet (BCA, Livin', BRImo, BNI, BSI, Jago, SeaBank, blu,
  GoPay, OVO, DANA, ShopeePay, LinkAja, …): nominal, masuk/keluar, merchant, tebakan kategori; dompet
  diingat per aplikasi. Tidak pernah tersimpan otomatis — juga muncul sebagai kartu di Keuangan.
- **Paket**: status terakhir per resi dari marketplace & kurir.
- Kode OTP disensor; tingkat penyimpanan Lengkap / Judul saja / Hitungan saja; notifikasi berjalan
  diabaikan; spanduk + tips Autostart bila pencatat dimatikan sistem.

**Kesehatan Digital** (izin *Akses penggunaan*; data ±7 hari terakhir langsung diimpor)
- Waktu layar per hari & per aplikasi, berapa kali dibuka, buka kunci (+ jeda rata-rata), jam pertama
  HP dipegang (vs biasanya), jumlah notifikasi.
- *Sepanjang hari*: pita 24 jam aplikasi yang dipakai + titik notifikasi; ketuk jam untuk rinciannya.
- Mode Minggu: batang bertumpuk per aplikasi + rata-rata; detail aplikasi: per jam, riwayat 7/30 hari,
  daftar sesi. Jam pergantian hari bisa diatur (mis. 04.00); aplikasi bisa dikecualikan.
- *Istirahat dari HP*: jeda terpanjang 20.00–12.00, rumusnya sama dengan kebiasaan "Tidur (perkiraan)".
- *Mendengarkan* (memakai *Akses notifikasi*): waktu dengar, lagu & artis teratas, lewat aplikasi apa, dan
  berapa lama layar mati. Tidak dijumlahkan ke waktu layar. Dibaca dari sesi media sistem; hanya yang
  berbunyi ≥ 30 detik yang dicatat, dan hanya sejak fitur terpasang. Aplikasi video, sosmed, dan
  peramban tidak dihitung kecuali dipilih di pengaturan modul; di sana juga ada tombol mematikannya.
- Kartu *Sedang diputar* di Beranda mengendalikan pemutar aplikasi lain. *Buka di Taskify* membuka lagu
  yang sama persis bila id YouTube-nya diketahui (ArchiveTune); selain itu dicari dengan judul & artis.
- Disalin dari sistem tiap jam (WorkManager). Ubin di Beranda (Susun Beranda) & bagian di Review.

### Kebiasaan

Pelacak kebiasaan yang terisi sendiri; setiap hasil bisa dikoreksi manual per hari.

- **Dari data tersinkron** (dihitung langsung): menulis jurnal, tugas selesai, membuat catatan, dan
  *Disebut di tulisan* (kata kunci di jurnal, catatan, atau tugas selesai). Isi terkunci tidak dibaca.
- **Dari HP** (izin *Akses penggunaan*): sosmed, game, video, waktu layar, belajar (Mode Fokus +
  aplikasi belajar), dan doomscrolling (sosmed ≥ 20 menit tanpa jeda berarti). Kelompok aplikasi
  bisa diubah; aplikasi chat tidak dihitung sosmed.
- **Sumber lain**: panjang jurnal (kata), transaksi belanja, buka kunci HP, HP larut malam
  (23.00–04.00), dan tidur (jeda HP terpanjang 20.00–12.00; perkiraan).
- **Jadwal**: setiap hari, hari tertentu, atau sekian kali seminggu (rentetan dihitung per minggu).
- **Kekuatan** 0–100: rata-rata bergerak, waktu paruh 14 kesempatan; satu hari gagal tidak mengulang dari nol.
- **Wawasan** (dihitung di HP, tidak disimpan): tren, hari terberat, hubungan antar kebiasaan, mood
  jurnal, dan efek esok hari. Butuh ≥ 7 hari di tiap kelompok + uji-t Welch; pada data acak masih
  muncul wawasan palsu di ±8% percobaan, jadi kalimatnya tidak menyatakan sebab-akibat.
- **Saran target** dari 4 minggu terakhir; **pola di HP ini** (jam rawan, aplikasi penyumbang, perkiraan
  hari ini) hanya di layar rincian.
- **Privasi**: nama aplikasi, jam buka, dan kelompoknya tetap di HP. Yang disinkronkan (`habits`,
  `habit_days`) hanya satu angka per kebiasaan per hari per perangkat.
- Tanpa data (izin belum ada, HP mati) = "belum ada data", bukan tercapai.
- Batas terlewati: satu notifikasi senyap per kebiasaan per hari, dicek kira-kira tiap jam.

Server: migrasi `20261222000100_habits.sql` **dan** deploy ulang Sync Streams PowerSync (webapp
`docs/SETUP.md` §18) harus selesai sebelum APK ini dipakai.

### Catatan, Jurnal & Snippet: baca, bagikan, salin

- Catatan, entri jurnal, dan snippet yang sudah ada **dibuka di mode Baca/Lihat**; tombol mengambang
  **Ubah** untuk menulis. Item baru/kosong langsung di mode Tulis. Teks di mode Baca bisa diblok.
- **Bagikan**: kirim sebagai teks, atau berkas Markdown (.md), teks biasa (.txt), halaman web (.html),
  PDF A4 bertingkat halaman, dan **gambar PNG** (lembar kertas setinggi isi; isi sangat panjang dipotong
  rapi dengan saran memakai PDF). Jurnal menyertakan tanggal & mood, catatan bertanggal menyertakan tanggalnya.
- **Salin**: teks (tanpa simbol Markdown), Markdown, dan **gambar** — bisa ditempel di chat & dokumen.
- **Snippet**: bagikan sebagai berkas kode dengan ekstensi sesuai bahasa (.kt, .py, .sql, …), Markdown
  berpagar, atau **gambar kode** (jendela gelap, nomor baris, pewarnaan sintaks). Kode yang tampak berisi
  rahasia (token, password, API key) meminta konfirmasi sebelum dibagikan; salinannya ditandai sensitif.
- **Geser ke kiri** pada kartu catatan, jurnal, atau snippet → pindah ke Sampah, dengan **Urungkan**.
- Berkas bagikan hanya disimpan sementara di cache aplikasi (FileProvider), tanpa izin penyimpanan.

### Asisten AI

Pakai kunci API sendiri (*bring your own key*): pilih penyedia (OpenAI-compatible atau Anthropic),
isi base URL (ada preset), simpan kunci, lalu **Tes koneksi & muat model**.

- Kunci API dienkripsi Android Keystore dan tidak pernah ditampilkan lagi; bila Keystore gagal, kunci
  tidak disimpan sama sekali. Hanya HTTPS.
- Percakapan tersimpan **di HP ini saja** (tidak sinkron) dan terhapus saat Keluar. System prompt per
  percakapan, dengan variabel `{hari}` `{tanggal}` `{jam}` `{zona}`.
- Jawaban mengalir per kalimat/baris dengan fade-in (bukan per huruf), bisa dihentikan, diulang, atau
  pesan terakhir diubah. Markdown GFM lengkap: tabel, checklist, kutipan, tautan, kode berwarna + salin.
- **Akses data** mati secara bawaan dan dinyalakan per percakapan (dengan persetujuan). Saat hidup, asisten
  bisa *membaca* tugas, catatan, jurnal, dan keuangan (cari, daftar, ringkasan, saldo, anggaran) dan
  *membuat* tugas, catatan, atau transaksi — setiap tulisan tampil sebagai kartu yang harus kamu setujui
  dulu, dengan dompet/kategori/daftar yang sudah dicocokkan. Sandi, Brankas kode, dan Berkas tidak pernah
  bisa diakses. Isi pesan dan data yang dibaca alat dikirim ke penyedia yang kamu pilih.

### Pengaturan

Akun & nama tampilan, kunci PIN, verifikasi dua langkah (tambah authenticator cadangan, hapus —
yang terakhir tidak bisa dihapus karena MFA wajib — dan lupakan perangkat ini), notifikasi
pengingat, sinkronisasi & penyimpanan (perubahan yang ditolak server diumumkan lewat snackbar &
kartu di Beranda, bisa dicoba lagi per item / semua, disalin, atau dibersihkan),
ekspor semua data ke JSON (format sama dengan webapp, termasuk Sampah, jalan offline), tautan ke
Tag & Sampah, tampilan, dok, status konfigurasi server, dan versi.

### Backup Google Drive

Pengaturan › Backup Google Drive menyimpan salinan semua data ke folder "Taskify Backup" di Drive
pengguna, otomatis (harian/mingguan, WorkManager) atau lewat "Backup sekarang".

- **Terenkripsi sebelum dikirim**: `.tskbak` = kepala berkas + AES-256-GCM(gzip(JSON ekspor)), kunci
  dari sandi backup (PBKDF2-SHA256 600 ribu iterasi). Lupa sandi = backup tidak bisa dibuka. Di HP
  kuncinya dibungkus Android Keystore supaya jadwal tidak perlu bertanya.
- **Aman terhadap data tak lengkap**: backup menunggu sinkron awal, unggahan dicek ukuran & MD5, dan
  salinan lama baru dibuang (ke Sampah Drive) setelah yang baru terbukti utuh. 7 terbaru disimpan;
  tanpa perubahan data tidak ada unggahan baru.
- **Pulihkan** hanya menambah data yang hilang, tidak pernah menimpa. Bisa dari Drive atau berkas di
  HP (`.tskbak`, atau JSON "Ekspor"). Item terkunci (Sandi, konfigurasi, catatan/jurnal) dari kunci
  brankas lama butuh master password saat backup dibuat. Pengaturan akun dan tautan Berkas publik
  tidak dipulihkan.
- **Tidak termasuk**: isi file lampiran (tetap di server) dan data yang hanya ada di HP (chat AI, sesi
  fokus, riwayat notifikasi & pemakaian).

Penyiapan sekali di [Google Cloud Console](https://console.cloud.google.com/) (gratis; tidak ada
client id atau rahasia yang dimasukkan ke aplikasi):

1. Buat project, lalu **APIs & Services › Library › Google Drive API › Enable**.
2. **Google Auth Platform**: isi nama aplikasi & email, Audience **External**, lalu di **Data access**
   tambahkan scope `.../auth/drive.file` (tidak sensitif, tanpa verifikasi Google).
3. **Audience › Publish app** (status *In production*). Selama masih *Testing*, izin kedaluwarsa tiap
   7 hari dan backup otomatis berhenti.
4. **Clients › Create client › Android**: package `com.rosyidputrar.taskify` dan SHA-1 sertifikat
   rilis (tercetak di langkah CI "Sidik jari sertifikat rilis"). APK debug memakai package
   `com.rosyidputrar.taskify.debug` dan SHA-1 `app/debug.keystore`, jadi butuh client sendiri.

### Pencarian & Bagikan

- Spotlight (tarik dok ke atas — panelnya ikut tertarik mengikuti jari; atau Ctrl+K) mencari ISI tugas, jurnal, catatan, transaksi, snippet,
  dan project lewat indeks SQLite FTS5 lokal (trigger di tabel PowerSync, sama dengan webapp) —
  tetap jalan offline; tag ikut dicari.
- "Bagikan → Taskify" dari aplikasi lain: teks/tautan jadi tugas, jurnal, snippet, atau catat cepat;
  berkas jadi lampiran jurnal, struk transaksi, versi project (ZIP), snippet, atau Berkas publik;
  link TikTok langsung ditawarkan ke pengunduh.

### Tautan unduh publik (App Link)

`PublicFileActivity` menangani `https://<host PUBLIC_WEB_ORIGIN>/unduh/<token>` tanpa melewati
layar masuk/PIN (penerima tautan tidak perlu akun). Agar Android membukanya langsung di aplikasi,
origin web perlu menyajikan `/.well-known/assetlinks.json` berisi package
`com.rosyidputrar.taskify` dan sidik jari SHA-256 sertifikat penanda tangan APK. Tanpa berkas itu,
tautan tetap terbuka di browser (halaman webapp) dan aplikasi bisa dipilih lewat "Buka dengan".

### Passkey (masuk tanpa password)

Layar masuk punya tombol **Masuk dengan passkey**; passkey ditambah, diganti nama, dan dihapus di
Pengaturan → **Passkey**. Aplikasi memakai Credential Manager Android (Android 9+) dan API passkey
Supabase Auth (`supabase-kt` `auth.passkeys`). Setelah masuk dengan passkey, verifikasi dua langkah
tetap diminta bila akun mewajibkannya. Passkey **baru bisa dipakai setelah server disiapkan**:

1. **Supabase Auth → aktifkan passkey** dan atur WebAuthn (dasbor, atau `config.toml` untuk lokal):
   - `rp_id` = host webapp (host `PUBLIC_WEB_ORIGIN`, mis. `taskify.example.com`, tanpa `https://`);
   - `rp_origins` = origin webapp **dan** origin Android
     `android:apk-key-hash:<…>` — nilainya dicetak CI di ringkasan job *build* (langkah "Sidik jari
     sertifikat rilis") dan tampil di aplikasi: Pengaturan → Passkey → **Info server**. APK debug
     punya sertifikat lain → origin lain; daftarkan juga bila perlu.
2. **Domain `rp_id` menyajikan `/.well-known/assetlinks.json`** yang menaut aplikasi untuk kredensial,
   bukan hanya untuk tautan (`get_login_creds` wajib untuk passkey):

   ```json
   [{
     "relation": ["delegate_permission/common.handle_all_urls", "delegate_permission/common.get_login_creds"],
     "target": { "namespace": "android_app", "package_name": "com.rosyidputrar.taskify",
                 "sha256_cert_fingerprints": ["<SHA-256 sertifikat rilis, format AA:BB:…>"] }
   }]
   ```

Galat yang mungkin muncul dan artinya:
- *"Passkey belum diaktifkan di server"* (HTTP 404 / `*_disabled`): langkah 1 belum dilakukan.
- *"Passkey belum disiapkan di server untuk aplikasi ini"* (SecurityError / RP ID): `rp_id`,
  origin Android, atau `assetlinks.json` belum cocok.
- *"Belum ada passkey Taskify di perangkat ini"*: masuk dengan email dulu, lalu tambahkan passkey.

Font: Fraunces, Instrument Sans, JetBrains Mono (SIL Open Font License, lihat `licenses/`).
