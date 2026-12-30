# Taskify APK — Brainstorm Ide Update Berikutnya

Verifikasi singkat dari source: tidak ditemukan `TODO`/`FIXME` aktif; seluruh modul di `Routes.kt` sudah punya layar dan `ModulePlaceholderScreen` hanya fallback. Peluang terbaik justru datang dari fitur yang sudah setengah jalan, inkonsistensi antarmodul, dan pengalaman yang bisa dipoles tanpa membongkar arsitektur offline-first.

---

## 1. Quick Wins (dampak tinggi, effort/risiko rendah)

### 1.1 Quick Add mengenali pengulangan alami dan `@daftar`

- **Masalah/peluang:** `parseQuickAdd()` sudah mengenali tanggal, jam, prioritas, tag, dan pengingat, tetapi belum mengenali pengulangan (`setiap hari`, `tiap senin`, `tiap bulan tgl 5`). `NewTask.rrule` dan `buildRule()` sebenarnya sudah tersedia. Quick add juga belum bisa menetapkan daftar lewat teks (`@kerja`), padahal daftar tugas sudah ada.
- **Solusi:** Tambah pola recurrence di `QuickParse.kt` yang memakai `RecurrenceState`/`buildRule()` yang sudah ada; tambah `@namadaftar` untuk mencocokkan daftar tugas. Tampilkan chip pratinjau “Setiap Senin” / “@kerja” di `QuickAddBar`, lalu teruskan `rrule` dan `listId` di `TasksViewModel`, `HomeViewModel`, dan `CaptureViewModel`.
- **Effort:** S–M
- **Risiko:** Rendah–sedang. Hati-hati tabrakan token “minggu” (hari Minggu vs minggu depan vs setiap minggu) dan tugas berulang tanpa tanggal (saat ini aturan tugas mensyaratkan ada tanggal). Wajib tambah unit test parser.
- **File:** `core/domain/.../tasks/QuickParse.kt`, `Recurrence.kt`, `feature/tasks/.../component/QuickAddBar.kt`, `TasksViewModel.kt`, `app/.../ui/home/HomeViewModel.kt`, `ui/capture/CaptureViewModel.kt`, `core/store/.../tasks/TaskRepository.kt`, test parser.

### 1.2 Buka kunci aplikasi dengan sidik jari/wajah

- **Masalah/peluang:** PIN aplikasi saat ini hanya bisa dibuka lewat keypad PIN di `LockScreen`. Padahal `androidx.biometric` dan pola `BiometricPrompt` sudah dipakai di modul Sandi (`DeviceAuth.kt`). Membuka aplikasi puluhan kali sehari terasa lebih berat tanpa biometrik.
- **Solusi:** Tambah opsi “Buka dengan sidik jari/wajah” di Pengaturan › Keamanan. Saat layar terkunci, tampilkan prompt biometrik otomatis; PIN tetap menjadi fallback dan tetap tunduk pada cooldown percobaan gagal serta “Lupa PIN”. Biometrik hanya membuka kunci tampilan; status PIN/cooldown tidak di-reset secara tidak aman.
- **Effort:** S–M
- **Risiko:** Sedang. Jangan sampai biometrik melewati proteksi cooldown atau mengunci pengguna yang tidak punya biometrik. Perlu penanganan perubahan enrollment biometrik dan fallback ke PIN. Tetap jelaskan bahwa ini kunci tampilan, bukan enkripsi database.
- **File:** `feature/auth/.../LockScreen.kt`, `LockViewModel`, `core/auth/.../LockManager.kt`, `core/sandi/.../DeviceAuth.kt` (dipindah/diadaptasi ke helper bersama), `app/.../ui/settings/AccountSettings.kt`, `di/AppModule.kt`.

### 1.3 Ekspor backup lokal terenkripsi `.tskbak` + pulihkan dari berkas

