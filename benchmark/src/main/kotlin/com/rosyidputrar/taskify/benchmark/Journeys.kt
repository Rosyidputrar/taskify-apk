package com.rosyidputrar.taskify.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

/** Paket APK :app build `benchmark`. */
const val TARGET_PACKAGE = "com.rosyidputrar.taskify.benchmark"

/** Pembukaan pertama mengisi data besar (BenchmarkData) — beri waktu lama. */
private const val FIRST_OPEN_TIMEOUT_MS = 180_000L
private const val UI_TIMEOUT_MS = 10_000L

/**
 * Pencocok teks ATAU content description dengan regex. Compose menggabungkan semantik anak dari
 * elemen yang bisa diketuk (kartu modul → "Jurnal, Tulis harian & mood"; kartu jurnal memakai
 * content description sendiri), jadi pencocokan teks persis tidak bisa diandalkan.
 */
class Match(regex: String) {
    private val pattern: Pattern = Pattern.compile(regex, Pattern.DOTALL)
    fun find(scope: MacrobenchmarkScope): UiObject2? =
        scope.device.findObject(By.text(pattern)) ?: scope.device.findObject(By.desc(pattern))
}

fun startsWith(prefix: String) = Match(Pattern.quote(prefix) + ".*")
fun contains(part: String) = Match(".*" + Pattern.quote(part) + ".*")
fun containsRegex(regex: String) = Match(".*$regex.*")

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
    "Review" to null,
    "Berkas" to null,
)

/** Siapkan izin & buka aplikasi sampai dok tampil (gerbang terbuka, data sudah di-seed). */
fun MacrobenchmarkScope.openApp() {
    device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.POST_NOTIFICATIONS")
    startActivityAndWait()
    check(device.wait(Until.hasObject(By.desc("Ruang")), FIRST_OPEN_TIMEOUT_MS)) { "Dok (tab Ruang) tidak muncul — gerbang benchmark tidak terbuka?" }
    device.waitForIdle()
}

fun MacrobenchmarkScope.goToRoom() {
    checkNotNull(device.findObject(By.desc("Ruang"))) { "Tab Ruang tidak ada" }.click()
    checkNotNull(waitFor(startsWith("Ruang"))) { "Layar Ruang tidak tampil" }
    device.waitForIdle()
}

/** Kartu modul di Ruang; digulir bila perlu (layar emulator kecil). */
private fun MacrobenchmarkScope.findModuleCard(module: String): UiObject2? {
    val card = startsWith(module)
    card.find(this)?.let { return it }
    val list = device.findObject(By.scrollable(true)) ?: return null
    repeat(4) {
        list.scroll(Direction.DOWN, 0.6f)
        card.find(this)?.let { return it }
    }
    repeat(8) {
        list.scroll(Direction.UP, 0.6f)
        card.find(this)?.let { return it }
    }
    return null
}

/** Ruang → buka modul → tunggu isinya. */
fun MacrobenchmarkScope.openModule(module: String, loaded: Match?) {
    checkNotNull(findModuleCard(module)) { "Kartu modul '$module' tidak ditemukan di Ruang" }.click()
    if (loaded != null) checkNotNull(waitFor(loaded)) { "Isi '$module' tidak termuat" }
    device.waitForIdle()
}

/** Ruang → buka [module] → tunggu isi → kembali ke Ruang. */
fun MacrobenchmarkScope.openModuleFromRoom(module: String, loaded: Match?) {
    openModule(module, loaded)
    device.pressBack()
    checkNotNull(waitFor(startsWith("Ruang"))) { "Tidak kembali ke Ruang dari '$module'" }
    device.waitForIdle()
}

/** Tugas: buka sheet detail sebuah tugas lalu tutup. */
fun MacrobenchmarkScope.openTaskDetail() {
    checkNotNull(waitFor(containsRegex("Tugas \\d+"))) { "Baris tugas tidak ada" }.click()
    Thread.sleep(800)
    device.waitForIdle()
    device.pressBack()
    device.waitForIdle()
}

/** Jurnal: buka editor entri teratas (Markdown panjang) lalu kembali. */
fun MacrobenchmarkScope.openJournalEditor() {
    checkNotNull(waitFor(containsRegex("Hari ke-\\d+"))) { "Entri jurnal tidak ada" }.click()
    waitFor(contains("Ringkasan"))
    device.waitForIdle()
    device.pressBack()
    device.waitForIdle()
}

/** Gulir daftar besar (kibas bolak-balik). */
fun MacrobenchmarkScope.flingList() {
    val list = checkNotNull(device.findObject(By.scrollable(true))) { "Tidak ada daftar yang bisa digulir" }
    list.setGestureMargin(device.displayWidth / 5)
    repeat(2) {
        list.fling(Direction.DOWN)
        device.waitForIdle()
    }
    list.fling(Direction.UP)
    device.waitForIdle()
}

/** Kalender: geser bulan beberapa kali. */
fun MacrobenchmarkScope.swipeCalendarMonths() {
    checkNotNull(device.findObject(By.desc("Kalender"))) { "Tab Kalender tidak ada" }.click()
    checkNotNull(waitFor(startsWith("Kalender"))) { "Layar Kalender tidak tampil" }
    device.waitForIdle()
    val w = device.displayWidth
    val y = device.displayHeight * 2 / 5
    repeat(3) {
        device.swipe(w * 4 / 5, y, w / 5, y, 20)
        device.waitForIdle()
    }
    repeat(3) {
        device.swipe(w / 5, y, w * 4 / 5, y, 20)
        device.waitForIdle()
    }
}
