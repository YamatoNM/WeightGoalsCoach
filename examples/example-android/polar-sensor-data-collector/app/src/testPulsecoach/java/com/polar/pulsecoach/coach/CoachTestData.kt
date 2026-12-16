package com.polar.pulsecoach.coach

import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.body.BodyData
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.Measurement
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.body.PhotoCheckIn
import com.polar.pulsecoach.body.WeightEntry
import com.polar.pulsecoach.goals.Goal
import com.polar.pulsecoach.goals.GoalRepository
import com.polar.pulsecoach.goals.GoalsData
import java.time.LocalDate
import java.time.ZoneOffset

/** Builders for Coach tests. "Today" is 2026-12-16, midday UTC. */
object CoachTestData {
    val TODAY: LocalDate = LocalDate.parse("2026-12-16")
    val NOW: Long = TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    fun daysAgo(d: Int): Long = NOW - d * BodyStats.DAY_MS
    fun epochDayIn(d: Int): Long = TODAY.plusDays(d.toLong()).toEpochDay()

    private var id = 0L

    /** Weigh-ins as (days ago, kg) or (days ago, kg, body fat %). */
    fun weights(vararg e: Pair<Int, Float>) = e.map { (d, kg) -> WeightEntry(++id, daysAgo(d), kg, null) }
    fun weigh(daysAgo: Int, kg: Float, bf: Float? = null) = WeightEntry(++id, daysAgo(daysAgo), kg, bf)
    fun measure(site: MeasurementSite, daysAgo: Int, cm: Float) = Measurement(++id, site, cm, daysAgo(daysAgo))
    fun checkIn(daysAgo: Int) = PhotoCheckIn(++id, daysAgo(daysAgo), emptyMap())

    fun profile(
        heightCm: Float? = 180f,
        age: Int? = 30,
        name: String = "Alex Example"
    ) = UserProfile(email = "a@example.com", name = name, heightCm = heightCm, age = age, coachDataConsent = true, profileCompleted = true)

    fun ctx(
        profile: UserProfile = profile(),
        weights: List<WeightEntry> = emptyList(),
        measurements: List<Measurement> = emptyList(),
        checkIns: List<PhotoCheckIn> = emptyList(),
        goals: List<Goal> = emptyList(),
        restingHr: Float? = null,
        restingHrBaseline: Float? = null
    ): CoachContext {
        val body = BodyData(profile, weights, measurements, checkIns)
        return CoachContext.of(body, GoalsData(goals, GoalRepository.metricsOf(body), emptyMap()), NOW, ZoneOffset.UTC)
            .copy(restingHr = restingHr, restingHrBaseline = restingHrBaseline)
    }
}
