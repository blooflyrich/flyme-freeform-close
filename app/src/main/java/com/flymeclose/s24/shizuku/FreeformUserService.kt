package com.flymeclose.s24.shizuku

import android.graphics.Rect
import android.os.Process
import android.os.RemoteCallbackList
import androidx.annotation.Keep
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.aidl.IFreeformCallback
import com.flymeclose.s24.aidl.IFreeformService
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

@Keep
class FreeformUserService : IFreeformService.Stub() {

    private val logBuffer = LogRingBuffer(capacity = 80)
    private val probeEngine = FreeformProbeEngine()
    private val imeProbe = ImeProbe()
    private val callbacks = RemoteCallbackList<IFreeformCallback>()
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "FreeformProbeLoop").apply { isDaemon = true }
    }

    private val taskStackBridge = TaskStackListenerBridge { txCode ->
        scheduleDebouncedRefresh("TaskStackListener(tx=$txCode)", delayMs = 45L)
    }

    @Volatile
    private var lastSnapshot: FreeformWindowInfo = FreeformWindowInfo()

    @Volatile
    private var activePollIntervalMs: Long = DEFAULT_ACTIVE_POLL_MS

    @Volatile
    private var idlePollIntervalMs: Long = DEFAULT_IDLE_POLL_MS

    @Volatile
    private var destroyed: Boolean = false

    @Volatile
    private var listenerRegistered: Boolean = false

    @Volatile
    private var pollingPaused: Boolean = false

    private var debouncedFuture: ScheduledFuture<*>? = null
    private var pollFuture: ScheduledFuture<*>? = null

    init {
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("")
        }.onSuccess {
            log("HiddenApiBypass exemptions installed in UserService (uid=${Process.myUid()}, pid=${Process.myPid()})")
        }.onFailure {
            log("HiddenApiBypass failed: ${it.message}")
        }

        logBuffer.onAppend = { line ->
            broadcastLog(line)
        }

        executor.execute {
            val atm = probeEngine.ensureInitialized(::log)
            if (atm != null) {
                listenerRegistered = taskStackBridge.register(atm, ::log)
            }
            refreshStateInternal(forceBroadcast = true, reason = "init")
            scheduleNextPoll()
        }
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        log("UserService destroy() called")
        runCatching { pollFuture?.cancel(false) }
        runCatching { debouncedFuture?.cancel(false) }
        taskStackBridge.unregister(::log)
        imeProbe.shutdown()
        callbacks.kill()
        executor.shutdownNow()
        exitProcess(0)
    }

    override fun registerCallback(callback: IFreeformCallback?) {
        if (callback == null || destroyed) return
        callbacks.register(callback)
        runCatching {
            callback.onStateChanged(lastSnapshot)
        }
    }

    override fun unregisterCallback(callback: IFreeformCallback?) {
        if (callback == null) return
        callbacks.unregister(callback)
    }

    override fun queryCurrentState(): FreeformWindowInfo {
        if (destroyed) return FreeformWindowInfo()
        return refreshStateInternal(forceBroadcast = false, reason = "queryCurrentState")
    }

    override fun closeTask(taskId: Int): Boolean {
        if (destroyed) return false
        val startNs = System.nanoTime()
        val ok = probeEngine.closeTask(taskId, ::log)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        log("closeTask($taskId) result=$ok in ${"%.1f".format(elapsedMs)}ms")
        scheduleDebouncedRefresh("postCloseTask", delayMs = 60L)
        return ok
    }

    override fun setFallbackPollIntervalMs(intervalMs: Long) {
        val clamped = intervalMs.coerceIn(250L, 5000L)
        activePollIntervalMs = clamped
        idlePollIntervalMs = (clamped * 3L).coerceAtMost(3000L)
        log("Poll intervals updated: active=${activePollIntervalMs}ms, idle=${idlePollIntervalMs}ms")
        scheduleNextPoll()
    }

    override fun setPollingPaused(paused: Boolean) {
        if (destroyed) return
        executor.execute {
            if (destroyed || pollingPaused == paused) return@execute
            pollingPaused = paused
            if (paused) {
                pollFuture?.cancel(false)
                pollFuture = null
                debouncedFuture?.cancel(false)
                debouncedFuture = null
                log("Polling paused (screen off)")
            } else {
                log("Polling resumed (screen on)")
                refreshStateInternal(forceBroadcast = false, reason = "resume")
                scheduleNextPoll()
            }
        }
    }

    override fun getRecentLogs(): List<String> {
        return logBuffer.snapshot()
    }

    override fun dumpDiagnostics(): String {
        val tasksSummary = probeEngine.dumpAllTasksSummary(::log)
        val ime = imeProbe.probeIme(::log)
        return buildString {
            appendLine("=== FreeformUserService Diagnostics (uid=${Process.myUid()}, pid=${Process.myPid()}) ===")
            appendLine(tasksSummary)
            appendLine("IME: visible=${ime.visible}, height=${ime.height}, bounds=${ime.bounds}, source=${ime.source}")
        }.trimEnd()
    }

    private fun scheduleDebouncedRefresh(reason: String, delayMs: Long) {
        if (destroyed || pollingPaused) return
        executor.execute {
            if (destroyed || pollingPaused) return@execute
            debouncedFuture?.cancel(false)
            debouncedFuture = executor.schedule({
                refreshStateInternal(forceBroadcast = false, reason = reason)
            }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun scheduleNextPoll() {
        if (destroyed) return
        executor.execute {
            if (destroyed) return@execute
            scheduleNextPollLocked()
        }
    }

    private fun scheduleNextPollLocked() {
        pollFuture?.cancel(false)
        pollFuture = null
        if (destroyed || pollingPaused) return
        val delay = when {
            lastSnapshot.hasFreeform -> activePollIntervalMs
            !listenerRegistered -> idlePollIntervalMs
            else -> return
        }
        pollFuture = executor.schedule({
            refreshStateInternal(forceBroadcast = false, reason = "poll")
            scheduleNextPollLocked()
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun refreshStateInternal(forceBroadcast: Boolean, reason: String): FreeformWindowInfo {
        val (snap, sourceApi) = probeEngine.queryActiveFreeform(::log)
        val ime = if (snap != null) {
            imeProbe.probeIme(::log)
        } else {
            ImeProbeResult()
        }

        val info = if (snap != null) {
            val eff = snap.effectiveBounds
            FreeformWindowInfo(
                hasFreeform = true,
                taskId = snap.taskId,
                packageName = snap.packageName,
                activityName = snap.activityName,
                bounds = Rect(eff.left, eff.top, eff.right, eff.bottom),
                rootBounds = Rect(snap.rootBounds.left, snap.rootBounds.top, snap.rootBounds.right, snap.rootBounds.bottom),
                appBounds = Rect(snap.appBounds.left, snap.appBounds.top, snap.appBounds.right, snap.appBounds.bottom),
                windowingMode = snap.windowingMode,
                displayId = snap.displayId,
                visible = snap.visible,
                focused = snap.focused,
                imeVisible = ime.visible,
                imeHeight = ime.height,
                imeBounds = ime.bounds,
                imeSource = ime.source,
                sourceApi = sourceApi,
                timestampMs = System.currentTimeMillis()
            )
        } else {
            FreeformWindowInfo(
                hasFreeform = false,
                sourceApi = sourceApi,
                timestampMs = System.currentTimeMillis()
            )
        }

        val wasActive = lastSnapshot.hasFreeform
        val changed = !info.sameVisualStateAs(lastSnapshot)
        lastSnapshot = info
        if (info.hasFreeform != wasActive) {
            if (info.hasFreeform) {
                scheduleNextPollLocked()
            } else if (listenerRegistered) {
                pollFuture?.cancel(false)
                pollFuture = null
            }
        }
        if (changed || forceBroadcast) {
            if (changed) {
                log(
                    if (info.hasFreeform) {
                        "Detected Freeform ($reason): taskId=${info.taskId} pkg=${info.packageName} " +
                            "bounds=${info.bounds.toShortString()} root=${info.rootBounds.toShortString()} " +
                            "ime=${info.imeVisible}(h=${info.imeHeight}) via ${info.sourceApi}"
                    } else {
                        "Freeform cleared ($reason)"
                    }
                )
            }
            broadcastState(info)
        }
        return info
    }

    private fun broadcastState(info: FreeformWindowInfo) {
        synchronized(callbacks) {
            val count = callbacks.beginBroadcast()
            try {
                for (i in 0 until count) {
                    runCatching {
                        callbacks.getBroadcastItem(i).onStateChanged(info)
                    }
                }
            } finally {
                callbacks.finishBroadcast()
            }
        }
    }

    private fun broadcastLog(line: String) {
        synchronized(callbacks) {
            val count = callbacks.beginBroadcast()
            try {
                for (i in 0 until count) {
                    runCatching {
                        callbacks.getBroadcastItem(i).onLogMessage(line)
                    }
                }
            } finally {
                callbacks.finishBroadcast()
            }
        }
    }

    private fun log(message: String) {
        logBuffer.append("UserSvc", message)
    }

    companion object {
        private const val DEFAULT_ACTIVE_POLL_MS = 450L
        private const val DEFAULT_IDLE_POLL_MS = 1500L
    }
}
