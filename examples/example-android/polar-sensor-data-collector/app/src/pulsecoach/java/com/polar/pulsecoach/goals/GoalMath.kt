package com.polar.pulsecoach.goals

import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.WeightEntry
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

/** Pure goal calculations, kept free of Android so they can be unit-tested. */
object GoalMath {

    /** The value [goal] is measured by right now, or null when there is no data yet. */
    fun currentValue(goal: Goal, m: GoalMetrics): Float? = when (goal.type) {
        GoalType.SESSIONS_PER_WEEK -> m.sessionsThisWeek?.toFloat()
        GoalType.ZONE_MINUTES_PER_WEEK -> m.zoneMinutesThisWeek?.let { it[goal.zone ?: 2] ?: 0f }
        GoalType.WEIGHT -> m.weightKg
        GoalType.BODY_FAT -> m.bodyFatPercent
        GoalType.WAIST -> m.waistCm
        GoalType.RESTING_HR -> m.restingHr
    }

    fun evaluate(goal: Goal, m: GoalMetrics): GoalStatus {
        val current = currentValue(goal, m) ?: return GoalStatus(null, 0f, false)
        return when (goal.type.kind) {
            GoalKind.WEEKLY -> GoalStatus(current, (current / goal.target).coerceIn(0f, 1f), current >= goal.target)
            GoalKind.TARGET -> {
                val start = goal.startValue ?: current
                val p = towards(start, current, goal.target)
                GoalStatus(current, p, isPast(start, current, goal.target))
            }
        }
    }

    /**
     * Share of the way from [start] to [target] that [current] has covered, 0..1.
     * Works for goals in either direction (lose or gain).
     */
    fun towards(start: Float, current: Float, target: Float): Float {
        val span = target - start
        if (abs(span) < 1e-4f) return if (abs(current - target) < 1e-4f) 1f else 0f
        return ((current - start) / span).coerceIn(0f, 1f)
    }

    /** True when [current] has reached or gone past [target], in the start→target direction. */
    fun isPast(start: Float, current: Float, target: Float): Boolean =
        if (target <= start) current <= target + 1e-4f else current >= target - 1e-4f

    /** Monday of the week that contains [day]. */
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Days left in the week after today (Sunday → 0). */
    fun daysLeftInWeek(day: LocalDate): Int = DayOfWeek.SUNDAY.value - day.dayOfWeek.value

    /**
     * Weight change per day over the last [windowDays], from a least-squares line through
     * the weigh-ins. Null with fewer than 3 weigh-ins spread over at least a week.
     */
    fun weightSlopePerDay(weights: List<WeightEntry>, now: Long, windowDays: Int = 28): Float? {
        val recent = weights.filter { it.timestamp >= now - windowDays * BodyStats.DAY_MS }
        if (recent.size < 3) return null
        val first = recent.minOf { it.timestamp }
        val last = recent.maxOf { it.timestamp }
        if (last - first < 7 * BodyStats.DAY_MS) return null
        val xs = recent.map { (it.timestamp - first).toDouble() / BodyStats.DAY_MS }
        val ys = recent.map { it.weightKg.toDouble() }
        val mx = xs.average()
        val my = ys.average()
        val num = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) }
        val den = xs.sumOf { (it - mx) * (it - mx) }
        if (den == 0.0) return null
        return (num / den).toFloat()
    }

    /**
     * Days until [target] at the current weight trend, or null when there is no trend
     * or the trend moves away from the target.
     */
    fun daysToWeightTarget(weights: List<WeightEntry>, current: Float, target: Float, now: Long): Int? {
        val slope = weightSlopePerDay(weights, now) ?: return null
        val remaining = target - current
        if (abs(remaining) < 0.05f) return 0
        if (slope == 0f || (remaining < 0) != (slope < 0)) return null
        val days = remaining / slope
        return if (days > 3 * 365) null else kotlin.math.ceil(days - 1e-3f).toInt()
    }
}
