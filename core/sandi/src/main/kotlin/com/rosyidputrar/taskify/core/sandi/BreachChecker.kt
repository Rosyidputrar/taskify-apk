package com.rosyidputrar.taskify.core.sandi

import com.rosyidputrar.taskify.core.domain.sandi.BreachRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/** Mengambil daftar akhiran hash untuk satu awalan 5 karakter. */
fun interface BreachSource {
    suspend fun range(prefix: String): String
}

/**
 * Database kebocoran publik Pwned Passwords. Yang dikirim HANYA 5 karakter awal hash (dimiliki bersama
 * ratusan ribu sandi lain); `Add-Padding` menyamarkan ukuran jawabannya dari pengamat jaringan.
 */
class PwnedPasswordsSource : BreachSource {
    override suspend fun range(prefix: String): String = withContext(Dispatchers.IO) {
        require(BreachRange.isPrefix(prefix)) { "Awalan hash tidak valid" }
        val connection = URL("https://api.pwnedpasswords.com/range/$prefix").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Add-Padding", "true")
            connection.setRequestProperty("User-Agent", "password-breach-check")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object { const val TIMEOUT_MS = 15_000 }
}

class BreachChecker(private val source: BreachSource = PwnedPasswordsSource()) {
    /**
     * Sandi → berapa kali muncul di kebocoran (hanya yang bocor). Satu permintaan gagal = seluruh
     * pemeriksaan gagal: sandi yang belum terperiksa tidak boleh tampak aman.
     */
    suspend fun check(passwords: Collection<String>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Map<String, Long> =
        withContext(Dispatchers.Default) {
            val hashes = passwords.filter { it.isNotEmpty() }.distinct().associateWith(BreachRange::sha1)
            val byPrefix = hashes.entries.groupBy({ it.value.take(BreachRange.PREFIX) }, { it.key to it.value })
            val gate = Semaphore(PARALLEL)
            val done = AtomicInteger()
            onProgress(0, byPrefix.size)
            coroutineScope {
                byPrefix.map { (prefix, list) ->
                    async {
                        gate.withPermit {
                            val body = source.range(prefix)
                            val found = list.map { (password, hash) -> password to BreachRange.count(body, hash) }
                            onProgress(done.incrementAndGet(), byPrefix.size)
                            found
                        }
                    }
                }.awaitAll()
            }.flatten().filter { it.second > 0 }.toMap()
        }

    private companion object { const val PARALLEL = 6 }
}
