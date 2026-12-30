package com.rosyidputrar.taskify.core.domain.time

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/**
 * Jam `delay` berhenti selama HP tidur nyenyak. Menunggu langsung sampai tengah malam membuat aplikasi
 * yang dibuka pagi hari masih menampilkan kemarin, jadi tanggalnya diperiksa ulang paling lama tiap menit.
 */
private const val MAX_WAIT_MS = 60_000L

/** Tanggal hari ini (WIB) yang berganti sendiri tepat setelah tengah malam. */
fun todayFlow(clock: () -> Long = System::currentTimeMillis): Flow<String> = flow {
    while (true) {
        val now = clock()
        emit(Dates.today(now))
        val day = 86_400_000L
        val wibOffset = 7 * 3_600_000L
        delay(minOf(day - ((now + wibOffset) % day) + 250, MAX_WAIT_MS))
    }
}.distinctUntilChanged()

/** Hari yang sedang dilihat setelah tanggal berganti: yang melihat "hari ini" ikut pindah, yang membuka hari lampau tidak. */
fun followToday(selected: String, was: String, now: String): String = if (selected == was) now else selected
