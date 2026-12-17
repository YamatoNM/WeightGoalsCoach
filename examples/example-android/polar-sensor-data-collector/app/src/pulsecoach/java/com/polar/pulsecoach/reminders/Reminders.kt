package com.polar.pulsecoach.reminders

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The reminders Pulse Coach can send. [tab] is the bottom-tab route a tap opens. */
enum class ReminderKind(val id: Int, val label: String, val tab: String) {
    HRV(1, "Morning HRV check", "heart"),
    WEIGH_IN(2, "Weigh-in", "body"),
    PHOTOS(3, "Progress photos", "body");

    companion object {
        fun of(id: Int) = values().firstOrNull { it.id == id }
    }
}

/** One account's reminder choices. All are off until the user turns them on. */
data class ReminderSettings(
    val hrvOn: Boolean = false,
    val hrvTime: LocalTime = LocalTime.of(7, 30),
    val weighInOn: Boolean = false,
    val weighInTime: LocalTime = LocalTime.of(7, 45),
    val weighInDays: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
    val photosOn: Boolean = false,
    val photosTime: LocalTime = LocalTime.of(9, 0)
) {
    fun isOn(kind: ReminderKind) = when (kind) {
        ReminderKind.HRV -> hrvOn
        ReminderKind.WEIGH_IN -> weighInOn && weighInDays.isNotEmpty()
        ReminderKind.PHOTOS -> photosOn
    }

    fun time(kind: ReminderKind): LocalTime = when (kind) {
        ReminderKind.HRV -> hrvTime
        ReminderKind.WEIGH_IN -> weighInTime
        ReminderKind.PHOTOS -> photosTime
    }

    /** Days the reminder can fire on. Photos check every day and decide in [Reminders.shouldNotify]. */
    fun days(kind: ReminderKind): Set<DayOfWeek> =
        if (kind == ReminderKind.WEIGH_IN) weighInDays else DayOfWeek.values().toSet()

    fun withOn(kind: ReminderKind, on: Boolean) = when (kind) {
        ReminderKind.HRV -> copy(hrvOn = on)
        ReminderKind.WEIGH_IN -> copy(weighInOn = on)
        ReminderKind.PHOTOS -> copy(photosOn = on)
    }

    fun withTime(kind: ReminderKind, time: LocalTime) = when (kind) {
        ReminderKind.HRV -> copy(hrvTime = time)
        ReminderKind.WEIGH_IN -> copy(weighInTime = time)
        ReminderKind.PHOTOS -> copy(photosTime = time)
    }

    val anyOn: Boolean get() = ReminderKind.values().any { isOn(it) }
}

/** What has been done, to skip reminders that are no longer needed. */
data class ReminderState(
    val today: LocalDate,
    val lastHrvDay: LocalDate?,
    val lastWeighInDay: LocalDate?,
    /** [com.polar.pulsecoach.body.BodyStats.daysUntilNextPhotos]: null with no photos yet. */
    val photoDaysUntil: Long?
)

data class ReminderMessage(val title: String, val text: String)

object Reminders {
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    /** Next time [kind] should fire strictly after [after], or null when it is off. */
    fun nextFire(kind: ReminderKind, settings: ReminderSettings, after: ZonedDateTime): ZonedDateTime? {
        if (!settings.isOn(kind)) return null
        val days = settings.days(kind)
        val time = settings.time(kind)
        for (offset in 0L..7L) {
            val day = after.toLocalDate().plusDays(offset)
            if (day.dayOfWeek !in days) continue
            // atZone moves a time that falls in a DST gap forward, so it always exists.
            val at = day.atTime(time).atZone(after.zone)
            if (at.isAfter(after)) return at
        }
        return null
    }

    /** Whether a due reminder is still useful, or null when it should be skipped. */
    fun message(kind: ReminderKind, state: ReminderState): ReminderMessage? = when (kind) {
        ReminderKind.HRV ->
            if (state.lastHrvDay == state.today) null
            else ReminderMessage("Morning HRV check", "Sit still for 2 minutes with your Verity Sense on to see how recovered you are.")
        ReminderKind.WEIGH_IN ->
            if (state.lastWeighInDay == state.today) null
            else ReminderMessage("Time to weigh in", "Before breakfast, after the bathroom, is the most consistent. Log it on the Body tab.")
        ReminderKind.PHOTOS -> photos(state)
    }

    private fun photos(state: ReminderState): ReminderMessage? {
        val until = state.photoDaysUntil
        return when {
            // No photos yet: a gentle weekly nudge on Mondays.
            until == null ->
                if (state.today.dayOfWeek == DayOfWeek.MONDAY) ReminderMessage("Take your first progress photos", "Front, side and back. They show changes the scale misses.") else null
            until > 0L -> null
            until == 0L -> ReminderMessage("Progress photos are due", "Front, side and back, in the same light and clothes as last time.")
            // Overdue: remind once a week, not every day.
            -until % 7 == 0L -> ReminderMessage("Progress photos are ${-until} days overdue", "Front, side and back, in the same light and clothes as last time.")
            else -> null
        }
    }

    fun timeLabel(t: LocalTime): String = HHMM.format(t)

    /**
     * Stored as `hrv=1@07:30;weigh=1@07:45@1,3,5;photos=0@09:00` (days are ISO 1 = Monday).
     * Unknown or broken parts fall back to the defaults.
     */
    fun encode(s: ReminderSettings): String = listOf(
        "hrv=${bit(s.hrvOn)}@${timeLabel(s.hrvTime)}",
        "weigh=${bit(s.weighInOn)}@${timeLabel(s.weighInTime)}@" + s.weighInDays.sorted().joinToString(",") { it.value.toString() },
        "photos=${bit(s.photosOn)}@${timeLabel(s.photosTime)}"
    ).joinToString(";")

    fun decode(text: String?): ReminderSettings {
        var s = ReminderSettings()
        for (part in text.orEmpty().split(';')) {
            val (key, value) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: continue
            val f = value.split('@')
            val on = f.getOrNull(0) == "1"
            val time = f.getOrNull(1)?.let { runCatching { LocalTime.parse(it, HHMM) }.getOrNull() }
            when (key) {
                "hrv" -> s = s.copy(hrvOn = on, hrvTime = time ?: s.hrvTime)
                "weigh" -> {
                    val days = f.getOrNull(2)?.split(',')?.mapNotNull { d -> d.toIntOrNull()?.takeIf { it in 1..7 }?.let(DayOfWeek::of) }?.toSet()
                    s = s.copy(weighInOn = on, weighInTime = time ?: s.weighInTime, weighInDays = days ?: s.weighInDays)
                }
                "photos" -> s = s.copy(photosOn = on, photosTime = time ?: s.photosTime)
            }
        }
        return s
    }

    private fun bit(b: Boolean) = if (b) "1" else "0"
}