- **Masalah/peluang:** Backup Google Drive sudah terenkripsi sandi, dan layar Pulihkan sudah bisa memilih berkas dari HP. Namun ekspor lokal di Pengaturan masih berupa JSON polos berisi seluruh data. Pengguna tanpa Google Drive atau yang peduli privasi tidak punya jalur backup lokal terenkripsi.
- **Solusi:** Tambah “Ekspor terenkripsi (.tskbak)” memakai pipeline yang sudah ada: `ExportRepository` → `BackupFile.compress/encrypt` → SAF `CreateDocument`. Masukkan juga tombol “Pulihkan dari berkas” langsung di Pengaturan › Data agar tidak terkubur di sheet Google Drive. Dialog sandi memakai `SecureFlagPolicy.SecureOn` dan tidak menyimpan sandi ke Bundle. Beri label jelas bahwa JSON biasa tidak terenkripsi.
- **Effort:** S–M
- **Risiko:** Rendah–sedang. Sandi hilang = backup tidak bisa dibuka; tampilkan peringatan tegas. Pastikan tidak ada sandi di SavedStateHandle dan restore tetap memakai `RestorePlanner` yang aditif (tidak menimpa data ada).
- **File:** `core/domain/.../backup/BackupFile.kt`, `app/.../backup/AppBackup.kt`, `ui/settings/SettingsScreen.kt`, `SettingsViewModel.kt`, `ui/settings/backup/BackupSection.kt`, `BackupViewModel.kt`, `RestoreContent.kt`, `app/.../backup/BackupRestorer.kt`, `core/store/.../cross/RestoreRepository.kt`.

### 1.4 Konsistensi entitas: lampiran Catatan, tag Transaksi, target Bagikan

- **Masalah/peluang:** Ada beberapa fitur yang tersedia di skema/model tetapi belum tersambung di UI:
  - `NoteEditorScreen` hanya punya `LinksSection`, belum `AttachmentsSection`, padahal `EntityType.Note` sudah ada dan Jurnal sudah memakai lampiran.
  - `TxEditorScreen` belum punya `TagPicker`, padahal `TagRepository` polimorfik dan teks kosong halaman Tag menyebut “transaksi”.
  - Share sheet teks belum menawarkan “Simpan ke Catatan” atau “Catat transaksi”; share gambar struk hanya bisa dilampirkan ke transaksi lama, belum “Scan struk → transaksi baru”; berkas belum bisa dilampirkan ke Catatan.
- **Solusi:** Tambahkan `AttachmentsSection(EntityType.Note, ...)` di editor Catatan mengikuti pola Jurnal; tambahkan TagPicker di editor Transaksi dengan `entity_type = "transaction"`; lengkapi target Share (Catatan, Transaksi lewat parser capture, Scan struk untuk gambar, Lampiran catatan untuk berkas).
- **Effort:** S–M
- **Risiko:** Rendah. Perlu memastikan ID tersedia sebelum tag/lampiran disimpan, alur Sampah/pemulihan tetap benar, dan berkas share yang disalin ke cache tetap dibersihkan.
- **File:** `feature/notes/.../NoteEditorScreen.kt`, `NoteEditorViewModel.kt`, `feature/finance/.../TxEditorScreen.kt`, `TxEditorViewModel.kt`, `core/store/.../tasks/TagRepository.kt`, `app/.../ui/share/ShareScreen.kt`, `ShareViewModel`, `ShareInbox.kt`, `feature/attachments/...`, `core/ui/.../TagPicker.kt`.

### 1.5 Kelola antrean musik dan cache audio

