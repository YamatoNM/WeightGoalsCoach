package com.polar.pulsecoach.steps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StepTallyTest {
    private val a = "a@b.c"

    @Test
    fun firstReadingOnlySetsBaseline() {
        val s = StepTally.next(null, a, counter = 12_000, epochDay = 100, storedToday = 0)
        assertEquals(StepState(a, 100, 0, 12_000), s)
        // Steps already saved today (e.g. before the app restarted) are kept.
        assertEquals(350, StepTally.next(null, a, 12_000, 100, storedToday = 350).stepsToday)
    }

    @Test
    fun addsStepsSinceLastReading() {
        var s = StepTally.next(null, a, 12_000, 100, 0)
        s = StepTally.next(s, a, 12_250, 100, 0)
        s = StepTally.next(s, a, 12_900, 100, 0)
        assertEquals(900, s.stepsToday)
        assertEquals(12_900, s.lastCounter)
    }

    @Test
    fun newDayStartsFromStoredValue() {
        val yesterday = StepState(a, 100, 8_000, 20_000)
        val s = StepTally.next(yesterday, a, 20_150, 101, storedToday = 0)
        assertEquals(StepState(a, 101, 150, 20_150), s)
    }

    @Test
    fun rebootRestartsTheCounter() {
        val before = StepState(a, 100, 5_000, 30_000)
        assertEquals(5_400, StepTally.next(before, a, 400, 100, 0).stepsToday)
    }

    @Test
    fun anotherAccountRebaselines() {
        val other = StepState("other@x.y", 100, 3_000, 9_000)
        assertEquals(StepState(a, 100, 120, 9_500), StepTally.next(other, a, 9_500, 100, storedToday = 120))
    }

    @Test
    fun stateRoundTrips() {
        val s = StepState(a, 100, 42, 123_456)
        assertEquals(s, StepState.decode(s.encode()))
        assertNull(StepState.decode("broken"))
        assertNull(StepState.decode(null))
    }
}
