package com.flymeclose.s24.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.flymeclose.s24.R
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.overlay.MaskOverlayManager
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import com.flymeclose.s24.tile.FreeformTileService
import com.flymeclose.s24.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class FreeformGuardService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var maskOverlayManager: MaskOverlayManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var openPendingIntent: PendingIntent
    private lateinit var stopPendingIntent: PendingIntent

    private var lastNotifSummary: String = ""
    private var loopsStarted = false
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (::maskOverlayManager.isInitialized) {
                        maskOverlayManager.hideAll("息屏已暂停 (零占用)")
                    }
                    ShizukuFreeformClient.setPollingPaused(true)
                }
                Intent.ACTION_SCREEN_ON -> {
                    ShizukuFreeformClient.setPollingPaused(false)
                }
            }
        }
    }

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            if (!::maskOverlayManager.isInitialized) return
            maskOverlayManager.update(
                ShizukuFreeformClient.windowInfo.value,
                OverlaySettingsRepository.settings.value
            )
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    override fun onCreate() {
        super.onCreate()
        OverlaySettingsRepository.init(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()

        val openIntent = Intent(this, MainActivity::class.java)
        openPendingIntent = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, FreeformGuardService::class.java).apply {
            action = ACTION_STOP
        }
        stopPendingIntent = PendingIntent.getService(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        maskOverlayManager = MaskOverlayManager(this) { taskId ->
            serviceScope.launch(Dispatchers.IO) {
                ShizukuFreeformClient.closeTaskById(taskId)
            }
        }
        registerComponentCallbacks(configCallbacks)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ShizukuFreeformClient.appendClientLog("FreeformGuardService received ACTION_STOP")
            stopSelf()
            return START_NOT_STICKY
        }

        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            buildNotification(INITIAL_NOTIF_SUMMARY),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        lastNotifSummary = INITIAL_NOTIF_SUMMARY

        if (!Settings.canDrawOverlays(this)) {
            ShizukuFreeformClient.appendClientLog("FreeformGuardService stopped: SYSTEM_ALERT_WINDOW not granted")
            _maskStatus.value = "已停止 (缺少悬浮窗权限)"
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        FreeformTileService.requestTileSync(this)

        ShizukuFreeformClient.setPollingPaused(false)
        ShizukuFreeformClient.setGuardServiceActive(true)

        if (!loopsStarted) {
            loopsStarted = true
            ShizukuFreeformClient.appendClientLog("FreeformGuardService started (foreground specialUse)")
            startObservers()
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { unregisterComponentCallbacks(configCallbacks) }
        if (screenReceiverRegistered) {
            screenReceiverRegistered = false
            runCatching { unregisterReceiver(screenReceiver) }
        }
        if (::maskOverlayManager.isInitialized) {
            maskOverlayManager.hideAll("服务已停止 (零占用)")
        }
        ShizukuFreeformClient.setPollingPaused(false)
        ShizukuFreeformClient.setGuardServiceActive(false)
        serviceScope.cancel()
        _isRunning.value = false
        _maskStatus.value = "服务未运行 (零占用)"
        FreeformTileService.requestTileSync(this)
        ShizukuFreeformClient.appendClientLog("FreeformGuardService destroyed")
        super.onDestroy()
    }

    private fun startObservers() {
        serviceScope.launch {
            maskOverlayManager.overlayStatus.collect { status ->
                _maskStatus.value = status
            }
        }

        serviceScope.launch {
            combine(
                ShizukuFreeformClient.windowInfo,
                OverlaySettingsRepository.settings
            ) { info, settings ->
                info to settings
            }.collect { (info, settings) ->
                maskOverlayManager.update(info, settings)
                val summary = if (info.hasFreeform) {
                    val pkg = info.packageName.ifBlank { "task#${info.taskId}" }
                    when {
                        maskOverlayManager.isEdgeDockedPaused.value -> "已识别小窗 ($pkg) · 贴边暂停"
                        info.imeVisible -> "已识别小窗 ($pkg) · 键盘避让"
                        else -> "监控中 · 已开启外部拦截 ($pkg)"
                    }
                } else {
                    "监控中 · 当前无小窗"
                }
                if (summary != lastNotifSummary) {
                    lastNotifSummary = summary
                    if (shouldPostNotificationUpdates()) {
                        notificationManager.notify(NOTIF_ID, buildNotification(summary))
                    }
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun shouldPostNotificationUpdates(): Boolean {
        if (!notificationManager.areNotificationsEnabled()) return false
        val channel = notificationManager.getNotificationChannel(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun buildNotification(contentText: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_freeform)
            .setContentTitle(getString(R.string.tile_label))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "停止服务", stopPendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "freeform_guard_channel"
        private const val NOTIF_ID = 2401
        private const val ACTION_STOP = "com.flymeclose.s24.action.STOP_GUARD"
        private const val INITIAL_NOTIF_SUMMARY = "监控中 · 当前无小窗"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _maskStatus = MutableStateFlow("服务未运行 (零占用)")
        val maskStatus: StateFlow<String> = _maskStatus.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FreeformGuardService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FreeformGuardService::class.java))
        }
    }
}
