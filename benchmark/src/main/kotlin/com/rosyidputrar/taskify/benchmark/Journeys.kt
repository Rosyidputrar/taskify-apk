package com.rosyidputrar.taskify.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import androidx.benchmark.Outputs
import java.io.FileOutputStream

/**
 * Gagal dengan jejak: hierarki UI & tangkapan layar disimpan ke output tes (ikut diunggah CI),
 * supaya langkah yang gagal di emulator bisa didiagnosis tanpa menebak.
 */
fun MacrobenchmarkScope.fail(message: String): Nothing {
    val tag = message.replace(Regex("[^A-Za-z0-9]+"), "_").take(40) + "_" + System.currentTimeMillis()
    runCatching { Outputs.writeFile("ui_$tag.xml") { f -> FileOutputStream(f).use { device.dumpWindowHierarchy(it) } } }
    runCatching { Outputs.writeFile("screen_$tag.png") { f -> device.takeScreenshot(f) } }
    throw IllegalStateException(message)
}

fun <T : Any> MacrobenchmarkScope.need(value: T?, message: () -> String): T = value ?: fail(message())

/** Paket APK :app build `benchmark`. */
const val TARGET_PACKAGE = "com.rosyidputrar.taskify.benchmark"

/** Pembukaan pertama mengisi data besar (BenchmarkData) — beri waktu lama. */
private const val FIRST_OPEN_TIMEOUT_MS = 180_000L
private const val UI_TIMEOUT_MS = 10_000L
private const val SCROLL_SETTLE_MS = 700L
private val EDITOR_MARKER = By.descStartsWith("Tanggal ")

/**
 * Pencocok teks ATAU content description dengan regex. Compose menggabungkan semantik anak dari
 * elemen yang bisa diketuk (kartu modul → "Jurnal, Tulis harian & mood"; kartu jurnal memakai
 * content description sendiri), jadi pencocokan teks persis tidak bisa diandalkan.
 */
class Match(regex: String) {
    private val pattern: Pattern = Pattern.compile(regex, Pattern.DOTALL)
    fun find(scope: MacrobenchmarkScope): UiObject2? =
        scope.device.findObject(By.text(pattern)) ?: scope.device.findObject(By.desc(pattern))

    /**
     * Elemen yang aman DIKETUK: titik tengahnya di atas dok mengambang. Di layar kecil, baris
     * daftar bisa berada di balik dok — mengetuknya malah mengenai tombol Tangkap.
     */
    fun findTappable(scope: MacrobenchmarkScope): UiObject2? {
        val limit = dockTop(scope)
        val all = scope.device.findObjects(By.text(pattern)) + scope.device.findObjects(By.desc(pattern))
        return all.firstOrNull { o -> runCatching { o.visibleBounds.centerY() < limit }.getOrDefault(false) }
    }
}

/** Batas atas dok (pegangan "Tarik ke atas"); tanpa dok = bawah layar. */
private fun dockTop(scope: MacrobenchmarkScope): Int =
    scope.device.findObject(By.desc("Tarik ke atas untuk mencari"))?.visibleBounds?.top ?: scope.device.displayHeight

fun startsWith(prefix: String) = Match(Pattern.quote(prefix) + ".*")
fun contains(part: String) = Match(".*" + Pattern.quote(part) + ".*")
fun containsRegex(regex: String) = Match(".*$regex.*")

/*
 * Penanda ISI layar, bukan label dok. Dok juga punya "Kalender" & "Ruang": menunggu teks itu
 * langsung lolos sebelum isi layar tersusun, sehingga kerja membuka layar ikut terukur sebagai
 * frame gestur berikutnya (dan tidak adil untuk layar yang menunda isi sampai animasi selesai).
 */
/** Judul bulan di Kalender, mis. "Desember 2026". */
private val CALENDAR_MONTH_TITLE = Match("\\p{L}+ \\d{4}")
/**
 * Subjudul kartu modul di Ruang (TaskifyModule) — hanya ada di Ruang, bukan di dok atau layar
 * modul, dan selalu ada yang terlihat ke mana pun Ruang tergulir (kepala layar bisa tergulir
 * keluar saat kembali dari kartu bawah seperti Review).
 */
private val ROOM_CARD = Match(
    listOf(
        "Ringkasan, fokus, aktivitas", "Quick add, subtask, berulang", "Pusat semua aktivitas",
        "Tulis harian & mood", "Harian & bebas", "Dompet, anggaran, hutang", "Snippet, project, konfigurasi",
        "Brankas terenkripsi & TOTP", "Tautan unduh sementara", "Mingguan, bulanan, heatmap",
        "Tahan sebuah kartu.*",
    ).joinToString("|", prefix = "(?:", postfix = ")") { if (it.endsWith(".*")) Pattern.quote(it.removeSuffix(".*")) + ".*" else Pattern.quote(it) },
)

