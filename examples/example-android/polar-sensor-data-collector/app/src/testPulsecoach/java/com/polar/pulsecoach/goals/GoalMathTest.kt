package com.polar.pulsecoach.goals

import com.polar.pulsecoach.body.WeightEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class GoalMathTest {
    private fun day(d: String) = LocalDate.parse(d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun goal(type: GoalType, target: Float, start: Float? = null, zone: Int? = null) =
        Goal(1, type, target, zone, start, createdAt = 0)

    @Test
    fun targetProgressWorksBothWays() {
        // Resting HR 56 → 50, now 52: two thirds of the way, as in the design.
        assertEquals(0.667f, GoalMath.towards(56f, 52f, 50f), 0.001f)
        // Gaining weight 60 → 65, now 61.
        assertEquals(0.2f, GoalMath.towards(60f, 61f, 65f), 0.001f)
        // Moving the wrong way clamps to 0, overshooting clamps to 1.
        assertEquals(0f, GoalMath.towards(80f, 82f, 75f), 0f)
        assertEquals(1f, GoalMath.towards(80f, 74f, 75f), 0f)
    }

    @Test
    fun evaluateUsesMetricsAndReportsMissingData() {
        val m = GoalMetrics(weightKg = 78.4f, sessionsThisWeek = 3, zoneMinutesThisWeek = mapOf(2 to 30f))
        val weight = GoalMath.evaluate(goal(GoalType.WEIGHT, 75f, start = 80f), m)
        assertEquals(78.4f, weight.current!!, 0f)
        assertEquals(0.32f, weight.progress, 0.001f)
        assertFalse(weight.reached)

        val sessions = GoalMath.evaluate(goal(GoalType.SESSIONS_PER_WEEK, 4f), m)
        assertEquals(0.75f, sessions.progress, 0f)

        assertEquals(30f, GoalMath.evaluate(goal(GoalType.ZONE_MINUTES_PER_WEEK, 90f, zone = 2), m).current!!, 0f)
        assertEquals(0f, GoalMath.evaluate(goal(GoalType.ZONE_MINUTES_PER_WEEK, 90f, zone = 3), m).current!!, 0f)

        val hr = GoalMath.evaluate(goal(GoalType.RESTING_HR, 50f), m)
        assertNull(hr.current)
        assertEquals(0f, hr.progress, 0f)

        assertTrue(GoalMath.evaluate(goal(GoalType.WEIGHT, 79f, start = 80f), m).reached)
    }

    @Test
    fun weekRunsMondayToSunday() {
        val wed = LocalDate.parse("2026-12-16")
        assertEquals(LocalDate.parse("2026-12-14"), GoalMath.weekStart(wed))
        assertEquals(4, GoalMath.daysLeftInWeek(wed))
        assertEquals(0, GoalMath.daysLeftInWeek(LocalDate.parse("2026-12-20")))
    }

    @Test
    fun weightPaceProjectsDaysToTarget() {
        // −0.5 kg a week over three weeks.
        val weights = listOf(
            WeightEntry(1, day("2026-11-25"), 80.0f, null),
            WeightEntry(2, day("2026-12-02"), 79.5f, null),
            WeightEntry(3, day("2026-12-09"), 79.0f, null),
            WeightEntry(4, day("2026-12-16"), 78.5f, null)
        )
        val now = day("2026-12-16")
        assertEquals(-0.5f / 7, GoalMath.weightSlopePerDay(weights, now)!!, 0.0001f)
        assertEquals(49, GoalMath.daysToWeightTarget(weights, 78.5f, 75f, now))
        // Trend away from a gain target: no projection.
        assertNull(GoalMath.daysToWeightTarget(weights, 78.5f, 82f, now))
        // Too few weigh-ins.
        assertNull(GoalMath.weightSlopePerDay(weights.take(2), now))
    }
}
