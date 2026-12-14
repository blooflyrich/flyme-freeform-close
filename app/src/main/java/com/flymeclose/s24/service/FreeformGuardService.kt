package com.flymeclose.s24.service

import android.app.KeyguardManager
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
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.flymeclose.s24.R
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.overlay.MaskOverlayManager
import com.flymeclose.s24.overlay.MaskPauseReason
import com.flymeclose.s24.shizuku.ServiceConnectionState
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import com.flymeclose.s24.tile.FreeformTileService
import com.flymeclose.s24.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FreeformGuardService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var maskOverlayManager: MaskOverlayManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var powerManager: PowerManager
    private lateinit var openPendingIntent: PendingIntent
    private lateinit var stopPendingIntent: PendingIntent

    private var lastNotifSummary: String = ""
    private var loopsStarted = false
    private var screenReceiverRegistered = false

    @Volatile
    private var screenPaused = false

    private var lastOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var lastScreenWidthDp: Int = 0
    private var lastScreenHeightDp: Int = 0
    private var rotationRefreshJob: Job? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    pauseForScreenOrLock("息屏已暂停 (零占用)")
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (shouldResumeOnScreenOn(keyguardManager.isKeyguardLocked)) {
                        resumeFromScreenOrLock()
                    } else {
                        pauseForScreenOrLock("锁屏已暂停 (待解锁恢复)")
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    resumeFromScreenOrLock()
                }
            }
        }
    }

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            if (!::maskOverlayManager.isInitialized) return
            val layoutGeometryChanged =
                newConfig.orientation != lastOrientation ||
                    newConfig.screenWidthDp != lastScreenWidthDp ||
                    newConfig.screenHeightDp != lastScreenHeightDp
            lastOrientation = newConfig.orientation
            lastScreenWidthDp = newConfig.screenWidthDp
            lastScreenHeightDp = newConfig.screenHeightDp

            if (layoutGeometryChanged) {
                if (!screenPaused && ShizukuFreeformClient.windowInfo.value.hasFreeform) {
                    maskOverlayManager.hideAll("屏幕方向切换中...")
                    rotationRefreshJob?.cancel()
                    rotationRefreshJob = serviceScope.launch {
                        val first = withContext(Dispatchers.IO) {
                            ShizukuFreeformClient.refreshNow()
                        }
                        delay(ROTATION_SETTLE_DELAY_MS)
                        val settled = withContext(Dispatchers.IO) {
                            ShizukuFreeformClient.refreshNow()
                        }
                        val finalInfo = settled ?: first ?: ShizukuFreeformClient.windowInfo.value
                        val connState = ShizukuFreeformClient.connectionState.value
                        if (!screenPaused && _isRunning.value) {
                            applyCurrentStateToOverlayAndNotification(
                                info = finalInfo,
                                settings = OverlaySettingsRepository.settings.value,
                                connState = connState
                            )
                        }
                    }
                }
                return
            }

            if (!screenPaused &&
                ShizukuFreeformClient.connectionState.value == ServiceConnectionState.CONNECTED
            ) {
                maskOverlayManager.update(
                    ShizukuFreeformClient.windowInfo.value,
                    OverlaySettingsRepository.settings.value
                )
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    override fun onCreate() {
        super.onCreate()
        OverlaySettingsRepository.init(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        keyguardManager = getSystemService(KeyguardManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)
        lastOrientation = resources.configuration.orientation
        lastScreenWidthDp = resources.configuration.screenWidthDp
        lastScreenHeightDp = resources.configuration.screenHeightDp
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
                val (ok, _) = ShizukuFreeformClient.closeTaskById(taskId)
                if (!ok) {
                    val latest = ShizukuFreeformClient.refreshNow()
                    withContext(Dispatchers.Main) {
                        maskOverlayManager.clearCloseCooldown(taskId)
                        if (!screenPaused &&
                            _isRunning.value &&
                            ShizukuFreeformClient.connectionState.value == ServiceConnectionState.CONNECTED
                        ) {
                            applyCurrentStateToOverlayAndNotification(
                                info = latest ?: ShizukuFreeformClient.windowInfo.value,
                                settings = OverlaySettingsRepository.settings.value,
                                connState = ServiceConnectionState.CONNECTED
                            )
                        }
                    }
                }
            }
        }
        registerComponentCallbacks(configCallbacks)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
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
            OverlaySettingsRepository.setGuardDesiredEnabled(false)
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

        val initiallyPaused = !powerManager.isInteractive || keyguardManager.isKeyguardLocked
        screenPaused = initiallyPaused
        if (initiallyPaused && ::maskOverlayManager.isInitialized) {
            maskOverlayManager.hideAll("锁屏已暂停 (待解锁恢复)")
        }
        ShizukuFreeformClient.setPollingPaused(initiallyPaused)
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
        rotationRefreshJob?.cancel()
        rotationRefreshJob = null
        runCatching { unregisterComponentCallbacks(configCallbacks) }
        if (screenReceiverRegistered) {
            screenReceiverRegistered = false
            runCatching { unregisterReceiver(screenReceiver) }
        }
        if (::maskOverlayManager.isInitialized) {
            maskOverlayManager.hideAll("服务已停止 (零占用)")
        }
        screenPaused = false
        ShizukuFreeformClient.setPollingPaused(false)
        ShizukuFreeformClient.setGuardServiceActive(false)
        serviceScope.cancel()
        _isRunning.value = false
        _pauseReason.value = MaskPauseReason.NONE
        _maskStatus.value = "服务未运行 (零占用)"
        FreeformTileService.requestTileSync(this)
        ShizukuFreeformClient.appendClientLog("FreeformGuardService destroyed")
        super.onDestroy()
    }

    private fun pauseForScreenOrLock(reason: String) {
        screenPaused = true
        rotationRefreshJob?.cancel()
        rotationRefreshJob = null
        if (::maskOverlayManager.isInitialized) {
            maskOverlayManager.hideAll(reason)
        }
        ShizukuFreeformClient.setPollingPaused(true)
        updateNotificationSummary(
            resolveGuardSummary(
                connectionState = ShizukuFreeformClient.connectionState.value,
                info = ShizukuFreeformClient.windowInfo.value,
                pauseReason = if (::maskOverlayManager.isInitialized) {
                    maskOverlayManager.pauseReason.value
                } else {
                    MaskPauseReason.NONE
                },
                screenPaused = true
            )
        )
    }

    private fun resumeFromScreenOrLock() {
        if (!screenPaused) return
        screenPaused = false
        ShizukuFreeformClient.setPollingPaused(false)
        applyCurrentStateToOverlayAndNotification(
            info = ShizukuFreeformClient.windowInfo.value,
            settings = OverlaySettingsRepository.settings.value,
            connState = ShizukuFreeformClient.connectionState.value
        )
    }

    private fun startObservers() {
        serviceScope.launch {
            maskOverlayManager.overlayStatus.collect { status ->
                _maskStatus.value = status
            }
        }

        serviceScope.launch {
            maskOverlayManager.pauseReason.collect { reason ->
                _pauseReason.value = reason
            }
        }

        serviceScope.launch {
            combine(
                ShizukuFreeformClient.windowInfo,
                OverlaySettingsRepository.settings,
                ShizukuFreeformClient.connectionState
            ) { info, settings, connState ->
                Triple(info, settings, connState)
            }.collect { (info, settings, connState) ->
                applyCurrentStateToOverlayAndNotification(info, settings, connState)
            }
        }
    }

    private fun applyCurrentStateToOverlayAndNotification(
        info: FreeformWindowInfo,
        settings: OverlaySettings,
        connState: ServiceConnectionState
    ) {
        when {
            screenPaused -> {
                val pausedReason = if (powerManager.isInteractive) {
                    "锁屏已暂停 (待解锁恢复)"
                } else {
                    "息屏已暂停 (零占用)"
                }
                maskOverlayManager.hideAll(pausedReason)
            }
            connState != ServiceConnectionState.CONNECTED -> {
                maskOverlayManager.hideAll(resolveDisconnectedMaskStatus(connState))
            }
            else -> {
                maskOverlayManager.update(info, settings)
            }
        }

        val summary = resolveGuardSummary(
            connectionState = connState,
            info = info,
            pauseReason = maskOverlayManager.pauseReason.value,
            screenPaused = screenPaused
        )
        updateNotificationSummary(summary)
    }

    private fun updateNotificationSummary(summary: String) {
        if (summary != lastNotifSummary) {
            lastNotifSummary = summary
            if (shouldPostNotificationUpdates()) {
                notificationManager.notify(NOTIF_ID, buildNotification(summary))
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
        private const val ROTATION_SETTLE_DELAY_MS = 220L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _maskStatus = MutableStateFlow("服务未运行 (零占用)")
        val maskStatus: StateFlow<String> = _maskStatus.asStateFlow()

        private val _pauseReason = MutableStateFlow(MaskPauseReason.NONE)
        val pauseReason: StateFlow<MaskPauseReason> = _pauseReason.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FreeformGuardService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FreeformGuardService::class.java))
        }

        internal fun shouldResumeOnScreenOn(isKeyguardLocked: Boolean): Boolean = !isKeyguardLocked

        internal fun shouldAutoStartGuardService(
            guardDesiredEnabled: Boolean,
            autoStartOnShizukuReady: Boolean,
            serviceAlreadyRunning: Boolean,
            shizukuGranted: Boolean,
            overlayGranted: Boolean
        ): Boolean {
            return guardDesiredEnabled &&
                autoStartOnShizukuReady &&
                !serviceAlreadyRunning &&
                shizukuGranted &&
                overlayGranted
        }

        internal fun resolveDisconnectedMaskStatus(connectionState: ServiceConnectionState): String {
            return when (connectionState) {
                ServiceConnectionState.SHIZUKU_NOT_RUNNING -> "已暂停 (Shizuku 未运行)"
                ServiceConnectionState.PERMISSION_REQUIRED -> "已暂停 (等待 Shizuku 授权)"
                ServiceConnectionState.BINDING -> "连接中 (正在绑定 UserService)"
                ServiceConnectionState.DISCONNECTED -> "已断开 (正在等待重连)"
                ServiceConnectionState.CONNECTED -> "监控中"
            }
        }

        internal fun resolveGuardSummary(
            connectionState: ServiceConnectionState,
            info: FreeformWindowInfo,
            pauseReason: MaskPauseReason,
            screenPaused: Boolean
        ): String {
            if (screenPaused) {
                return "息屏/锁屏已暂停"
            }
            return when (connectionState) {
                ServiceConnectionState.SHIZUKU_NOT_RUNNING -> "已暂停 · Shizuku 未运行"
                ServiceConnectionState.PERMISSION_REQUIRED -> "已暂停 · 等待 Shizuku 授权"
                ServiceConnectionState.BINDING -> "连接中 · 正在绑定 Shizuku 服务"
                ServiceConnectionState.DISCONNECTED -> "已断开 · 正在等待重连"
                ServiceConnectionState.CONNECTED -> {
                    if (info.hasFreeform) {
                        val pkg = info.packageName.ifBlank { "task#${info.taskId}" }
                        when {
                            pauseReason == MaskPauseReason.MULTI_FREEFORM ->
                                "多小窗共存 (${info.inScreenFreeformCount} 个) · 已自动暂停"
                            pauseReason == MaskPauseReason.WHITELISTED ->
                                "白名单跳过 ($pkg) · 已暂停拦截"
                            pauseReason == MaskPauseReason.EDGE_DOCKED ->
                                "已识别小窗 ($pkg) · 贴边暂停"
                            info.imeVisible || pauseReason == MaskPauseReason.IME_HIDDEN ->
                                "已识别小窗 ($pkg) · 键盘避让"
                            else -> "监控中 · 已开启外部拦截 ($pkg)"
                        }
                    } else {
                        "监控中 · 当前无小窗"
                    }
                }
            }
        }
    }
}
