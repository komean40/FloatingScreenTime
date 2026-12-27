package com.floatingscreentime.app.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.floatingscreentime.app.core.CoveredHour
import com.floatingscreentime.app.core.HourTotal
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "usage_intervals", indices = [Index("localDate")])
data class UsageInterval(@PrimaryKey val id: String, val startUtcMillis: Long, val endUtcMillis: Long,
    val durationMillis: Long, val zoneId: String, val offsetSeconds: Int, val localDate: String,
    val localHour: Int, val generation: Long)

@Entity(tableName = "measurement_coverage", indices = [Index("localDate")])
data class MeasurementCoverage(@PrimaryKey val id: String, val startUtcMillis: Long, val endUtcMillis: Long,
    val localDate: String, val localHour: Int, val zoneId: String, val offsetSeconds: Int, val generation: Long)

@Entity(tableName = "recording_boundary")
data class RecordingBoundary(@PrimaryKey val id: Int = 1, val generation: Long, val startUtcMillis: Long)

@Entity(tableName = "recorder_checkpoint")
data class RecorderCheckpoint(@PrimaryKey val id: Int = 1, val generation: Long, val utc: Long,
    val elapsed: Long, val boot: Int, val zone: String)

@Dao
interface UsageDao {
    @Query("SELECT DISTINCT substr(localDate,1,7) FROM usage_intervals WHERE durationMillis > 0 ORDER BY substr(localDate,1,7)")
    fun recordedMonths(): Flow<List<String>>
    @Query("SELECT localDate AS date, localHour AS hour, SUM(durationMillis) AS durationMillis FROM usage_intervals WHERE localDate BETWEEN :start AND :end GROUP BY localDate, localHour")
    suspend fun usage(start: String, end: String): List<HourTotal>
    @Query("SELECT DISTINCT localDate AS date, localHour AS hour FROM measurement_coverage WHERE localDate BETWEEN :start AND :end")
    suspend fun coverage(start: String, end: String): List<CoveredHour>
    @Query("SELECT * FROM usage_intervals WHERE id=:id") suspend fun usageById(id: String): UsageInterval?
    @Query("SELECT * FROM measurement_coverage WHERE id=:id") suspend fun coverageById(id: String): MeasurementCoverage?
    @Query("SELECT * FROM recording_boundary WHERE id=1") suspend fun boundary(): RecordingBoundary?
    @Query("SELECT * FROM recorder_checkpoint WHERE id=1") suspend fun checkpoint(): RecorderCheckpoint?
    @Upsert suspend fun insertUsage(rows: List<UsageInterval>)
    @Upsert suspend fun insertCoverage(rows: List<MeasurementCoverage>)
    @Upsert suspend fun putBoundary(value: RecordingBoundary)
    @Upsert suspend fun putCheckpoint(value: RecorderCheckpoint)
    @Query("DELETE FROM usage_intervals") suspend fun clearUsage()
    @Query("DELETE FROM measurement_coverage") suspend fun clearCoverage()
    @Query("DELETE FROM recorder_checkpoint") suspend fun clearCheckpoint()
}

@Database(entities = [UsageInterval::class, MeasurementCoverage::class, RecordingBoundary::class,
    RecorderCheckpoint::class], version = 2, exportSchema = true)
abstract class ScreenTimeDatabase : RoomDatabase() {
    abstract fun usageDao(): UsageDao
    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_usage_intervals_localDate ON usage_intervals(localDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_measurement_coverage_localDate ON measurement_coverage(localDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS recorder_checkpoint (id INTEGER NOT NULL, generation INTEGER NOT NULL, utc INTEGER NOT NULL, elapsed INTEGER NOT NULL, boot INTEGER NOT NULL, zone TEXT NOT NULL, PRIMARY KEY(id))")
            }
        }
    }
}