/** Tunggu elemen yang bisa diketuk (di atas dok). */
fun MacrobenchmarkScope.waitForTappable(match: Match, timeoutMs: Long = UI_TIMEOUT_MS): UiObject2? {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
        match.findTappable(this)?.let { return it }
        Thread.sleep(100)
    }
    return null
}

/**
 * Elemen yang bisa diketuk, menggulir daftar bila perlu: di layar kecil kepala layar (mis. Jurnal)
 * bisa mendorong semua baris ke balik dok.
 */
fun MacrobenchmarkScope.findTappableScrolling(match: Match): UiObject2? {
    waitForTappable(match, timeoutMs = 3_000)?.let { return it }
    // Usap manual di tengah layar: gesture scroll() UiAutomator dimulai dekat tepi bawah daftar —
    // tepat di dok, yang menangkap tarikan itu sebagai gestur membuka Spotlight.
    val x = device.displayWidth / 2
    val h = device.displayHeight
    repeat(5) {
        // Usapan lambat (banyak langkah) agar sisa luncuran kecil.
        device.swipe(x, h * 55 / 100, x, h * 25 / 100, 60)
        awaitScrollSettled()
        match.findTappable(this)?.let { return it }
    }
    return null
}

/**
 * Tunggu daftar berhenti meluncur. Ketukan pada daftar yang masih bergerak hanya menghentikan
 * luncurannya (tidak mengklik baris) — sebab editor jurnal "tidak terbuka" di CI.
 */
fun MacrobenchmarkScope.awaitScrollSettled() {
    device.waitForIdle()
    Thread.sleep(SCROLL_SETTLE_MS)
    device.waitForIdle()
}

fun MacrobenchmarkScope.waitFor(match: Match, timeoutMs: Long = UI_TIMEOUT_MS): UiObject2? {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
        match.find(this)?.let { return it }
        Thread.sleep(100)
    }
    return null
}

/**
 * Modul yang dibuka dari Ruang + pola yang menandakan isinya sudah termuat (data BenchmarkData).
 * null = cukup tunggu sampai UI diam.
 */
val ROOM_MODULES: List<Pair<String, Match?>> = listOf(
    "Jurnal" to containsRegex("Hari ke-\\d+"),
    "Tugas" to containsRegex("Tugas \\d+"),
    "Catatan" to containsRegex("Catatan \\d+"),
    "Keuangan" to contains("Rp"),
    "Vault Kode" to containsRegex("Snippet \\d+"),
    "Review" to startsWith("Periode sebelumnya"),
    "Berkas" to null,
)

/** Siapkan izin & buka aplikasi sampai dok tampil (gerbang terbuka, data sudah di-seed). */
fun MacrobenchmarkScope.openApp() {
    device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.POST_NOTIFICATIONS")
    startActivityAndWait()
    if (!device.wait(Until.hasObject(By.desc("Ruang")), FIRST_OPEN_TIMEOUT_MS)) fail("Dok (tab Ruang) tidak muncul — gerbang benchmark tidak terbuka?")
    device.waitForIdle()
}

/**
 * Tab dok bernama [name]. Tab yang TIDAK aktif hanya punya content description; tab yang aktif
 * menampilkan labelnya sebagai teks (di dalam area dok).
 */
private fun MacrobenchmarkScope.dockTab(name: String): UiObject2? =
    device.findObject(By.desc(name))
        ?: device.findObjects(By.text(name)).firstOrNull { runCatching { it.visibleBounds.top >= dockTop(this) }.getOrDefault(false) }

fun MacrobenchmarkScope.goToRoom() {
    if (ROOM_CARD.find(this) != null) return
    need(dockTab("Ruang")) { "Tab Ruang tidak ada" }.click()
    need(waitFor(ROOM_CARD)) { "Layar Ruang tidak tampil" }
    device.waitForIdle()
}

/**
 * Subjudul kartu modul di Ruang (TaskifyModule) — hanya ada di Ruang, bukan di dok atau layar
 * modul, dan selalu ada yang terlihat ke mana pun Ruang tergulir (kepala layar bisa tergulir
 * keluar saat kembali dari kartu bawah seperti Review).
 */
private fun MacrobenchmarkScope.findModuleCard(module: String): UiObject2? {
    val card = startsWith(module)
    card.findTappable(this)?.let { return it }
    // Daftar dicari ulang di tiap langkah: setelah digulir, objek lama bisa basi (StaleObjectException).
    fun scrollOnce(direction: Direction) = runCatching { device.findObject(By.scrollable(true))?.scroll(direction, 0.6f) }
    repeat(4) {
        scrollOnce(Direction.DOWN)
        device.waitForIdle()
        card.findTappable(this)?.let { return it }
    }
    repeat(8) {
        scrollOnce(Direction.UP)
        device.waitForIdle()
        card.findTappable(this)?.let { return it }
    }
    return null
}

/** Ruang → buka modul → tunggu isinya. */
fun MacrobenchmarkScope.openModule(module: String, loaded: Match?) {
    need(findModuleCard(module)) { "Kartu modul '$module' tidak ditemukan di Ruang" }.click()
    if (loaded != null) need(waitFor(loaded)) { "Isi '$module' tidak termuat" }
    device.waitForIdle()
}

