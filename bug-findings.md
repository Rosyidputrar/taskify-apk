# Taskify APK — Hasil Bug Hunter

Audit source utama `app`, `feature/*`, dan `core/*` secara read-only. Tidak ada kode aplikasi yang diubah.

Hasil review kebenaran: **14 temuan awal → 13 valid, 1 false positive**. Severity setelah koreksi: **2 High, 4 Medium, 6 Low/Medium, 1 Low**.

---

## High

### 1. Rotasi kunci brankas Sandi lokal tidak di-rollback saat server menolak

**Severity:** High

**Lokasi:**
- `core/sandi/src/main/kotlin/com/rosyidputrar/taskify/core/sandi/SandiService.kt:291-323`
- `core/store/src/main/kotlin/com/rosyidputrar/taskify/core/store/sandi/SandiRepository.kt:157-200`
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/sandi/SandiPolicy.kt:88-95`
- `core/data/src/main/kotlin/com/rosyidputrar/taskify/core/data/SupabaseConnector.kt:83-104`

**Skenario pemicu / repro:**
1. Perangkat A membuka Sandi dan memulai ganti master password / kunci pemulihan.
2. Perangkat B mengubah salah satu baris brankas (item, catatan terkunci, atau versi konfigurasi) sebelum unggahan rotasi dari A tiba.
3. Server menolak RPC `apply_vault_rotation` dengan kode `23V01`/`23V02` (mis. `KEY_CHANGED`/`INCOMPLETE`).
4. `SandiService.rotate()` sudah menjalankan `repo.rekey()` secara lokal: `pw_keys` lokal sudah memakai `wrapped_key` baru, semua ciphertext sudah dienkripsi ulang dengan DEK baru, dan `vault.previousDek.destroy()` sudah dipanggil. Saat server menolak, kode hanya `session.lock()` lalu melempar error.

**Dampak:**
Server tetap memakai kunci lama, sedangkan perangkat lokal memakai kunci baru. Pesan error justru menyuruh pengguna membuka brankas dengan master password lama, padahal `pw_keys` lokal sudah berubah sehingga password lama gagal membuka brankas lokal. Baris baru yang ditulis dengan kunci baru akan ditolak server (`23V03`/stale key) atau tidak bisa dibaca perangkat lain. Kondisi lokal dan server divergen permanen.

**Akar masalah:**
Transaksi lokal `repo.rekey()` langsung di-commit sebelum jawaban server dipastikan; tidak ada jalur rollback atau rekonsiliasi ketika RPC rotasi ditolak. `SupabaseConnector` hanya mencatat operasi ke `upload_errors` dan menandai transaksi selesai, tanpa mengembalikan state lokal.

**Saran perbaikan:**
Jangan meng-unlock sesi dengan DEK baru / menghancurkan DEK lama secara permanen sebelum rotasi dikonfirmasi server; simpan snapshot `pw_keys` + ciphertext lama (atau DEK lama) untuk rollback lokal bila RPC ditolak, lalu pulihkan state lokal dan minta sinkronisasi ulang. Alternatif: staging perubahan lokal sampai server mengonfirmasi.

---

### 2. Pergantian akun tanpa logout tidak membersihkan state perangkat akun sebelumnya

**Severity:** High

**Lokasi:**
- `core/data/src/main/kotlin/com/rosyidputrar/taskify/core/data/TaskifyDatabase.kt:36-45`
- `app/src/main/kotlin/com/rosyidputrar/taskify/session/SessionCoordinator.kt:115-130`
- `app/src/main/kotlin/com/rosyidputrar/taskify/session/SessionCoordinator.kt:170-199`
- `app/src/main/kotlin/com/rosyidputrar/taskify/session/LogoutCleanup.kt:56-84`
- `app/src/main/kotlin/com/rosyidputrar/taskify/di/AppModule.kt:225-235,377-383`
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/mytube/MusicLoginRepository.kt:257-269`