- **Masalah/peluang:** Antrean musik hanya bisa dilompati (`Jump`); belum ada “Putar berikutnya”, “Tambah ke antrean”, hapus item, atau ubah urutan. Menu lagu juga baru berisi “Mulai radio”. Cache media disk 100 MB tidak terlihat dan tidak bisa dibersihkan dari Pengaturan.
- **Solusi:** Tambah event antrean `PlayNext`/`AddToQueue`/`RemoveAt`/`Move` di `MusicQueue`, aksi di `MusicPlayer`, menu di `SongRow` dan baris antrean, lalu tampilkan info ukuran cache + tombol “Bersihkan cache” di `MusicSettings`. Pertimbangkan juga “riwayat terakhir diputar”.
- **Effort:** S–M
- **Risiko:** Sedang. Indeks posisi, urutan shuffle, repeat, dan radio continuation harus ikut dijaga; persistensi antrean dan pembersihan cache saat lagu sedang diputar butuh penanganan `SimpleCache` yang aman.
- **File:** `core/domain/.../media/MusicQueue.kt`, `core/media/.../MusicPlayer.kt`, `feature/media/.../MusicViewModel.kt`, `MusicScreen.kt`, `MusicSettings.kt`, test `MusicQueue`/player.

### 1.6 Bagikan/simpan ringkasan Review

- **Masalah/peluang:** Review sudah menghitung ringkasan mingguan/bulanan dan bisa membuat templat refleksi ke Jurnal, tetapi tidak bisa dibagikan atau diarsipkan sebagai gambar/PDF. `DocRender` dan `ShareService` sudah mendukung PDF/gambar/Markdown.
- **Solusi:** Tambah aksi “Bagikan ringkasan” di header Review yang merender `ShareDoc` berisi statistik utama, highlight, dan grafik/teks; sekaligus tombol “Simpan ke Catatan/Jurnal”.
- **Effort:** S–M
- **Risiko:** Rendah. Pastikan data sensitif tidak ikut tercetak bila pengguna memilih mode privasi, dan dokumen tetap rapi untuk periode kosong.
- **File:** `feature/review/.../ReviewScreen.kt`, `ReviewViewModel.kt`, `core/ui/.../share/DocRender.kt`, `ShareService.kt`, `ShareSheet.kt`, `feature/notes`/`journal` repository.

### 1.7 Perluas uji dan perbaikan aksesibilitas

- **Masalah/peluang:** `AccessibilityTest` baru menguji 4 layar pada skala huruf 160% (Beranda, Tugas, Keuangan, Sandi) dan nama tombol di 7 layar; layar Kalender, Jurnal, Catatan, Kebiasaan, Kesehatan Digital, AI, Vault, dan Settings belum masuk. Beberapa grafik/agenda juga masih minim deskripsi TalkBack.
- **Solusi:** Tambah sampel untuk semua modul ke test, naikkan skenario ke font 200%, uji kontras tinggi, dan pastikan elemen grafik/heatmap/agenda punya `contentDescription` bermakna. Perbaiki layout yang terpotong di skala besar.
- **Effort:** S–M
- **Risiko:** Rendah. Sebagian besar pekerjaan berupa test + penyesuaian UI; hindari `contentDescription = null` pada ikon yang menjadi satu-satunya penanda aksi.
- **File:** `app/src/test/.../AccessibilityTest.kt`, `SampleData.kt`, layar-layar terkait di `feature/*` dan `app/.../ui/*`.

---

## 2. Peningkatan Menengah

### 2.1 Asisten AI: lebih banyak alat tulis, undo, dan izin per modul

- **Masalah/peluang:** Tool calling baru punya 3 alat tulis: buat tugas, catat transaksi, buat catatan. Transfer antar dompet secara eksplisit belum didukung; jurnal, kebiasaan, pembaruan/penyelesaian/penghapusan tugas, anggaran/hutang, dan agenda kalender belum tersedia. Setelah aksi tulis AI dieksekusi, belum ada tombol Undo seperti pada aksi agen eksternal. Daftar sesi AI juga belum punya pencarian.
- **Solusi:** Tambah alat baca/tulis yang tetap mewajibkan kartu konfirmasi: selesaikan/ubah/hapus tugas, buat jurnal dengan mood, catat kebiasaan manual, transfer dompet, baca anggaran/hutang/kebiasaan/kalender. Simpan catatan aksi AI + inverse action untuk Undo, tampilkan riwayat aksi di sesi, dan tambah pencarian/ekspor sesi. Tambah izin per domain di Pengaturan AI (tugas, keuangan, jurnal, kebiasaan) agar pengguna bisa membatasi akses data. Sandi tetap tidak pernah tersedia.
- **Effort:** M–L
- **Risiko:** Sedang. Aksi destruktif harus selalu lewat konfirmasi dan idealnya bisa di-undo; pastikan data terkunci Sandi tidak terbaca; jangan melemahkan proteksi prompt injection.
- **File:** `feature/ai/.../tools/TaskifyToolbox.kt`, `tools/AiData.kt`, `feature/ai/.../AiToolbox.kt`, `ChatEngine.kt`, `AiChatScreen.kt`, `AiViewModels.kt`, `AiSessionsScreen.kt`, `AiSettingsScreen.kt`, `core/ai/.../AiSettings.kt`, repository terkait.

