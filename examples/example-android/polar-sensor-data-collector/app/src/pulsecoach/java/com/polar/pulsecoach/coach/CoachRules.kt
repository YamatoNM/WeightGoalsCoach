package com.polar.pulsecoach.coach

import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.coach.CoachFormat.date
import com.polar.pulsecoach.coach.CoachFormat.days
import com.polar.pulsecoach.coach.CoachFormat.num
import com.polar.pulsecoach.coach.CoachFormat.signed
import com.polar.pulsecoach.coach.CoachFormat.value
import com.polar.pulsecoach.goals.GoalKind
import com.polar.pulsecoach.goals.GoalMath
import com.polar.pulsecoach.goals.GoalSource
import com.polar.pulsecoach.goals.GoalSuggester
import com.polar.pulsecoach.goals.GoalType
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs

/** The rules the Coach runs, in no particular order (insights are sorted by priority). */
object CoachRules {
    val default: List<CoachRule> = listOf(
        WeightTrendRule,
        WeightLossRateRule,
        BodyFatChangeRule,
        WaistToHeightRule,
        GoalPaceRule,
        LoggingStalledRule,
        MeasurementsDueRule,
        PhotoCheckInRule,
        ProfileGapsRule,
        GoalSuggestionRule,
        // Device rules: silent until the device layer fills the context's device fields.
        RestingHrTrendRule
    )
}

/** +1 when [target] is above [current], −1 when below, 0 at the target. */
private fun direction(current: Float, target: Float): Int = when {
    target > current + 0.05f -> 1
    target < current - 0.05f -> -1
    else -> 0
}

/**
 * Weight: 7-day average against the 28-day average. Needs 2 weigh-ins in the last week and 4
 * in the last 4 weeks, spread over at least 2 weeks. Compared with the weight goal if any.
 */
object WeightTrendRule : CoachRule {
    const val MIN_DIFF_KG = 0.3f

    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val avg7 = ctx.weightAverage(7, minEntries = 2) ?: return emptyList()
        val avg28 = ctx.weightAverage(28, minEntries = 4) ?: return emptyList()
        val oldest = ctx.weights.filter { it.timestamp > ctx.now - 28 * BodyStats.DAY_MS }.minOf { it.timestamp }
        if (ctx.daysSince(oldest) < 14) return emptyList()

        val diff = avg7 - avg28
        val evidence = "7-day avg ${num(avg7)} kg vs 28-day avg ${num(avg28)} kg (${signed(diff)} kg)"
        val goal = ctx.goals.firstOrNull { it.type == GoalType.WEIGHT }
        val current = ctx.latestWeight?.weightKg
        val wanted = if (goal != null && current != null) direction(current, goal.target) else 0
        val moving = if (abs(diff) < MIN_DIFF_KG) 0 else if (diff > 0) 1 else -1
        val word = if (diff < 0) "down" else "up"

        val insight = when {
            moving == 0 -> CoachInsight(
                "weight-trend", Priority.STATUS + 5, InsightKind.INFO, "Weight is steady",
                if (wanted != 0) "Your weight has held steady for a week. To move toward ${num(goal!!.target)} kg, the weekly average has to start shifting."
                else "Your weight has held steady: this week's average matches the last four weeks.",
                evidence
            )
            wanted == 0 -> CoachInsight(
                "weight-trend", Priority.LOW, InsightKind.INFO, "Weight trending $word",
                "This week's average is ${num(abs(diff))} kg $word on your 4-week average.", evidence
            )
            moving == wanted -> CoachInsight(
                "weight-trend", Priority.MEDIUM, InsightKind.PROGRESS, "Weight moving toward your goal",
                "This week's average is ${num(abs(diff))} kg $word on your 4-week average, the right way for your ${num(goal!!.target)} kg goal.",
                evidence
            )
            else -> CoachInsight(
                "weight-trend", Priority.HIGH, InsightKind.WARNING, "Weight drifting from your goal",
                "This week's average is ${num(abs(diff))} kg $word on your 4-week average, away from your ${num(goal!!.target)} kg goal. One week is noise; two in a row is a pattern.",
                evidence
            )
        }
        return listOf(insight)
    }
}

/** Losing more than 1 % of body weight a week (4-week trend line) costs muscle. */
object WeightLossRateRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val slope = GoalMath.weightSlopePerDay(ctx.weights, ctx.now) ?: return emptyList()
        val current = ctx.latestWeight?.weightKg ?: return emptyList()
        val perWeek = slope * 7
        if (perWeek >= -0.01f * current) return emptyList()
        return listOf(
            CoachInsight(
                "weight-rate", Priority.HIGH + 5, InsightKind.WARNING, "Losing weight fast",
                "You're losing about ${num(-perWeek)} kg a week, more than 1 % of your body weight. " +
                    "Faster loss tends to cost muscle; aim for 0.5–1 % a week and keep protein up.",
                "4-week trend ${signed(perWeek)} kg/week at ${num(current)} kg"
            )
        )
    }
}

