package com.flymeclose.s24.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.flymeclose.s24.BuildConfig
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.aidl.IFreeformCallback
import com.flymeclose.s24.aidl.IFreeformService
import com.flymeclose.s24.data.DismissAction
import com.flymeclose.s24.data.HandleBarAction
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.service.FreeformGuardService
import com.flymeclose.s24.util.PermissionHelper
import com.flymeclose.s24.util.ShizukuStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

enum class ServiceConnectionState {
    SHIZUKU_NOT_RUNNING,
    PERMISSION_REQUIRED,
    DISCONNECTED,
    BINDING,
    CONNECTED
}

object ShizukuFreeformClient {
    private const val REQ_CODE_SHIZUKU = 1001
    private const val MAX_UI_LOGS = 120
    private const val INTERACTION_HINT_THROTTLE_MS = 600L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ShizukuClientIo").apply { isDaemon = true }
    }
    private val logDeque = ArrayDeque<String>(MAX_UI_LOGS)

    private val _connectionState = MutableStateFlow(ServiceConnectionState.SHIZUKU_NOT_RUNNING)
    val connectionState: StateFlow<ServiceConnectionState> = _connectionState.asStateFlow()

    private val _windowInfo = MutableStateFlow(FreeformWindowInfo())
    val windowInfo: StateFlow<FreeformWindowInfo> = _windowInfo.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var service: IFreeformService? = null

    @Volatile
    private var guardServiceActive = false

    @Volatile
    private var uiForegroundActive = false

    @Volatile
    private var pendingPollingPaused = false

    @Volatile
    private var lastInteractionHintMs = 0L

    @Volatile
    private var bindRequested = false

    @Volatile
    private var userInitiatedUnbind = false

    private val reconnectBackoff = ReconnectBackoffPolicy()

    private val reconnectRunnable = Runnable {
        if (userInitiatedUnbind || (!guardServiceActive && !uiForegroundActive)) {
            return@Runnable
        }
        if (service?.asBinder()?.pingBinder() == true) {
            reconnectBackoff.reset()
            return@Runnable
        }
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            evaluateConnectionState()
            return@Runnable
        }
        bindInternal(resetBackoff = false)
    }

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, FreeformUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("freeform_probe")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val callback = object : IFreeformCallback.Stub() {
        override fun onStateChanged(info: FreeformWindowInfo?) {
            if (info != null) {
                updateWindowInfo(info)
            }
        }

        override fun onLogMessage(message: String?) {
            if (!message.isNullOrBlank()) {
                appendLogRaw(message)
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            bindRequested = false
            if (binder == null || !binder.isBinderAlive) {
                appendClientLog("onServiceConnected received dead binder")
                _connectionState.value = ServiceConnectionState.DISCONNECTED
                scheduleReconnectIfNeeded("dead_binder")
                return
            }
            if (!guardServiceActive && !uiForegroundActive) {
                appendClientLog("onServiceConnected ignored: no active guard or UI")
                unbind()
                return
            }
            val svc = IFreeformService.Stub.asInterface(binder)
            service = svc
            cancelPendingReconnect(resetBackoff = true)
            _connectionState.value = ServiceConnectionState.CONNECTED
            appendClientLog("UserService connected: $name")
            ioExecutor.execute {
                if (service !== svc || !binder.pingBinder()) {
                    if (service === svc) {
                        service = null
                        _connectionState.value = ServiceConnectionState.DISCONNECTED
                        mainHandler.post { scheduleReconnectIfNeeded("ping_failed") }
                    }
                    return@execute
                }
                runCatching {
                    svc.registerCallback(callback)
                    svc.setLogStreamingEnabled(uiForegroundActive)
                    if (pendingPollingPaused) {
                        svc.setPollingPaused(true)
                    }
                    if (uiForegroundActive) {
                        val remoteLogs = svc.recentLogs.orEmpty()
                        if (remoteLogs.isNotEmpty()) {
                            mergeRemoteLogs(remoteLogs)
                        }
                    }
                    val currentState = svc.queryCurrentState()
                    if (service === svc && currentState != null) {
                        updateWindowInfo(currentState)
                    }
                }.onFailure {
                    appendClientLog("registerCallback/query failed: ${it.message}")
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindRequested = false
            appendClientLog("UserService disconnected: $name")
            service = null
            _windowInfo.value = FreeformWindowInfo()
            evaluateConnectionState()
            mainHandler.post { scheduleReconnectIfNeeded("disconnected") }
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        appendClientLog("Shizuku binder received")
        mainHandler.post {
            cancelPendingReconnect(resetBackoff = true)
            evaluateConnectionState()
            tryAutoStartGuardIfEligible("binder_received")
            if ((guardServiceActive || uiForegroundActive) &&
                _connectionState.value == ServiceConnectionState.DISCONNECTED
            ) {
                bind()
            }
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        bindRequested = false
        cancelPendingReconnect(resetBackoff = true)
        appendClientLog("Shizuku binder dead")
        service = null
        _windowInfo.value = FreeformWindowInfo()
        _connectionState.value = ServiceConnectionState.SHIZUKU_NOT_RUNNING
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_CODE_SHIZUKU) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            appendClientLog("Shizuku permission result: granted=$granted")
            evaluateConnectionState()
            if (granted) {
                mainHandler.post {
                    tryAutoStartGuardIfEligible("shizuku_permission_granted")
                }
                if (guardServiceActive || uiForegroundActive) {
                    bind()
                }
            }
        }
    }

    fun init(context: Context? = null) {
        if (context != null) {
            appContext = context.applicationContext
            OverlaySettingsRepository.init(context.applicationContext)
        }
        if (initialized) {
            evaluateConnectionState()
            return
        }
        initialized = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        evaluateConnectionState()
        tryAutoStartGuardIfEligible("client_init")
        if ((guardServiceActive || uiForegroundActive) &&
            _connectionState.value == ServiceConnectionState.DISCONNECTED
        ) {
            bind()
        }
    }

    fun tryAutoStartGuardIfEligible(reason: String) {
        val ctx = appContext ?: return
        val settings = OverlaySettingsRepository.settings.value
        val eligible = FreeformGuardService.shouldAutoStartGuardService(
            guardDesiredEnabled = settings.guardDesiredEnabled,
            autoStartOnShizukuReady = settings.autoStartOnShizukuReady,
            serviceAlreadyRunning = FreeformGuardService.isRunning.value,
            shizukuGranted = PermissionHelper.getShizukuStatus() == ShizukuStatus.GRANTED,
            overlayGranted = Settings.canDrawOverlays(ctx)
        )
        if (!eligible) return
        runCatching {
            FreeformGuardService.start(ctx)
            appendClientLog("Auto-started FreeformGuardService ($reason)")
        }.onFailure {
            appendClientLog("Auto-start FreeformGuardService failed ($reason): ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    private fun updateWindowInfo(info: FreeformWindowInfo) {
        _windowInfo.value = info
        if (info.hasFreeform &&
            info.packageName.isNotBlank() &&
            info.packageName != BuildConfig.APPLICATION_ID
        ) {
            OverlaySettingsRepository.recordRecentFreeformPackage(info.packageName)
        }
    }

    fun evaluateConnectionState() {
        if (service?.asBinder()?.pingBinder() == true) {
            _connectionState.value = ServiceConnectionState.CONNECTED
            return
        }
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            _connectionState.value = ServiceConnectionState.SHIZUKU_NOT_RUNNING
            return
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        _connectionState.value = if (granted) {
            if (bindRequested && _connectionState.value == ServiceConnectionState.BINDING) {
                ServiceConnectionState.BINDING
            } else {
                ServiceConnectionState.DISCONNECTED
            }
        } else {
            ServiceConnectionState.PERMISSION_REQUIRED
        }
    }

    fun requestPermission() {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            appendClientLog("Cannot request Shizuku permission: Shizuku service is not running")
            _connectionState.value = ServiceConnectionState.SHIZUKU_NOT_RUNNING
            return
        }
        if (Shizuku.isPreV11()) {
            appendClientLog("Shizuku pre-v11 is not supported")
            return
        }
        runCatching {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                evaluateConnectionState()
                bind()
            } else {
                Shizuku.requestPermission(REQ_CODE_SHIZUKU)
            }
        }.onFailure {
            appendClientLog("requestPermission failed: ${it.message}")
        }
    }

    fun bind() {
        bindInternal(resetBackoff = true)
    }

    private fun bindInternal(resetBackoff: Boolean) {
        userInitiatedUnbind = false
        if (resetBackoff) {
            cancelPendingReconnect(resetBackoff = true)
        }
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            _connectionState.value = ServiceConnectionState.SHIZUKU_NOT_RUNNING
            return
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            _connectionState.value = ServiceConnectionState.PERMISSION_REQUIRED
            return
        }
        if (service?.asBinder()?.pingBinder() == true) {
            bindRequested = false
            reconnectBackoff.reset()
            _connectionState.value = ServiceConnectionState.CONNECTED
            return
        }
        if (bindRequested && _connectionState.value == ServiceConnectionState.BINDING) {
            return
        }
        bindRequested = true
        _connectionState.value = ServiceConnectionState.BINDING
        appendClientLog("Binding UserService (${FreeformUserService::class.java.simpleName})...")
        ioExecutor.execute {
            if (!bindRequested) return@execute
            if (service?.asBinder()?.isBinderAlive == true) {
                bindRequested = false
                cancelPendingReconnect(resetBackoff = true)
                _connectionState.value = ServiceConnectionState.CONNECTED
                return@execute
            }
            runCatching {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            }.onFailure {
                bindRequested = false
                appendClientLog("bindUserService failed: ${it.javaClass.simpleName}: ${it.message}")
                if (service == null) {
                    _connectionState.value = ServiceConnectionState.DISCONNECTED
                    mainHandler.post { scheduleReconnectIfNeeded("bind_failed") }
                }
            }
        }
    }

    private fun scheduleReconnectIfNeeded(reason: String) {
        if (userInitiatedUnbind || (!guardServiceActive && !uiForegroundActive)) {
            return
        }
        if (service?.asBinder()?.pingBinder() == true ||
            (bindRequested && _connectionState.value == ServiceConnectionState.BINDING)
        ) {
            return
        }
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            return
        }
        val delayMs = reconnectBackoff.nextDelayMs()
        if (delayMs == null) {
            appendClientLog("UserService reconnect attempts exhausted ($reason)")
            return
        }
        val attempt = reconnectBackoff.attemptCount()
        mainHandler.removeCallbacks(reconnectRunnable)
        appendClientLog("Scheduling UserService reconnect #$attempt in ${delayMs}ms ($reason)")
        mainHandler.postDelayed(reconnectRunnable, delayMs)
    }

    private fun cancelPendingReconnect(resetBackoff: Boolean) {
        mainHandler.removeCallbacks(reconnectRunnable)
        if (resetBackoff) {
            reconnectBackoff.reset()
        }
    }

    fun setGuardServiceActive(active: Boolean) {
        guardServiceActive = active
        if (active) {
            userInitiatedUnbind = false
            init()
            evaluateConnectionState()
            if (_connectionState.value == ServiceConnectionState.DISCONNECTED) {
                bind()
            }
        } else if (!uiForegroundActive) {
            unbind()
        }
    }

    fun setUiForegroundActive(active: Boolean) {
        uiForegroundActive = active
        val svc = service
        if (svc != null) {
            ioExecutor.execute {
                runCatching {
                    svc.setLogStreamingEnabled(active)
                    if (active) {
                        val remoteLogs = svc.recentLogs.orEmpty()
                        if (remoteLogs.isNotEmpty()) {
                            mergeRemoteLogs(remoteLogs)
                        }
                    }
                }
            }
        }
        if (active) {
            userInitiatedUnbind = false
            synchronized(logDeque) {
                _logs.value = logDeque.toList()
            }
            init()
            evaluateConnectionState()
            if (_connectionState.value == ServiceConnectionState.DISCONNECTED) {
                bind()
            }
        } else if (!guardServiceActive) {
            unbind()
        }
    }

    fun setPollingPaused(paused: Boolean) {
        pendingPollingPaused = paused
        val svc = service ?: return
        ioExecutor.execute {
            runCatching {
                svc.setPollingPaused(paused)
            }.onFailure {
                appendClientLog("setPollingPaused($paused) failed: ${it.message}")
            }
        }
    }

    fun notifyFreeformInteraction() {
        val svc = service ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastInteractionHintMs < INTERACTION_HINT_THROTTLE_MS) return
        lastInteractionHintMs = now
        ioExecutor.execute {
            runCatching {
                svc.notifyFreeformInteraction()
            }
        }
    }

    fun unbind() {
        userInitiatedUnbind = true
        bindRequested = false
        cancelPendingReconnect(resetBackoff = true)
        val svc = service
        service = null
        _windowInfo.value = FreeformWindowInfo()
        if (_connectionState.value == ServiceConnectionState.BINDING ||
            _connectionState.value == ServiceConnectionState.CONNECTED
        ) {
            _connectionState.value = ServiceConnectionState.DISCONNECTED
        }
        evaluateConnectionState()
        appendClientLog("UserService unbound")
        ioExecutor.execute {
            if (svc != null) {
                runCatching { svc.unregisterCallback(callback) }
            }
            runCatching {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
            }
        }
    }

    fun refreshNow(): FreeformWindowInfo? {
        val svc = service ?: return null
        return runCatching {
            val info = svc.queryCurrentState()
            updateWindowInfo(info)
            info
        }.onFailure {
            appendClientLog("queryCurrentState failed: ${it.message}")
        }.getOrNull()
    }

    fun closeCurrentFreeform(): Pair<Boolean, Long> {
        return dismissCurrentFreeform(DismissAction.REMOVE_TASK)
    }

    fun dismissCurrentFreeform(
        action: DismissAction = OverlaySettingsRepository.settings.value.dismissAction
    ): Pair<Boolean, Long> {
        val current = _windowInfo.value
        if (!current.hasFreeform || current.taskId <= 0) {
            appendClientLog("dismissCurrentFreeform skipped: no active freeform")
            return false to 0L
        }
        return dismissTaskById(current.taskId, action)
    }

    fun closeTaskById(taskId: Int): Pair<Boolean, Long> {
        return dismissTaskById(taskId, DismissAction.REMOVE_TASK)
    }

    fun dismissTaskById(taskId: Int, action: DismissAction): Pair<Boolean, Long> {
        val svc = service
        if (svc == null || taskId <= 0) {
            appendClientLog("dismissTaskById($taskId, ${action.prefValue}) skipped: service disconnected or invalid taskId")
            return false to 0L
        }
        val startNs = System.nanoTime()
        val ok = runCatching {
            svc.dismissTask(taskId, action.code)
        }.onFailure {
            appendClientLog("dismissTask($taskId, ${action.prefValue}) IPC error: ${it.message}")
        }.getOrDefault(false)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        appendClientLog("Client dismissTask($taskId, ${action.prefValue}) -> $ok (${elapsedMs}ms)")
        return ok to elapsedMs
    }

    fun performHandleAction(taskId: Int, action: HandleBarAction): Pair<Boolean, Long> {
        if (action == HandleBarAction.NONE) {
            return false to 0L
        }
        val svc = service
        if (svc == null || taskId <= 0) {
            appendClientLog("performHandleAction($taskId, ${action.prefValue}) skipped: service disconnected or invalid taskId")
            return false to 0L
        }
        val startNs = System.nanoTime()
        val ok = runCatching {
            svc.dismissTask(taskId, action.code)
        }.onFailure {
            appendClientLog("performHandleAction($taskId, ${action.prefValue}) IPC error: ${it.message}")
        }.getOrDefault(false)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        appendClientLog("Client handleAction($taskId, ${action.prefValue}) -> $ok (${elapsedMs}ms)")
        return ok to elapsedMs
    }

    fun dumpDiagnostics(): String {
        val svc = service ?: return "UserService not connected"
        return runCatching {
            svc.dumpDiagnostics()
        }.getOrElse {
            "dumpDiagnostics error: ${it.javaClass.simpleName}: ${it.message}"
        }
    }

    fun clearLogs() {
        synchronized(logDeque) {
            logDeque.clear()
            _logs.value = emptyList()
        }
    }

    fun appendClientLog(msg: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        appendLogRaw("$ts [Client] $msg")
    }

    private fun mergeRemoteLogs(remoteLogs: List<String>) {
        synchronized(logDeque) {
            val seen = HashSet<String>(logDeque.size + remoteLogs.size)
            for (line in logDeque) {
                seen.add(line)
            }
            for (line in remoteLogs) {
                if (seen.add(line)) {
                    if (logDeque.size >= MAX_UI_LOGS) {
                        logDeque.removeFirst()
                    }
                    logDeque.addLast(line)
                }
            }
            if (uiForegroundActive) {
                _logs.value = logDeque.toList()
            }
        }
    }

    private fun appendLogRaw(line: String) {
        synchronized(logDeque) {
            if (logDeque.size >= MAX_UI_LOGS) {
                logDeque.removeFirst()
            }
            logDeque.addLast(line)
            if (uiForegroundActive) {
                _logs.value = logDeque.toList()
            }
        }
    }
}
