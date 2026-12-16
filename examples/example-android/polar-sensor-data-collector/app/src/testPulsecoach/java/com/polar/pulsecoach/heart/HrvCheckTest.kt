package com.polar.pulsecoach.heart

import com.polar.pulsecoach.device.PpiPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HrvCheckTest {
    private val utc = ZoneOffset.UTC
    private val today = LocalDate.parse("2026-12-16")
    private fun at(daysAgo: Int, hour: Int = 7) = today.minusDays(daysAgo.toLong()).atTime(hour, 0).toInstant(utc).toEpochMilli()

    /** Alternating 1000/1040 ms intervals: RMSSD 40 ms, 59 bpm. */
    private fun cleanPpi(n: Int) = (0 until n).map { PpiPoint(it * 1_000L, if (it % 2 == 0) 1000 else 1040) }

    @Test
    fun cleanCheckGivesRmssdAndHr() {
        val outcome = HrvCheck.evaluate(cleanPpi(110), endedAt = 5L) as HrvCheckOutcome.Ok
        assertEquals(40f, outcome.result.rmssdMs, 0.01f)
        assertEquals(59, outcome.result.avgBpm)
        assertEquals(5L, outcome.result.timestamp)
    }

    @Test
    fun tooFewBeatsFails() {
        assertEquals(HrvCheckOutcome.Failed(HrvCheckProblem.TOO_FEW_BEATS), HrvCheck.evaluate(cleanPpi(40), 0))
        assertEquals(HrvCheckOutcome.Failed(HrvCheckProblem.TOO_FEW_BEATS), HrvCheck.evaluate(emptyList(), 0))
    }

    @Test
    fun movementFails() {
        val ppi = cleanPpi(100).mapIndexed { i, p -> if (i % 3 == 0) p.copy(blocker = true) else p }
        assertEquals(HrvCheckOutcome.Failed(HrvCheckProblem.TOO_MUCH_MOVEMENT), HrvCheck.evaluate(ppi, 0))
    }

    @Test
    fun aFewFlaggedBeatsAreTolerated() {
        val ppi = cleanPpi(120).mapIndexed { i, p -> if (i % 10 == 0) p.copy(errorEstimateMs = 60) else p }
        assertTrue(HrvCheck.evaluate(ppi, 0) is HrvCheckOutcome.Ok)
    }

    @Test
    fun noBaselineWithFewerThanThreeDays() {
        val history = listOf(HrvResult(at(1), 50f, 60), HrvResult(at(2), 50f, 60))
        val c = HrvBaseline.compare(HrvResult(at(0), 50f, 60), history, utc)
        assertEquals(HrvTrend.NO_BASELINE, c.trend)
        assertNull(c.baselineMs)
        assertEquals(2, c.baselineCount)
    }

    @Test
    fun baselineUsesOneValuePerEarlierDayInTheWindow() {
        val history = listOf(
            HrvResult(at(1, 7), 80f, 60),
            HrvResult(at(1, 8), 50f, 60), // later the same day: this one counts
            HrvResult(at(2), 50f, 60),
            HrvResult(at(14), 50f, 60),
            HrvResult(at(15), 10f, 60), // outside the 14 days
            HrvResult(at(0, 6), 10f, 60) // same day as the result: excluded
        )
        val c = HrvBaseline.compare(HrvResult(at(0), 52f, 60), history, utc)
        assertEquals(50f, c.baselineMs!!, 0.001f)
        assertEquals(3, c.baselineCount)
        assertEquals(HrvTrend.NORMAL, c.trend)
        assertEquals(2f, c.diffMs!!, 0.001f)
    }

    @Test
    fun aboveAndBelowBeyondTenPercent() {
        val history = (1..3).map { HrvResult(at(it), 50f, 60) }
        assertEquals(HrvTrend.ABOVE, HrvBaseline.compare(HrvResult(at(0), 56f, 60), history, utc).trend)
        assertEquals(HrvTrend.BELOW, HrvBaseline.compare(HrvResult(at(0), 44f, 60), history, utc).trend)
        assertEquals(HrvTrend.NORMAL, HrvBaseline.compare(HrvResult(at(0), 45f, 60), history, utc).trend)
    }

    @Test
    fun latestAndLastDays() {
        val history = listOf(HrvResult(at(3), 40f, 60), HrvResult(at(0), 45f, 60))
        assertEquals(45f, HrvBaseline.latest(history, utc)!!.first.rmssdMs)
        assertNull(HrvBaseline.latest(emptyList(), utc))
        val week = HrvBaseline.lastDays(history, today, utc)
        assertEquals(7, week.size)
        assertEquals(today, week.last().first)
        assertEquals(listOf(null, null, null, 40f, null, null, 45f), week.map { it.second })
    }

    @Test
    fun codecRoundTripsAndSkipsBadEntries() {
        val results = listOf(HrvResult(1L, 42.5f, 61), HrvResult(2L, 30f, null))
        assertEquals(results, HrvCodec.decode(HrvCodec.encode(results)))
        assertEquals(listOf(HrvResult(3L, 20f, null)), HrvCodec.decode("x,1,2;3,20,;4,-1,60;5,NaN,1;bad"))
        assertEquals(emptyList<HrvResult>(), HrvCodec.decode(null))
    }
}
