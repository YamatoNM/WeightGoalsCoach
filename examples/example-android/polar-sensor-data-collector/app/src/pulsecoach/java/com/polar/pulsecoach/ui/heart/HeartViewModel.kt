package com.polar.pulsecoach.ui.heart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.device.PpiPoint
import com.polar.pulsecoach.device.VerityError
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.heart.ChartPoint
import com.polar.pulsecoach.heart.ChartScale
import com.polar.pulsecoach.heart.HeartCharts
import com.polar.pulsecoach.heart.HeartSummary
import com.polar.pulsecoach.heart.HrvBaseline
import com.polar.pulsecoach.heart.HrvCheck
import com.polar.pulsecoach.heart.HrvCheckOutcome
import com.polar.pulsecoach.heart.HrvComparison
import com.polar.pulsecoach.heart.HrvRepository
import com.polar.pulsecoach.heart.HrvResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class HeartRange(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month") }

data class ChartStat(val label: String, val value: String)

/** One range of the Heart screen, ready to draw. */
data class HeartChartUi(
    val title: String,
    val points: List<ChartPoint>,
    val scale: ChartScale?,
    val stats: List<ChartStat>,
    /** Minutes per zone 1–5 in the range; null without zones (no max HR) or no data. */
    val zoneMinutes: Map<Int, Float>?
)

data class RestingTrendUi(val now: Float?, val baseline: Float?, val days: List<ChartPoint>)

data class HrvHistoryUi(val latest: HrvResult?, val comparison: HrvComparison?, val week: List<Pair<LocalDate, Float?>>)

/** The guided 2-minute HRV check. */
sealed interface HrvCheckUi {
    object Idle : HrvCheckUi
    /** Waiting for the sensor's first pulse intervals (it takes about 25 s). */
    data class Starting(val elapsedMs: Long) : HrvCheckUi
    data class Measuring(val elapsedMs: Long, val beats: Int) : HrvCheckUi
    data class Done(val result: HrvResult, val comparison: HrvComparison) : HrvCheckUi
    data class Failed(val message: String) : HrvCheckUi
}

@HiltViewModel
class HeartViewModel @Inject constructor(
    private val verity: VerityRepository,
    private val hrv: HrvRepository,
    auth: AuthRepository
) : ViewModel() {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val status: StateFlow<VerityStatus> = verity.status

    val zones: StateFlow<List<HeartRateZone>> = auth.session.map { it?.profile?.zones.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val maxHr: StateFlow<Int?> = auth.session.map { it?.profile?.maxHr }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _range = MutableStateFlow(HeartRange.DAY)
    val range: StateFlow<HeartRange> = _range.asStateFlow()

    /** Stored HR of the last 30 days; null until loaded. */
    private val samples = MutableStateFlow<List<HrPoint>?>(null)
    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    val chart: StateFlow<HeartChartUi?> = combine(samples, _range, zones) { s, r, z ->
        s?.let { withContext(Dispatchers.Default) { chartOf(it, r, z) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val restingTrend: StateFlow<RestingTrendUi?> = samples.map { s ->
        s?.let {
            withContext(Dispatchers.Default) {
                val today = LocalDate.now(zone)
                val days = HeartCharts.dailyResting(it, today, zone, 14)
                val base = HeartCharts.dailyResting(it, today.minusDays(1), zone, HeartSummary.RESTING_BASELINE_DAYS).mapNotNull { p -> p.value }
                RestingTrendUi(
                    now = HeartStats.latestRestingHr(it, today, zone),
                    baseline = base.takeIf { b -> b.size >= HeartSummary.MIN_BASELINE_DAYS }?.average()?.toFloat(),
                    days = days
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val allResults: StateFlow<List<HrvResult>> = hrv.results.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val hrvHistory: StateFlow<HrvHistoryUi> = allResults.map { all ->
        val latest = HrvBaseline.latest(all, zone)
        HrvHistoryUi(latest?.first, latest?.second, HrvBaseline.lastDays(all, LocalDate.now(zone), zone))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HrvHistoryUi(null, null, emptyList()))

    private val _check = MutableStateFlow<HrvCheckUi>(HrvCheckUi.Idle)
    val check: StateFlow<HrvCheckUi> = _check.asStateFlow()

    private var visibleJob: Job? = null
    private var checkJob: Job? = null

    fun selectRange(r: HeartRange) { _range.value = r }

    /** Called when the screen is resumed (true) or paused (false). Stops a running HRV check when hidden. */
    fun setVisible(visible: Boolean) {
        visibleJob?.cancel()
        visibleJob = null
        if (!visible) {
            if (checkJob?.isActive == true) {
                checkJob?.cancel()
                _check.value = HrvCheckUi.Failed("The check stopped because you left the screen. Start it again when you're ready.")
            }
            return
        }
        visibleJob = viewModelScope.launch {
            while (true) {
                reload()
                delay(RELOAD_MS)
            }
        }
    }

    private suspend fun reload() {
        val now = System.currentTimeMillis()
        val from = HeartCharts.startOf(LocalDate.now(zone).minusDays(HeartSummary.RESTING_BASELINE_DAYS.toLong()), zone)
        try {
            samples.value = verity.samplesBetween(from, now + 1)
            _loadError.value = null
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _loadError.value = "Couldn't read your stored heart rate."
        }
    }

    fun startHrvCheck() {
        if (checkJob?.isActive == true) return
        if (!status.value.isConnected) {
            _check.value = HrvCheckUi.Failed(status.value.error?.message ?: VerityError.NOT_CONNECTED.message)
            return
        }
        _check.value = HrvCheckUi.Starting(0)
        checkJob = viewModelScope.launch { runCheck() }
    }

    fun cancelHrvCheck() {
        checkJob?.cancel()
        checkJob = null
        _check.value = HrvCheckUi.Idle
    }

    fun dismissResult() {
        if (checkJob?.isActive != true) _check.value = HrvCheckUi.Idle
    }

    /** Ends the PPI collection from the watchdog: [message] null means the check finished. */
    private class CheckEnd(val reason: String?) : Exception()

    /**
     * Streams PPI only for the length of the check: the collection is cancelled when the check
     * ends, fails, is cancelled or the screen is left, which stops PPI on the sensor.
     */
    private suspend fun runCheck() {
        val ppi = ArrayList<PpiPoint>()
        val launchedAt = System.currentTimeMillis()
        var startedAt = -1L
        var lastAt = -1L
        try {
            coroutineScope {
                launch {
                    while (true) {
                        val now = System.currentTimeMillis()
                        if (startedAt < 0) {
                            if (now - launchedAt > START_TIMEOUT_MS) throw CheckEnd("Your Verity Sense didn't start sending beats. Check it sits snugly on skin and try again.")
                            _check.value = HrvCheckUi.Starting(now - launchedAt)
                        } else {
                            if (now - lastAt > STALL_MS) throw CheckEnd("Beats stopped coming through. Check the sensor's contact and try again.")
                            if (now - startedAt >= HrvCheck.DURATION_MS) throw CheckEnd(null)
                            _check.value = HrvCheckUi.Measuring(now - startedAt, ppi.size)
                        }
                        delay(250)
                    }
                }
                verity.ppi.collect { p ->
                    val now = System.currentTimeMillis()
                    if (startedAt < 0) startedAt = now
                    lastAt = now
                    ppi += p
                }
                throw CheckEnd(VerityError.DISCONNECTED.message)
            }
        } catch (e: CheckEnd) {
            val reason = e.reason
            _check.value = if (reason != null) HrvCheckUi.Failed(reason) else finish(ppi)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _check.value = HrvCheckUi.Failed(VerityError.of(e).message)
        }
    }

    private fun finish(ppi: List<PpiPoint>): HrvCheckUi = when (val outcome = HrvCheck.evaluate(ppi, System.currentTimeMillis())) {
        is HrvCheckOutcome.Failed -> HrvCheckUi.Failed(outcome.problem.message)
        is HrvCheckOutcome.Ok -> {
            // Compare with the history before this result, then keep it.
            val history = allResults.value
            hrv.add(outcome.result)
            HrvCheckUi.Done(outcome.result, HrvBaseline.compare(outcome.result, history, zone))
        }
    }

    private fun chartOf(s: List<HrPoint>, r: HeartRange, zones: List<HeartRateZone>): HeartChartUi {
        val today = LocalDate.now(zone)
        val todayStart = HeartCharts.startOf(today, zone)
        fun minutes(from: Long) = zones.takeIf { it.isNotEmpty() }?.let { z ->
            s.filter { it.timestamp >= from }.takeIf { it.isNotEmpty() }?.let { HeartStats.minutesInZones(it, z) }
        }
        return when (r) {
            HeartRange.DAY -> {
                val todays = s.filter { it.timestamp >= todayStart }
                val (avg, max) = HeartStats.summary(todays)
                val min = todays.filter { it.bpm in HeartStats.PLAUSIBLE_BPM }.minOfOrNull { it.bpm }
                val points = HeartCharts.day(todays, today, zone)
                HeartChartUi(
                    "Today · 10-min average", points, HeartCharts.scale(points, 20),
                    listOf(ChartStat("Avg", avg.str()), ChartStat("Max", max.str()), ChartStat("Min", min.str())),
                    minutes(todayStart)
                )
            }
            HeartRange.WEEK -> {
                val points = HeartCharts.dailyAverage(s, today, zone, 7)
                val from = points.first().start
                val week = s.filter { it.timestamp >= from }
                val (avg, max) = HeartStats.summary(week)
                HeartChartUi(
                    "Average HR per day · 7 days", points, HeartCharts.scale(points, 10),
                    listOf(ChartStat("Avg", avg.str()), ChartStat("Resting", HeartStats.latestRestingHr(s, today, zone).str()), ChartStat("Peak", max.str())),
                    minutes(from)
                )
            }
            HeartRange.MONTH -> {
                val points = HeartCharts.dailyResting(s, today, zone, 30)
                val values = points.mapNotNull { it.value }
                HeartChartUi(
                    "Resting HR · 30 days", points, HeartCharts.scale(points, 5),
                    listOf(
                        ChartStat("Now", HeartStats.latestRestingHr(s, today, zone).str()),
                        ChartStat("30d avg", values.takeIf { it.isNotEmpty() }?.average()?.toFloat().str()),
                        ChartStat("Lowest", values.minOrNull().str())
                    ),
                    minutes(points.first().start)
                )
            }
        }
    }

    private companion object {
        const val RELOAD_MS = 2 * HeartStats.MINUTE_MS
        const val START_TIMEOUT_MS = 60_000L
        const val STALL_MS = 20_000L
    }
}

private fun Int?.str() = this?.toString() ?: "–"
private fun Float?.str() = this?.let { Math.round(it).toString() } ?: "–"
