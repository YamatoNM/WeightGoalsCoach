package com.polar.pulsecoach.sessions

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.data.WorkoutDao
import com.polar.pulsecoach.data.WorkoutDetailEntity
import com.polar.pulsecoach.device.ActiveRecording
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.device.RecordedSession
import com.polar.pulsecoach.device.VerityError
import com.polar.pulsecoach.device.VerityException
import com.polar.pulsecoach.device.VerityRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/**
 * Workouts of the signed-in account: the Verity Sense recordings of [VerityRepository] plus the
 * activity, notes and effort the user gave them. All recording goes through [VerityRepository];
 * this class never talks to the sensor itself.
 */
class WorkoutRepository(
    private val dao: WorkoutDao,
    private val verity: VerityRepository,
    private val auth: AuthRepository,
    private val ioDispatcher: CoroutineDispatcher
) {
    /** Recorded sessions with their details, newest first. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val workouts: Flow<List<Workout>> = auth.session.flatMapLatest { session ->
        val owner = session?.profile?.email ?: return@flatMapLatest flowOf(emptyList())
        combine(verity.sessions, dao.details(owner)) { sessions, details ->
            val byId = details.associateBy { it.sessionId }
            sessions.map { Workout(it, byId[it.id]?.toDetail()) }
        }
    }

    /** Starts recording [activity] on the connected sensor. Throws [VerityException]. */
    suspend fun start(activity: Activity): ActiveRecording {
        val owner = owner()
        val recording = verity.startRecording()
        try {
            withContext(ioDispatcher) { dao.upsert(WorkoutDetailEntity(recording.sessionId, owner, activity.name)) }
        } catch (e: Exception) {
            // The recording runs either way; it just shows as "Session" without its activity.
            if (e is CancellationException) throw e
        }
        return recording
    }

    /** Stops the running recording; null when none runs. */
    suspend fun stop(): RecordedSession? = verity.stopRecording()

    suspend fun samples(sessionId: Long): List<HrPoint> = verity.sessionSamples(sessionId)

    suspend fun detail(sessionId: Long): WorkoutDetail? =
        withContext(ioDispatcher) { dao.detail(owner(), sessionId)?.toDetail() }

    /** Saves notes and effort ([rpe] 1–10 or null); blank notes are stored as none. */
    suspend fun saveDetail(sessionId: Long, activity: Activity, notes: String?, rpe: Int?) = withContext(ioDispatcher) {
        require(rpe == null || rpe in Rpe.RANGE) { "RPE must be 1–10" }
        dao.upsert(WorkoutDetailEntity(sessionId, owner(), activity.name, notes?.trim()?.takeIf { it.isNotEmpty() }, rpe))
    }

    /** Deletes the session, its HR and its details. Stops it first if it is the running one. */
    suspend fun delete(sessionId: Long) = withContext(NonCancellable) {
        // NonCancellable: the screen closes as soon as the session is gone from the list.
        val owner = owner()
        verity.deleteSession(sessionId)
        withContext(ioDispatcher) { dao.delete(owner, sessionId) }
    }

    private fun owner(): String = auth.session.value?.profile?.email ?: throw VerityException(VerityError.NOT_SIGNED_IN)

    private fun WorkoutDetailEntity.toDetail() = WorkoutDetail(Activity.fromId(activity) ?: Activity.OTHER, notes, rpe)
}
