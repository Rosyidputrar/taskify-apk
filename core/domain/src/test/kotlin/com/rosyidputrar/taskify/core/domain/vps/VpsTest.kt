package com.rosyidputrar.taskify.core.domain.vps

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Semua aturan VPS yang murni: kesehatan host, format angka, ambang alarm + histeresis,
 * cooldown, dan penggabungan deret. Diuji tanpa perangkat karena inilah yang paling mahal
 * kalau salah: alarm palsu bikin modul dimatikan, angka salah bikin keputusan salah.
 */
class VpsTest {
    private val now: Instant = Instant.parse("2026-12-10T07:02:00Z")

    private fun host(
        intervalS: Int = 60,
        lastSeenAt: Instant? = now,
        alerts: VpsAlertConfig = VpsAlertConfig(),
        disks: List<VpsDisk> = emptyList(),
    ) = VpsHost(
        id = "h1",
        name = "vps-jakarta",
        intervalS = intervalS,
        lastSeenAt = lastSeenAt,
        alerts = alerts,
        disks = disks,
    )

    private fun sample(
        secondsAgo: Long,
        cpu: Double? = null,
        mem: Pair<Long, Long>? = null,
        disk: Pair<Long, Long>? = null,
        mount: String? = null,
    ) = VpsSample(
        ts = now.minusSeconds(secondsAgo),
        cpuPct = cpu,
        memUsed = mem?.first,
        memTotal = mem?.second,
        diskMount = mount,
        diskUsed = disk?.first,
        diskTotal = disk?.second,
    )

    // ------------------------------------------------------------------ kesehatan

    @Test fun healthFollowsOneAndAHalfInterval() {
        assertEquals(VpsHealth.Online, VpsHealthRule.of(host(), now))
        assertEquals(VpsHealth.Online, VpsHealthRule.of(host(lastSeenAt = now.minusSeconds(90)), now))
        assertEquals(VpsHealth.Stale, VpsHealthRule.of(host(lastSeenAt = now.minusSeconds(91)), now))
        // 3× interval = 180 detik, TAPI batas bawah 5 menit yang menang untuk interval 60 dtk.
        assertEquals(VpsHealth.Stale, VpsHealthRule.of(host(lastSeenAt = now.minusSeconds(180)), now))
        assertEquals(VpsHealth.Stale, VpsHealthRule.of(host(lastSeenAt = now.minusSeconds(300)), now))
        assertEquals(VpsHealth.Offline, VpsHealthRule.of(host(lastSeenAt = now.minusSeconds(301)), now))
    }

    @Test fun shortIntervalGetsFiveMinuteStaleFloor() {
        // Interval 30 detik: 3× = 90 detik, tapi satu sampel meleset bukan offline.
        assertEquals(VpsHealth.Stale, VpsHealthRule.of(host(30, now.minusSeconds(200)), now))
        assertEquals(VpsHealth.Stale, VpsHealthRule.of(host(30, now.minusSeconds(300)), now))
        assertEquals(VpsHealth.Offline, VpsHealthRule.of(host(30, now.minusSeconds(301)), now))
    }

    @Test fun hostsThatNeverReportedAreUnknown() {
        assertEquals(VpsHealth.Unknown, VpsHealthRule.of(host(lastSeenAt = null), now))
        assertNull(VpsHealthRule.ageSeconds(host(lastSeenAt = null), now))
    }

    @Test fun ageIsNeverNegativeWhenClockSkewed() {
        // Server bisa sedikit di depan perangkat; umur negatif akan tampil "belum pernah".
        assertEquals(0L, VpsHealthRule.ageSeconds(host(lastSeenAt = now.plusSeconds(30)), now))
    }

    // ------------------------------------------------------------------ format

    @Test fun percentUsesIndonesianCommaAndKeepsNullDistinct() {
        assertEquals("12,4 %", VpsFormat.percent(12.4))
        assertEquals("12 %", VpsFormat.percent(12.0))
        assertEquals("0 %", VpsFormat.percent(0.0))
        assertEquals("100 %", VpsFormat.percent(150.0)) // di-clamp
        assertEquals("—", VpsFormat.percent(null))
        assertEquals("—", VpsFormat.percent(Double.NaN))
    }

