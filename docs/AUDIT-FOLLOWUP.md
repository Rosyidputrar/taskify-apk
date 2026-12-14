# Tindak lanjut audit build & keamanan

Diperbarui: 2026-12-13 · branch `fix/audit-followup`.

Dokumen ini mencatat butir audit kecil yang **sudah** dikerjakan dan yang **sengaja ditunda**
beserta alasannya. Refactor besar tidak dilakukan di branch ini agar perubahan build/keamanan
tetap mudah ditinjau dan tidak bertabrakan dengan pekerjaan UI.

## Ringkasan status

| Butir | Status |
| --- | --- |
| Kunci API YouTube BotGuard hardcoded | Selesai — pindah ke `BuildConfig` |
| Fail-fast keystore merusak configuration cache | Selesai — validasi di task `validateReleaseKeystore` |
| Batas kompleksitas file/kelas raksasa | Parsial — batas didokumentasikan; pemecahan ditunda |
| Golden PNG 24 MiB di git | Didokumentasikan; tetap di repo |
| Kebersihan `docs/` + daftar tunda | Selesai |
| Sisa build kecil (URL Worker musik, AAB, `versionName`) | Selesai / tidak ada perubahan kode |

## 1. Kunci web YouTube (BotGuard)

`BotGuardTokenGenerator.kt` sebelumnya menyimpan `API_KEY = "AIzaSy…"` sebagai literal. Nilai itu
kunci klien web YouTube yang **publik** (dipakai banyak klien pihak ketiga, bisa dibaca dari APK
mana pun), bukan rahasia pengguna. Perubahannya:

- Nilai default dipindah ke `core/media/build.gradle.kts` → `BuildConfig.YOUTUBE_BOTGUARD_API_KEY`.
  Defaultnya **sama persis** dengan nilai lama, jadi perilaku pemutaran tidak berubah.
- Build tetap jalan tanpa environment variable. `YOUTUBE_BOTGUARD_API_KEY` hanya jalur override
  opsional bila kunci perlu diganti.
- `REQUEST_KEY` tetap konstanta di kelas yang sama karena juga kunci publik dan tidak diminta
  berubah.
- Komentar asal-usul (warisan ArchiveTune) dan risiko rotasi diperbarui di kode.

**Risiko:** kunci publik bisa dibatasi/dicabut Google kapan saja. Rotasi tidak bisa jarak jauh;
nilai baru harus ikut rilis APK. Bila mint PoToken gagal, pemanggil sudah lanjut tanpa token
(sebagian endpoint `youtubei` tetap bekerja), tetapi pemutaran bisa menurun sampai rilis baru.
Memindahkan kunci ke `BuildConfig` **bukan** perbaikan keamanan dan tidak menyembunyikannya dari
dekompilasi.

## 2. Fail-fast keystore & configuration cache

Sebelumnya `app/build.gradle.kts` membaca `gradle.startParameter.taskNames` dan membuka KeyStore
di fase konfigurasi. Itu membuat configuration cache (`org.gradle.configuration-cache=true`) tidak
bisa dipakai untuk build rilis.

Sekarang:

- Task `validateReleaseKeystore` memeriksa `RELEASE_KEYSTORE_PATH`, keberadaan berkas, password,
  alias, dan apakah kunci benar-benar bisa dibuka. Pemeriksaan KeyStore ada di `doFirst` (fase
  eksekusi), bukan konfigurasi. Nama ini dipakai agar tidak bentrok dengan task internal AGP yang
  juga bernama `validateSigningRelease`.
- Task itu menjadi prasyarat `preReleaseBuild` (agar gagal sebelum kompilasi) sekaligus
  `packageRelease` dan `bundleRelease` (agar tidak ada jalur paket rilis yang melewatinya).
- Build debug tidak menyentuh task ini; `assembleDebug` tetap bisa jalan tanpa keystore.
- Tanpa keystore, `assembleRelease` gagal dengan pesan:
  `Build rilis butuh keystore: isi RELEASE_KEYSTORE_PATH … Build debug tidak butuh ini.`

**Risiko:** build rilis lokal sekarang wajib menyetel env keystore (memang disengaja). CI harus
tetap mengisi keempat variabel; job uji asap memakai keystore sementara yang sudah ada.

## 3. Batas kompleksitas & file raksasa

Repo ini **tidak memakai detekt**; `ktlint` hanya memeriksa gaya (indentasi, urutan import,
spasi). Tidak ada aturan kompleksitas otomatis yang bisa “ditambahkan” tanpa memasang plugin baru
dan menangani utang lama. Karena itu batas berikut disepakati sebagai acuan review, bukan gerbang
CI:

