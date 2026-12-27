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
    private var screenOnRecheckJob: Job? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOnRecheckJob?.cancel()
                    screenOnRecheckJob = null
                    pauseForScreenOrLock(getString(R.string.mask_status_screen_off))
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOnRecheckJob?.cancel()
                    screenOnRecheckJob = null
                    if (shouldResumeOnScreenOn(keyguardManager.isKeyguardLocked)) {
                        resumeFromScreenOrLock()
                    } else {
                        pauseForScreenOrLock(getString(R.string.mask_status_locked))
                        screenOnRecheckJob = serviceScope.launch {
                            delay(SCREEN_ON_UNLOCK_RECHECK_DELAY_MS)
                            syncScreenStateIfUnlocked()
                        }
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    screenOnRecheckJob?.cancel()
                    screenOnRecheckJob = null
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
                    maskOverlayManager.hideAll(getString(R.string.mask_status_rotating))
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

        maskOverlayManager = MaskOverlayManager(
            context = this,
            onOutsideTapClose = { taskId ->
                serviceScope.launch(Dispatchers.IO) {
                    val action = OverlaySettingsRepository.settings.value.dismissAction
                    val (ok, _) = ShizukuFreeformClient.dismissTaskById(taskId, action)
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
            },
            onHandleAction = { taskId, action ->
                serviceScope.launch(Dispatchers.IO) {
                    val (ok, _) = ShizukuFreeformClient.performHandleAction(taskId, action)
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
        )
        activeInstance = this
        registerComponentCallbacks(configCallbacks)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        // ACTION_USER_PRESENT is broadcast by SystemUI (non-system UID 10042 on One UI),
        // so RECEIVER_EXPORTED is required on Android 14+ to receive unlock broadcasts.
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            SCREEN_RECEIVER_FLAGS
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

        val initialSummary = getString(R.string.guard_summary_idle)
        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            buildNotification(initialSummary),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        lastNotifSummary = initialSummary

        if (!Settings.canDrawOverlays(this)) {
            ShizukuFreeformClient.appendClientLog("FreeformGuardService stopped: SYSTEM_ALERT_WINDOW not granted")
            _maskStatus.value = getString(R.string.mask_status_stopped_no_overlay_perm)
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        FreeformTileService.requestTileSync(this)

        val initiallyPaused = !powerManager.isInteractive || keyguardManager.isKeyguardLocked
        screenPaused = initiallyPaused
        if (initiallyPaused && ::maskOverlayManager.isInitialized) {
            maskOverlayManager.hideAll(getString(R.string.mask_status_locked))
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
        if (activeInstance === this) {
            activeInstance = null
        }
        screenOnRecheckJob?.cancel()
        screenOnRecheckJob = null
        rotationRefreshJob?.cancel()
        rotationRefreshJob = null
        runCatching { unregisterComponentCallbacks(configCallbacks) }
        if (screenReceiverRegistered) {
            screenReceiverRegistered = false
            runCatching { unregisterReceiver(screenReceiver) }
        }
        if (::maskOverlayManager.isInitialized) {
            maskOverlayManager.hideAll(getString(R.string.mask_status_service_stopped))
        }
        screenPaused = false
        ShizukuFreeformClient.setPollingPaused(false)
        ShizukuFreeformClient.setGuardServiceActive(false)
        serviceScope.cancel()
        _isRunning.value = false
        _pauseReason.value = MaskPauseReason.NONE
        _maskStatus.value = getString(R.string.mask_status_service_stopped)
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
            formatGuardSummary(
                resolveGuardSummaryState(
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

    private fun syncScreenStateIfUnlocked() {
        serviceScope.launch {
            if (screenPaused && powerManager.isInteractive && !keyguardManager.isKeyguardLocked) {
                resumeFromScreenOrLock()
            }
        }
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
                    getString(R.string.mask_status_locked)
                } else {
                    getString(R.string.mask_status_screen_off)
                }
                maskOverlayManager.hideAll(pausedReason)
            }
            connState != ServiceConnectionState.CONNECTED -> {
                maskOverlayManager.hideAll(formatDisconnectedMaskStatus(resolveDisconnectedMaskState(connState)))
            }
            else -> {
                maskOverlayManager.update(info, settings)
            }
        }

        val summary = formatGuardSummary(
            resolveGuardSummaryState(
                connectionState = connState,
                info = info,
                pauseReason = maskOverlayManager.pauseReason.value,
                screenPaused = screenPaused
            )
        )
        updateNotificationSummary(summary)
    }

    private fun formatDisconnectedMaskStatus(state: DisconnectedMaskState): String {
        return when (state) {
            DisconnectedMaskState.SHIZUKU_NOT_RUNNING -> getString(R.string.mask_status_shizuku_not_running)
            DisconnectedMaskState.PERMISSION_REQUIRED -> getString(R.string.mask_status_perm_required)
            DisconnectedMaskState.BINDING -> getString(R.string.mask_status_binding)
            DisconnectedMaskState.DISCONNECTED -> getString(R.string.mask_status_disconnected)
            DisconnectedMaskState.CONNECTED -> getString(R.string.mask_status_monitoring)
        }
    }

    private fun formatGuardSummary(state: GuardSummaryState): String {
        return when (state) {
            is GuardSummaryState.ScreenPaused -> getString(R.string.guard_summary_screen_paused)
            is GuardSummaryState.ShizukuNotRunning -> getString(R.string.guard_summary_shizuku_not_running)
            is GuardSummaryState.PermissionRequired -> getString(R.string.guard_summary_perm_required)
            is GuardSummaryState.Binding -> getString(R.string.guard_summary_binding)
            is GuardSummaryState.Disconnected -> getString(R.string.guard_summary_disconnected)
            is GuardSummaryState.MultiFreeform -> getString(R.string.guard_summary_multi_freeform, state.count)
            is GuardSummaryState.Whitelisted -> getString(R.string.guard_summary_whitelisted, state.pkg)
            is GuardSummaryState.SystemOverlayHidden -> {
                if (state.hiddenBy.isNotBlank()) {
                    getString(R.string.guard_summary_system_hidden_pkg, state.hiddenBy)
                } else {
                    getString(R.string.guard_summary_system_hidden)
                }
            }
            is GuardSummaryState.EdgeDocked -> getString(R.string.guard_summary_edge_docked, state.pkg)
            is GuardSummaryState.ImeAvoiding -> getString(R.string.guard_summary_ime, state.pkg)
            is GuardSummaryState.Active -> getString(R.string.guard_summary_active, state.pkg)
            is GuardSummaryState.Idle -> getString(R.string.guard_summary_idle)
        }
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
            .addAction(0, getString(R.string.notif_action_stop), stopPendingIntent)
            .build()
    }

    internal enum class DisconnectedMaskState {
        SHIZUKU_NOT_RUNNING,
        PERMISSION_REQUIRED,
        BINDING,
        DISCONNECTED,
        CONNECTED
    }

    internal sealed class GuardSummaryState {
        data object ScreenPaused : GuardSummaryState()
        data object ShizukuNotRunning : GuardSummaryState()
        data object PermissionRequired : GuardSummaryState()
        data object Binding : GuardSummaryState()
        data object Disconnected : GuardSummaryState()
        data class MultiFreeform(val count: Int) : GuardSummaryState()
        data class Whitelisted(val pkg: String) : GuardSummaryState()
        data class SystemOverlayHidden(val hiddenBy: String) : GuardSummaryState()
        data class EdgeDocked(val pkg: String) : GuardSummaryState()
        data class ImeAvoiding(val pkg: String) : GuardSummaryState()
        data class Active(val pkg: String) : GuardSummaryState()
        data object Idle : GuardSummaryState()
    }

    companion object {
        private const val CHANNEL_ID = "freeform_guard_channel"
        private const val NOTIF_ID = 2401
        private const val ACTION_STOP = "com.flymeclose.s24.action.STOP_GUARD"
        private const val ROTATION_SETTLE_DELAY_MS = 220L
        private const val SCREEN_ON_UNLOCK_RECHECK_DELAY_MS = 350L
        internal const val SCREEN_RECEIVER_FLAGS = ContextCompat.RECEIVER_EXPORTED

        @Volatile
        private var activeInstance: FreeformGuardService? = null

        fun syncScreenStateIfRunning() {
            activeInstance?.syncScreenStateIfUnlocked()
        }

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _maskStatus = MutableStateFlow("")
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

        internal fun resolveDisconnectedMaskState(connectionState: ServiceConnectionState): DisconnectedMaskState {
            return when (connectionState) {
                ServiceConnectionState.SHIZUKU_NOT_RUNNING -> DisconnectedMaskState.SHIZUKU_NOT_RUNNING
                ServiceConnectionState.PERMISSION_REQUIRED -> DisconnectedMaskState.PERMISSION_REQUIRED
                ServiceConnectionState.BINDING -> DisconnectedMaskState.BINDING
                ServiceConnectionState.DISCONNECTED -> DisconnectedMaskState.DISCONNECTED
                ServiceConnectionState.CONNECTED -> DisconnectedMaskState.CONNECTED
            }
        }

        internal fun resolveGuardSummaryState(
            connectionState: ServiceConnectionState,
            info: FreeformWindowInfo,
            pauseReason: MaskPauseReason,
            screenPaused: Boolean
        ): GuardSummaryState {
            if (screenPaused) {
                return GuardSummaryState.ScreenPaused
            }
            return when (connectionState) {
                ServiceConnectionState.SHIZUKU_NOT_RUNNING -> GuardSummaryState.ShizukuNotRunning
                ServiceConnectionState.PERMISSION_REQUIRED -> GuardSummaryState.PermissionRequired
                ServiceConnectionState.BINDING -> GuardSummaryState.Binding
                ServiceConnectionState.DISCONNECTED -> GuardSummaryState.Disconnected
                ServiceConnectionState.CONNECTED -> {
                    if (info.hasFreeform) {
                        val pkg = info.packageName.ifBlank { "task#${info.taskId}" }
                        when {
                            pauseReason == MaskPauseReason.MULTI_FREEFORM ->
                                GuardSummaryState.MultiFreeform(info.inScreenFreeformCount)
                            pauseReason == MaskPauseReason.WHITELISTED ->
                                GuardSummaryState.Whitelisted(pkg)
                            pauseReason == MaskPauseReason.SYSTEM_OVERLAY_HIDDEN || info.overlayForceHidden ->
                                GuardSummaryState.SystemOverlayHidden(info.overlayHiddenByPackage)
                            pauseReason == MaskPauseReason.EDGE_DOCKED ->
                                GuardSummaryState.EdgeDocked(pkg)
                            info.imeVisible || pauseReason == MaskPauseReason.IME_HIDDEN ->
                                GuardSummaryState.ImeAvoiding(pkg)
                            else -> GuardSummaryState.Active(pkg)
                        }
                    } else {
                        GuardSummaryState.Idle
                    }
                }
            }
        }
    }
}
