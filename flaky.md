# Catatan ragu, flaky, dan belum terverifikasi

Bukan daftar tugas dan bukan janji. Ini hal-hal yang **aku sendiri belum yakin** pada modul
Server, ditulis supaya tidak terlihat seperti sudah beres. Setiap butir punya cara memastikan;
kalau sudah dipastikan, hapus barisnya.

Terakhir diperbarui: P3 (terminal). Bagian 5 baru: sisa pekerjaan terminal.

---

## 1. Belum pernah dijalankan sama sekali (paling berisiko)

1. **Edge Function belum pernah dieksekusi.** Deno tidak terpasang di mesin ini, jadi
   `vps-hosts/index.ts` dan `vps-ingest/index.ts` belum pernah dijalankan dan **belum pernah
   di-typecheck** (`_shared/vps.ts` iya, karena diimpor Vitest). Yang teruji hanya logika murni.
   → `deno check supabase/functions/vps-hosts/index.ts` lalu `supabase functions serve` +
   satu `curl` create/rotate/delete.

2. **API supabase-kt baru lolos compiler, bukan server.** `postgrest.from(...).select { order/limit/filter }`,
   `postgrest.rpc("vps_series", params)`, dan `decodeList<JsonObject>()` belum pernah mengenai
   Postgrest sungguhan. Kalau nama parameter RPC (`p_host`, `p_from`, …) atau perilaku DSL
   berbeda, kegagalan baru muncul saat runtime.
   → buka daftar host sekali dengan akun nyata, lihat logcat.

3. **Bentuk timestamp dari Postgrest belum dilihat.** `toInstantOrNull` menerima tiga bentuk
   (`…Z`, `…+00:00`, `yyyy-MM-dd HH:mm:ss`). Yang benar-benar dikirim Supabase untuk
   `timestamptz` belum kupastikan — kalau bentuknya keempat, `ts` jadi null dan titik hilang
   diam-diam (bukan crash, justru lebih sulit terlihat).
   → `select last_seen_at from vps_hosts limit 1` lalu bandingkan dengan parser.

4. **`RestException.response.bodyAsText()` setelah exception.** Pola ini disalin dari
   `TempFilesApi` dan belum kuuji untuk `vps-hosts`; kalau body sudah terpakai, pesan galat
   server hilang dan pengguna melihat pesan generik.

5. **Jalur MFA `aal1` dari APK belum diuji.** Server menolak 403 bila akun punya faktor
   terverifikasi tapi token bukan `aal2`. Apakah supabase-kt mengirim klaim `aal` yang benar
   setelah verifikasi TOTP di aplikasi ini, belum kubuktikan ujung-ke-ujung.

## 2. Flaky / rapuh

6. **Golden `room_light.png` dan `room_dark.png` berubah setiap ada modul baru** di
   `TaskifyModule.main`. Sudah kurekam ulang saat Server masuk, tapi penambahan modul
   berikutnya akan memaksa rekam ulang dua berkas itu — sumber konflik PR yang tidak ada
   hubungannya dengan modul yang ditambah.

7. **Widget mock memakai `Modifier.weight`** untuk jarak baris, jadi tinggi tiap baris
   bergantung `fontScale` Robolectric. Sekarang deterministik (1.0), tapi kalau config tes
   berubah, `vps_widget_light.png` ikut bergeser tanpa perubahan kode.

8. **Cincin "menunggu data pertama"** hanya deterministik karena tes memberi state statis
   (`waitingSeconds = 42`). Tes yang memakai `VpsAddViewModel` asli akan menghasilkan gambar
   berbeda setiap 5 detik — jangan pernah membuat golden dari VM itu.

9. **Semua golden `vps_*` bergantung versi Compose.** Naik versi Compose/Material3 bisa
   menggeser 1–2 px di banyak berkas sekaligus dan membuat seluruh kelas gagal serentak;
   itu normal, tapi jangan dikira regresi desain.

10. **Tes SQL memakai tanggal tetap (2026-12-01) sedangkan `vps_prune` memakai `now()`.**
    Sudah kuisolasi dengan `DELETE` sebelum blok prune, tapi kalau urutan tes berubah lagi,
    sampel seri bisa ikut terhitung "lebih tua dari 7 hari".

