package com.polar.pulsecoach.device

import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.account.HeartRateZones
import com.polar.pulsecoach.goals.GoalMath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sqrt

/** One heart-rate reading. */
data class HrPoint(val timestamp: Long, val bpm: Int)

/** One pulse-to-pulse interval from the optical sensor. */
data class PpiPoint(
    val timestamp: Long,
    val ppiMs: Int,
    /** The sensor's estimate of the absolute error, in ms. */
    val errorEstimateMs: Int = 0,
    /** Set by the sensor when the interval is unreliable (movement, poor contact). */
    val blocker: Boolean = false,
    /** HR from the sensor's PPI algorithm, 0 when not available. */
    val hr: Int = 0
)

/**
 * Pure heart-rate calculations used by the Heart, Sessions and Goals screens. No Android,
 * so they are unit-tested on the JVM (HeartStatsTest).
 */
object HeartStats {
    const val MINUTE_MS = 60_000L
    const val DAY_MS = 24 * 60 * MINUTE_MS

    /** Readings further apart than this are a gap (sensor off or out of range) and are not counted as time. */
    const val MAX_GAP_MS = MINUTE_MS

    /** Readings outside this range are sensor noise (0 = no contact). */
    val PLAUSIBLE_BPM = 25..240

    /**
     * Resting HR: the lowest average of any stable [windowMs] stretch in [samples]. A stretch
     * counts when it has at least [minSamples] readings, covers at least [minCoverage] of the
     * window without a gap longer than [MAX_GAP_MS], and varies by at most [maxSpreadBpm].
     * Null when no stretch qualifies.
     */
    fun restingHr(
        samples: List<HrPoint>,
        windowMs: Long = 5 * MINUTE_MS,
        minSamples: Int = 5,
        minCoverage: Double = 0.8,
        maxSpreadBpm: Int = 10
    ): Float? {
        val s = samples.filter { it.bpm in PLAUSIBLE_BPM }.sortedBy { it.timestamp }
        var best: Double? = null
        var end = 0
        for (start in s.indices) {
            if (end < start) end = start
            while (end < s.size && s[end].timestamp < s[start].timestamp + windowMs) end++
            val count = end - start
            if (count < minSamples) continue
            if (s[end - 1].timestamp - s[start].timestamp < windowMs * minCoverage) continue
            var min = Int.MAX_VALUE
            var max = Int.MIN_VALUE
            var sum = 0L
            var gap = false
            for (k in start until end) {
                val bpm = s[k].bpm
                if (bpm < min) min = bpm
                if (bpm > max) max = bpm
                sum += bpm
                if (k > start && s[k].timestamp - s[k - 1].timestamp > MAX_GAP_MS) gap = true
            }
            if (gap || max - min > maxSpreadBpm) continue
            val avg = sum.toDouble() / count
            if (best == null || avg < best) best = avg
        }
        return best?.toFloat()
    }

    /** Resting HR of one local calendar [day]. */
    fun restingHrOfDay(samples: List<HrPoint>, day: LocalDate, zone: ZoneId): Float? {
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return restingHr(samples.filter { it.timestamp in from until to })
    }

    /** Resting HR of [today], else of the latest of the previous [lookbackDays] days that has one. */
    fun latestRestingHr(samples: List<HrPoint>, today: LocalDate, zone: ZoneId, lookbackDays: Int = 7): Float? =
        (0..lookbackDays).asSequence().mapNotNull { restingHrOfDay(samples, today.minusDays(it.toLong()), zone) }.firstOrNull()

    /**
     * Milliseconds spent in each HR zone (keys 1–5, always all present). Each reading counts
     * until the next one; a reading followed by a gap longer than [maxGapMs] (sensor off) and
     * readings below Zone 1 are not counted.
     */
    fun timeInZones(samples: List<HrPoint>, zones: List<HeartRateZone>, maxGapMs: Long = MAX_GAP_MS): Map<Int, Long> {
        val result = (1..5).associateWith { 0L }.toMutableMap()
        if (zones.isEmpty()) return result
        val s = samples.filter { it.bpm in PLAUSIBLE_BPM }.sortedBy { it.timestamp }
        for (i in 0 until s.size - 1) {
            val zone = HeartRateZones.zoneOf(s[i].bpm, zones)
            if (zone == 0) continue
            val dt = s[i + 1].timestamp - s[i].timestamp
            if (dt > maxGapMs) continue
            result[zone] = result.getValue(zone) + dt
        }
        return result
    }

