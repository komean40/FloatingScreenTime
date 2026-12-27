package com.floatingscreentime.app.measurement

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.floatingscreentime.app.core.ClockSample
import java.time.ZoneId

object PermissionController {
    fun overlayAllowed(context: Context) = Settings.canDrawOverlays(context)
    fun notificationsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel("measurement")?.importance != NotificationManager.IMPORTANCE_NONE
    }
    fun backgroundRestricted(context: Context) =
        context.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
    // Screen/keyguard sampling requires no usage-access permission. Recording eligibility is true
    // while this live service owns the engine; external process gaps are never reconstructed.
    fun sample(context: Context) = ClockSample(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1),
        ZoneId.systemDefault().id, true,
        context.getSystemService(PowerManager::class.java).isInteractive,
        !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
}
