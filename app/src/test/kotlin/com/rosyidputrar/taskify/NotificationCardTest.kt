package com.rosyidputrar.taskify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.backup.BackupNotifier
import com.rosyidputrar.taskify.core.data.CardAction
import com.rosyidputrar.taskify.core.data.CardKind
import com.rosyidputrar.taskify.core.data.CardTimer
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.data.HyperIsland
import com.rosyidputrar.taskify.core.data.NotificationCard
import com.rosyidputrar.taskify.core.data.NotificationCards
import com.rosyidputrar.taskify.core.device.DraftAlerts
import com.rosyidputrar.taskify.core.reminders.ContextNotifier
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import com.rosyidputrar.taskify.core.reminders.ReminderPrefs
import com.rosyidputrar.taskify.digest.DigestNotifier
import com.rosyidputrar.taskify.ui.settings.NotificationSample
import com.rosyidputrar.taskify.ui.settings.NotificationSamples
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.rosyidputrar.taskify.core.data.R as CardR

/** Kartu notifikasi untuk semua jenis, di HP Xiaomi (island) maupun HP lain. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
class NotificationCardTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val now = 1_766_640_000_000L // 25 Desember 2025, 12.20 WIB
    private lateinit var prefs: ReminderPrefs
    private lateinit var samples: NotificationSamples

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("taskify_device", 0).edit().clear().commit()
        prefs = ReminderPrefs(DevicePrefs(app)).apply { hideContent = false }
        samples = NotificationSamples(ReminderNotifier(app, prefs), ContextNotifier(app, prefs), DigestNotifier(app, prefs), DraftAlerts(app) { prefs.hideContent }, BackupNotifier(app))
    }
    @After fun tearDown() { HyperIsland.forced = null }

    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())
    private fun RemoteViews.draw(name: String? = null, w: Int = 372): View {
        val d = app.resources.displayMetrics.density
        val host = FrameLayout(app)
        host.addView(apply(app, host))
        val (pw, ph) = (w * d).roundToInt() to (172 * d).roundToInt()
        repeat(2) { host.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY)); host.layout(0, 0, pw, ph) }
        if (name != null) File("build/outputs/cards").apply { mkdirs() }.resolve("$name.png").outputStream().use { out -> Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }.compress(Bitmap.CompressFormat.PNG, 100, out) }
        return host
    }
    private fun RemoteViews.words() = draw().all().filter { it.visibility == View.VISIBLE && it is TextView }.joinToString("|") { (it as TextView).text }
    private fun Notification.island() = extras.getParcelable("miui.focus.rv.island.expand", RemoteViews::class.java)

    @Test fun drawsEveryKind() {
        val tap = PendingIntent.getActivity(app, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        fun act(vararg l: String) = l.mapIndexed { i, t -> CardAction(t, listOf(CardR.drawable.ic_card_pause, CardR.drawable.ic_card_next, CardR.drawable.ic_card_add)[i], tap) }
        val timer = CardTimer(now + 18 * 60_000 + 24_000, 25 * 60_000, paused = false)
        val cards = CardKind.entries.associateWith { kind ->
            when (kind) {
                CardKind.Focus -> NotificationCard(kind, "Tulis laporan", "Putaran 2 · selesai 14.30", timer = timer, actions = act("Jeda", "Lewati", "5 mnt"))
                CardKind.Rest -> NotificationCard(kind, "Istirahat", "Selesai 14.35", timer = timer.copy(endsAt = now + 276_000, totalMs = 300_000), actions = act("Jeda", "Lewati"))
                CardKind.Upload -> NotificationCard(kind, "Mengunggah foto-liburan.zip", "Tetap berjalan walau Taskify ditutup", big = "64%", percent = 64, actions = act("Batalkan"))
                CardKind.Money -> NotificationCard(kind, "Tagihan listrik", "Jatuh tempo hari ini", big = "Rp 350.000", actions = act("Catat", "Lewati"))
                CardKind.Budget -> NotificationCard(kind, "Anggaran Makan sudah 86%", "Terpakai Rp 860.000 dari Rp 1.000.000 · sisa Rp 140.000.", percent = 86, actions = act("Buka Keuangan"))
                CardKind.Habit -> NotificationCard(kind, "Kebiasaan hari ini", "Minum air: 0 dari 1 kali\nBaca: 10 dari 30 menit\nJalan pagi: 0 dari 1 kali", actions = act("Minum air putih", "Baca buku", "Jalan pagi"))
                else -> NotificationCard(kind, "Judul yang cukup panjang untuk dua baris penuh di kartu", "Baris satu\nBaris dua\nBaris tiga", actions = act("Buka"))
            }
        }
        for ((kind, card) in cards) {
            val view = NotificationCards.view(app, card, now, withActions = true)
            val root = view.draw("${kind.name}")
            // Tombol terakhir tidak terpotong tepi kartu
            root.all().filter { it.isShown && it is TextView && it.text.isNotEmpty() }.forEach { v ->
                val at = IntArray(2); v.getLocationInWindow(at)
                assertTrue(v.height > 0 && v.width > 0, "$kind: ${(v as TextView).text}")
            }
            assertTrue(HyperIsland.json(card, now).toString().length < 3_000)
        }
        NotificationCards.view(app, cards.getValue(CardKind.Focus).copy(text = "Dijeda", timer = timer.copy(paused = true)), now, true).draw("Focus_paused")
        NotificationCards.view(app, cards.getValue(CardKind.Focus).copy(timer = timer.copy(endsAt = now + 40_000)), now, true).draw("Focus_end")
        NotificationCards.view(app, cards.getValue(CardKind.Habit), now, false).draw("Habit_noactions", w = 310)
        NotificationCards.view(app, cards.getValue(CardKind.Focus), now, true).draw("Focus_narrow", w = 310)
    }

    @Test fun everyNotificationReachesTheIsland() {
        HyperIsland.forced = true
        for (sample in NotificationSample.entries) {
            nm.cancelAll()
            samples.show(sample, now)
            val n = shadowOf(nm).allNotifications.single()
            // Dua hal yang terbukti membuat island tidak tampil
            assertNull(n.group, "$sample bergrup"); assertNull(n.extras.getString("android.template"), "$sample bergaya")
            assertNotNull(n.extras.getString(HyperIsland.PARAM), "$sample")
            val view = assertNotNull(n.island(), "$sample")
            assertTrue(view.draw("sample_$sample").all().any { it.hasOnClickListeners() }, "$sample tanpa tombol")
            assertNotNull(n.contentIntent, "$sample"); assertFalse(n.extras.getString("android.title").isNullOrBlank(), "$sample")
        }
    }

    @Test fun otherPhonesGetTheCardWithSystemButtons() {
        for (sample in NotificationSample.entries) {
            nm.cancelAll()
            samples.show(sample, now)
            val n = shadowOf(nm).allNotifications.single()
            assertNull(n.extras.getString(HyperIsland.PARAM)); assertNotNull(n.bigContentView, "$sample")
            assertTrue(n.bigContentView.draw().all().none { it.hasOnClickListeners() }, "$sample: tombol ganda")
        }
    }

    @Test fun hiddenContentStaysOffTheCard() {
        fun shown(sample: NotificationSample): String { nm.cancelAll(); samples.show(sample, now); val n = shadowOf(nm).allNotifications.single(); return n.island()!!.words() + n.extras.getString(HyperIsland.PARAM) + n.extras.getCharSequence("android.title") + n.extras.getCharSequence("android.text") }
        HyperIsland.forced = true
        val private = Regex("Contoh|350|860|52\\.000|86%")
        val personal = NotificationSample.entries - NotificationSample.Backup
        for (s in personal - setOf(NotificationSample.Weekly, NotificationSample.Journal)) assertTrue(private in shown(s), "$s")
        prefs.hideContent = true
        for (s in personal) assertFalse(private in shown(s), "$s: ${shown(s)}")
        // Setelan sistem "sembunyikan isi di layar kunci" berlaku sama
        prefs.hideContent = false
        android.provider.Settings.Secure.putInt(app.contentResolver, "lock_screen_allow_private_notifications", 0)
        for (s in personal) assertFalse(private in shown(s), "$s")
        android.provider.Settings.Secure.putInt(app.contentResolver, "lock_screen_allow_private_notifications", 1)
    }

    @Test fun limitSaysWhichHabitUnlessHidden() {
        HyperIsland.forced = true
        val habit = com.rosyidputrar.taskify.core.domain.habits.Habit("s", "TikTok", com.rosyidputrar.taskify.core.domain.habits.HabitMetric.Social, com.rosyidputrar.taskify.core.domain.habits.HabitGoal.AtMost, 60, createdDay = "2026-12-01")
        val alerts = com.rosyidputrar.taskify.habits.HabitNotifier(app, com.rosyidputrar.taskify.core.reminders.ContextReminderPrefs(DevicePrefs(app)).apply { setOn(com.rosyidputrar.taskify.core.reminders.NotificationKind.Quiet, false) }) { prefs.hideContent }
        fun words(name: String, post: () -> Boolean): String { nm.cancelAll(); assertTrue(post()); return shadowOf(nm).allNotifications.single().island()!!.also { it.draw(name) }.words() }
        val over = words("Limit_over") { alerts.exceeded(habit, 75) }
        assertTrue("TikTok" in over && "1 j 15 m" in over && "Batasnya 1 j" in over, over)
        val near = words("Limit_near") { alerts.near(habit, 50) }
        assertTrue("10 m" in near, near)
        prefs.hideContent = true
        val hidden = words("Limit_hidden") { alerts.exceeded(habit, 75) }
        assertTrue("disembunyikan" in hidden && "TikTok" !in hidden && "15 m" !in hidden, hidden)
    }

    /** Kanal senyap tidak boleh menutupi layar, dan "Jangan Ganggu" dihormati seperti notifikasi biasa. */
    @Test fun islandOnlyOpensWhenItShould() {
        HyperIsland.forced = true
        fun opens(sample: NotificationSample): Boolean { nm.cancelAll(); samples.show(sample, now); val j = shadowOf(nm).allNotifications.single().extras.getString(HyperIsland.PARAM)!!; return "\"enableFloat\":true" in j && "\"islandFirstFloat\":true" in j }
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        assertTrue(opens(NotificationSample.Task)); assertTrue(opens(NotificationSample.Bill)); assertFalse(opens(NotificationSample.Journal))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        for (s in NotificationSample.entries) assertFalse(opens(s), "$s")
        assertTrue(HyperIsland.opens(app, NotificationCard(CardKind.Rest, "x", attention = com.rosyidputrar.taskify.core.data.CardAttention.Always)))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @Test fun lateBillsSaySo() {
        HyperIsland.forced = true
        fun bill(due: String): String { nm.cancelAll(); ContextNotifier(app, prefs).bill(com.rosyidputrar.taskify.core.domain.finance.Recurring("r", com.rosyidputrar.taskify.core.domain.finance.TxKind.Expense, 350_000, "", null, null, "Listrik", null, "", "2026-01-01", null, due, false, true), "2026-12-26"); return shadowOf(nm).allNotifications.single().island()!!.words() }
        assertTrue("Terlambat, jatuh tempo Min, 20 Des" in bill("2026-12-20"), bill("2026-12-20"))
        assertTrue("Terlambat, jatuh tempo kemarin" in bill("2026-12-25"), bill("2026-12-25"))
        assertTrue("Jatuh tempo Senin" in bill("2026-12-28"), bill("2026-12-28"))
        assertTrue("Jatuh tempo hari ini" in bill("2026-12-26"))
    }

    /** Kartu tersembunyi tetap menjelaskan dirinya, bukan tampak kosong. */
    @Test fun hiddenCardsExplainThemselves() {
        HyperIsland.forced = true
        prefs.hideContent = true
        for (s in listOf(NotificationSample.Task, NotificationSample.Bill, NotificationSample.Budget, NotificationSample.Journal)) {
            nm.cancelAll(); samples.show(s, now)
            assertTrue("Isi disembunyikan" in shadowOf(nm).allNotifications.single().island()!!.words(), "$s")
        }
    }

    @Test fun alertsLeaveTheIslandButOngoingOnesStay() {
        fun json(ongoing: Boolean) = HyperIsland.json(NotificationCard(CardKind.Task, "x", ongoing = ongoing), now).toString()
        assertTrue("\"islandTimeout\":60" in json(false)); assertTrue("\"enableFloat\":true" in json(false))
        assertTrue("\"islandTimeout\":43200" in json(true)); assertTrue("\"enableFloat\":false" in json(true))
        assertEquals("#F0BE7A", Regex("highlightColor\":\"([^\"]+)").find(HyperIsland.json(NotificationCard(CardKind.Habit, "x"), now).toString())!!.groupValues[1])
    }
}
