package com.rosyidputrar.taskify.core.ui

import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository

/**
 * Urungkan untuk tugas yang baru dibuat: hapus HANYA bila tugas belum berubah sejak dibuat
 * (bandingkan `updated_at`, termasuk sinkron dari perangkat lain). Satu penjaga untuk semua
 * situs pembuat tugas (X-01/G-04) agar tidak ada jalur yang menghapus versi terbaru diam-diam.
 *
 * Pakai sebagai: `messenger.undoable(msg, taskCreateUndo(tasks, id, created, messenger))`.
 * [onUndone] hanya dipanggil bila tugas benar-benar dihapus (mis. menandai notifikasi belum
 * ditangani lagi). Bila tugas sudah berubah, tampilkan [changedMessage] dan jangan sentuh.
 */
fun taskCreateUndo(
    tasks: TaskRepository,
    id: String,
    created: Task?,
    messenger: Messenger? = null,
    changedMessage: String = "Tugas sudah berubah — tidak diurungkan",
    onUndone: (suspend () -> Unit)? = null,
): suspend () -> Unit = {
    val cur = tasks.get(id)
    if (cur == null) {
        // Sudah tidak ada (mis. dihapus di perangkat lain): tidak ada yang perlu diurungkan.
        onUndone?.invoke()
    } else if (cur.updatedAt == created?.updatedAt) {
        tasks.remove(cur)
        onUndone?.invoke()
    } else {
        messenger?.show(changedMessage)
    }
}
