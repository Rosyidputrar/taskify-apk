package com.rosyidputrar.taskify.core.domain.tasks

import com.rosyidputrar.taskify.core.domain.finance.deterministicUuid

/**
 * ID kejadian berikutnya dari tugas berulang: deterministik dari (seri, tanggal jatuh tempo),
 * supaya dua perangkat yang menyelesaikan kejadian yang sama saat offline membuat baris yang
 * sama — bukan dua baris aktif yang membuat seri bercabang selamanya. Harus identik dengan
 * webapp (src/features/tasks/task-ids.ts) — ubah keduanya bersamaan.
 */
fun nextOccurrenceId(seriesId: String, dueDate: String): String =
    deterministicUuid("taskify:task-next:$seriesId:$dueDate")

/** ID salinan subtask untuk kejadian berikutnya (asal: subtask kejadian yang diselesaikan). */
fun nextSubtaskId(nextId: String, sourceSubtaskId: String): String =
    deterministicUuid("taskify:task-next-sub:$nextId:$sourceSubtaskId")
