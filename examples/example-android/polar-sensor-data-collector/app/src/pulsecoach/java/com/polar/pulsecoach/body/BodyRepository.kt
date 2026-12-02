package com.polar.pulsecoach.body

import android.net.Uri
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.UserProfile
import com.polar.pulsecoach.data.BodyDao
import com.polar.pulsecoach.data.MeasurementEntity
import com.polar.pulsecoach.data.PhotoCheckInEntity
import com.polar.pulsecoach.data.ProgressPhotoEntity
import com.polar.pulsecoach.data.WeightEntryEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File

/** Everything the Body screen shows for the signed-in user. */
data class BodyData(
    val profile: UserProfile,
    val weights: List<WeightEntry>,
    val measurements: List<Measurement>,
    val checkIns: List<PhotoCheckIn>
)

/** Body log of the signed-in user: weigh-ins, tape measurements and progress photos. */
class BodyRepository(
    private val dao: BodyDao,
    private val auth: AuthRepository,
    private val photos: PhotoStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val data: Flow<BodyData?> = auth.session.flatMapLatest { session ->
        val owner = session?.profile?.email ?: return@flatMapLatest flowOf(null)
        combine(
            dao.weightEntries(owner),
            dao.measurements(owner),
            dao.checkIns(owner),
            dao.photos(owner)
        ) { w, m, c, p ->
            BodyData(
                profile = session.profile,
                weights = w.map { WeightEntry(it.id, it.timestamp, it.weightKg, it.bodyFatPercent) },
                measurements = m.mapNotNull { e ->
                    MeasurementSite.fromId(e.site)?.let { Measurement(e.id, it, e.valueCm, e.timestamp) }
                },
                checkIns = c.map { ci ->
                    PhotoCheckIn(ci.id, ci.timestamp, p.filter { it.checkInId == ci.id }.mapNotNull { ph ->
                        runCatching { PhotoAngle.valueOf(ph.angle) }.getOrNull()?.let {
                            it to ProgressPhoto(ph.id, ph.checkInId, it, ph.path, ph.takenAt)
                        }
                    }.toMap())
                }
            )
        }
    }

    /** Logs a weigh-in and makes it the profile's current weight / body fat. */
    suspend fun addWeight(weightKg: Float, bodyFatPercent: Float?) = withContext(ioDispatcher) {
        val profile = currentProfile()
        dao.insertWeight(WeightEntryEntity(ownerEmail = profile.email, timestamp = clock(), weightKg = weightKg, bodyFatPercent = bodyFatPercent))
        auth.updateProfile(profile.copy(weightKg = weightKg, bodyFatPercent = bodyFatPercent ?: profile.bodyFatPercent))
    }

    /** Deletes a weigh-in; the profile falls back to the newest remaining one. */
    suspend fun deleteWeight(id: Long) = withContext(ioDispatcher) {
        val profile = currentProfile()
        dao.deleteWeight(profile.email, id)
        val remaining = dao.weightEntries(profile.email).first()
        val newest = remaining.firstOrNull() ?: return@withContext
        val newestFat = remaining.firstOrNull { it.bodyFatPercent != null }?.bodyFatPercent
        auth.updateProfile(profile.copy(weightKg = newest.weightKg, bodyFatPercent = newestFat ?: profile.bodyFatPercent))
    }

    suspend fun addMeasurement(site: MeasurementSite, valueCm: Float) = withContext(ioDispatcher) {
        val owner = currentProfile().email
        dao.insertMeasurement(MeasurementEntity(ownerEmail = owner, site = site.name, valueCm = valueCm, timestamp = clock()))
    }

    suspend fun setPhotoReminderWeeks(weeks: Int) = withContext(ioDispatcher) {
        auth.updateProfile(currentProfile().copy(photoReminderWeeks = weeks))
    }

    /** Where the camera should write a new photo for the signed-in user. */
    fun newCaptureTarget(): Pair<File, Uri> = photos.newCaptureTarget(currentProfile().email)

    /** Saves a photo the camera wrote to [file] (from [newCaptureTarget]). */
    suspend fun addCapturedPhoto(angle: PhotoAngle, file: File) = withContext(ioDispatcher) {
        if (file.length() == 0L) { file.delete(); return@withContext }
        attachPhoto(angle, file)
    }

    /** Copies a picked image into private storage and attaches it to the open check-in. */
    suspend fun addPickedPhoto(angle: PhotoAngle, source: Uri) = withContext(ioDispatcher) {
        attachPhoto(angle, photos.importFromUri(currentProfile().email, source))
    }

    /** Discards a capture the user cancelled. */
    fun discardCapture(file: File) = photos.delete(file.path)

    private suspend fun attachPhoto(angle: PhotoAngle, file: File) {
        val owner = currentProfile().email
        val now = clock()
        val checkIns = dao.checkIns(owner).first().map { PhotoCheckIn(it.id, it.timestamp, emptyMap()) }
        val checkInId = BodyStats.openCheckIn(checkIns, now)?.id
            ?: dao.insertCheckIn(PhotoCheckInEntity(ownerEmail = owner, timestamp = now))
        // One photo per angle per check-in: a new one replaces the old.
        dao.photoFor(owner, checkInId, angle.name)?.let { old ->
            dao.deletePhoto(owner, old.id)
            photos.delete(old.path)
        }
        dao.insertPhoto(ProgressPhotoEntity(ownerEmail = owner, checkInId = checkInId, angle = angle.name, path = file.path, takenAt = now))
    }

    private fun currentProfile(): UserProfile =
        auth.session.value?.profile ?: throw IllegalStateException("Not signed in")
}