**Skenario pemicu / repro:**
1. Pengguna A masuk dan memakai aplikasi: menyimpan API key AI, login YouTube Music, mengaktifkan PIN, memulai sesi Fokus, mengatur preferensi Notifikasi/Kesehatan Digital, dan memiliki draf Tangkap/kotak masuk Bagikan.
2. Sesi A berakhir tanpa tombol Keluar (token dicabut/kedaluwarsa sehingga aplikasi kembali ke `SignedOut`). Kondisi ini memang diantisipasi oleh komentar `TaskifyDatabase.prepareFor`.
3. Pengguna B masuk di perangkat yang sama.
4. `SessionCoordinator.open()` hanya memanggil `database.prepareFor(B)` yang mengosongkan database lokal (dan `onSessionOpen` hanya `dropForeignSettings` untuk backup), tetapi tidak memanggil `DeviceLeftovers.clear()`, `leftovers` cleanup, `musicLogin.logout()`, `music.wipe()`, `sandi.wipe()`, atau `trustStore.clear()`.

**Dampak:**
Data/preferensi milik akun A tetap ada untuk akun B: API key AI A (berpotensi dipakai/ditagihkan ke akun A), cookie/sesi YouTube A (B masih login sebagai A), sesi/notifikasi Fokus A, PIN A masih mengunci aplikasi, pengaturan modul Notifikasi/Kesehatan Digital (pemetaan dompet, pengecualian aplikasi, riwayat yang sudah diberitahukan), draf Tangkap/kotak masuk Bagikan, serta pilihan widget. Ini kebocoran privasi dan sisa state lintas akun.

**Akar masalah:**
Pembersihan menyeluruh hanya ada di jalur `logout()`. Jalur transisi akun tanpa logout (yang eksplisit diantisipasi untuk database) hanya membersihkan SQLite.

**Saran perbaikan:**
Deteksi perubahan `dbOwner` di `SessionCoordinator.open()` dan jalankan pembersihan sisa perangkat (minimal `leftovers.clear()`, `sandi.wipe()`, `trustStore.clear()`, `musicLogin.logout()`, `music.wipe()`, `notifications.cancelAll()`) sebelum membuka sesi akun baru, kecuali pemilik database sama.

---

## Medium

### 3. Mode “Ulang satu lagu” (repeat one) tidak memutar ulang audio

**Severity:** Medium

**Lokasi:**
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/media/MusicQueue.kt:324-331`
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/MusicPlayer.kt:301-309`
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/MusicPlayer.kt:690-697`
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/MusicPlayer.kt:766-789`
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/MusicPlayer.kt:1130-1140`

**Skenario pemicu / repro:**
1. Putar satu lagu, aktifkan repeat dua kali hingga `RepeatMode.One`.
2. Biarkan lagu selesai (`Player.STATE_ENDED`).
3. Listener memanggil `dispatch(YtEvent.Ended)`. Reducer melihat `nextPosition == position` dan `currentUrl != null`, lalu mengembalikan status `Playing`.
4. `effects()` hanya memanggil `load()` bila `status == Playing && loadedId != song.videoId`; `loadedId` masih sama dengan lagu saat ini, sehingga ExoPlayer tidak pernah di-reload/di-seek ke 0. Tidak ada `player.repeatMode` yang diset di mana pun.

**Dampak:**
Audio berhenti di akhir lagu meskipun antrean berada pada mode ulang satu. State UI malah menjadi `Playing`, sehingga tombol putar/jeda berikutnya menganggap lagu sedang berputar (`togglePlay` memanggil `player.pause()`), bukan memutar ulang. Pengguna harus memilih lagu lain atau seek manual.

**Akar masalah:**
Reducer `Ended` mengubah status menjadi `Playing` tanpa memicu `load()` untuk memulai ulang media di ExoPlayer, dan ExoPlayer sendiri tidak disetel `repeatMode = REPEAT_MODE_ONE`.

**Saran perbaikan:**
Saat `Ended` dengan `RepeatMode.One`, set status ke `Preparing` agar `load()` menjalankan `seekTo(0)`/memutar ulang, atau set `player.repeatMode = Player.REPEAT_MODE_ONE` dan sinkronkan dengan toggle repeat.

---

### 4. Respons radio lama menambahkan lagu radio lama ke antrean baru

**Severity:** Medium

**Lokasi:**
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/MusicPlayer.kt:648-661`
- `core/media/src/main/kotlin/com/rosyidputrar/taskify/core/media/MusicPlayer.kt:1090-1103`
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/media/MusicQueue.kt:312-317`
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/media/MusicQueue.kt:359-371`