### 2.2 Impor CSV keuangan dengan pratinjau dan deteksi duplikat

- **Masalah/peluang:** Keuangan sudah bisa ekspor CSV dan JSON, serta integrasi notifikasi bank/e-wallet, tetapi belum ada impor CSV. Pengguna yang pindah dari bank, e-wallet, atau aplikasi lain harus mengetik ulang.
- **Solusi:** Alur impor: pilih berkas → deteksi delimiter (`;`/`,`) dan encoding → petakan kolom (tanggal, keterangan, nominal, jenis, dompet, kategori) → pratinjau jumlah baris, total, dan kandidat duplikat (tanggal + nominal + judul/dompet) → pilih dompet/kategori bawaan → impor via `FinanceRepository.createTx`. Dukung format tanggal Indonesia dan nominal `Rp`/ribuan.
- **Effort:** M
- **Risiko:** Sedang. Duplikasi saat impor ulang, baris rusak, dan tanggal tidak valid harus ditangani di pratinjau; jangan ubah data sebelum pengguna menekan Impor. Jangan auto-post transaksi berulang dari impor.
- **File:** `feature/finance/.../FinanceScreen.kt`, `FinanceViewModel.kt`, `tab/TransactionsTab.kt`, `core/domain/.../finance/Csv.kt` (tambah parser), `core/store/.../finance/FinanceRepository.kt`, test parser/impor.

### 2.3 Pusat konflik sinkronisasi untuk perubahan yang ditolak server

- **Masalah/peluang:** Perubahan yang ditolak server masuk `upload_errors`; UI saat ini hanya menampilkan op/tabel/error dan tombol “Coba lagi” yang bisa menimpa perubahan perangkat lain, tanpa memperlihatkan isi perubahan.
- **Solusi:** Tampilkan pratinjau payload yang ditolak dalam bentuk ringkas, bandingkan dengan data lokal saat ini (atau data server bila bisa diambil), lalu sediakan pilihan: “pakai versi server”, “kirim ulang versi saya”, “simpan salinan ke Catatan”, atau “gabung field tertentu” untuk konflik yang aman. Tambah riwayat keputusan.
- **Effort:** M–L
- **Risiko:** Sedang–tinggi. Salah merge bisa menghilangkan data; wajib ada test untuk tiap bentuk konflik dan jangan pernah menghapus baris server secara diam-diam. Tetap pertahankan perilaku aman saat offline.
- **File:** `app/.../ui/settings/AccountSettings.kt` (`SyncSection`), `SettingsViewModel.kt`, `core/data/.../RejectedChangeRetrier.kt`, core sync/domain, skema `upload_errors`, `SessionCoordinator`.

### 2.4 Spotlight 2.0: filter, operator, riwayat, dan aksi langsung

