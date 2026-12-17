package com.polar.pulsecoach.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntentMatcherTest {

    private fun assertIntent(expected: CoachIntent?, text: String) = assertEquals(text, expected, IntentMatcher.match(text))

    @Test
    fun matchesQuestionsToIntents() {
        assertIntent(CoachIntent.STATUS, "How am I doing?")
        assertIntent(CoachIntent.STATUS, "give me a summary")
        assertIntent(CoachIntent.STATUS, "How was my week?")
        assertIntent(CoachIntent.TODAY, "What should I do today?")
        assertIntent(CoachIntent.TODAY, "should I train tonight")
        assertIntent(CoachIntent.WEIGHT, "How's my weight trend?")
        assertIntent(CoachIntent.WEIGHT, "how much did I lose this week")
        assertIntent(CoachIntent.BODY_FAT, "What's my body fat?")
        assertIntent(CoachIntent.BODY_FAT, "am I losing muscle mass")
        assertIntent(CoachIntent.MEASUREMENTS, "Measurements")
        assertIntent(CoachIntent.MEASUREMENTS, "is my waist to height ok")
        assertIntent(CoachIntent.BMI, "what is my BMI")
        assertIntent(CoachIntent.GOALS, "Am I on track with my goals?")
        assertIntent(CoachIntent.PHOTOS, "when are my next progress photos due")
        assertIntent(CoachIntent.ZONES, "what are my HR zones")
        assertIntent(CoachIntent.ZONES, "max hr?")
        assertIntent(CoachIntent.HEART, "how is my resting heart rate")
        assertIntent(CoachIntent.HEART, "Am I overtraining?")
        assertIntent(CoachIntent.HELP, "what can you do")
        assertIntent(CoachIntent.HELP, "is it an ai or just scripted ?")
        assertIntent(CoachIntent.GREETING, "Hello!")
    }

    @Test
    fun noMatchGivesNull() {
        assertNull(IntentMatcher.match("what's the weather like"))
        assertNull(IntentMatcher.match("   "))
        assertNull(IntentMatcher.match("banana"))
    }

    @Test
    fun normalizesPunctuationAndCase() {
        assertEquals("how's my weight", IntentMatcher.normalize("  HOW’S my   WEIGHT?! "))
    }
}
