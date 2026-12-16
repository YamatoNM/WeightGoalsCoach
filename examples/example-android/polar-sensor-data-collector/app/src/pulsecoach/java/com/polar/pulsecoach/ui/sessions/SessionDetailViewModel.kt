package com.polar.pulsecoach.ui.sessions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.device.VerityException
import com.polar.pulsecoach.sessions.Activity
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.sessions.Workout
import com.polar.pulsecoach.sessions.WorkoutRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SessionDetailUi(
    val workout: Workout? = null,
    val samples: List<HrPoint> = emptyList(),
    val zones: List<HeartRateZone> = emptyList(),
    val zoneMs: Map<Int, Long> = emptyMap(),
    val avgBpm: Int? = null,
    val maxBpm: Int? = null,
    val summary: String = "",
    val loading: Boolean = true,
    /** The session no longer exists (deleted). */
    val gone: Boolean = false,
    val message: String? = null
)

@HiltViewModel
class SessionDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: WorkoutRepository,
    auth: AuthRepository
) : ViewModel() {
    private val sessionId: Long = checkNotNull(savedState.get<Long>(ARG_ID)) { "session id missing" }

    private val _ui = MutableStateFlow(SessionDetailUi())
    val ui: StateFlow<SessionDetailUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            val zonesFlow = auth.session.map { it?.profile?.zones ?: emptyList() }
            repo.workouts.map { list -> list.firstOrNull { it.id == sessionId } }.distinctUntilChanged().collectLatest { w ->
                if (w == null) {
                    _ui.value = _ui.value.copy(workout = null, loading = false, gone = true)
                    return@collectLatest
                }
                try {
                    val samples = repo.samples(sessionId)
                    zonesFlow.collectLatest { zones ->
                        val zoneMs = SessionStats.zoneTime(samples, zones)
                        val (avg, max) = HeartStats.summary(samples)
                        _ui.value = _ui.value.copy(
                            workout = w, samples = samples, zones = zones, zoneMs = zoneMs,
                            avgBpm = avg ?: w.session.avgBpm, maxBpm = max ?: w.session.maxBpm,
                            summary = SessionStats.summaryText(w, samples, zoneMs), loading = false
                        )
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    _ui.value = _ui.value.copy(workout = w, loading = false, message = "Couldn't load this session's heart rate.")
                }
            }
        }
    }

    fun save(activity: Activity, notes: String, rpe: Int?) = act { repo.saveDetail(sessionId, activity, notes, rpe) }

    fun delete() = act { repo.delete(sessionId) }

    private fun act(block: suspend () -> Unit) {
        _ui.value = _ui.value.copy(message = null)
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _ui.value = _ui.value.copy(message = (e as? VerityException)?.error?.message ?: "Couldn't save. Try again.")
            }
        }
    }

    companion object {
        const val ARG_ID = "sessionId"
    }
}
