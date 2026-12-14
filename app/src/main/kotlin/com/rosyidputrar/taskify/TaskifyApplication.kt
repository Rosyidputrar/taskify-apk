package com.rosyidputrar.taskify

import android.app.Application
import android.util.Log
import androidx.lifecycle.ProcessLifecycleOwner
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.UiErrors
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import com.rosyidputrar.taskify.core.reminders.ReminderScheduler
import com.rosyidputrar.taskify.core.sandi.SandiSession
import com.rosyidputrar.taskify.di.APP_SCOPE_QUALIFIER
import com.rosyidputrar.taskify.di.appModules
import com.rosyidputrar.taskify.ui.shell.userMessageFor
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class TaskifyApplication :
    Application(),
    androidx.work.Configuration.Provider {
    /**
     * WorkManager tidak lagi memakai initializer bawaan (lihat AndroidManifest). Konfigurasi
     * dibangun di sini dan dipakai [onCreate] setelah Koin siap; default executor/scheduler
     * tetap dipakai supaya semua worker yang ada berjalan seperti sebelumnya.
     */
    override val workManagerConfiguration: androidx.work.Configuration =
        androidx.work.Configuration
            .Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.DEBUG else Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@TaskifyApplication)
            modules(appModules())
        }
        // Worker lama yang dipulihkan WorkManager bisa langsung jalan → inisialisasi SETELAH
        // Koin, bukan lewat initializer yang berjalan sebelum Application.onCreate.
        if (!androidx.work.WorkManager.isInitialized()) {
            androidx.work.WorkManager.initialize(this, workManagerConfiguration)
        }
        // Error yang lolos dari coroutine UI/latar → pesan singkat + log, bukan force close.
        val messenger = get<Messenger>()
        UiErrors.install { error ->
            Log.e("Taskify", "Error tak tertangani", error)
            messenger.show(userMessageFor(error))
        }
        // Kunci PIN mengikuti siklus seluruh aplikasi (latar ↔ depan), bukan per layar.
        ProcessLifecycleOwner.get().lifecycle.addObserver(get<LockManager>())
        // Brankas Sandi terkunci otomatis saat aplikasi ke latar (sesuai pengaturan kunci otomatis).
        ProcessLifecycleOwner.get().lifecycle.addObserver(get<SandiSession>())
        // Alarm pengingat mengikuti data lokal (termasuk yang tiba lewat sync dari laptop).
        get<ReminderNotifier>().ensureChannel()
        get<ReminderScheduler>().start(get(APP_SCOPE_QUALIFIER))
        // Tagihan jatuh tempo, anggaran, dan streak jurnal — tetap dicek walau Taskify tidak dibuka.
        get<com.rosyidputrar.taskify.core.reminders.ContextNotifier>().ensureChannels()
        get<com.rosyidputrar.taskify.core.reminders.ContextReminderScheduler>().schedule()
        // Baris notifikasi lama (pra-D-06) di-enkripsi ulang sekali agar tidak tinggal plaintext.
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            runCatching { get<com.rosyidputrar.taskify.core.store.device.NotificationLogRepository>().migrateLegacyPlaintext() }
                .onSuccess { n -> if (n > 0) Log.i("Taskify", "Migrasi $n baris log notifikasi lama ke v1") }
                .onFailure { Log.w("Taskify", "Migrasi log notifikasi lama gagal", it) }
        }
        // Notifikasi & Kesehatan Digital: salin data pemakaian tiap jam + buang riwayat lewat masa simpan.
        get<com.rosyidputrar.taskify.core.device.DeviceScheduler>().schedule()
        // Pencatat notifikasi: bila proses sebelumnya dimatikan paksa, status "tersambung" basi dan
        // sistem belum tentu menyambungkannya lagi — periksa & sambungkan ulang tiap proses mulai.
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            get<com.rosyidputrar.taskify.core.device.ListenerWatchdog>().check()
        }
        // Mode Fokus: alarm hilang bila proses mati paksa / "Paksa berhenti" — pasang ulang dari
        // sesi tersimpan, dan pulihkan "Jangan Ganggu" bila macet menyala tanpa sesi aktif.
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            runCatching { get<com.rosyidputrar.taskify.focus.FocusController>().recoverAfterRestart() }
                .onFailure { Log.w("Taskify", "Mode Fokus: pemulihan saat mulai gagal", it) }
        }
        // Perubahan yang ditolak server diumumkan (bukan hanya tercatat di Pengaturan).
        com.rosyidputrar.taskify.session
            .RejectedChangesNotifier(
                get<com.rosyidputrar.taskify.core.data.TaskifyDatabase>().watchUploadErrorCount(),
                messenger,
                get(APP_SCOPE_QUALIFIER),
            ).start()
        // Item yang baru dibuka → shortcut launcher dinamis (tidak saat PIN aktif; dihapus saat PIN dinyalakan).
        val lock = get<LockManager>()
        com.rosyidputrar.taskify.core.designsystem.component.FocusLauncher.install { taskId ->
            com.rosyidputrar.taskify.ui.shell.AppEvents
                .send(
                    com.rosyidputrar.taskify.ui.shell.AppEvent
                        .OpenFocus(taskId),
                )
        }
        val appScope = get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER)
        val homeShortcuts = get<com.rosyidputrar.taskify.core.store.home.HomeShortcutRepository>()
        com.rosyidputrar.taskify.core.designsystem.component.RecentEntities.install { type, id, title ->
            com.rosyidputrar.taskify.widget.EntityShortcuts
                .report(this, type, id, title, pinActive = lock.state.value.config != null)
            // "Lanjutkan" di Hari ini: dibuka (baca saja) juga dihitung, bukan hanya diubah.
            appScope.launch { runCatching { homeShortcuts.recordOpen(type, id) } }
        }
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launchPinShortcutGuard(lock, this)
        // Widget "Hari ini" mengikuti perubahan tugas (lokal maupun dari sinkron).
        com.rosyidputrar.taskify.widget
            .WidgetUpdater(this, get(), get(), get(), get(APP_SCOPE_QUALIFIER))
            .start()
    }
}

/** PIN dinyalakan → judul item terakhir dibuka tidak boleh terlihat di launcher. */
private fun kotlinx.coroutines.CoroutineScope.launchPinShortcutGuard(
    lock: LockManager,
    context: android.content.Context,
) = launch {
    lock.state.map { it.config != null }.distinctUntilChanged().collect { pin ->
        if (pin) {
            com.rosyidputrar.taskify.widget.EntityShortcuts
                .clear(context)
        }
    }
}
