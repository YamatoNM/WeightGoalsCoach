package com.polar.pulsecoach.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.ActiveRecording
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.goals.GoalRepository
import com.polar.pulsecoach.goals.GoalType
import com.polar.pulsecoach.sessions.Activity
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.sessions.WeekSummary
import com.polar.pulsecoach.sessions.Workout
import com.polar.pulsecoach.sessions.WorkoutRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.roundToInt

/** One row of the history list. [zoneMs] is null while loading or for a running session. */
data class SessionRow(val workout: Workout, val zoneMs: Map<Int, Long>?)

data class SessionsUi(
    val week: WeekSummary,
    val rows: List<SessionRow>,
    val filter: Activity?,
    /** Activities that have sessions, for the filter chips. */
    val activities: List<Activity>,
    val hasZones: Boolean,
    val loaded: Boolean,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SessionsViewModel @Inject constructor(
    workouts: WorkoutRepository,
    verity: VerityRepository,
    auth: AuthRepository,
    goals: GoalRepository
) : ViewModel() {
    val activeRecording: StateFlow<ActiveRecording?> = verity.activeRecording

    private val zones = auth.session.map { it?.profile?.zones ?: emptyList<HeartRateZone>() }.distinctUntilChanged()

    private val goal = goals.data
        .map { d -> d?.goals?.firstOrNull { it.type == GoalType.SESSIONS_PER_WEEK }?.target?.roundToInt() }
        .catch { emit(null) }
        .distinctUntilChanged()

    private val filter = MutableStateFlow<Activity?>(null)

    /** Workouts with each finished session's zone time, re-read when the list or zones change. */
    private val withZones = combine(workouts.workouts, zones) { w, z -> w to z }.mapLatest { (list, z) ->
        val zoneMs = HashMap<Long, Map<Int, Long>>()
        if (z.isNotEmpty()) {
            list.take(MAX_ZONE_ROWS).filter { it.session.endedAt != null }.forEach { w ->
                zoneMs[w.id] = SessionStats.zoneTime(workouts.samples(w.id), z)
            }
        }
        Triple(list, zoneMs as Map<Long, Map<Int, Long>>, z.isNotEmpty())
    }

    val ui: StateFlow<SessionsUi> = combine(withZones, goal, filter) { (list, zoneMs, hasZones), g, f ->
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        SessionsUi(
            week = SessionStats.weekSummary(list, zoneMs, LocalDate.now(zone), zone, now, g),
            rows = SessionStats.filter(list, f).map { SessionRow(it, zoneMs[it.id]) },
            filter = f,
            activities = Activity.values().filter { a -> list.any { it.activity == a } },
            hasZones = hasZones,
            loaded = true
        )
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyUi().copy(loaded = true, error = "Couldn't load your sessions."))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyUi())

    fun setFilter(activity: Activity?) {
        filter.value = activity
    }

    /** ISO week number for the header eyebrow, e.g. "Week 51". */
    val weekLabel: String
        get() = "Week " + LocalDate.now().get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    private fun emptyUi() = SessionsUi(
        week = WeekSummary(0, null, 0, (1..5).associateWith { 0L }),
        rows = emptyList(), filter = null, activities = emptyList(), hasZones = false, loaded = false
    )

    private companion object {
        /** Zone bars are computed for the newest sessions only, to keep the list quick. */
        const val MAX_ZONE_ROWS = 40
    }
}
