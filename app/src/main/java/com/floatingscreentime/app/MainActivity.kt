package com.floatingscreentime.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.floatingscreentime.app.core.*
import com.floatingscreentime.app.data.*
import com.floatingscreentime.app.measurement.*
import com.floatingscreentime.app.ui.ScreenTimeViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private enum class SettingsGuide(@param:StringRes val title: Int, @param:StringRes val explanation: Int) {
    OVERLAY(R.string.guide_overlay_title, R.string.guide_overlay_text),
    NOTIFICATIONS(R.string.guide_notification_title, R.string.guide_notification_text),
    BATTERY(R.string.guide_battery_title, R.string.guide_battery_text)
}

class MainActivity : ComponentActivity() {
    private val app get() = application as FloatingScreenTimeApplication
    private var permissions by mutableStateOf(false to false)
    private var backgroundRestricted by mutableStateOf(false)
    private var guideBusy = false
    private var settingsGuide by mutableStateOf<SettingsGuide?>(null)
    private var requestNotificationFromGuide = false
    private var resetMonthOnResume = true
    private val overlaySettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        guideBusy = false; refreshPermissions(); advanceInitialGuide()
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        guideBusy = false; refreshPermissions(); advanceInitialGuide()
    }
    private val appSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        guideBusy = false; refreshPermissions(); advanceInitialGuide()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("settings_guide", settingsGuide?.name)
        outState.putBoolean("request_notification_from_guide", requestNotificationFromGuide)
        super.onSaveInstanceState(outState)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsGuide = SettingsGuide.entries.find { it.name == savedInstanceState?.getString("settings_guide") }
        requestNotificationFromGuide = savedInstanceState?.getBoolean("request_notification_from_guide") ?: false
        guideBusy = settingsGuide != null
        resetMonthOnResume = savedInstanceState == null
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) { refreshPermissions(); delay(1_000) }
            }
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF9AAEFF),
                background = Color(0xFF111318), surface = Color(0xFF1D2028))) {
                val model: ScreenTimeViewModel = viewModel()
                val month by model.month.collectAsStateWithLifecycle()
                val allowedMonths by model.availableMonths.collectAsStateWithLifecycle()
                val days by model.summaries.collectAsStateWithLifecycle()
                val preferences by model.settings.collectAsStateWithLifecycle()
                val status by model.status.collectAsStateWithLifecycle()
                ScreenTimeScreen(month, allowedMonths, days, preferences, status, permissions, backgroundRestricted,
                    model::moveMonth, model::setEnabled, model::setLocked, model::clearAll,
                    ::openOverlayManually, ::openNotificationsManually, ::openBatterySettings)
                settingsGuide?.let { guide ->
                    AlertDialog(onDismissRequest = ::dismissSettingsGuide,
                        title = { Text(stringResource(guide.title)) }, text = { Text(stringResource(guide.explanation)) },
                        confirmButton = { TextButton(onClick = ::confirmSettingsGuide) { Text(stringResource(R.string.settings)) } },
                        dismissButton = { TextButton(onClick = ::dismissSettingsGuide) { Text(stringResource(R.string.later)) } })
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        refreshPermissions()
        if (resetMonthOnResume) {
            ViewModelProvider(this)[ScreenTimeViewModel::class.java].resetMonthToNow()
            resetMonthOnResume = false
        }
        ScreenTimeService.start(this)
        advanceInitialGuide()
    }
    override fun onStop() {
        if (!isChangingConfigurations) resetMonthOnResume = true
        super.onStop()
    }
    private fun refreshPermissions() {
        permissions = PermissionController.overlayAllowed(this) to PermissionController.notificationsAllowed(this)
        backgroundRestricted = PermissionController.backgroundRestricted(this)
    }
    private fun notificationRequestRequired() = Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun advanceInitialGuide() {
        if (guideBusy || isFinishing) return
        guideBusy = true
        lifecycleScope.launch {
            try {
                val progress = app.settings.permissionGuide.first()
                val next = PermissionGuide.next(progress, PermissionController.overlayAllowed(this@MainActivity), notificationRequestRequired())
                // Persist that the explanation was shown, never treat this as permission granted.
                app.settings.markOverlayGuideAttempted()
                when (next) {
                    PermissionGuideStep.OVERLAY -> settingsGuide = SettingsGuide.OVERLAY
                    PermissionGuideStep.NOTIFICATION -> {
                        app.settings.markNotificationGuideAttempted()
                        requestNotificationFromGuide = true
                        settingsGuide = SettingsGuide.NOTIFICATIONS
                    }
                    PermissionGuideStep.COMPLETE -> {
                        app.settings.markNotificationGuideAttempted(); guideBusy = false
                    }
                }
            } catch (error: Exception) {
                guideBusy = false
                if (error is kotlinx.coroutines.CancellationException) throw error
                android.util.Log.w("PermissionGuide", "Permission guide unavailable", error)
            }
        }
    }
    private fun launchOverlaySettings() {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri())
        overlaySettings.launch(intent)
    }
    private fun showManualGuide(guide: SettingsGuide) {
        if (guideBusy) return
        guideBusy = true
        requestNotificationFromGuide = false
        settingsGuide = guide
    }
    private fun openOverlayManually() = showManualGuide(SettingsGuide.OVERLAY)
    private fun openNotificationsManually() = showManualGuide(SettingsGuide.NOTIFICATIONS)
    private fun openBatterySettings() = showManualGuide(SettingsGuide.BATTERY)
    private fun dismissSettingsGuide() {
        settingsGuide = null; requestNotificationFromGuide = false; guideBusy = false
        advanceInitialGuide()
    }
    private fun confirmSettingsGuide() {
        val guide = settingsGuide ?: return
        settingsGuide = null
        try {
            when (guide) {
                SettingsGuide.OVERLAY -> launchOverlaySettings()
                SettingsGuide.NOTIFICATIONS -> if (requestNotificationFromGuide && notificationRequestRequired()) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else appSettings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                SettingsGuide.BATTERY -> appSettings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
            }
        } catch (_: android.content.ActivityNotFoundException) {
            guideBusy = false
            // The generic app-info screen is available even when a vendor omits a dedicated settings page.
            appSettings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        }
        requestNotificationFromGuide = false
    }
}