**Skenario pemicu / repro:**
1. Mulai radio A sehingga lagu mendekati ujung antrean; `effects()` memanggil `moreRadio(cursorA)` dan job jaringan berjalan.
2. Sebelum respons tiba, pengguna memutar lagu/antrean atau radio B lewat `playQueue()`.
3. `playQueue()` tidak membatalkan `radioJob`; saat respons A datang, `dispatch(RadioPage(...))` dijalankan.
4. Reducer `RadioPage` tidak memeriksa apakah radio saat ini masih radio A; jika `state.radio == null`, ia tetap menjalankan `ContinueQueue("radio", songsA)` yang menambahkan lagu-lagu radio A ke antrean baru. Jika `state.radio` adalah radio B, cursor radio B justru ditimpa cursor halaman A.

**Dampak:**
Antrean pengguna terkontaminasi lagu dari radio/queue lama, urutan dan cursor radio menjadi salah, dan pemutaran bisa berpindah ke lagu yang tidak diinginkan.

**Akar masalah:**
`radioJob` tidak dibatalkan ketika antrean diganti, dan event `RadioPage` tidak membawa identitas/request token antrean asal sehingga respons basi tetap diterapkan.

**Saran perbaikan:**
Batalkan `radioJob` saat `SetQueue`/`playQueue` atau saat antrean berubah, dan tambahkan pengecekan generasi/radio (mis. token atau `playlistId`/`videoId` seed) sebelum menerapkan `RadioPage`.

---

### 6. Token pengingat pada quick-add di Hari ini, Kalender, dan Notifikasi diabaikan

**Severity:** Medium

**Lokasi:**
- `app/src/main/kotlin/com/rosyidputrar/taskify/ui/home/HomeViewModel.kt:200-206`
- `feature/calendar/src/main/kotlin/com/rosyidputrar/taskify/feature/calendar/CalendarViewModel.kt:114-120`
- `feature/notifications/src/main/kotlin/com/rosyidputrar/taskify/feature/notifications/NotificationsViewModel.kt:308-319`
- Bandingkan jalur benar: `feature/tasks/src/main/kotlin/com/rosyidputrar/taskify/feature/tasks/TasksViewModel.kt:98-113` dan `app/src/main/kotlin/com/rosyidputrar/taskify/ui/capture/CaptureViewModel.kt:87-95`.

**Skenario pemicu / repro:**
1. Di kartu catat cepat Beranda atau Kalender, ketik `ingatkan bayar listrik besok jam 9`.
2. `parseQuickAdd()` mengenali prefix `ingatkan` dan menghapusnya dari judul serta mengisi `parsed.remind = true`.
3. `HomeViewModel.quickAdd()` / `CalendarViewModel.quickAdd()` sudah meneruskan `priority` dan `tags`, tetapi `remindAt` tidak pernah diisi (`parsed.defaultRemindAt(dueDate)` tidak dipanggil).
4. `NotificationsViewModel.makeTask()` juga tidak meneruskan `remindAt`, `priority`, dan `tags`; selain itu `parsed.title` diabaikan karena judul tetap memakai `TaskHint.taskTitle`.

**Dampak:**
Tugas berhasil dibuat dengan tanggal/jam, tetapi alarm pengingat tidak pernah dipasang; pengguna mengira sudah membuat pengingat karena kata “ingatkan” dikenali dan dihapus dari judul. Pengingat yang dimaksud hilang diam-diam.

**Akar masalah:**
Pemanggil `parseQuickAdd` di Home/Calendar tidak meneruskan `defaultRemindAt()` ke `NewTask`; pemanggil di Notifikasi tidak meneruskan `remindAt`, `priority`, `tags`, serta mengabaikan `parsed.title`.

**Saran perbaikan:**
Gunakan satu helper pembuatan `NewTask` dari hasil `QuickParse` yang konsisten (termasuk `remindAt`, `priority`, `tags`) untuk semua jalur quick-add.

---

### 11. Batas 100 MB lampiran baru diperiksa setelah seluruh berkas disalin ke cache

**Severity:** Medium

**Lokasi:**
- `core/files/src/main/kotlin/com/rosyidputrar/taskify/core/files/PreparedFile.kt:29-39`
- `core/files/src/main/kotlin/com/rosyidputrar/taskify/core/files/AttachmentManager.kt:58-81`
- `app/src/main/kotlin/com/rosyidputrar/taskify/ui/share/ShareInbox.kt:91-124`

