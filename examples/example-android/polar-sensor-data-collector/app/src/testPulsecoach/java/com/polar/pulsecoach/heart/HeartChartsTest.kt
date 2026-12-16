package com.polar.pulsecoach.heart

import com.polar.pulsecoach.device.HeartStats.MINUTE_MS
import com.polar.pulsecoach.device.HrPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class HeartChartsTest {
    private val utc = ZoneOffset.UTC
    private val day = LocalDate.parse("2026-12-16")
    private val start = HeartCharts.startOf(day, utc)

    @Test
    fun bucketAveragesPerSlotAndLeavesGaps() {
        val samples = listOf(
            HrPoint(start + 1_000, 60),
            HrPoint(start + 2_000, 70),
            HrPoint(start + 25 * MINUTE_MS, 100),
            HrPoint(start + 26 * MINUTE_MS, 0), // no contact: dropped
            HrPoint(start - 1, 90), // before the range
            HrPoint(start + 30 * MINUTE_MS, 90) // end is exclusive
        )
        val points = HeartCharts.bucket(samples, start, start + 30 * MINUTE_MS, 10 * MINUTE_MS)
        assertEquals(3, points.size)
        assertEquals(65f, points[0].value)
        assertNull(points[1].value)
        assertEquals(100f, points[2].value)
        assertEquals(start + 20 * MINUTE_MS, points[2].start)
    }

    @Test
    fun bucketRoundsAPartialLastSlotUp() {
        val points = HeartCharts.bucket(listOf(HrPoint(start + 14 * MINUTE_MS, 80)), start, start + 15 * MINUTE_MS, 10 * MINUTE_MS)
        assertEquals(2, points.size)
        assertEquals(80f, points[1].value)
    }

    @Test
    fun dayHas144TenMinuteSlots() {
        val points = HeartCharts.day(listOf(HrPoint(start + 23 * 60 * MINUTE_MS + 55 * MINUTE_MS, 70)), day, utc)
        assertEquals(144, points.size)
        assertEquals(70f, points.last().value)
    }

    @Test
    fun dstDayHas23Hours() {
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals(138, HeartCharts.day(emptyList(), LocalDate.parse("2026-03-29"), berlin).size)
    }

    @Test
    fun dailyAverageAndRestingOnePointPerDayOldestFirst() {
        val yesterday = HeartCharts.startOf(day.minusDays(1), utc)
        val samples = (0 until 20).map { HrPoint(yesterday + it * 30_000L, 55) } + HrPoint(start + 1_000, 120)
        val avg = HeartCharts.dailyAverage(samples, day, utc, 3)
        assertEquals(listOf(null, 55f, 120f), avg.map { it.value })
        assertEquals(yesterday, avg[1].start)
        val resting = HeartCharts.dailyResting(samples, day, utc, 3)
        assertEquals(listOf(null, 55f, null), resting.map { it.value })
    }

    @Test
    fun scalePadsAndRounds() {
        assertEquals(ChartScale(50, 130), HeartCharts.scale(listOf(ChartPoint(0, 52f), ChartPoint(1, null), ChartPoint(2, 128f))))
        assertEquals(ChartScale(45, 55), HeartCharts.scale(listOf(ChartPoint(0, 50f))))
        assertNull(HeartCharts.scale(listOf(ChartPoint(0, null))))
    }
}
