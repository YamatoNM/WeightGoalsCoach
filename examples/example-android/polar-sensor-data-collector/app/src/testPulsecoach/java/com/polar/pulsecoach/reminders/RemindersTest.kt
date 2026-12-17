package com.polar.pulsecoach.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RemindersTest {
    private val zone = ZoneId.of("Europe/Chisinau")
    private fun at(text: String): ZonedDateTime = LocalDateTime.parse(text).atZone(zone)

    private val all = ReminderSettings(hrvOn = true, weighInOn = true, photosOn = true)

    @Test
    fun nextFireIsLaterTodayOrTheNextAllowedDay() {
        // Thursday 17 Dec 2026.
        assertEquals(at("2026-12-17T07:30"), Reminders.nextFire(ReminderKind.HRV, all, at("2026-12-17T06:00")))
        assertEquals(at("2026-12-18T07:30"), Reminders.nextFire(ReminderKind.HRV, all, at("2026-12-17T07:30")))
        // Weigh-ins Mon/Wed/Fri: Thursday morning → Friday.
        assertEquals(at("2026-12-18T07:45"), Reminders.nextFire(ReminderKind.WEIGH_IN, all, at("2026-12-17T06:00")))
        // Friday evening → Monday.
        assertEquals(at("2026-12-21T07:45"), Reminders.nextFire(ReminderKind.WEIGH_IN, all, at("2026-12-18T20:00")))
        // One day a week, already past today → same weekday next week.
        val thursdays = all.copy(weighInDays = setOf(DayOfWeek.THURSDAY))
        assertEquals(at("2026-12-24T07:45"), Reminders.nextFire(ReminderKind.WEIGH_IN, thursdays, at("2026-12-17T08:00")))
    }

    @Test
    fun offOrNoDaysMeansNoAlarm() {
        assertNull(Reminders.nextFire(ReminderKind.HRV, ReminderSettings(), at("2026-12-17T06:00")))
        assertNull(Reminders.nextFire(ReminderKind.WEIGH_IN, all.copy(weighInDays = emptySet()), at("2026-12-17T06:00")))
    }

    @Test
    fun timeInADaylightSavingGapStillFires() {
        // 29 Mar 2026: Berlin jumps from 02:00 to 03:00, so 02:30 doesn't exist that day.
        val berlin = ZoneId.of("Europe/Berlin")
        val s = all.copy(hrvTime = LocalTime.of(2, 30))
        val next = Reminders.nextFire(ReminderKind.HRV, s, LocalDateTime.parse("2026-03-28T12:00").atZone(berlin))!!
        assertEquals(LocalDate.parse("2026-03-29"), next.toLocalDate())
        assertEquals(3, next.hour)
    }

    @Test
    fun remindersAreSkippedWhenAlreadyDone() {
        val today = LocalDate.parse("2026-12-17")
        val none = ReminderState(today, lastHrvDay = null, lastWeighInDay = null, photoDaysUntil = 10)
        assertNotNull(Reminders.message(ReminderKind.HRV, none))
        assertNull(Reminders.message(ReminderKind.HRV, none.copy(lastHrvDay = today)))
        assertNotNull(Reminders.message(ReminderKind.HRV, none.copy(lastHrvDay = today.minusDays(1))))
        assertNull(Reminders.message(ReminderKind.WEIGH_IN, none.copy(lastWeighInDay = today)))
        assertNull(Reminders.message(ReminderKind.PHOTOS, none))
    }

    @Test
    fun photosOnTheDueDayThenWeekly() {
        val thursday = LocalDate.parse("2026-12-17")
        fun photos(until: Long?, day: LocalDate = thursday) = Reminders.message(ReminderKind.PHOTOS, ReminderState(day, null, null, until))
        assertEquals("Progress photos are due", photos(0)?.title)
        assertNull(photos(-3))
        assertEquals("Progress photos are 7 days overdue", photos(-7)?.title)
        assertNull(photos(1))
        // No photos yet: only on Mondays.
        assertNull(photos(null))
        assertEquals("Take your first progress photos", photos(null, LocalDate.parse("2026-12-21"))?.title)
    }

    @Test
    fun settingsRoundTripAndBadTextFallsBack() {
        val s = ReminderSettings(true, LocalTime.of(6, 5), true, LocalTime.of(21, 0), setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY), false, LocalTime.of(9, 15))
        assertEquals("hrv=1@06:05;weigh=1@21:00@2,7;photos=0@09:15", Reminders.encode(s))
        assertEquals(s, Reminders.decode(Reminders.encode(s)))
        assertEquals(ReminderSettings(), Reminders.decode(null))
        assertEquals(ReminderSettings(hrvOn = true), Reminders.decode("hrv=1@25:99;weigh=x;junk"))
    }
}
