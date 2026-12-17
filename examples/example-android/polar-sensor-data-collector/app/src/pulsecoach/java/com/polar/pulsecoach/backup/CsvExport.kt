package com.polar.pulsecoach.backup

import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.data.MeasurementEntity
import com.polar.pulsecoach.data.RecordedSessionEntity
import com.polar.pulsecoach.data.WeightEntryEntity
import com.polar.pulsecoach.data.WorkoutDetailEntity
import com.polar.pulsecoach.heart.HrvResult
import com.polar.pulsecoach.sessions.Activity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Spreadsheet exports. Dates are ISO (2026-12-17 08:05) in the phone's time zone and decimals
 * use a dot, so any spreadsheet app reads them the same way whatever the phone's language.
 */
object CsvExport {

    enum class Kind(val label: String, val fileName: String) {
        WEIGHT("Weight and body fat", "weight"),
        MEASUREMENTS("Measurements", "measurements"),
        SESSIONS("Sessions", "sessions"),
        HRV("HRV checks", "hrv")
    }

    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

    fun weight(rows: List<WeightEntryEntity>, zone: ZoneId): String = csv(
        listOf("date", "weight_kg", "body_fat_percent"),
        rows.sortedBy { it.timestamp }.map { listOf(time(it.timestamp, zone), num(it.weightKg), it.bodyFatPercent?.let(::num)) }
    )

    fun measurements(rows: List<MeasurementEntity>, zone: ZoneId): String = csv(
        listOf("date", "site", "value_cm"),
        rows.sortedBy { it.timestamp }.map { m ->
            val site = MeasurementSite.values().firstOrNull { it.name == m.site }?.displayName ?: m.site
            listOf(time(m.timestamp, zone), site, num(m.valueCm))
        }
    )

    fun sessions(rows: List<RecordedSessionEntity>, details: List<WorkoutDetailEntity>, zone: ZoneId): String {
        val bySession = details.associateBy { it.sessionId }
        return csv(
            listOf("start", "end", "duration_min", "activity", "avg_bpm", "max_bpm", "effort_rpe", "notes"),
            rows.sortedBy { it.startedAt }.map { s ->
                val d = bySession[s.id]
                listOf(
                    time(s.startedAt, zone),
                    s.endedAt?.let { time(it, zone) },
                    s.endedAt?.let { num((it - s.startedAt) / 60_000f) },
                    d?.let { Activity.fromId(it.activity)?.label ?: it.activity },
                    s.avgBpm?.toString(),
                    s.maxBpm?.toString(),
                    d?.rpe?.toString(),
                    d?.notes
                )
            }
        )
    }

    fun hrv(rows: List<HrvResult>, zone: ZoneId): String = csv(
        listOf("date", "rmssd_ms", "avg_bpm"),
        rows.sortedBy { it.timestamp }.map { listOf(time(it.timestamp, zone), num(it.rmssdMs), it.avgBpm?.toString()) }
    )

    private fun time(ms: Long, zone: ZoneId) = DATE_TIME.format(Instant.ofEpochMilli(ms).atZone(zone))

    private fun num(v: Float) = String.format(Locale.ROOT, "%.1f", v)

    private fun csv(header: List<String>, rows: List<List<String?>>): String = buildString {
        append(header.joinToString(",")).append("\r\n")
        for (row in rows) append(row.joinToString(",") { cell(it) }).append("\r\n")
    }

    /** RFC 4180 quoting; a leading = + - @ is prefixed so spreadsheets don't run notes as formulas. */
    private fun cell(v: String?): String {
        if (v == null) return ""
        val safe = if (v.isNotEmpty() && v[0] in "=+-@" && v.toDoubleOrNull() == null) "'$v" else v
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
