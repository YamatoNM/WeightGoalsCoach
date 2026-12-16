package com.polar.pulsecoach.sessions

import com.polar.pulsecoach.account.HeartRateZones
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.device.RecordedSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class SessionStatsTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val min = 60_000L
    private fun at(date: String, hh: Int, mm: Int, ss: Int = 0) =
        LocalDate.parse(date).atTime(hh, mm, ss).atZone(utc).toInstant().toEpochMilli()

    private fun workout(id: Long, start: Long, minutes: Int?, activity: Activity? = Activity.RUN) = Workout(
        RecordedSession(id, "B5E4A12F", start, minutes?.let { start + it * min }, 0, null, null),
        activity?.let { WorkoutDetail(it) }
    )

    // Max HR 190 → Z1 95–113, Z2 114–132, Z3 133–151, Z4 152–170, Z5 171+.
    private val zones = HeartRateZones.fromMaxHr(190)

    @Test
    fun weekSummaryCountsOnlyThisWeeksSessions() {
        // Wednesday 16 Dec 2026; the week runs Mon 14 – Sun 20.
        val today = LocalDate.parse("2026-12-16")
        val now = at("2026-12-16", 18, 0)
        val workouts = listOf(
            workout(1, at("2026-12-13", 9, 0), 60), // last Sunday: not this week
            workout(2, at("2026-12-14", 7, 0), 40),
            workout(3, at("2026-12-15", 19, 30), 35, Activity.SWIM),
            workout(4, at("2026-12-16", 17, 45), null) // running for 15 min
        )
        val zoneMs = mapOf(
            1L to mapOf(2 to 50 * min),
            2L to mapOf(2 to 20 * min, 3 to 15 * min),
            3L to mapOf(2 to 30 * min)
        )
        val s = SessionStats.weekSummary(workouts, zoneMs, today, utc, now, goal = 4)
        assertEquals(3, s.sessions)
        assertEquals((40 + 35 + 15) * min, s.totalMs)
        assertEquals(50 * min, s.zoneMs[2])
        assertEquals(15 * min, s.zoneMs[3])
        assertEquals(0L, s.zoneMs[5])
        assertEquals(65 * min, s.zoneTotalMs)
        assertFalse(s.goalReached)
        assertEquals("3 of 4 sessions this week", SessionStats.weekText(s))
    }

    @Test
    fun weekTextWithAndWithoutGoal() {
        val empty = (1..5).associateWith { 0L }
        assertEquals("Goal reached: 4 of 4 sessions", SessionStats.weekText(WeekSummary(4, 4, 0, empty)))
        assertTrue(WeekSummary(5, 4, 0, empty).goalReached)
        assertEquals("1 session this week", SessionStats.weekText(WeekSummary(1, null, 0, empty)))
        assertEquals("0 sessions this week", SessionStats.weekText(WeekSummary(0, null, 0, empty)))
    }

    @Test
    fun zoneBreakdownOfOneSession() {
        // 10 min at 120 (Z2), 5 min at 160 (Z4), then a 5 min gap (sensor off), 5 min at 140 (Z3).
        val start = at("2026-12-16", 7, 0)
        val samples = (0 until 600).map { HrPoint(start + it * 1000L, 120) } +
            (600 until 900).map { HrPoint(start + it * 1000L, 160) } +
            (1200 until 1500).map { HrPoint(start + it * 1000L, 140) }
        val zoneMs = SessionStats.zoneTime(samples, zones)
        assertEquals(600_000L, zoneMs[2])
        assertEquals(299_000L, zoneMs[4]) // the last reading before the gap isn't counted
        assertEquals(299_000L, zoneMs[3])
        val shares = SessionStats.zoneBreakdown(zoneMs)
        assertEquals(listOf(1, 2, 3, 4, 5), shares.map { it.zone })
        assertEquals(1f, shares.sumOf { it.share.toDouble() }.toFloat(), 0.001f)
        assertEquals(600f / 1198f, shares[1].share, 0.001f)
        assertEquals(2, SessionStats.mainZone(zoneMs))
    }

    @Test
    fun zoneBreakdownWithoutZoneTime() {
        val shares = SessionStats.zoneBreakdown(emptyMap())
        assertEquals(5, shares.size)
        assertTrue(shares.all { it.ms == 0L && it.share == 0f })
        assertNull(SessionStats.mainZone(emptyMap()))
        // Without max HR in the profile there are no zones.
        assertTrue(SessionStats.zoneTime(listOf(HrPoint(0, 120), HrPoint(1000, 120)), emptyList()).values.all { it == 0L })
    }

    @Test
    fun mainZoneTieGoesToHigherZone() {
        assertEquals(4, SessionStats.mainZone(mapOf(2 to 5 * min, 4 to 5 * min, 1 to min)))
    }

    @Test
    fun summaryText() {
        val start = at("2026-12-16", 7, 10)
        val w = workout(7, start, 42).let { it.copy(session = it.session.copy(endedAt = start + 42 * min + 10_000)) }
        val samples = (0 until 120).map { HrPoint(start + it * 1000L, if (it < 60) 140 else 150) }
        val zoneMs = SessionStats.zoneTime(samples, zones)
        assertEquals("Run · 42:10 · avg 145 bpm, max 150 · mostly Zone 3", SessionStats.summaryText(w, samples, zoneMs))

        val noHr = workout(8, start, 5, activity = null)
        assertEquals("Session · 5:00 · no heart rate recorded", SessionStats.summaryText(noHr, emptyList(), emptyMap()))
    }

    @Test
    fun durationFormats() {
        assertEquals("0:00", SessionStats.clock(0))
        assertEquals("4:05", SessionStats.clock(245_000))
        assertEquals("1:52:00", SessionStats.clock(112 * min))
        assertEquals("38m", SessionStats.total(38 * min + 59_000))
        assertEquals("4h 07m", SessionStats.total(247 * min))
        assertEquals("12 min", SessionStats.minutes(12 * min + 20_000))
    }

    @Test
    fun filterByActivity() {
        val list = listOf(workout(1, 0, 10, Activity.RUN), workout(2, 0, 10, Activity.SWIM), workout(3, 0, 10, null))
        assertEquals(3, SessionStats.filter(list, null).size)
        assertEquals(listOf(2L), SessionStats.filter(list, Activity.SWIM).map { it.id })
    }

    @Test
    fun chartSegmentsSplitAtGapsAndLimitPoints() {
        val start = at("2026-12-16", 7, 0)
        val samples = (0 until 1200).map { HrPoint(start + it * 1000L, 120) } +
            (0 until 600).map { HrPoint(start + 30 * min + it * 1000L, 150) } +
            listOf(HrPoint(start + 5000, 0)) // noise is dropped
        val segments = SessionStats.chartSegments(samples, maxPoints = 60)
        assertEquals(2, segments.size)
        assertTrue(segments.sumOf { it.size } <= 61)
        assertTrue(segments[0].all { it.bpm == 120 })
        assertTrue(segments[1].all { it.bpm == 150 })
        assertTrue(SessionStats.chartSegments(emptyList()).isEmpty())
    }
}
