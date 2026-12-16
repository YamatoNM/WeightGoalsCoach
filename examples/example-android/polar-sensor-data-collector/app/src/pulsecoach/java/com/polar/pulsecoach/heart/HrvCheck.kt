package com.polar.pulsecoach.heart

import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.PpiPoint
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** One finished HRV check: RMSSD over the measuring window, with the average HR. */
data class HrvResult(val timestamp: Long, val rmssdMs: Float, val avgBpm: Int?)

/** Why a check gave no result. Messages are ready for the UI. */
enum class HrvCheckProblem(val message: String) {
    TOO_FEW_BEATS("Not enough clean beats came through. Check the sensor sits snugly on skin and try again."),
    TOO_MUCH_MOVEMENT("Too much movement for a reliable reading. Sit still with your arm resting and try again.")
}

sealed interface HrvCheckOutcome {
    data class Ok(val result: HrvResult) : HrvCheckOutcome
    data class Failed(val problem: HrvCheckProblem) : HrvCheckOutcome
}

/**
 * The guided 2-minute HRV check: seated and still, PPI from the Verity Sense, RMSSD from
 * [HeartStats.rmssd]. Pure, so it is unit-tested on the JVM.
 */
object HrvCheck {
    const val DURATION_MS = 2 * 60_000L

    /** Fewest usable intervals for a result (about 1 per second at rest, so ~half of 2 min). */
    const val MIN_GOOD_INTERVALS = 60

    /** Share of flagged or noisy intervals above which the check is rejected as movement. */
    const val MAX_BAD_SHARE = 0.3

    private fun usable(p: PpiPoint) = !p.blocker && p.errorEstimateMs <= 25 && p.ppiMs in 300..2000

    /** Scores the PPI of one check that ended at [endedAt]. */
    fun evaluate(ppi: List<PpiPoint>, endedAt: Long): HrvCheckOutcome {
        val good = ppi.filter(::usable)
        val bad = ppi.size - good.size
        if (ppi.isNotEmpty() && bad.toDouble() / ppi.size > MAX_BAD_SHARE) return HrvCheckOutcome.Failed(HrvCheckProblem.TOO_MUCH_MOVEMENT)
        if (good.size < MIN_GOOD_INTERVALS) return HrvCheckOutcome.Failed(HrvCheckProblem.TOO_FEW_BEATS)
        val rmssd = HeartStats.rmssd(ppi, minPairs = MIN_GOOD_INTERVALS / 2)
            ?: return HrvCheckOutcome.Failed(HrvCheckProblem.TOO_MUCH_MOVEMENT)
        val avgBpm = (60_000.0 / good.map { it.ppiMs }.average()).roundToInt()
        return HrvCheckOutcome.Ok(HrvResult(endedAt, rmssd.toFloat(), avgBpm))
    }
}

/** How a result sits against the user's own baseline. */
enum class HrvTrend { NO_BASELINE, BELOW, NORMAL, ABOVE }

data class HrvComparison(
    val trend: HrvTrend,
    /** Average RMSSD of earlier checks in the baseline window, or null with too few. */
    val baselineMs: Float?,
    val diffMs: Float?,
    /** Checks that made the baseline. */
    val baselineCount: Int
) {
    val message: String get() = when (trend) {
        HrvTrend.NO_BASELINE -> "Do the check a few mornings in a row to build your baseline."
        HrvTrend.NORMAL -> "In your normal range. Train as planned."
        HrvTrend.ABOVE -> "Above your baseline: well recovered."
        HrvTrend.BELOW -> "Below your baseline: a sign of fatigue, stress or illness. Keep today easy."
    }
}

object HrvBaseline {
    const val WINDOW_DAYS = 14
    const val MIN_CHECKS = 3

    /** Differences within this share of the baseline are normal day-to-day variation. */
    const val NORMAL_SHARE = 0.1f

    /**
     * One value per day (the day's latest check), so repeating a check doesn't weigh more.
     * Sorted oldest first.
     */
    fun dailyLatest(history: List<HrvResult>, zone: ZoneId): List<HrvResult> = history
        .groupBy { HeartStats.dayOf(it.timestamp, zone) }
        .map { (_, day) -> day.maxBy { it.timestamp } }
        .sortedBy { it.timestamp }

    /**
     * Baseline: the average of the daily values in the [WINDOW_DAYS] days before [result]'s
     * day (its own day excluded). Needs [MIN_CHECKS] days.
     */
    fun compare(result: HrvResult, history: List<HrvResult>, zone: ZoneId): HrvComparison {
        val day = HeartStats.dayOf(result.timestamp, zone)
        val first = day.minusDays(WINDOW_DAYS.toLong())
        val window = dailyLatest(history, zone).filter {
            val d = HeartStats.dayOf(it.timestamp, zone)
            d >= first && d < day
        }
        if (window.size < MIN_CHECKS) return HrvComparison(HrvTrend.NO_BASELINE, null, null, window.size)
        val base = window.map { it.rmssdMs }.average().toFloat()
        val diff = result.rmssdMs - base
        val trend = when {
            abs(diff) <= base * NORMAL_SHARE -> HrvTrend.NORMAL
            diff > 0 -> HrvTrend.ABOVE
            else -> HrvTrend.BELOW
        }
        return HrvComparison(trend, base, diff, window.size)
    }

    /** The latest result and its comparison, or null with no checks yet. */
    fun latest(history: List<HrvResult>, zone: ZoneId): Pair<HrvResult, HrvComparison>? {
        val last = history.maxByOrNull { it.timestamp } ?: return null
        return last to compare(last, history, zone)
    }

    /** The daily values of the last [days] days ending [today], one slot per day (null when none). */
    fun lastDays(history: List<HrvResult>, today: LocalDate, zone: ZoneId, days: Int = 7): List<Pair<LocalDate, Float?>> {
        val byDay = dailyLatest(history, zone).associateBy { HeartStats.dayOf(it.timestamp, zone) }
        return (days - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            d to byDay[d]?.rmssdMs
        }
    }
}
