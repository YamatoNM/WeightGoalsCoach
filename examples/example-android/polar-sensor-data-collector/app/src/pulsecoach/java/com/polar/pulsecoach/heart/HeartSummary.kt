package com.polar.pulsecoach.heart

import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import java.time.LocalDate
import java.time.ZoneId

/**
 * Heart numbers for the Coach and the Today screen, from stored HR, recorded sessions and
 * HRV checks. Every field is null when there is no data for it.
 */
data class HeartSummary(
    /** Resting HR of today, else the latest of the previous week. */
    val restingHr: Float?,
    /** Average of the daily resting HR over the [RESTING_BASELINE_DAYS] days before today. */
    val restingHrBaseline: Float?,
    /** Latest HRV check. */
    val rmssdMs: Float?,
    /** Average of the daily HRV checks in the [HrvBaseline.WINDOW_DAYS] days before the latest. */
    val rmssdBaselineMs: Float?,
    /** Minutes per zone 1–5 this Monday–Sunday week; null without max HR in the profile or without HR data. */
    val zoneMinutesThisWeek: Map<Int, Float>?,
    /** Minutes per zone 1–5 today; same rules. */
    val zoneMinutesToday: Map<Int, Float>?,
    val sessionsThisWeek: Int?,
    val lastSessionAt: Long?
) {
    companion object {
        const val RESTING_BASELINE_DAYS = 28
        /** Days with a resting HR needed for a baseline. */
        const val MIN_BASELINE_DAYS = 3

        /** How far back [of] needs [samples]: the baseline window plus today. */
        fun samplesFrom(today: LocalDate, zone: ZoneId): Long =
            minOf(HeartCharts.startOf(today.minusDays(RESTING_BASELINE_DAYS.toLong()), zone), HeartStats.weekBounds(today, zone).first)

        fun of(
            samples: List<HrPoint>,
            sessionStarts: List<Long>,
            hrv: List<HrvResult>,
            zones: List<HeartRateZone>,
            now: Long,
            zone: ZoneId
        ): HeartSummary {
            val today = HeartStats.dayOf(now, zone)
            val hasHr = samples.any { it.bpm in HeartStats.PLAUSIBLE_BPM }
            val baselineDays = HeartCharts.dailyResting(samples, today.minusDays(1), zone, RESTING_BASELINE_DAYS).mapNotNull { it.value }
            val week = HeartStats.weekBounds(today, zone)
            val todayStart = HeartCharts.startOf(today, zone)
            val zoneData = hasHr && zones.isNotEmpty()
            val latestHrv = HrvBaseline.latest(hrv, zone)
            return HeartSummary(
                restingHr = if (hasHr) HeartStats.latestRestingHr(samples, today, zone) else null,
                restingHrBaseline = baselineDays.takeIf { it.size >= MIN_BASELINE_DAYS }?.average()?.toFloat(),
                rmssdMs = latestHrv?.first?.rmssdMs,
                rmssdBaselineMs = latestHrv?.second?.baselineMs,
                zoneMinutesThisWeek = if (zoneData) HeartStats.minutesInZones(samples.filter { it.timestamp in week }, zones) else null,
                zoneMinutesToday = if (zoneData) HeartStats.minutesInZones(samples.filter { it.timestamp >= todayStart }, zones) else null,
                sessionsThisWeek = if (sessionStarts.isEmpty() && !hasHr) null else HeartStats.sessionsInWeek(sessionStarts, today, zone),
                lastSessionAt = sessionStarts.maxOrNull()
            )
        }
    }
}
