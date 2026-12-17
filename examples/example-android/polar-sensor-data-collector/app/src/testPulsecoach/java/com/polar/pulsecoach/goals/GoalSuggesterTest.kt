package com.polar.pulsecoach.goals

import com.polar.pulsecoach.body.BodyStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.time.LocalDate
import java.time.ZoneOffset

class GoalSuggesterTest {
    private val savedLocale = Locale.getDefault()

    // Coach numbers follow the phone's locale; pin it so expected texts use "70.5".
    @Before fun pinLocale() = Locale.setDefault(Locale.US)

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    private fun day(d: String) = LocalDate.parse(d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun suggestionsFollowRulesAndSnooze() {
        val now = day("2026-12-16")
        val heavy = GoalMetrics(heightCm = 180f, weightKg = 90f, waistCm = 95f)
        val first = GoalSuggester.suggest(heavy, emptyList(), emptyMap(), now)!!
        assertEquals("weight-bmi", first.id)
        assertEquals(85.5f, first.target, 0f) // 5 % less than 90 kg, rounded to 0.5
        assertEquals(9, first.deadlineWeeks)

        // Dismissed a week ago: next rule. Dismissed 15 days ago: back again.
        val week = now - 7 * BodyStats.DAY_MS
        assertEquals("waist-height", GoalSuggester.suggest(heavy, emptyList(), mapOf("weight-bmi" to week), now)!!.id)
        assertEquals("weight-bmi", GoalSuggester.suggest(heavy, emptyList(), mapOf("weight-bmi" to now - 15 * BodyStats.DAY_MS), now)!!.id)

        // Waist 95 cm at 180 cm (0.53): aim for 90 cm (the 0.5 line).
        assertEquals(90f, GoalSuggester.waistFromHeight(heavy)!!.target, 0f)

        // Healthy BMI and waist: falls through to weekly sessions.
        val fit = GoalMetrics(heightCm = 180f, weightKg = 72f, waistCm = 80f)
        assertEquals("sessions-3", GoalSuggester.suggest(fit, emptyList(), emptyMap(), now)!!.id)
        val all = listOf(Goal(1, GoalType.SESSIONS_PER_WEEK, 3f, createdAt = 0))
        assertNull(GoalSuggester.suggest(fit, all, emptyMap(), now))
    }
}