11. **Blok VPS di `migrations.test.ts` menerapkan migrasi sendiri** kalau `vps_hosts` belum
    ada (supaya lolos saat dijalankan dengan `-t`). Cek hanya `to_regclass('public.vps_hosts')`;
    kalau migrasi VPS dipecah jadi dua berkas, separuh tabel bisa hilang tanpa terdeteksi.

## 3. Keputusan yang belum kuanggap benar

12. **N+1 request saat membuka daftar.** Untuk 10 host: 1 (hosts) + 10 (sparkline 1 jam) +
    10 (sampel terakhir) = 21 permintaan. Belum diukur latensinya di jaringan seluler. Kalau
    terasa lambat, jalur yang lebih baik adalah satu RPC yang mengembalikan host + titik
    terakhir + sparkline sekaligus.

13. **Sumber angka disk tidak konsisten.** Alarm memakai sampel (`disk_mount` = mount terburuk
    saat itu); kartu daftar memakai `last_payload` (mount terburuk saat payload terakhir).
    Bisa menunjuk mount berbeda untuk host yang sama pada detik yang sama.

14. **`VpsHealthRule` terlalu longgar untuk interval besar.** Batas `Stale = max(3× interval, 5 menit)`:
    untuk interval 3600 dtk, host baru dianggap Offline setelah 3 jam. Mungkin seharusnya ada
    batas atas (mis. 10 menit) — belum kuubah karena mengubah arti "offline" untuk semua host.

15. **Alarm offline dari cache bisa menyala palsu.** Kalau worker (P5) mengevaluasi alarm
    sebelum menyegarkan `last_seen_at`, host yang sebenarnya hidup bisa dilaporkan diam.
    Urutan "refresh dulu, evaluasi kemudian" belum dirancang.

16. **Hapus host = soft delete, sampel tetap ada sampai `vps_prune` (7 hari).** Nama host
    hilang, angka tetap tersimpan. Untuk privasi mungkin kurang; untuk grafik tidak masalah.
    Perlu keputusan: hapus sampel seketika atau biarkan.

17. **Rotasi token tidak menyentuh VPS.** Setelah rotasi, agent lama 401 sampai installer
    dijalankan ulang. Layar menampilkan perintahnya, tapi belum ada kalimat "jalankan ulang di
    VPS ini" yang eksplisit untuk pengguna awam.

18. **"Menunggu data pertama" tidak punya keadaan gagal.** Kalau agent mengirim tetapi
    `last_seen_at` gagal diperbarui (ingest menelan galat `touch`), cincin berhenti sendiri di
    2 menit tanpa pesan. Pengguna tidak tahu apakah perintahnya gagal atau agent belum jalan.

19. **`update` tanpa versi (last-write-wins).** Dua perangkat mengubah ambang bersamaan → yang
    terakhir menang. Diterima untuk satu pengguna, tapi belum ditulis di dokumen sebagai batas.

20. **Batas body 8 KB vs payload banyak mount.** Agent mengirim semua mount di `disk[]`.
    VPS dengan 20 mount bisa mendekati 8 KB dan ditolak 413 — belum kuukur dengan payload nyata.

21. **`vps-hosts` tanpa rate limit per akun.** Platform membatasi invocation, tapi tidak ada
    guard kita sendiri untuk `create`/`delete` berulang.

22. **Cache deret tidak dipangkas saat host dihapus.** `putHosts` mengganti daftar host, tetapi
    entri `SERIES[hostId]` untuk host yang sudah tidak ada tetap tersimpan sampai logout.

23. **`real` (float32) di `vps_series`.** `avg(cpu_pct)::real` mengembalikan 12.340000152587891.
    Format satu desimal menyembunyikannya; tooltip dua desimal nanti akan terlihat aneh.

24. **`date_bin` dengan `p_from` di masa depan** (jam perangkat salah) belum diuji; bisa
    menghasilkan ember kosong atau negatif, bukan galat yang jelas.

25. **Kontras `onAccent` di tema non-handcrafted.** Aksen grafit dihitung ulang dari seed tema;
    teks di atasnya (chip "SERVER", tombol "+") belum diuji kontrasnya untuk semua palet.