| Ukuran | Batas untuk kode baru | Catatan |
| --- | --- | --- |
| Panjang berkas | target ≤ 800 baris, tinjau ulang di > 1.000 | berkas lama di bawah “diampuni” sampai dipecah |
| Panjang fungsi | ≤ 60 baris | kecuali tabel/DSL data yang jelas |
| Kompleksitas siklomatis | ≤ 15 | bila detekt ditambahkan, set ini jadi `complexity` threshold |
| Blok `@Composable` | ≤ 100 baris | pecah ke komponen privat bernama |
| Parameter fungsi | ≤ 6 | gunakan objek/state holder untuk sisanya |

Berkas besar yang sudah ada (per 2026-12-13):

| Berkas | Baris | Rencana pemecahan (ditunda) |
| --- | --- | --- |
| `core/media/.../MusicPlayer.kt` | 1.360 | pisahkan state machine pemutaran, sesi Media3/notifikasi, antrean tersimpan, seek/SponsorBlock, dan preferensi; sisakan fasad `MusicPlayer` |
| `app/.../ui/tools/ToolsScreen.kt` | 1.345 | satu berkas per alat + registri alat; pindahkan scaffold/route dan komponen bersama |
| `app/.../ui/shell/TaskifyApp.kt` | 1.349 | pisahkan graph navigasi, scaffold/dock/rail, overlay global, dan penanganan bagikan/pintasan |

Pemecahan sengaja **tidak** dilakukan sekarang: ketiganya sedang disentuh pekerjaan UI lain,
memiliki banyak state lintas fitur, dan refactor besar akan menutupi diff build/keamanan. Urutan
yang disarankan: `ToolsScreen` (paling terisolasi) → `TaskifyApp` (setelah navigasi stabil) →
`MusicPlayer` (butuh tes regresi pemutaran lebih dulu).

## 4. Golden PNG di git

`app/screenshots/` berisi **169 berkas PNG, ±24,1 MiB** (bukan 23 MB; angka berubah setiap golden
diperbarui). Berkas ini tetap di repo karena merupakan **baseline gerbang visual CI**:

- Job `roborazzi-goldens` merekam ulang screenshot di lingkungan CI lalu menjalankan
  `git status --porcelain -- app/screenshots`. Bila ada selisih, job gagal. Baseline harus tersedia
  di checkout yang sama agar `git diff` dan artifact bisa dibandingkan tanpa langkah unduh tambahan.
- Robolectric merasterisasi font berbeda 1–2 px antar-mesin; karena itu golden direkam di CI,
  bukan di laptop. Memindahkan baseline ke artifact/LFS menambah ketergantungan jaringan, retensi,
  dan autentikasi pada gerbang yang seharusnya deterministik.

Opsi yang dipertimbangkan bila repo membengkak:

1. **Git LFS** — checkout menarik isi PNG, `git diff --stat` tetap bekerja, tetapi CI butuh LFS
   checkout dan kuota storage; diff biner tidak lebih informatif.
2. **Artifact CI saja** — repo ringan, tetapi setiap verifikasi harus mengunduh baseline dari run
   sebelumnya; retensi artifact (7 hari) tidak cukup untuk baseline jangka panjang.
3. **Hibrida** — simpan subset kecil (mis. 10 layar inti) di git, sisanya artifact rilis.

**Keputusan sekarang:** tetap di git. Pemicu migrasi: ukuran > 50 MiB, clone/checkout terasa
lambat, atau kuota repo mendekati batas. Migrasi harus mengubah job golden sekaligus, bukan
memindahkan berkas diam-diam (itu akan memutus gerbang).

## 5. Kebersihan dokumentasi

- `docs/PERFORMANCE.md` dan `docs/DESIGN.md` diberi tanggal pemeriksaan (2026-12-13). Nilai
  interval worker (2 jam/6 jam/8 jam), debounce Markdown 80 ms, batas gambar 420 dp/1080×1440,
  palet, spasi (20/16/24/16/8 dp), bentuk (6/10/16/22/30 dp), dan lebar baca (760/840 dp) sudah
  dicocokkan dengan kode.
- `README.md` menjelaskan perintah rilis lokal, lokasi APK **dan AAB**, serta bahwa tanpa keystore
  build rilis gagal sebelum kompilasi. AAB tetap diunggah sebagai artifact dan aset GitHub Release;
  APK universal tetap dipakai uji asap dan unduhan langsung.
- URL Worker musik sudah tidak dipakai di kode. Sisa penyebutan di komentar `AppModule` dan
  `docs/PLAN.md` dihapus agar tidak ada referensi yang menyesatkan.

## 6. Butir yang sengaja ditunda

