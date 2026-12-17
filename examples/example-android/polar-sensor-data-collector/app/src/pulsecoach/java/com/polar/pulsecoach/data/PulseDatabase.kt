package com.polar.pulsecoach.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Local Pulse Coach database. Every row carries [ownerEmail] because several local
 * accounts can share one phone. Later steps (sessions, HR) add their tables here.
 *
 * Version history: 1 body log, 2 goals ([MIGRATION_1_2]), 3 Verity Sense HR samples and
 * recorded sessions ([MIGRATION_2_3]), 4 phone step counts per day ([MIGRATION_3_4]), 5 workout details (activity, notes,
 * effort) per recorded session ([MIGRATION_4_5]). Add a migration for every version bump so users
 * keep their data. Migration SQL must match the generated `PulseDatabase_Impl` exactly
 * (MigrationSqlTest checks this).
 */
@Database(
    entities = [
        WeightEntryEntity::class, MeasurementEntity::class, PhotoCheckInEntity::class, ProgressPhotoEntity::class,
        GoalEntity::class, GoalSuggestionDismissalEntity::class,
        HrSampleEntity::class, RecordedSessionEntity::class,
        DailyStepsEntity::class,
        WorkoutDetailEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun bodyDao(): BodyDao
    abstract fun goalDao(): GoalDao
    abstract fun deviceDao(): DeviceDao
    abstract fun stepsDao(): StepsDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun backupDao(): BackupDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`ownerEmail` TEXT NOT NULL, `type` TEXT NOT NULL, `target` REAL NOT NULL, `zone` INTEGER, " +
                        "`startValue` REAL, `createdAt` INTEGER NOT NULL, `deadlineEpochDay` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_goal_ownerEmail` ON `goal` (`ownerEmail`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal_suggestion_dismissal` (`ownerEmail` TEXT NOT NULL, " +
                        "`suggestionId` TEXT NOT NULL, `dismissedAt` INTEGER NOT NULL, PRIMARY KEY(`ownerEmail`, `suggestionId`))"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `hr_sample` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`ownerEmail` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `bpm` INTEGER NOT NULL, `sessionId` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hr_sample_ownerEmail_timestamp` ON `hr_sample` (`ownerEmail`, `timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hr_sample_sessionId` ON `hr_sample` (`sessionId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recorded_session` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`ownerEmail` TEXT NOT NULL, `deviceId` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER, " +
                        "`sampleCount` INTEGER NOT NULL, `avgBpm` INTEGER, `maxBpm` INTEGER)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recorded_session_ownerEmail_startedAt` ON `recorded_session` (`ownerEmail`, `startedAt`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `daily_steps` (`ownerEmail` TEXT NOT NULL, `epochDay` INTEGER NOT NULL, " +
                        "`steps` INTEGER NOT NULL, PRIMARY KEY(`ownerEmail`, `epochDay`))"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workout_detail` (`sessionId` INTEGER NOT NULL, `ownerEmail` TEXT NOT NULL, " +
                        "`activity` TEXT NOT NULL, `notes` TEXT, `rpe` INTEGER, PRIMARY KEY(`sessionId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_detail_ownerEmail` ON `workout_detail` (`ownerEmail`)")
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
    }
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

@Entity(tableName = "goal", indices = [Index("ownerEmail")])
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    /** [com.polar.pulsecoach.goals.GoalType] name. */
    val type: String,
    val target: Float,
    val zone: Int?,
    val startValue: Float?,
    val createdAt: Long,
    val deadlineEpochDay: Long?
)

/** "Not now" on a Coach goal suggestion; it comes back after a snooze period. */
@Entity(tableName = "goal_suggestion_dismissal", primaryKeys = ["ownerEmail", "suggestionId"])
data class GoalSuggestionDismissalEntity(
    val ownerEmail: String,
    val suggestionId: String,
    val dismissedAt: Long
)

@Dao
interface GoalDao {
    @Query("SELECT * FROM goal WHERE ownerEmail = :owner ORDER BY createdAt")
    fun goals(owner: String): Flow<List<GoalEntity>>

    @Insert
    suspend fun insertGoal(goal: GoalEntity): Long

    @Query("DELETE FROM goal WHERE id = :id AND ownerEmail = :owner")
    suspend fun deleteGoal(owner: String, id: Long)

    @Query("SELECT * FROM goal_suggestion_dismissal WHERE ownerEmail = :owner")
    fun dismissals(owner: String): Flow<List<GoalSuggestionDismissalEntity>>

    @Upsert
    suspend fun dismiss(entry: GoalSuggestionDismissalEntity)
}

/**
 * One heart-rate reading from the Verity Sense. [sessionId] is set for readings taken during a
 * recorded session (about one a second); readings outside sessions are averaged into one row
 * every 30 seconds and have no session.
 */
@Entity(tableName = "hr_sample", indices = [Index("ownerEmail", "timestamp"), Index("sessionId")])
data class HrSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    val timestamp: Long,
    val bpm: Int,
    val sessionId: Long? = null
)

/** A recording the user started and stopped. [endedAt] is null while it is running. */
@Entity(tableName = "recorded_session", indices = [Index("ownerEmail", "startedAt")])
data class RecordedSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerEmail: String,
    val deviceId: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val sampleCount: Int = 0,
    val avgBpm: Int? = null,
    val maxBpm: Int? = null
)

@Dao
interface DeviceDao {
    @Insert
    suspend fun insertSamples(samples: List<HrSampleEntity>)

    @Query("SELECT * FROM hr_sample WHERE ownerEmail = :owner AND timestamp >= :from AND timestamp < :to ORDER BY timestamp")
    suspend fun samplesBetween(owner: String, from: Long, to: Long): List<HrSampleEntity>

    @Query("SELECT * FROM hr_sample WHERE ownerEmail = :owner AND sessionId = :sessionId ORDER BY timestamp")
    suspend fun sessionSamples(owner: String, sessionId: Long): List<HrSampleEntity>

    /** Changes whenever new samples are stored; cheap to observe. */
    @Query("SELECT MAX(timestamp) FROM hr_sample WHERE ownerEmail = :owner")
    fun lastSampleTime(owner: String): Flow<Long?>

    @Insert
    suspend fun insertSession(session: RecordedSessionEntity): Long

    @Update
    suspend fun updateSession(session: RecordedSessionEntity)

    @Query("SELECT * FROM recorded_session WHERE id = :id AND ownerEmail = :owner")
    suspend fun session(owner: String, id: Long): RecordedSessionEntity?

    @Query("SELECT * FROM recorded_session WHERE ownerEmail = :owner ORDER BY startedAt DESC")
    fun sessions(owner: String): Flow<List<RecordedSessionEntity>>

    @Query("SELECT * FROM recorded_session WHERE endedAt IS NULL")
    suspend fun unfinishedSessions(): List<RecordedSessionEntity>

    @Query("DELETE FROM recorded_session WHERE id = :id AND ownerEmail = :owner")
    suspend fun deleteSession(owner: String, id: Long)

    @Query("DELETE FROM hr_sample WHERE sessionId = :sessionId AND ownerEmail = :owner")
    suspend fun deleteSessionSamples(owner: String, sessionId: Long)
}

/** Steps counted by the phone on one local day ([java.time.LocalDate.toEpochDay]). */
@Entity(tableName = "daily_steps", primaryKeys = ["ownerEmail", "epochDay"])
data class DailyStepsEntity(
    val ownerEmail: String,
    val epochDay: Long,
    val steps: Int
)

@Dao
interface StepsDao {
    @Upsert
    suspend fun upsert(entry: DailyStepsEntity)

    @Query("SELECT steps FROM daily_steps WHERE ownerEmail = :owner AND epochDay = :epochDay")
    suspend fun stepsOn(owner: String, epochDay: Long): Int?

    @Query("SELECT steps FROM daily_steps WHERE ownerEmail = :owner AND epochDay = :epochDay")
    fun observeStepsOn(owner: String, epochDay: Long): Flow<Int?>

    @Query("SELECT * FROM daily_steps WHERE ownerEmail = :owner AND epochDay BETWEEN :fromDay AND :toDay ORDER BY epochDay")
    fun between(owner: String, fromDay: Long, toDay: Long): Flow<List<DailyStepsEntity>>
}

/**
 * What the user said about one recorded session ([RecordedSessionEntity.id]): the activity
 * picked before starting, and notes and effort (RPE 1–10) added after stopping.
 */
@Entity(tableName = "workout_detail", indices = [Index("ownerEmail")])
data class WorkoutDetailEntity(
    @PrimaryKey val sessionId: Long,
    val ownerEmail: String,
    /** [com.polar.pulsecoach.sessions.Activity] name. */
    val activity: String,
    val notes: String? = null,
    val rpe: Int? = null
)

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workout_detail WHERE ownerEmail = :owner")
    fun details(owner: String): Flow<List<WorkoutDetailEntity>>

    @Query("SELECT * FROM workout_detail WHERE ownerEmail = :owner AND sessionId = :sessionId")
    suspend fun detail(owner: String, sessionId: Long): WorkoutDetailEntity?

    @Upsert
    suspend fun upsert(detail: WorkoutDetailEntity)

    @Query("DELETE FROM workout_detail WHERE ownerEmail = :owner AND sessionId = :sessionId")
    suspend fun delete(owner: String, sessionId: Long)
}

/**
 * Whole-account reads, deletes and bulk inserts for backup and restore. Adds no tables, so the
 * schema and version stay the same.
 */
@Dao
interface BackupDao {
    @Query("SELECT * FROM weight_entry WHERE ownerEmail = :owner ORDER BY timestamp")
    suspend fun weights(owner: String): List<WeightEntryEntity>

    @Query("SELECT * FROM measurement WHERE ownerEmail = :owner ORDER BY timestamp")
    suspend fun measurements(owner: String): List<MeasurementEntity>

    @Query("SELECT * FROM photo_check_in WHERE ownerEmail = :owner ORDER BY timestamp")
    suspend fun checkIns(owner: String): List<PhotoCheckInEntity>

    @Query("SELECT * FROM progress_photo WHERE ownerEmail = :owner")
    suspend fun photos(owner: String): List<ProgressPhotoEntity>

    @Query("SELECT * FROM goal WHERE ownerEmail = :owner ORDER BY createdAt")
    suspend fun goals(owner: String): List<GoalEntity>

    @Query("SELECT * FROM goal_suggestion_dismissal WHERE ownerEmail = :owner")
    suspend fun dismissals(owner: String): List<GoalSuggestionDismissalEntity>

    @Query("SELECT * FROM recorded_session WHERE ownerEmail = :owner ORDER BY startedAt")
    suspend fun sessions(owner: String): List<RecordedSessionEntity>

    /** One page of HR samples after [afterId]; there can be hundreds of thousands. */
    @Query("SELECT * FROM hr_sample WHERE ownerEmail = :owner AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun hrSamplesAfter(owner: String, afterId: Long, limit: Int): List<HrSampleEntity>

    @Query("SELECT * FROM daily_steps WHERE ownerEmail = :owner ORDER BY epochDay")
    suspend fun steps(owner: String): List<DailyStepsEntity>

    @Query("SELECT * FROM workout_detail WHERE ownerEmail = :owner")
    suspend fun details(owner: String): List<WorkoutDetailEntity>

    @Query("DELETE FROM weight_entry WHERE ownerEmail = :owner") suspend fun deleteWeights(owner: String)
    @Query("DELETE FROM measurement WHERE ownerEmail = :owner") suspend fun deleteMeasurements(owner: String)
    @Query("DELETE FROM progress_photo WHERE ownerEmail = :owner") suspend fun deletePhotos(owner: String)
    @Query("DELETE FROM photo_check_in WHERE ownerEmail = :owner") suspend fun deleteCheckIns(owner: String)
    @Query("DELETE FROM goal WHERE ownerEmail = :owner") suspend fun deleteGoals(owner: String)
    @Query("DELETE FROM goal_suggestion_dismissal WHERE ownerEmail = :owner") suspend fun deleteDismissals(owner: String)
    @Query("DELETE FROM hr_sample WHERE ownerEmail = :owner") suspend fun deleteHrSamples(owner: String)
    @Query("DELETE FROM recorded_session WHERE ownerEmail = :owner") suspend fun deleteSessions(owner: String)
    @Query("DELETE FROM daily_steps WHERE ownerEmail = :owner") suspend fun deleteSteps(owner: String)
    @Query("DELETE FROM workout_detail WHERE ownerEmail = :owner") suspend fun deleteDetails(owner: String)

    @Insert suspend fun insertWeights(rows: List<WeightEntryEntity>)
    @Insert suspend fun insertMeasurements(rows: List<MeasurementEntity>)
    @Insert suspend fun insertCheckIn(row: PhotoCheckInEntity): Long
    @Insert suspend fun insertPhotos(rows: List<ProgressPhotoEntity>)
    @Insert suspend fun insertGoals(rows: List<GoalEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertDismissals(rows: List<GoalSuggestionDismissalEntity>)
    @Insert suspend fun insertSession(row: RecordedSessionEntity): Long
    @Insert suspend fun insertHrSamples(rows: List<HrSampleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertSteps(rows: List<DailyStepsEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertDetails(rows: List<WorkoutDetailEntity>)
}
