package com.floatingscreentime.app.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import com.floatingscreentime.app.core.PermissionGuideProgress

private val Context.settingsStore by preferencesDataStore(name = "widget_settings")
data class WidgetPosition(val x: Float = .92f, val y: Float = .12f)
data class WidgetSettings(val enabled: Boolean = true, val movementLocked: Boolean = false,
    val portrait: WidgetPosition = WidgetPosition(), val landscape: WidgetPosition = WidgetPosition())

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore
    private val enabledKey = booleanPreferencesKey("widget_enabled")
    private val lockedKey = booleanPreferencesKey("movement_locked")
    private fun xKey(wide: Boolean) = floatPreferencesKey(if (wide) "landscape_x" else "portrait_x")
    private fun yKey(wide: Boolean) = floatPreferencesKey(if (wide) "landscape_y" else "portrait_y")
    val settings = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map {
        WidgetSettings(it[enabledKey] ?: true, it[lockedKey] ?: false,
            WidgetPosition(it[xKey(false)] ?: .92f, it[yKey(false)] ?: .12f),
            WidgetPosition(it[xKey(true)] ?: .92f, it[yKey(true)] ?: .12f))
    }
    private val overlayGuideKey = booleanPreferencesKey("overlay_guide_attempted")
    private val notificationGuideKey = booleanPreferencesKey("notification_guide_attempted")
    val permissionGuide = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map {
        PermissionGuideProgress(it[overlayGuideKey] ?: false, it[notificationGuideKey] ?: false)
    }
    suspend fun markOverlayGuideAttempted() { store.edit { it[overlayGuideKey] = true } }
    suspend fun markNotificationGuideAttempted() { store.edit { it[notificationGuideKey] = true } }
    suspend fun setEnabled(value: Boolean) { store.edit { it[enabledKey] = value } }
    suspend fun setMovementLocked(value: Boolean) { store.edit { it[lockedKey] = value } }
    suspend fun setPosition(wide: Boolean, position: WidgetPosition) {
        store.edit { it[xKey(wide)] = position.x.coerceIn(0f, 1f); it[yKey(wide)] = position.y.coerceIn(0f, 1f) }
    }
}
