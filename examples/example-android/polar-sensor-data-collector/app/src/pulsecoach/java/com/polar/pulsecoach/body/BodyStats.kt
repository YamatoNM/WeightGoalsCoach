package com.polar.pulsecoach.body

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Pure calculations behind the Body screen. Entry lists may come in any order.
 * Kept free of Android so they are unit-tested directly (and reused by Coach later).
 */
object BodyStats {
    const val DAY_MS = 24L * 60 * 60 * 1000
    /** A new photo goes into the latest check-in if that one started at most this long ago. */
    const val CHECK_IN_WINDOW_MS = 3 * DAY_MS
    const val DEFAULT_PHOTO_WEEKS = 4
    val PHOTO_WEEK_OPTIONS = listOf(2, 4, 8)

    fun latest(entries: List<WeightEntry>): WeightEntry? = entries.maxByOrNull { it.timestamp }

    /** Most recent body fat value, from any entry that has one. */
    fun latestBodyFat(entries: List<WeightEntry>): WeightEntry? =
        entries.filter { it.bodyFatPercent != null }.maxByOrNull { it.timestamp }

    /**
     * Weight change of the latest entry against the oldest entry of the previous [days] days.
     * Null when there is nothing to compare with.
     */
    fun weightChange(entries: List<WeightEntry>, days: Int = 30): Change? {
        val latest = latest(entries) ?: return null
        val since = latest.timestamp - days * DAY_MS
        val base = entries
            .filter { it.id != latest.id && it.timestamp >= since && it.timestamp < latest.timestamp }
            .minByOrNull { it.timestamp } ?: return null
        return Change(latest.weightKg - base.weightKg, base.timestamp)
    }

    /** Body fat change of the latest value against the latest value at least ~a month older. */
    fun bodyFatChangeVsLastMonth(entries: List<WeightEntry>): Change? {
        val latest = latestBodyFat(entries) ?: return null
        val base = entries
            .filter { it.bodyFatPercent != null && it.timestamp <= latest.timestamp - 28 * DAY_MS }
            .maxByOrNull { it.timestamp } ?: return null
        return Change(latest.bodyFatPercent!! - base.bodyFatPercent!!, base.timestamp)
    }

    data class Change(val delta: Float, val sinceTimestamp: Long)

    fun bmi(weightKg: Float, heightCm: Float): Float? {
        if (heightCm <= 0f) return null
        val m = heightCm / 100f
        return weightKg / (m * m)
    }

    fun bmiLabel(bmi: Float): String = when {
        bmi < 18.5f -> "Below range"
        bmi < 25f -> "Within 18.5–24.9"
        bmi < 30f -> "Above 25"
        else -> "Above 30"
    }

    /** Latest value per site. */
    fun latestMeasurements(all: List<Measurement>): Map<MeasurementSite, Measurement> =
        all.groupBy { it.site }.mapValues { (_, list) -> list.maxByOrNull { it.timestamp }!! }

    /** Change of a site's latest value vs the one before it, or null with fewer than two. */
    fun measurementChange(all: List<Measurement>, site: MeasurementSite): Float? {
        val list = all.filter { it.site == site }.sortedByDescending { it.timestamp }
        if (list.size < 2) return null
        return list[0].valueCm - list[1].valueCm
    }

    fun waistToHip(latest: Map<MeasurementSite, Measurement>): Float? {
        val waist = latest[MeasurementSite.WAIST]?.valueCm ?: return null
        val hips = latest[MeasurementSite.HIPS]?.valueCm ?: return null
        return if (hips > 0f) waist / hips else null
    }

    /** Most recent day on which every site was measured, or null if that never happened. */
    fun lastFullCheck(all: List<Measurement>, zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
        all.groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
            .filterValues { day -> day.map { it.site }.toSet().size == MeasurementSite.values().size }
            .keys.maxOrNull()

    /** The check-in a new photo taken at [now] belongs to, or null when a new one should start. */
    fun openCheckIn(checkIns: List<PhotoCheckIn>, now: Long): PhotoCheckIn? =
        checkIns.maxByOrNull { it.timestamp }?.takeIf { now - it.timestamp <= CHECK_IN_WINDOW_MS }

    /** Days until the next photo check-in is due; negative when overdue, null with no photos yet. */
    fun daysUntilNextPhotos(checkIns: List<PhotoCheckIn>, weeks: Int, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val last = checkIns.maxByOrNull { it.timestamp } ?: return null
        val due = Instant.ofEpochMilli(last.timestamp).atZone(zone).toLocalDate().plusWeeks(weeks.toLong())
        return ChronoUnit.DAYS.between(today, due)
    }

    fun nextPhotosLabel(daysUntil: Long?): String = when {
        daysUntil == null -> "No photos yet"
        daysUntil > 1 -> "Next photos in $daysUntil days"
        daysUntil == 1L -> "Next photos tomorrow"
        daysUntil == 0L -> "Photos due today"
        else -> "Photos overdue by ${-daysUntil} days"
    }
}
