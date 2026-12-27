package com.floatingscreentime.app.data

import androidx.annotation.StringRes
import com.floatingscreentime.app.R
import android.content.Context
import androidx.room.withTransaction
import com.floatingscreentime.app.core.*
import com.floatingscreentime.app.measurement.PermissionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

data class RecorderStatus(val running: Boolean = false, @param:StringRes val text: Int = R.string.status_preparing)

class ScreenTimeRepository(private val context: Context, private val database: ScreenTimeDatabase) {
    private val dao = database.usageDao()
    private val mutex = Mutex()
    private val engine = MeasurementEngine()
    private val revision = MutableStateFlow(0L)
    private var lastSave = 0L
    @Volatile private var owner: String? = null
    fun claimSession(id: String) { owner = id }
    val status = MutableStateFlow(RecorderStatus())
    private fun changed() { revision.update { it + 1 } }

    suspend fun update(flush: Boolean = false, clockChanged: Boolean = false) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val sample = PermissionController.sample(context)
            var boundary = dao.boundary()
            if (boundary == null && sample.permitted) {
                boundary = RecordingBoundary(generation = 1, startUtcMillis = sample.utc)
                dao.putBoundary(boundary)
            }
            val old = engine.last
            // Observe only the current live screen/keyguard state; no system usage history access.
            engine.advance(sample, clockChanged)
            if (boundary != null && (flush || sample.elapsed - lastSave >= 15_000 || old?.active != sample.active)) {
                persist(boundary, sample)
            }
            changed()
        }
    }

    private suspend fun persist(boundary: RecordingBoundary, sample: ClockSample) {
        val pending = engine.preview()
        database.withTransaction {
            // Generation is checked in the same transaction as insertion.
            if (dao.boundary()?.generation != boundary.generation) return@withTransaction
            // Extend the same session/hour row at checkpoints instead of growing one row per tick.
            dao.insertCoverage(pending.map {
                val previous = dao.coverageById(it.id)
                if (previous == null) MeasurementCoverage(it.id, it.start, it.end, it.date,
                    it.hour, it.zone, it.offset, boundary.generation)
                else previous.copy(endUtcMillis = maxOf(previous.endUtcMillis, it.end))
            })
            dao.insertUsage(pending.filter { it.used > 0 }.map {
                val previous = dao.usageById(it.id)
                if (previous == null) UsageInterval(it.id, it.start, it.end, it.used, it.zone,
                    it.offset, it.date, it.hour, boundary.generation)
                else previous.copy(endUtcMillis = maxOf(previous.endUtcMillis, it.end),
                    durationMillis = CheckpointMerge.used(previous.endUtcMillis, previous.durationMillis, it))
            })
            dao.putCheckpoint(RecorderCheckpoint(generation = boundary.generation, utc = sample.utc,
                elapsed = sample.elapsed, boot = sample.boot, zone = sample.zone))
        }
        engine.persisted()
        lastSave = sample.elapsed
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val sample = PermissionController.sample(context)
            database.withTransaction {
                val next = (dao.boundary()?.generation ?: 0) + 1
                dao.clearUsage(); dao.clearCoverage(); dao.clearCheckpoint()
                dao.putBoundary(RecordingBoundary(generation = next, startUtcMillis = sample.utc))
            }
            engine.reset(if (status.value.running) sample else null)
            lastSave = sample.elapsed
            changed()
        }
    }

    fun observeAvailableMonths(): Flow<List<YearMonth>> = combine(dao.recordedMonths(), revision) { saved, _ ->
        mutex.withLock {
            val live = engine.preview().filter { it.used > 0 }.map { YearMonth.from(LocalDate.parse(it.date)) }
            MonthNavigation.available(YearMonth.now(), saved.map(YearMonth::parse) + live)
        }
    }.flowOn(Dispatchers.IO)

    fun observeRange(start: LocalDate, end: LocalDate): Flow<Map<LocalDate, DaySummary>> =
        revision.map { snapshot(start, end) }.flowOn(Dispatchers.IO)

    suspend fun snapshot(start: LocalDate, end: LocalDate): Map<LocalDate, DaySummary> = withContext(Dispatchers.IO) {
        mutex.withLock {
            SummaryBuilder.build(dao.usage(start.toString(), end.toString()),
                dao.coverage(start.toString(), end.toString()), engine.preview(),
                if (status.value.running) engine.last else null, start, end)
        }
    }
    suspend fun close(sessionId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (owner != sessionId) return@withLock
            val sample = PermissionController.sample(context)
            engine.advance(sample)
            dao.boundary()?.let { persist(it, sample) }
            engine.reset(null)
            if (owner == sessionId) owner = null
            changed()
        }
    }
    fun setStatus(running: Boolean, @StringRes text: Int) { status.value = RecorderStatus(running, text); changed() }
}
