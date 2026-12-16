package com.polar.pulsecoach.goals

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.body.BodyData
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.data.GoalDao
import com.polar.pulsecoach.data.GoalEntity
import com.polar.pulsecoach.data.GoalSuggestionDismissalEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/** Everything the Goals screen needs for the signed-in user. */
data class GoalsData(
    val goals: List<Goal>,
    val metrics: GoalMetrics,
    /** Suggestion id → when the user pressed "Not now". */
    val dismissedAt: Map<String, Long>
)

/** Goals of the signed-in user, measured against the Body log (and later Verity Sense data). */
class GoalRepository(
    private val dao: GoalDao,
    private val auth: AuthRepository,
    private val body: BodyRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val data: Flow<GoalsData?> = auth.session.flatMapLatest { session ->
        val owner = session?.profile?.email ?: return@flatMapLatest flowOf(null)
        combine(
            dao.goals(owner),
            dao.dismissals(owner),
            // Ignore body data of a previous account while the session switches.
            body.data.filterNotNull()
        ) { goals, dismissals, bodyData ->
            if (bodyData.profile.email != owner) null
            else GoalsData(
                goals = goals.mapNotNull { it.toGoal() },
                metrics = metricsOf(bodyData),
                dismissedAt = dismissals.associate { it.suggestionId to it.dismissedAt }
            )
        }
    }

    /** Adds a goal; TARGET goals remember today's value as their starting point. */
    suspend fun addGoal(type: GoalType, target: Float, zone: Int?, deadlineEpochDay: Long?) = withContext(ioDispatcher) {
        val owner = owner()
        val now = clock()
        val start = if (type.kind == GoalKind.TARGET) {
            val metrics = metricsOf(body.data.filterNotNull().first())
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

    private fun owner(): String = auth.session.value?.profile?.email ?: throw IllegalStateException("Not signed in")

    companion object {
        fun metricsOf(d: BodyData): GoalMetrics {
            val p = d.profile
            return GoalMetrics(
                heightCm = p.heightCm,
                weightKg = BodyStats.latest(d.weights)?.weightKg ?: p.weightKg,
                bodyFatPercent = BodyStats.latestBodyFat(d.weights)?.bodyFatPercent ?: p.bodyFatPercent,
                waistCm = BodyStats.latestMeasurements(d.measurements)[MeasurementSite.WAIST]?.valueCm,
                weights = d.weights
                // restingHr, sessionsThisWeek and zoneMinutesThisWeek come with the Verity Sense steps.
            )
        }

        private fun GoalEntity.toGoal(): Goal? = GoalType.fromId(type)?.let {
            Goal(id, it, target, zone, startValue, createdAt, deadlineEpochDay)
        }
    }
}
