package com.polar.pulsecoach.coach

import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.coach.CoachTestData.checkIn
import com.polar.pulsecoach.coach.CoachTestData.ctx
import com.polar.pulsecoach.coach.CoachTestData.epochDayIn
import com.polar.pulsecoach.coach.CoachTestData.measure
import com.polar.pulsecoach.coach.CoachTestData.weigh
import com.polar.pulsecoach.coach.CoachTestData.weights
import com.polar.pulsecoach.goals.Goal
import com.polar.pulsecoach.goals.GoalType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

class CoachRulesTest {
    private val savedLocale = Locale.getDefault()

    // Coach numbers follow the phone's locale; pin it so expected texts use "70.5".
    @Before fun pinLocale() = Locale.setDefault(Locale.US)

    @After fun restoreLocale() = Locale.setDefault(savedLocale)


    private val weightGoal = Goal(1, GoalType.WEIGHT, 80f, startValue = 90f, createdAt = 0, deadlineEpochDay = epochDayIn(28))

    @Test
    fun weightTrendComparesWeekWithFourWeeksAndGoalDirection() {
        val up = weights(27 to 85f, 20 to 85f, 14 to 85f, 6 to 86f, 2 to 86f)
        val away = WeightTrendRule.evaluate(ctx(weights = up, goals = listOf(weightGoal))).single()
        assertEquals(InsightKind.WARNING, away.kind)
        assertEquals("Weight drifting from your goal", away.title)
        assertEquals("7-day avg 86.0 kg vs 28-day avg 85.4 kg (+0.6 kg)", away.evidence)

        val down = weights(27 to 85f, 20 to 85f, 14 to 85f, 6 to 84f, 2 to 84f)
        val toward = WeightTrendRule.evaluate(ctx(weights = down, goals = listOf(weightGoal))).single()
        assertEquals(InsightKind.PROGRESS, toward.kind)
        assertTrue(toward.message, toward.message.contains("0.6 kg down"))

        val flat = weights(27 to 85f, 20 to 85f, 14 to 85f, 6 to 85.1f, 2 to 85f)
        assertEquals("Weight is steady", WeightTrendRule.evaluate(ctx(weights = flat)).single().title)
    }

    @Test
    fun weightTrendNeedsEnoughHistory() {
        assertTrue(WeightTrendRule.evaluate(ctx(weights = weights(3 to 85f, 1 to 84f))).isEmpty())
        // Enough entries but all from the last 10 days: no 4-week baseline yet.
        assertTrue(WeightTrendRule.evaluate(ctx(weights = weights(10 to 85f, 8 to 85f, 5 to 84f, 1 to 84f))).isEmpty())
    }

    @Test
    fun fastLossIsFlagged() {
        val fast = weights(21 to 100f, 14 to 98f, 7 to 96f, 0 to 94f)
        val i = WeightLossRateRule.evaluate(ctx(weights = fast)).single()
        assertEquals("weight-rate", i.id)
        assertEquals("4-week trend −2.0 kg/week at 94.0 kg", i.evidence)

        val steady = weights(21 to 100f, 14 to 99.6f, 7 to 99.2f, 0 to 98.8f)
        assertTrue(WeightLossRateRule.evaluate(ctx(weights = steady)).isEmpty())
    }

    @Test
    fun bodyFatChangeAndLeanMass() {
        val better = listOf(weigh(35, 80f, 25f), weigh(0, 78f, 23f))
        val down = BodyFatChangeRule.evaluate(ctx(weights = better)).single()
        assertEquals(InsightKind.PROGRESS, down.kind)
        assertEquals("Body fat down 2.0 %", down.title)
        assertTrue(down.evidence, down.evidence.startsWith("Body fat 25.0 % → 23.0 % since 11 Nov"))

        val muscleLoss = listOf(weigh(35, 80f, 20f), weigh(0, 77f, 21f))
        val lean = BodyFatChangeRule.evaluate(ctx(weights = muscleLoss)).single()
        assertEquals("lean-mass", lean.id)
        assertEquals(InsightKind.WARNING, lean.kind)
        assertTrue(lean.evidence, lean.evidence.endsWith("lean mass −3.2 kg"))
    }

