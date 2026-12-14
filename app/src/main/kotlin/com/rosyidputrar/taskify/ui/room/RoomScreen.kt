@file:Suppress("ktlint:standard:function-naming")

package com.rosyidputrar.taskify.ui.room

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.designsystem.component.IndexCard
import com.rosyidputrar.taskify.core.designsystem.component.RuledLine
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.DeviceAccess
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import org.koin.core.context.GlobalContext

/** Modul yang sudah selalu ada di dok, jadi tidak perlu disematkan. */
private val alwaysInDock = setOf(TaskifyModule.Home, TaskifyModule.Calendar)

/** Nama yang dilihat pengguna di Ruang. Label modul global masih "Hari Ini" (di luar cakupan),
 *  jadi Beranda disamakan di sini agar tidak ada dua nama untuk layar yang sama. */
private fun TaskifyModule.roomLabel(): String = if (this == TaskifyModule.Home) "Beranda" else label

/** Status ringkas langkah persiapan awal (tanpa memaksa pengguna menyelesaikannya). */
private data class SetupStatus(
    val pin: Boolean,
    val notifications: Boolean,
    val notificationAccess: Boolean,
    val usageAccess: Boolean,
) {
    val allDone: Boolean get() = pin && notifications && notificationAccess && usageAccess
}

/** Status hanya dibaca saat layar tampil; null = dependensi tidak tersedia (mis. tes pratinjau). */
private fun readSetupStatus(context: Context): SetupStatus? {
    val foundKoin = runCatching { GlobalContext.getOrNull() }
    val koin = foundKoin.getOrNull()
    if (koin == null) return null
    val lock = runCatching { koin.getOrNull<LockManager>() }.getOrNull()
    val notifier = runCatching { koin.getOrNull<ReminderNotifier>() }.getOrNull()
    if (lock == null && notifier == null) return null
    return SetupStatus(
        pin = runCatching { lock?.state?.value?.config != null }.getOrDefault(false),
        notifications = runCatching { notifier?.canPost() == true }.getOrDefault(false),
        notificationAccess = runCatching { DeviceAccess.notificationAccess(context) }.getOrDefault(false),
        usageAccess = runCatching { DeviceAccess.usageAccess(context) }.getOrDefault(false),
    )
}

/** Ingat bahwa kartu "Siapkan Taskify" sudah ditutup (tanpa menyentuh AppPreferences). */
private class SetupDismissStore(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("setup_checklist", Context.MODE_PRIVATE)
    var dismissed: Boolean
        get() = prefs.getBoolean("dismissed", false)
        set(value) {
            prefs.edit().putBoolean("dismissed", value).apply()
        }
}

/**
 * Ruang: peluncur semua modul berupa grid kartu indeks.
 * Tahan kartu (atau ketuk ikon pin) untuk menyematkan modul itu ke dok.
 */