**Skenario pemicu / repro:**
1. Pengguna memilih berkas sangat besar (mis. video beberapa GB) lewat pemilih berkas/bagikan ke Taskify.
2. `FilePrep.copy()` menyalin seluruh isi `content://` ke `cache/incoming/<uuid>` dengan `input.copyTo()` tanpa batas ukuran. `AttachmentManager.prepareLocal()` juga menyalin `source.copyTo(raw)` tanpa batas.
3. `AttachmentManager.finish()` baru memeriksa `file.length() > MAX_FILE_BYTES` setelah salinan selesai, lalu menghapusnya. Jalur ShareInbox memakai `copyLimited` tetapi batasnya 1 GB per berkas/2 GB total, lalu masuk ke `prepareLocal()` yang menyalin ulang.

**Dampak:**
Penyimpanan internal perangkat bisa penuh sesaat, operasi lama berjalan di latar, dan aplikasi bisa gagal menyimpan data lain karena cache habis, hanya untuk menolak berkas yang seharusnya langsung ditolak.

**Akar masalah:**
Validasi ukuran dilakukan setelah penyalinan alih-alih saat streaming.

**Saran perbaikan:**
Batasi jumlah byte saat menyalin (seperti `copyLimited()` di ShareInbox): hentikan dan hapus file begitu melewati `MAX_FILE_BYTES`; gunakan `OpenableColumns.SIZE` hanya sebagai fast-fail, tetap batasi saat aliran.

---

## Low/Medium

### 7. Seri transaksi berulang yang sudah selesai tetap dihitung aktif di ringkasan bulanan

**Severity:** Low/Medium

**Lokasi:**
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/finance/FinanceModel.kt:168-171`
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/finance/SubscriptionGuard.kt:55-62`
- `core/store/src/main/kotlin/com/rosyidputrar/taskify/core/store/finance/FinanceRepository.kt:550-563,575-594`
- `feature/finance/src/main/kotlin/com/rosyidputrar/taskify/feature/finance/tab/PlanningTabs.kt:157-169,189-196`

**Skenario pemicu / repro:**
1. Buat transaksi berulang pengeluaran dengan `UNTIL`/batas akhir yang sudah lewat (atau selesaikan semua kejadian hingga `occurrenceAfter()` mengembalikan `null`).
2. `postOccurrence()`/`processDueRecurring()` hanya mengubah `next_run_on` menjadi `null`; `is_active` tetap `1`.
3. `monthlyNet()` dan `summarizeSubscriptions()` memfilter `it.active && kind == Expense` tanpa memeriksa `nextRunOn != null`.
4. Tab Berulang menghitung seri itu sebagai “aktif”, memasukkan nominalnya ke “bulanan bersih”, dan menampilkannya dalam burn rate/estimasi tahunan.

**Dampak:**
Angka aktif, arus kas bulanan bersih, dan estimasi biaya langganan tahunan menjadi terlalu besar secara permanen untuk seri yang sudah berakhir. Dampaknya terbatas pada ringkasan/estimasi, bukan integritas data transaksi.

**Akar masalah:**
Status berakhirnya seri tidak tercermin di `is_active` dan tidak diperhitungkan oleh kalkulasi `monthlyNet`/`summarizeSubscriptions`.

**Saran perbaikan:**
Filter seri berjalan dengan `nextRunOn != null` (atau set `is_active = 0` saat `next_run_on` menjadi `null`), lalu sesuaikan hitungan “aktif” di UI.

---

### 8. Race DEK usang pada penulisan item/konfigurasi/TOTP Sandi

**Severity:** Low/Medium

**Lokasi:**
- `core/sandi/src/main/kotlin/com/rosyidputrar/taskify/core/sandi/SandiService.kt:331-337` (`saveItem`)
- `core/sandi/src/main/kotlin/com/rosyidputrar/taskify/core/sandi/SandiService.kt:369-374` (`recordTotpUse`)
- `core/sandi/src/main/kotlin/com/rosyidputrar/taskify/core/sandi/SandiService.kt:415-427` (`createConfigFile`/`saveConfigVersion`)
- Pola serupa: `core/sandi/src/main/kotlin/com/rosyidputrar/taskify/core/sandi/LockedContentService.kt:49-61` (`save`)
- Bandingkan penjaga yang sudah ada di `core/sandi/src/main/kotlin/com/rosyidputrar/taskify/core/sandi/SandiService.kt:349-362` (`importItems`: `session.require(open.dek)` setelah enkripsi).

