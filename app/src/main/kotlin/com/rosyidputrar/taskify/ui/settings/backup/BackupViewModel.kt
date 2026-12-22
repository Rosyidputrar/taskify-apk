package com.rosyidputrar.taskify.ui.settings.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import com.rosyidputrar.taskify.backup.BackupRestorer
import com.rosyidputrar.taskify.backup.OpenedBackup
import com.rosyidputrar.taskify.backup.RestoreBlocked
import com.rosyidputrar.taskify.core.backup.BackupAlerts
import com.rosyidputrar.taskify.core.backup.BackupEngine
import com.rosyidputrar.taskify.core.backup.BackupException
import com.rosyidputrar.taskify.core.backup.BackupFrequency
import com.rosyidputrar.taskify.core.backup.BackupOutcome
import com.rosyidputrar.taskify.core.backup.BackupScheduler
import com.rosyidputrar.taskify.core.backup.BackupState
import com.rosyidputrar.taskify.core.backup.BackupStore
import com.rosyidputrar.taskify.core.backup.DriveBackup
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.domain.backup.BackupFileException
import com.rosyidputrar.taskify.core.domain.sandi.MasterPassword
import com.rosyidputrar.taskify.core.store.NotSignedInException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

data class BackupChoice(val file: DriveBackup, val mine: Boolean)

/** Langkah sheet "Pulihkan". */
sealed interface RestoreStep {
    data class Loading(val label: String) : RestoreStep
    /** [error] = daftar Drive gagal dimuat; memilih berkas dari HP tetap bisa. */
    data class Choose(val files: List<BackupChoice>, val connected: Boolean, val error: String? = null) : RestoreStep
    data class Password(val error: String? = null) : RestoreStep
    data class Preview(val backup: OpenedBackup, val error: String? = null) : RestoreStep
    data class Applying(val progress: Float) : RestoreStep
    data class Done(val added: Int, val leftOut: Int) : RestoreStep
}