/** Body fat against about a month ago, and whether lean mass held while weight dropped. */
object BodyFatChangeRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val change = BodyStats.bodyFatChangeVsLastMonth(ctx.weights) ?: return emptyList()
        val latest = BodyStats.latestBodyFat(ctx.weights) ?: return emptyList()
        val base = ctx.weights.firstOrNull { it.timestamp == change.sinceTimestamp && it.bodyFatPercent != null } ?: return emptyList()
        val since = date(Instant.ofEpochMilli(base.timestamp).atZone(ctx.zone).toLocalDate())
        val leanNow = latest.weightKg * (1 - latest.bodyFatPercent!! / 100f)
        val leanThen = base.weightKg * (1 - base.bodyFatPercent!! / 100f)
        val leanDelta = leanNow - leanThen
        val evidence = "Body fat ${num(base.bodyFatPercent)} % → ${num(latest.bodyFatPercent)} % since $since · lean mass ${signed(leanDelta)} kg"

        if (latest.weightKg < base.weightKg - 0.5f && leanDelta <= -1f) {
            return listOf(
                CoachInsight(
                    "lean-mass", Priority.HIGH, InsightKind.WARNING, "Some of the loss is lean mass",
                    "You're down ${num(base.weightKg - latest.weightKg)} kg, but about ${num(-leanDelta)} kg of it looks like lean mass. " +
                        "Strength work twice a week and enough protein help keep muscle.",
                    evidence
                )
            )
        }
        if (abs(change.delta) < 0.5f) return emptyList()
        val goal = ctx.goals.firstOrNull { it.type == GoalType.BODY_FAT }
        return if (change.delta < 0) listOf(
            CoachInsight(
                "body-fat-change", Priority.MEDIUM, InsightKind.PROGRESS, "Body fat down ${num(-change.delta)} %",
                "Body fat is ${num(-change.delta)} percentage points lower than a month ago" +
                    (goal?.let { ", ${num(abs(latest.bodyFatPercent - it.target))} to go to your ${num(it.target)} % goal." } ?: "."),
                evidence
            )
        ) else listOf(
            CoachInsight(
                "body-fat-change", Priority.MEDIUM + 5, InsightKind.WARNING, "Body fat up ${num(change.delta)} %",
                "Body fat is ${num(change.delta)} percentage points higher than a month ago. Check it on the same scale, same time of day, before reading too much into it.",
                evidence
            )
        )
    }
}

/** Waist at half the height or more is a heart and metabolic risk marker. */
object WaistToHeightRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val waist = ctx.latestMeasurements[MeasurementSite.WAIST]?.valueCm ?: return emptyList()
        val h = ctx.heightCm ?: return emptyList()
        val ratio = waist / h
        val change = BodyStats.measurementChange(ctx.measurements, MeasurementSite.WAIST)
        val evidence = "Waist ${num(waist)} cm / height ${num(h, 0)} cm = ${num(ratio, 2)}" +
            (change?.let { " · ${signed(it)} cm since last" } ?: "")
        if (ratio < 0.5f) {
            return listOf(
                CoachInsight(
                    "waist-height", Priority.STATUS, InsightKind.INFO, "Waist-to-height in range",
                    "Your waist is under half your height, the range linked with lower heart and metabolic risk.", evidence
                )
            )
        }
        val hasGoal = ctx.goals.any { it.type == GoalType.WAIST }
        return listOf(
            CoachInsight(
                "waist-height", if (hasGoal) Priority.LOW else Priority.MEDIUM, InsightKind.NUDGE, "Waist-to-height is ${num(ratio, 2)}",
                "Your waist is ${num(ratio, 2)} of your height. Under 0.5 means ${num(waist - h * 0.5f)} cm less" +
                    if (hasGoal) ", which your waist goal is working on." else ".",
                evidence
            )
        )
    }
}

