package com.polar.pulsecoach.heart

import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.floor

/** One chart slot: [start] in epoch ms, [value] null when there was no data. */
data class ChartPoint(val start: Long, val value: Float?)

/** Rounded y-axis range for a chart. */
data class ChartScale(val min: Int, val max: Int)

/** Turns stored HR into the Heart charts' points. Pure, unit-tested in HeartChartsTest. */
object HeartCharts {
    const val DAY_BUCKET_MS = 10 * HeartStats.MINUTE_MS

    /**
     * Average bpm per [bucketMs] slot of [from, to). Implausible readings are dropped; slots
     * without readings are null so the chart shows a gap.
     */
    fun bucket(samples: List<HrPoint>, from: Long, to: Long, bucketMs: Long): List<ChartPoint> {
        require(bucketMs > 0 && to >= from)
        val n = ((to - from + bucketMs - 1) / bucketMs).toInt()
        val sums = LongArray(n)
        val counts = IntArray(n)
        for (s in samples) {
            if (s.timestamp < from || s.timestamp >= to || s.bpm !in HeartStats.PLAUSIBLE_BPM) continue
            val i = ((s.timestamp - from) / bucketMs).toInt()
            sums[i] += s.bpm.toLong()
            counts[i]++
        }
        return (0 until n).map { i ->
            ChartPoint(from + i * bucketMs, if (counts[i] == 0) null else sums[i].toFloat() / counts[i])
        }
    }

    /** Today in 10-minute slots, midnight to midnight (local). */
    fun day(samples: List<HrPoint>, day: LocalDate, zone: ZoneId): List<ChartPoint> {
        val from = startOf(day, zone)
        return bucket(samples, from, startOf(day.plusDays(1), zone), DAY_BUCKET_MS)
    }

    /** Average bpm per local day for the [days] days ending [today]. Handles DST days of 23 or 25 h. */
    fun dailyAverage(samples: List<HrPoint>, today: LocalDate, zone: ZoneId, days: Int): List<ChartPoint> =
        perDay(today, zone, days) { from, to ->
            val s = samples.filter { it.timestamp in from until to && it.bpm in HeartStats.PLAUSIBLE_BPM }
            if (s.isEmpty()) null else s.map { it.bpm }.average().toFloat()
        }

    /** Resting HR per local day for the [days] days ending [today]. */
    fun dailyResting(samples: List<HrPoint>, today: LocalDate, zone: ZoneId, days: Int): List<ChartPoint> =
        perDay(today, zone, days) { from, to -> HeartStats.restingHr(samples.filter { it.timestamp in from until to }) }

    private fun perDay(today: LocalDate, zone: ZoneId, days: Int, value: (Long, Long) -> Float?): List<ChartPoint> =
        (days - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            val from = startOf(d, zone)
            ChartPoint(from, value(from, startOf(d.plusDays(1), zone)))
        }

    /** Y range around the values, padded and rounded to [step]; null without values. */
    fun scale(points: List<ChartPoint>, step: Int = 10): ChartScale? {
        val v = points.mapNotNull { it.value }
        if (v.isEmpty()) return null
        var lo = (floor(v.min() / step) * step).toInt()
        var hi = (ceil(v.max() / step) * step).toInt()
        if (hi - lo < step) {
            lo -= step / 2
            hi += step / 2
        }
        return ChartScale(lo, hi)
    }

    fun startOf(day: LocalDate, zone: ZoneId): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
}
