# Desain Taskify APK — "Kertas & Tinta"

Diperbarui: 2026-12-13. Warna, spasi, bentuk, dan tipografi di bawah diperiksa ulang terhadap
`core/designsystem` pada tanggal tersebut; sumber kebenaran tetap kode.

Dokumen acuan singkat untuk warna, tipografi, jarak, dan komponen. Sumber kebenaran tetap kode di
`core/designsystem`; dokumen ini menjelaskan cara memakainya agar layar baru tidak menambah nilai
literal sendiri. Latar keputusan ada di [`PLAN.md`](PLAN.md) §2.

## 1. Prinsip

- **Permukaan solid, bukan kaca.** Kertas krem hangat di tema terang, tinta arang kebiruan di tema
  gelap. Tanpa blur, tanpa gradasi latar.
- **Penanda indeks, bukan ikon berwarna-warni.** Satu warna datar per modul dipakai sebagai tab di
  tepi kartu, judul bagian, dan strip lini waktu.
- **Tipografi memimpin.** Serif untuk judul/angka besar, sans untuk isi/kontrol, mono untuk kode.
- **Aksesibilitas sejak awal.** Kontras teks ≥ 4.5:1, target sentuh ≥ 48 dp, dan tata letak harus
  tetap terbaca pada skala huruf 160%. Label satu baris memakai `FitText`, bukan ellipsis acak.

## 2. Palet

Token di `theme/Palette.kt` (`Paper`, `Ink`) dijahit menjadi `ColorScheme` Material 3 oleh
`ThemeEngine`. Jangan mengambil warna langsung dari `Paper`/`Ink` di layar; pakai peran Material.

| Peran | Terang (Kertas) | Gelap (Tinta) |
| --- | --- | --- |
| `background` | `#F3EEE4` | `#121518` |
| `surface` | `#FAF7F1` | `#171B1F` |
| `surfaceContainerLow` | `#F6F1E8` | `#1A1F24` |
| `surfaceContainer` | `#EEE7DB` | `#1F252B` |
| `surfaceContainerHighest` | `#DFD6C6` | `#30383F` |
| `onBackground` / `onSurface` | `#1F1C17` | `#ECE5D8` |
| `onSurfaceVariant` | `#5A5348` | `#B9B1A3` |
| `outlineVariant` | `#D3CABA` | `#3A4148` |
| `primary` | `#1D5867` | `#8FD0DF` |
| `secondary` | `#9C4A27` | `#F2B394` |
| `tertiary` | `#7A5A00` | `#E7C45A` |
| `error` | `#B3261E` | `#F2B8B5` |

**Warna modul.** `TaskifyModule` menyimpan pasangan `light`/`dark` (mis. Tugas `#A8341A` /
`#FF9A7A`, Kalender `#1B6375` / `#7FC8DA`, Review `#566318` / `#C5D27A`). Akses selalu lewat
`TaskifyTheme.modules.accent(module)`, tint kartu lewat `TaskifyTheme.modules.tint(...)`, dan teks
di atas tab lewat `onAccent(...)`. Warna permukaan modul tersebut sudah lolos kontras 4.5:1.

**Warna bernama** (warna yang disimpan di DB: tag, dompet, kategori) ada di `NamedPalette` dan
diakses dengan `namedColor("rose")`. Nama tidak boleh diganti karena dipakai webapp.

## 3. Tipografi

Keluarga font di `theme/Type.kt`: **Fraunces** (serif), **Instrument Sans** (sans),
**JetBrains Mono** (mono). Skala Material yang dipakai:

| Token | Ukuran | Pemakaian |
| --- | --- | --- |
| `displayLarge` | 56 sp serif | angka hitung mundur fokus, angka besar |
| `displayMedium` | 44 sp serif | tanggal Beranda |
| `displaySmall` | 36 sp serif | judul layar (`ModuleHeader`) |
| `headlineLarge/Medium/Small` | 32/28/24 sp serif | judul kartu, judul bagian |
| `titleLarge` | 22 sp serif | header ringkas Kalender |
| `titleMedium` / `titleSmall` | 16/14 sp sans semibold | judul baris, sapaan, tombol |
| `bodyLarge/Medium/Small` | 16/14/12 sp sans | isi |
| `labelLarge/Medium/Small` | 14/12/11 sp sans semibold | kontrol, metadata |

