package com.polar.pulsecoach.backup

import com.polar.pulsecoach.data.MeasurementEntity
import com.polar.pulsecoach.data.RecordedSessionEntity
import com.polar.pulsecoach.data.WeightEntryEntity
import com.polar.pulsecoach.data.WorkoutDetailEntity
import com.polar.pulsecoach.heart.HrvResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

class CsvExportTest {
    private val savedLocale = Locale.getDefault()
    private val utc = ZoneOffset.UTC

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    private fun at(text: String) = LocalDateTime.parse(text).toInstant(utc).toEpochMilli()

    @Test
    fun weightUsesIsoDatesAndDotDecimalsInAnyLocale() {
        Locale.setDefault(Locale.GERMANY)
        val csv = CsvExport.weight(
            listOf(
                WeightEntryEntity(ownerEmail = "a", timestamp = at("2026-12-17T08:05:00"), weightKg = 70.5f, bodyFatPercent = null),
                WeightEntryEntity(ownerEmail = "a", timestamp = at("2026-12-10T07:00:00"), weightKg = 71f, bodyFatPercent = 18.25f)
            ),
            utc
        )
        assertEquals("date,weight_kg,body_fat_percent\r\n2026-12-10 07:00,71.0,18.3\r\n2026-12-17 08:05,70.5,\r\n", csv)
    }

    @Test
    fun sessionsQuoteNotesAndGuardFormulas() {
        val s1 = RecordedSessionEntity(id = 1, ownerEmail = "a", deviceId = "d", startedAt = at("2026-12-17T11:15:00"), endedAt = at("2026-12-17T11:16:05"), avgBpm = 79, maxBpm = 88)
        val s2 = RecordedSessionEntity(id = 2, ownerEmail = "a", deviceId = "d", startedAt = at("2026-12-18T09:00:00"))
        val csv = CsvExport.sessions(
            listOf(s2, s1),
            listOf(WorkoutDetailEntity(1, "a", "RUN", "easy, \"felt good\"", 4), WorkoutDetailEntity(2, "a", "OTHER", "=1+1", null)),
            utc
        )
        assertEquals(
            "start,end,duration_min,activity,avg_bpm,max_bpm,effort_rpe,notes\r\n" +
                "2026-12-17 11:15,2026-12-17 11:16,1.1,Run,79,88,4,\"easy, \"\"felt good\"\"\"\r\n" +
                "2026-12-18 09:00,,,Other,,,,'=1+1\r\n",
            csv
        )
    }

    @Test
    fun measurementsAndHrvUseReadableNames() {
        val m = CsvExport.measurements(listOf(MeasurementEntity(ownerEmail = "a", site = "WAIST", valueCm = 80f, timestamp = at("2026-12-17T08:00:00"))), utc)
        assertEquals("date,site,value_cm\r\n2026-12-17 08:00,Waist,80.0\r\n", m)
        val h = CsvExport.hrv(listOf(HrvResult(at("2026-12-17T07:30:00"), 50f, null)), utc)
        assertEquals("date,rmssd_ms,avg_bpm\r\n2026-12-17 07:30,50.0,\r\n", h)
    }
}
