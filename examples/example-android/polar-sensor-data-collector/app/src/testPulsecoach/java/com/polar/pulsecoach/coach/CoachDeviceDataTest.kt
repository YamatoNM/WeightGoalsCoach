package com.polar.pulsecoach.coach

import com.polar.pulsecoach.account.HeartRateZones
import com.polar.pulsecoach.coach.CoachAgent.Companion.withHeart
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.heart.HeartCharts
import com.polar.pulsecoach.heart.HeartSummary
import com.polar.pulsecoach.heart.HrvResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.time.ZoneOffset

/** Device data from stored HR, sessions and HRV checks reaches the Coach rules. */
class CoachDeviceDataTest {
    private val savedLocale = Locale.getDefault()

    // Coach numbers follow the phone's locale; pin it so expected texts use "70.5".
    @Before fun pinLocale() = Locale.setDefault(Locale.US)

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    private val utc = ZoneOffset.UTC
    private val today = CoachTestData.TODAY
    private val now = CoachTestData.NOW

    /** 30 min of calm HR at [bpm] from 3 am on the day [daysAgo] days back, one reading every 30 s. */
    private fun calmNight(daysAgo: Int, bpm: Int): List<HrPoint> {
        val start = HeartCharts.startOf(today.minusDays(daysAgo.toLong()), utc) + 3 * 3_600_000L
        return (0 until 60).map { HrPoint(start + it * 30_000L, bpm + it % 2) }
    }

    /** 10 min at [bpm] starting at 10 am [daysAgo] days back, one reading a second. */
    private fun workout(daysAgo: Int, bpm: Int): List<HrPoint> {
        val start = HeartCharts.startOf(today.minusDays(daysAgo.toLong()), utc) + 10 * 3_600_000L
        return (0 until 600).map { HrPoint(start + it * 1_000L, bpm) }
    }

    private fun summary(samples: List<HrPoint>, sessions: List<Long> = emptyList(), hrv: List<HrvResult> = emptyList()) =
        HeartSummary.of(samples, sessions, hrv, HeartRateZones.fromMaxHr(190), now, utc)

    @Test
    fun noDataLeavesEveryFieldNull() {
        val s = summary(emptyList())
        assertEquals(HeartSummary(null, null, null, null, null, null, null, null), s)
        val ctx = CoachTestData.ctx().withHeart(s)
        assertNull(ctx.restingHr)
        assertTrue(RestingHrTrendRule.evaluate(ctx).isEmpty())
    }

    @Test
    fun summaryFromStoredDataSessionsAndHrv() {
        val samples = (1..28).flatMap { calmNight(it, 52) } + calmNight(0, 60) + workout(0, 150)
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val sessionThisWeek = HeartCharts.startOf(monday, utc) + 3_600_000L
        val sessionLastWeek = sessionThisWeek - 7 * 24 * 3_600_000L
        val hrv = (0..3).map { HrvResult(now - it * 24 * 3_600_000L, if (it == 0) 40f else 50f, 60) }

        val s = summary(samples, listOf(sessionLastWeek, sessionThisWeek), hrv)

        assertEquals(60.5f, s.restingHr!!, 0.01f)
        assertEquals(52.5f, s.restingHrBaseline!!, 0.01f)
        assertEquals(40f, s.rmssdMs)
        assertEquals(50f, s.rmssdBaselineMs!!, 0.01f)
        assertEquals(1, s.sessionsThisWeek)
        assertEquals(sessionThisWeek, s.lastSessionAt)
        // 150 bpm with max HR 190 is Zone 3 (133–151): ~10 min today.
        assertEquals(10f, s.zoneMinutesToday!!.getValue(3), 0.1f)
        assertTrue(s.zoneMinutesThisWeek!!.getValue(3) >= s.zoneMinutesToday!!.getValue(3))
    }

    @Test
    fun restingHrTrendRuleFiresFromDeviceData() {
        val samples = (1..28).flatMap { calmNight(it, 52) } + calmNight(0, 60)
        val ctx = CoachTestData.ctx().withHeart(summary(samples))

        val insight = RestingHrTrendRule.evaluate(ctx).single()
        assertEquals("resting-hr", insight.id)
        assertEquals(InsightKind.WARNING, insight.kind)
        // And it reaches the agent's ranked list, at the top as the only urgent one.
        assertEquals("resting-hr", CoachAgent.evaluate(CoachRules.default, ctx).first().id)
    }

    @Test
    fun baselineNeedsThreeDays() {
        val s = summary(calmNight(1, 52) + calmNight(2, 52) + calmNight(0, 60))
        assertEquals(60.5f, s.restingHr!!, 0.01f)
        assertNull(s.restingHrBaseline)
    }
}
