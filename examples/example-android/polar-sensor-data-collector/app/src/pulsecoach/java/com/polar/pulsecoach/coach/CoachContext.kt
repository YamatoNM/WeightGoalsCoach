package com.polar.pulsecoach.coach

import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.body.BodyData
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.Measurement
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.body.PhotoCheckIn
import com.polar.pulsecoach.body.WeightEntry
import com.polar.pulsecoach.goals.Goal
import com.polar.pulsecoach.goals.GoalMetrics
import com.polar.pulsecoach.goals.GoalRepository
import com.polar.pulsecoach.goals.GoalsData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Everything the Coach rules may look at, as one immutable snapshot. Built only when the
 * user turned on [UserProfile.coachDataConsent].
 *
 * Device data is added as nullable fields at the end: a rule that needs them returns no
 * insight while they are null, so new device fields and rules never change existing ones.
 */
data class CoachContext(
    val profile: UserProfile,
    val weights: List<WeightEntry>,
    val measurements: List<Measurement>,
    val checkIns: List<PhotoCheckIn>,
    val goals: List<Goal>,
    val metrics: GoalMetrics,
    /** Goal-suggestion id → when the user pressed "Not now" on Goals. */
    val dismissedSuggestions: Map<String, Long>,
    val now: Long,
    val zone: ZoneId = ZoneId.systemDefault(),

    // TODO(device layer): fill these from the Verity Sense repositories in `device/`
    //  (resting HR, PPI → RMSSD, recorded sessions, zone minutes) once they store data.
    /** Latest morning resting HR, bpm. */
    val restingHr: Float? = null,
    /** 28-day average resting HR, bpm. */
    val restingHrBaseline: Float? = null,
    /** Latest HRV (RMSSD), ms. */
    val rmssdMs: Float? = null,
    /** 14-day average RMSSD, ms. */
    val rmssdBaselineMs: Float? = null,
    /** Minutes per HR zone (1–5) this week. */
    val zoneMinutesThisWeek: Map<Int, Float>? = null,
    val sessionsThisWeek: Int? = null,
    val lastSessionAt: Long? = null
) {
    val today: LocalDate get() = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    val latestWeight: WeightEntry? get() = BodyStats.latest(weights)
    val latestMeasurements: Map<MeasurementSite, Measurement> get() = BodyStats.latestMeasurements(measurements)
    val heightCm: Float? get() = profile.heightCm?.takeIf { it > 0f }

    /** Average weight over the last [days] days, or null with fewer than [minEntries] weigh-ins. */
    fun weightAverage(days: Int, minEntries: Int = 1): Float? {
        val recent = weights.filter { it.timestamp > now - days * BodyStats.DAY_MS && it.timestamp <= now }
        if (recent.size < minEntries) return null
        return recent.map { it.weightKg }.average().toFloat()
    }

    /** Whole days since [timestamp]. */
    fun daysSince(timestamp: Long): Long = (now - timestamp) / BodyStats.DAY_MS

    companion object {
        fun of(body: BodyData, goals: GoalsData?, now: Long, zone: ZoneId = ZoneId.systemDefault()) = CoachContext(
            profile = body.profile,
            weights = body.weights,
            measurements = body.measurements,
            checkIns = body.checkIns,
            goals = goals?.goals.orEmpty(),
            metrics = goals?.metrics ?: GoalRepository.metricsOf(body),
            dismissedSuggestions = goals?.dismissedAt.orEmpty(),
            now = now,
            zone = zone
        )
    }
}