- **Masalah/peluang:** Spotlight sudah mencari lintas entitas, tag, notifikasi, modul, tema, dan capture, tetapi belum ada filter jenis hasil, riwayat pencarian, atau operator seperti `#tag`, `type:note`, `due:today`, `is:overdue`. Semua hasil hanya membuka entitas.
- **Solusi:** Tambah chip filter jenis hasil, dukung operator query sederhana yang diterjemahkan ke query FTS/SQL aman, simpan 5–10 pencarian terakhir, dan tambahkan aksi langsung untuk hasil tertentu (centang selesai, tunda, buka di modul, buat transaksi dari teks bernominal).
- **Effort:** M
- **Risiko:** Sedang. Sanitasi input FTS (tanda kutip, karakter khusus) dan performa query harus terjaga; aksi langsung wajib punya undo.
- **File:** `app/.../ui/spotlight/Spotlight.kt`, `SpotlightSheetState.kt`, `core/store/.../search/SearchRepository.kt`, `core/domain/.../search`, repository tugas/keuangan.

### 2.5 Kebiasaan: pengingat per kebiasaan, mode istirahat, dan arsip

- **Masalah/peluang:** `Habit` sudah punya flag `notify`, tetapi waktunya global di pengaturan notifikasi malam. Belum ada cara menandai “istirahat/cuti” agar streak tidak rusak, atau mengarsipkan kebiasaan tanpa menghapus riwayat.
- **Solusi:** Tambah jam pengingat opsional per kebiasaan, tombol “Istirahat sampai tanggal…” yang mengecualikan hari dari perhitungan target/streak, dan aksi arsip. Sinkronkan semantik istirahat di perhitungan lokal dan perangkat lain.
- **Effort:** M
- **Risiko:** Sedang. Perubahan arti streak dan target harus konsisten di `HabitMath`, digest malam, notifikasi batas, dan data yang disinkron. Butuh migrasi kolom/format aman.
- **File:** `core/domain/.../habits/Habits.kt`, `feature/habits/.../HabitSheets.kt`, `HabitsScreen.kt`, `HabitsViewModel.kt`, `core/device/.../HabitRecorder.kt`, `app/.../habits/HabitNotifier.kt`, `digest/Digesting.kt`, `core/store/.../habits`.

### 2.6 Tugas: batch action, reschedule cepat, dan drag di kalender

- **Masalah/peluang:** Tugas yang menumpuk harus diselesaikan satu per satu. Di Kalender, memindahkan jadwal tugas masih lewat buka detail → pilih tanggal. Belum ada multi-select untuk selesai, pindah daftar, tunda, tag, atau hapus sekaligus.
- **Solusi:** Mode pilih banyak di layar Tugas dengan aksi batch; chip reschedule cepat (“Besok”, “Akhir pekan”, “+1 minggu”) di detail dan notifikasi overdue; di agenda Kalender, long-press/drag tugas ke tanggal lain atau tombol “Pindah ke…” dengan undo.
- **Effort:** M
- **Risiko:** Sedang. Pastikan perubahan massal masuk antrean PowerSync, mengikuti aturan tugas berulang, dan bisa di-undo.
- **File:** `feature/tasks/.../TasksScreen.kt`, `TasksViewModel.kt`, `core/store/.../tasks/TaskRepository.kt`, `feature/calendar/.../CalendarScreen.kt`, `MonthGrid.kt`, `CalendarViewModel.kt`.

### 2.7 Restore selektif dan opsi timpa per modul

- **Masalah/peluang:** Restore saat ini hanya menambahkan data yang belum ada (`INSERT ... WHERE NOT EXISTS`). Jika pengguna ingin memulihkan versi lama untuk modul tertentu, tidak ada jalurnya.
- **Solusi:** Di pratinjau restore, tampilkan ringkasan per tabel yang “sudah ada dan tidak diubah”, lalu sediakan opsi eksplisit per modul untuk menimpa dengan versi backup (dengan konfirmasi ganda dan pratinjau jumlah baris). Tambahkan opsi “pulihkan sebagai salinan” untuk data yang bentrok.
- **Effort:** M–L
- **Risiko:** Tinggi. Ini satu-satunya ide yang secara sengaja menimpa data; wajib backup otomatis sebelum menimpa, validasi foreign key/ID, dan test untuk account/vault berbeda.
- **File:** `core/domain/.../backup/RestorePlanner.kt`, `RestorePlan`, `core/store/.../cross/RestoreRepository.kt`, `app/.../backup/BackupRestorer.kt`, `ui/settings/backup/RestoreContent.kt`, `BackupViewModel.kt`.

