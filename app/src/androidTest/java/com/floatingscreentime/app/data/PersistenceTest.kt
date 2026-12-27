package com.floatingscreentime.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersistenceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun versionOneMigrationKeepsUsageAndCoverage() = runBlocking {
        val name = "migration-validation.db"
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            old.execSQL("CREATE TABLE usage_intervals (id TEXT NOT NULL PRIMARY KEY, startUtcMillis INTEGER NOT NULL, endUtcMillis INTEGER NOT NULL, durationMillis INTEGER NOT NULL, zoneId TEXT NOT NULL, offsetSeconds INTEGER NOT NULL, localDate TEXT NOT NULL, localHour INTEGER NOT NULL, generation INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE measurement_coverage (id TEXT NOT NULL PRIMARY KEY, startUtcMillis INTEGER NOT NULL, endUtcMillis INTEGER NOT NULL, localDate TEXT NOT NULL, localHour INTEGER NOT NULL, zoneId TEXT NOT NULL, offsetSeconds INTEGER NOT NULL, generation INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE recording_boundary (id INTEGER NOT NULL PRIMARY KEY, generation INTEGER NOT NULL, startUtcMillis INTEGER NOT NULL)")
            old.execSQL("INSERT INTO usage_intervals VALUES ('old',1000,6000,5000,'Asia/Seoul',32400,'2026-11-14',9,1)")
            old.execSQL("INSERT INTO measurement_coverage VALUES ('old',1000,6000,'2026-11-14',9,'Asia/Seoul',32400,1)")
            old.execSQL("INSERT INTO recording_boundary VALUES (1,1,1000)")
            old.version = 1
        }
        val migrated = Room.databaseBuilder(context, ScreenTimeDatabase::class.java, name)
            .addMigrations(ScreenTimeDatabase.MIGRATION_1_2).build()
        try {
            val dao = migrated.usageDao()
            assertEquals(5000L, dao.usage("2026-11-14", "2026-11-14").single().durationMillis)
            assertEquals(1, dao.coverage("2026-11-14", "2026-11-14").size)
            assertEquals(1L, dao.boundary()!!.generation)
            dao.putCheckpoint(RecorderCheckpoint(generation=1,utc=6000,elapsed=5000,boot=1,zone="Asia/Seoul"))
            assertEquals(5000L, dao.checkpoint()!!.elapsed)
        } finally { migrated.close(); context.deleteDatabase(name) }
    }

    @Test fun deletingUsageAdvancesBoundaryAndPreservesWidgetPreferences() = runBlocking {
        val name = "delete-validation.db"
        context.deleteDatabase(name)
        val db = Room.databaseBuilder(context, ScreenTimeDatabase::class.java, name).build()
        val preferences = SettingsRepository(context)
        val previous = preferences.settings.first()
        try {
            preferences.setEnabled(false); preferences.setMovementLocked(true)
            val dao = db.usageDao()
            dao.putBoundary(RecordingBoundary(generation=7,startUtcMillis=1000))
            dao.insertUsage(listOf(UsageInterval("old",1000,6000,5000,"Asia/Seoul",32400,"2026-11-14",9,7)))
            dao.insertCoverage(listOf(MeasurementCoverage("old",1000,6000,"2026-11-14",9,"Asia/Seoul",32400,7)))
            dao.putCheckpoint(RecorderCheckpoint(generation=7,utc=6000,elapsed=5000,boot=1,zone="Asia/Seoul"))
            ScreenTimeRepository(context,db).clearAll()
            assertEquals(8L,dao.boundary()!!.generation)
            assertTrue(dao.usage("0001-01-01","9999-12-31").isEmpty())
            assertTrue(dao.coverage("0001-01-01","9999-12-31").isEmpty())
            assertNull(dao.checkpoint())
            val after = preferences.settings.first()
            assertFalse(after.enabled); assertTrue(after.movementLocked)
        } finally {
            preferences.setEnabled(previous.enabled); preferences.setMovementLocked(previous.movementLocked)
            db.close(); context.deleteDatabase(name)
        }
    }
}