@Composable
private fun ScreenTimeScreen(month: YearMonth, allowedMonths: List<YearMonth>, days: Map<LocalDate, DaySummary>,
    settings: WidgetSettings, status: RecorderStatus, permissions: Pair<Boolean, Boolean>, backgroundRestricted: Boolean, moveMonth: (Int) -> Unit,
    setEnabled: (Boolean) -> Unit, setLocked: (Boolean) -> Unit, clearAll: () -> Unit,
    openOverlay: () -> Unit, openNotifications: () -> Unit, openBattery: () -> Unit) {
    var selected by remember(month) { mutableStateOf<LocalDate?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Dates follow the language of the resolved strings, so unsupported languages do not mix with English.
    val locale = Locale.forLanguageTag(stringResource(R.string.content_locale))
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(padding)
            .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("FloatingScreenTime", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.tagline), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { moveMonth(-1) }, enabled = MonthNavigation.neighbor(month, allowedMonths, -1) != null) { Text(stringResource(R.string.previous)) }
                        Text(month.format(DateTimeFormatter.ofPattern(stringResource(R.string.month_pattern), locale)), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { moveMonth(1) }, enabled = MonthNavigation.neighbor(month, allowedMonths, 1) != null) { Text(stringResource(R.string.next)) }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        repeat(7) {
                            Text(DayOfWeek.SUNDAY.plus(it.toLong()).getDisplayName(TextStyle.SHORT, locale), Modifier.weight(1f), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val offset = month.atDay(1).dayOfWeek.value % 7
                    repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
                        Row(Modifier.fillMaxWidth()) {
                            repeat(7) { day ->
                                val number = week * 7 + day - offset + 1
                                val date = if (number in 1..month.lengthOfMonth()) month.atDay(number) else null
                                val summary = days[date]
                                Column(Modifier.weight(1f).heightIn(min = 62.dp)
                                    .clickable(enabled = summary != null) { selected = date }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(date?.dayOfMonth?.toString() ?: "", fontSize = 16.sp,
                                        color = if (date == LocalDate.now()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                    Text(summary?.let { ScreenTimeRules.formatDuration(it.duration, true) } ?: "", fontSize = 8.sp,
                                        maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingRow(stringResource(R.string.floating_widget), settings.enabled, setEnabled)
                    SettingRow(stringResource(R.string.movement_lock), settings.movementLocked, setLocked)
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(status.text), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.permissions_title), style = MaterialTheme.typography.titleMedium)
                    PermissionRow(stringResource(R.string.permission_overlay), permissions.first, openOverlay)
                    PermissionRow(stringResource(R.string.permission_notification), permissions.second, openNotifications)
                    HorizontalDivider()
                    Text(stringResource(if (backgroundRestricted) R.string.background_detected else R.string.background_not_detected))
                    Text(stringResource(R.string.battery_help),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = openBattery) { Text(stringResource(R.string.battery_check)) }
                }
            }
            TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.delete_all), color = MaterialTheme.colorScheme.error) }
        }
    }
    selected?.let { date ->
        val summary = days[date]
        Dialog(onDismissRequest = { selected = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val popupWidth = minOf(maxWidth * .94f, 560.dp)
                Surface(Modifier.width(popupWidth).heightIn(max = maxHeight * .92f),
                    shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(date.toString(), style = MaterialTheme.typography.headlineSmall)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.day_total), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(ScreenTimeRules.formatDuration(summary?.duration ?: 0L, true), fontSize = 30.sp,
                                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(6) { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    repeat(4) { column ->
                                        val hour = row * 4 + column
                                        Column(Modifier.weight(1f).heightIn(min = 72.dp)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp))
                                            .padding(horizontal = 2.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(String.format(Locale.ROOT, stringResource(R.string.hour_label), hour), fontSize = 16.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(8.dp))
                                            FittedDuration(summary?.hours?.get(hour)?.let { ScreenTimeRules.formatDuration(it, true) } ?: "",
                                                if (popupWidth < 360.dp) 12.sp else 14.sp)
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { selected = null }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.close)) }
                    }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(stringResource(R.string.delete_title)) },
        text = { Text(stringResource(R.string.delete_message)) },
        confirmButton = { TextButton(onClick = { selected = null; clearAll(); confirmDelete = false }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun PermissionRow(label: String, allowed: Boolean, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(label)
            Text(stringResource(if (allowed) R.string.allowed else R.string.not_allowed), style = MaterialTheme.typography.bodySmall,
                color = if (allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = open) { Text(stringResource(R.string.settings)) }
    }
}
@Composable
private fun SettingRow(label: String, checked: Boolean, changed: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label); Switch(checked, changed)
    }
}

@Composable
private fun FittedDuration(text: String, preferredSize: TextUnit) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace,
        fontSize = preferredSize, color = MaterialTheme.colorScheme.primary)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val availablePixels = with(density) { maxWidth.toPx() } - 2f
        val fittedSize = remember(text, availablePixels, preferredSize, measurer) {
            var size = preferredSize.value
            repeat(4) {
                val measured = measurer.measure(text.ifEmpty { "00:00:00" },
                    style = baseStyle.copy(fontSize = size.sp), maxLines = 1, softWrap = false)
                if (measured.size.width > availablePixels && availablePixels > 0) {
                    size = (size * availablePixels / measured.size.width).coerceAtLeast(1f)
                }
            }
            size.sp
        }
        Text(text, style = baseStyle.copy(fontSize = fittedSize), maxLines = 1, softWrap = false)
    }
}
