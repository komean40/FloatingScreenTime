package com.floatingscreentime.app.core

import java.util.Locale

object ScreenTimeRules {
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
