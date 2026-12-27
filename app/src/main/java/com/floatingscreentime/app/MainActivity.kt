package com.floatingscreentime.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

private enum class SettingsGuide(val title: String, val explanation: String) {
    OVERLAY("플로팅 위젯 표시 안내", "다른 앱을 사용하는 동안 오늘의 사용 시간을 표시하려면 ‘다른 앱 위에 표시’를 허용해야 합니다. 설정 화면에서 FloatingScreenTime을 선택해 허용해 주세요. 허용하지 않아도 사용 시간 기록은 계속됩니다."),
    NOTIFICATIONS("측정 알림 안내", "사용 시간 측정 서비스가 실행 중임을 알림으로 알려드립니다. ‘설정’을 누르면 알림 권한 요청 또는 앱 알림 설정이 열립니다. 알림을 허용해도 배터리 제한이 자동으로 해제되지는 않습니다."),
    BATTERY("배터리·백그라운드 설정 안내", "절전 모드나 백그라운드 제한 때문에 화면을 켠 뒤 위젯과 측정 알림이 사라질 수 있습니다. ‘설정’을 누르면 앱 정보가 열립니다. 배터리 항목의 제한과 Galaxy의 절전·초절전 앱 목록을 확인해 주세요. 휴대폰 전체의 절전 모드는 별도 설정입니다.")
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
                        title = { Text(guide.title) }, text = { Text(guide.explanation) },
                        confirmButton = { TextButton(onClick = ::confirmSettingsGuide) { Text("설정") } },
                        dismissButton = { TextButton(onClick = ::dismissSettingsGuide) { Text("나중에") } })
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
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(padding)
            .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("FloatingScreenTime", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("오늘의 사용 시간을, 한눈에", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { moveMonth(-1) }, enabled = MonthNavigation.neighbor(month, allowedMonths, -1) != null) { Text("이전") }
                        Text("${month.year}년 ${month.monthValue}월", fontWeight = FontWeight.Bold)
                        TextButton(onClick = { moveMonth(1) }, enabled = MonthNavigation.neighbor(month, allowedMonths, 1) != null) { Text("다음") }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        listOf("일", "월", "화", "수", "목", "금", "토").forEach {
                            Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    SettingRow("플로팅 위젯", settings.enabled, setEnabled)
                    SettingRow("이동 잠금", settings.movementLocked, setLocked)
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(status.text, fontWeight = FontWeight.Bold)
                    Text("권한 설정", style = MaterialTheme.typography.titleMedium)
                    PermissionRow("다른 앱 위에 표시", permissions.first, openOverlay)
                    PermissionRow("측정 알림", permissions.second, openNotifications)
                    HorizontalDivider()
                    Text("Android 백그라운드 제한: " + if (backgroundRestricted) "감지됨" else "감지되지 않음")
                    Text("화면을 켠 뒤 위젯과 측정 알림이 모두 사라진다면 앱 정보의 배터리 설정을 확인하세요. Galaxy의 절전·초절전 앱 목록은 별도로 확인해야 합니다.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = openBattery) { Text("배터리 설정 확인") }
                }
            }
            TextButton(onClick = { confirmDelete = true }) { Text("전체 기록 삭제", color = MaterialTheme.colorScheme.error) }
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
                            Text("하루 총사용 시간", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                            Text(String.format(Locale.ROOT, "%02d시", hour), fontSize = 16.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(8.dp))
                                            FittedDuration(summary?.hours?.get(hour)?.let { ScreenTimeRules.formatDuration(it, true) } ?: "",
                                                if (popupWidth < 360.dp) 12.sp else 14.sp)
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { selected = null }, modifier = Modifier.align(Alignment.End)) { Text("닫기") }
                    }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("전체 기록을 삭제할까요?") },
        text = { Text("사용 기록만 삭제하고 지금부터 새로 기록합니다. 위젯 설정은 유지됩니다.") },
        confirmButton = { TextButton(onClick = { selected = null; clearAll(); confirmDelete = false }) { Text("삭제") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } })
}

@Composable
private fun PermissionRow(label: String, allowed: Boolean, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(label)
            Text(if (allowed) "허용됨" else "허용 안 됨", style = MaterialTheme.typography.bodySmall,
                color = if (allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = open) { Text("설정") }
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
