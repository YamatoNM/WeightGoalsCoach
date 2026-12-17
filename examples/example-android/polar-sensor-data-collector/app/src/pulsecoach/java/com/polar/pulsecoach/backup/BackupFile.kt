package com.polar.pulsecoach.backup

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.data.BackupDao
import com.polar.pulsecoach.data.DailyStepsEntity
import com.polar.pulsecoach.data.GoalEntity
import com.polar.pulsecoach.data.GoalSuggestionDismissalEntity
import com.polar.pulsecoach.data.HrSampleEntity
import com.polar.pulsecoach.data.MeasurementEntity
import com.polar.pulsecoach.data.PhotoCheckInEntity
import com.polar.pulsecoach.data.ProgressPhotoEntity
import com.polar.pulsecoach.data.RecordedSessionEntity
import com.polar.pulsecoach.data.WeightEntryEntity
import com.polar.pulsecoach.data.WorkoutDetailEntity
import com.polar.pulsecoach.heart.HrvResult
import java.io.IOException
import java.io.Reader
import java.io.Writer

/** A problem with a backup file or the app state, with a message ready for the UI. */
class BackupException(message: String) : IOException(message)

/**
 * The `backup.json` inside a Pulse Coach backup zip: one account's profile, body log, goals,
 * sessions, HR samples, steps and HRV checks. Photos sit next to it in the zip as files.
 *
 * Row ids are not kept: restore inserts fresh rows and maps the old session and check-in ids
 * to the new ones. That is why sessions come before HR samples and workout details, and
 * check-ins before photos.
 */
object BackupFile {
    const val FORMAT = "pulse-coach-backup"
    const val VERSION = 1
    const val JSON_ENTRY = "backup.json"
    const val PHOTO_DIR = "photos/"

    private const val HR_PAGE = 2_000
    private val gson = Gson()

    /** What the start of a backup says about itself. */
    data class Header(val version: Int, val exportedAt: Long, val account: String?)

    /** Profile fields a restore copies back. Email and admin settings stay as they are on the phone. */
    data class ProfileData(
        val name: String? = null,
        val heightCm: Float? = null,
        val weightKg: Float? = null,
        val age: Int? = null,
        val bodyFatPercent: Float? = null,
        val maxHrOverride: Int? = null,
        val coachDataConsent: Boolean? = null,
        val profileCompleted: Boolean? = null,
        val photoReminderWeeks: Int? = null
    ) {
        fun applyTo(p: UserProfile) = p.copy(
            name = name?.takeIf { it.isNotBlank() } ?: p.name,
            heightCm = heightCm,
            weightKg = weightKg,
            age = age,
            bodyFatPercent = bodyFatPercent,
            maxHrOverride = maxHrOverride,
            coachDataConsent = coachDataConsent ?: p.coachDataConsent,
            profileCompleted = profileCompleted ?: p.profileCompleted,
            photoReminderWeeks = photoReminderWeeks
        )

        companion object {
            fun of(p: UserProfile) = ProfileData(
                p.name, p.heightCm, p.weightKg, p.age, p.bodyFatPercent, p.maxHrOverride,
                p.coachDataConsent, p.profileCompleted, p.photoReminderWeeks
            )
        }
    }

    private data class Weight(val t: Long, val kg: Float, val fat: Float?)
    private data class Measure(val t: Long, val site: String, val cm: Float)
    private data class CheckIn(val id: Long, val t: Long)
    private data class Photo(val checkInId: Long, val angle: String, val takenAt: Long, val file: String)
    private data class Goal(val type: String, val target: Float, val zone: Int?, val startValue: Float?, val createdAt: Long, val deadlineEpochDay: Long?)
    private data class Dismissal(val id: String, val at: Long)
    private data class Session(val id: Long, val deviceId: String, val startedAt: Long, val endedAt: Long?, val samples: Int, val avgBpm: Int?, val maxBpm: Int?)
    private data class Detail(val sessionId: Long, val activity: String, val notes: String?, val rpe: Int?)
    private data class Steps(val day: Long, val steps: Int)
    private data class Hrv(val t: Long, val rmssd: Float, val avgBpm: Int?)