26. **Agent memperlakukan 429 sebagai kegagalan.** `curl --fail-with-body` + `--retry 2` membuat
    429 tercatat sebagai unit gagal di systemd. Tidak berputar (timer 60 dtk), tapi log bisa
    berisi "failure" yang membingungkan saat membaca `journalctl`.

## 4. Kecil, dicatat supaya tidak lupa

27. `register-key` sudah ada di server dan klien, tapi belum dipanggil dari mana pun (menunggu P3).
28. `VpsAdmin.update(clearSsh = true)` belum punya layar; detail SSH belum bisa dihapus dari UI.
29. `VpsDetailViewModel` membuat `VpsHost` placeholder saat cache masih kosong; layar menutupinya
    dengan "Memuat…", tapi objek dengan nama kosong itu ada.
30. `SPARK_POINTS = VpsSeries.MAX_POINTS / 4` (60) adalah konstanta turunan; kalau `MAX_POINTS`
    berubah, jumlah titik sparkline ikut berubah tanpa ada yang menyadari.
31. `VpsListViewModel` memakai `IllegalStateException()` kosong sebagai penanda "ada host yang
    gagal" — pesannya tidak pernah ditampilkan (hanya `vpsMessage()`), tapi itu bau kode.

---

## 5. P3 yang sengaja belum selesai (terminal)

32. **FGS sudah ada, tapi belum diuji di Android 14+.** `TerminalService` memakai tipe
    `specialUse` dengan properti subtype; `startForegroundService` dipanggil setelah koneksi
    sukses. Yang belum: izin `POST_NOTIFICATIONS` ditolak pengguna (notifikasi hilang, service
    tetap jalan) dan OEM yang mematikan FGS agresif.
33. **`tmux` dikirim sebagai baris perintah setelah konek**, bukan sebagai exec sebelum shell.
    Artinya kalau `tmux` tidak terpasang, pengguna melihat `command not found` — belum ada
    deteksi & fallback ke shell biasa.
34. **Belum pernah tersambung ke VPS sungguhan.** Terminal hanya lolos compile + tes unit kunci;
    xterm.js di WebView, PTY, resize, keyboard IME, FGS saat layar mati, dan reconnect otomatis
    belum diuji di perangkat.
35. **xterm.js di-vendor** (488 KB) di `feature/vps/src/main/assets/xterm/`. Belum ada mekanisme
    memperbarui (checksum/versi). Lisensi MIT harus tetap disertakan saat rilis.
36. **`SshKeyStore` tidak diuji lokal** (butuh AndroidKeyStore). Kalau Keystore rusak/berubah,
    `keyFor` membuat kunci baru diam-diam — pengguna akan melihat "kunci ditolak" sampai
    installer dijalankan ulang.
37. **TOFU dijalankan di dalam `HostKeyRepository.check`**, yang berarti kunci diterima sebelum
    autentikasi selesai. Kalau autentikasi gagal setelah kunci diterima, fingerprint tetap
    tersimpan? Tidak: penyimpanan ke server terjadi di callback VM setelah `FirstUse`, bukan
    setelah sesi sukses. Perilaku ini belum diuji dengan server yang menolak kunci.
38. **`execOnce` belum dipakai** dan belum diuji; ia membaca `available()` dengan polling
    50 ms — rawan menggantung pada perintah yang tidak menutup stream.
39. **Belum ada tombol salin/tempel** di terminal; keduanya mengandalkan long-press WebView yang
    perilakunya berbeda per OEM. Tombol "Tempel dari papan klip" berikutnya harus membaca
    clipboard lalu mengirim byte-nya lewat `Taskify.input`.
40. **Tangkapan layar terminal dihapus dari golden** (`vps_terminal_dark.png`) karena layarnya
    kini WebView; Robolectric tidak menjalankan JS, jadi gambarnya tidak akan mewakili apa pun.

## 6. P4 (detail, grafik, crosshair)

41. **Crosshair belum dicoba di perangkat.** Yang teruji: pemetaan jari → indeks (5 tes), clamp
    dan pelacakan waktu titik di ViewModel (6 tes), serta golden dengan sorotan aktif. Yang
    belum: geser horizontal di dalam LazyColumn (apakah gulir vertikal tetap normal), ketukan
    untuk menyalakan/mematikan sorotan, dan perilaku di layar kecil.
