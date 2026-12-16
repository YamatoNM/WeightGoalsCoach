package com.polar.pulsecoach.goals

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.body.BodyData
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.data.DeviceDao
import com.polar.pulsecoach.data.GoalDao
import com.polar.pulsecoach.data.GoalEntity
import com.polar.pulsecoach.data.GoalSuggestionDismissalEntity
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.HrPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Everything the Goals screen needs for the signed-in user. */
data class GoalsData(
    val goals: List<Goal>,
    val metrics: GoalMetrics,
    /** Suggestion id → when the user pressed "Not now". */
    val dismissedAt: Map<String, Long>
)

/**
 * Stored Verity Sense data goals are measured against: HR samples since [since] and the start
 * times of all recorded sessions. [hasData] is false until the account has any device data, so
 * device goals keep showing "waiting" rather than zero.
 */
data class DeviceHistory(val samples: List<HrPoint>, val sessionStarts: List<Long>, val hasData: Boolean)

/** Goals of the signed-in user, measured against the Body log and Verity Sense data. */
class GoalRepository(
    private val dao: GoalDao,
    private val deviceDao: DeviceDao,
    private val auth: AuthRepository,
    private val body: BodyRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val data: Flow<GoalsData?> = auth.session.flatMapLatest { session ->
        val owner = session?.profile?.email ?: return@flatMapLatest flowOf(null)
        combine(
            dao.goals(owner),
            dao.dismissals(owner),
            // Ignore body data of a previous account while the session switches.
            body.data.filterNotNull(),
            deviceHistory(owner)
        ) { goals, dismissals, bodyData, device ->
            if (bodyData.profile.email != owner) null
            else GoalsData(
                goals = goals.mapNotNull { it.toGoal() },
                metrics = metricsOf(bodyData, device, clock(), zone()),
                dismissedAt = dismissals.associate { it.suggestionId to it.dismissedAt }
            )
        }
    }

    /** Adds a goal; TARGET goals remember today's value as their starting point. */
    suspend fun addGoal(type: GoalType, target: Float, zone: Int?, deadlineEpochDay: Long?) = withContext(ioDispatcher) {
        val owner = owner()
        val now = clock()
        val start = if (type.kind == GoalKind.TARGET) {
            val metrics = metricsOf(body.data.filterNotNull().first(), loadDeviceHistory(owner), now, zone())
            GoalMath.currentValue(Goal(0, type, target, zone, null, now), metrics)
        } else null
        dao.insertGoal(
            GoalEntity(
                ownerEmail = owner, type = type.name, target = target, zone = zone,
                startValue = start, createdAt = now, deadlineEpochDay = deadlineEpochDay
            )
        )
    }

    suspend fun deleteGoal(id: Long) = withContext(ioDispatcher) { dao.deleteGoal(owner(), id) }

    suspend fun dismissSuggestion(id: String) = withContext(ioDispatcher) {
        dao.dismiss(GoalSuggestionDismissalEntity(owner(), id, clock()))
    }

    /**
     * Device data, reloaded when new HR samples are stored (the device layer writes them in
     * batches about every 30 s) or sessions change. Only the cheap MAX(timestamp) is observed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun deviceHistory(owner: String): Flow<DeviceHistory> =
        combine(deviceDao.lastSampleTime(owner), deviceDao.sessions(owner)) { last, sessions -> last to sessions }
            .mapLatest { loadDeviceHistory(owner) }
            .flowOn(ioDispatcher)

    private suspend fun loadDeviceHistory(owner: String): DeviceHistory = withContext(ioDispatcher) {
        val now = clock()
        val z = zone()
        val today = HeartStats.dayOf(now, z)
        // Resting HR looks back a week; zone minutes need this Monday onwards.
        val since = minOf(HeartStats.weekBounds(today, z).first, today.minusDays(7).atStartOfDay(z).toInstant().toEpochMilli())
        val samples = deviceDao.samplesBetween(owner, since, now + 1).map { HrPoint(it.timestamp, it.bpm) }
        val sessions = deviceDao.sessions(owner).first()
        DeviceHistory(
            samples = samples,
            sessionStarts = sessions.map { it.startedAt },
            hasData = sessions.isNotEmpty() || deviceDao.lastSampleTime(owner).first() != null
        )
    }

    private fun owner(): String = auth.session.value?.profile?.email ?: throw IllegalStateException("Not signed in")

    companion object {
        /**
         * Goal metrics from the Body log and, when the account has device data, the Verity
         * Sense: resting HR (today, else the latest of the last 7 days), sessions this
         * Monday–Sunday week, and minutes per HR zone this week (needs max HR in the profile).
         */
        fun metricsOf(
            d: BodyData,
            device: DeviceHistory? = null,
            now: Long = System.currentTimeMillis(),
            zone: ZoneId = ZoneId.systemDefault()
        ): GoalMetrics {
            val p = d.profile
            val dev = device?.takeIf { it.hasData }
            val today = HeartStats.dayOf(now, zone)
            val week = HeartStats.weekBounds(today, zone)
            return GoalMetrics(
                heightCm = p.heightCm,
                weightKg = BodyStats.latest(d.weights)?.weightKg ?: p.weightKg,
                bodyFatPercent = BodyStats.latestBodyFat(d.weights)?.bodyFatPercent ?: p.bodyFatPercent,
                waistCm = BodyStats.latestMeasurements(d.measurements)[MeasurementSite.WAIST]?.valueCm,
                weights = d.weights,
                restingHr = dev?.let { HeartStats.latestRestingHr(it.samples, today, zone) },
                sessionsThisWeek = dev?.let { HeartStats.sessionsInWeek(it.sessionStarts, today, zone) },
                zoneMinutesThisWeek = dev?.takeIf { p.zones.isNotEmpty() }?.let { h ->
                    HeartStats.minutesInZones(h.samples.filter { it.timestamp in week }, p.zones)
                }
            )
        }

        private fun GoalEntity.toGoal(): Goal? = GoalType.fromId(type)?.let {
            Goal(id, it, target, zone, startValue, createdAt, deadlineEpochDay)
        }
    }
}
