package com.polar.pulsecoach.heart

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Finished HRV checks of the signed-in account. */
interface HrvRepository {
    /** Oldest first; empty while signed out. */
    val results: Flow<List<HrvResult>>

    /** Keeps [result] for the signed-in account. */
    fun add(result: HrvResult)

    /** Replaces all results of the signed-in account, e.g. from a backup. */
    fun replaceAll(results: List<HrvResult>)
}

/**
 * HRV results live in per-account preferences, not in Room: a result is three numbers, there
 * are at most a few a day, and keeping them out of the database avoids a schema change (and
 * keeps them out of the recorded sessions list). Only the latest [MAX_RESULTS] are kept.
 */
class PrefsHrvRepository(private val auth: AuthRepository, private val prefs: KeyValueStore) : HrvRepository {
    /** Bumped on every write so [results] re-reads. */
    private val version = MutableStateFlow(0)

    override val results: Flow<List<HrvResult>> =
        combine(auth.session.map { it?.profile?.email }.distinctUntilChanged(), version) { owner, _ ->
            owner?.let { HrvCodec.decode(prefs.getString(key(it))) }.orEmpty()
        }

    override fun add(result: HrvResult) {
        val owner = auth.session.value?.profile?.email ?: return
        synchronized(this) {
            val all = (HrvCodec.decode(prefs.getString(key(owner))) + result).sortedBy { it.timestamp }.takeLast(MAX_RESULTS)
            prefs.putString(key(owner), HrvCodec.encode(all))
            version.value++
        }
    }

    override fun replaceAll(results: List<HrvResult>) {
        val owner = auth.session.value?.profile?.email ?: return
        synchronized(this) {
            val kept = results.sortedBy { it.timestamp }.takeLast(MAX_RESULTS)
            prefs.putString(key(owner), if (kept.isEmpty()) null else HrvCodec.encode(kept))
            version.value++
        }
    }

    private fun key(owner: String) = "hrv_results:$owner"

    companion object {
        const val MAX_RESULTS = 120
    }
}

/** "timestamp,rmssd,avgBpm;…" with an empty avgBpm when unknown. Bad entries are skipped. */
object HrvCodec {
    fun encode(results: List<HrvResult>): String =
        results.joinToString(";") { "${it.timestamp},${it.rmssdMs},${it.avgBpm ?: ""}" }

    fun decode(text: String?): List<HrvResult> = text.orEmpty().split(';').mapNotNull { entry ->
        val parts = entry.split(',')
        if (parts.size != 3) return@mapNotNull null
        val ts = parts[0].toLongOrNull() ?: return@mapNotNull null
        val rmssd = parts[1].toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: return@mapNotNull null
        HrvResult(ts, rmssd, parts[2].toIntOrNull())
    }.sortedBy { it.timestamp }
}