42. **Sorotan mengikuti waktu titik, bukan indeks.** Kalau refresh menghasilkan ember dengan
    `ts` yang sama persis, posisi dipertahankan; kalau titiknya hilang dari jendela, sorotan
    dilepas. Diasumsikan `vps_series` memakai `date_bin` dengan `p_from` tetap — kalau `p_from`
    bergeser per panggilan (mis. `now()`), setiap refresh akan melepas sorotan.
43. **Grafik satu titik digambar sebagai garis datar selebar kanvas.** Itu pilihan sadar (data
    satu ember = satu nilai rata-rata), bukan bug, tetapi secara visual bisa disalahartikan
    sebagai "stabil sepanjang rentang". Belum ada penanda "1 titik" di UI.
44. **Kartu memori tidak punya grafik**, hanya bar + angka terakhir, padahal dokumen menyebut
    "grafik CPU/memori/disk/jaringan". Disk juga tanpa riwayat. Kalau riwayat memori/disk
    dibutuhkan, `vps_series` sudah mengembalikan `mem_used`/`disk_used` — tinggal kartunya.
45. **Aksesibilitas grafik belum diuji TalkBack.** Ada aksi khusus "Titik sebelumnya/berikutnya/
    kembali ke nilai terakhir", tetapi belum dicoba dengan TalkBack nyata; angka hero tetap
    terbaca sebagai teks biasa.
46. **Dua banner tidak pernah tampil bersamaan**: saat `error != null`, pesan "agent tidak
    mengirim" disembunyikan karena penyebabnya tidak bisa dibedakan dari HP yang offline. Itu
    keputusan sadar, tetapi berarti pengguna dengan jaringan sehat + agent mati **dan** error
    sesaat hanya melihat satu pesan.
47. **`last_payload.disk` ditulis ulang ke cache** (`VpsHost.toDto`). Ukurannya kecil (≤ beberapa
    mount), tetapi berarti cache memuat data yang juga ada di server; belum ada pemangkasan bila
    suatu saat agent mengirim puluhan mount.

## 7. CI

48. **`release-smoke (34)` gagal karena Play Services mati, bukan aplikasi.** Logcat run
    `48753519816`: `Killing … com.rosyidputrar.taskify … depends on provider
    com.google.android.gms/.fonts.provider.FontsProvider in dying proc
    com.google.android.gms.persistent`. Proses gms di emulator runner menghembuskan napas,
    dan aplikasi ikut dimatikan sistem karena bergantung pada FontsProvider-nya. Kegagalan
    yang sama pernah muncul di `main` (run `48538695348`) dan tidak muncul di dua run
    sebelumnya dengan kode yang sama. Belum ada retry di workflow; kalau sering berulang,
    tambahkan satu kali ulang khusus job ini, jangan buat seluruh pipeline hijau-palsu.

49. **Rentang 1j/6j/7h dulu tidak bereaksi** karena `range.collect { repository.series(...).collect { } }`
    (collect di dalam collect menahan emisi rentang berikutnya). Kini `flatMapLatest` dan
    dikunci tes yang memeriksa deret **berbeda** per rentang. Kalau kelak ada rentang baru,
    pastikan cache punya kunci per rentang — kalau tidak, semua rentang akan memakai deret yang
    sama tanpa galat.
50. **Padding dok dipindah dari `Modifier.padding` ke `contentPadding` daftar.** Isi layar
    sekarang menggulir di bawah dok, sama seperti Catatan/Tugas. Konsekuensinya header ikut
    lewat di bawah status bar saat digulir (tanpa scrim). Belum diuji di layar dengan notch
    tinggi atau saat dock bermini-player (ruang bawah bertambah 68dp).
51. **Hapus host dari detail** memakai dialog konfirmasi lalu `admin.delete` + penyegaran cache
    daftar. Bila backend menghapus tetapi `refreshHosts` gagal, kartu host tetap tampil sampai
    penyegaran berikutnya (data lama di cache, bukan crash).

## 8. P3c (layar akses SSH)

