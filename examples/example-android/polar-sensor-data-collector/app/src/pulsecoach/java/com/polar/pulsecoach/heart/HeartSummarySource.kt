package com.polar.pulsecoach.heart

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.device.HeartStats
import com.polar.pulsecoach.device.VerityRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.time.ZoneId

/**
 * Loads [HeartSummary] for the signed-in account from the device layer and HRV checks. Reloads
 * when sessions, HRV checks or HR zones change, and every [refreshMs] for newly logged HR
 * (the device layer stores HR in the background about every 30 s). Emits null while signed
 * out or when loading fails.
 */
class HeartSummarySource(
    private val auth: AuthRepository,
    private val verity: VerityRepository,
    private val hrv: HrvRepository,
    private val refreshMs: Long = 5 * HeartStats.MINUTE_MS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault
) {
    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(refreshMs)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val summary: Flow<HeartSummary?> = combine(
        auth.session.map { s -> s?.profile?.let { it.email to it.zones } }.distinctUntilChanged(),
        verity.sessions.map { list -> list.map { it.startedAt } }.distinctUntilChanged(),
        hrv.results,
        ticker
    ) { account, starts, checks, _ -> Triple(account, starts, checks) }
        .mapLatest { (account, starts, checks) ->
            if (account == null) return@mapLatest null
            try {
                val now = clock()
                val z = zone()
                val today = HeartStats.dayOf(now, z)
                val samples = verity.samplesBetween(HeartSummary.samplesFrom(today, z), now + 1)
                HeartSummary.of(samples, starts, checks, account.second, now, z)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
        }
        .flowOn(dispatcher)
}
