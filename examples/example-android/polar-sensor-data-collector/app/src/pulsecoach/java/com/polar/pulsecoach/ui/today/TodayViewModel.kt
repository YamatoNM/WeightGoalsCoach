package com.polar.pulsecoach.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.coach.CoachAgent
import com.polar.pulsecoach.coach.CoachInsight
import com.polar.pulsecoach.device.HrReading
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.heart.HeartSummary
import com.polar.pulsecoach.heart.HeartSummarySource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Live HR for the hero: the latest real reading and the last minute or so for the sparkline. */
data class LiveHr(val reading: HrReading, val recent: List<Int>)

@HiltViewModel
class TodayViewModel @Inject constructor(
    private val verity: VerityRepository,
    coach: CoachAgent,
    auth: AuthRepository,
    heart: HeartSummarySource
) : ViewModel() {
    val status: StateFlow<VerityStatus> = verity.status

    val zones: StateFlow<List<HeartRateZone>> = auth.session.map { it?.profile?.zones.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Coach may read the user's data. Without it the Coach card shows nothing personal. */
    val coachConsent: StateFlow<Boolean> = auth.session.map { it?.profile?.coachDataConsent == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Empty without consent: [CoachAgent] reads nothing then. */
    val insight: StateFlow<CoachInsight?> = coach.topInsight
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val summary: StateFlow<HeartSummary?> = heart.summary
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _live = MutableStateFlow<LiveHr?>(null)
    val live: StateFlow<LiveHr?> = _live.asStateFlow()

    private var liveJob: Job? = null

    /** Live HR is collected only while the screen is resumed. */
    fun setVisible(visible: Boolean) {
        liveJob?.cancel()
        liveJob = null
        if (!visible) return
        liveJob = viewModelScope.launch {
            try {
                verity.heartRate.collect { r ->
                    // 0 bpm means "no value yet"; keep showing the last real one.
                    if (r.bpm <= 0 && r.contact != false) return@collect
                    val prev = _live.value?.recent.orEmpty()
                    _live.value = LiveHr(r, if (r.bpm > 0) (prev + r.bpm).takeLast(SPARK_POINTS) else prev)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // The status flow carries the user-facing error; the hero shows it.
                _live.value = null
            }
        }
    }

    private companion object {
        const val SPARK_POINTS = 90
    }
}