52. **`SshKeyStore` ternyata tidak terdaftar di Koin.** `TerminalViewModel` meminta `get()`
    untuk kelas itu, jadi menekan Buka terminal akan gagal dengan `NoDefinitionFound`
    — bukan salah koneksi, murni wiring. Bug ini tidak pernah muncul karena tombolnya belum
    pernah ditekan. Kini `single { SshKeyStore(androidContext()) }`, dan `clear()` ikut dipanggil
    saat keluar akun.
53. **Kunci publik tidak didaftarkan ke server** (tabel `vps_ssh_keys` tetap kosong). Layar
    menyediakan perintah `authorized_keys` untuk ditempel manual. Akibatnya `install.sh --pubkey`
    pada pemasangan berikutnya tidak bisa dipakai dari aplikasi; perlu `register-key` kalau mau
    sekali-tempel.
54. **Validasi klien menyalin aturan server** (`^[A-Za-z0-9._:-]{1,255}$` untuk host,
    `^[A-Za-z0-9._-]{1,64}$` untuk user, port 1–65535). Kalau aturan di `_shared/vps.ts`
    berubah, dua tempat ini harus diubah bersama — belum ada tes lintas bahasa yang mengunci.
55. **Kunci perangkat gagal dibuat di HP pengguna** (layar Akses SSH menampilkan "kunci belum
    bisa dibuat"). Keygen JSch lolos di JVM, jadi tersangkanya lapisan AndroidKeyStore —
    tetapi kode lama menelan galatnya sehingga penyebabnya tidak diketahui. Sekarang
    `SshKeyException` menyebut tahapnya (`keygen`/`cipher`/`keystore`/`encrypt`), pesannya
    tampil di layar + logcat `TaskifyVps`, ada tombol "Coba buat lagi", dan keygen punya
    cadangan RSA 3072 bila perangkat menolak ECDSA.
    **Penyebabnya ternyata R8, bukan perangkat:** kelas JSch dimuat lewat `Class.forName`
    (`com.jcraft.jsch.jce.KeyPairGenECDSA`), jadi R8 membuangnya di build rilis dan RSA pun
    ikut hilang. Diperbaiki dengan `core/ssh/consumer-rules.pro` (`-keep class
    com.jcraft.jsch.jce.**`) dan penjaga di CI yang memeriksa DEX rilis masih memuat kelas itu.
    Build debug tidak pernah menunjukkan gejala ini karena tidak minify — jadi **semua uji
    SSH sebelumnya hanya membuktikan build debug**.
56. **Koneksi terminal tetap belum pernah diuji ke VPS sungguhan.** Setelah pengaturan SSH
    disimpan, yang teruji baru: pengiriman `SshTarget`, penyegaran cache, dan tampilan layar
    (golden `vps_ssh_light.png`). Handshake, `authorized_keys`, pin host key, PTY, dan resize
    baru bisa dibuktikan di perangkat.

57. **Terminal: kegagalan di perangkat menampilkan pesan generik** ("Gagal menyambung ke VPS.")
    padahal `SshErrors` punya pesan spesifik. Sebabnya, jenis galatnya tidak dikenali. Sekarang
    pesan asli pustaka ditampilkan kecil di bawahnya (`errorDetail`) dan dicatat di logcat
    `TaskifyVps`. **Belum diketahui** galat mana yang muncul di perangkat pengguna.
58. **Dibuktikan dengan probe JVM ke VPS nyata** (43.156.129.107, kunci sementara):
    host key TOFU dipanggil (fingerprint `SHA256:RvDk…`), lalu `Auth fail for methods
    'publickey'` dan pesannya dipetakan benar. Artinya tumpukan JSch di aplikasi (kex, cipher,
    host key, auth publik) **bekerja** di luar build rilis; yang gagal di perangkat adalah hal
    lain. Probe ini tidak di-commit karena bergantung pada host eksternal.
59. **Alamat di layar Akses SSH (43.156.129.107) bukan mesin tempat agent berjalan.**
    Kunci perangkat harus ditempel di `~/.ssh/authorized_keys` mesin yang **alamatnya diisi di
    aplikasi**, bukan di mesin lain. Ini sumber kebingungan yang mudah terjadi.
