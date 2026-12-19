package com.rosyidputrar.taskify.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

/** Paket APK :app build `benchmark`. */
const val TARGET_PACKAGE = "com.rosyidputrar.taskify.benchmark"

/** Pembukaan pertama mengisi data besar (BenchmarkData) — beri waktu lama. */
private const val FIRST_OPEN_TIMEOUT_MS = 180_000L
private const val UI_TIMEOUT_MS = 10_000L

/**
 * Modul yang dibuka dari Ruang + teks yang menandakan isinya sudah termuat (data BenchmarkData).
 * null = cukup tunggu sampai UI diam.
 */
val ROOM_MODULES: List<Pair<String, BySelector?>> = listOf(
    "Jurnal" to By.textStartsWith("Hari ke-"),
    "Tugas" to By.textStartsWith("Tugas "),
    "Catatan" to By.textStartsWith("Catatan "),
    "Keuangan" to By.textContains("Rp"),
    "Vault Kode" to By.textStartsWith("Snippet "),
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
    device.findObject(By.desc("Ruang"))?.click()
    check(device.wait(Until.hasObject(By.text("Ruang")), UI_TIMEOUT_MS)) { "Layar Ruang tidak tampil" }
    device.waitForIdle()
}

/** Ruang → buka [module] → tunggu isi → kembali ke Ruang. */
fun MacrobenchmarkScope.openModuleFromRoom(module: String, loaded: BySelector?) {
    var card = device.findObject(By.text(module))
    if (card == null) {
        device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f)
        card = device.wait(Until.findObject(By.text(module)), UI_TIMEOUT_MS)
    }
    checkNotNull(card) { "Kartu modul '$module' tidak ditemukan di Ruang" }.click()
    if (loaded != null) check(device.wait(Until.hasObject(loaded), UI_TIMEOUT_MS)) { "Isi '$module' tidak termuat" }
    device.waitForIdle()
    device.pressBack()
    device.wait(Until.hasObject(By.text("Ruang")), UI_TIMEOUT_MS)
    device.waitForIdle()
}

/** Tugas: buka sheet detail sebuah tugas lalu tutup. */
fun MacrobenchmarkScope.openTaskDetail() {
    val row = checkNotNull(device.wait(Until.findObject(By.textStartsWith("Tugas ")), UI_TIMEOUT_MS)) { "Baris tugas tidak ada" }
    row.click()
    device.wait(Until.hasObject(By.text("Subtugas")), UI_TIMEOUT_MS)
    device.waitForIdle()
    device.pressBack()
    device.waitForIdle()
}

/** Jurnal: buka editor entri teratas (Markdown panjang) lalu kembali. */
fun MacrobenchmarkScope.openJournalEditor() {
    val entry = checkNotNull(device.wait(Until.findObject(By.textStartsWith("Hari ke-")), UI_TIMEOUT_MS)) { "Entri jurnal tidak ada" }
    entry.click()
    device.wait(Until.hasObject(By.text("Ringkasan")), UI_TIMEOUT_MS)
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
    device.findObject(By.desc("Kalender"))?.click()
    device.wait(Until.hasObject(By.text("Kalender")), UI_TIMEOUT_MS)
    device.waitForIdle()
    val w = device.displayWidth
    val y = device.displayHeight / 3
    repeat(3) {
        device.swipe(w * 4 / 5, y, w / 5, y, 20)
        device.waitForIdle()
    }
    repeat(3) {
        device.swipe(w / 5, y, w * 4 / 5, y, 20)
        device.waitForIdle()
    }
}