@Composable
fun RoomScreen(
    contentPadding: PaddingValues,
    pinnedModule: TaskifyModule?,
    onOpenModule: (TaskifyModule) -> Unit,
    onPinnedModuleChange: (TaskifyModule?) -> Unit,
) {
    var pinCandidate by rememberSaveable { mutableStateOf<TaskifyModule?>(null) }
    var alwaysFeedback by rememberSaveable { mutableStateOf<TaskifyModule?>(null) }
    val context = LocalContext.current
    val dismissStore = remember(context) { SetupDismissStore(context) }
    var setupDismissed by rememberSaveable { mutableStateOf(dismissStore.dismissed) }
    var setup by remember { mutableStateOf(readSetupStatus(context)) }
    LifecycleResumeEffect(Unit) {
        setup = readSetupStatus(context)
        onPauseOrDispose { }
    }
    val showSetup = setup?.takeIf { !it.allDone && !setupDismissed }
    val layoutDirection = LocalLayoutDirection.current
    val gridPadding =
        PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection) + 20.dp,
            end = contentPadding.calculateEndPadding(layoutDirection) + 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        )

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = gridPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showSetup != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "setup") {
                SetupChecklistCard(
                    status = showSetup,
                    onDismiss = {
                        setupDismissed = true
                        dismissStore.dismissed = true
                    },
                    onOpenModule = onOpenModule,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                Text("SEMUA MODUL", style = TaskifyTextStyles.indexLabel, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text("Ruang", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
                Text(
                    "Tahan kartu atau ketuk ikon pin untuk menyematkannya ke dok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                RuledLine()
            }
        }
        items(TaskifyModule.main, key = { it.name }) { module ->
            val always = module in alwaysInDock
            ModuleCard(
                module,
                pinned = module == pinnedModule,
                alwaysInDock = always,
                onOpen = { onOpenModule(module) },
                onPinToggle = {
                    if (always) alwaysFeedback = module else pinCandidate = module
                },
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "Lintas modul",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 12.dp).semantics { heading() },
            )
        }
        items(TaskifyModule.extras, key = { it.name }) { module ->
            ModuleCard(
                module,
                pinned = module == pinnedModule,
                alwaysInDock = false,
                onOpen = { onOpenModule(module) },
                onPinToggle = { pinCandidate = module },
            )
        }
    }

    pinCandidate?.let { module ->
        val isPinned = module == pinnedModule
        val name = module.roomLabel()
        AlertDialog(
            onDismissRequest = { pinCandidate = null },
            title = { Text(if (isPinned) "Lepas dari dok?" else "Sematkan ke dok?") },
            text = {
                Text(
                    if (isPinned) {
                        "$name tidak lagi tampil di dok. Tetap bisa dibuka dari Ruang."
                    } else {
                        "$name tampil di dok di samping Beranda" +
                            (pinnedModule?.let { ", menggantikan ${it.roomLabel()}." } ?: ".")
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onPinnedModuleChange(if (isPinned) null else module)
                    pinCandidate = null
                }) { Text(if (isPinned) "Lepas" else "Sematkan") }
            },
            dismissButton = { TextButton(onClick = { pinCandidate = null }) { Text("Batal") } },
        )
    }

    alwaysFeedback?.let { module ->
        val name = module.roomLabel()
        AlertDialog(
            onDismissRequest = { alwaysFeedback = null },
            title = { Text("$name selalu ada di dok") },
            text = {
                Text(
                    "Beranda dan Kalender selalu tampil di dok, jadi tidak perlu disematkan. " +
                        "Pilih modul lain untuk menggantikan modul sematan.",
                )
            },
            confirmButton = { TextButton(onClick = { alwaysFeedback = null }) { Text("Mengerti") } },
        )
    }
}

@Composable
private fun SetupChecklistCard(
    status: SetupStatus,
    onDismiss: () -> Unit,
    onOpenModule: (TaskifyModule) -> Unit,
) {
    IndexCard(TaskifyModule.Home, tinted = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "SIAPKAN TASKIFY",
                style = TaskifyTextStyles.indexLabel,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "Tutup panduan persiapan") }
        }
        Text(
            "Beberapa langkah singkat agar Taskify bekerja penuh. Bisa dilakukan kapan saja.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        SetupRow("Kunci aplikasi dengan PIN", status.pin) { onOpenModule(TaskifyModule.Settings) }
        SetupRow("Izinkan notifikasi", status.notifications) { onOpenModule(TaskifyModule.Settings) }
        SetupRow("Akses notifikasi", status.notificationAccess) { onOpenModule(TaskifyModule.Notifications) }
        SetupRow("Akses penggunaan", status.usageAccess) { onOpenModule(TaskifyModule.Wellbeing) }
    }
}

@Composable
private fun SetupRow(
    label: String,
    done: Boolean,
    onOpen: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = if (done) "Selesai" else "Belum selesai",
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (!done) TextButton(onClick = onOpen, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("Atur") }
    }
}

@Composable
private fun ModuleCard(
    module: TaskifyModule,
    pinned: Boolean,
    alwaysInDock: Boolean,
    onOpen: () -> Unit,
    onPinToggle: () -> Unit,
) {
    val haptics = rememberHaptics()
    val name = module.roomLabel()
    val pinLabel =
        when {
            alwaysInDock -> "$name selalu ada di dok"
            pinned -> "Lepas $name dari dok"
            else -> "Sematkan $name ke dok"
        }
    IndexCard(
        module,
        onClick = onOpen,
        onLongClick = {
            haptics.longPress()
            onPinToggle()
        },
        onClickLabel = "Buka $name",
        accessibilityActions =
            listOf(
                CustomAccessibilityAction(pinLabel) {
                    haptics.longPress()
                    onPinToggle()
                    true
                },
            ),
        modifier = Modifier.fillMaxWidth(),
        contentPadding = 14.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(module.icon, contentDescription = null, tint = TaskifyTheme.modules.accent(module), modifier = Modifier.size(26.dp))
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(4.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        onClickLabel = pinLabel,
                        role = Role.Button,
                        onClick = {
                            haptics.tap()
                            onPinToggle()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = pinLabel,
                    tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, style = MaterialTheme.typography.titleMedium)
        Text(
            module.tagline,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 2,
            maxLines = 2,
        )
    }
}
