package com.polar.pulsecoach.goals

import com.polar.pulsecoach.body.WeightEntry

/** How a goal is measured. */
enum class GoalKind {
    /** Count something every week (Monday–Sunday), e.g. sessions. Resets each week. */
    WEEKLY,
    /** Move one value from where it started to a target, e.g. weight. */
    TARGET
}

/** Where a goal's current value comes from. */
enum class GoalSource {
    /** The manual Body log (weigh-ins, tape measurements). Works today. */
    BODY_LOG,
    /** Verity Sense data. Tracked once the device screens record sessions and HR. */
    DEVICE
}

enum class GoalType(
    val kind: GoalKind,
    val source: GoalSource,
    val label: String,
    val unit: String,
    val range: ClosedFloatingPointRange<Float>,
    /** Decimal places for target and current values. */
    val decimals: Int
) {
    SESSIONS_PER_WEEK(GoalKind.WEEKLY, GoalSource.DEVICE, "Sessions a week", "sessions", 1f..14f, 0),
    ZONE_MINUTES_PER_WEEK(GoalKind.WEEKLY, GoalSource.DEVICE, "Zone minutes a week", "min", 10f..1000f, 0),
    WEIGHT(GoalKind.TARGET, GoalSource.BODY_LOG, "Body weight", "kg", 30f..300f, 1),
    BODY_FAT(GoalKind.TARGET, GoalSource.BODY_LOG, "Body fat", "%", 3f..60f, 1),
    WAIST(GoalKind.TARGET, GoalSource.BODY_LOG, "Waist", "cm", 40f..200f, 1),
    RESTING_HR(GoalKind.TARGET, GoalSource.DEVICE, "Resting HR", "bpm", 30f..100f, 0);

    companion object {
        fun fromId(id: String): GoalType? = values().firstOrNull { it.name == id }
    }
}

/**
 * A user goal. [startValue] is the value when the goal was set (TARGET goals only; null
 * when there was no data yet). [zone] is the HR zone for [GoalType.ZONE_MINUTES_PER_WEEK].
 * [deadlineEpochDay] is a [java.time.LocalDate.toEpochDay], or null for no deadline.
 */
data class Goal(
    val id: Long,
    val type: GoalType,
    val target: Float,
    val zone: Int? = null,
    val startValue: Float? = null,
    val createdAt: Long,
    val deadlineEpochDay: Long? = null
)

/**
 * Latest values goals are measured against. The device values stay null until the
 * Verity Sense steps (sessions, HR) store data; goals that need them show "waiting".
 */
data class GoalMetrics(
    val heightCm: Float? = null,
    val weightKg: Float? = null,
    val bodyFatPercent: Float? = null,
    val waistCm: Float? = null,
    val weights: List<WeightEntry> = emptyList(),
    val restingHr: Float? = null,
    val sessionsThisWeek: Int? = null,
    /** Minutes per HR zone (1–5) this week. */
    val zoneMinutesThisWeek: Map<Int, Float>? = null
)

/** Where a goal stands right now. [current] is null while there is no data. */
data class GoalStatus(
    val current: Float?,
    /** 0..1 */
    val progress: Float,
    val reached: Boolean
)

/** A goal the Coach rules propose. [id] is stable so "Not now" can be remembered. */
data class GoalSuggestion(
    val id: String,
    val type: GoalType,
    val target: Float,
    val zone: Int? = null,
    val deadlineWeeks: Int? = null,
    val reason: String
)
