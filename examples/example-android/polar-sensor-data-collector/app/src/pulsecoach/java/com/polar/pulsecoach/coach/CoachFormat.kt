package com.polar.pulsecoach.coach

import com.polar.pulsecoach.goals.Goal
import com.polar.pulsecoach.goals.GoalType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Number and text formatting for Coach messages. Fixed locale so answers are testable. */
internal object CoachFormat {
    private val DATE = DateTimeFormatter.ofPattern("d MMM", Locale.US)

    fun num(v: Float, decimals: Int = 1): String =
        if (decimals == 0) v.roundToInt().toString() else String.format(Locale.US, "%.${decimals}f", v)

    /** "+0.4", "−1.2", "±0.0" (true minus sign, as in the design). */
    fun signed(v: Float, decimals: Int = 1): String {
        val s = num(abs(v), decimals)
        val zero = s.all { it == '0' || it == '.' }
        return when {
            zero -> "±$s"
            v > 0 -> "+$s"
            else -> "−$s"
        }
    }

    fun date(d: LocalDate): String = d.format(DATE)

    fun days(n: Long): String = if (n == 1L) "1 day" else "$n days"

    /** "weight goal (82.0 kg)". */
    fun goal(goal: Goal): String = goalName(goal.type) + " goal (" + value(goal.target, goal.type) + ")"

    fun goalName(type: GoalType): String = when (type) {
        GoalType.SESSIONS_PER_WEEK -> "sessions"
        GoalType.ZONE_MINUTES_PER_WEEK -> "zone-minutes"
        GoalType.WEIGHT -> "weight"
        GoalType.BODY_FAT -> "body-fat"
        GoalType.WAIST -> "waist"
        GoalType.RESTING_HR -> "resting-HR"
    }

    fun value(v: Float, type: GoalType): String =
        num(v, type.decimals) + if (type.unit == "%") " %" else " ${type.unit}"
}