**Skenario pemicu / repro:**
1. Pengguna menekan Simpan item/tambah kode TOTP/simpan versi konfigurasi.
2. `open = session.require()` diambil lebih dulu, lalu enkripsi AES-GCM dijalankan di `Dispatchers.Default` menggunakan `open.dek` dan `open.ref`.
3. Di sela enkripsi dan penulisan DB, brankas terkunci otomatis atau kunci berubah/rotasi dari perangkat lain (`SandiSession.onKeyChanged` → `lock()`), atau pengguna merotasi kunci.
4. Fungsi tetap menulis ciphertext berlabel kunci lama ke DB tanpa memanggil `session.require(open.dek)` lagi.

**Dampak:**
Baris tersimpan dengan ciphertext berlabel kunci lama setelah brankas terkunci/berotasi. Auto-lock biasa tanpa perubahan kunci tidak membuat baris ditolak karena `ref` masih sama dan data tetap bisa dibuka setelah unlock; dampak penuh berupa tidak bisa dibuka dengan DEK baru dan/atau penolakan server sebagai stale key (`23V03`) baru terjadi bila kunci benar-benar berganti/rotasi bersamaan dengan operasi tulis.

**Akar masalah:**
Hanya `importItems()` yang memverifikasi ulang bahwa DEK sesi masih sama setelah enkripsi; jalur tulis lain tidak.

**Saran perbaikan:**
Panggil `session.require(open.dek)` (atau bungkus enkripsi + cek + tulis dalam satu gate/mutex yang sama dengan `session.lock()`/rotasi) sebelum menulis hasil enkripsi, untuk semua jalur tulis terenkripsi.

---

### 9. Password item Sandi, secret TOTP, dan password login disimpan di `rememberSaveable`

**Severity:** Low/Medium

**Lokasi:**
- `feature/sandi/src/main/kotlin/com/rosyidputrar/taskify/feature/sandi/SandiItemSheets.kt:223-228` (khususnya baris 226–227)
- `feature/sandi/src/main/kotlin/com/rosyidputrar/taskify/feature/sandi/SandiPanels.kt:310-312` (master password lama/baru/konfirmasi), `:336` (master password kunci pemulihan), `:137` (kunci TOTP di `QuickCheckSheet`)
- `feature/auth/src/main/kotlin/com/rosyidputrar/taskify/feature/auth/LoginScreen.kt:133-135` (password login)
- `feature/auth/src/main/kotlin/com/rosyidputrar/taskify/feature/auth/LockScreen.kt:215` (password akun dialog lupa PIN), `:250-251` (PIN setup)
- `feature/auth/src/main/kotlin/com/rosyidputrar/taskify/feature/auth/MfaScreen.kt:242,288` (kode TOTP)
- Bandingkan kebijakan di `feature/sandi/src/main/kotlin/com/rosyidputrar/taskify/feature/sandi/SandiGate.kt:120` yang sengaja tidak memakai `rememberSaveable` untuk master password.

**Skenario pemicu / repro:**
1. Buka editor item Sandi baru/lama, ketik password dan/atau kunci 2FA.
2. Rotasi layar atau proses activity dibuat ulang; Compose menyimpan nilai `password` dan `totp` ke `savedInstanceState` melalui `rememberSaveable`.
3. Hal yang sama terjadi pada kolom password layar login, dialog master password/kunci pemulihan Sandi, layar kunci/lupa PIN, dan input kode TOTP MFA.

**Dampak:**
Rahasia teks biasa (password situs, secret TOTP, master password, PIN, kode MFA, password akun) masuk ke Bundle `savedInstanceState` yang dikelola sistem (dapat ditulis ke state tersimpan aktivitas/proses), bertentangan dengan kebijakan aplikasi sendiri yang tidak menyimpan master password di Bundle. Ini terutama masalah hygiene `savedInstanceState`; meningkatkan risiko kebocoran rahasia lewat state sistem, crash dump, atau proses pemulihan.

**Akar masalah:**
`rememberSaveable` dipakai untuk field rahasia, padahal hanya perlu `remember` biasa atau penyimpanan terenkripsi.

**Saran perbaikan:**
Ganti menjadi `remember { mutableStateOf(...) }` untuk password/secret TOTP/password login, atau simpan hanya flag/ID non-rahasia di saved state.

---

### 10. Restore backup mendekompresi GZIP tanpa batas ukuran

**Severity:** Low/Medium

