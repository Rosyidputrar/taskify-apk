# Performa & kerja latar (audit P2)

Diperbarui: 2026-12-13 (audit follow-up build/keamanan). Nilai interval, debounce, dan batas
gambar di bawah sudah diperiksa ulang terhadap kode pada tanggal tersebut.

Catatan ini menjelaskan alasan perubahan, bukan klaim hasil pengukuran. Angka startup harus
diambil di perangkat/emulator; repo ini belum menyimpan baseline yang dihasilkan mesin.

## 1. Widget hanya diamati bila terpasang

`WidgetUpdater` dulu langsung membuka dua pengamat database (`tasks.watchFocus`,
`notes.watchNotes`) + refresh Glance sepanjang aplikasi hidup, meski layar utama tidak punya
widget. Sekarang:

- `WidgetPresence.refresh()` memeriksa `AppWidgetManager.getAppWidgetIds` untuk
  `TodayWidgetReceiver` dan `NotesWidgetReceiver` saat proses mulai.
- `WidgetUpdater` mengoleksi data hanya selama `WidgetPresence.active == true`.
- Kedua receiver memanggil `WidgetPresence.refresh()` pada `onEnabled` / `onDeleted` /
  `onDisabled` / `onUpdate`, sehingga pengamat berhenti saat widget terakhir dilepas dan hidup
  lagi saat widget dipasang.

Biaya query hanya satu binder call pada titik-titik tersebut, bukan polling.

## 2. Outbox lampiran event-driven

Sebelumnya `AttachmentOutbox` membangunkan proses tiap **2 menit** untuk memindai baris
`pending`. Sekarang:

- Simpan lampiran (`AttachmentManager.commit`) langsung mengantrekan `UploadWorker`
  ber-constraint `NetworkType.CONNECTED`; unggahan tetap jalan setelah aplikasi ditutup.
- Saat sesi dibuka (`SessionCoordinator.readyUser`), satu kali `kickOutbox()` menyapu sisa
  pekerjaan proses sebelumnya.
- Jaring pengaman `AttachmentOutboxWorker` periodik **8 jam** (± fleks 1 jam), juga hanya saat
  ada jaringan. Ia hanya menangani keadaan yang lolos dari jalur normal.
- Keluar akun membatalkan pekerjaan sapuan lewat `AttachmentManager.wipe()`.

Polling 2 menit → 1 kali per login + 3 kali/hari. Tidak ada loop di proses aplikasi.

## 3. Polling pekerjaan lain

- `DeviceSyncWorker`: **1 jam → 2 jam** (fleks 30 menit). `UsageCollector` membaca event
  sistem yang kumulatif dan menghitung ulang hari berjalan + hari sebelumnya, jadi sampel
  2 jam tidak kehilangan data. Layar Kesehatan Digital tetap memakai `syncNow()` saat dibuka;
  watchdog pencatat notifikasi juga diperiksa tiap proses mulai.
- `ContextCheckWorker`: tetap **6 jam**. Tagihan/anggaran berbasis tanggal butuh notifikasi di
  hari yang sama; 12–24 jam berisiko melewatkan hari jatuh tempo. Pemeriksaan segera hanya
  dijalankan saat aplikasi dibuka/login.

## 4. Markdown tidak diparse di main thread tiap ketikan

- `MarkdownText` memakai `produceState` + `parseMarkdownOffMain` (`Dispatchers.Default`) dengan
  debounce 80 ms. Hasil blok sama dengan `Markdown.parseBlocks`; state lama dipertahankan
  sampai hasil baru siap.
- `EditorMedia` memakai `attachmentImageIdsOffMain` untuk memindai `attachment:<id>` di
  background. Cek `![` murah membuat mayoritas ketikan tidak menjalankan parser penuh.

## 5. Gambar Markdown dibatasi

Gambar di pratinjau memakai `heightIn(max = 420.dp)`, `ContentScale.Fit`, dan
`ImageRequest.size(1080, 1440)`, sehingga Coil tidak men-decode resolusi penuh untuk gambar
vertikal besar di dalam daftar.

## 6. WorkManager diinisialisasi setelah Koin

Initializer `androidx.work.WorkManagerInitializer` dimatikan di `AndroidManifest.xml`.
`TaskifyApplication` mengimplementasikan `Configuration.Provider` dan memanggil
`WorkManager.initialize(...)` **setelah** `startKoin`, sehingga worker yang dipulihkan tidak
berjalan tanpa dependensi. Semua worker lama tetap memakai scheduler/executor default.

## 7. Startup: alat ukur, belum baseline

`androidx.profileinstaller` sudah ditambahkan agar baseline profile (bila nanti dihasilkan)
langsung dipasang di perangkat. **Belum ada baseline profile yang di-commit dan belum ada
klaim peningkatan startup.**

Untuk mengukur cold start secara nyata (butuh emulator/perangkat):

```bash
./gradlew :app:installDebug
RUNS=10 tools/startup-timing.sh
```

Skrip memakai `adb shell am start -W` (TotalTime/WaitTime) dan mencetak min/rata-rata/maks.
Jalankan pada perangkat yang sama, layar terbuka, dan tanpa proses Taskify di latar. Modul
`macrobenchmark` sengaja belum dibuat karena pembuatan baseline profile memerlukan perangkat
dan tidak boleh diklaim aktif tanpa data; scaffold dapat ditambahkan bersama job CI emulator.

## 8. Dua mekanisme transfer (sengaja, terdokumentasi)

| | `UploadWorker` / `AttachmentManager` | `TransferService` / `TempFileUploader` |
|---|---|---|
| Dipakai untuk | lampiran catatan, jurnal, berkas entitas | Berkas publik yang dipilih pengguna (unggah/unduh besar) |
| Ketahanan | WorkManager, bertahan setelah proses mati | layanan foreground `dataSync` selama transfer |
| Retry | backoff eksponensial WorkManager (maks. otomatis `MAX_AUTO_RETRIES`) | retry singkat di memori untuk galat sementara |
| Progres | `AttachmentManager.progress()` (WorkInfo) | notifikasi progres + `TempFileUploader.jobs` |
| Batal | `cancelUniqueWork` per lampiran | aksi "Batalkan" di notifikasi |

Keduanya tidak disatukan karena model kegagalannya berbeda (outbox durable vs transfer
interaktif). Yang disamakan: keduanya hanya berjalan saat ada jaringan/koneksi yang
dibutuhkan, progres tidak pernah menipu (null = tidak ada transfer aktif), dan status akhir
galat tetap terlihat di layar masing-masing.
