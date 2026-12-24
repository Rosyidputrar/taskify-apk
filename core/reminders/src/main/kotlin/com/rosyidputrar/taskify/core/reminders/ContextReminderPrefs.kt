package com.rosyidputrar.taskify.core.reminders

import androidx.core.content.edit
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.domain.reminders.QuietHours
import java.time.LocalTime
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Jenis notifikasi yang bisa dimatikan sendiri-sendiri (per perangkat). [key] tersimpan: jangan diganti. */
enum class NotificationKind(internal val key: String, internal val default: Boolean = true) {
    Bills("ctx_bills"), Budgets("ctx_budgets"), Journal("ctx_journal"),
    Morning("ctx_morning"), Evening("ctx_evening"), Weekly("ctx_weekly"),
    LimitNear("ctx_limit_near"), LimitOver("ctx_limit_over"),
    Quiet("ctx_quiet", default = false), Agents("ctx_agents", default = false),
}

/** Jam yang bisa diatur (WIB, "HH:mm"). */
enum class NotificationTime(internal val key: String, internal val default: String) {
    Journal("ctx_journal_time", "20:00"), Morning("ctx_morning_time", "07:00"), Evening("ctx_evening_time", "20:30"),
    Weekly("ctx_weekly_time", "07:30"), QuietFrom("ctx_quiet_from", "22:00"), QuietTo("ctx_quiet_to", "06:00"),
    Agents("ctx_agents_time", "21:00"),
}

/** Saklar pengingat kontekstual (per perangkat) + catatan apa yang sudah diberitahukan. */
class ContextReminderPrefs(devicePrefs: DevicePrefs) {
    private val prefs = devicePrefs.prefs

    fun isOn(kind: NotificationKind): Boolean = prefs.getBoolean(kind.key, kind.default)
    fun setOn(kind: NotificationKind, on: Boolean) = prefs.edit { putBoolean(kind.key, on) }

    /** Nilai rusak kembali ke bawaan supaya penjadwalan tidak pernah gagal. */
    fun time(which: NotificationTime): String =
        prefs.getString(which.key, null)?.takeIf { runCatching { LocalTime.parse(it) }.isSuccess } ?: which.default
    fun setTime(which: NotificationTime, value: String) = prefs.edit { putString(which.key, value) }

    /** null = jam tenang dimatikan. */
    val quiet: QuietHours?
        get() = if (isOn(NotificationKind.Quiet)) QuietHours(time(NotificationTime.QuietFrom), time(NotificationTime.QuietTo)) else null

    /** Tagihan berulang (manual) yang jatuh tempo, dengan tombol Catat / Lewati. */
    var bills: Boolean by toggle(NotificationKind.Bills)

    /** Anggaran mencapai batas peringatan / terlampaui. */
    var budgets: Boolean by toggle(NotificationKind.Budgets)

    /** Ingatkan menulis jurnal bila streak akan putus. */
    var journal: Boolean by toggle(NotificationKind.Journal)

    /** Jam pengingat jurnal (WIB, "HH:mm"). */
    var journalTime: String
        get() = time(NotificationTime.Journal)
        set(value) = setTime(NotificationTime.Journal, value)

    private fun toggle(kind: NotificationKind) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = isOn(kind)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) = setOn(kind, value)
    }

    /** Kunci kejadian yang sudah diberitahukan (tagihan per tanggal, anggaran per bulan & level). */
    var notified: Set<String>
        get() = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
        set(value) = prefs.edit { putStringSet(KEY_NOTIFIED, value) }

    /** Keluar akun: lupakan riwayat pemberitahuan akun lama (saklar tetap milik perangkat). */
    fun forgetHistory() = prefs.edit { remove(KEY_NOTIFIED) }

    /**
     * Baca-ubah-tulis [notified] secara atomik. Worker periodik 6 jam dan one-time
     * "context-check-now" bisa berjalan bersamaan: tanpa kunci ini kunci yang ditulis satu
     * worker bisa ditimpa hasil baca basi worker lain. Mengembalikan nilai sesudah transform.
     */
    fun updateNotified(transform: (Set<String>) -> Set<String>): Set<String> = synchronized(NOTIFIED_LOCK) {
        transform(notified).also { notified = it }
    }

    private companion object {
        const val KEY_NOTIFIED = "ctx_notified"
        /** Kunci proses: semua instance ContextReminderPrefs berbagi satu SharedPreferences. */
        private val NOTIFIED_LOCK = Any()
    }
}