**Lokasi:**
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/backup/BackupFile.kt:119-133`
- `app/src/main/kotlin/com/rosyidputrar/taskify/ui/settings/backup/BackupViewModel.kt:192-211`
- `core/backup/src/main/kotlin/com/rosyidputrar/taskify/core/backup/BackupEngine.kt:143-147`
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/backup/BackupSnapshot.kt:24-46`

**Skenario pemicu / repro:**
1. Pengguna memilih berkas backup lokal ≤100 MB (batas `readLimited` hanya untuk ukuran berkas terenkripsi/terkompresi), atau mengunduh backup dari Drive yang tidak memiliki batas ukuran sama sekali.
2. `BackupFile.decrypt` memanggil `BackupFile.open` yang mendekripsi AES-GCM lalu menjalankan `GZIPInputStream(...).readBytes()` ke memori tanpa batas hasil dekompresi.
3. `BackupSnapshot.parse` kemudian mengubah seluruh byte menjadi `String` dan pohon JSON (`JsonObject`), menggandakan pemakaian memori.

**Dampak:**
Berkas backup besar atau gzip bomb (gzip bomb terenkripsi membutuhkan sandi/kunci backup yang valid) dapat menyebabkan OOM dan crash saat restore, atau setidaknya menghabiskan memori perangkat. Jalur unduhan dari Drive tetap tidak memiliki batas ukuran sama sekali.

**Akar masalah:**
Tidak ada batas ukuran hasil dekompresi/JSON dan tidak ada batas ukuran unduhan dari Google Drive.

**Saran perbaikan:**
Batasi jumlah byte hasil dekompresi (mis. maks beberapa puluh MB), baca GZIP secara streaming dengan penghitung, batasi ukuran download Drive berdasarkan metadata `size`, dan tangani pelanggaran sebagai `BackupFileException.Kind.Corrupt`.

---

### 12. Ekstraksi satu entri ZIP tidak dibatasi ukurannya

**Severity:** Low/Medium

**Lokasi:**
- `core/files/src/main/kotlin/com/rosyidputrar/taskify/core/files/ZipReader.kt:31-35`
- `core/files/src/main/kotlin/com/rosyidputrar/taskify/core/files/AttachmentManager.kt:177-186`

**Skenario pemicu / repro:**
1. Pengguna membuka pratinjau lampiran ZIP lalu memilih “Simpan” salah satu entri (ZIP berasal dari perangkat lain/backup/shared file).
2. `AttachmentManager.saveZipEntry()` memanggil `ZipReader.extract()` yang menjalankan `input.copyTo(target.outputStream())` tanpa batas ukuran, padahal `readBytes()` di kelas yang sama memiliki batas `max`.
3. Entri ZIP kecil terkompresi dapat mengembang menjadi sangat besar.

**Dampak:**
Zip bomb dapat mengisi penyimpanan internal (`cache`/scratch) hingga penuh dan menggagalkan aplikasi.

**Akar masalah:**
Ekstraksi file nyata tidak memakai batas ukuran hasil dekompresi.

**Saran perbaikan:**
Batasi jumlah byte yang ditulis saat ekstraksi (mis. sama dengan batas lampiran), hentikan dan hapus file target bila melewati batas, serta tolak entri yang ukuran tak terkompresinya tidak wajar.

---

### 13. Undo transaksi dari draf notifikasi tidak memverifikasi transaksi masih sama

**Severity:** Low/Medium

**Lokasi:**
- `core/store/src/main/kotlin/com/rosyidputrar/taskify/core/store/finance/FinanceRepository.kt:302-331`
- `core/device/src/main/kotlin/com/rosyidputrar/taskify/core/device/DraftApprovalService.kt:128-136,175-178`
- `core/device/src/main/kotlin/com/rosyidputrar/taskify/core/device/DraftAlerts.kt:156-165`

**Skenario pemicu / repro:**
1. Draf transaksi dari notifikasi disimpan (tombol Simpan); notifikasi hasil “Transaksi dicatat” masih menampilkan tombol Urungkan (timeout 5 menit).
2. Dalam 5 menit itu, pengguna membuka transaksi tersebut di Keuangan dan mengubah nominal, kategori, judul, atau catatan.
3. Pengguna menekan Urungkan di notifikasi.
4. `undoTxFromDraft()` hanya memeriksa `draft == 'saved'`, transaksi belum dihapus, `debt_id` kosong, `occurred_on == notif_log.day`, dan `tx_sources.package == notif_log.package`. Perubahan nominal/judul/kategori/updated_at tidak diperiksa.