| Butir | Alasan ditunda | Prasyarat sebelum dikerjakan |
| --- | --- | --- |
| **Arsitektur modul** (memecah `core/data`, `core/store`, ketergantungan fitur) | Perubahan luas pada graph Gradle + repository/SQL; risiko regresi sinkronisasi tinggi dan tidak terkait audit build | Peta ketergantungan + tes integrasi PowerSync yang lebih cepat |
| **i18n** (ekstrak semua teks ke `strings.xml`) | UI masih satu bahasa (Indonesia) dan banyak teks dirangkai dari data; ekstraksi menyentuh hampir semua layar dan akan bertabrakan dengan pekerjaan UI | Feature freeze singkat + daftar istilah produk |
| **Pemecahan file raksasa** (`MusicPlayer`, `ToolsScreen`, `TaskifyApp`) | Sedang disentuh agen lain; refactor besar menutupi diff keamanan dan sulit ditinjau | Golden/tes regresi stabil; urutan di §3 |
| **Golden PNG ke LFS/artifact** | Gerbang visual CI bergantung pada baseline di checkout; migrasi butuh perubahan job | Ukuran > 50 MiB atau masalah clone/kuota |
| **Detekt / aturan kompleksitas otomatis** | Belum ada detekt; menambahkannya sekarang akan menghasilkan ratusan temuan lama dan gerbang merah | Baseline detekt + komitmen perbaikan bertahap |

## 7. Verifikasi branch ini

```bash
JAVA_HOME=/tmp/jdk21 ./gradlew :app:assembleDebug :app:assembleRelease   # dengan env keystore sementara
JAVA_HOME=/tmp/jdk21 ./gradlew :app:assembleRelease                    # tanpa env → gagal cepat
JAVA_HOME=/tmp/jdk21 ./gradlew ktlintCheck
```

Hasil persis tiap perintah dicatat di laporan serah-terima branch (bukan di dokumen ini agar tidak
basi saat CI berjalan).

## 8. Sisa temuan review kode (2026-12-14)

Review UI/UX (checklist Vercel Web Interface Guidelines) dan review konsistensi kode (prompt
code-reviewer) dijalankan pada diff PR ini. Temuan yang memblokir sudah diperbaiki di commit
`fix(review)` dan `chore(lint)`; butir berikut sengaja ditunda karena butuh perangkat/desain atau
refactor lintas modul:

| Butir | Bukti | Alasan ditunda |
| --- | --- | --- |
| Label tab dok terpotong pada font 160% di layar 320–360 dp | `Dock.kt:labelMaxWidth` menghitung budget dalam dp tanpa `fontScale` | Butuh verifikasi emulator 320 dp @1.6 + golden khusus |
| Titik sinkron & titik aktivitas Beranda hanya dibedakan warna | `TaskifyApp.kt` (dot 10 dp), `HomeScreen.kt` (dot 6 dp) | Perlu keputusan bentuk/ikon/legenda, bukan tambalan |
| Heatmap aktivitas membuat 182 fokus TalkBack | `ActivityHeatmap.kt` memberi `Role.Button` per sel | Perlu desain navigasi per minggu/bulan |
| Layar Pengaturan/Berkas/Notifikasi belum dibatasi `ContentWidth` di tablet | `LazyColumn(fillMaxSize())` di tiga layar | Verifikasi tablet + keputusan lebar per layar |
| FQN inline masih banyak (223 tempat) dan churn format | `TaskifyApplication.kt`, `AppModule.kt`, `TaskDetailSheet.kt` | Ganti bertahap saat file disentuh; hindari format massal |
| Wiring `AppModule` (SettingsViewModel 15 argumen) | `AppModule.kt:389-457` | Pindahkan ke feature module masing-masing + tes |
| `versionCode` punya dua sumber (VERSION_CODE & BUILD_NUMBER) | `app/build.gradle.kts:52-62` | Perlu verifikasi di runner; nilai CI saat ini sama |
| `MyTubeAuthStore` purge di `lazy` dan `commit()` sinkron | `MyTubeAuthStore.kt:53-61,140-142` | Pindahkan ke `prepare()` di IO; verifikasi pemanggil |
| Notifikasi pengingat menawarkan "Selesai" untuk tugas berulang | `ReminderNotifier.show()` vs `TodayWidget` | Perlu keputusan produk (aksi "Buka" untuk berulang) |
| Duplikasi dialog hapus & notifier | `ListDialog.kt:107-121`, `ReminderNotifier.kt:78-121` | Refactor tanpa tes UI berisiko; jadwalkan bersama perubahan a11y |
| `ChatTypeStore` (SharedPreferences) di paket UI | `ui/tools/ChatTypeStore.kt` | Pindahkan ke `core/store`/`app/data` bersama aturan persistensi |
