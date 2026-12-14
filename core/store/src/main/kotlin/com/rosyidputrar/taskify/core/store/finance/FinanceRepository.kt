package com.rosyidputrar.taskify.core.store.finance

import com.powersync.PowerSyncDatabase
import com.powersync.db.SqlCursor
import com.powersync.db.internal.ConnectionContext
import com.rosyidputrar.taskify.core.common.Ids
import com.rosyidputrar.taskify.core.common.Limits
import com.rosyidputrar.taskify.core.common.Timestamps
import com.rosyidputrar.taskify.core.domain.finance.BudgetStatus
import com.rosyidputrar.taskify.core.domain.finance.Category
import com.rosyidputrar.taskify.core.domain.finance.CategoryKind
import com.rosyidputrar.taskify.core.domain.finance.CategorySlice
import com.rosyidputrar.taskify.core.domain.finance.DayTotals
import com.rosyidputrar.taskify.core.domain.finance.Debt
import com.rosyidputrar.taskify.core.domain.finance.DebtDirection
import com.rosyidputrar.taskify.core.domain.finance.FinanceException
import com.rosyidputrar.taskify.core.domain.finance.PeriodTotals
import com.rosyidputrar.taskify.core.domain.finance.Recurring
import com.rosyidputrar.taskify.core.domain.finance.RecurringSchedule
import com.rosyidputrar.taskify.core.domain.finance.Transaction
import com.rosyidputrar.taskify.core.domain.finance.TxInput
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.TxValues
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.domain.finance.WalletType
import com.rosyidputrar.taskify.core.domain.finance.debtOpenTxId
import com.rosyidputrar.taskify.core.domain.finance.debtSettleTxId
import com.rosyidputrar.taskify.core.domain.finance.dueOccurrences
import com.rosyidputrar.taskify.core.domain.finance.firstOccurrenceFrom
import com.rosyidputrar.taskify.core.domain.finance.normalizeTx
import com.rosyidputrar.taskify.core.domain.finance.occurrenceAfter
import com.rosyidputrar.taskify.core.domain.finance.recurringTxId
import com.rosyidputrar.taskify.core.domain.notes.escapeLike
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.require
import com.rosyidputrar.taskify.core.store.tasks.int
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class TxFilter(
    val from: String,
    val to: String,
    val kind: TxKind? = null,
    val walletId: String? = null,
    val categoryId: String? = null,
    val search: String = "",
    val limit: Int = 2000,
)

/** Hasil sebenarnya saat mencatat satu kejadian transaksi berulang. */
enum class OccurrenceOutcome {
    /** Transaksi baru dibuat. */
    POSTED,

    /** Baris dengan ID deterministik sudah ada di Sampah → dihidupkan lagi. */
    REVIVED,

    /** Transaksi kejadian ini sudah ada (mis. dicatat perangkat lain); tidak diduplikasi. */
    ALREADY_POSTED,

    /** Seri tidak punya `next_run_on` (mis. sudah selesai) — tidak ada yang dicatat. */
    NO_OCCURRENCE,
    ;

    /** Apakah kejadian ini sekarang terlihat sebagai transaksi aktif. */
    val visible: Boolean get() = this == POSTED || this == REVIVED
}

/** Hasil satu putaran pemrosesan seri otomatis: tiap seri punya transaksi sendiri. */
data class RecurringRunResult(
    val posted: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    /** Seri yang gagal, untuk log/pesan. [message] sudah siap ditampilkan. */
    val failures: List<RecurringFailure> = emptyList(),
) {
    val touched: Int get() = posted + skipped + failed
}

data class RecurringFailure(
    val recurringId: String,
    val title: String,
    val message: String,
)

data class WalletInput(
    val name: String,
    val type: WalletType,
    val initialBalance: Long,
    val color: String,
    val icon: String,
)

data class CategoryInput(
    val name: String,
    val kind: CategoryKind,
    val color: String,
    val icon: String,
)

data class RecurringInput(
    val id: String? = null,
    val kind: TxKind,
    val amount: Long,
    val walletId: String,
    val toWalletId: String?,
    val categoryId: String?,
    val title: String,
    val note: String?,
    val rrule: String,
    val startOn: String,
    val endOn: String?,
    val autoPost: Boolean,
)

data class DebtInput(
    val direction: DebtDirection,
    val counterparty: String,
    val amount: Long,
    val dueDate: String?,
    val note: String?,
    /** Dompet untuk mencatat uang keluar/masuk saat hutang dibuat (opsional). */
    val walletId: String?,
)

private const val TX_SELECT = """
  SELECT t.id, t.kind, t.amount, t.wallet_id, t.to_wallet_id, t.category_id, t.occurred_on, t.occurred_time,
         t.title, t.note, t.task_id, t.recurring_id, t.debt_id, t.created_at,
         c.name, c.color, c.icon, w.name, tw.name, s.package, s.app_label
    FROM transactions t
    LEFT JOIN categories c ON c.id = t.category_id
    LEFT JOIN wallets w ON w.id = t.wallet_id
    LEFT JOIN wallets tw ON tw.id = t.to_wallet_id
    LEFT JOIN tx_sources s ON s.id = t.id"""

private fun SqlCursor.toTx() =
    Transaction(
        id = getString(0)!!,
        kind = TxKind.from(getString(1)),
        amount = getLong(2) ?: 0,
        walletId = getString(3) ?: "",
        toWalletId = getString(4),
        categoryId = getString(5),
        occurredOn = getString(6) ?: "",
        occurredTime = getString(7),
        title = getString(8),
        note = getString(9),
        taskId = getString(10),
        recurringId = getString(11),
        debtId = getString(12),
        createdAt = getString(13) ?: "",
        categoryName = getString(14),
        categoryColor = getString(15),
        categoryIcon = getString(16),
        walletName = getString(17),
        toWalletName = getString(18),
        sourcePackage =
            getString(19)?.takeIf {
                it.isNotBlank()
            },
        sourceLabel = getString(20),
    )

private const val TX_WHERE = """WHERE t.deleted_at IS NULL
     AND t.occurred_on BETWEEN ?1 AND ?2
     AND (?3 IS NULL OR t.kind = ?3)
     AND (?4 IS NULL OR t.wallet_id = ?4 OR t.to_wallet_id = ?4)
     AND (?5 IS NULL OR t.category_id = ?5)
     AND (?6 = '' OR LOWER(COALESCE(t.title, '') || ' ' || COALESCE(t.note, '') || ' ' ||
                           COALESCE(c.name, '')) LIKE '%' || ?6 || '%' ESCAPE '\')"""

private const val RECURRING_SELECT = """
  SELECT r.id, r.kind, r.amount, r.wallet_id, r.to_wallet_id, r.category_id, r.title, r.note, r.rrule, r.start_on,
         r.end_on, r.next_run_on, r.auto_post, r.is_active, c.name, c.color, c.icon, w.name
    FROM recurring_transactions r
    LEFT JOIN categories c ON c.id = r.category_id
    LEFT JOIN wallets w ON w.id = r.wallet_id"""

