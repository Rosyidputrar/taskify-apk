package com.rosyidputrar.taskify.widget

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Perbarui widget saat datanya berubah (termasuk dari sinkron), hari berganti, atau PIN diubah. Hanya data milik
 * widget yang benar-benar terpasang yang diikuti: menghitung kebiasaan membaca riwayat setahun.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class WidgetUpdater(private val context: Context, private val source: WidgetSource, private val prefs: WidgetPrefs, private val scope: CoroutineScope) {
    fun start() {
        scope.launch { installed.collect { WidgetSync.schedule(context); WidgetDayReceiver.schedule(context) } }
        WidgetKind.entries.forEach(::follow)
    }

    private fun follow(kind: WidgetKind) {
        val changes = watch(kind) ?: return
        scope.launch {
            installed.map { kind.installed(context) }.distinctUntilChanged()
                .flatMapLatest { if (it) changes.asWidgetState().debounce(DEBOUNCE_MS) else emptyFlow() }
                .collect { kind.refresh(context) }
        }
    }

    private fun watch(kind: WidgetKind): Flow<*>? = when (kind) {
        WidgetKind.Today -> source.today()
        WidgetKind.Capture -> null
        WidgetKind.Focus -> source.focus()
        WidgetKind.Habits, WidgetKind.Habit -> combine(source.habits(), prefs.changes) { d, c -> d to c }
        WidgetKind.Finance -> combine(source.finance(), prefs.changes) { d, c -> d to c }
        WidgetKind.Mood, WidgetKind.Journal -> source.journal()
        WidgetKind.Note -> source.notes()
    }

    companion object {
        private const val DEBOUNCE_MS = 300L
        /** Bertambah setiap widget dipasang atau dilepas. */
        val installed = MutableStateFlow(0)
        /** Widget jenis tertentu baru dipasang atau semuanya dilepas. */
        fun recheck() { installed.value++ }
    }
}