    @Test fun bytesAndRatesUseBinaryUnits() {
        assertEquals("1,8 GB", VpsFormat.bytes(1_934_000_000))
        assertEquals("512 B", VpsFormat.bytes(512))
        assertEquals("1,6 KB/dtk", VpsFormat.rate(1600))
        assertEquals("—", VpsFormat.bytes(null))
        assertEquals("—", VpsFormat.bytes(-1))
    }

    @Test fun durationsAndAgesReadNaturally() {
        assertEquals("12 hari", VpsFormat.duration(1_036_800))
        assertEquals("3 j 41 mnt", VpsFormat.duration(13_260))
        assertEquals("8 mnt", VpsFormat.duration(480))
        assertEquals("30 dtk", VpsFormat.duration(30))
        assertEquals("12 dtk lalu", VpsFormat.age(12))
        assertEquals("14 mnt lalu", VpsFormat.age(840))
        assertEquals("2 j lalu", VpsFormat.age(7_200))
        assertEquals("2 hr lalu", VpsFormat.age(172_800))
        assertEquals("belum pernah", VpsFormat.age(null))
    }

    @Test fun clockIsWib() {
        assertEquals("14.02", VpsFormat.clock(now))
        assertEquals("0,3", VpsFormat.decimal(0.34))
    }

    @Test fun ratiosAreNullWhenUnreadable() {
        assertNull(sample(0, mem = null).memoryRatio())
        assertNull(sample(0, mem = 10L to 0L).memoryRatio())
        assertEquals(50.0, sample(0, mem = 50L to 100L).memoryRatio())
        assertNull(sample(0, disk = null).diskRatio())
        val diskPct = sample(0, disk = 41_230_000_000L to 44_930_000_000L).diskRatio()!!
        assertEquals(91.76, Math.round(diskPct * 100) / 100.0)
        assertNull(host().worstDiskRatio())
        val worst = host(disks = listOf(VpsDisk("/var", 41_230_000L, 50_000_000L))).worstDiskRatio()!!
        assertEquals(82.46, Math.round(worst * 100) / 100.0)
    }

    // ------------------------------------------------------------------ rentang

    @Test fun rangesMatchDocumentedBuckets() {
        assertEquals(60, VpsRange.Hour.buckets)
        assertEquals(72, VpsRange.SixHours.buckets)
        assertEquals(96, VpsRange.Day.buckets)
        assertEquals(84, VpsRange.Week.buckets)
        val (from, to) = VpsRange.SixHours.window(now)
        assertEquals(now.minusSeconds(21_600), from)
        assertEquals(now, to)
    }

    // ------------------------------------------------------------------ alarm

    @Test fun cpuAlarmAveragesLastThreeSamples() {
        val h = host()
        val rising = listOf(sample(180, cpu = 95.0), sample(120, cpu = 96.0), sample(60, cpu = 97.0))
        val state = VpsAlerts.evaluate(h, rising, now)
        assertEquals(setOf(VpsAlertKind.Cpu), state.firing)
        assertEquals(1, state.raised.size)
        assertTrue(state.raised.single().message.contains("96 %"))
        assertTrue(state.raised.single().danger)

        // Satu lonjakan di antara dua sampel tenang tidak boleh memicu.
        val spike = listOf(sample(120, cpu = 99.0), sample(60, cpu = 10.0), sample(0, cpu = 12.0))
        assertTrue(VpsAlerts.evaluate(h, spike, now).firing.isEmpty())
    }

    @Test fun hysteresisKeepsAlarmOnUntilFivePointsBelow() {
        val h = host()
        // Sudah menyala; 87 % masih > 90 − 5 → tetap menyala, tapi bukan "baru".
        val still = VpsAlerts.evaluate(h, listOf(sample(0, cpu = 87.0)), now, setOf(VpsAlertKind.Cpu))
        assertEquals(setOf(VpsAlertKind.Cpu), still.firing)
        assertTrue(still.raised.isEmpty())

        // 84 % ≤ 85 → padam.
        val off = VpsAlerts.evaluate(h, listOf(sample(0, cpu = 84.0)), now, setOf(VpsAlertKind.Cpu))
        assertTrue(off.firing.isEmpty())

        // Belum menyala: 89 % belum mencapai ambang 90.
        assertTrue(VpsAlerts.evaluate(h, listOf(sample(0, cpu = 89.0)), now).firing.isEmpty())
        // Tepat 90 % menyala.
        assertEquals(
            setOf(VpsAlertKind.Cpu),
            VpsAlerts.evaluate(h, listOf(sample(0, cpu = 90.0)), now).firing,
        )
    }