/** Target goals: reached, overdue, close to the deadline, and weight pace against the deadline. */
object GoalPaceRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> = ctx.goals
        .filter { it.type.kind == GoalKind.TARGET }
        .mapNotNull { goal ->
            val status = GoalMath.evaluate(goal, ctx.metrics)
            val cur = status.current ?: return@mapNotNull null
            val type = goal.type
            val name = CoachFormat.goalName(type)
            val left = abs(goal.target - cur)
            val leftText = value(left, type)
            if (status.reached) {
                return@mapNotNull CoachInsight(
                    "goal-${goal.id}", Priority.HIGH - 5, InsightKind.PROGRESS, "Goal reached",
                    "You reached your ${CoachFormat.goal(goal)}. Keep logging to hold it, or set the next one.",
                    "Now ${value(cur, type)}" + (goal.startValue?.let { ", started at ${value(it, type)}" } ?: "")
                )
            }
            val deadline = goal.deadlineEpochDay ?: return@mapNotNull null
            val daysLeft = deadline - ctx.today.toEpochDay()
            val by = date(LocalDate.ofEpochDay(deadline))
            if (daysLeft < 0) {
                return@mapNotNull CoachInsight(
                    "goal-${goal.id}", Priority.HIGH, InsightKind.WARNING, "Goal past its deadline",
                    "Your ${CoachFormat.goal(goal)} was due $by and is $leftText away. Set a new date on Goals so the pace means something again.",
                    "Now ${value(cur, type)} · deadline $by (${days(-daysLeft)} ago)"
                )
            }
            if (type == GoalType.WEIGHT) {
                val weeksLeft = (daysLeft.coerceAtLeast(1)) / 7f
                val needed = left / weeksLeft
                val eta = GoalMath.daysToWeightTarget(ctx.weights, cur, goal.target, ctx.now)
                val slope = GoalMath.weightSlopePerDay(ctx.weights, ctx.now)
                val evidence = "${num(left)} kg to go · ${days(daysLeft)} left · needs ${num(needed, 2)} kg/week" +
                    (slope?.let { " · trend ${signed(it * 7, 2)} kg/week" } ?: "")
                return@mapNotNull when {
                    slope == null -> null
                    eta == null -> CoachInsight(
                        "goal-${goal.id}", Priority.HIGH, InsightKind.WARNING, "Weight goal off track",
                        "Your 4-week trend is moving away from $by's ${num(goal.target)} kg target.", evidence
                    )
                    eta > daysLeft -> CoachInsight(
                        "goal-${goal.id}", Priority.MEDIUM + 10, InsightKind.NUDGE, "Behind pace for $by",
                        "At your current pace you'd reach ${num(goal.target)} kg in about ${days(eta.toLong())}, after the $by deadline.", evidence
                    )
                    else -> CoachInsight(
                        "goal-${goal.id}", Priority.MEDIUM - 5, InsightKind.PROGRESS, "On pace for $by",
                        "At your current pace you'd reach ${num(goal.target)} kg in about ${days(eta.toLong())}, before the deadline.", evidence
                    )
                }
            }
            if (daysLeft <= 14) CoachInsight(
                "goal-${goal.id}", Priority.MEDIUM + 5, InsightKind.NUDGE, "${days(daysLeft).replaceFirstChar { it.uppercase() }} left",
                "Your $name goal is due $by and is $leftText away.",
                "Now ${value(cur, type)} · target ${value(goal.target, type)} · due $by"
            ) else null
        }
}

/** No weigh-in for a week (or never), weighted up when a Body-log goal depends on it. */
object LoggingStalledRule : CoachRule {
    const val STALE_DAYS = 7

    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val needsWeighIns = ctx.goals.any { it.type == GoalType.WEIGHT || it.type == GoalType.BODY_FAT }
        val latest = ctx.latestWeight
        if (latest == null) {
            return listOf(
                CoachInsight(
                    "log-weight", if (needsWeighIns) Priority.HIGH else Priority.LOW, InsightKind.NUDGE, "Log your first weigh-in",
                    "I have no weigh-ins yet, so I can't see trends. Log one on the Body tab; two or three a week is enough.",
                    "0 weigh-ins logged"
                )
            )
        }
        val since = ctx.daysSince(latest.timestamp)
        if (since < STALE_DAYS) return emptyList()
        val in28 = ctx.weights.count { it.timestamp > ctx.now - 28 * BodyStats.DAY_MS }
        return listOf(
            CoachInsight(
                "log-weight", (if (needsWeighIns) Priority.MEDIUM + 10 else Priority.MEDIUM - 10), InsightKind.NUDGE,
                "No weigh-in for ${days(since)}",
                "Trends need fresh data" + (if (needsWeighIns) " and your goal tracks from the Body log" else "") +
                    ". Weigh in on your next morning, same time and conditions as before.",
                "Last weigh-in ${date(Instant.ofEpochMilli(latest.timestamp).atZone(ctx.zone).toLocalDate())} · $in28 in the last 28 days"
            )
        )
    }
}