    /** [timeInZones] in minutes. */
    fun minutesInZones(samples: List<HrPoint>, zones: List<HeartRateZone>): Map<Int, Float> =
        timeInZones(samples, zones).mapValues { it.value / MINUTE_MS.toFloat() }

    /** Start (inclusive) and end (exclusive) of the Monday–Sunday week containing [today], in epoch ms. */
    fun weekBounds(today: LocalDate, zone: ZoneId): LongRange {
        val monday = GoalMath.weekStart(today)
        val from = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = monday.plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
        return from until to
    }

    /** Sessions whose start falls in the Monday–Sunday week containing [today]. */
    fun sessionsInWeek(sessionStarts: List<Long>, today: LocalDate, zone: ZoneId): Int {
        val week = weekBounds(today, zone)
        return sessionStarts.count { it in week }
    }

    /**
     * RMSSD (ms), the root mean square of successive PPI differences, a common HRV measure.
     * Intervals flagged by the sensor, with an error estimate over [maxErrorMs] or outside
     * 300–2000 ms are dropped, and no difference is taken across a dropped interval. A
     * difference over [maxJumpShare] of the previous interval is treated as an artefact.
     * Null with fewer than [minPairs] usable differences.
     */
    fun rmssd(ppi: List<PpiPoint>, maxErrorMs: Int = 25, maxJumpShare: Double = 0.2, minPairs: Int = 2): Double? {
        var prev: Int? = null
        var sumSq = 0.0
        var pairs = 0
        for (p in ppi) {
            val valid = !p.blocker && p.errorEstimateMs <= maxErrorMs && p.ppiMs in 300..2000
            if (!valid) {
                prev = null
                continue
            }
            val before = prev
            if (before != null) {
                val diff = (p.ppiMs - before).toDouble()
                if (abs(diff) <= before * maxJumpShare) {
                    sumSq += diff * diff
                    pairs++
                }
            }
            prev = p.ppiMs
        }
        return if (pairs < minPairs) null else sqrt(sumSq / pairs)
    }

    /**
     * Heart rate of one PPI sample: the sensor's own HR when it gives one, else 60000 / PPI.
     * Null for flagged or implausible intervals.
     */
    fun bpmOf(p: PpiPoint, maxErrorMs: Int = 25): Int? {
        if (p.hr in PLAUSIBLE_BPM) return p.hr
        if (p.blocker || p.errorEstimateMs > maxErrorMs || p.ppiMs !in 300..2000) return null
        return kotlin.math.round(60_000.0 / p.ppiMs).toInt().takeIf { it in PLAUSIBLE_BPM }
    }

    /** Average and highest bpm of [samples], or nulls when there are none. */
    fun summary(samples: List<HrPoint>): Pair<Int?, Int?> {
        val s = samples.filter { it.bpm in PLAUSIBLE_BPM }
        if (s.isEmpty()) return null to null
        return s.map { it.bpm }.average().let { kotlin.math.round(it).toInt() } to s.maxOf { it.bpm }
    }

    /** Local date of [timestamp]. */
    fun dayOf(timestamp: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
}

/**
 * Averages readings into one point per [bucketMs]: [add] returns the finished bucket when a
 * reading falls into a new one. Used to store all-day HR without one row per second.
 */
class HrAverager(private val bucketMs: Long = 30_000L) {
    private var bucketStart = -1L
    private var sum = 0L
    private var count = 0
    private var lastTimestamp = 0L

    fun add(timestamp: Long, bpm: Int): HrPoint? {
        if (bpm !in HeartStats.PLAUSIBLE_BPM) return null
        val bucket = timestamp - Math.floorMod(timestamp, bucketMs)
        val done = if (bucketStart >= 0 && bucket != bucketStart) flush() else null
        if (bucketStart != bucket) bucketStart = bucket
        sum += bpm
        count++
        lastTimestamp = timestamp
        return done
    }

    /** The current partial bucket, if any, timestamped at its last reading; then starts over. */
    fun flush(): HrPoint? {
        if (count == 0) return null
        val point = HrPoint(lastTimestamp, kotlin.math.round(sum.toDouble() / count).toInt())
        sum = 0
        count = 0
        bucketStart = -1
        return point
    }
}
