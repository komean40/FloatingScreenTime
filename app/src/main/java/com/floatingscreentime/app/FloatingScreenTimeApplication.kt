package com.floatingscreentime.app
import android.app.Application
import androidx.room.Room
import com.floatingscreentime.app.data.*
import kotlinx.coroutines.*

class FloatingScreenTimeApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database: ScreenTimeDatabase by lazy {
        Room.databaseBuilder(this, ScreenTimeDatabase::class.java, "screen-time.db")
            .addMigrations(ScreenTimeDatabase.MIGRATION_1_2).build()
    }
    val settings by lazy { SettingsRepository(this) }
    val repository by lazy { ScreenTimeRepository(this, database) }
}