### 2.8 Pusat data & privasi di Pengaturan

- **Masalah/peluang:** Pengaturan hanya menampilkan ukuran database dan jumlah antrean unggah. Tidak terlihat berapa besar kontribusi notifikasi, cache media, chat AI, lampiran, atau Sampah; pembersihan juga tersebar.
- **Solusi:** Tambah halaman “Penyimpanan & privasi”: rincian ukuran per kategori, tombol bersihkan cache media, kosongkan Sampah sekarang, hapus riwayat notifikasi/pemakaian lebih awal, hapus chat AI, dan info waktu sinkron terakhir. Semua aksi destruktif berkonfirmasi.
- **Effort:** M
- **Risiko:** Sedang. Jangan hapus data yang masih antre sinkron atau lampiran yang masih dipakai; tampilkan dampak sebelum eksekusi.
- **File:** `app/.../ui/settings/SettingsViewModel.kt`, `AccountSettings.kt`, `core/store/.../cross/TrashRepository.kt`, `core/store/.../device/NotificationLogRepository.kt`, `core/device/.../UsageCollector.kt`, `core/media/.../MusicPlayer.kt`, `feature/ai/.../ChatHistory.kt`.

### 2.9 Onboarding “Mulai dari sini” dan tips kontekstual

- **Masalah/peluang:** Aplikasi sangat kaya (20+ modul), tetapi pengguna baru langsung melihat Beranda kosong dan Ruang berisi banyak kartu. Tidak ada checklist awal untuk mengaktifkan nilai inti: quick add, PIN/biometrik, izin notifikasi, backup, dan modul favorit.
- **Solusi:** Kartu checklist yang bisa ditutup di Beranda (muncul hanya bila kosong), berisi langkah singkat dengan status selesai otomatis; tambah tips kontekstual sekali tampil di layar Tugas, Keuangan, dan Sandi.
- **Effort:** M
- **Risiko:** Rendah. Simpan status di preferensi lokal; jangan memaksa atau menghalangi pengguna yang sudah berpengalaman.
- **File:** `app/.../ui/home/HomeScreen.kt`, `HomeViewModel.kt`, `ui/room/RoomScreen.kt`, `core/data/AppPreferences.kt`, `ui/settings/SettingsScreen.kt`.

### 2.10 Hapus akun dan data server dari dalam aplikasi

- **Masalah/peluang:** Pengaturan akun hanya punya “Keluar”; belum ada jalur hapus akun. Untuk aplikasi dengan akun, ini penting untuk kepatuhan privasi dan kepercayaan pengguna.
- **Solusi:** Alur hapus akun dengan konfirmasi berlapis, penjelasan data yang dihapus, verifikasi ulang (password/MFA), dan pembersihan lokal lewat `LogoutCleanup`. Memerlukan Edge Function/RPC server untuk menghapus akun beserta data terkait.
- **Effort:** M–L (tergantung backend)
- **Risiko:** Tinggi. Tidak bisa dibatalkan; harus ada masa tenggang atau ekspor data terlebih dahulu, dan memastikan objek R2/lampiran ikut terhapus.
- **File:** `app/.../ui/settings/AccountSettings.kt`, `SettingsViewModel.kt`, `app/.../session/LogoutCleanup.kt`, `SessionCoordinator.kt`, `core/auth/.../AuthRepository.kt`, Edge Function server.

---

## 3. Ide Besar / Eksperimental

### 3.1 AI lokal/hybrid on-device

