package com.polar.pulsecoach.coach

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.goals.GoalRepository
import com.polar.pulsecoach.heart.HeartSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.time.ZoneId

/** What the Coach can work with for the signed-in user. */
sealed interface CoachState {
    object SignedOut : CoachState
    /** Signed in with consent; data not loaded yet. */
    object Loading : CoachState
    /** The user hasn't allowed Coach to read their data; nothing was read. */
    object NoConsent : CoachState
    data class Ready(val context: CoachContext, val insights: List<CoachInsight>) : CoachState
}

/**
 * Rule-based Coach: builds a [CoachContext] from the profile, Body log, Goals and heart data
 * ([heart], from the Verity Sense and HRV checks) whenever any of them changes, runs every
 * [CoachRule] over it and ranks the insights. No network, no LLM.
 *
 * Data is read only while [com.polar.pulsecoach.account.UserProfile.coachDataConsent] is on.
 */
class CoachAgent(
    private val auth: AuthRepository,
    private val body: BodyRepository,
    private val goals: GoalRepository,
    /** Heart data of the signed-in account; null (or a null value) leaves the device fields empty. */
    private val heart: Flow<HeartSummary?> = flowOf(null),
    private val rules: List<CoachRule> = CoachRules.default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<CoachState> = auth.session
        .map { s -> s?.profile?.let { it.email to it.coachDataConsent } }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            when {
                key == null -> flowOf(CoachState.SignedOut)
                !key.second -> flowOf(CoachState.NoConsent)
                else -> combine(body.data, goals.data, heart.onStart { emit(null) }) { b, g, h ->
                    // Ignore data of a previous account while the session switches.
                    if (b == null || b.profile.email != key.first) null
                    else CoachContext.of(b, g, clock(), zone()).withHeart(h)
                }.map { ctx ->
                    if (ctx == null) CoachState.Loading else CoachState.Ready(ctx, run(ctx))
                }
            }
        }

    /** Ranked insights; empty while signed out or without consent. */
    val insights: Flow<List<CoachInsight>> = state.map { (it as? CoachState.Ready)?.insights.orEmpty() }

    /** The single most important insight, for the Today card. */
    val topInsight: Flow<CoachInsight?> = insights.map { it.firstOrNull() }

    fun run(ctx: CoachContext): List<CoachInsight> = evaluate(rules, ctx)

    companion object {
        /** Fills the device fields of [this] from [h]. */
        fun CoachContext.withHeart(h: HeartSummary?): CoachContext = if (h == null) this else copy(
            restingHr = h.restingHr,
            restingHrBaseline = h.restingHrBaseline,
            rmssdMs = h.rmssdMs,
            rmssdBaselineMs = h.rmssdBaselineMs,
            zoneMinutesThisWeek = h.zoneMinutesThisWeek,
            sessionsThisWeek = h.sessionsThisWeek,
            lastSessionAt = h.lastSessionAt
        )

        /** Runs every rule over [ctx] and ranks the result. A failing rule is skipped, never fatal. */
        fun evaluate(rules: List<CoachRule>, ctx: CoachContext): List<CoachInsight> = rank(rules.flatMap { rule ->
            runCatching { rule.evaluate(ctx) }.getOrDefault(emptyList())
        })

        /** Highest priority first; warnings before other kinds at equal priority; one per id. */
        fun rank(insights: List<CoachInsight>): List<CoachInsight> = insights
            .sortedWith(compareByDescending<CoachInsight> { it.priority }.thenBy { it.kind.ordinal })
            .distinctBy { it.id }
    }
}
