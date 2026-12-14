package com.rosyidputrar.taskify.core.files

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import com.rosyidputrar.taskify.core.data.DevicePrefs
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * Jaring pengaman outbox lampiran yang lebih jarang dari polling 2 menit sebelumnya.
 *
 * Unggahan normal sudah event-driven: [AttachmentManager.commit] langsung mengantrekan
 * [UploadWorker] ber-constraint jaringan, dan pekerjaan itu bertahan setelah aplikasi ditutup.
 * Worker periodik ini hanya menyapu keadaan yang lolos dari jalur tersebut (mis. proses mati
 * tepat setelah baris `pending` dibuat, atau WorkManager dibersihkan sistem) — delapan jam
 * sekali, hanya saat ada jaringan, bukan tiap dua menit.
 */
class AttachmentOutboxWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params),
    KoinComponent {
    private val manager: AttachmentManager by inject()
    private val prefs: DevicePrefs by inject()

    override suspend fun doWork(): Result {
        // Modul server tidak dimuat saat aplikasi belum dikonfigurasi → pekerjaan lama bisa
        // dipulihkan WorkManager tanpa AttachmentManager di graf Koin. Jangan crash.
        val mgr = runCatching { manager }.getOrNull() ?: return Result.success()
        if (runCatching { prefs.dbOwner }.getOrNull() == null) return Result.success() // belum/tidak masuk akun
        return try {
            mgr.kickOutbox()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // pembatalan WorkManager bukan kegagalan yang perlu di-retry
        } catch (e: Exception) {
            android.util.Log.w("Taskify", "Sapuan outbox lampiran gagal", e)
            Result.retry()
        }
    }

    companion object {
        const val TAG = "taskify-outbox"
    }
}

/** Nama unik pekerjaan sapuan; dipakai juga saat keluar akun untuk membatalkannya. */
object AttachmentOutboxWork {
    const val UNIQUE_NAME = "attachment-outbox"
}

/** Permintaan sapuan outbox: 8 jam, fleksibel 1 jam, hanya saat jaringan tersedia. */
internal fun outboxWorkRequest(): PeriodicWorkRequest =
    PeriodicWorkRequestBuilder<AttachmentOutboxWorker>(8, TimeUnit.HOURS, 1, TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .addTag(AttachmentOutboxWorker.TAG)
        .build()
