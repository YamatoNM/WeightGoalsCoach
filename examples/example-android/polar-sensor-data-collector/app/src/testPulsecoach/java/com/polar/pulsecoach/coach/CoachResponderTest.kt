package com.polar.pulsecoach.coach

import com.polar.pulsecoach.body.MeasurementSite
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

class CoachResponderTest {
    private val savedLocale = Locale.getDefault()

    // Coach numbers follow the phone's locale; pin it so expected texts use "70.5".
    @Before fun pinLocale() = Locale.setDefault(Locale.US)

    @After fun restoreLocale() = Locale.setDefault(savedLocale)


    private val weightGoal = Goal(1, GoalType.WEIGHT, 80f, startValue = 90f, createdAt = 0, deadlineEpochDay = epochDayIn(28))
    private val full = ctx(
        weights = weights(21 to 90f, 14 to 89f, 7 to 88f) + weigh(0, 87f, 24f),
        measurements = listOf(measure(MeasurementSite.WAIST, 30, 96f), measure(MeasurementSite.WAIST, 2, 94f), measure(MeasurementSite.HIPS, 2, 104f)),
        goals = listOf(weightGoal)
    )

    private fun ask(q: String, c: CoachContext = full) = CoachResponder.reply(q, c, CoachRules.default.let { CoachAgent.evaluate(it, c) })

    private fun assertContains(text: String, part: String) = assertTrue("\"$text\" should contain \"$part\"", text.contains(part))

    @Test
    fun weightAnswerHasTheNumbers() {
        val r = ask("how is my weight?")
        assertContains(r.text, "Your latest weigh-in is 87.0 kg (16 Dec).")
        assertContains(r.text, "That's −3.0 kg since 25 Nov.")
        assertContains(r.text, "Your 4-week trend is −1.00 kg a week.")
        assertContains(r.text, "7.0 kg to your 80.0 kg goal, about 49 days at this pace.")
        assertEquals("7-day avg 87.0 kg · 28-day avg 88.5 kg · 4 weigh-ins in 28 days", r.evidence)
    }

    @Test
    fun measurementsAndBodyFatAnswers() {
        val m = ask("measurements")
        assertContains(m.text, "Latest: Hips 104.0 cm, waist 94.0 cm (−2.0).")
        assertContains(m.text, "Waist-to-height is 0.52, over the 0.5 line by 4.0 cm.")
        assertContains(m.text, "Waist-to-hip is 0.90.")

        val bf = ask("body fat")
        assertContains(bf.text, "Your body fat is 24.0 %: 20.9 kg fat and 66.1 kg lean mass.")
        assertContains(bf.text, "I need a value from at least 4 weeks ago")
    }

    @Test
    fun goalsStatusAndToday() {
        assertEquals("Body weight 80.0 kg: 87.0 kg now, 30 % of the way, due 13 Jan.", ask("my goals").text)

        val status = ask("how am I doing")
        assertContains(status.text, "You weigh 87.0 kg, −3.0 kg over 21 days. Body fat 24.0 %. 0 of 1 goal reached.")
        assertContains(status.text, "The main thing right now:")

        val today = ask("what should I do today")
        assertTrue(today.text, today.text.startsWith("First: "))
        assertContains(today.text, "I can't see heart data yet")
    }

    @Test
    fun zonesFromProfile() {
        val z = ask("my zones")
        assertContains(z.text, "Z1 94–111")
        assertContains(z.text, "Z5 168+")
        assertEquals("Based on max HR 187 bpm estimated from age 30 (208 − 0.7 × age)", z.evidence)
    }

    @Test
    fun honestWhenDataIsMissingOrNothingMatches() {
        val empty = ctx()
        assertEquals(CoachResponder.FALLBACK, ask("what's the weather", empty).text)
        assertTrue(ask("how am I doing", empty).text.startsWith("Not enough data"))
        assertTrue(ask("weight", empty).text.startsWith("I have no weigh-ins yet"))
        assertTrue(ask("waist", empty).text.startsWith("No tape measurements yet"))
        assertTrue(ask("resting heart rate", empty).text.startsWith("I can't see heart data yet"))
        assertTrue(ask("bmi", ctx(profile = CoachTestData.profile(heightCm = null), weights = weights(0 to 80f))).text.contains("your height"))
        assertTrue(ask("zones", ctx(profile = CoachTestData.profile(age = null))).text.startsWith("I need your age"))
    }

    @Test
    fun openingGreetsAndListsTopInsights() {
        val insights = CoachAgent.evaluate(CoachRules.default, full)
        val opening = CoachResponder.opening(full, insights, hour = 8)
        assertEquals("Morning, Alex. Here's what stands out in your data.", opening.first().text)
        assertTrue(opening.size in 2..4)
        assertEquals("${insights.first().title}. ${insights.first().message}", opening[1].text)
    }
}