    @Test
    fun waistToHeight() {
        val high = WaistToHeightRule.evaluate(ctx(measurements = listOf(measure(MeasurementSite.WAIST, 2, 95f)))).single()
        assertEquals("Waist-to-height is 0.53", high.title)
        assertEquals(Priority.MEDIUM, high.priority)
        assertTrue(high.message, high.message.endsWith("Under 0.5 means 5.0 cm less."))

        val ok = WaistToHeightRule.evaluate(ctx(measurements = listOf(measure(MeasurementSite.WAIST, 2, 85f)))).single()
        assertEquals(InsightKind.INFO, ok.kind)
        assertTrue(WaistToHeightRule.evaluate(ctx(profile = CoachTestData.profile(heightCm = null), measurements = listOf(measure(MeasurementSite.WAIST, 2, 95f)))).isEmpty())
    }

    @Test
    fun goalPaceDeadlinesAndReached() {
        val slow = weights(21 to 90f, 14 to 89f, 7 to 88f, 0 to 87f)
        val behind = GoalPaceRule.evaluate(ctx(weights = slow, goals = listOf(weightGoal))).single()
        assertEquals("Behind pace for 13 Jan", behind.title)
        assertTrue(behind.message, behind.message.contains("about 49 days"))
        assertTrue(behind.evidence, behind.evidence.startsWith("7.0 kg to go · 28 days left · needs 1.75 kg/week · trend −1.00 kg/week"))

        val overdue = Goal(2, GoalType.BODY_FAT, 20f, startValue = 25f, createdAt = 0, deadlineEpochDay = epochDayIn(-1))
        val o = GoalPaceRule.evaluate(ctx(weights = listOf(weigh(0, 80f, 23f)), goals = listOf(overdue))).single()
        assertEquals("Goal past its deadline", o.title)
        assertTrue(o.message, o.message.contains("3.0 % away"))

        val waist = Goal(3, GoalType.WAIST, 90f, startValue = 95f, createdAt = 0)
        val r = GoalPaceRule.evaluate(ctx(measurements = listOf(measure(MeasurementSite.WAIST, 1, 89f)), goals = listOf(waist))).single()
        assertEquals("Goal reached", r.title)
        assertEquals("Now 89.0 cm, started at 95.0 cm", r.evidence)
    }

    @Test
    fun loggingMeasurementsAndPhotosDue() {
        val stale = LoggingStalledRule.evaluate(ctx(weights = weights(10 to 85f), goals = listOf(weightGoal))).single()
        assertEquals("No weigh-in for 10 days", stale.title)
        assertEquals(Priority.MEDIUM + 10, stale.priority)
        assertEquals("Log your first weigh-in", LoggingStalledRule.evaluate(ctx()).single().title)
        assertTrue(LoggingStalledRule.evaluate(ctx(weights = weights(2 to 85f))).isEmpty())

        val m = MeasurementsDueRule.evaluate(ctx(measurements = listOf(measure(MeasurementSite.HIPS, 40, 100f)))).single()
        assertEquals("Time to measure", m.title)

        val photos = PhotoCheckInRule.evaluate(ctx(checkIns = listOf(checkIn(30)))).single()
        assertEquals("Photo check-in due", photos.title)
        assertTrue(PhotoCheckInRule.evaluate(ctx(checkIns = listOf(checkIn(10)))).isEmpty())
    }

    @Test
    fun goalSuggestionReusesGoalSuggester() {
        val heavy = ctx(weights = weights(0 to 90f))
        val s = GoalSuggestionRule.evaluate(heavy).single()
        assertEquals("suggest-weight-bmi", s.id)
        assertEquals(85.5f, s.suggestion!!.target, 0f)
    }

    @Test
    fun deviceRuleIsSilentWithoutDeviceData() {
        assertTrue(RestingHrTrendRule.evaluate(ctx()).isEmpty())
        val up = RestingHrTrendRule.evaluate(ctx(restingHr = 58f, restingHrBaseline = 52f)).single()
        assertEquals(Priority.URGENT, up.priority)
        assertEquals("Resting HR 58 bpm vs 28-day avg 52 bpm (+6)", up.evidence)
    }

    @Test
    fun agentRanksSkipsFailingRulesAndDedupes() {
        val boom = CoachRule { throw IllegalStateException("bad rule") }
        val twice = CoachRule { listOf(CoachInsight("x", 10, InsightKind.INFO, "a", "", ""), CoachInsight("x", 5, InsightKind.INFO, "b", "", "")) }
        val ranked = CoachAgent.evaluate(listOf(boom, twice) + CoachRules.default, ctx(restingHr = 58f, restingHrBaseline = 52f))
        assertEquals("resting-hr", ranked.first().id)
        assertEquals(1, ranked.count { it.id == "x" })
        assertEquals("a", ranked.first { it.id == "x" }.title)
        assertEquals(ranked.sortedByDescending { it.priority }.map { it.priority }, ranked.map { it.priority })
    }
}