    /** What was written or restored, for the message after the operation. */
    data class Counts(
        val weighIns: Int = 0,
        val measurements: Int = 0,
        val photos: Int = 0,
        val goals: Int = 0,
        val sessions: Int = 0,
        val hrSamples: Int = 0,
        val stepDays: Int = 0,
        val hrvChecks: Int = 0
    )

    /** Result of reading a backup into the database: the parts that live outside Room. */
    data class Restored(val header: Header, val profile: ProfileData?, val hrv: List<HrvResult>, val counts: Counts)

    /**
     * Writes [owner]'s data as JSON. [photoFile] gives the zip name for a photo, or null to leave
     * it out (no file, or photos not included); the caller adds those files to the zip.
     */
    suspend fun write(
        out: Writer,
        dao: BackupDao,
        owner: String,
        profile: UserProfile,
        hrv: List<HrvResult>,
        exportedAt: Long,
        photoFile: (ProgressPhotoEntity) -> String?
    ): Counts {
        val w = JsonWriter(out)
        w.beginObject()
        w.name("format").value(FORMAT)
        w.name("version").value(VERSION.toLong())
        w.name("exportedAt").value(exportedAt)
        w.name("account").value(owner)
        w.name("profile"); gson.toJson(ProfileData.of(profile), ProfileData::class.java, w)

        val weights = dao.weights(owner)
        w.name("weights"); gson.toJson(weights.map { Weight(it.timestamp, it.weightKg, it.bodyFatPercent) }, LIST_WEIGHT, w)
        val measurements = dao.measurements(owner)
        w.name("measurements"); gson.toJson(measurements.map { Measure(it.timestamp, it.site, it.valueCm) }, LIST_MEASURE, w)
        w.name("checkIns"); gson.toJson(dao.checkIns(owner).map { CheckIn(it.id, it.timestamp) }, LIST_CHECKIN, w)
        val photos = dao.photos(owner).mapNotNull { p -> photoFile(p)?.let { Photo(p.checkInId, p.angle, p.takenAt, it) } }
        w.name("photos"); gson.toJson(photos, LIST_PHOTO, w)
        val goals = dao.goals(owner)
        w.name("goals"); gson.toJson(goals.map { Goal(it.type, it.target, it.zone, it.startValue, it.createdAt, it.deadlineEpochDay) }, LIST_GOAL, w)
        w.name("dismissals"); gson.toJson(dao.dismissals(owner).map { Dismissal(it.suggestionId, it.dismissedAt) }, LIST_DISMISSAL, w)
        // The screen blocks backups during a recording, but a crashed one can still be unfinished.
        val sessions = dao.sessions(owner)
        w.name("sessions"); gson.toJson(sessions.map { Session(it.id, it.deviceId, it.startedAt, it.endedAt, it.sampleCount, it.avgBpm, it.maxBpm) }, LIST_SESSION, w)
        w.name("workoutDetails"); gson.toJson(dao.details(owner).map { Detail(it.sessionId, it.activity, it.notes, it.rpe) }, LIST_DETAIL, w)

        // [timestamp, bpm, sessionId or null], paged so large histories never sit in memory.
        var hrCount = 0
        w.name("hrSamples").beginArray()
        var after = 0L
        while (true) {
            val page = dao.hrSamplesAfter(owner, after, HR_PAGE)
            if (page.isEmpty()) break
            for (s in page) {
                w.beginArray().value(s.timestamp).value(s.bpm.toLong())
                if (s.sessionId == null) w.nullValue() else w.value(s.sessionId)
                w.endArray()
            }
            hrCount += page.size
            after = page.last().id
        }
        w.endArray()

        val steps = dao.steps(owner)
        w.name("steps"); gson.toJson(steps.map { Steps(it.epochDay, it.steps) }, LIST_STEPS, w)
        w.name("hrv"); gson.toJson(hrv.map { Hrv(it.timestamp, it.rmssdMs, it.avgBpm) }, LIST_HRV, w)
        w.endObject()
        w.flush()
        return Counts(weights.size, measurements.size, photos.size, goals.size, sessions.size, hrCount, steps.size, hrv.size)
    }