/** Waist (and the other sites) every 4 weeks once the user measures or has a waist goal. */
object MeasurementsDueRule : CoachRule {
    const val DUE_DAYS = 28

    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val waistGoal = ctx.goals.any { it.type == GoalType.WAIST }
        val last = ctx.measurements.maxByOrNull { it.timestamp }
        if (last == null) {
            return if (waistGoal) listOf(
                CoachInsight(
                    "measure", Priority.MEDIUM + 5, InsightKind.NUDGE, "Measure your waist",
                    "Your waist goal has no measurement yet. Add one on the Body tab's body map.", "0 measurements logged"
                )
            ) else emptyList()
        }
        val since = ctx.daysSince(last.timestamp)
        if (since < DUE_DAYS) return emptyList()
        return listOf(
            CoachInsight(
                "measure", if (waistGoal) Priority.MEDIUM else Priority.LOW, InsightKind.NUDGE, "Time to measure",
                "Your last tape measurements are ${days(since)} old. Once a month shows change that the scale misses.",
                "Last measured ${date(Instant.ofEpochMilli(last.timestamp).atZone(ctx.zone).toLocalDate())} (${last.site.displayName.lowercase()})"
            )
        )
    }
}

/** Progress photos at the interval the user chose on Body (default 4 weeks). */
object PhotoCheckInRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val weeks = ctx.profile.photoReminderWeeks ?: BodyStats.DEFAULT_PHOTO_WEEKS
        val daysUntil = BodyStats.daysUntilNextPhotos(ctx.checkIns, weeks, ctx.today, ctx.zone)
        return when {
            daysUntil == null -> if (ctx.weights.size >= 3) listOf(
                CoachInsight(
                    "photos", Priority.LOW - 10, InsightKind.NUDGE, "Take your first progress photos",
                    "Photos show changes the scale doesn't. Front, side and back, same light each time.",
                    "No photo check-ins yet · reminder every $weeks weeks"
                )
            ) else emptyList()
            daysUntil <= 0 -> listOf(
                CoachInsight(
                    "photos", Priority.LOW + 5, InsightKind.NUDGE, "Photo check-in due",
                    "It's been $weeks weeks since your last progress photos. Take a new set on the Body tab.",
                    BodyStats.nextPhotosLabel(daysUntil) + " · " + CoachFormat.count(ctx.checkIns.size, "check-in") + " so far"
                )
            )
            else -> emptyList()
        }
    }
}

/** Missing height or age limits what the Coach can calculate. */
object ProfileGapsRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val missing = listOfNotNull(
            "height".takeIf { ctx.heightCm == null },
            "age".takeIf { ctx.profile.age == null && ctx.profile.maxHrOverride == null }
        )
        if (missing.isEmpty()) return emptyList()
        return listOf(
            CoachInsight(
                "profile", Priority.MEDIUM - 5, InsightKind.NUDGE, "Complete your profile",
                "Add your ${missing.joinToString(" and ")} in Settings. Height unlocks BMI and waist-to-height; age sets your HR zones.",
                "Missing: ${missing.joinToString(", ")}"
            )
        )
    }
}

/** The "Suggested by Coach" goal from Goals, reused as-is. */
object GoalSuggestionRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val s = GoalSuggester.suggest(ctx.metrics, ctx.goals, ctx.dismissedSuggestions, ctx.now) ?: return emptyList()
        val target = if (s.type.kind == GoalKind.WEEKLY) num(s.target, 0) + " " + s.type.unit + " a week" else value(s.target, s.type)
        return listOf(
            CoachInsight(
                "suggest-${s.id}", Priority.LOW, InsightKind.INFO, "Suggested goal: ${s.type.label.lowercase()} $target",
                s.reason,
                "From your ${if (s.type.source == GoalSource.DEVICE) "training plan" else "Body log"}" +
                    (s.deadlineWeeks?.let { " · ${it} weeks" } ?: ""),
                suggestion = s
            )
        )
    }
}

/**
 * Device rule: morning resting HR against its 28-day baseline. Returns nothing until the
 * device layer fills [CoachContext.restingHr] and [CoachContext.restingHrBaseline].
 */
object RestingHrTrendRule : CoachRule {
    override fun evaluate(ctx: CoachContext): List<CoachInsight> {
        val rhr = ctx.restingHr ?: return emptyList()
        val base = ctx.restingHrBaseline ?: return emptyList()
        val diff = rhr - base
        val evidence = "Resting HR ${num(rhr, 0)} bpm vs 28-day avg ${num(base, 0)} bpm (${signed(diff, 0)})"
        return when {
            diff >= 5f -> listOf(
                CoachInsight(
                    "resting-hr", Priority.URGENT, InsightKind.WARNING, "Resting HR is up",
                    "Your resting HR is ${num(diff, 0)} bpm above your average, a sign of fatigue, stress or illness. Keep today easy.",
                    evidence
                )
            )
            diff <= -3f -> listOf(
                CoachInsight(
                    "resting-hr", Priority.MEDIUM, InsightKind.PROGRESS, "Resting HR is down",
                    "Your resting HR is ${num(-diff, 0)} bpm under your average. You're recovered.", evidence
                )
            )
            else -> emptyList()
        }
    }
}
