package com.rosyidputrar.taskify

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import android.app.Application
import android.util.Log
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.UiErrors
import com.rosyidputrar.taskify.core.media.mytube.VisitorDataBootstrap
import com.rosyidputrar.taskify.ui.shell.userMessageFor
import androidx.lifecycle.ProcessLifecycleOwner
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.sandi.SandiSession
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import com.rosyidputrar.taskify.core.reminders.ReminderScheduler
import com.rosyidputrar.taskify.di.APP_SCOPE_QUALIFIER
import com.rosyidputrar.taskify.di.appModules
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class TaskifyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@TaskifyApplication)
            modules(appModules())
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
        // Izin island ditanyakan sekali di latar: SystemUI bisa lambat menjawab, dan notifikasi tidak boleh menunggunya.
        if (com.rosyidputrar.taskify.core.data.HyperIsland.supported(this)) get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch(kotlinx.coroutines.Dispatchers.IO) { com.rosyidputrar.taskify.core.data.HyperIsland.allowed(this@TaskifyApplication) }
        // Alarm pengingat mengikuti data lokal (termasuk yang tiba lewat sync dari laptop).
        get<ReminderNotifier>().ensureChannel()
        get<ReminderScheduler>().start(get(APP_SCOPE_QUALIFIER))
        // Tagihan jatuh tempo, anggaran, dan streak jurnal — tetap dicek walau Taskify tidak dibuka.
        get<com.rosyidputrar.taskify.core.reminders.ContextNotifier>().ensureChannels()
        get<com.rosyidputrar.taskify.core.reminders.ContextReminderScheduler>().schedule()
        get<com.rosyidputrar.taskify.digest.DigestScheduler>().schedule()
        // Notifikasi & Kesehatan Digital: salin data pemakaian tiap jam + buang riwayat lewat masa simpan.
        get<com.rosyidputrar.taskify.core.device.DeviceScheduler>().schedule()
        get<com.rosyidputrar.taskify.core.backup.BackupScheduler>().schedule()
        // Pencatat notifikasi: bila proses sebelumnya dimatikan paksa, status "tersambung" basi dan
        // sistem belum tentu menyambungkannya lagi — periksa & sambungkan ulang tiap proses mulai.
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            get<com.rosyidputrar.taskify.core.device.ListenerWatchdog>().check()
        }
        // Prosesnya bisa tetap hidup di latar selagi pencatatnya sudah terputus: periksa juga tiap Taskify dibuka.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
                    get<com.rosyidputrar.taskify.core.device.ListenerWatchdog>().run { check(com.rosyidputrar.taskify.core.device.ListenerWatchdog.OPEN_SETTLE_MS) }
                }
            }
        })
        // Mode Fokus: alarm hilang bila proses mati paksa / "Paksa berhenti" — pasang ulang dari
        // sesi tersimpan, dan pulihkan "Jangan Ganggu" bila macet menyala tanpa sesi aktif.
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            runCatching { get<com.rosyidputrar.taskify.focus.FocusController>().recoverAfterRestart() }
                .onFailure { Log.w("Taskify", "Mode Fokus: pemulihan saat mulai gagal", it) }
        }
        // Perubahan yang ditolak server diumumkan (bukan hanya tercatat di Pengaturan).
        com.rosyidputrar.taskify.session.RejectedChangesNotifier(get<com.rosyidputrar.taskify.core.data.TaskifyDatabase>().watchUploadErrorCount(), messenger, get(APP_SCOPE_QUALIFIER)).start()
        // Item yang baru dibuka → shortcut launcher dinamis (tidak saat PIN aktif; dihapus saat PIN dinyalakan).
        val lock = get<LockManager>()
        com.rosyidputrar.taskify.core.designsystem.component.FocusLauncher.install { taskId ->
            com.rosyidputrar.taskify.ui.shell.AppEvents.send(com.rosyidputrar.taskify.ui.shell.AppEvent.OpenFocus(taskId))
        }
        val appScope = get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER)
        val homeShortcuts = get<com.rosyidputrar.taskify.core.store.home.HomeShortcutRepository>()
        com.rosyidputrar.taskify.core.designsystem.component.RecentEntities.install { type, id, title ->
            com.rosyidputrar.taskify.widget.EntityShortcuts.report(this, type, id, title, pinActive = lock.state.value.config != null)
            // "Lanjutkan" di Hari ini: dibuka (baca saja) juga dihitung, bukan hanya diubah.
            appScope.launch { runCatching { homeShortcuts.recordOpen(type, id) } }
        }
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launchPinShortcutGuard(lock, this)
        // Widget layar utama mengikuti perubahan data (lokal maupun dari sinkron).
        com.rosyidputrar.taskify.widget.WidgetUpdater(this, get(), get(), get(APP_SCOPE_QUALIFIER)).start()
        // Musik direct (Tahap 5): bootstrap visitorData anonim sekali saat
        // start — best-effort, gagal = lanjut tanpa visitorData (player
        // ANDROID tidak butuhnya). Tidak pernah memblokir start aplikasi.
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            try {
                get<VisitorDataBootstrap>().ensureVisitorData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Taskify", "Musik: bootstrap visitorData gagal, lanjut anonim", e)
            }
        }
        // Musik direct (Tahap 5, C1-9/C2-32): panaskan resolver youtubei.js
        // (muat bundle ke QuickJS) + mesin PoToken BotGuard (boot WebView +
        // token sesi) sekali saat start — best-effort, tidak memblokir.
        // Tanpa ini mint pertama kena cold start ~45 detik dan resolve
        // pertama jalan tanpa token (fallback yang sudah ditangani).
        get<kotlinx.coroutines.CoroutineScope>(APP_SCOPE_QUALIFIER).launch {
            try {
                get<com.rosyidputrar.taskify.core.media.mytube.YoutubeiStreamResolver>().preWarm()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Taskify", "Musik: pre-warm youtubei gagal (non-fatal)", e)
            }
            try {
                val auth = get<com.rosyidputrar.taskify.core.media.mytube.MyTubeAuthStore>().loadAuthState()
                get<com.rosyidputrar.taskify.core.media.mytube.PoTokenEnsurer>().preWarm(auth)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Taskify", "Musik: pre-warm PoToken gagal (non-fatal)", e)
            }
        }
    }
}

/** PIN dinyalakan → judul item terakhir dibuka tidak boleh terlihat di launcher. */
private fun kotlinx.coroutines.CoroutineScope.launchPinShortcutGuard(lock: LockManager, context: android.content.Context) = launch {
    lock.state.map { it.config != null }.distinctUntilChanged().collect { pin ->
        if (pin) com.rosyidputrar.taskify.widget.EntityShortcuts.clear(context)
    }
}
