package com.polar.pulsecoach.device

import com.polar.pulsecoach.account.HeartRateZones
import com.polar.sdk.api.errors.PolarDeviceDisconnected
import com.polar.sdk.api.errors.PolarServiceNotAvailable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class HeartStatsTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private fun at(date: String, hh: Int, mm: Int, ss: Int = 0) =
        LocalDate.parse(date).atTime(hh, mm, ss).atZone(utc).toInstant().toEpochMilli()

    /** One reading every [stepS] seconds for [minutes] minutes from [start]. */
    private fun steady(start: Long, minutes: Int, bpm: (Int) -> Int, stepS: Int = 30) =
        (0 until minutes * 60 / stepS).map { HrPoint(start + it * stepS * 1000L, bpm(it)) }

    @Test
    fun restingHrIsLowestStableFiveMinuteAverage() {
        val day = "2026-12-14"
        val samples = steady(at(day, 7, 0), 20, { 70 }) +
            steady(at(day, 13, 0), 10, { if (it % 2 == 0) 55 else 57 }) + // stable, avg 56
            steady(at(day, 18, 0), 10, { 80 })
        assertEquals(56f, HeartStats.restingHr(samples)!!, 0.01f)
    }

    @Test
    fun restingHrIgnoresUnstableShortAndGappyStretches() {
        val day = "2026-12-14"
        // A brief 45 bpm dip (2 min) is too short; a jumpy 50/70 stretch is not stable.
        val samples = steady(at(day, 8, 0), 2, { 45 }) +
            steady(at(day, 9, 0), 10, { if (it % 2 == 0) 50 else 70 }) +
            steady(at(day, 10, 0), 10, { 62 })
        assertEquals(62f, HeartStats.restingHr(samples)!!, 0.01f)

        // Readings 2 minutes apart leave gaps, so nothing qualifies.
        val gappy = steady(at(day, 11, 0), 30, { 50 }, stepS = 120)
        assertNull(HeartStats.restingHr(gappy))
        assertNull(HeartStats.restingHr(emptyList()))
        // Zero bpm (no skin contact) is never "resting".
        assertNull(HeartStats.restingHr(steady(at(day, 12, 0), 10, { 0 })))
    }

    @Test
    fun latestRestingHrFallsBackToEarlierDays() {
        val samples = steady(at("2026-12-12", 6, 0), 10, { 58 })
        assertEquals(58f, HeartStats.latestRestingHr(samples, LocalDate.parse("2026-12-14"), utc)!!, 0.01f)
        assertNull(HeartStats.latestRestingHr(samples, LocalDate.parse("2026-12-30"), utc))
        assertNull(HeartStats.restingHrOfDay(samples, LocalDate.parse("2026-12-14"), utc))
    }

    @Test
    fun timeInZonesCountsTimeUntilNextReadingButNotGaps() {
        val zones = HeartRateZones.fromMaxHr(190) // Z1 95–113, Z2 114–132, Z3 133–151, Z4 152–170, Z5 171+
        val t0 = at("2026-12-14", 18, 0)
        val samples = listOf(
            HrPoint(t0, 120),               // Z2 for 60 s
            HrPoint(t0 + 60_000, 140),      // Z3 for 30 s
            HrPoint(t0 + 90_000, 175),      // Z5, then a 10 min gap: sensor off, not counted
            HrPoint(t0 + 690_000, 80),      // below Z1: not counted
            HrPoint(t0 + 720_000, 100)      // last reading: no duration
        )
        val ms = HeartStats.timeInZones(samples, zones)
        assertEquals(mapOf(1 to 0L, 2 to 60_000L, 3 to 30_000L, 4 to 0L, 5 to 0L), ms)
        assertEquals(1f, HeartStats.minutesInZones(samples, zones)[2]!!, 0f)
        assertEquals((1..5).associateWith { 0L }, HeartStats.timeInZones(samples, emptyList()))
    }

    @Test
    fun sessionsThisWeekRunMondayToSunday() {
        val sessions = listOf(
            at("2026-12-13", 20, 0), // Sunday of the previous week
            at("2026-12-14", 0, 0),  // Monday 00:00
            at("2026-12-16", 18, 0),
            at("2026-12-20", 23, 59), // Sunday
            at("2026-12-21", 0, 0)   // next Monday
        )
        assertEquals(3, HeartStats.sessionsInWeek(sessions, LocalDate.parse("2026-12-16"), utc))
        assertEquals(3, HeartStats.sessionsInWeek(sessions, LocalDate.parse("2026-12-20"), utc))
        assertEquals(1, HeartStats.sessionsInWeek(sessions, LocalDate.parse("2026-12-21"), utc))
    }

    @Test
    fun weekBoundsFollowTheLocalZone() {
        val helsinki = ZoneId.of("Europe/Helsinki")
        val week = HeartStats.weekBounds(LocalDate.parse("2026-12-16"), helsinki)
        assertEquals(LocalDate.parse("2026-12-14").atStartOfDay(helsinki).toInstant().toEpochMilli(), week.first)
        assertEquals(7 * HeartStats.DAY_MS - 1, week.last - week.first)
    }

    @Test
    fun rmssdFromCleanPpi() {
        // Successive differences 20, -20, 20 → RMSSD 20.
        val ppi = listOf(800, 820, 800, 820).mapIndexed { i, v -> PpiPoint(i * 1000L, v) }
        assertEquals(20.0, HeartStats.rmssd(ppi)!!, 1e-9)
    }

    @Test
    fun rmssdSkipsFlaggedIntervalsAndArtefacts() {
        val ppi = listOf(
            PpiPoint(0, 800),
            PpiPoint(1, 810),                         // +10
            PpiPoint(2, 400, blocker = true),         // dropped; no pair across it
            PpiPoint(3, 820),
            PpiPoint(4, 830),                         // +10
            PpiPoint(5, 1200),                        // jump > 20 %: artefact, not counted
            PpiPoint(6, 1190, errorEstimateMs = 60),  // error too high: dropped
            PpiPoint(7, 1180),
            PpiPoint(8, 1170)                         // -10
        )
        assertEquals(10.0, HeartStats.rmssd(ppi)!!, 1e-9)
        assertNull(HeartStats.rmssd(listOf(PpiPoint(0, 800), PpiPoint(1, 810))))
    }

    @Test
    fun bpmFromPpiPrefersSensorHrElseInterval() {
        assertEquals(72, HeartStats.bpmOf(PpiPoint(0, 959, hr = 72)))
        assertEquals(63, HeartStats.bpmOf(PpiPoint(0, 959)))      // 60000 / 959 = 62.6
        assertNull(HeartStats.bpmOf(PpiPoint(0, 959, blocker = true)))
        assertNull(HeartStats.bpmOf(PpiPoint(0, 959, errorEstimateMs = 60)))
        assertNull(HeartStats.bpmOf(PpiPoint(0, 100)))
    }

    @Test
    fun summaryAndAverager() {
        assertEquals(120 to 150, HeartStats.summary(listOf(HrPoint(0, 100), HrPoint(1, 110), HrPoint(2, 150), HrPoint(3, 0))))
        assertEquals(null to null, HeartStats.summary(emptyList()))

        val avg = HrAverager(30_000)
        assertNull(avg.add(1_000, 60))
        assertNull(avg.add(2_000, 0)) // ignored
        assertNull(avg.add(29_000, 63))
        assertEquals(HrPoint(29_000, 62), avg.add(31_000, 90)) // 61.5 rounds to 62
        assertEquals(HrPoint(31_000, 90), avg.flush())
        assertNull(avg.flush())
    }

    @Test
    fun sdkErrorsMapToUserMessages() {
        assertEquals(VerityError.NOT_READY, VerityError.of(PolarServiceNotAvailable()))
        assertEquals(VerityError.DISCONNECTED, VerityError.of(PolarDeviceDisconnected()))
        assertEquals(VerityError.PERMISSION_DENIED, VerityError.of(SecurityException("no")))
        assertEquals(VerityError.TIMEOUT, VerityError.of(VerityException(VerityError.TIMEOUT)))
        assertEquals(VerityError.INTERNAL, VerityError.of(IllegalStateException()))
    }
}
