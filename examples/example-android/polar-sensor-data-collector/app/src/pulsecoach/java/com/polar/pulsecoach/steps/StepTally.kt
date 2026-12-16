package com.polar.pulsecoach.steps

/**
 * Where step counting stands: the last raw reading of the phone's step counter and the
 * steps it gave [owner] on [epochDay] (a [java.time.LocalDate.toEpochDay]).
 */
data class StepState(val owner: String, val epochDay: Long, val stepsToday: Int, val lastCounter: Long) {
    fun encode(): String = "$owner|$epochDay|$stepsToday|$lastCounter"

    companion object {
        fun decode(s: String?): StepState? {
            val parts = s?.split('|') ?: return null
            if (parts.size != 4) return null
            return StepState(
                parts[0],
                parts[1].toLongOrNull() ?: return null,
                parts[2].toIntOrNull() ?: return null,
                parts[3].toLongOrNull() ?: return null
            )
        }
    }
}

/**
 * Turns readings of Android's step counter (TYPE_STEP_COUNTER: total steps since the phone
 * started) into steps per day. Pure, so it is unit-tested (StepTallyTest).
 */
object StepTally {
    /**
     * The state after reading [counter] on [epochDay] for [owner].
     *
     * - First reading, or the previous one was for another account: only sets the baseline,
     *   since the steps before it can't be attributed. [storedToday] (already saved for this
     *   day) is kept.
     * - The counter went down: the phone restarted, so everything since then is new steps.
     * - A new day: steps since the last reading go to the new day. With the app running in the
     *   background that is a few minutes at most; otherwise they land on the day of the reading.
     */
    fun next(prev: StepState?, owner: String, counter: Long, epochDay: Long, storedToday: Int): StepState {
        if (prev == null || prev.owner != owner) return StepState(owner, epochDay, storedToday, counter)
        val delta = if (counter >= prev.lastCounter) counter - prev.lastCounter else counter
        val steps = if (epochDay == prev.epochDay) prev.stepsToday + delta else storedToday + delta
        return StepState(owner, epochDay, steps.toInt().coerceAtLeast(0), counter)
    }
}
