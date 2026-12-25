package com.rosyidputrar.taskify.backup

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.core.ai.SecretBox
import com.rosyidputrar.taskify.core.backup.BackupAlerts
import com.rosyidputrar.taskify.core.backup.BackupProblem
import com.rosyidputrar.taskify.core.backup.BackupSource
import com.rosyidputrar.taskify.core.backup.KeyBox
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.data.TaskifyDatabase
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.reminders.R
import com.rosyidputrar.taskify.core.store.cross.ExportRepository
import com.rosyidputrar.taskify.widget.ModuleShortcuts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.OutputStream

/** Database lokal sebagai sumber backup. */
class LocalBackupSource(
    private val database: TaskifyDatabase,
    private val prefs: DevicePrefs,
    private val exporter: ExportRepository,
    private val appVersion: String,
) : BackupSource {
    override val owner: String? get() = prefs.dbOwner

    /** Beri waktu sinkron menyusul (perubahan dari laptop), tetapi offline sebentar tidak menggagalkan backup. */
    override suspend fun ready(): Boolean {
        withTimeoutOrNull(FRESH_WAIT_MS) { database.syncStatus.first { it.connected && !it.downloading && it.hasSynced == true } }
        return database.syncStatus.first().hasSynced == true
    }

    override suspend fun write(out: OutputStream, owner: String) = exporter.write(out, owner, appVersion)

    private companion object { const val FRESH_WAIT_MS = 45_000L }
}

/** Sandi backup dibungkus kunci Android Keystore tersendiri. */
class BackupKeyBox(private val box: SecretBox) : KeyBox {
    override fun seal(plain: ByteArray) = box.seal(plain)
    override fun open(sealed: String) = box.open(sealed)
    override fun destroy() = box.destroy()
}

/** Notifikasi bila backup otomatis macet dan butuh tindakan. */
class BackupNotifier(private val context: Context) : BackupAlerts {
    @SuppressLint("MissingPermission") // dijaga areNotificationsEnabled (mencakup izin Android 13+)
    override fun needsAttention(problem: BackupProblem) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Backup Google Drive", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Backup otomatis berhenti dan butuh tindakan"
            },
        )
        val open = Intent(context, MainActivity::class.java).setAction(ModuleShortcuts.ACTION_OPEN_MODULE)
            .setData(Uri.parse("taskify://module/${TaskifyModule.Settings.name}"))
            .putExtra(ModuleShortcuts.EXTRA_MODULE, TaskifyModule.Settings.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle("Backup otomatis berhenti")
            .setContentText(problem.message)
            .setAutoCancel(true)
            .setContentIntent(tap)
        val card = com.rosyidputrar.taskify.core.data.NotificationCard(
            com.rosyidputrar.taskify.core.data.CardKind.Backup, "Backup otomatis berhenti", problem.message, pill = "Backup",
            actions = listOf(com.rosyidputrar.taskify.core.data.CardAction("Periksa", com.rosyidputrar.taskify.core.data.R.drawable.ic_card_open, tap)),
        )
        val n = com.rosyidputrar.taskify.core.data.NotificationCards.build(context, builder, card)
        NotificationManagerCompat.from(context).notify(ID, n)
    }

    override fun clear() = NotificationManagerCompat.from(context).cancel(ID)

    companion object {
        const val CHANNEL = "backup"
        const val ID = 41_010
    }
}