**Dampak:**
Transaksi yang sudah diedit pengguna di-soft-delete (masuk Sampah) dan draf dibuka kembali sebagai pending; perubahan pengguna hilang dari daftar aktif tanpa peringatan. Komentar fungsi menjanjikan undo hanya bila transaksi masih sama dengan hasil persetujuan draf.

**Akar masalah:**
Pemeriksaan keamanan undo tidak mencakup kolom yang dapat diubah setelah simpan dan tidak menyimpan sidik versi transaksi hasil draf.

**Saran perbaikan:**
Simpan `updated_at`/hash isi transaksi saat draf disimpan, dan tolak undo jika transaksi sudah berubah; atau bandingkan seluruh field relevan (`amount`, `kind`, `title`, `category_id`, `wallet_id`, `updated_at`).

---

## Low

### 14. Waktu mulai sesi Fokus bergeser ke waktu resume setelah jeda

**Severity:** Low

**Lokasi:**
- `app/src/main/kotlin/com/rosyidputrar/taskify/focus/FocusController.kt:201-209`
- `core/domain/src/main/kotlin/com/rosyidputrar/taskify/core/domain/focus/Pomodoro.kt:71-77`

**Skenario pemicu / repro:**
1. Mulai sesi Fokus pukul 23.45, lalu jeda 20 menit (melewati tengah malam), lalu lanjutkan dan selesaikan.
2. `FocusRun.resume()` menggeser `phaseStartedAt` maju sebesar total jeda (`phaseStartedAt + (now - pausedAt)`).
3. `finishFocus()` menghitung `started = at - focused`; karena `focused` hanya durasi fokus tanpa jeda dan `phaseStartedAt` sudah bergeser, `started` menjadi waktu resume (bukan waktu mulai sebenarnya).
4. Record disimpan dengan `day = Dates.today(started)`, sehingga sesi masuk ke tanggal yang salah dan `startedAt` di riwayat tidak akurat.

**Dampak:**
Statistik waktu fokus di Review/heatmap/hari dapat salah hari jika sesi melewati tengah malam dan sempat dijeda; waktu mulai sesi di riwayat juga salah.

**Akar masalah:**
Waktu mulai direkonstruksi dari `akhir - durasi fokus` padahal `phaseStartedAt` sudah dikoreksi dengan offset jeda; offset jeda tidak dicatat untuk rekonstruksi waktu mulai asli.

**Saran perbaikan:**
Simpan `originalStartedAt` terpisah di `FocusRun` (tidak ikut bergeser saat resume), lalu gunakan nilai itu untuk `startedAt` dan `day` saat mencatat `FocusRecord`.

---

## False Positive

### 5. Mengubah jam ganti hari Kesehatan Digital menghapus seluruh riwayat pemakaian lama

**Verdict:** False positive — keyakinan tinggi.

**Lokasi terkait:**
- `feature/wellbeing/src/main/kotlin/com/rosyidputrar/taskify/feature/wellbeing/WellbeingViewModel.kt:215-222`
- `feature/wellbeing/src/main/kotlin/com/rosyidputrar/taskify/feature/wellbeing/WellbeingSheets.kt:242-244,309-318`
- `core/store/src/main/kotlin/com/rosyidputrar/taskify/core/store/device/UsageRepository.kt:89-95`
- `core/device/src/main/kotlin/com/rosyidputrar/taskify/core/device/UsageCollector.kt:146-149`

**Klaim awal:**
`setDayStart()` memanggil `usage.clearAll()`, sehingga riwayat lebih dari ±9 hari hilang permanen tanpa konfirmasi pengguna.

**Fakta setelah review:**
Perilaku `clearAll()` memang ada, tetapi UI menampilkan dialog konfirmasi eksplisit sebelum `setDayStart()` dipanggil. Dialog menjelaskan bahwa semua riwayat pemakaian akan dihapus lalu dihitung ulang dari data sistem, dan riwayat lebih dari 7 hari terakhir akan hilang permanen. Pengguna harus menekan tombol konfirmasi “Ubah jam”. Komentar kode juga menyatakan perilaku ini disengaja.

**Kesimpulan:**
Bukan bug seperti dilaporkan; klaim “tanpa konfirmasi pengguna” tidak benar dan saran konfirmasi sudah diterapkan.
