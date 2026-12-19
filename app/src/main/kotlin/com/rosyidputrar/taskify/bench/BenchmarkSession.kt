package com.rosyidputrar.taskify.bench

import com.rosyidputrar.taskify.core.data.TaskifyDatabase
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.bench.BenchmarkData
import com.rosyidputrar.taskify.core.store.search.SearchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * HANYA build `benchmark` (BuildConfig.BENCHMARK): sesi lokal tanpa server untuk Macrobenchmark.
 * Database disiapkan untuk user tetap dan diisi data besar sekali per instalasi, lalu gerbang
 * dibuka. Tidak pernah tersambung ke Supabase/PowerSync (build ini tanpa konfigurasi server).
 */
class BenchmarkSession(
    private val database: TaskifyDatabase,
    private val search: SearchRepository,
    private val scope: CoroutineScope,
) {
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    fun start() {
        scope.launch(Dispatchers.IO) {
            database.prepareFor(BenchmarkData.USER_ID)
            // Indeks pencarian dulu: trigger FTS ikut mengindeks data yang di-seed.
            runCatching { search.setup() }
            if (!BenchmarkData.isSeeded(database.db)) BenchmarkData.seed(database.db, Dates.today())
            _ready.value = true
        }
    }
}
