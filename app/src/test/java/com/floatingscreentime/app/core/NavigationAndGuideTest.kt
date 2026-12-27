package com.floatingscreentime.app.core
import org.junit.Assert.*
import org.junit.Test
import java.time.YearMonth

class NavigationAndGuideTest {
    private val current = YearMonth.of(2026,7)
    @Test fun noHistoryShowsOnlyCurrentMonth() {
        assertEquals(listOf(current),MonthNavigation.available(current,emptyList()))
    }
    @Test fun availableMonthsAreSortedAndDeduplicated() {
        assertEquals(listOf(YearMonth.of(2026,1),current),
            MonthNavigation.available(current,listOf(current,YearMonth.of(2026,1),current)))
    }
    @Test fun navigationSkipsEmptyMonths() {
        val january=YearMonth.of(2026,1); val april=YearMonth.of(2026,4)
        val allowed=MonthNavigation.available(current,listOf(january,april))
        assertEquals(april,MonthNavigation.neighbor(current,allowed,-1))
        assertEquals(january,MonthNavigation.neighbor(april,allowed,-1))
        assertEquals(current,MonthNavigation.neighbor(april,allowed,1))
    }
    @Test fun noEmptyFutureMonthCanBeVisited() {
        assertNull(MonthNavigation.neighbor(current,listOf(current),1))
        assertNull(MonthNavigation.neighbor(current,listOf(current),-1))
    }
    @Test fun recordedFutureMonthRemainsAccessible() {
        val future=YearMonth.of(2026,12)
        val allowed=MonthNavigation.available(current,listOf(future))
        assertEquals(future,MonthNavigation.neighbor(current,allowed,1))
    }
    @Test fun deletedSelectionReturnsToCurrentMonth() {
        assertEquals(current,MonthNavigation.selection(YearMonth.of(2026,1),current,listOf(current)))
    }
    @Test fun firstGuideStartsWithMissingOverlayPermission() {
        assertEquals(PermissionGuideStep.OVERLAY,PermissionGuide.next(PermissionGuideProgress(),false,true))
    }
    @Test fun overlayDenialContinuesToNotificationOnce() {
        assertEquals(PermissionGuideStep.NOTIFICATION,PermissionGuide.next(PermissionGuideProgress(true,false),false,true))
    }
    @Test fun bothDeniedPermissionsAreNotAutomaticallyRequestedAgain() {
        assertEquals(PermissionGuideStep.COMPLETE,PermissionGuide.next(PermissionGuideProgress(true,true),false,true))
    }
    @Test fun alreadyAllowedPermissionsAreSkipped() {
        assertEquals(PermissionGuideStep.COMPLETE,PermissionGuide.next(PermissionGuideProgress(),true,false))
    }
    @Test fun allowedOverlayGoesStraightToNotification() {
        assertEquals(PermissionGuideStep.NOTIFICATION,PermissionGuide.next(PermissionGuideProgress(),true,true))
    }
    @Test fun revokedOverlayAfterGuideDoesNotNagAgain() {
        assertEquals(PermissionGuideStep.COMPLETE,PermissionGuide.next(PermissionGuideProgress(true,true),false,false))
    }
    @Test fun olderAndroidNeedsNoNotificationRuntimePrompt() {
        assertEquals(PermissionGuideStep.COMPLETE,PermissionGuide.next(PermissionGuideProgress(true,false),true,false))
    }
}
