package com.polar.pulsecoach.sessions

import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Time in one HR zone and its share of all in-zone time (0–1). */
data class ZoneShare(val zone: Int, val ms: Long, val share: Float)

/** This week's (Monday–Sunday) sessions. [goal] is the sessions-a-week goal, if the user set one. */
data class WeekSummary(
    val sessions: Int,
    val goal: Int?,
    val totalMs: Long,
    /** Time per zone 1–5 across this week's sessions; all zero without max HR in the profile. */
    val zoneMs: Map<Int, Long>
) {
    val zoneTotalMs: Long get() = zoneMs.values.sum()
    val goalReached: Boolean get() = goal != null && sessions >= goal
}

/**
 * Pure calculations and wording for the Sessions and Workout screens. No Android, so they are
 * unit-tested on the JVM (SessionStatsTest).
 */
object SessionStats {

    /** Time per zone 1–5 in one session's [samples]; gaps (sensor off) are not counted. */
    fun zoneTime(samples: List<HrPoint>, zones: List<HeartRateZone>): Map<Int, Long> =
        HeartStats.timeInZones(samples, zones)

    /** Zones 1–5 with their share of the in-zone time; shares are 0 when nothing was in a zone. */
    fun zoneBreakdown(zoneMs: Map<Int, Long>): List<ZoneShare> {
        val total = (1..5).sumOf { zoneMs[it] ?: 0L }
        return (1..5).map { z ->
            val ms = zoneMs[z] ?: 0L
            ZoneShare(z, ms, if (total == 0L) 0f else ms.toFloat() / total)
        }
    }

    /** The zone with the most time, or null when no time was in a zone. Ties go to the higher zone. */
    fun mainZone(zoneMs: Map<Int, Long>): Int? =
        (1..5).filter { (zoneMs[it] ?: 0L) > 0 }.maxWithOrNull(compareBy<Int> { zoneMs[it] ?: 0L }.thenBy { it })

    /**
     * This week's sessions (started Monday–Sunday of [today]). A running session counts with
     * its time so far, up to [now]. [zoneMsBySession] holds each session's [zoneTime].
     */
    fun weekSummary(
        workouts: List<Workout>,
        zoneMsBySession: Map<Long, Map<Int, Long>>,
        today: LocalDate,
        zone: ZoneId,
        now: Long,
        goal: Int?
    ): WeekSummary {
        val week = HeartStats.weekBounds(today, zone)
        val inWeek = workouts.filter { it.session.startedAt in week }
        val zoneMs = (1..5).associateWith { z -> inWeek.sumOf { zoneMsBySession[it.id]?.get(z) ?: 0L } }
        return WeekSummary(
            sessions = inWeek.size,
            goal = goal,
            totalMs = inWeek.sumOf { (it.session.endedAt ?: now) - it.session.startedAt }.coerceAtLeast(0),
            zoneMs = zoneMs
        )
    }

    /** Sessions of [activity], or all when null. */
    fun filter(workouts: List<Workout>, activity: Activity?): List<Workout> =
        if (activity == null) workouts else workouts.filter { it.activity == activity }

    /** Elapsed time as on a stopwatch: "4:05", "42:10", "1:52:00". */
    fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** A total for the week summary: "38m", "4h 07m". */
    fun total(ms: Long): String {
        val minutes = (ms.coerceAtLeast(0) / 60_000)
        return if (minutes < 60) "${minutes}m" else "${minutes / 60}h %02dm".format(minutes % 60)
    }

    /** Whole minutes, for zone times: "12 min". */
    fun minutes(ms: Long): String = "${(ms / 60_000.0).roundToInt()} min"

    /** "3 of 4 sessions this week", "Goal reached: 4 of 4 sessions", or "3 sessions this week" without a goal. */
    fun weekText(summary: WeekSummary): String {
        val n = summary.sessions
        val goal = summary.goal
        return when {
            goal == null -> if (n == 1) "1 session this week" else "$n sessions this week"
            n >= goal -> "Goal reached: $n of $goal sessions"
            else -> "$n of $goal sessions this week"
        }
    }

    /**
     * One-line summary of a finished session, e.g. "Run · 42:10 · avg 148 bpm, max 171 ·
     * mostly Zone 3". Says so when no heart rate was stored (sensor off or disconnected).
     */
    fun summaryText(workout: Workout, samples: List<HrPoint>, zoneMs: Map<Int, Long>): String {
        val parts = mutableListOf(workout.title)
        workout.session.durationMs?.let { parts += clock(it) }
        val (avg, max) = HeartStats.summary(samples)
        if (avg == null || max == null) {
            parts += "no heart rate recorded"
        } else {
            parts += "avg $avg bpm, max $max"
            mainZone(zoneMs)?.let { parts += "mostly Zone $it" }
        }
        return parts.joinToString(" · ")
    }

    /**
     * Averages [samples] into at most [maxPoints] points for a chart; a gap longer than
     * [HeartStats.MAX_GAP_MS] starts a new line segment (returned as separate lists).
     */
    fun chartSegments(samples: List<HrPoint>, maxPoints: Int = 120): List<List<HrPoint>> {
        val s = samples.filter { it.bpm in HeartStats.PLAUSIBLE_BPM }.sortedBy { it.timestamp }
        if (s.isEmpty()) return emptyList()
        val span = (s.last().timestamp - s.first().timestamp).coerceAtLeast(1)
        val bucketMs = (span / maxPoints.coerceAtLeast(1)).coerceAtLeast(1)
        val points = s.groupBy { (it.timestamp - s.first().timestamp) / bucketMs }.values.map { b ->
            HrPoint(b.map { it.timestamp }.average().toLong(), b.map { it.bpm }.average().roundToInt())
        }
        val segments = mutableListOf(mutableListOf(points.first()))
        for (i in 1 until points.size) {
            if (points[i].timestamp - points[i - 1].timestamp > maxOf(HeartStats.MAX_GAP_MS, bucketMs * 2)) {
                segments += mutableListOf<HrPoint>()
            }
            segments.last() += points[i]
        }
        return segments
    }
}
