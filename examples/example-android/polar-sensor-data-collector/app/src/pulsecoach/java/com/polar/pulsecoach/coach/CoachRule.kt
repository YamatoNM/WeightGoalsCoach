package com.polar.pulsecoach.coach

import com.polar.pulsecoach.goals.GoalSuggestion

/**
 * One pattern the Coach checks. A rule reads the [CoachContext] (current values and their
 * history) and returns zero or more insights. Rules are pure and independent: adding one
 * never changes what another returns.
 */
fun interface CoachRule {
    fun evaluate(ctx: CoachContext): List<CoachInsight>
}

enum class InsightKind {
    /** Something moving the wrong way, or a risk. */
    WARNING,
    /** Good news: on pace, trending the right way, goal reached. */
    PROGRESS,
    /** Something to do: log, measure, take photos. */
    NUDGE,
    /** Neutral status. */
    INFO
}

/**
 * A finding of one rule. [priority] orders insights (higher first, 0–100, see [Priority]).
 * [evidence] is the short line of numbers that backs [message].
 */
data class CoachInsight(
    val id: String,
    val priority: Int,
    val kind: InsightKind,
    val title: String,
    val message: String,
    val evidence: String,
    /** Set when the insight proposes a goal (from [com.polar.pulsecoach.goals.GoalSuggester]). */
    val suggestion: GoalSuggestion? = null
)

object Priority {
    const val URGENT = 90
    const val HIGH = 70
    const val MEDIUM = 50
    const val LOW = 30
    const val STATUS = 10
}
