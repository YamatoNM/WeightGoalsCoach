package com.polar.pulsecoach.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.ActiveRecording
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrReading
import com.polar.pulsecoach.device.PpiPoint
import com.polar.pulsecoach.device.RecordedSession
import com.polar.pulsecoach.device.VerityError
import com.polar.pulsecoach.device.VerityException
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.device.VerityStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** HRV from the last minute of PPI. [rmssdMs] is null until enough clean intervals arrived. */
data class HrvUi(val rmssdMs: Double?, val intervals: Int, val lastPpiMs: Int?, val error: String? = null)

/** What the device stored today. */
data class TodayUi(
    val restingHr: Float?,
    /** Minutes per zone 1–5; empty without max HR in the profile. */
    val zoneMinutes: Map<Int, Float>,
    val readings: Int,
    /** Time of the latest stored reading (any day this week), or null. */
    val lastStoredAt: Long?
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SensorViewModel @Inject constructor(
    private val verity: VerityRepository,
    auth: AuthRepository
) : ViewModel() {
    val status: StateFlow<VerityStatus> = verity.status
    val activeRecording: StateFlow<ActiveRecording?> = verity.activeRecording

    val zones: StateFlow<List<HeartRateZone>> = auth.session.map { it?.profile?.zones ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sessions: StateFlow<List<RecordedSession>> = verity.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _live = MutableStateFlow<HrReading?>(null)
    val live: StateFlow<HrReading?> = _live.asStateFlow()

    private val _hrv = MutableStateFlow(HrvUi(null, 0, null))
    val hrv: StateFlow<HrvUi> = _hrv.asStateFlow()

    private val _today = MutableStateFlow<TodayUi?>(null)
    val today: StateFlow<TodayUi?> = _today.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var visibleJob: Job? = null

    /**
     * The screen calls this when it is shown and resumed (true) or hidden (false). Live HR and
     * PPI are collected only while visible; cancelling the job stops PPI on the sensor.
     */
    fun setVisible(visible: Boolean) {
        visibleJob?.cancel()
        visibleJob = null
        if (!visible) return
        visibleJob = viewModelScope.launch {
            // 0 bpm means "no value yet" (e.g. while PPI starts); keep showing the last real one.
            launch { verity.heartRate.collect { if (it.bpm > 0 || _live.value == null) _live.value = it } }
            launch { collectPpi() }
            launch {
                while (true) {
                    refreshToday()
                    delay(60_000)
                }
            }
        }
    }

    private suspend fun collectPpi() {
        val window = ArrayDeque<PpiPoint>()
        _hrv.value = HrvUi(null, 0, null)
        verity.ppi
            .catch { e ->
                if (e is CancellationException) throw e
                val error = (e as? VerityException)?.error ?: VerityError.of(e)
                _hrv.value = _hrv.value.copy(error = error.message)
            }
            .collect { p ->
                window.addLast(p)
                while (window.isNotEmpty() && window.first().timestamp < p.timestamp - HRV_WINDOW_MS) window.removeFirst()
                _hrv.value = HrvUi(HeartStats.rmssd(window.toList()), window.size, p.ppiMs)
            }
    }

    private suspend fun refreshToday() {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val day = LocalDate.now(zone)
        val todayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val weekStart = HeartStats.weekBounds(day, zone).first
        try {
            val week = verity.samplesBetween(minOf(weekStart, todayStart), now + 1)
            val todays = week.filter { it.timestamp >= todayStart }
            _today.value = TodayUi(
                restingHr = HeartStats.restingHr(todays),
                zoneMinutes = if (zones.value.isEmpty()) emptyMap() else HeartStats.minutesInZones(todays, zones.value),
                readings = todays.size,
                lastStoredAt = week.lastOrNull()?.timestamp
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _message.value = "Couldn't read today's stored data."
        }
    }

    fun reconnect() = act {
        val s = status.value
        val id = s.deviceId ?: throw VerityException(VerityError.NO_DEVICE)
        verity.connect(id, s.deviceName)
    }

    fun startRecording() = act { verity.startRecording() }

    fun stopRecording() = act {
        verity.stopRecording()
        refreshToday()
    }

    private fun act(block: suspend () -> Unit) {
        _message.value = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: VerityException) {
                _message.value = e.error.message
            }
        }
    }

    private companion object {
        const val HRV_WINDOW_MS = 60_000L
    }
}
