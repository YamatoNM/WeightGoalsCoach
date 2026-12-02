package com.polar.pulsecoach.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Local Pulse Coach database. Every row carries [ownerEmail] because several local
 * accounts can share one phone. Later steps (sessions, HR, goals) add their tables here.
 */
@Database(
    entities = [WeightEntryEntity::class, MeasurementEntity::class, PhotoCheckInEntity::class, ProgressPhotoEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun bodyDao(): BodyDao
}

@Entity(tableName = "weight_entry", indices = [Index("ownerEmail", "timestamp")])
data class WeightEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    val timestamp: Long,
    val weightKg: Float,
    val bodyFatPercent: Float?
)

@Entity(tableName = "measurement", indices = [Index("ownerEmail", "timestamp")])
data class MeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    /** [com.polar.pulsecoach.body.MeasurementSite] name. */
    val site: String,
    val valueCm: Float,
    val timestamp: Long
)

@Entity(tableName = "photo_check_in", indices = [Index("ownerEmail", "timestamp")])
data class PhotoCheckInEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    val timestamp: Long
)

@Entity(tableName = "progress_photo", indices = [Index("checkInId"), Index("ownerEmail")])
data class ProgressPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    val checkInId: Long,
    /** [com.polar.pulsecoach.body.PhotoAngle] name. */
    val angle: String,
    /** Absolute path in the app's private files dir. */
    val path: String,
    val takenAt: Long
)

@Dao
interface BodyDao {
    @Query("SELECT * FROM weight_entry WHERE ownerEmail = :owner ORDER BY timestamp DESC")
    fun weightEntries(owner: String): Flow<List<WeightEntryEntity>>

    @Insert
    suspend fun insertWeight(entry: WeightEntryEntity): Long

    @Query("DELETE FROM weight_entry WHERE id = :id AND ownerEmail = :owner")
    suspend fun deleteWeight(owner: String, id: Long)

    @Query("SELECT * FROM measurement WHERE ownerEmail = :owner ORDER BY timestamp DESC")
    fun measurements(owner: String): Flow<List<MeasurementEntity>>

    @Insert
    suspend fun insertMeasurement(entry: MeasurementEntity): Long

    @Query("SELECT * FROM photo_check_in WHERE ownerEmail = :owner ORDER BY timestamp DESC")
    fun checkIns(owner: String): Flow<List<PhotoCheckInEntity>>

    @Insert
    suspend fun insertCheckIn(entry: PhotoCheckInEntity): Long

    @Query("SELECT * FROM progress_photo WHERE ownerEmail = :owner")
    fun photos(owner: String): Flow<List<ProgressPhotoEntity>>

    @Query("SELECT * FROM progress_photo WHERE ownerEmail = :owner AND checkInId = :checkInId AND angle = :angle")
    suspend fun photoFor(owner: String, checkInId: Long, angle: String): ProgressPhotoEntity?

    @Insert
    suspend fun insertPhoto(entry: ProgressPhotoEntity): Long

    @Query("DELETE FROM progress_photo WHERE id = :id AND ownerEmail = :owner")
    suspend fun deletePhoto(owner: String, id: Long)
}
