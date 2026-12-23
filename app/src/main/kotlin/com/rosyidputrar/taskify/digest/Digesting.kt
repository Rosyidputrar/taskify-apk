package com.rosyidputrar.taskify.digest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.reminders.ContextReminders
import com.rosyidputrar.taskify.core.domain.reminders.Digest
import com.rosyidputrar.taskify.core.domain.reminders.Digests
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.files.AgentsGateway
import com.rosyidputrar.taskify.core.reminders.ContextReminderPrefs
import com.rosyidputrar.taskify.core.reminders.NotificationKind
import com.rosyidputrar.taskify.core.reminders.NotificationTime
import com.rosyidputrar.taskify.core.store.cross.DigestRepository
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

enum class DigestKind(val toggle: NotificationKind, val time: NotificationTime, val module: TaskifyModule, val work: String, val notificationId: Int) {
    Morning(NotificationKind.Morning, NotificationTime.Morning, TaskifyModule.Home, "digest-morning", 42_001),
    Evening(NotificationKind.Evening, NotificationTime.Evening, TaskifyModule.Habits, "digest-evening", 42_002),
    /** Setiap Senin, tentang minggu yang baru selesai. */
    Weekly(NotificationKind.Weekly, NotificationTime.Weekly, TaskifyModule.Review, "digest-weekly", 42_003),
    /** Perubahan yang dibuat agen AI hari ini. Bawaannya mati. */
    Agents(NotificationKind.Agents, NotificationTime.Agents, TaskifyModule.Settings, "digest-agents", 42_004),
}

/** Satu pekerjaan sekali jalan per ringkasan; setelah tampil ia menjadwalkan yang berikutnya. */
class DigestScheduler(private val context: Context, private val prefs: ContextReminderPrefs) {
    /** @param changed saklar/jam baru diubah. Selain itu jadwal yang ada dibiarkan, termasuk yang sedang terlambat. */
    fun schedule(changed: Boolean = false) = DigestKind.entries.forEach { enqueue(it, if (changed) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP) }

    /** Dipanggil dari pekerjaannya sendiri: disambung di belakang, bukan menggantikan (= membatalkan) dirinya. */
    fun next(kind: DigestKind) = enqueue(kind, ExistingWorkPolicy.APPEND_OR_REPLACE)

    private fun enqueue(kind: DigestKind, policy: ExistingWorkPolicy, now: Long = System.currentTimeMillis()) {
        val wm = WorkManager.getInstance(context)
        if (!prefs.isOn(kind.toggle)) {
            wm.cancelUniqueWork(kind.work)
            return
        }
        val time = prefs.time(kind.time)
        val delay = if (kind == DigestKind.Weekly) Digests.delayUntilMonday(time, now) else ContextReminders.delayUntil(time, now)
        wm.enqueueUniqueWork(
            kind.work, policy,
            OneTimeWorkRequestBuilder<DigestWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(DigestWorker.KIND to kind.name, DigestWorker.DUE to now + delay)).build(),
        )
    }

    companion object {
        fun cancel(context: Context) = DigestKind.entries.forEach { WorkManager.getInstance(context).cancelUniqueWork(it.work) }
    }
}

/** Menyusun lalu menampilkan ringkasan. */
class DigestCenter(
    private val digests: DigestRepository, private val notifier: DigestNotifier, private val agents: AgentsGateway? = null, private val dayStartHour: () -> Int,
) {
    suspend fun post(kind: DigestKind, due: Long, now: Long = System.currentTimeMillis()) {
        when (kind) {
            DigestKind.Morning -> digests.morning(now, dayStartHour())?.let { notifier.show(kind, it) }
            DigestKind.Weekly -> digests.weekly(due, now, dayStartHour())?.let { notifier.show(kind, it) }
            DigestKind.Evening -> evening(now)
            DigestKind.Agents -> agentsToday(now)?.let { notifier.show(kind, it) }
        }
    }

    /** Data agen hanya ada di server. Tanpa internet ringkasan hari ini dilewati saja. */
    private suspend fun agentsToday(now: Long): Digest? {
        val gateway = agents ?: return null
        val today = Dates.today(now)
        val calls = mutableListOf<AgentCall>()
        var before: String? = null
        for (page in 1..MAX_AGENT_PAGES) {
            val result = gateway.activity(before = before)
            calls += result.calls
            before = result.next?.takeIf { Dates.parseTimestampMillis(it)?.let(Dates::today) == today } ?: break
        }
        return Digests.agents(calls, today)
    }

    /** Juga dipanggil setelah mencentang: isinya diperbarui, dan hilang begitu semuanya tercapai. */
    suspend fun evening(now: Long = System.currentTimeMillis()) {
        val evening = digests.evening(now, dayStartHour()) ?: return notifier.cancel(DigestKind.Evening)
        notifier.show(DigestKind.Evening, evening.digest, evening.manual.map { it.habit to it.today.day })
    }
}

private const val MAX_AGENT_PAGES = 5

class DigestWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val devicePrefs: DevicePrefs by inject()
    private val prefs: ContextReminderPrefs by inject()
    private val center: DigestCenter by inject()
    private val scheduler: DigestScheduler by inject()

    override suspend fun doWork(): Result {
        val kind = DigestKind.entries.firstOrNull { it.name == inputData.getString(KIND) } ?: return Result.success()
        // Sudah keluar akun: pekerjaan ini berhenti bersama sesinya.
        if (devicePrefs.dbOwner == null) return Result.success()
        val due = inputData.getLong(DUE, 0)
        try {
            if (prefs.isOn(kind.toggle) && Digests.timely(due, System.currentTimeMillis(), kind == DigestKind.Weekly, prefs.quiet)) center.post(kind, due)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("Taskify", "Ringkasan ${kind.name} gagal disusun", e)
        }
        scheduler.next(kind)
        return Result.success()
    }

    companion object {
        const val KIND = "kind"
        const val DUE = "due"
    }
}

/** Tombol centang di notifikasi kebiasaan malam. */
class HabitTickReceiver : BroadcastReceiver(), KoinComponent {
    private val habits: HabitRepository by inject()
    private val center: DigestCenter by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_HABIT) ?: return
        val day = intent.getStringExtra(EXTRA_DAY) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Kebiasaannya bisa sudah dihapus atau targetnya diubah sejak notifikasi tampil.
                habits.habits().firstOrNull { it.id == id && it.metric == HabitMetric.Manual }?.let { habits.setManual(id, day, it.target) }
                center.evening()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("Taskify", "Centang kebiasaan gagal", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_HABIT = "habit"
        const val EXTRA_DAY = "day"
    }
}
