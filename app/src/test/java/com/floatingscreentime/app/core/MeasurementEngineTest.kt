package com.floatingscreentime.app.core

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class MeasurementEngineTest {
    private fun utc(value: String) = Instant.parse(value).toEpochMilli()
    private fun sample(t: Long, elapsed: Long, on: Boolean = true, unlocked: Boolean = true,
                       allowed: Boolean = true, zone: String = "Asia/Seoul", boot: Int = 1) =
        ClockSample(t, elapsed, boot, zone, allowed, on, unlocked)
    private val begin = utc("2026-11-13T14:58:30Z") // 23:58:30 Seoul

    @Test fun midnightSplitsAndConservesMilliseconds() {
        val slices = TimeBucketSplitter.split(begin, begin + 220_123, "Asia/Seoul", true)
        assertEquals(listOf("2026-11-13", "2026-11-14"), slices.map { it.date })
        assertEquals(listOf(23, 0), slices.map { it.hour })
        assertEquals(listOf(90_000L, 130_123L), slices.map { it.used })
    }
    @Test fun normalHourBoundarySplits() {
        val start = utc("2026-11-13T00:59:40Z")
        val slices = TimeBucketSplitter.split(start, start + 50_000, "Asia/Seoul", true)
        assertEquals(listOf(9, 10), slices.map { it.hour })
        assertEquals(listOf(20_000L, 30_000L), slices.map { it.used })
    }
    @Test fun daylightSavingRepeatedHourRemainsOneSummaryRow() {
        val start = utc("2026-11-01T05:00:00Z")
        val rows = TimeBucketSplitter.split(start, start + 7_200_000, "America/New_York", true)
        assertEquals(listOf(1, 1), rows.map { it.hour })
        assertNotEquals(rows[0].offset, rows[1].offset)
        val day = LocalDate.parse("2026-11-01")
        val result = SummaryBuilder.build(emptyList(), emptyList(), rows, null, day, day)
        assertEquals(7_200_000L, result.getValue(day).hours[1])
    }
    @Test fun daylightSavingMissingHourIsNotInventedAsZero() {
        val start = utc("2026-03-08T06:30:00Z")
        val rows = TimeBucketSplitter.split(start, start + 3_600_000, "America/New_York", true)
        assertEquals(listOf(1, 3), rows.map { it.hour })
    }
    @Test fun nonHourOffsetTransitionConservesDuration() {
        val start = utc("2026-04-04T14:30:00Z")
        val rows = TimeBucketSplitter.split(start, start + 7_200_000, "Australia/Lord_Howe", true)
        assertEquals(7_200_000L, rows.sumOf { it.used })
        assertTrue(rows.all { it.end > it.start })
    }
    @Test fun screenOffIsCoveredButNotUsed() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 1_000))
        engine.advance(sample(begin + 10_000, 11_000, on = false))
        engine.advance(sample(begin + 40_000, 41_000, on = false))
        engine.advance(sample(begin + 50_000, 51_000))
        engine.advance(sample(begin + 55_000, 56_000))
        assertEquals(15_000L, engine.preview().sumOf { it.used })
        assertEquals(55_000L, engine.preview().sumOf { it.end - it.start })
    }
    @Test fun screenOnButLockedNeverCounts() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0, unlocked = false))
        engine.advance(sample(begin + 10_000, 10_000, unlocked = false))
        assertEquals(0L, engine.preview().sumOf { it.used })
        assertFalse(engine.preview().isEmpty())
    }
    @Test fun wallClockBackwardDoesNotCreateNegativeUsage() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin - 3_600_000 + 5_000, 5_000))
        engine.advance(sample(begin - 3_600_000 + 10_000, 10_000))
        assertEquals(10_000L, engine.preview().sumOf { it.used })
        assertTrue(engine.preview().all { it.end >= it.start })
    }
    @Test fun wallClockForwardDoesNotAddUnelapsedHour() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 3_600_000 + 5_000, 5_000))
        assertEquals(5_000L, engine.preview().sumOf { it.used })
    }
    @Test fun timezoneChangePreservesOldThenUsesNewZone() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 5_000, 5_000, zone = "America/Los_Angeles"))
        engine.advance(sample(begin + 10_000, 10_000, zone = "America/Los_Angeles"))
        assertEquals(listOf("Asia/Seoul", "America/Los_Angeles"), engine.preview().map { it.zone })
    }
    @Test fun rebootDoesNotSubtractElapsedAcrossBoots() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 100_000))
        engine.advance(sample(begin + 20_000, 1_000, boot = 2))
        assertTrue(engine.preview().isEmpty())
    }
    @Test fun permissionLossDoesNotCountUnknownTail() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 1_000, 1_000))
        engine.advance(sample(begin + 10_000, 10_000, allowed = false))
        engine.advance(sample(begin + 20_000, 20_000))
        engine.advance(sample(begin + 21_000, 21_000))
        assertEquals(2_000L, engine.preview().sumOf { it.used })
    }
    @Test fun resetAfterDeletionDropsAllPendingAndStartsAtBoundary() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 5_000, 5_000))
        engine.reset(sample(begin + 6_000, 6_000))
        engine.advance(sample(begin + 8_000, 8_000))
        assertEquals(2_000L, engine.preview().sumOf { it.used })
    }
    @Test fun checkpointPersistenceDoesNotCountOldPendingTwice() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 10_000, 10_000))
        val saved = engine.preview().sumOf { it.used }
        engine.persisted()
        engine.advance(sample(begin + 12_000, 12_000))
        assertEquals(12_000L, saved + engine.preview().sumOf { it.used })
    }
    @Test fun knownZeroAndUnknownAreDifferent() {
        val date = LocalDate.parse("2026-11-14")
        val zero = SummaryBuilder.build(emptyList(), listOf(CoveredHour(date.toString(), 9)), emptyList(), null, date, date)
        assertEquals(0L, zero.getValue(date).hours[9])
        assertNull(zero.getValue(date).hours[10])
        assertTrue(SummaryBuilder.build(emptyList(), emptyList(), emptyList(), null, date, date).isEmpty())
    }
    @Test fun repeatedDateUsageIsAddedWithoutWrapping() {
        val date = LocalDate.parse("2026-11-14")
        val result = SummaryBuilder.build(listOf(HourTotal(date.toString(), 3, 90_000_000)),
            listOf(CoveredHour(date.toString(), 3)), emptyList(), null, date, date)
        assertEquals("25:00:00", ScreenTimeRules.formatDuration(result.getValue(date).duration, true))
    }
    @Test fun millisecondClockReadJitterKeepsContinuousRows() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 1_001, 1_000))
        engine.advance(sample(begin + 2_000, 2_000))
        assertEquals(1, engine.preview().size)
        assertEquals(2_000L, engine.preview().single().used)
    }
    @Test fun checkpointContinuationReusesIdButPreviewContainsOnlyNewUsage() {
        val engine = MeasurementEngine()
        engine.advance(sample(begin, 0))
        engine.advance(sample(begin + 5_000, 5_000))
        val id = engine.preview().single().id
        engine.persisted()
        engine.advance(sample(begin + 7_000, 7_000))
        assertEquals(id, engine.preview().single().id)
        assertEquals(2_000L, engine.preview().single().used)
    }
    @Test fun checkpointRetryDoesNotDuplicateAlreadyCommittedUsage() {
        val row = TimeBucketSplitter.split(begin + 5_000, begin + 7_000, "Asia/Seoul", true).single()
        val first = CheckpointMerge.used(begin + 5_000, 5_000, row)
        assertEquals(7_000L, first)
        assertEquals(first, CheckpointMerge.used(begin + 7_000, first, row))
    }
    @Test fun checkpointPartialOverlapAddsOnlyUncommittedTail() {
        val row = TimeBucketSplitter.split(begin + 5_000, begin + 8_000, "Asia/Seoul", true).single()
        assertEquals(8_000L, CheckpointMerge.used(begin + 7_000, 7_000, row))
    }
}
