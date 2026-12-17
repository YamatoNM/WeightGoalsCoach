package com.polar.pulsecoach.ui.workout

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.ActiveRecording
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.device.HrReading
import com.polar.pulsecoach.device.VerityError
import com.polar.pulsecoach.device.VerityException
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.sessions.Activity
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.sessions.Workout
import com.polar.pulsecoach.sessions.WorkoutRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Zone time and HR of the running workout so far, re-read from the stored samples. */
data class LiveTotals(val zoneMs: Map<Int, Long> = emptyMap(), val avgBpm: Int? = null, val maxBpm: Int? = null)

/** A just-finished workout, shown with notes and effort to fill in. */
data class FinishedWorkout(
    val workout: Workout,
    val samples: List<HrPoint>,
    val zoneMs: Map<Int, Long>,
    val avgBpm: Int?,
    val maxBpm: Int?,
    val summary: String
)

/**
 * Live workout: start and stop through [WorkoutRepository] (which records through
 * [VerityRepository]), live HR while the screen is visible, and the summary after stopping.
 * The recording itself lives in the device layer and VerityService, so it keeps going when
 * this screen is closed or the phone is locked.
 */
@HiltViewModel
class WorkoutViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repo: WorkoutRepository,
    private val verity: VerityRepository,
    auth: AuthRepository
) : ViewModel() {
    val status: StateFlow<VerityStatus> = verity.status
    val activeRecording: StateFlow<ActiveRecording?> = verity.activeRecording

    val zones: StateFlow<List<HeartRateZone>> = auth.session.map { it?.profile?.zones ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The running workout's details (activity), or null. */
    val running: StateFlow<Workout?> = kotlinx.coroutines.flow.combine(repo.workouts, verity.activeRecording) { list, rec ->
        rec?.let { r -> list.firstOrNull { it.id == r.sessionId } }
    }.catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _activity = MutableStateFlow(savedState.get<String>(KEY_ACTIVITY)?.let { Activity.fromId(it) } ?: Activity.RUN)
    val activity: StateFlow<Activity> = _activity.asStateFlow()

    private val _live = MutableStateFlow<HrReading?>(null)
    val live: StateFlow<HrReading?> = _live.asStateFlow()

    private val _totals = MutableStateFlow(LiveTotals())
    val totals: StateFlow<LiveTotals> = _totals.asStateFlow()

    private val _finished = MutableStateFlow<FinishedWorkout?>(null)
    val finished: StateFlow<FinishedWorkout?> = _finished.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var visible = false
    private var hrJob: Job? = null
    private var totalsJob: Job? = null
    private var totalsFor: Long? = null

    init {
        // Back after process death or a config change with a finished workout open: show it again.
        savedState.get<Long>(KEY_FINISHED)?.let { id -> viewModelScope.launch { loadFinished(id) } }
        // Live HR streams while the screen is in front; totals only while a workout runs.
        viewModelScope.launch { activeRecording.collect { updateLive() } }
    }

    /** Picks the activity; while a workout runs this relabels it right away. */
    fun pick(activity: Activity) {
        _activity.value = activity
        savedState[KEY_ACTIVITY] = activity.name
        val running = running.value ?: return
        if (_finished.value != null) return
        viewModelScope.launch {
            try {
                repo.saveDetail(running.id, activity, running.detail?.notes, running.detail?.rpe)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _message.value = "Couldn't change the activity."
            }
        }
    }

    /** The screen calls this when it is resumed (true) or paused/left (false). */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        updateLive()
    }

    private fun updateLive() {
        if (!visible) {
            hrJob?.cancel()
            hrJob = null
        } else if (hrJob?.isActive != true) {
            // HR waits while the sensor is disconnected and resumes when it is back.
            hrJob = viewModelScope.launch {
                verity.heartRate
                    .catch { e ->
                        if (e is CancellationException) throw e
                        _message.value = VerityError.of(e).message
                    }
                    .collect { if (it.bpm > 0 || _live.value == null) _live.value = it }
            }
        }

        val rec = activeRecording.value
        if (!visible || rec == null || rec.sessionId != totalsFor) {
            totalsJob?.cancel()
            totalsJob = null
            totalsFor = null
        }
        if (visible && rec != null && totalsJob?.isActive != true) {
            totalsFor = rec.sessionId
            totalsJob = viewModelScope.launch {
                while (true) {
                    refreshTotals(rec.sessionId)
                    delay(TOTALS_REFRESH_MS)
                }
            }
        }
    }

    private suspend fun refreshTotals(sessionId: Long) {
        try {
            val samples = repo.samples(sessionId)
            val (avg, max) = HeartStats.summary(samples)
            _totals.value = LiveTotals(SessionStats.zoneTime(samples, zones.value), avg, max)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Keep the last totals; the recording itself is unaffected.
        }
    }

    fun start() = act {
        _finished.value = null
        savedState.remove<Long>(KEY_FINISHED)
        _totals.value = LiveTotals()
        _live.value = null
        repo.start(_activity.value)
    }

    fun stop() = act {
        val session = repo.stop() ?: return@act
        savedState[KEY_FINISHED] = session.id
        loadFinished(session.id)
    }

    private suspend fun loadFinished(id: Long) {
        val workout = repo.workouts.first().firstOrNull { it.id == id } ?: run {
            savedState.remove<Long>(KEY_FINISHED)
            return
        }
        val samples = repo.samples(id)
        val zoneMs = SessionStats.zoneTime(samples, zones.value)
        val (avg, max) = HeartStats.summary(samples)
        workout.activity?.let { _activity.value = it }
        _finished.value = FinishedWorkout(workout, samples, zoneMs, avg, max, SessionStats.summaryText(workout, samples, zoneMs))
    }

    /** Saves notes and effort of the finished workout, then [onDone]. */
    fun save(notes: String, rpe: Int?, onDone: () -> Unit) = act {
        val f = _finished.value ?: return@act
        repo.saveDetail(f.workout.id, _activity.value, notes, rpe)
        savedState.remove<Long>(KEY_FINISHED)
        onDone()
    }

    private fun act(block: suspend () -> Unit) {
        if (_busy.value) return
        _message.value = null
        _busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: VerityException) {
                _message.value = e.error.message
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _message.value = "Something went wrong. Try again."
            } finally {
                _busy.value = false
            }
        }
    }

    override fun onCleared() {
        hrJob?.cancel()
        totalsJob?.cancel()
    }

    private companion object {
        const val KEY_ACTIVITY = "activity"
        const val KEY_FINISHED = "finishedSessionId"
        /** Stored samples are re-read this often for zone time (the device layer flushes on read). */
        const val TOTALS_REFRESH_MS = 15_000L
    }
}
