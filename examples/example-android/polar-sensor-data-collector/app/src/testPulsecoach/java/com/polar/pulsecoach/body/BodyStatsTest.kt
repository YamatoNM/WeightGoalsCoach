package com.polar.pulsecoach.body

import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.ui.body.BodyDrafts
import com.polar.pulsecoach.ui.body.BodyViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class BodyStatsTest {
    private val utc = ZoneOffset.UTC
    private fun day(d: String) = LocalDate.parse(d).atStartOfDay(utc).toInstant().toEpochMilli()
    private fun w(id: Long, date: String, kg: Float, fat: Float? = null) = WeightEntry(id, day(date), kg, fat)
    private fun m(id: Long, site: MeasurementSite, cm: Float, date: String) = Measurement(id, site, cm, day(date))

    // The design's sample log: 17 Sep → 8 Oct.
    private val entries = listOf(
        w(1, "2026-09-17", 79.8f, 19.4f),
        w(2, "2026-09-24", 79.3f, 19.1f),
        w(3, "2026-10-01", 78.9f, 18.9f),
        w(4, "2026-10-08", 78.4f, 18.6f)
    )

    @Test
    fun weightChangeAgainstOldestInLast30Days() {
        val change = BodyStats.weightChange(entries)!!
        assertEquals(-1.4f, change.delta, 0.001f)
        assertEquals(day("2026-09-17"), change.sinceTimestamp)
        assertNull(BodyStats.weightChange(entries.take(1)))
        // Entries older than 30 days are ignored.
        assertEquals(-0.5f, BodyStats.weightChange(listOf(w(1, "2026-08-01", 90f), w(2, "2026-10-01", 78.9f), w(3, "2026-10-08", 78.4f)))!!.delta, 0.001f)
    }

    @Test
    fun bodyFatComparedWithAboutAMonthAgo() {
        assertNull(BodyStats.bodyFatChangeVsLastMonth(entries)) // only 21 days of history
        val longer = entries + w(0, "2026-09-08", 80.2f, 19.4f)
        assertEquals(-0.8f, BodyStats.bodyFatChangeVsLastMonth(longer)!!.delta, 0.001f)
        // A weight-only entry doesn't hide the latest body fat.
        assertEquals(18.6f, BodyStats.latestBodyFat(entries + w(5, "2026-10-09", 78.2f))!!.bodyFatPercent)
    }

    @Test
    fun bmiAndLabels() {
        assertEquals(24.2f, BodyStats.bmi(78.4f, 180f)!!, 0.05f)
        assertEquals("Below range", BodyStats.bmiLabel(18f))
        assertEquals("Within 18.5–24.9", BodyStats.bmiLabel(24.2f))
        assertEquals("Above 25", BodyStats.bmiLabel(27f))
        assertEquals("Above 30", BodyStats.bmiLabel(31f))
    }

    @Test
    fun measurementsLatestChangeRatioAndFullCheck() {
        val all = MeasurementSite.values().mapIndexed { i, s -> m(i.toLong(), s, 50f + i, "2026-09-24") } +
            m(10, MeasurementSite.WAIST, 86f, "2026-10-01") + m(11, MeasurementSite.WAIST, 84f, "2026-10-08") +
            m(12, MeasurementSite.HIPS, 98f, "2026-10-08")
        val latest = BodyStats.latestMeasurements(all)
        assertEquals(84f, latest.getValue(MeasurementSite.WAIST).valueCm)
        assertEquals(-2f, BodyStats.measurementChange(all, MeasurementSite.WAIST)!!, 0.001f)
        assertNull(BodyStats.measurementChange(all, MeasurementSite.THIGH))
        assertEquals(84f / 98f, BodyStats.waistToHip(latest)!!, 0.0001f)
        assertEquals(LocalDate.parse("2026-09-24"), BodyStats.lastFullCheck(all, utc))
        assertNull(BodyStats.lastFullCheck(all.filter { it.site != MeasurementSite.THIGH }, utc))
    }

    @Test
    fun photoCheckInWindowAndReminder() {
        val c = PhotoCheckIn(1, day("2026-10-01"), emptyMap())
        assertEquals(c, BodyStats.openCheckIn(listOf(c), day("2026-10-03")))
        assertNull(BodyStats.openCheckIn(listOf(c), day("2026-10-05")))
        assertEquals(20L, BodyStats.daysUntilNextPhotos(listOf(c), 4, LocalDate.parse("2026-10-09"), utc))
        assertEquals("Next photos in 20 days", BodyStats.nextPhotosLabel(20))
        assertEquals("Photos due today", BodyStats.nextPhotosLabel(0))
        assertEquals("Photos overdue by 3 days", BodyStats.nextPhotosLabel(-3))
        assertEquals("No photos yet", BodyStats.nextPhotosLabel(null))
    }

    @Test
    fun screenStateFallsBackToProfileBeforeFirstWeighIn() {
        val profile = UserProfile(email = "a@b.co", name = "A", heightCm = 180f, weightKg = 80f, bodyFatPercent = 20f)
        val s = BodyViewModel.present(BodyData(profile, emptyList(), emptyList(), emptyList()), BodyDrafts())
        assertEquals("80.0", s.weight)
        assertEquals("From your profile", s.weightDate)
        assertEquals("16.0", s.fatMass)
        assertEquals("64.0", s.leanMass)
        assertEquals("Manual log · height 180 cm", s.eyebrow)
        assertEquals("not measured", s.selectedChange)
    }
}
