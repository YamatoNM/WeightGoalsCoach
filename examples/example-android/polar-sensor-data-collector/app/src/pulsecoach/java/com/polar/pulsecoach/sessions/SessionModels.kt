package com.polar.pulsecoach.sessions

import com.polar.pulsecoach.device.RecordedSession

/** What the user did in a workout, picked before starting it. */
enum class Activity(val label: String) {
    RUN("Run"),
    RIDE("Ride"),
    SWIM("Swim"),
    STRENGTH("Strength"),
    OTHER("Other");

    companion object {
        fun fromId(id: String?): Activity? = values().firstOrNull { it.name == id }
    }
}

/** Notes and effort the user added to a session. [rpe] is 1–10 (Borg CR10). */
data class WorkoutDetail(val activity: Activity, val notes: String? = null, val rpe: Int? = null)

/** A recorded session with what the user said about it (null for sessions recorded before Workout existed). */
data class Workout(val session: RecordedSession, val detail: WorkoutDetail?) {
    val id: Long get() = session.id
    val activity: Activity? get() = detail?.activity
    /** "Run", or "Session" when no activity was picked. */
    val title: String get() = detail?.activity?.label ?: "Session"
}

/** RPE scale labels (Borg CR10), for the effort picker. */
object Rpe {
    val RANGE = 1..10

    fun label(rpe: Int): String = when (rpe) {
        1 -> "Very easy"
        2, 3 -> "Easy"
        4, 5 -> "Moderate"
        6, 7 -> "Hard"
        8, 9 -> "Very hard"
        else -> "Max effort"
    }
}
