package com.polar.pulsecoach.backup

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.data.DailyStepsEntity
import com.polar.pulsecoach.data.GoalEntity
import com.polar.pulsecoach.data.GoalSuggestionDismissalEntity
import com.polar.pulsecoach.data.HrSampleEntity
import com.polar.pulsecoach.data.MeasurementEntity
import com.polar.pulsecoach.data.PhotoCheckInEntity
import com.polar.pulsecoach.data.ProgressPhotoEntity
import com.polar.pulsecoach.data.PulseDatabase
import com.polar.pulsecoach.data.RecordedSessionEntity
import com.polar.pulsecoach.data.WeightEntryEntity
import com.polar.pulsecoach.data.WorkoutDetailEntity
import com.polar.pulsecoach.heart.HrvResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader
import java.io.StringWriter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupFileTest {
    private lateinit var db: PulseDatabase
    private val dao get() = db.backupDao()

    private val me = "me@example.com"
    private val other = "other@example.com"
    private val profile = UserProfile(email = me, name = "Sam", heightCm = 175f, weightKg = 70.5f, age = 23, maxHrOverride = 190, photoReminderWeeks = 8)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PulseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    private fun seed(owner: String) = runBlocking {
        dao.insertWeights(listOf(WeightEntryEntity(ownerEmail = owner, timestamp = 1_000, weightKg = 70.5f, bodyFatPercent = 18f)))
        dao.insertMeasurements(listOf(MeasurementEntity(ownerEmail = owner, site = "WAIST", valueCm = 80f, timestamp = 1_000)))
        val checkIn = dao.insertCheckIn(PhotoCheckInEntity(ownerEmail = owner, timestamp = 2_000))
        dao.insertPhotos(listOf(ProgressPhotoEntity(ownerEmail = owner, checkInId = checkIn, angle = "FRONT", path = "/old/$owner.jpg", takenAt = 2_000)))
        dao.insertGoals(listOf(GoalEntity(ownerEmail = owner, type = "WEIGHT", target = 75f, zone = null, startValue = 70f, createdAt = 3_000, deadlineEpochDay = 20_000)))
        dao.insertDismissals(listOf(GoalSuggestionDismissalEntity(owner, "sessions-3", 4_000)))
        val session = dao.insertSession(RecordedSessionEntity(ownerEmail = owner, deviceId = "E98B0925", startedAt = 5_000, endedAt = 65_000, sampleCount = 2, avgBpm = 80, maxBpm = 88))
        val running = dao.insertSession(RecordedSessionEntity(ownerEmail = owner, deviceId = "E98B0925", startedAt = 90_000))
        dao.insertDetails(listOf(WorkoutDetailEntity(session, owner, "RUN", "easy, \"felt good\"", 4)))
        dao.insertHrSamples(
            listOf(
                HrSampleEntity(ownerEmail = owner, timestamp = 5_000, bpm = 78, sessionId = session),
                HrSampleEntity(ownerEmail = owner, timestamp = 6_000, bpm = 88, sessionId = session),
                HrSampleEntity(ownerEmail = owner, timestamp = 7_000, bpm = 70, sessionId = null),
                HrSampleEntity(ownerEmail = owner, timestamp = 95_000, bpm = 90, sessionId = running)
            )
        )
        dao.insertSteps(listOf(DailyStepsEntity(owner, 20_439, 129)))
    }

    private fun backup(owner: String = me, withPhotos: Boolean = true): String = runBlocking {
        val out = StringWriter()
        BackupFile.write(out, dao, owner, profile, listOf(HrvResult(8_000, 50f, 74)), exportedAt = 9_000) { p ->
            if (withPhotos) "photos/${p.id}.jpg" else null
        }
        out.toString()
    }

    private fun restore(json: String, owner: String = me, photos: (String) -> String? = { "/new/$it" }) = runBlocking {
        db.withTransaction {
            dao.deleteDetails(owner); dao.deleteHrSamples(owner); dao.deleteSessions(owner)
            dao.deletePhotos(owner); dao.deleteCheckIns(owner); dao.deleteWeights(owner); dao.deleteMeasurements(owner)
            dao.deleteGoals(owner); dao.deleteDismissals(owner); dao.deleteSteps(owner)
            BackupFile.restore(StringReader(json), dao, owner, photos)
        }
    }

    @Test
    fun roundTripKeepsEverythingAndLinks() = runBlocking {
        seed(me)
        seed(other)
        val json = backup()
        val restored = restore(json)

        assertEquals(BackupFile.Counts(1, 1, 1, 1, 2, 4, 1, 1), restored.counts)
        assertEquals(me, restored.header.account)
        assertEquals(listOf(HrvResult(8_000, 50f, 74)), restored.hrv)
        assertEquals(190, restored.profile!!.applyTo(UserProfile(email = me, name = "x")).maxHrOverride)

        val sessions = dao.sessions(me)
        assertEquals(2, sessions.size)
        val finished = sessions.first { it.startedAt == 5_000L }
        assertEquals(65_000L, finished.endedAt)
        // A recording that was running at backup time comes back finished, never running.
        assertEquals(90_000L, sessions.first { it.startedAt == 90_000L }.endedAt)

        val samples = dao.hrSamplesAfter(me, 0, 100)
        assertEquals(listOf(78, 88, 70, 90), samples.map { it.bpm })
        assertEquals(listOf(finished.id, finished.id), samples.filter { it.bpm >= 78 && it.timestamp < 10_000 }.map { it.sessionId })
        assertNull(samples.first { it.bpm == 70 }.sessionId)

        val detail = dao.details(me).single()
        assertEquals(finished.id, detail.sessionId)
        assertEquals("easy, \"felt good\"", detail.notes)

        val photo = dao.photos(me).single()
        assertEquals(dao.checkIns(me).single().id, photo.checkInId)
        assertTrue(photo.path.startsWith("/new/photos/"))

        assertEquals(70.5f, dao.weights(me).single().weightKg)
        assertEquals("sessions-3", dao.dismissals(me).single().suggestionId)
        assertEquals(129, dao.steps(me).single().steps)

        // The other account on the phone is untouched.
        assertEquals(2, dao.sessions(other).size)
        assertEquals("/old/$other.jpg", dao.photos(other).single().path)
    }

    @Test
    fun restoresIntoAnotherAccountAndSkipsMissingPhotos() = runBlocking {
        seed(me)
        val json = backup(withPhotos = false)
        val restored = restore(json, owner = other) { null }
        assertEquals(0, restored.counts.photos)
        assertEquals(1, dao.checkIns(other).size)
        assertEquals(2, dao.sessions(other).size)
        assertEquals(2, dao.sessions(me).size) // the source account is unchanged
    }

    @Test
    fun headerIsReadWithoutTheData() {
        seed(me)
        val header = BackupFile.readHeader(StringReader(backup()))
        assertEquals(BackupFile.Header(BackupFile.VERSION, 9_000, me), header)
    }

    @Test
    fun rejectsOtherFilesAndNewerVersions() {
        for (json in listOf("""{"hello":1}""", """{"format":"pulse-coach-backup","version":99,"weights":[]}""", """{"weights":[],"format":"pulse-coach-backup","version":1}""")) {
            try {
                restore(json)
                fail("accepted $json")
            } catch (e: BackupException) {
                // expected
            }
        }
    }
}