class BackupViewModel(
    private val engine: BackupEngine,
    private val store: BackupStore,
    private val scheduler: BackupScheduler,
    private val restorer: BackupRestorer,
    private val alerts: BackupAlerts,
    private val messenger: Messenger,
    private val context: Context,
) : ViewModel() {
    val state: StateFlow<BackupState> = store.state

    private val _busy = MutableStateFlow<String?>(null)
    /** Pekerjaan yang sedang berjalan (label), null = tidak ada. */
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val consents = Channel<PendingIntent>(Channel.CONFLATED)
    /** Layar izin Google yang harus dibuka. */
    val consent: Flow<PendingIntent> = consents.receiveAsFlow()

    private val _restore = MutableStateFlow<RestoreStep?>(null)
    val restore: StateFlow<RestoreStep?> = _restore.asStateFlow()
    private var restoreJob: Job? = null
    private var pendingBytes: ByteArray? = null

    private fun work(label: String, block: suspend () -> Unit) {
        if (_busy.value != null) return
        _busy.value = label
        launchSafe {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                messenger.show(e.message.orEmpty())
            } finally {
                _busy.value = null
            }
        }
    }

    // ------------------------------------------------------------------ backup

    fun connect() = work("Menghubungkan…") {
        val screen = engine.connect()
        if (screen != null) consents.send(screen.intent) else connected()
    }

    fun onConsent(data: Intent?) = work("Menghubungkan…") {
        engine.finishConnect(data)
        connected()
    }

    private fun connected() {
        alerts.clear()
        scheduler.schedule()
        messenger.show("Google Drive terhubung")
    }

    /** Alasan sandi ditolak, atau null = tersimpan dan backup pertama dimulai. */
    suspend fun savePassword(password: String): String? {
        withContext(Dispatchers.Default) { MasterPassword.problem(password) }?.let { return it }
        try {
            engine.setPassword(password)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return "Penyimpanan kunci di HP ini bermasalah. Coba lagi."
        }
        scheduler.schedule()
        backupNow()
        return null
    }

    fun backupNow() = work("Membuat backup…") {
        val outcome = engine.backup()
        alerts.clear()
        messenger.show(if (outcome == BackupOutcome.Uploaded) "Backup tersimpan di Google Drive" else "Backup sudah yang terbaru")
    }

    fun setFrequency(value: BackupFrequency) { store.setFrequency(value); scheduler.schedule() }

    fun setWifiOnly(value: Boolean) { store.setWifiOnly(value); scheduler.schedule() }

    fun disconnect() = work("Memutuskan…") {
        scheduler.cancel()
        alerts.clear()
        engine.disconnect()
        messenger.show("Google Drive diputus. Berkas backup tetap ada di Drive.")
    }

    // ------------------------------------------------------------------ pulihkan

    /** Satu langkah pemulihan; [failed] menentukan layar yang ditampilkan bila gagal. */
    private fun step(loading: RestoreStep, failed: (String) -> RestoreStep, block: suspend () -> RestoreStep) {
        restoreJob?.cancel()
        _restore.value = loading
        restoreJob = launchSafe {
            val next = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when (e) {
                    is BackupException, is BackupFileException, is RestoreBlocked -> failed(e.message.orEmpty())
                    is NotSignedInException -> failed("Akun sudah keluar; pemulihan dihentikan.")
                    else -> failed("Pemulihan gagal. Coba lagi.")
                }
            }
            when {
                _restore.value != null -> _restore.value = next
                // Sheet ditutup saat data sedang ditulis: hasilnya tetap dikabarkan.
                next is RestoreStep.Done -> messenger.show("${next.added} data dipulihkan")
                next is RestoreStep.Preview && next.error != null -> messenger.show(next.error)
            }
        }
    }

    fun openRestore() {
        val connected = state.value.account != null
        if (!connected) {
            _restore.value = RestoreStep.Choose(emptyList(), connected = false)
            return
        }
        step(RestoreStep.Loading("Memuat daftar backup…"), { RestoreStep.Choose(emptyList(), true, it) }) {
            RestoreStep.Choose(engine.list().map { BackupChoice(it, engine.isMine(it)) }, true)
        }
    }

    /** Pemulihan yang sudah menulis data tetap selesai di latar walau sheet ditutup. */
    fun closeRestore() {
        if (_restore.value !is RestoreStep.Applying) restoreJob?.cancel()
        pendingBytes = null
        _restore.value = null
    }

    private fun backToList(error: String): RestoreStep = RestoreStep.Choose(emptyList(), state.value.account != null, error)

    fun choose(file: DriveBackup) = step(RestoreStep.Loading("Mengunduh backup…"), ::backToList) { opened(engine.download(file)) }

    fun choose(uri: Uri) = step(RestoreStep.Loading("Membaca berkas…"), ::backToList) {
        opened(withContext(Dispatchers.IO) { readLimited(uri) })
    }

    private fun readLimited(uri: Uri): ByteArray {
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_FILE_BYTES) throw RestoreBlocked("Berkas ini terlalu besar untuk backup Taskify.")
                }
                out.toByteArray()
            }
        } catch (e: java.io.IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
        return bytes ?: throw RestoreBlocked("Berkas itu tidak bisa dibaca.")
    }

    private suspend fun opened(bytes: ByteArray): RestoreStep {
        val backup = restorer.open(bytes, null)
        if (backup != null) return RestoreStep.Preview(backup)
        pendingBytes = bytes
        return RestoreStep.Password()
    }

    fun submitPassword(password: String) {
        val bytes = pendingBytes ?: return
        step(RestoreStep.Loading("Membuka backup…"), { RestoreStep.Password(it) }) {
            RestoreStep.Preview(restorer.open(bytes, password)!!).also { pendingBytes = null }
        }
    }

    fun submitOldMaster(password: String) {
        val current = (_restore.value as? RestoreStep.Preview)?.backup ?: return
        step(RestoreStep.Loading("Membuka brankas lama…"), { RestoreStep.Preview(current, it) }) {
            RestoreStep.Preview(restorer.unlockOldVault(current, password))
        }
    }

    fun apply() {
        val current = (_restore.value as? RestoreStep.Preview)?.backup ?: return
        step(RestoreStep.Applying(0f), { RestoreStep.Preview(current, it) }) {
            restorer.apply(current) { p -> if (_restore.value is RestoreStep.Applying) _restore.value = RestoreStep.Applying(p) }
            val plan = current.plan
            RestoreStep.Done(plan.total, plan.needsOldVault + plan.foreignAttachments + plan.broken)
        }
    }

    private companion object { const val MAX_FILE_BYTES = 100 * 1024 * 1024 }
}
