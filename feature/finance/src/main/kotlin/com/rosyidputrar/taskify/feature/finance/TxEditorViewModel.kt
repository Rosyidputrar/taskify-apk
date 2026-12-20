package com.rosyidputrar.taskify.feature.finance

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.SavedStateHandle
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.common.Rupiah
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.domain.finance.Category
import com.rosyidputrar.taskify.core.domain.finance.ReceiptParser
import com.rosyidputrar.taskify.core.domain.finance.ReceiptScan
import com.rosyidputrar.taskify.core.domain.finance.TxInput
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import com.rosyidputrar.taskify.feature.finance.component.moneyText
import com.rosyidputrar.taskify.feature.finance.receipt.ReceiptIntake
import com.rosyidputrar.taskify.feature.finance.receipt.ReaderStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val KEY_DRAFT = "tx_draft"
private const val KEY_BASELINE = "tx_baseline"
private const val KEY_AUTO_SCAN = "tx_auto_scan"

/**
 * Transaksi yang ada ([id]) atau baru di [date] / dompet [walletId]. [scan] = dibuka dari shortcut
 * "Scan struk": pemindai langsung terbuka begitu editor tampil.
 */
data class TxEditorArgs(val id: String? = null, val date: String? = null, val walletId: String? = null, val scan: Boolean = false)

data class TxDraft(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val id: String? = null,
    val kind: TxKind = TxKind.Expense,
    val amountText: String = "",
    val walletId: String = "",
    val toWalletId: String? = null,
    val categoryId: String? = null,
    val date: String = "",
    val time: String? = null,
    val title: String = "",
    val note: String = "",
    val error: String? = null,
    /** Transaksi milik hutang/seri berulang: tetap bisa diubah, tapi diberi keterangan. */
    val linked: String? = null,
    /** Tautan ke tugas asal (dipertahankan saat transaksi diedit agar task_id tidak terhapus). */
    val taskId: String? = null,
    /** Foto struk hasil scan (salinan lokal) yang dilampirkan saat transaksi BARU disimpan. */
    val receiptPath: String? = null,
    /** Struk sedang dibaca (OCR) — tidak disimpan ke SavedStateHandle. */
    val scanning: Boolean = false,
) {
    val amount: Long? get() = Rupiah.parse(amountText)

    /** Bagian yang bisa diubah pengguna — pembanding "ada perubahan?". */
    internal fun editable() = listOf(kind, amountText, walletId, toWalletId, categoryId, date, time, title, note, receiptPath)

    /**
     * Isi draf dari hasil scan struk. Hanya kolom yang MASIH KOSONG yang diisi (ketikan pengguna
     * tidak ditimpa), kecuali tanggal: tanggal di struk lebih tepat dari "hari ini" bawaan. Transfer
     * jadi pengeluaran (struk = belanja); kategori tebakan dipakai bila belum ada pilihan.
     */
    fun applyReceipt(scan: ReceiptScan, path: String, categoryGuess: String?): TxDraft = copy(
        kind = if (kind == TxKind.Transfer) TxKind.Expense else kind,
        toWalletId = if (kind == TxKind.Transfer) null else toWalletId,
        amountText = scan.amount?.takeIf { amountText.isBlank() }?.let(::moneyText) ?: amountText,
        date = scan.date ?: date,
        time = time ?: scan.time,
        title = title.ifBlank { scan.merchant.orEmpty() },
        categoryId = categoryId ?: categoryGuess.takeIf { kind != TxKind.Income },
        receiptPath = path,
    )

    /** Disimpan ke SavedStateHandle: draf bertahan saat sistem mematikan proses. */
    internal fun toSaved(): ArrayList<String?> = arrayListOf(
        id, kind.name, amountText, walletId, toWalletId, categoryId, date, time, title, note, linked, taskId, receiptPath,
    )

    internal companion object {
        fun fromSaved(v: List<String?>): TxDraft = TxDraft(
            loaded = true, id = v[0], kind = TxKind.entries.firstOrNull { it.name == v[1] } ?: TxKind.Expense, amountText = v[2].orEmpty(),
            walletId = v[3].orEmpty(), toWalletId = v[4], categoryId = v[5], date = v[6].orEmpty(), time = v[7], title = v[8].orEmpty(),
            note = v[9].orEmpty(), linked = v[10], taskId = v.getOrNull(11), receiptPath = v.getOrNull(12),
        )
    }
}

data class TxEditorState(val draft: TxDraft = TxDraft(), val wallets: List<Wallet> = emptyList(), val categories: List<Category> = emptyList())