    /** Reads only the header fields, to check a file before anything is replaced. */
    fun readHeader(input: Reader): Header {
        val r = JsonReader(input)
        var format: String? = null
        var version: Int? = null
        var exportedAt = 0L
        var account: String? = null
        r.beginObject()
        while (r.hasNext() && (format == null || version == null || account == null)) {
            when (r.nextName()) {
                "format" -> format = r.nextString()
                "version" -> version = r.nextInt()
                "exportedAt" -> exportedAt = r.nextLong()
                "account" -> account = if (r.peek() == JsonToken.NULL) { r.nextNull(); "" } else r.nextString()
                else -> r.skipValue()
            }
        }
        return checked(format, version, exportedAt, account)
    }

    /**
     * Inserts the backup's rows for [owner]. Call inside a transaction, after deleting [owner]'s
     * rows. [photoPath] maps a photo's zip name to where its file now is, or null when missing.
     */
    suspend fun restore(
        input: Reader,
        dao: BackupDao,
        owner: String,
        photoPath: (String) -> String?
    ): Restored {
        val r = JsonReader(input)
        var format: String? = null
        var version: Int? = null
        var exportedAt = 0L
        var account: String? = null
        var profile: ProfileData? = null
        val checkInIds = HashMap<Long, Long>()
        val sessionIds = HashMap<Long, Long>()
        var hrv = emptyList<HrvResult>()
        var counts = Counts()

        r.beginObject()
        while (r.hasNext()) {
            val name = r.nextName()
            // Data only after the header said what this file is.
            if (name !in HEADER_FIELDS && name != "profile") checked(format, version, exportedAt, account)
            when (name) {
                "format" -> format = r.nextString()
                "version" -> version = r.nextInt()
                "exportedAt" -> exportedAt = r.nextLong()
                "account" -> account = if (r.peek() == JsonToken.NULL) { r.nextNull(); "" } else r.nextString()
                "profile" -> profile = gson.fromJson(r, ProfileData::class.java)
                "weights" -> {
                    val rows = read<Weight>(r, LIST_WEIGHT).filter { it.kg.isFinite() && it.kg > 0f }
                    dao.insertWeights(rows.map { WeightEntryEntity(ownerEmail = owner, timestamp = it.t, weightKg = it.kg, bodyFatPercent = it.fat) })
                    counts = counts.copy(weighIns = rows.size)
                }
                "measurements" -> {
                    val rows = read<Measure>(r, LIST_MEASURE).filter { it.cm.isFinite() && it.cm > 0f }
                    dao.insertMeasurements(rows.map { MeasurementEntity(ownerEmail = owner, site = it.site, valueCm = it.cm, timestamp = it.t) })
                    counts = counts.copy(measurements = rows.size)
                }
                "checkIns" -> for (c in read<CheckIn>(r, LIST_CHECKIN)) {
                    checkInIds[c.id] = dao.insertCheckIn(PhotoCheckInEntity(ownerEmail = owner, timestamp = c.t))
                }
                "photos" -> {
                    val rows = read<Photo>(r, LIST_PHOTO).mapNotNull { p ->
                        val checkIn = checkInIds[p.checkInId] ?: return@mapNotNull null
                        val path = photoPath(p.file) ?: return@mapNotNull null
                        ProgressPhotoEntity(ownerEmail = owner, checkInId = checkIn, angle = p.angle, path = path, takenAt = p.takenAt)
                    }
                    dao.insertPhotos(rows)
                    counts = counts.copy(photos = rows.size)
                }
                "goals" -> {
                    val rows = read<Goal>(r, LIST_GOAL)
                    dao.insertGoals(rows.map { GoalEntity(ownerEmail = owner, type = it.type, target = it.target, zone = it.zone, startValue = it.startValue, createdAt = it.createdAt, deadlineEpochDay = it.deadlineEpochDay) })
                    counts = counts.copy(goals = rows.size)
                }
                "dismissals" -> dao.insertDismissals(read<Dismissal>(r, LIST_DISMISSAL).map { GoalSuggestionDismissalEntity(owner, it.id, it.at) })
                "sessions" -> {
                    val rows = read<Session>(r, LIST_SESSION)
                    for (s in rows) {
                        // Never restore a recording as still running: nothing would ever stop it.
                        // An unfinished one ends where it started, so it shows up but adds no time.
                        val ended = s.endedAt ?: s.startedAt
                        sessionIds[s.id] = dao.insertSession(
                            RecordedSessionEntity(ownerEmail = owner, deviceId = s.deviceId, startedAt = s.startedAt, endedAt = ended, sampleCount = s.samples, avgBpm = s.avgBpm, maxBpm = s.maxBpm)
                        )
                    }
                    counts = counts.copy(sessions = rows.size)
                }
                "workoutDetails" -> dao.insertDetails(read<Detail>(r, LIST_DETAIL).mapNotNull { d ->
                    sessionIds[d.sessionId]?.let { WorkoutDetailEntity(it, owner, d.activity, d.notes, d.rpe) }
                })
                "hrSamples" -> counts = counts.copy(hrSamples = readHrSamples(r, dao, owner, sessionIds))
                "steps" -> {
                    val rows = read<Steps>(r, LIST_STEPS)
                    dao.insertSteps(rows.map { DailyStepsEntity(owner, it.day, it.steps) })
                    counts = counts.copy(stepDays = rows.size)
                }
                "hrv" -> {
                    hrv = read<Hrv>(r, LIST_HRV).filter { it.rmssd.isFinite() && it.rmssd > 0f }.map { HrvResult(it.t, it.rmssd, it.avgBpm) }
                    counts = counts.copy(hrvChecks = hrv.size)
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return Restored(checked(format, version, exportedAt, account), profile, hrv, counts)
    }

    private suspend fun readHrSamples(r: JsonReader, dao: BackupDao, owner: String, sessionIds: Map<Long, Long>): Int {
        var count = 0
        val batch = ArrayList<HrSampleEntity>(HR_PAGE)
        r.beginArray()
        while (r.hasNext()) {
            r.beginArray()
            val t = r.nextLong()
            val bpm = r.nextInt()
            val session = if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else r.nextLong()
            while (r.hasNext()) r.skipValue()
            r.endArray()
            batch += HrSampleEntity(ownerEmail = owner, timestamp = t, bpm = bpm, sessionId = session?.let { sessionIds[it] })
            if (batch.size == HR_PAGE) {
                dao.insertHrSamples(batch.toList()); count += batch.size; batch.clear()
            }
        }
        r.endArray()
        if (batch.isNotEmpty()) { dao.insertHrSamples(batch.toList()); count += batch.size }
        return count
    }

    private fun checked(format: String?, version: Int?, exportedAt: Long, account: String?): Header {
        if (format != FORMAT) throw BackupException("This isn't a Pulse Coach backup.")
        if (version == null || version > VERSION) throw BackupException("This backup is from a newer Pulse Coach. Update the app first.")
        return Header(version, exportedAt, account?.ifEmpty { null })
    }

    private fun <T> read(r: JsonReader, type: java.lang.reflect.Type): List<T> =
        if (r.peek() == JsonToken.NULL) { r.nextNull(); emptyList() } else gson.fromJson<List<T>>(r, type) ?: emptyList()

    private val HEADER_FIELDS = setOf("format", "version", "exportedAt", "account")
    private val LIST_WEIGHT = object : TypeToken<List<Weight>>() {}.type
    private val LIST_MEASURE = object : TypeToken<List<Measure>>() {}.type
    private val LIST_CHECKIN = object : TypeToken<List<CheckIn>>() {}.type
    private val LIST_PHOTO = object : TypeToken<List<Photo>>() {}.type
    private val LIST_GOAL = object : TypeToken<List<Goal>>() {}.type
    private val LIST_DISMISSAL = object : TypeToken<List<Dismissal>>() {}.type
    private val LIST_SESSION = object : TypeToken<List<Session>>() {}.type
    private val LIST_DETAIL = object : TypeToken<List<Detail>>() {}.type
    private val LIST_STEPS = object : TypeToken<List<Steps>>() {}.type
    private val LIST_HRV = object : TypeToken<List<Hrv>>() {}.type
}
