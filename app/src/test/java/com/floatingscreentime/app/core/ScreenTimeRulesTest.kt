package com.floatingscreentime.app.core

import org.junit.Assert.*
import org.junit.Test

class ScreenTimeRulesTest {
    @Test fun formatsForEachSurfaceWithoutMutatingSource() {
        val measured = 9_342_800L
        assertEquals("02:35", ScreenTimeRules.formatDuration(measured, false))
        assertEquals("02:35:42", ScreenTimeRules.formatDuration(measured, true))
    }
    @Test fun durationDoesNotWrapAt24Hours() {
        assertEquals("25:30", ScreenTimeRules.formatDuration(91_800_000, false))
        assertEquals("100:00:00", ScreenTimeRules.formatDuration(360_000_000, true))
    }
    @Test fun subsecondIntervalsAreSummedBeforeFormatting() {
        val sum = listOf(600L, 600L).sum()
        assertEquals("00:00:01", ScreenTimeRules.formatDuration(sum, true))
    }
    @Test fun allFiveOverlayConditionsAreRequired() {
        assertTrue(ScreenTimeRules.canShowOverlay(true, true, true, true, true))
        repeat(5) { disabled ->
            val conditions = MutableList(5) { true }.apply { this[disabled] = false }
            assertFalse(ScreenTimeRules.canShowOverlay(conditions[0], conditions[1], conditions[2],
                conditions[3], conditions[4]))
        }
    }
    @Test fun reddensOnlyNearEachAccumulatedHourThenResets() {
        val minute = 60_000L
        for (hour in listOf(0L, 1L, 2L, 24L)) {
            val start = hour * 60 * minute
            assertEquals(0f, ScreenTimeRules.hourApproach(start), 0f)
            assertEquals(0f, ScreenTimeRules.hourApproach(start + 45 * minute), 0f)
            assertEquals(1f / 3, ScreenTimeRules.hourApproach(start + 50 * minute), .001f)
            assertEquals(2f / 3, ScreenTimeRules.hourApproach(start + 55 * minute), .001f)
            assertEquals(1f, ScreenTimeRules.hourApproach(start + 60 * minute - 1), .001f)
        }
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeUsage() { ScreenTimeRules.formatDuration(-1, true) }
}