class TxEditorViewModel(
    private val args: TxEditorArgs,
    private val repo: FinanceRepository,
    private val messenger: Messenger,
    private val saved: SavedStateHandle = SavedStateHandle(),
    /** null = scan struk tidak tersedia (mis. build tanpa lampiran). */
    private val receipts: ReceiptIntake? = null,
) : ViewModel() {
    private val draft = MutableStateFlow(TxDraft())

    /** Isian saat editor dibuka; dibandingkan dengan isian sekarang untuk "Simpan perubahan?". */
    private var baseline: List<Any?>? = null

    /** Ada ketikan yang akan hilang bila editor ditinggalkan. */
    val dirty: Boolean get() {
        val d = state.value.draft
        val base = baseline?.toMutableList() ?: return false
        // Dompet default diisi otomatis setelah daftar dompet tiba — bukan perubahan pengguna.
        if (base[2] == "") base[2] = state.value.wallets.firstOrNull()?.id ?: ""
        return d.loaded && !d.missing && d.editable() != base
    }

    val state: StateFlow<TxEditorState> = combine(draft, repo.watchWallets(includeArchived = false), repo.watchCategories()) { d, w, c ->
        // Dompet default = dompet aktif pertama, begitu daftar dompet tersedia.
        val fixed = if (d.loaded && d.walletId.isEmpty() && w.isNotEmpty()) d.copy(walletId = w.first().id) else d
        TxEditorState(fixed, w, c)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TxEditorState())

    /** Scan struk bisa dipakai di editor ini (transaksi baru, perangkat mendukung). */
    val canScan: Boolean get() = receipts != null && state.value.draft.id == null && args.id == null

    /** Foto struk sudah dilampirkan → jangan dihapus saat ViewModel dibersihkan. */
    private var receiptHandedOff = false

    init {
        if (saved.get<Boolean>(KEY_AUTO_SCAN) == null) saved[KEY_AUTO_SCAN] = args.scan && args.id == null
        val restored = saved.get<ArrayList<String?>>(KEY_DRAFT)?.let { runCatching { TxDraft.fromSaved(it) }.getOrNull() }
        if (restored != null) {
            draft.value = restored
            baseline = saved.get<ArrayList<String?>>(KEY_BASELINE)?.let { runCatching { TxDraft.fromSaved(it).editable() }.getOrNull() }
        } else launchSafe {
            if (args.id != null) {
                val t = repo.getTransaction(args.id)
                draft.value = if (t == null) TxDraft(loaded = true, missing = true) else TxDraft(
                    loaded = true, id = t.id, kind = t.kind, amountText = moneyText(t.amount), walletId = t.walletId, toWalletId = t.toWalletId,
                    categoryId = t.categoryId, date = t.occurredOn, time = t.occurredTime?.take(5), title = t.title.orEmpty(), note = t.note.orEmpty(),
                    linked = when {
                        t.debtId != null -> "Transaksi ini bagian dari catatan hutang/piutang."
                        t.recurringId != null -> "Dicatat dari transaksi berulang."
                        else -> null
                    },
                    taskId = t.taskId,
                )
            } else {
                draft.value = TxDraft(loaded = true, date = args.date ?: Dates.today(), walletId = args.walletId.orEmpty())
            }
            markBaseline()
        }
    }

    /** Patokan "belum diubah" = isian setelah dimuat (dompet default ikut diisi bila belum ada). */
    private fun markBaseline() {
        val d = draft.value
        baseline = d.editable()
        saved[KEY_BASELINE] = d.toSaved()
    }

    fun update(block: (TxDraft) -> TxDraft) {
        draft.update { block(it).copy(error = null) }
        saved[KEY_DRAFT] = draft.value.toSaved()
    }

    /**
     * Sekali per editor (bertahan rotasi & proses mati): true bila pemindai harus dibuka otomatis
     * karena editor dibuka dari shortcut "Scan struk".
     */
    fun consumeAutoScan(): Boolean {
        if (saved.get<Boolean>(KEY_AUTO_SCAN) != true || receipts == null) return false
        saved[KEY_AUTO_SCAN] = false
        autoScanOpen = true
        return true
    }

    /** Pemindai yang sedang terbuka adalah peluncuran OTOMATIS dari shortcut (bukan ketukan "Scan"). */
    private var autoScanOpen = false

    /** Pengguna membuka pemindai sendiri (tombol "Scan"/"Scan ulang"). */
    fun onManualScan() {
        autoScanOpen = false
    }

    /**
     * Pemindai ditutup tanpa struk. True = keluar dari editor: hanya bila itu peluncuran otomatis
     * dari shortcut dan pengguna belum mengisi apa pun (bukan pembatalan scan manual).
     */
    fun onScanCancelled(): Boolean {
        val leave = autoScanOpen && !dirty
        autoScanOpen = false
        return leave
    }

    /** Gambar struk terpilih → salin, baca, isi draf. Struk lama (bila scan ulang) dibuang. */
    fun onReceiptImage(uri: String) {
        autoScanOpen = false
        val intake = receipts ?: return
        // draft (bukan state): state tertinggal satu lompatan flowOn → celah ketukan ganda.
        if (draft.value.scanning) return
        draft.update { it.copy(scanning = true, error = null) }
        launchSafe {
            try {
                val capture = intake.capture(uri)
                val scan = ReceiptParser.parse(capture.lines, Dates.today())
                val guess = scan.merchant?.let { m -> runCatching { repo.lastCategoryForTitle(m, TxKind.Expense) }.getOrNull() }
                val previous = draft.value.receiptPath
                update { it.applyReceipt(scan, capture.path, guess) }
                previous?.takeIf { it != capture.path }?.let(intake::discard)
                messenger.show(scanSummary(scan, capture.reader, intake.canAttach))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                messenger.show("Struk gagal dibaca: ${e.message ?: "coba foto ulang dengan cahaya cukup"}")
            } finally {
                // Termasuk Error (mis. kehabisan memori): indikator tidak boleh macet & scan ulang tetap bisa.
                draft.update { it.copy(scanning = false) }
            }
        }
    }

    /** Foto struk bisa dilampirkan (tampilan kartu struk menyesuaikan). */
    val canAttachReceipt: Boolean get() = receipts?.canAttach == true

    /** Pesan singkat dari UI (mis. pemindai Google tak tersedia → beralih ke galeri). */
    fun notify(message: String) = messenger.show(message)

    /** Lepas foto struk dari draf (isian yang sudah terisi dibiarkan). */
    fun clearReceipt() {
        val path = state.value.draft.receiptPath ?: return
        receipts?.discard(path)
        update { it.copy(receiptPath = null) }
    }

    private fun scanSummary(scan: ReceiptScan, reader: ReaderStatus, canAttach: Boolean): String {
        val amount = scan.amount
        val photo = if (canAttach) " Foto struk dilampirkan." else ""
        return when {
            reader == ReaderStatus.Preparing -> "Pembaca teks struk sedang disiapkan Google Play Services — isi nominal manual, coba scan lagi nanti.$photo"
            reader == ReaderStatus.Failed -> "Teks struk tidak bisa dibaca di perangkat ini — isi nominal manual.$photo"
            scan.isEmpty -> "Teks struk tidak terbaca — isi nominal manual.$photo"
            amount == null -> "Total tidak terbaca — isi nominal manual.$photo"
            else -> "Struk terbaca: ${Rupiah.format(amount)}. Periksa sebelum menyimpan."
        }
    }

    override fun onCleared() {
        // Ditinggal tanpa disimpan → foto struk dibuang (yang yatim karena proses mati dibersihkan
        // AndroidReceiptIntake setelah beberapa hari).
        if (!receiptHandedOff) draft.value.receiptPath?.let { path -> receipts?.discard(path) }
        super.onCleared()
    }

    fun setKind(kind: TxKind) = update { it.copy(kind = kind, categoryId = if (kind == it.kind) it.categoryId else null) }

    /** Tambah cepat (+10rb dst.) ke nominal yang sudah diketik. */
    fun addAmount(delta: Long) = update { it.copy(amountText = moneyText((it.amount ?: 0) + delta)) }

    /** Simpan sedang berjalan: ketukan kedua tidak membuat transaksi ganda. */
    private var saving = false

    fun save(onDone: () -> Unit) {
        if (saving) return
        if (draft.value.scanning) {
            draft.update { it.copy(error = "Tunggu struk selesai dibaca") }
            return
        }
        val d = state.value.draft
        val amount = d.amount
        if (amount == null || amount <= 0) {
            draft.update { it.copy(error = "Isi nominal yang valid, mis. 25000 atau 25rb") }
            return
        }
        if (d.walletId.isEmpty()) {
            draft.update { it.copy(error = "Buat dompet dulu di tab Kelola") }
            return
        }
        saving = true
        launchSafe {
            try {
                val input = TxInput(d.kind, amount, d.walletId, d.toWalletId, d.categoryId, d.date, d.time, d.title, d.note, taskId = d.taskId)
                if (d.id == null) {
                    val id = repo.createTx(input)
                    val receiptNote = d.receiptPath?.let { path -> attachReceipt(path, id) }.orEmpty()
                    messenger.undoable("${d.kind.label} ${Rupiah.format(amount)} dicatat$receiptNote") { repo.removeTx(id) }
                } else {
                    repo.updateTx(d.id, input)
                    messenger.show("Transaksi diperbarui")
                }
                onDone()
            } catch (e: IllegalArgumentException) {
                draft.update { it.copy(error = e.message) }
            } finally {
                saving = false
            }
        }
    }

    /** Lampirkan foto struk ke transaksi yang baru dibuat. Gagal melampirkan tidak membatalkan transaksi. */
    private suspend fun attachReceipt(path: String, txId: String): String {
        val intake = receipts ?: return ""
        return try {
            intake.attach(path, txId)
            receiptHandedOff = true
            " · struk dilampirkan"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            " · struk gagal dilampirkan"
        }
    }

    fun remove(onDone: () -> Unit) {
        val id = state.value.draft.id ?: return onDone()
        launchSafe {
            repo.removeTx(id)
            messenger.undoable("Transaksi dihapus") { repo.restoreTx(id) }
            onDone()
        }
    }
}