- **Masalah/peluang:** Semua fitur AI saat ini mengirim data ke penyedia cloud dan mewajibkan HTTPS API key. Taskify punya etos offline-first dan data sensitif; pengguna bisa enggan mengirim jurnal/keuangan ke cloud. Model lokal juga bisa dipakai untuk tugas ringan tanpa internet.
- **Solusi:** Dua tahap: (a) dukungan endpoint lokal OpenAI-compatible (Ollama/LM Studio) dengan opsi eksplisit HTTP hanya untuk alamat lokal/privat + peringatan keamanan; (b) integrasi model on-device (mis. Gemini Nano/AICore di perangkat yang didukung, atau model GGUF pilihan pengguna) untuk klasifikasi transaksi, auto-tag, ringkasan Review, dan saran mood. Chat cloud tetap opsional dengan fallback otomatis.
- **Effort:** L
- **Risiko:** Tinggi. Dukungan perangkat terbatas, ukuran model/panas/baterai, kualitas jawaban berbeda, dan HTTP lokal membuka risiko jaringan. Harus tetap default aman dan transparan soal data yang dikirim.
- **File:** `core/ai/.../AiEndpoint.kt`, `AiSettings.kt`, `AiHttp.kt`, `AiModels.kt`, `feature/ai/...`, `feature/finance/receipt`, `feature/journal`, `feature/review`, `AndroidManifest.xml`/network security config.

### 3.2 Smart Capture 2.0: multimodal, suara, dan multi-item

- **Masalah/peluang:** Capture saat ini menerima teks dan langsung memilih satu tujuan. Pengguna nyata sering menempel beberapa baris sekaligus, berbicara, atau membagikan foto dokumen/struk. Belum ada voice input, pemecahan multi-item, atau pemindaian dokumen menjadi catatan/tugas.
- **Solusi:** Tambah input suara (SpeechRecognizer) di Capture, deteksi beberapa baris menjadi beberapa kartu draf yang bisa diedit sebelum disimpan, OCR foto dokumen ke Catatan/Tugas, dan tombol “Scan struk” langsung dari share gambar. Simpan sebagai draf inbox agar tidak hilang saat aplikasi ditutup.
- **Effort:** L
- **Risiko:** Sedang–tinggi. Perlu izin mikrofon, pemrosesan offline/online yang jelas, dan parser multi-baris yang tidak salah memecah kalimat. Jaga agar capture tetap cepat dan tidak memaksa pengguna memilih banyak hal.
- **File:** `app/.../ui/capture/CaptureSheet.kt`, `CaptureViewModel.kt`, `CaptureDraft.kt`, `core/domain/.../capture/ParseCapture.kt`, `ui/share/ShareScreen.kt`, `ShareInbox.kt`, `feature/finance/receipt/`, `AndroidManifest.xml`.

### 3.3 Mode Fokus ketat / Digital Wellbeing 2.0

- **Masalah/peluang:** Mode Fokus sudah mengatur DND, radio, dan pengingat; Kesehatan Digital hanya menampilkan statistik. Batas pemakaian beserta notifikasi "hampir habis" dan "terlewati" sudah ada di modul Kebiasaan; yang belum ada adalah pemblokiran aplikasi, atau peringatan yang mengikuti Mode Fokus dan jadwal tidur.
- **Solusi:** Hubungkan data `UsageStatsManager` dengan aturan pengguna: saat Fokus atau jadwal “jam tidur”, tampilkan peringatan batas aplikasi dan opsi memblokir aplikasi terpilih. Implementasi bisa bertahap: pengingat berbasis usage stats lebih dulu, lalu overlay/AccessibilityService untuk blokir penuh.
- **Effort:** L
- **Risiko:** Tinggi. Pemblokiran aplikasi butuh izin khusus dan berisiko kebijakan Play Store; OEM bisa mematikan layanan latar. Mulai dari fitur yang tidak butuh AccessibilityService agar tetap aman.
- **File:** `app/.../focus/FocusController.kt`, `feature/wellbeing/...`, `core/device/.../UsageCollector.kt`, `HabitRecorder.kt`, `core/reminders/...`, `AndroidManifest.xml`.

### 3.4 Wear OS, lock-screen widget, dan Android Auto

