package com.floatingscreentime.app.core

import java.util.Locale

object ScreenTimeRules {
    private const val HOUR_MILLIS = 3_600_000L
    private const val HOUR_WARNING_MILLIS = 15 * 60_000L

    /** 0 until the last 15 minutes of each accumulated hour, rising to 1 just before the hour, then 0 again. */
    fun hourApproach(durationMillis: Long): Float {
        require(durationMillis >= 0)
        val remaining = HOUR_MILLIS - durationMillis % HOUR_MILLIS
        return (1f - remaining.toFloat() / HOUR_WARNING_MILLIS).coerceAtLeast(0f)
    }

    fun formatDuration(durationMillis: Long, showSeconds: Boolean): String {
        require(durationMillis >= 0)
        val seconds = durationMillis / 1_000
        val hours = seconds / 3_600
        val minutes = seconds / 60 % 60
        return if (showSeconds) {
            String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds % 60)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", hours, minutes)
        }
    }

    fun canShowOverlay(enabled: Boolean, overlayAllowed: Boolean, canMeasure: Boolean,
                       screenInteractive: Boolean, unlocked: Boolean): Boolean =
        enabled && overlayAllowed && canMeasure && screenInteractive && unlocked
}