    @Test fun memoryAndDiskUseLastSample() {
        val h = host()
        val mem = VpsAlerts.evaluate(h, listOf(sample(0, mem = 3_700_000_000L to 3_900_000_000L)), now)
        assertEquals(setOf(VpsAlertKind.Memory), mem.firing)
        assertFalse(mem.raised.single().danger) // 94,9 % belum "jauh" di atas ambang

        val disk = VpsAlerts.evaluate(
            h,
            listOf(sample(0, disk = 48_000_000L to 50_000_000L, mount = "/var")),
            now,
        )
        assertEquals(setOf(VpsAlertKind.Disk), disk.firing)
        assertTrue(disk.raised.single().danger) // ≥ 95 % → menembus jam tenang
        assertTrue(disk.raised.single().message.startsWith("/var "))
    }

    @Test fun diskFallsBackToWorstMountFromPayload() {
        val h = host(disks = listOf(VpsDisk("/var", 46_000_000L, 50_000_000L)))
        val state = VpsAlerts.evaluate(h, listOf(sample(0, cpu = 5.0)), now)
        assertEquals(setOf(VpsAlertKind.Disk), state.firing)
    }

    @Test fun offlineAlarmUsesConfiguredThreshold() {
        val h = host(lastSeenAt = now.minusSeconds(400))
        val warn = VpsAlerts.evaluate(h, emptyList(), now)
        assertEquals(setOf(VpsAlertKind.Offline), warn.firing)
        assertFalse(warn.raised.single().danger)

        val bad = VpsAlerts.evaluate(host(lastSeenAt = now.minusSeconds(700)), emptyList(), now)
        assertTrue(bad.raised.single().danger)

        // Baru saja mengirim: tidak ada alarm, dan tidak ada yang menyala.
        assertTrue(VpsAlerts.evaluate(host(lastSeenAt = now), emptyList(), now).firing.isEmpty())
    }

    @Test fun emptySeriesDoesNotCrashOrInventNumbers() {
        val state = VpsAlerts.evaluate(host(lastSeenAt = null), emptyList(), now)
        assertTrue(state.firing.isEmpty())
        assertTrue(state.raised.isEmpty())
    }

    // ------------------------------------------------------------------ cooldown

    @Test fun cooldownIsOnePerThirtyMinutes() {
        assertTrue(VpsCooldown.canNotify(null, now))
        assertFalse(VpsCooldown.canNotify(now.minusSeconds(29 * 60), now))
        assertTrue(VpsCooldown.canNotify(now.minusSeconds(30 * 60), now))

        val alerts = listOf(
            VpsAlert(VpsAlertKind.Cpu, 95.0, 90.0, true, "CPU"),
            VpsAlert(VpsAlertKind.Disk, 96.0, 90.0, true, "Disk"),
        )
        val due = VpsCooldown.due(alerts, mapOf(VpsAlertKind.Cpu to now.minusSeconds(60)), now)
        assertEquals(listOf(VpsAlertKind.Disk), due.map { it.kind })
    }

    // ------------------------------------------------------------------ deret

    @Test fun mergeDedupesSortsAndCaps() {
        val cache = listOf(sample(120, cpu = 10.0), sample(60, cpu = 20.0))
        // ts yang sama di data jaringan menang (nilai terbaru dari server).
        val live = listOf(sample(60, cpu = 25.0), sample(0, cpu = 30.0))
        val merged = VpsSeries.merge(cache, live)
        assertEquals(listOf(10.0, 25.0, 30.0), merged.map { it.cpuPct })
        assertTrue(merged.zipWithNext().all { (a, b) -> a.ts < b.ts })

        val many = (1..300).map { sample(it.toLong(), cpu = 1.0) }
        val capped = VpsSeries.merge(many, emptyList())
        assertEquals(VpsSeries.MAX_POINTS, capped.size)
        // Yang disimpan adalah titik TERBARU (secondsAgo terkecil), bukan yang terlama.
        assertEquals(1L, now.epochSecond - capped.last().ts.epochSecond)
    }
}