- **Masalah/peluang:** Taskify sudah punya 9 widget layar utama, tile, dan mini-player, tetapi belum ada kehadiran di jam tangan, layar kunci Android 15+, atau mobil. Aksi cepat (capture, cek kebiasaan, timer fokus, kontrol musik) sangat cocok di permukaan tersebut.
- **Solusi:** Tambah modul Wear OS untuk quick capture, centang kebiasaan, timer Fokus, dan kontrol musik; dukungan widget layar kunci untuk kebiasaan/tugas hari ini; pertimbangkan Android Auto untuk pemutar musik.
- **Effort:** L
- **Risiko:** Tinggi. Menambah modul dan maintenance baru, fragmentasi Wear OS/OEM, serta kebutuhan sinkronisasi state dengan ponsel. Mulai dari satu use case (timer Fokus + centang kebiasaan) agar tetap terfokus.
- **File:** modul baru `wear` di `settings.gradle.kts`, `app/.../widget/`, `feature/media`, `app/.../focus`, `ui/capture`, `core/domain` bersama.

### 3.5 Brankas privasi penuh: enkripsi database lokal

- **Masalah/peluang:** PIN hanya mengunci tampilan; database SQLite lokal pada dasarnya masih bisa dibaca bila perangkat di-root atau diakses dengan cara tertentu. Sandi, konfigurasi, dan catatan/jurnal terkunci sudah dienkripsi field-level, tetapi belum seluruh data.
- **Solusi:** Bertahap: (a) perluas enkripsi field-level ke modul sensitif lain dan sediakan “kunci otomatis semua catatan/jurnal”; (b) jangka panjang, opsi SQLCipher/DB terenkripsi penuh dengan kunci turunan dari master password atau keystore. Perlu kajian kompatibilitas PowerSync.
- **Effort:** L
- **Risiko:** Sangat tinggi. SQLCipher bisa tidak kompatibel dengan PowerSync/query yang ada, migrasi data berisiko, dan kehilangan kunci berarti kehilangan seluruh data. Harus melalui fase riset dan prototipe terpisah.
- **File:** `core/store` (pembukaan database/PowerSync), `core/auth/.../LockManager.kt`, `feature/notes`, `feature/journal`, `feature/sandi`, backup/restore.

---

## 4. Urutan Prioritas 5–8 Ide Terbaik

1. **Quick Add: pengulangan alami + `@daftar` (S–M)** — menutup gap yang langsung terasa setiap hari, memanfaatkan parser dan `rrule` yang sudah ada, risiko rendah, dan memperkuat fitur unggulan Taskify.
2. **Buka kunci aplikasi dengan biometrik (S–M)** — peningkatan pengalaman harian yang besar dengan fondasi `BiometricPrompt` yang sudah tersedia; cukup jaga fallback PIN dan proteksi cooldown.
3. **Backup lokal terenkripsi `.tskbak` + pulihkan dari berkas (S–M)** — menutup celah privasi nyata (ekspor JSON polos), bekerja offline, dan hampir seluruh pipeline sudah ada.
4. **Konsistensi entitas: lampiran Catatan, tag Transaksi, target Share (S–M)** — memperbaiki fitur yang terasa “setengah jadi” dan inkonsisten antar modul dengan perubahan terisolasi.
5. **Kelola antrean musik + kontrol cache (S–M)** — peningkatan langsung pada modul yang sering dipakai, terkontrol di domain antrean, dan membuat cache 100 MB tidak lagi “kotak hitam”.
6. **Asisten AI: alat tambahan, undo, dan izin per modul (M–L)** — pembeda terbesar Taskify; engine streaming, konfirmasi tulis, dan riwayat sudah matang, tinggal diperluas dengan aman.
7. **Impor CSV keuangan dengan pratinjau + dedupe (M)** — nilai tinggi untuk akuisisi/pengguna baru dan melengkapi ekspor yang sudah ada tanpa mengganggu arsitektur offline.
8. **Pusat konflik sinkronisasi (M–L)** — memperkuat janji offline-first: pengguna tidak lagi “buta” saat perubahan ditolak server dan bisa memilih tindakan dengan aman.

---

Tidak ada kode yang diubah dalam proses brainstorm ini.
