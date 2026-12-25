package com.rosyidputrar.taskify.ui.settings

import com.rosyidputrar.taskify.core.backup.BackupAlerts
import com.rosyidputrar.taskify.core.backup.BackupProblem
import com.rosyidputrar.taskify.core.device.DraftAlerts
import com.rosyidputrar.taskify.core.domain.device.MoneyNotif
import com.rosyidputrar.taskify.core.domain.device.NotifCategory
import com.rosyidputrar.taskify.core.domain.finance.BudgetStatus
import com.rosyidputrar.taskify.core.domain.finance.DraftApprovalDecision
import com.rosyidputrar.taskify.core.domain.finance.DraftReviewReason
import com.rosyidputrar.taskify.core.domain.finance.Recurring
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.reminders.Digest
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.reminders.ContextNotifier
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import com.rosyidputrar.taskify.core.store.device.NotifEntry
import com.rosyidputrar.taskify.digest.DigestKind
import com.rosyidputrar.taskify.digest.DigestNotifier

/** Pilihan di "Coba tampilan". */
enum class NotificationSample(val label: String) {
    Task("Tugas"), Bill("Tagihan"), Budget("Anggaran"), Draft("Transaksi"), Journal("Jurnal"), Evening("Kebiasaan"), Morning("Pagi"), Weekly("Mingguan"), Agents("Agen AI"), Backup("Backup"),
}

/**
 * Memunculkan contoh lewat pengirim notifikasi yang SEBENARNYA, jadi yang terlihat persis seperti aslinya (termasuk
 * "Sembunyikan isi"). Id-nya tidak ada di database: tombolnya bisa ditekan tanpa mengubah data.
 */
class NotificationSamples(
    private val reminders: ReminderNotifier, private val context: ContextNotifier, private val digests: DigestNotifier, private val drafts: DraftAlerts, private val backup: BackupAlerts,
) {
    fun show(sample: NotificationSample, now: Long = System.currentTimeMillis()) {
        val today = Dates.today(now)
        when (sample) {
            NotificationSample.Task -> reminders.show(task(now), now)
            NotificationSample.Bill -> context.bill(Recurring(ID, TxKind.Expense, 350_000, "", null, null, "Contoh listrik", null, "FREQ=MONTHLY", today, null, today, autoPost = false, active = true), today)
            NotificationSample.Budget -> context.budget(BudgetStatus(ID, null, 1_000_000, 80, today, null, "Contoh makan", null, null, 860_000))
            NotificationSample.Draft -> drafts.show(
                NotifEntry(ID, "", "Contoh Bank", null, null, null, null, NotifCategory.entries.first(), now, today, money = MoneyNotif(52_000, TxKind.Expense, "Contoh Kopi", "Contoh Bank")),
                DraftApprovalDecision.NeedsReview(DraftReviewReason.NoMoney), quickActions = true,
            )
            NotificationSample.Journal -> context.journal(8)
            NotificationSample.Evening -> digests.show(DigestKind.Evening, Digest("Kebiasaan hari ini", "2 belum tercapai", listOf("Contoh minum air: 0 dari 1 kali", "Contoh baca: 10 dari 30 menit")))
            NotificationSample.Morning -> digests.show(DigestKind.Morning, Digest("Hari ini", "3 tugas, 1 tagihan", listOf("Contoh kirim laporan", "Contoh bayar internet, 09.00", "Contoh listrik jatuh tempo")))
            NotificationSample.Weekly -> digests.show(DigestKind.Weekly, Digest("Minggu lalu", "12 tugas selesai", listOf("12 tugas selesai, naik 3", "Fokus 6 jam 20 menit", "Pengeluaran Rp 840.000")))
            NotificationSample.Agents -> digests.show(DigestKind.Agents, Digest("Agen AI hari ini", "2 perubahan", listOf("Contoh membuat 1 tugas", "Contoh menambah 1 catatan")))
            NotificationSample.Backup -> backup.needsAttention(BackupProblem.Permission)
        }
    }

    /** Tenggat 45 menit lagi, supaya hitung mundurnya ikut terlihat. */
    private fun task(now: Long): Task {
        val due = java.time.Instant.ofEpochMilli(now + 45 * 60_000L).atOffset(Dates.WIB)
        return Task(
            id = ID, userId = "", listId = null, parentId = null, seriesId = null, title = "Contoh: kirim laporan", notes = null, status = TaskStatus.Todo, priority = 0, dueDate = due.toLocalDate().toString(),
            dueTime = "%02d:%02d:00".format(due.hour, due.minute), remindAt = null, rrule = null, completedAt = null, position = 0.0, createdAt = "", updatedAt = "", deletedAt = null,
        )
    }

    private companion object { const val ID = "contoh" }
}