Gaya tambahan `TaskifyTextStyles`:

- `indexLabel` — 11 sp kapital renggang. **Hanya untuk label tab indeks/nama modul.** Kalimat
  (mis. sapaan "Selamat pagi, Rosyid") memakai `titleSmall`/`titleMedium` dan tidak dikapitalkan.
- `numeric` — 34 sp serif untuk saldo/statistik.
- `code` — 13 sp mono untuk kode, sandi, TOTP.

Pada skala font besar, prioritaskan `FitText` (satu baris, mengecil bertahap sampai 9 sp) untuk
label tab, angka ring, dan ubin statistik.

## 4. Jarak & bentuk

`TaskifySpacing` (`theme/TaskifySpacing.kt`) adalah skala resmi:

| Token | Nilai | Pemakaian |
| --- | --- | --- |
| `screen` | 20 dp | tepi judul/konten utama |
| `grid` | 16 dp | grid bulan, header ringkas yang sejajar grid |
| `section` | 24 dp | jarak antarbagian besar |
| `card` | 16 dp | padding dalam kartu |
| `gap` | 8 dp | jarak antarelemen kecil |

Lebar baca dibatasi `ContentWidth.reading` (760 dp) untuk teks berurutan dan `ContentWidth.list`
(840 dp) untuk daftar/rak. Di layar HP batas ini tidak berpengaruh.

Bentuk dari `TaskifyShapes`: `extraSmall` 6, `small` 10, `medium` 16, `large` 22,
`extraLarge` 30 dp. Utamakan `MaterialTheme.shapes.*`; radius literal baru hanya bila bentuknya
memang khas (mis. tab indeks 8 dp di `IndexTab`).

## 5. Komponen inti

- **`IndexCard`** — kartu dengan tab warna modul di tepi kiri. Semua kartu konten memakai ini;
  `tinted = true` untuk kartu ringkasan/fokus. Konten selalu di dalam `ColumnScope`.
- **`ModuleHeader` / `IndexTab`** — kepala layar modul: tab ikon+nama modul kapital, judul serif,
  subjudul, lalu `RuledLine`. Tab indeks adalah penanda modul, bukan tempat kalimat.
- **`FitText`** — satu baris yang mengecil, bukan terpotong. Untuk label tab, angka statistik,
  chip periode, dan label ring.
- **`EmptyState`, `ListSkeleton`, `Loading`** — keadaan kosong/memuat yang konsisten. Jangan
  membuat teks "kosong" baru tanpa modul & aksi yang jelas.
- **`TaskifyDock` & NavigationRail** — navigasi utama HP/tablet. Hint keyboard (`⌘K`) hanya
  relevan bila perangkat punya keyboard fisik; perangkat sentuh cukup menampilkan "Cari".
- **Ring progres** (`ProgressRing`, `CountdownRing`, `FocusRing`) — busur = kemajuan, label di
  tengah memakai `FitText`. Ukuran ring mengikuti skala font agar angka tidak menabrak busur.
- **Editor & Markdown** — Tulis/Baca memakai tipografi yang sama; kanvas coretan memakai
  permukaan tema + garis batas + label "Kanvas", bukan latar putih paku.
- **Ikon** — selalu `ImageVector` Material (`Icons.*`) dengan `contentDescription` bila
  interaktif. Jangan memakai emoji/dingbat (🏆, ✓, ✕, !) sebagai ikon.

## 6. Checklist sebelum menambah layar

1. Warna dari `MaterialTheme.colorScheme` / `TaskifyTheme.modules` / `namedColor`; tidak ada
   `Color.White` atau hex lokal untuk permukaan.
2. Jarak dari `TaskifySpacing`; tidak menambah gutter 14/18/22 dp baru.
3. Tipografi dari skala Material atau `TaskifyTextStyles`; kalimat tidak memakai `indexLabel`.
4. Setiap target ketuk ≥ 48 dp dan punya label aksesibilitas.
5. Uji tema terang + gelap dan skala huruf 160% (`AccessibilityTest`).
