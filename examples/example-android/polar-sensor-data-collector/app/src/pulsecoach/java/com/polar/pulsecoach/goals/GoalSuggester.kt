package com.polar.pulsecoach.goals

import com.polar.pulsecoach.body.BodyStats
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Rule-based goal suggestions for the "Suggested by Coach" card. Each rule looks at the
 * user's data and goals and may propose one goal. Rules run in order; the first one that
 * fires and wasn't dismissed in the last [SNOOZE_DAYS] days wins.
 *
 * Rules that need Verity Sense data (Zone 2 time, resting HR trends) are added with the
 * device steps.
 */
object GoalSuggester {

    const val SNOOZE_DAYS = 14

    private const val HEALTHY_BMI = 24.9f
    /** Sustainable loss rate used for suggested deadlines. */
    private const val KG_PER_WEEK = 0.5f

    fun suggest(
        metrics: GoalMetrics,
        goals: List<Goal>,
        dismissedAt: Map<String, Long>,
        now: Long
    ): GoalSuggestion? {
        val has = goals.map { it.type }.toSet()
        val candidates = listOfNotNull(
            weightFromBmi(metrics).takeIf { GoalType.WEIGHT !in has },
            waistFromHeight(metrics).takeIf { GoalType.WAIST !in has },
            weeklySessions().takeIf { GoalType.SESSIONS_PER_WEEK !in has }
        )
        return candidates.firstOrNull { s ->
            val at = dismissedAt[s.id] ?: return@firstOrNull true
            now - at >= SNOOZE_DAYS * BodyStats.DAY_MS
        }
    }

    /** BMI 25 or more: aim for 5 % less weight, or a healthy BMI if that is closer. */
    internal fun weightFromBmi(m: GoalMetrics): GoalSuggestion? {
        val w = m.weightKg ?: return null
        val h = m.heightCm ?: return null
        val bmi = BodyStats.bmi(w, h) ?: return null
        if (bmi < 25f) return null
        val healthy = HEALTHY_BMI * (h / 100f) * (h / 100f)
        val target = roundHalf(max(w * 0.95f, healthy))
        val weeks = ceil((w - target) / KG_PER_WEEK).toInt().coerceIn(4, 24)
        return GoalSuggestion(
            id = "weight-bmi",
            type = GoalType.WEIGHT,
            target = target,
            deadlineWeeks = weeks,
            reason = "Your BMI is ${one(bmi)}. Losing about 5 % of body weight is a realistic first step " +
                "and already helps blood pressure and resting HR. At 0.5 kg a week that's about $weeks weeks."
        )
    }

    /** Waist at half your height or more: bring it back under 0.5. */
    internal fun waistFromHeight(m: GoalMetrics): GoalSuggestion? {
        val waist = m.waistCm ?: return null
        val h = m.heightCm ?: return null
        val ratio = waist / h
        if (ratio < 0.5f) return null
        val target = max(h * 0.5f, waist - 5f).roundToInt().toFloat().let { if (it >= waist) waist - 1f else it }
        return GoalSuggestion(
            id = "waist-height",
            type = GoalType.WAIST,
            target = target,
            deadlineWeeks = 12,
            reason = "Your waist is ${String.format(Locale.getDefault(), "%.2f", ratio)} of your height. " +
                "Keeping it under ${one(0.5f)} lowers heart and metabolic risk."
        )
    }

    internal fun weeklySessions() = GoalSuggestion(
        id = "sessions-3",
        type = GoalType.SESSIONS_PER_WEEK,
        target = 3f,
        reason = "A weekly session target is the easiest habit to keep. Every session your Verity Sense records counts toward it."
    )

    private fun roundHalf(v: Float) = (v * 2).roundToInt() / 2f
    private fun one(v: Float) = String.format(Locale.getDefault(), "%.1f", v)
}
