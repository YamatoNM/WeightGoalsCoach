package com.polar.pulsecoach.goals

import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.body.BodyData
import com.polar.pulsecoach.device.HrPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class GoalDeviceMetricsTest {
    private val utc = ZoneOffset.UTC
    private fun at(date: String, hh: Int, mm: Int) = LocalDate.parse(date).atTime(hh, mm).atZone(utc).toInstant().toEpochMilli()
    private val body = BodyData(UserProfile("a@b.c", "A", age = 30), emptyList(), emptyList(), emptyList()) // max HR 187
    private val now = at("2026-12-16", 20, 0) // Wednesday

    @Test
    fun deviceMetricsStayNullWithoutDeviceData() {
        val m = GoalRepository.metricsOf(body, DeviceHistory(emptyList(), emptyList(), hasData = false), now, utc)
        assertNull(m.restingHr)
        assertNull(m.sessionsThisWeek)
        assertNull(m.zoneMinutesThisWeek)
        assertNull(GoalRepository.metricsOf(body).sessionsThisWeek)
    }

    @Test
    fun deviceMetricsFromSamplesAndSessions() {
        // Morning rest at 54 bpm for 10 min (30 s averages), a 20 min Zone 2 run on Monday
        // (Z2 = 112–130 at max HR 187), and a run last Sunday that belongs to the previous week.
        val rest = (0 until 20).map { HrPoint(at("2026-12-16", 6, 0) + it * 30_000L, 54) }
        val run = (0..1200).map { HrPoint(at("2026-12-14", 18, 0) + it * 1_000L, 120) }
        val lastWeek = (0..600).map { HrPoint(at("2026-12-13", 18, 0) + it * 1_000L, 120) }
        val history = DeviceHistory(
            samples = lastWeek + run + rest,
            sessionStarts = listOf(at("2026-12-13", 18, 0), at("2026-12-14", 18, 0)),
            hasData = true
        )
        val m = GoalRepository.metricsOf(body, history, now, utc)
        assertEquals(54f, m.restingHr!!, 0.01f)
        assertEquals(1, m.sessionsThisWeek)
        assertEquals(20f, m.zoneMinutesThisWeek!![2]!!, 0.01f)
        assertEquals(0f, m.zoneMinutesThisWeek!![3]!!, 0f)

        val goal = Goal(1, GoalType.ZONE_MINUTES_PER_WEEK, 60f, zone = 2, createdAt = 0)
        assertEquals(1f / 3, GoalMath.evaluate(goal, m).progress, 0.001f)
    }
}
