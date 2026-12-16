package com.polar.pulsecoach.steps

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Whether the phone can count steps for Pulse Coach. */
data class StepsStatus(
    /** The phone has a step counter sensor. */
    val sensorAvailable: Boolean,
    /** Physical activity permission granted (Android 10+; always true before). */
    val permissionGranted: Boolean
) {
    val counting: Boolean get() = sensorAvailable && permissionGranted
}

/** Steps on one local day ([java.time.LocalDate.toEpochDay]). */
data class DailySteps(val epochDay: Long, val steps: Int)

/**
 * Steps from the phone's own step counter (the Verity Sense doesn't count steps), saved per
 * day for the signed-in account. Counting runs while the app process runs; steps taken while
 * it doesn't are picked up at the next reading, on that reading's day.
 */
interface StepsRepository {
    val status: StateFlow<StepsStatus>

    /** Steps today for the signed-in account; null when signed out. Rolls over at midnight. */
    val today: Flow<Int?>

    /** The last [days] days including today, oldest first, with 0 for days without data. */
    fun lastDays(days: Int): Flow<List<DailySteps>>

    /** Call after the user answered the Physical activity permission request. */
    fun onPermissionsChanged()
}