/** Ruang → buka [module] → tunggu isi → kembali ke Ruang. */
fun MacrobenchmarkScope.openModuleFromRoom(module: String, loaded: Match?) {
    openModule(module, loaded)
    // Tekan kembali lagi HANYA bila Ruang belum tampil (back yang jatuh di tengah transisi masuk
    // bisa tidak berefek). Diperiksa dulu tiap kali, jadi tidak terlanjur keluar dari Ruang.
    repeat(3) {
        if (ROOM_CARD.find(this) != null) return@repeat
        device.pressBack()
        waitFor(ROOM_CARD, timeoutMs = 3_000)
    }
    need(waitFor(ROOM_CARD)) { "Tidak kembali ke Ruang dari '$module'" }
    device.waitForIdle()
}

/** Tugas: buka sheet detail sebuah tugas lalu tutup. */
fun MacrobenchmarkScope.openTaskDetail() {
    need(findTappableScrolling(containsRegex("Tugas \\d+"))) { "Baris tugas tidak ada" }.click()
    Thread.sleep(800)
    device.waitForIdle()
    device.pressBack()
    device.waitForIdle()
}

/** Jurnal: buka editor sebuah entri lalu kembali ke daftar Jurnal. */
fun MacrobenchmarkScope.openJournalEditor() {
    val entry = containsRegex("Hari ke-\\d+")
    // Penanda editor: chip tanggal di bilah atas ("Tanggal …, ubah"), tidak ada di daftar Jurnal.
    // Ketukan diulang sekali bila yang pertama hanya menghentikan sisa luncuran daftar.
    val opened = (1..2).any {
        need(findTappableScrolling(entry)) { "Entri jurnal tidak ada" }.click()
        device.wait(Until.hasObject(EDITOR_MARKER), UI_TIMEOUT_MS / 2)
    }
    if (!opened) fail("Editor jurnal tidak terbuka")
    device.waitForIdle()
    // Kembali satu langkah saja: tekan lagi hanya bila editor masih tampil (mis. back pertama menutup keyboard).
    // Menekan back tanpa memeriksa bisa terlanjur keluar dari Jurnal ke Ruang.
    repeat(2) {
        if (device.findObject(EDITOR_MARKER) == null) return@repeat
        device.pressBack()
        device.wait(Until.gone(EDITOR_MARKER), UI_TIMEOUT_MS)
    }
    need(waitFor(containsRegex("Hari ke-\\d+"))) { "Tidak kembali ke daftar Jurnal dari editor" }
    device.waitForIdle()
}

/** Gulir daftar besar (kibas bolak-balik). Daftar dicari ulang tiap kibasan (objek lama basi). */
fun MacrobenchmarkScope.flingList() {
    fun fling(direction: Direction) {
        val list = need(device.findObject(By.scrollable(true))) { "Tidak ada daftar yang bisa digulir" }
        runCatching {
            list.setGestureMargin(device.displayWidth / 5)
            list.fling(direction)
        }
        device.waitForIdle()
    }
    fling(Direction.DOWN)
    fling(Direction.DOWN)
    fling(Direction.UP)
}

/** Posisi Y baris tanggal 15; dicoba ulang sebentar bila objek basi di tengah animasi bulan. */
private fun MacrobenchmarkScope.dayRowY(): Int? {
    val end = System.currentTimeMillis() + 3_000
    while (System.currentTimeMillis() < end) {
        runCatching { device.findObject(By.text("15"))?.visibleBounds?.centerY() }.getOrNull()?.let { return it }
        Thread.sleep(100)
    }
    return null
}

/** Buka tab Kalender dan tunggu isinya (judul bulan). Dipakai di setup, tidak diukur. */
fun MacrobenchmarkScope.openCalendar() {
    if (CALENDAR_MONTH_TITLE.find(this) != null) return
    need(dockTab("Kalender")) { "Tab Kalender tidak ada" }.click()
    need(waitFor(CALENDAR_MONTH_TITLE)) { "Isi Kalender tidak tampil" }
    device.waitForIdle()
}

/**
 * Kalender: geser bulan beberapa kali, TEPAT di atas grid tanggal (baris yang memuat tanggal 15).
 * Dulu usapan di 2/5 tinggi layar bisa jatuh di luar grid, sehingga yang terukur hanya pembukaan tab.
 */
fun MacrobenchmarkScope.swipeCalendarMonths() {
    val w = device.displayWidth
    fun swipe(fromX: Int, toX: Int) {
        // Dicari ulang tiap usapan; objek lama basi setelah bulan berganti (StaleObjectException).
        val y = need(dayRowY()) { "Sel tanggal 15 tidak ada di grid" }
        device.swipe(fromX, y, toX, y, 20)
        awaitScrollSettled()
    }
    repeat(3) { swipe(w * 4 / 5, w / 5) }
    repeat(3) { swipe(w / 5, w * 4 / 5) }
}
