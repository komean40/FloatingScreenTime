package com.floatingscreentime.app.core
import java.time.YearMonth

object MonthNavigation {
    // Future months are included only when they already contain positive recorded usage.
    fun available(current: YearMonth, recorded: Collection<YearMonth>): List<YearMonth> =
        (recorded + current).distinct().sorted()
    fun neighbor(selected: YearMonth, available: List<YearMonth>, direction: Int): YearMonth? {
        require(direction == -1 || direction == 1)
        val index = available.indexOf(selected)
        return if (index < 0) null else available.getOrNull(index + direction)
    }
    fun selection(selected: YearMonth, current: YearMonth, available: List<YearMonth>): YearMonth =
        if (selected in available) selected else current
}

data class PermissionGuideProgress(val overlayAttempted: Boolean = false, val notificationAttempted: Boolean = false)
enum class PermissionGuideStep { OVERLAY, NOTIFICATION, COMPLETE }
object PermissionGuide {
    fun next(progress: PermissionGuideProgress, overlayAllowed: Boolean,
             notificationRequestRequired: Boolean): PermissionGuideStep = when {
        !progress.overlayAttempted && !overlayAllowed -> PermissionGuideStep.OVERLAY
        !progress.notificationAttempted && notificationRequestRequired -> PermissionGuideStep.NOTIFICATION
        else -> PermissionGuideStep.COMPLETE
    }
}
