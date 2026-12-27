package com.floatingscreentime.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

data class ClockSample(val utc: Long, val elapsed: Long, val boot: Int, val zone: String,
                       val permitted: Boolean, val interactive: Boolean, val unlocked: Boolean) {
    val active get() = permitted && interactive && unlocked
}

data class MeasuredSlice(val id: String, val start: Long, val end: Long, val used: Long,
                         val zone: String, val offset: Int, val date: String, val hour: Int)

object TimeBucketSplitter {
    fun split(start: Long, end: Long, zoneName: String, used: Boolean): List<MeasuredSlice> {
        require(end >= start)
        val zone = ZoneId.of(zoneName)
        val result = mutableListOf<MeasuredSlice>()
        var cursor = start
        while (cursor < end) {
            val instant = Instant.ofEpochMilli(cursor)
            val local = instant.atZone(zone)
            // Fixed current offset finds local hour boundaries; transition boundaries are split too.
            val hourEnd = local.toLocalDateTime().withMinute(0).withSecond(0).withNano(0)
                .plusHours(1).toInstant(local.offset).toEpochMilli()
            val transition = zone.rules.nextTransition(instant)?.instant?.toEpochMilli() ?: Long.MAX_VALUE
            val next = minOf(end, hourEnd, transition)
            check(next > cursor)
            result += MeasuredSlice(UUID.randomUUID().toString(), cursor, next,
                if (used) next - cursor else 0, zoneName, local.offset.totalSeconds,
                local.toLocalDate().toString(), local.hour)
            cursor = next
        }
        return result
    }
}

class MeasurementEngine {
    var last: ClockSample? = null
        private set
    private val pending = mutableListOf<MeasuredSlice>()
    private var committedTail: MeasuredSlice? = null
    fun reset(sample: ClockSample?) { pending.clear(); committedTail = null; last = sample }
    fun advance(sample: ClockSample, clockChanged: Boolean = false) {
        val previous = last
        if (previous != null && previous.boot == sample.boot && sample.elapsed >= previous.elapsed &&
            previous.permitted && sample.permitted) {
            val elapsed = sample.elapsed - previous.elapsed
            val end = previous.utc + elapsed
            val rows = TimeBucketSplitter.split(previous.utc, end, previous.zone, previous.active)
            rows.forEach(::append)
        }
        // Keep the monotonic-to-UTC mapping continuous between explicit clock changes.
        // Millisecond read jitter must not create overlapping/gapped rows every second.
        last = if (!clockChanged && previous != null && previous.boot == sample.boot &&
            sample.elapsed >= previous.elapsed &&
            abs(previous.utc + (sample.elapsed - previous.elapsed) - sample.utc) <= 2_000) {
            sample.copy(utc = previous.utc + (sample.elapsed - previous.elapsed))
        } else sample
    }
    private fun append(row: MeasuredSlice) {
        val tail = pending.lastOrNull()
        if (tail != null && tail.end == row.start && tail.zone == row.zone && tail.offset == row.offset &&
            tail.date == row.date && tail.hour == row.hour && (tail.used > 0) == (row.used > 0)) {
            pending[pending.lastIndex] = tail.copy(end = row.end, used = tail.used + row.used)
        } else {
            val old = committedTail
            val continuation = tail == null && old != null && old.end == row.start && old.zone == row.zone &&
                old.offset == row.offset && old.date == row.date && old.hour == row.hour &&
                (old.used > 0) == (row.used > 0)
            pending += if (continuation) row.copy(id = old!!.id) else row
        }
    }
    fun preview(): List<MeasuredSlice> = pending.toList()
    fun persisted() { pending.lastOrNull()?.let { committedTail = it }; pending.clear() }
}

data class HourTotal(val date: String, val hour: Int, val durationMillis: Long)
data class CoveredHour(val date: String, val hour: Int)
data class DaySummary(val date: LocalDate, val hours: Map<Int, Long>) {
    val duration get() = hours.values.sum()
}

object SummaryBuilder {
    fun build(usage: List<HourTotal>, coverage: List<CoveredHour>, live: List<MeasuredSlice>,
              now: ClockSample?, start: LocalDate, end: LocalDate): Map<LocalDate, DaySummary> {
        val values = mutableMapOf<LocalDate, MutableMap<Int, Long>>()
        fun ensure(date: String, hour: Int) {
            val day = LocalDate.parse(date)
            if (day >= start && day <= end) values.getOrPut(day) { mutableMapOf() }.putIfAbsent(hour, 0)
        }
        coverage.forEach { ensure(it.date, it.hour) }
        usage.forEach {
            ensure(it.date, it.hour)
            values[LocalDate.parse(it.date)]?.let { hours -> hours[it.hour] = (hours[it.hour] ?: 0) + it.durationMillis }
        }
        live.forEach {
            ensure(it.date, it.hour)
            values[LocalDate.parse(it.date)]?.let { hours -> hours[it.hour] = (hours[it.hour] ?: 0) + it.used }
        }
        if (now?.permitted == true) {
            val local = Instant.ofEpochMilli(now.utc).atZone(ZoneId.of(now.zone))
            ensure(local.toLocalDate().toString(), local.hour)
        }
        return values.mapValues { DaySummary(it.key, it.value.toMap()) }
    }
}

object CheckpointMerge {
    // Idempotent even when a committed transaction is retried after cancellation.
    fun used(previousEnd: Long, previousUsed: Long, incoming: MeasuredSlice): Long =
        previousUsed + (incoming.end - maxOf(previousEnd, incoming.start)).coerceAtLeast(0)
}
