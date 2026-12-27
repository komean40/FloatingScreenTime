package com.floatingscreentime.app.measurement

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.*
import com.floatingscreentime.app.FloatingScreenTimeApplication
import com.floatingscreentime.app.MainActivity
import com.floatingscreentime.app.R
import com.floatingscreentime.app.core.ScreenTimeRules
import com.floatingscreentime.app.data.WidgetSettings
import com.floatingscreentime.app.overlay.OverlayController
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.time.LocalDate

class ScreenTimeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as FloatingScreenTimeApplication
    private var settings = WidgetSettings()
    private lateinit var overlay: OverlayController
    private var started = false
    private lateinit var locales: LocaleList
    private data class RefreshRequest(val flush: Boolean = false, val clockChanged: Boolean = false,
        val reattachOverlay: Boolean = false)
    // A screen/unlock event interrupts the OFF-state wait; all refreshes have one owner.
    private val refreshRequests = Channel<RefreshRequest>(Channel.UNLIMITED)
    private val sessionId = java.util.UUID.randomUUID().toString()
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            if (action == Intent.ACTION_SCREEN_OFF) overlay.hide()
            val sample = PermissionController.sample(this@ScreenTimeService)
            android.util.Log.i("ScreenTimeService", "Screen event=$action interactive=${sample.interactive} unlocked=${sample.unlocked}")
            requestRefresh(RefreshRequest(flush = true, clockChanged = action == Intent.ACTION_TIME_CHANGED,
                reattachOverlay = action == Intent.ACTION_USER_PRESENT))
        }
    }
    override fun onCreate() {
        super.onCreate()
        locales = resources.configuration.locales
        overlay = OverlayController(this) { wide, position -> scope.launch { app.settings.setPosition(wide, position) } }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_DATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(receiver, filter)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!started) {
            startNotification()
            started = true
            app.repository.claimSession(sessionId)
            app.repository.setStatus(true, R.string.status_measuring)
            scope.launch {
                app.settings.settings.collect { settings = it; requestRefresh(RefreshRequest(flush = true)) }
            }
            scope.launch {
                var request = RefreshRequest(flush = true)
                while (isActive) {
                    if (request.reattachOverlay) overlay.hide()
                    refresh(request.flush, request.clockChanged)
                    val interval = if (PermissionController.sample(this@ScreenTimeService).interactive) 1_000L else 15_000L
                    request = withTimeoutOrNull(interval) { refreshRequests.receive() } ?: RefreshRequest()
                }
            }
        } else requestRefresh(RefreshRequest(flush = true))
        return START_STICKY
    }
    private fun requestRefresh(request: RefreshRequest) { refreshRequests.trySend(request) }
    // Required by foreground services. POST_NOTIFICATIONS is intentionally not declared,
    // so Android 13+ keeps this out of the notification drawer; older versions still show it.
    private fun startNotification() {
        val channel = NotificationChannel("measurement", getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(this, "measurement").setSmallIcon(R.drawable.ic_stat_clock)
            .setContentTitle(getString(R.string.notification_title)).setContentText(getString(R.string.notification_text))
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, notification)
    }
    private suspend fun refresh(flush: Boolean = false, clockChanged: Boolean = false) {
        try {
            app.repository.update(flush, clockChanged)
            val sample = PermissionController.sample(this)
            app.repository.setStatus(true, R.string.status_measuring)
            val date = LocalDate.now()
            val used = app.repository.snapshot(date, date)[date]?.duration ?: 0L
            val show = ScreenTimeRules.canShowOverlay(settings.enabled, PermissionController.overlayAllowed(this),
                sample.permitted, sample.interactive, sample.unlocked)
            overlay.render(show, ScreenTimeRules.formatDuration(used, false),
                ScreenTimeRules.hourApproach(used), settings)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            overlay.hide()
            app.repository.setStatus(true, R.string.status_storage_error)
            android.util.Log.e("ScreenTimeService", "Recording update failed", error)
        }
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val languageChanged = locales != newConfig.locales
        locales = newConfig.locales
        if (languageChanged && started) startNotification()
        requestRefresh(RefreshRequest(flush = true, reattachOverlay = languageChanged))
    }
    override fun onDestroy() {
        unregisterReceiver(receiver)
        overlay.hide()
        scope.cancel()
        refreshRequests.close()
        app.repository.setStatus(false, R.string.status_waiting)
        app.applicationScope.launch { app.repository.close(sessionId) }
        super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null
    companion object {
        fun start(context: Context): Boolean {
            return try {
                context.startForegroundService(Intent(context, ScreenTimeService::class.java)); true
            } catch (error: RuntimeException) {
                (context.applicationContext as FloatingScreenTimeApplication).repository
                    .setStatus(false, R.string.status_open_app)
                android.util.Log.w("ScreenTimeService", "Foreground start not allowed", error)
                false
            }
        }
    }
}