private fun SqlCursor.toRecurring() =
    Recurring(
        id = getString(0)!!,
        kind = TxKind.from(getString(1)),
        amount = getLong(2) ?: 0,
        walletId = getString(3) ?: "",
        toWalletId = getString(4),
        categoryId = getString(5),
        title = getString(6) ?: "",
        note = getString(7),
        rrule = getString(8) ?: "",
        startOn = getString(9) ?: "",
        endOn = getString(10),
        nextRunOn = getString(11),
        autoPost = int(12) == 1,
        active = int(13) == 1,
        categoryName = getString(14),
        categoryColor = getString(15),
        categoryIcon = getString(16),
        walletName = getString(17),
    )

/**
 * Semua baca & tulis modul Keuangan — port `finance-queries.ts` + `finance-actions.ts`.
 *
 * Aturan hitung (sama dengan webapp):
 *  - Saldo dompet = saldo awal + pemasukan − pengeluaran − transfer keluar + transfer masuk.
 *  - Statistik (ringkasan, kategori, anggaran) MENGABAIKAN transfer & transaksi hutang
 *    (debt_id terisi) karena itu perpindahan uang, bukan pemasukan/pengeluaran.
 *  - Transaksi hasil seri berulang & hutang ber-ID deterministik → tidak dobel antar perangkat.
 */
class FinanceRepository(
    private val db: PowerSyncDatabase,
    private val users: UserIdProvider,
) {
    // ================================================================== baca

    fun watchWallets(includeArchived: Boolean = true): Flow<List<Wallet>> =
        db.watch(
            // Satu agregasi GROUP BY per dompet (bukan subquery korelasi OR per baris): baris
            // `transactions` dipetakan ke dompet asal/tujuan lalu dijumlahkan sekali. Baris transfer
            // ke dompet yang sama hanya dihitung sekali (seperti CASE lama yang mendahulukan wallet_id).
            """SELECT w.id, w.name, w.type, w.initial_balance, w.color, w.icon, w.position, w.is_archived,
                  w.initial_balance + COALESCE(a.delta, 0),
                  COALESCE(a.tx_count, 0)
             FROM wallets w
             LEFT JOIN (
               SELECT wallet_id, SUM(delta) AS delta, COUNT(*) AS tx_count
                 FROM (
                   SELECT t.wallet_id AS wallet_id,
                          CASE t.kind
                            WHEN 'income'   THEN t.amount
                            WHEN 'expense'  THEN -t.amount
                            WHEN 'transfer' THEN -t.amount
                            ELSE 0 END AS delta
                     FROM transactions t
                    WHERE t.deleted_at IS NULL AND t.wallet_id IS NOT NULL
                   UNION ALL
                   SELECT t.to_wallet_id AS wallet_id,
                          CASE WHEN t.kind = 'transfer' THEN t.amount ELSE 0 END AS delta
                     FROM transactions t
                    WHERE t.deleted_at IS NULL AND t.to_wallet_id IS NOT NULL
                      AND t.wallet_id IS NOT t.to_wallet_id
                 ) rows
                GROUP BY wallet_id
             ) a ON a.wallet_id = w.id
            WHERE w.deleted_at IS NULL AND (?1 = 1 OR w.is_archived = 0)
            ORDER BY w.is_archived, w.position, w.created_at""",
            listOf(if (includeArchived) 1 else 0),
        ) { c ->
            Wallet(
                c.getString(0)!!,
                c.getString(1) ?: "",
                WalletType.from(c.getString(2)),
                c.getLong(3) ?: 0,
                c.getString(4),
                c.getString(5),
                c.getDouble(6) ?: 0.0,
                c.int(7) == 1,
                c.getLong(8) ?: 0,
                c.int(9),
            )
        }

    fun watchCategories(kind: CategoryKind? = null): Flow<List<Category>> =
        db.watch(
            """SELECT c.id, c.name, c.kind, c.color, c.icon, c.position,
                  (SELECT COUNT(*) FROM transactions t WHERE t.deleted_at IS NULL AND t.category_id = c.id)
             FROM categories c
            WHERE c.deleted_at IS NULL AND c.is_archived = 0 AND (?1 IS NULL OR c.kind = ?1)
            ORDER BY c.kind DESC, c.position, c.name""",
            listOf(kind?.value),
        ) { c ->
            Category(
                c.getString(0)!!,
                c.getString(1) ?: "",
                CategoryKind.from(c.getString(2)),
                c.getString(3),
                c.getString(4),
                c.getDouble(5) ?: 0.0,
                c.int(6),
            )
        }

    fun watchTransactions(f: TxFilter): Flow<List<Transaction>> =
        db.watch(
            """$TX_SELECT
           $TX_WHERE
           ORDER BY t.occurred_on DESC, COALESCE(t.occurred_time, '99') DESC, t.created_at DESC
           LIMIT ?7""",
            listOf(f.from, f.to, f.kind?.value, f.walletId, f.categoryId, escapeLike(f.search.trim().lowercase()), f.limit),
        ) { it.toTx() }

    /** Transaksi untuk ekspor CSV: filter yang sama seperti [watchTransactions], tanpa LIMIT. */
    suspend fun exportTransactions(f: TxFilter): List<Transaction> =
        db.getAll(
            """$TX_SELECT
           $TX_WHERE
           ORDER BY t.occurred_on DESC, COALESCE(t.occurred_time, '99') DESC, t.created_at DESC""",
            listOf(f.from, f.to, f.kind?.value, f.walletId, f.categoryId, escapeLike(f.search.trim().lowercase())),
        ) { it.toTx() }

    fun watchTransaction(id: String): Flow<Transaction?> =
        db
            .watch("$TX_SELECT WHERE t.id = ?", listOf(id)) {
                it.toTx()
            }.map { it.firstOrNull() }

    suspend fun getTransaction(id: String): Transaction? = db.getOptional("$TX_SELECT WHERE t.id = ?", listOf(id)) { it.toTx() }

    /** Total pemasukan & pengeluaran (tanpa transfer & hutang) dalam rentang. */
    fun watchPeriodTotals(
        from: String,
        to: String,
    ): Flow<PeriodTotals> =
        db
            .watch(
                """SELECT COALESCE(SUM(CASE WHEN kind = 'income' THEN amount END), 0),
                  COALESCE(SUM(CASE WHEN kind = 'expense' THEN amount END), 0),
                  COUNT(*)
             FROM transactions
            WHERE deleted_at IS NULL AND debt_id IS NULL AND kind <> 'transfer'
              AND occurred_on BETWEEN ?1 AND ?2""",
                listOf(from, to),
            ) { c -> PeriodTotals(c.getLong(0) ?: 0, c.getLong(1) ?: 0, c.int(2)) }
            .map { it.firstOrNull() ?: PeriodTotals() }

    fun watchCategoryBreakdown(
        from: String,
        to: String,
        kind: CategoryKind,
    ): Flow<List<CategorySlice>> =
        db.watch(
            """SELECT t.category_id, COALESCE(c.name, 'Tanpa kategori'), c.color, c.icon, SUM(t.amount), COUNT(*)
             FROM transactions t LEFT JOIN categories c ON c.id = t.category_id
            WHERE t.deleted_at IS NULL AND t.debt_id IS NULL AND t.kind = ?3
              AND t.occurred_on BETWEEN ?1 AND ?2
            GROUP BY t.category_id
            ORDER BY 5 DESC""",
            listOf(from, to, kind.value),
        ) { c -> CategorySlice(c.getString(0), c.getString(1) ?: "", c.getString(2), c.getString(3), c.getLong(4) ?: 0, c.int(5)) }

    fun watchDailyTotals(
        from: String,
        to: String,
    ): Flow<Map<String, DayTotals>> =
        db
            .watch(
                """SELECT occurred_on,
                  COALESCE(SUM(CASE WHEN kind = 'income' THEN amount END), 0),
                  COALESCE(SUM(CASE WHEN kind = 'expense' THEN amount END), 0)
             FROM transactions
            WHERE deleted_at IS NULL AND debt_id IS NULL AND kind <> 'transfer'
              AND occurred_on BETWEEN ?1 AND ?2
            GROUP BY occurred_on""",
                listOf(from, to),
            ) { c -> DayTotals(c.getString(0)!!, c.getLong(1) ?: 0, c.getLong(2) ?: 0) }
            .map { rows -> rows.associateBy { it.day } }

    /** Anggaran yang berlaku di bulan [month] (YYYY-MM-01) beserta realisasinya. */
    fun watchBudgets(
        month: String,
        monthLast: String,
    ): Flow<List<BudgetStatus>> =
        db.watch(
            """SELECT b.id, b.category_id,
                  COALESCE((SELECT h.amount FROM budget_amounts h
                             WHERE h.budget_id = b.id AND h.month <= ?1
                             ORDER BY h.month DESC LIMIT 1), b.amount),
                  b.alert_pct, b.start_month, b.end_month,
                  COALESCE(c.name, 'Total pengeluaran'), c.color, c.icon,
                  COALESCE((SELECT SUM(t.amount) FROM transactions t
                             WHERE t.deleted_at IS NULL AND t.debt_id IS NULL AND t.kind = 'expense'
                               AND t.occurred_on BETWEEN ?1 AND ?2
                               AND (b.category_id IS NULL OR t.category_id = b.category_id)), 0)
             FROM budgets b LEFT JOIN categories c ON c.id = b.category_id
            WHERE b.deleted_at IS NULL AND b.start_month <= ?1
              AND (b.end_month IS NULL OR b.end_month >= ?1)
            ORDER BY b.category_id IS NOT NULL, c.position, c.name""",
            listOf(month, monthLast),
        ) { c ->
            BudgetStatus(
                c.getString(0)!!,
                c.getString(1),
                c.getLong(2) ?: 0,
                c.int(3),
                c.getString(4) ?: "",
                c.getString(5),
                c.getString(6) ?: "",
                c.getString(7),
                c.getString(8),
                c.getLong(9) ?: 0,
            )
        }

    fun watchRecurring(): Flow<List<Recurring>> =
        db.watch(
            "$RECURRING_SELECT WHERE r.deleted_at IS NULL ORDER BY r.is_active DESC, r.next_run_on IS NULL, r.next_run_on, r.title",
        ) { it.toRecurring() }

    fun watchDebts(): Flow<List<Debt>> =
        db.watch(
            """SELECT id, direction, counterparty, amount, due_date, note, settled_at, created_at
             FROM debts WHERE deleted_at IS NULL
            ORDER BY settled_at IS NOT NULL, due_date IS NULL, due_date, created_at DESC""",
        ) { c ->
            Debt(
                c.getString(0)!!,
                DebtDirection.from(c.getString(1)),
                c.getString(2) ?: "",
                c.getLong(3) ?: 0,
                c.getString(4),
                c.getString(5),
                c.getString(6),
                c.getString(7) ?: "",
            )
        }

    // ================================================================== transaksi

    /** [source] = aplikasi asal (paket, nama) bila dicatat dari notifikasi; disimpan di HP ini saja. */
    suspend fun createTx(
        input: TxInput,
        source: Pair<String, String>? = null,
    ): String {
        val id = Ids.newId()
        val values = normalizeTx(input)
        val userId = users.require()
        db.writeTransactionAsync { tx ->
            tx.insertTx(id, userId, values)
            if (source !=
                null
            ) {
                tx.executeAsync(
                    "INSERT INTO tx_sources (id, package, app_label) VALUES (?, ?, ?)",
                    listOf(id, source.first, source.second),
                )
            }
        }
        return id
    }

    /**
     * Catat transaksi dari satu draf notifikasi dan tandai drafnya tersimpan dalam transaksi
     * yang sama. Mengembalikan id transaksi, atau null bila draf sudah tidak pending (mis.
     * tombol Simpan diketuk dua kali atau draf sudah ditangani dari layar aplikasi).
     */
    suspend fun createTxFromDraft(
        draftId: String,
        input: TxInput,
        source: Pair<String, String>? = null,
    ): String? {
        val id = Ids.newId()
        val values = normalizeTx(input)
        val userId = users.require()
        var created = false
        db.writeTransactionAsync { tx ->
            val draft = tx.getAllAsync("SELECT draft FROM notif_log WHERE id = ?", listOf(draftId)) { it.getString(0) ?: "" }.firstOrNull()
            if (draft != "pending") return@writeTransactionAsync
            tx.insertTx(id, userId, values)
            if (source !=
                null
            ) {
                tx.executeAsync(
                    "INSERT INTO tx_sources (id, package, app_label) VALUES (?, ?, ?)",
                    listOf(id, source.first, source.second),
                )
            }
            tx.executeAsync("UPDATE notif_log SET draft = 'saved', handled = 'tx' WHERE id = ?", listOf(draftId))
            created = true
        }
        return if (created) id else null
    }

    /**
     * Urungkan transaksi yang dibuat dari draf: transaksi dihapus lunak dan draf dibuka lagi
     * hanya bila transaksi itu masih sama dengan hasil persetujuan draf (belum diubah/dihapus
     * dari tempat lain). Mengembalikan false bila urungkan tidak aman dilakukan.
     */
    suspend fun undoTxFromDraft(
        draftId: String,
        txId: String,
    ): Boolean {
        val now = Timestamps.nowIso()
        var undone = false
        db.writeTransactionAsync { tx ->
            val draft =
                tx
                    .getAllAsync(
                        "SELECT draft, package, day FROM notif_log WHERE id = ?",
                        listOf(draftId),
                    ) { Triple(it.getString(0) ?: "", it.getString(1) ?: "", it.getString(2) ?: "") }
                    .firstOrNull() ?: return@writeTransactionAsync
            if (draft.first != "saved") return@writeTransactionAsync
            val row =
                tx
                    .getAllAsync(
                        """SELECT t.occurred_on, t.deleted_at, t.debt_id, s.package FROM transactions t
                   LEFT JOIN tx_sources s ON s.id = t.id WHERE t.id = ?""",
                        listOf(txId),
                    ) { listOf(it.getString(0) ?: "", it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "") }
                    .firstOrNull()
                    ?: return@writeTransactionAsync
            val occurredOn = row[0]
            val deletedAt = row[1]
            val debtId = row[2]
            val sourcePackage = row[3]
            if (deletedAt.isNotEmpty() ||
                debtId.isNotEmpty() ||
                occurredOn != draft.third ||
                sourcePackage != draft.second
            ) {
                return@writeTransactionAsync
            }
            tx.executeAsync("UPDATE transactions SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, txId))
            tx.executeAsync("UPDATE notif_log SET draft = 'pending', handled = NULL WHERE id = ?", listOf(draftId))
            undone = true
        }
        return undone
    }

    /**
     * Transaksi dari notifikasi yang dicatat sebelum asal aplikasinya disimpan: cocokkan dengan log
     * notifikasi (draf disetujui, nominal & tanggal sama, catatan "Dari notifikasi X" sama). Hanya
     * yang cocok dengan TEPAT SATU aplikasi yang diisi — tidak menebak. Mengembalikan jumlah terisi.
     */
    suspend fun backfillNotificationSources(): Int {
        // Asal milik transaksi yang sudah dihapus permanen tidak berguna lagi.
        db.execute("DELETE FROM tx_sources WHERE id NOT IN (SELECT id FROM transactions)")
        // Jalur cepat: transaksi baru dari notifikasi sudah menyimpan asalnya saat dibuat
        // (NotificationsViewModel.save), jadi backfill hanya relevan untuk transaksi lama
        // yang catatannya "Dari notifikasi …" tapi belum punya asal. Bila tidak ada kandidat,
        // pemindaian penuh notif_log tidak perlu diulang tiap kali Keuangan dibuka.
        val candidates =
            db.get(
                """SELECT COUNT(*) FROM transactions t WHERE t.deleted_at IS NULL AND t.note LIKE 'Dari notifikasi %'
               AND NOT EXISTS (SELECT 1 FROM tx_sources s WHERE s.id = t.id)""",
            ) { it.getLong(0) ?: 0L }
        if (candidates == 0L) return 0
        val rows =
            db.getAll(
                """SELECT t.id, MIN(n.package), MIN(n.app_label)
                 FROM transactions t
                 JOIN notif_log n ON n.draft = 'saved' AND n.money_amount = t.amount AND n.day = t.occurred_on
                      AND t.note = 'Dari notifikasi ' || COALESCE(n.money_source, n.app_label)
                WHERE t.deleted_at IS NULL AND t.note LIKE 'Dari notifikasi %'
                  AND NOT EXISTS (SELECT 1 FROM tx_sources s WHERE s.id = t.id)
                GROUP BY t.id
               HAVING COUNT(DISTINCT n.package) = 1""",
                emptyList(),
            ) { Triple(it.getString(0)!!, it.getString(1) ?: "", it.getString(2) ?: "") }
        if (rows.isEmpty()) return 0
        db.writeTransactionAsync { tx ->
            for ((id, pkg, label) in rows) {
                if (pkg.isNotBlank()) {
                    tx.executeAsync(
                        "INSERT INTO tx_sources (id, package, app_label) VALUES (?, ?, ?)",
                        listOf(id, pkg, label),
                    )
                }
            }
        }
        return rows.count { it.second.isNotBlank() }
    }

    /**
     * Ubah transaksi. Bila transaksi ini milik hutang (transaksi pembuka atau pelunasan),
     * nominalnya ikut menjadi nominal hutang: baris `debts` dan transaksi saudaranya
     * (pembuka ↔ pelunasan) diperbarui dalam transaksi yang sama, supaya tab Hutang,
     * saldo dompet, dan gerakan pelunasan tidak pernah berselisih. Jenis transaksi hutang
     * tidak bisa diubah (jenis ditentukan arah hutang: meminjamkan = keluar, meminjam = masuk).
     */
    suspend fun updateTx(
        id: String,
        input: TxInput,
    ) {
        val v = normalizeTx(input)
        val now = Timestamps.nowIso()
        // Cek jenis DI LUAR transaksi tulis: FinanceException yang dilempar di dalam
        // writeTransactionAsync dibungkus PowerSync menjadi PowerSyncException, sehingga
        // tidak lagi tertangkap sebagai IllegalArgumentException di TxEditorViewModel.save
        // (pesan error tidak tampil di form). Pembaruan nominal + hutang + saudara tetap
        // dalam satu transaksi di bawah.
        val existing =
            db
                .getAll("SELECT debt_id, kind FROM transactions WHERE id = ?", listOf(id)) {
                    it.getString(0) to it.getString(1)
                }.firstOrNull()
        val debtId = existing?.first
        if (debtId != null && existing.second != null && existing.second != v.kind.value) {
            throw FinanceException("Jenis transaksi hutang tidak bisa diubah")
        }
        db.writeTransactionAsync { tx ->
            tx.executeAsync(
                """UPDATE transactions SET kind = ?, amount = ?, wallet_id = ?, to_wallet_id = ?, category_id = ?, occurred_on = ?,
                      occurred_time = ?, title = ?, note = ?, task_id = ?, updated_at = ? WHERE id = ?""",
                listOf(
                    v.kind.value,
                    v.amount,
                    v.walletId,
                    v.toWalletId,
                    v.categoryId,
                    v.occurredOn,
                    v.occurredTime,
                    v.title,
                    v.note,
                    v.taskId,
                    now,
                    id,
                ),
            )
            if (debtId != null) {
                tx.executeAsync("UPDATE debts SET amount = ?, updated_at = ? WHERE id = ?", listOf(v.amount, now, debtId))
                val sibling =
                    when (id) {
                        debtOpenTxId(debtId) -> debtSettleTxId(debtId)
                        debtSettleTxId(debtId) -> debtOpenTxId(debtId)
                        else -> null
                    }
                if (sibling != null) {
                    tx.executeAsync(
                        "UPDATE transactions SET amount = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL",
                        listOf(v.amount, now, sibling),
                    )
                }
            }
        }
    }

    /**
     * Hapus transaksi biasa. Transaksi yang lahir dari catatan hutang/piutang TIDAK boleh dihapus
     * langsung: menghapus transaksi pelunasan akan meninggalkan hutang "Lunas" tanpa pergerakan
     * uang, dan menghapus transaksi pembuka membuat saldo dompet tidak sesuai isi hutang.
     * Kembalikan false supaya pemanggil menjelaskan jalur yang benar (batalkan/hapus hutangnya).
     */
    suspend fun removeTx(id: String): Boolean {
        val linked =
            db.getOptional<String>(
                "SELECT debt_id FROM transactions WHERE id = ? AND deleted_at IS NULL AND NULLIF(debt_id, '') IS NOT NULL",
                listOf(id),
            ) { it.getString(0) ?: "" }
        if (linked != null) return false
        softDelete("transactions", id)
        return true
    }

    suspend fun restoreTx(id: String) = restore("transactions", id)

    // ================================================================== dompet

    suspend fun createWallet(v: WalletInput): String {
        val id = Ids.newId()
        val now = Timestamps.nowIso()
        db.execute(
            """INSERT INTO wallets (id, user_id, created_at, updated_at, name, type, currency, initial_balance, color, icon, position, is_archived)
               VALUES (?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?, ?, 0)""",
            listOf(
                id,
                users.require(),
                now,
                now,
                v.name.trim().take(60),
                v.type.value,
                v.initialBalance,
                v.color,
                v.icon,
                System.currentTimeMillis().toDouble(),
            ),
        )
        return id
    }

    suspend fun updateWallet(
        id: String,
        v: WalletInput,
    ) {
        db.execute(
            "UPDATE wallets SET name = ?, type = ?, initial_balance = ?, color = ?, icon = ?, updated_at = ? WHERE id = ?",
            listOf(v.name.trim().take(60), v.type.value, v.initialBalance, v.color, v.icon, Timestamps.nowIso(), id),
        )
    }

    suspend fun setWalletArchived(
        id: String,
        archived: Boolean,
    ) {
        db.execute(
            "UPDATE wallets SET is_archived = ?, updated_at = ? WHERE id = ?",
            listOf(if (archived) 1 else 0, Timestamps.nowIso(), id),
        )
    }

    /** Hanya dompet tanpa transaksi yang boleh dihapus; selebihnya diarsipkan (dicek di sini juga). */
    suspend fun removeWallet(id: String) {
        val used =
            db.get(
                "SELECT COUNT(*) FROM transactions WHERE deleted_at IS NULL AND (wallet_id = ?1 OR to_wallet_id = ?1)",
                listOf(id),
            ) {
                it.int(0)
            }
        if (used > 0) throw FinanceException("Dompet ini punya transaksi. Arsipkan saja agar riwayat tetap utuh.")
        softDelete("wallets", id)
    }

    // ================================================================== kategori

    suspend fun createCategory(v: CategoryInput): String {
        val id = Ids.newId()
        val now = Timestamps.nowIso()
        db.execute(
            """INSERT INTO categories (id, user_id, created_at, updated_at, parent_id, name, kind, color, icon, position, is_archived)
               VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, 0)""",
            listOf(
                id,
                users.require(),
                now,
                now,
                v.name.trim().take(60),
                v.kind.value,
                v.color,
                v.icon,
                System.currentTimeMillis().toDouble(),
            ),
        )
        return id
    }

    suspend fun updateCategory(
        id: String,
        name: String,
        color: String,
        icon: String,
    ) {
        db.execute(
            "UPDATE categories SET name = ?, color = ?, icon = ?, updated_at = ? WHERE id = ?",
            listOf(name.trim().take(60), color, icon, Timestamps.nowIso(), id),
        )
    }

    /** Transaksi lama tetap menyimpan category_id → nama tetap tampil di riwayat. */
    suspend fun removeCategory(id: String) = softDelete("categories", id)

    // ================================================================== anggaran

    /**
     * Simpan anggaran. Bila membuat baru untuk kategori yang sudah punya anggaran aktif,
     * ditolak (sama seperti [restoreBudget]) — penjaga duplikat tidak boleh hanya di UI,
     * karena sinkronisasi dari perangkat lain bisa membuat anggaran ganda.
     *
     * Nominal juga dicatat ke riwayat LOKAL per bulan ([startMonth]). `budgets.amount` tetap
     * nominal terbaru (skema tersinkron tidak berubah); status bulan lampau membaca snapshot
     * bulan itu supaya edit bulan berikutnya tidak mengubahnya secara retroaktif.
     */
    suspend fun saveBudget(
        id: String?,
        categoryId: String?,
        amount: Long,
        alertPct: Int,
        startMonth: String,
    ) {
        if (amount <= 0) throw FinanceException("Anggaran harus lebih dari 0")
        val now = Timestamps.nowIso()
        val month = historyMonth(startMonth)
        if (id != null) {
            db.writeTransactionAsync { tx ->
                // Anggaran dari versi lama belum punya riwayat. Sebelum nominal berubah,
                // simpan nominal LAMA untuk start_month-nya supaya bulan-bulan sebelumnya
                // tetap memakai angka yang memang berlaku saat itu.
                val previous =
                    tx
                        .getAllAsync(
                            "SELECT amount, start_month FROM budgets WHERE id = ?",
                            listOf(id),
                        ) { (it.getLong(0) ?: 0L) to (it.getString(1) ?: "") }
                        .firstOrNull()
                val hasHistory =
                    tx
                        .getAllAsync<Int>(
                            "SELECT 1 FROM budget_amounts WHERE budget_id = ? LIMIT 1",
                            listOf(id),
                        ) { cursor -> if (cursor.getString(0) != null) 1 else 0 }
                        .isNotEmpty()
                if (!hasHistory && previous != null && previous.second.isNotBlank()) {
                    tx.writeBudgetSnapshot(id, historyMonth(previous.second), previous.first)
                }
                tx.writeBudgetSnapshot(id, month, amount)
                tx.executeAsync(
                    "UPDATE budgets SET amount = ?, alert_pct = ?, updated_at = ? WHERE id = ?",
                    listOf(amount, alertPct, now, id),
                )
            }
        } else {
            val clash =
                db.get(
                    "SELECT COUNT(*) FROM budgets WHERE deleted_at IS NULL AND COALESCE(category_id, '') = ?",
                    listOf(categoryId ?: ""),
                ) { it.int(0) }
            if (clash > 0) throw FinanceException("Sudah ada anggaran untuk kategori ini")
            val newId = Ids.newId()
            db.writeTransactionAsync { tx ->
                tx.executeAsync(
                    """INSERT INTO budgets (id, user_id, created_at, updated_at, category_id, amount, start_month, end_month, alert_pct)
                       VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?)""",
                    listOf(newId, users.require(), now, now, categoryId, amount, startMonth, alertPct),
                )
                tx.writeBudgetSnapshot(newId, month, amount)
            }
        }
    }

    suspend fun removeBudget(id: String) = softDelete("budgets", id)

    /** Pulihkan anggaran; false bila sudah ada anggaran lain untuk kategori yang sama (tidak membuat duplikat). */
    suspend fun restoreBudget(id: String): Boolean {
        val categoryId =
            db.getOptional("SELECT category_id FROM budgets WHERE id = ?", listOf(id)) { it.getString(0) ?: "" } ?: return false
        val clash =
            db.get(
                "SELECT COUNT(*) FROM budgets WHERE deleted_at IS NULL AND COALESCE(category_id, '') = ?",
                listOf(categoryId),
            ) { it.int(0) }
        if (clash > 0) return false
        restore("budgets", id)
        return true
    }

    // ================================================================== berulang

    suspend fun saveRecurring(
        v: RecurringInput,
        today: String = Dates.today(),
    ) {
        val base = normalizeTx(TxInput(v.kind, v.amount, v.walletId, v.toWalletId, v.categoryId, v.startOn))
        val schedule = RecurringSchedule(v.rrule, v.startOn, v.endOn)
        val title = Limits.clip(v.title.trim(), Limits.RECURRING_TITLE)
        if (title.isEmpty()) throw FinanceException("Isi nama transaksi berulang")
        val note = v.note?.trim()?.takeIf { it.isNotEmpty() }
        val now = Timestamps.nowIso()
        if (v.id != null) {
            // Jadwal diubah → kejadian berikutnya dihitung ulang mulai hari ini (atau start_on jika di masa depan).
            val from = if (v.startOn > today) v.startOn else today
            db.execute(
                """UPDATE recurring_transactions SET kind = ?, amount = ?, wallet_id = ?, to_wallet_id = ?, category_id = ?, title = ?, note = ?,
                          rrule = ?, start_on = ?, end_on = ?, auto_post = ?, next_run_on = ?, updated_at = ? WHERE id = ?""",
                listOf(
                    base.kind.value,
                    base.amount,
                    base.walletId,
                    base.toWalletId,
                    base.categoryId,
                    title,
                    note,
                    v.rrule,
                    v.startOn,
                    v.endOn,
                    if (v.autoPost) 1 else 0,
                    firstOccurrenceFrom(schedule, from),
                    now,
                    v.id,
                ),
            )
        } else {
            db.execute(
                """INSERT INTO recurring_transactions (id, user_id, created_at, updated_at, kind, amount, wallet_id, to_wallet_id, category_id,
                          title, note, rrule, start_on, end_on, next_run_on, auto_post, is_active)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)""",
                listOf(
                    Ids.newId(),
                    users.require(),
                    now,
                    now,
                    base.kind.value,
                    base.amount,
                    base.walletId,
                    base.toWalletId,
                    base.categoryId,
                    title,
                    note,
                    v.rrule,
                    v.startOn,
                    v.endOn,
                    firstOccurrenceFrom(schedule, v.startOn),
                    if (v.autoPost) 1 else 0,
                ),
            )
        }
    }

    suspend fun setRecurringActive(
        r: Recurring,
        active: Boolean,
        today: String = Dates.today(),
    ) {
        val from = if (today > r.startOn) today else r.startOn
        if (active) {
            db.execute(
                "UPDATE recurring_transactions SET is_active = 1, next_run_on = ?, updated_at = ? WHERE id = ?",
                listOf(firstOccurrenceFrom(r.schedule, from), Timestamps.nowIso(), r.id),
            )
        } else {
            db.execute("UPDATE recurring_transactions SET is_active = 0, updated_at = ? WHERE id = ?", listOf(Timestamps.nowIso(), r.id))
        }
    }

    suspend fun removeRecurring(id: String) = softDelete("recurring_transactions", id)

    /** Catat kejadian `next_run_on` sebagai transaksi, lalu maju ke kejadian berikutnya. */
    suspend fun postOccurrence(r: Recurring): OccurrenceOutcome {
        val date = r.nextRunOn ?: return OccurrenceOutcome.NO_OCCURRENCE
        val userId = users.require()
        val values = normalizeTx(TxInput(r.kind, r.amount, r.walletId, r.toWalletId, r.categoryId, date, title = r.title, note = r.note))
        var outcome = InsertOutcome.EXISTING
        db.writeTransactionAsync { tx ->
            outcome = tx.insertIfMissing(recurringTxId(r.id, date), userId, values, recurringId = r.id)
            tx.executeAsync(
                "UPDATE recurring_transactions SET next_run_on = ?, updated_at = ? WHERE id = ?",
                listOf(occurrenceAfter(r.schedule, date), Timestamps.nowIso(), r.id),
            )
        }
        return when (outcome) {
            InsertOutcome.INSERTED -> OccurrenceOutcome.POSTED
            InsertOutcome.REVIVED -> OccurrenceOutcome.REVIVED
            InsertOutcome.EXISTING -> OccurrenceOutcome.ALREADY_POSTED
        }
    }

    /** Lewati kejadian `next_run_on` tanpa membuat transaksi; false bila tidak ada kejadian. */
    suspend fun skipOccurrence(r: Recurring): Boolean {
        val date = r.nextRunOn ?: return false
        db.execute(
            "UPDATE recurring_transactions SET next_run_on = ?, updated_at = ? WHERE id = ?",
            listOf(occurrenceAfter(r.schedule, date), Timestamps.nowIso(), r.id),
        )
        return true
    }

    /** @deprecated pakai [processDueRecurringDetailed] agar kegagalan per seri bisa dilaporkan. */
    @Deprecated("Pakai processDueRecurringDetailed agar kegagalan per seri bisa dilaporkan")
    suspend fun processDueRecurring(today: String = Dates.today()): Int = processDueRecurringDetailed(today).posted

    /**
     * Sama seperti [processDueRecurring], tetapi MELAPORKAN hasil parsial. Tiap seri ditulis dalam
     * transaksinya sendiri: bila satu seri gagal, seri lain yang sudah tertulis TIDAK di-rollback
     * (rollback lintas seri akan menyesatkan karena server/perangkat lain mungkin sudah menerima
     * baris tersebut). Pemanggil bisa menampilkan jumlah gagal alih-alih melempar seluruh putaran.
     */
    suspend fun processDueRecurringDetailed(today: String = Dates.today()): RecurringRunResult {
        val due =
            db.getAll(
                "$RECURRING_SELECT WHERE r.deleted_at IS NULL AND r.is_active = 1 AND r.auto_post = 1 AND r.next_run_on <= ?",
                listOf(today),
            ) { it.toRecurring() }
        if (due.isEmpty()) return RecurringRunResult()
        val userId = users.require()
        var posted = 0
        var skipped = 0
        val failures = mutableListOf<RecurringFailure>()
        for (r in due) {
            try {
                val (dates, next) = dueOccurrences(r.schedule, today)
                var inserted = 0
                var existing = 0
                db.writeTransactionAsync { tx ->
                    for (date in dates) {
                        val values =
                            normalizeTx(
                                TxInput(r.kind, r.amount, r.walletId, r.toWalletId, r.categoryId, date, title = r.title, note = r.note),
                            )
                        if (tx.insertIfMissing(recurringTxId(r.id, date), userId, values, recurringId = r.id) !=
                            InsertOutcome.EXISTING
                        ) {
                            inserted++
                        } else {
                            existing++
                        }
                    }
                    tx.executeAsync(
                        "UPDATE recurring_transactions SET next_run_on = ?, updated_at = ? WHERE id = ?",
                        listOf(next, Timestamps.nowIso(), r.id),
                    )
                }
                posted += inserted
                skipped += existing
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Seri ini tetap di `next_run_on` lamanya (transaksinya batal) dan dicoba lagi
                // pada putaran berikutnya; seri lain tidak ikut dibatalkan.
                failures += RecurringFailure(r.id, r.title, "Gagal mencatat — coba lagi nanti")
            }
        }
        return RecurringRunResult(posted = posted, skipped = skipped, failed = failures.size, failures = failures)
    }

    // ================================================================== hutang / piutang

    suspend fun createDebt(
        v: DebtInput,
        today: String = Dates.today(),
    ): String {
        if (v.amount <= 0) throw FinanceException("Nominal harus lebih dari 0")
        val counterparty = Limits.clip(v.counterparty.trim(), Limits.COUNTERPARTY)
        if (counterparty.isEmpty()) throw FinanceException("Isi nama orangnya")
        val id = Ids.newId()
        val userId = users.require()
        val now = Timestamps.nowIso()
        db.writeTransactionAsync { tx ->
            tx.executeAsync(
                """INSERT INTO debts (id, user_id, created_at, updated_at, direction, counterparty, amount, due_date, note, settled_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)""",
                listOf(
                    id,
                    userId,
                    now,
                    now,
                    v.direction.value,
                    counterparty,
                    v.amount,
                    v.dueDate,
                    v.note?.trim()?.takeIf { it.isNotEmpty() },
                ),
            )
            if (v.walletId != null) {
                // Meminjamkan = uang keluar; meminjam = uang masuk.
                val values =
                    normalizeTx(
                        TxInput(
                            kind = if (v.direction == DebtDirection.Lent) TxKind.Expense else TxKind.Income,
                            amount = v.amount,
                            walletId = v.walletId,
                            occurredOn = today,
                            title = if (v.direction == DebtDirection.Lent) "Pinjamkan ke $counterparty" else "Pinjam dari $counterparty",
                        ),
                    )
                tx.insertIfMissing(debtOpenTxId(id), userId, values, debtId = id)
            }
        }
        return id
    }

    suspend fun settleDebt(
        d: Debt,
        walletId: String?,
        today: String = Dates.today(),
    ) {
        val userId = users.require()
        val now = Timestamps.nowIso()
        db.writeTransactionAsync { tx -> tx.settleDebtInTx(d, walletId, today, userId, now) }
    }

    /**
     * Lunasi hutang/piutang dari satu draf notifikasi dan tandai drafnya tersimpan dalam
     * transaksi yang sama. Mengembalikan false bila draf sudah tidak pending atau hutangnya
     * sudah lunas/terhapus.
     */
    suspend fun settleDebtFromDraft(
        draftId: String,
        d: Debt,
        walletId: String?,
        today: String = Dates.today(),
    ): Boolean {
        val userId = users.require()
        val now = Timestamps.nowIso()
        var settled = false
        db.writeTransactionAsync { tx ->
            val draft = tx.getAllAsync("SELECT draft FROM notif_log WHERE id = ?", listOf(draftId)) { it.getString(0) ?: "" }.firstOrNull()
            if (draft != "pending") return@writeTransactionAsync
            val debtRow =
                tx
                    .getAllAsync(
                        "SELECT settled_at, deleted_at, amount FROM debts WHERE id = ?",
                        listOf(d.id),
                    ) { Triple(it.getString(0) ?: "", it.getString(1) ?: "", it.getLong(2) ?: -1L) }
                    .firstOrNull() ?: return@writeTransactionAsync
            if (debtRow.first.isNotEmpty() || debtRow.second.isNotEmpty() || debtRow.third != d.amount) return@writeTransactionAsync
            tx.settleDebtInTx(d, walletId, today, userId, now)
            tx.executeAsync("UPDATE notif_log SET draft = 'saved', handled = 'tx' WHERE id = ?", listOf(draftId))
            settled = true
        }
        return settled
    }

    suspend fun unsettleDebt(d: Debt) {
        val now = Timestamps.nowIso()
        db.writeTransactionAsync { tx -> tx.unsettleDebtInTx(d.id, now) }
    }

    /** Urungkan pelunasan dari draf hanya bila hutang itu masih lunas oleh pelunasan tersebut. */
    suspend fun unsettleDebtFromDraft(
        draftId: String,
        debtId: String,
    ): Boolean {
        val now = Timestamps.nowIso()
        var undone = false
        db.writeTransactionAsync { tx ->
            val draft = tx.getAllAsync("SELECT draft FROM notif_log WHERE id = ?", listOf(draftId)) { it.getString(0) ?: "" }.firstOrNull()
            if (draft != "saved") return@writeTransactionAsync
            val debtRow =
                tx
                    .getAllAsync(
                        "SELECT settled_at, deleted_at FROM debts WHERE id = ?",
                        listOf(debtId),
                    ) { (it.getString(0) ?: "") to (it.getString(1) ?: "") }
                    .firstOrNull() ?: return@writeTransactionAsync
            if (debtRow.first.isEmpty() || debtRow.second.isNotEmpty()) return@writeTransactionAsync
            val settleRows =
                tx.getAllAsync(
                    "SELECT deleted_at FROM transactions WHERE id = ? AND debt_id = ?",
                    listOf(debtSettleTxId(debtId), debtId),
                ) { it.getString(0) != null }
            if (settleRows.isEmpty() || settleRows.first()) return@writeTransactionAsync
            tx.unsettleDebtInTx(debtId, now)
            tx.executeAsync("UPDATE notif_log SET draft = 'pending', handled = NULL WHERE id = ?", listOf(draftId))
            undone = true
        }
        return undone
    }

    private suspend fun ConnectionContext.settleDebtInTx(
        d: Debt,
        walletId: String?,
        today: String,
        userId: String,
        now: String,
    ) {
        executeAsync("UPDATE debts SET settled_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, d.id))
        if (walletId != null) {
            val txId = debtSettleTxId(d.id)
            val v =
                normalizeTx(
                    TxInput(
                        kind = if (d.direction == DebtDirection.Lent) TxKind.Income else TxKind.Expense,
                        amount = d.amount,
                        walletId = walletId,
                        occurredOn = today,
                        title =
                            if (d.direction ==
                                DebtDirection.Lent
                            ) {
                                "Pelunasan dari ${d.counterparty}"
                            } else {
                                "Pelunasan ke ${d.counterparty}"
                            },
                    ),
                )
            // Bisa jadi baris lama (soft-deleted saat "batal lunas") → hidupkan lagi.
            val exists = getAllAsync("SELECT id FROM transactions WHERE id = ?", listOf(txId)) { it.getString(0)!! }.isNotEmpty()
            if (exists) {
                executeAsync(
                    """UPDATE transactions SET kind = ?, amount = ?, wallet_id = ?, to_wallet_id = NULL, category_id = NULL, occurred_on = ?,
                              occurred_time = NULL, title = ?, note = NULL, debt_id = ?, deleted_at = NULL, updated_at = ? WHERE id = ?""",
                    listOf(v.kind.value, v.amount, v.walletId, v.occurredOn, v.title, d.id, now, txId),
                )
            } else {
                insertTx(txId, userId, v, debtId = d.id)
            }
        }
    }

    private suspend fun ConnectionContext.unsettleDebtInTx(
        debtId: String,
        now: String,
    ) {
        executeAsync("UPDATE debts SET settled_at = NULL, updated_at = ? WHERE id = ?", listOf(now, debtId))
        executeAsync(
            "UPDATE transactions SET deleted_at = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL",
            listOf(now, now, debtSettleTxId(debtId)),
        )
    }

    /** Hapus catatan hutang beserta transaksi dompet yang terkait. */
    suspend fun removeDebt(d: Debt) {
        val now = Timestamps.nowIso()
        db.writeTransactionAsync { tx ->
            tx.executeAsync("UPDATE debts SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, d.id))
            tx.executeAsync(
                "UPDATE transactions SET deleted_at = ?, updated_at = ? WHERE debt_id = ? AND deleted_at IS NULL",
                listOf(now, now, d.id),
            )
        }
    }

    // ================================================================== bantuan

    private suspend fun softDelete(
        table: String,
        id: String,
    ) {
        val now = Timestamps.nowIso()
        db.execute("UPDATE $table SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, id))
    }

    private suspend fun restore(
        table: String,
        id: String,
    ) {
        db.execute("UPDATE $table SET deleted_at = NULL, updated_at = ? WHERE id = ?", listOf(Timestamps.nowIso(), id))
    }

    private suspend fun ConnectionContext.insertTx(
        id: String,
        userId: String,
        v: TxValues,
        recurringId: String? = null,
        debtId: String? = null,
    ) {
        val now = Timestamps.nowIso()
        executeAsync(
            """INSERT INTO transactions (id, user_id, created_at, updated_at, kind, amount, wallet_id, to_wallet_id, category_id,
                      occurred_on, occurred_time, title, note, task_id, recurring_id, debt_id)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            listOf(
                id,
                userId,
                now,
                now,
                v.kind.value,
                v.amount,
                v.walletId,
                v.toWalletId,
                v.categoryId,
                v.occurredOn,
                v.occurredTime,
                v.title,
                v.note,
                v.taskId,
                recurringId,
                debtId,
            ),
        )
    }

    /** Hasil insert ber-ID tetap: baru, dihidupkan dari Sampah, atau sudah ada (aktif). */
    private enum class InsertOutcome { INSERTED, REVIVED, EXISTING }

    /**
     * Insert transaksi ber-ID tetap bila belum ada. Baris yang sudah ada di Sampah
     * (soft-deleted) DIHIDUPKAN lagi dengan nilai terbaru — tanpa ini "Catat" melaporkan
     * sukses padahal transaksinya tetap tersembunyi di Sampah.
     */
    private suspend fun ConnectionContext.insertIfMissing(
        id: String,
        userId: String,
        v: TxValues,
        recurringId: String? = null,
        debtId: String? = null,
    ): InsertOutcome {
        val deletedFlags = getAllAsync("SELECT deleted_at IS NOT NULL FROM transactions WHERE id = ?", listOf(id)) { it.int(0) == 1 }
        if (deletedFlags.isEmpty()) {
            insertTx(id, userId, v, recurringId, debtId)
            return InsertOutcome.INSERTED
        }
        if (!deletedFlags.first()) return InsertOutcome.EXISTING
        val now = Timestamps.nowIso()
        executeAsync(
            """UPDATE transactions SET deleted_at = NULL, updated_at = ?, kind = ?, amount = ?, wallet_id = ?, to_wallet_id = ?,
                      category_id = ?, occurred_on = ?, occurred_time = ?, title = ?, note = ?, task_id = ?, recurring_id = ?, debt_id = ?
                WHERE id = ?""",
            listOf(
                now,
                v.kind.value,
                v.amount,
                v.walletId,
                v.toWalletId,
                v.categoryId,
                v.occurredOn,
                v.occurredTime,
                v.title,
                v.note,
                v.taskId,
                recurringId,
                debtId,
                id,
            ),
        )
        return InsertOutcome.REVIVED
    }

    /** `YYYY-MM`/`YYYY-MM-DD` → kunci bulan `YYYY-MM-01` untuk riwayat anggaran. */
    private fun historyMonth(month: String): String = if (month.length >= 7) month.take(7) + "-01" else month

    /** Simpan/ubah snapshot nominal anggaran untuk satu bulan (tabel lokal, bukan tersinkron). */
    private suspend fun ConnectionContext.writeBudgetSnapshot(
        budgetId: String,
        month: String,
        amount: Long,
    ) {
        if (month.isBlank()) return
        executeAsync(
            "INSERT OR REPLACE INTO budget_amounts (id, budget_id, month, amount) VALUES (?, ?, ?, ?)",
            listOf("$budgetId:$month", budgetId, month, amount),
        )
    }

    /** Pengeluaran terbaru (tujuan "struk untuk transaksi" saat berbagi foto). */
    fun watchRecentExpenses(limit: Int = 15): Flow<List<RecentExpense>> =
        db.watch(
            """SELECT t.id, COALESCE(NULLIF(t.title, ''), c.name, 'Pengeluaran'), t.amount, t.occurred_on FROM transactions t
             LEFT JOIN categories c ON c.id = t.category_id
            WHERE t.deleted_at IS NULL AND t.kind = 'expense' ORDER BY t.occurred_on DESC, t.created_at DESC LIMIT ?""",
            listOf(limit.toLong()),
        ) { c -> RecentExpense(c.getString(0)!!, c.getString(1) ?: "Pengeluaran", c.getLong(2) ?: 0, c.getString(3) ?: "") }
}

data class RecentExpense(
    val id: String,
    val title: String,
    val amount: Long,
    val day: String,
)

/** Pesan saat pengguna mencoba menghapus transaksi milik hutang dari daftar/editor. */
const val DEBT_TX_DELETE_MESSAGE =
    "Transaksi ini bagian dari catatan hutang/piutang. Batalkan atau hapus hutangnya dari tab Hutang."
