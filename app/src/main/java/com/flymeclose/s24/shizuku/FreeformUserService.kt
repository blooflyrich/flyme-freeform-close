package com.flymeclose.s24.shizuku

import android.graphics.Rect
import android.os.Process
import android.os.RemoteCallbackList
import androidx.annotation.Keep
import com.flymeclose.s24.BuildConfig
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.aidl.IFreeformCallback
import com.flymeclose.s24.aidl.IFreeformService
import com.flymeclose.s24.overlay.MaskGeometryCalculator
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

@Keep
class FreeformUserService : IFreeformService.Stub() {

    private val logBuffer = LogRingBuffer(capacity = 80)
    private val probeEngine = FreeformProbeEngine()
    private val imeProbe = ImeProbe()
    private val overlayRestrictionProbe = OverlayRestrictionProbe()
    private val callbacks = object : RemoteCallbackList<IFreeformCallback>() {
        override fun onCallbackDied(callback: IFreeformCallback?) {
            super.onCallbackDied(callback)
            onCallbackClientCountChanged("callback_died")
        }
    }
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "FreeformProbeLoop").apply { isDaemon = true }
    }

    private val taskStackBridge = TaskStackListenerBridge { txCode ->
        scheduleTaskStackRefresh(txCode)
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

    @Volatile
    private var logStreamingEnabled: Boolean = false

    private var cachedAtm: Any? = null
    private var lastIsEdgeDocked: Boolean = false
    private var lastActivityTimeNs: Long = System.nanoTime()
    private var edgeDockWakeUntilNs: Long = 0L
    @Volatile
    private var interactionWakeUntilNs: Long = 0L
    private var interactionFastTickCount: Int = 0
    private var consecutiveStaticInteractionHints: Int = 0
    private var lastInteractionHintNs: Long = 0L
    private var scheduledPollIntervalMs: Long = -1L

    private val taskStackRefreshPending = AtomicBoolean(false)

    @Volatile
    private var debouncedFuture: ScheduledFuture<*>? = null
    private var delayedRefreshFuture: ScheduledFuture<*>? = null
    private var postMountOverlayFuture: ScheduledFuture<*>? = null
    private var postMountImeFuture: ScheduledFuture<*>? = null
    private var imeSettleFastFuture: ScheduledFuture<*>? = null
    private var zombieImeCheck1Future: ScheduledFuture<*>? = null
    private var zombieImeCheck2Future: ScheduledFuture<*>? = null
    private var orphanWatchdogFuture: ScheduledFuture<*>? = null
    private var pollFuture: ScheduledFuture<*>? = null
    @Volatile
    private var lastImeSeenVisibleNs: Long = 0L
    @Volatile
    private var lastImeSeenTaskId: Int = -1
    private var imeFastTickCount: Int = 0
    private var openingRecheckAttempts: Int = 0
    private var lastRestrictionState: OverlayRestrictionState = OverlayRestrictionState()
    private var lastRestrictionProbeKey: String = ""
    private var lastRestrictionProbeNs: Long = 0L

    init {
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("")
        }.onSuccess {
            log("HiddenApiBypass exemptions installed in UserService (uid=${Process.myUid()}, pid=${Process.myPid()})")
        }.onFailure {
            log("HiddenApiBypass failed: ${it.message}")
        }

        logBuffer.onAppend = { line ->
            if (logStreamingEnabled) {
                broadcastLog(line)
            }
        }

        executor.execute {
            ProbeProcessGuard.terminateStaleSiblings(
                myPid = Process.myPid(),
                expectedProcessName = "${BuildConfig.APPLICATION_ID}:freeform_probe",
                log = ::log
            )
            val atm = probeEngine.ensureInitialized(::log)
            cachedAtm = atm
            if (atm != null) {
                listenerRegistered = taskStackBridge.register(atm, ::log)
            }
            lastActivityTimeNs = System.nanoTime()
            refreshStateInternal(forceBroadcast = true, reason = "init", rescheduleIfNeeded = false)
            scheduleNextPollLocked()
            if (callbacks.registeredCallbackCount == 0) {
                scheduleOrphanWatchdogLocked("init_no_callback")
            }
        }
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        log("UserService destroy() called")
        taskStackRefreshPending.set(false)
        edgeDockWakeUntilNs = 0L
        interactionWakeUntilNs = 0L
        interactionFastTickCount = 0
        consecutiveStaticInteractionHints = 0
        openingRecheckAttempts = 0
        runCatching { pollFuture?.cancel(false) }
        runCatching { debouncedFuture?.cancel(false) }
        runCatching { delayedRefreshFuture?.cancel(false) }
        runCatching { postMountOverlayFuture?.cancel(false) }
        runCatching { postMountImeFuture?.cancel(false) }
        runCatching { imeSettleFastFuture?.cancel(false) }
        runCatching { zombieImeCheck1Future?.cancel(false) }
        runCatching { zombieImeCheck2Future?.cancel(false) }
        runCatching { orphanWatchdogFuture?.cancel(false) }
        taskStackBridge.unregister(::log)
        imeProbe.shutdown()
        overlayRestrictionProbe.shutdown()
        callbacks.kill()
        executor.shutdownNow()
        exitProcess(0)
    }

    override fun registerCallback(callback: IFreeformCallback?) {
        if (callback == null || destroyed) return
        callbacks.register(callback)
        executor.execute {
            orphanWatchdogFuture?.cancel(false)
            orphanWatchdogFuture = null
        }
        runCatching {
            callback.onStateChanged(lastSnapshot)
        }
    }

    override fun unregisterCallback(callback: IFreeformCallback?) {
        if (callback == null) return
        callbacks.unregister(callback)
        onCallbackClientCountChanged("unregistered")
    }

    override fun queryCurrentState(): FreeformWindowInfo {
        if (destroyed) return FreeformWindowInfo()
        return runCatching {
            executor.submit<FreeformWindowInfo> {
                refreshStateInternal(forceBroadcast = false, reason = "queryCurrentState")
            }.get(1500L, TimeUnit.MILLISECONDS)
        }.getOrElse { lastSnapshot }
    }

    override fun closeTask(taskId: Int): Boolean {
        return dismissTask(taskId, 0)
    }

    override fun dismissTask(taskId: Int, actionMode: Int): Boolean {
        if (destroyed) return false
        val snapBeforeDismiss = lastSnapshot
        val nowNs = System.nanoTime()
        val allowDumpFallback = shouldAllowZombieImeDumpFallback(
            dismissedTaskId = taskId,
            wasImeVisible = snapBeforeDismiss.imeVisible,
            lastImeSeenTaskId = lastImeSeenTaskId,
            elapsedSinceLastImeVisibleNs = if (lastImeSeenVisibleNs > 0L) {
                nowNs - lastImeSeenVisibleNs
            } else {
                Long.MAX_VALUE
            }
        )
        val startNs = System.nanoTime()
        val ok = probeEngine.dismissTask(taskId, actionMode, ::log)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        log("dismissTask($taskId, mode=$actionMode) result=$ok in ${"%.1f".format(elapsedMs)}ms")
        scheduleDelayedRefresh("postDismissTask", delayMs = 60L)
        if (ok && actionMode != FreeformProbeEngine.DISMISS_ACTION_EXPAND_FULLSCREEN) {
            schedulePostDismissZombieImeRecovery(taskId, allowDumpFallback)
        }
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
                delayedRefreshFuture?.cancel(false)
                delayedRefreshFuture = null
                postMountOverlayFuture?.cancel(false)
                postMountOverlayFuture = null
                postMountImeFuture?.cancel(false)
                postMountImeFuture = null
                imeSettleFastFuture?.cancel(false)
                imeSettleFastFuture = null
                zombieImeCheck1Future?.cancel(false)
                zombieImeCheck1Future = null
                zombieImeCheck2Future?.cancel(false)
                zombieImeCheck2Future = null
                taskStackRefreshPending.set(false)
                scheduledPollIntervalMs = -1L
                edgeDockWakeUntilNs = 0L
                interactionWakeUntilNs = 0L
                interactionFastTickCount = 0
                consecutiveStaticInteractionHints = 0
                openingRecheckAttempts = 0
                taskStackBridge.unregister(::log)
                listenerRegistered = false
                log("Polling paused & listener unregistered (screen off)")
            } else {
                val atm = cachedAtm ?: probeEngine.ensureInitialized(::log).also { cachedAtm = it }
                if (atm != null) {
                    listenerRegistered = taskStackBridge.register(atm, ::log)
                }
                lastActivityTimeNs = System.nanoTime()
                log("Polling resumed & listener registered=$listenerRegistered (screen on)")
                refreshStateInternal(
                    forceBroadcast = true,
                    reason = "resume",
                    rescheduleIfNeeded = false
                )
                scheduleNextPollLocked()
            }
        }
    }

    override fun setLogStreamingEnabled(enabled: Boolean) {
        logStreamingEnabled = enabled
        if (enabled && !destroyed) {
            executor.execute {
                if (!destroyed && logStreamingEnabled) {
                    broadcastState(lastSnapshot)
                }
            }
        }
    }

    override fun notifyFreeformInteraction() {
        if (destroyed || pollingPaused) return
        runCatching {
            executor.execute {
                if (destroyed || pollingPaused) return@execute
                if (!lastSnapshot.hasFreeform || lastIsEdgeDocked || lastSnapshot.imeVisible) {
                    return@execute
                }
                val nowNs = System.nanoTime()
                val elapsedNs = if (lastInteractionHintNs > 0L) {
                    (nowNs - lastInteractionHintNs).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }
                if (elapsedNs >= INTERACTION_STATIC_STREAK_RESET_NS) {
                    consecutiveStaticInteractionHints = 0
                }
                if (!shouldArmInteractionWake(consecutiveStaticInteractionHints, elapsedNs)) {
                    lastInteractionHintNs = nowNs
                    return@execute
                }
                consecutiveStaticInteractionHints++
                lastInteractionHintNs = nowNs
                interactionWakeUntilNs = nowNs + INTERACTION_WAKE_WINDOW_MS * 1_000_000L
                if (scheduledPollIntervalMs != INTERACTION_WAKE_POLL_MS || pollFuture == null) {
                    scheduleNextPollLocked()
                }
            }
        }
    }

    private fun onCallbackClientCountChanged(reason: String) {
        if (destroyed) return
        runCatching {
            executor.execute {
                if (!destroyed && callbacks.registeredCallbackCount == 0) {
                    scheduleOrphanWatchdogLocked(reason)
                }
            }
        }
    }

    private fun scheduleOrphanWatchdogLocked(reason: String) {
        orphanWatchdogFuture?.cancel(false)
        orphanWatchdogFuture = executor.schedule({
            if (!destroyed && callbacks.registeredCallbackCount == 0) {
                log("No registered callbacks after ${ORPHAN_IDLE_EXIT_MS}ms ($reason), exiting orphan UserService")
                destroy()
            }
        }, ORPHAN_IDLE_EXIT_MS, TimeUnit.MILLISECONDS)
    }

    override fun getRecentLogs(): List<String> {
        return logBuffer.snapshot()
    }

    override fun dumpDiagnostics(): String {
        if (destroyed) return "UserService destroyed"
        return runCatching {
            executor.submit<String> {
                val tasksSummary = probeEngine.dumpAllTasksSummary(::log)
                val ime = imeProbe.probeIme(::log)
                buildString {
                    appendLine("=== FreeformUserService Diagnostics (uid=${Process.myUid()}, pid=${Process.myPid()}) ===")
                    appendLine(tasksSummary)
                    appendLine("IME: visible=${ime.visible}, height=${ime.height}, bounds=${ime.bounds}, touchable=${ime.touchableBounds}, source=${ime.source}")
                    appendLine("IME-Health: ${imeProbe.diagnosticsSummary(::log)}")
                }.trimEnd()
            }.get(2000L, TimeUnit.MILLISECONDS)
        }.getOrElse { "dumpDiagnostics timeout/error: ${it.message}" }
    }

    private fun scheduleTaskStackRefresh(txCode: Int) {
        if (destroyed || pollingPaused) return
        if (!taskStackRefreshPending.compareAndSet(false, true)) {
            return
        }
        val delayMs = if (lastSnapshot.hasFreeform) {
            TASK_STACK_DEBOUNCE_ACTIVE_MS
        } else {
            TASK_STACK_DEBOUNCE_IDLE_MS
        }
        runCatching {
            debouncedFuture = executor.schedule({
                taskStackRefreshPending.set(false)
                if (!destroyed && !pollingPaused) {
                    consecutiveStaticInteractionHints = 0
                    lastActivityTimeNs = System.nanoTime()
                    refreshStateInternal(
                        forceBroadcast = false,
                        reason = "TaskStackListener(tx=$txCode)"
                    )
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        }.onFailure {
            taskStackRefreshPending.set(false)
        }
    }

    private fun scheduleDelayedRefresh(reason: String, delayMs: Long) {
        if (destroyed || pollingPaused) return
        executor.execute {
            if (destroyed || pollingPaused) return@execute
            scheduleDelayedRefreshLocked(reason, delayMs)
        }
    }

    private fun scheduleDelayedRefreshLocked(reason: String, delayMs: Long) {
        if (destroyed || pollingPaused) return
        delayedRefreshFuture?.cancel(false)
        delayedRefreshFuture = executor.schedule({
            if (!destroyed && !pollingPaused) {
                lastActivityTimeNs = System.nanoTime()
                refreshStateInternal(forceBroadcast = false, reason = reason)
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun schedulePostMountOverlayCheck() {
        if (destroyed || pollingPaused) return
        postMountOverlayFuture?.cancel(false)
        postMountOverlayFuture = executor.schedule({
            if (!destroyed && !pollingPaused) {
                refreshStateInternal(forceBroadcast = false, reason = "postMountOverlayCheck")
            }
        }, POST_MOUNT_OVERLAY_CHECK_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    private fun schedulePostMountImeCheck() {
        if (destroyed || pollingPaused) return
        postMountImeFuture?.cancel(false)
        postMountImeFuture = executor.schedule({
            if (!destroyed && !pollingPaused) {
                refreshStateInternal(forceBroadcast = false, reason = "postMountImeCheck")
            }
        }, POST_MOUNT_IME_CHECK_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    private fun schedulePostDismissZombieImeRecovery(
        dismissedTaskId: Int,
        allowDumpFallback: Boolean
    ) {
        if (destroyed || pollingPaused) return
        executor.execute {
            if (destroyed || pollingPaused) return@execute
            zombieImeCheck1Future?.cancel(false)
            zombieImeCheck2Future?.cancel(false)
            zombieImeCheck1Future = executor.schedule({
                if (!destroyed && !pollingPaused) {
                    runPostDismissZombieImeCheckLocked(
                        dismissedTaskId = dismissedTaskId,
                        allowDumpFallback = allowDumpFallback,
                        attempt = 1
                    )
                }
            }, ZOMBIE_IME_CHECK_FIRST_DELAY_MS, TimeUnit.MILLISECONDS)
            zombieImeCheck2Future = executor.schedule({
                if (!destroyed && !pollingPaused) {
                    runPostDismissZombieImeCheckLocked(
                        dismissedTaskId = dismissedTaskId,
                        allowDumpFallback = allowDumpFallback,
                        attempt = 2
                    )
                }
            }, ZOMBIE_IME_CHECK_SECOND_DELAY_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun runPostDismissZombieImeCheckLocked(
        dismissedTaskId: Int,
        allowDumpFallback: Boolean,
        attempt: Int
    ) {
        val current = lastSnapshot
        if (current.hasFreeform && current.taskId != dismissedTaskId) {
            return
        }
        val healed = imeProbe.healZombieImeIfStuck(
            allowImmDumpFallback = allowDumpFallback,
            log = ::log
        )
        if (healed) {
            log("Post-dismiss zombie IME recovery healed attempt #$attempt (dismissedTaskId=$dismissedTaskId)")
        }
    }

    private fun scheduleNextPoll() {
        if (destroyed) return
        executor.execute {
            if (destroyed) return@execute
            scheduleNextPollLocked()
        }
    }

    private fun computeCurrentPollIntervalMsLocked(): Long {
        val nowNs = System.nanoTime()
        val unchangedMs = (nowNs - lastActivityTimeNs) / 1_000_000L
        val edgeDockWakeActive = lastIsEdgeDocked && nowNs < edgeDockWakeUntilNs
        val interactionWakeActive = !lastIsEdgeDocked && !lastSnapshot.imeVisible && nowNs < interactionWakeUntilNs
        return computeNextPollIntervalMs(
            hasFreeform = lastSnapshot.hasFreeform,
            listenerRegistered = listenerRegistered,
            imeVisible = lastSnapshot.imeVisible,
            isEdgeDocked = lastIsEdgeDocked,
            unchangedDurationMs = unchangedMs,
            edgeDockWakeActive = edgeDockWakeActive,
            interactionWakeActive = interactionWakeActive,
            activeFastMs = activePollIntervalMs,
            idleMs = idlePollIntervalMs
        )
    }

    private fun scheduleNextPollLocked() {
        pollFuture?.cancel(false)
        pollFuture = null
        if (destroyed || pollingPaused) {
            scheduledPollIntervalMs = -1L
            return
        }
        val delayMs = computeCurrentPollIntervalMsLocked()
        if (delayMs <= 0L) {
            imeFastTickCount = 0
            interactionFastTickCount = 0
            scheduledPollIntervalMs = 0L
            return
        }

        scheduledPollIntervalMs = delayMs
        if (lastSnapshot.hasFreeform && lastSnapshot.imeVisible) {
            interactionFastTickCount = 0
            pollFuture = executor.schedule({
                imeFastTickCount++
                if (imeFastTickCount % IME_FULL_REFRESH_MODULO == 0) {
                    refreshStateInternal(
                        forceBroadcast = false,
                        reason = "poll_ime_full",
                        rescheduleIfNeeded = false
                    )
                } else {
                    refreshImeOnlyLocked()
                }
                scheduleNextPollLocked()
            }, delayMs, TimeUnit.MILLISECONDS)
        } else if (delayMs == INTERACTION_WAKE_POLL_MS &&
            lastSnapshot.hasFreeform &&
            !lastSnapshot.imeVisible &&
            !lastIsEdgeDocked
        ) {
            imeFastTickCount = 0
            pollFuture = executor.schedule({
                interactionFastTickCount++
                val pollReason = if (interactionFastTickCount % INTERACTION_FULL_IME_MODULO == 0) {
                    "poll"
                } else {
                    "poll_interaction"
                }
                refreshStateInternal(
                    forceBroadcast = false,
                    reason = pollReason,
                    rescheduleIfNeeded = false
                )
                scheduleNextPollLocked()
            }, delayMs, TimeUnit.MILLISECONDS)
        } else {
            imeFastTickCount = 0
            interactionFastTickCount = 0
            pollFuture = executor.schedule({
                refreshStateInternal(
                    forceBroadcast = false,
                    reason = "poll",
                    rescheduleIfNeeded = false
                )
                scheduleNextPollLocked()
            }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun refreshImeOnlyLocked() {
        val current = lastSnapshot
        if (!current.hasFreeform) return
        val ime = imeProbe.probeIme(::log)
        if (ime.visible) {
            lastImeSeenVisibleNs = System.nanoTime()
            lastImeSeenTaskId = current.taskId
        }
        if (current.imeVisible && !ime.visible) {
            refreshStateInternal(
                forceBroadcast = false,
                reason = "ime_dismissed",
                preProbedIme = ime,
                rescheduleIfNeeded = false
            )
            imeSettleFastFuture?.cancel(false)
            imeSettleFastFuture = executor.schedule({
                if (!destroyed && !pollingPaused) {
                    refreshStateInternal(forceBroadcast = false, reason = "postImeDismissSettleFast")
                }
            }, IME_DISMISS_FAST_SETTLE_DELAY_MS, TimeUnit.MILLISECONDS)
            scheduleDelayedRefreshLocked("postImeDismissBounds", delayMs = IME_DISMISS_SETTLE_DELAY_MS)
            return
        }
        val updated = current.copy(
            imeVisible = ime.visible,
            imeHeight = ime.height,
            imeBounds = ime.bounds,
            imeTouchableBounds = ime.touchableBounds,
            imeSource = ime.source,
            timestampMs = System.currentTimeMillis()
        )
        val geometryChanged = !updated.sameOverlayGeometryAs(current)
        val visualChanged = geometryChanged || !updated.sameVisualStateAs(current)
        if (geometryChanged) {
            lastActivityTimeNs = System.nanoTime()
        }
        val shouldBroadcast = if (logStreamingEnabled) visualChanged else geometryChanged
        if (visualChanged) {
            lastSnapshot = updated
        }
        if (shouldBroadcast) {
            val touchSuffix = if (!ime.touchableBounds.isEmpty) {
                " touch=${ime.touchableBounds.toShortString()}"
            } else {
                ""
            }
            log("IME fast-update: visible=${ime.visible} h=${ime.height}$touchSuffix (${ime.source})")
            broadcastState(updated)
        }
    }

    private fun refreshStateInternal(
        forceBroadcast: Boolean,
        reason: String,
        preProbedIme: ImeProbeResult? = null,
        rescheduleIfNeeded: Boolean = true
    ): FreeformWindowInfo {
        val (selection, sourceApi) = probeEngine.queryFreeformSelection(::log)
        val snap = selection.topFreeform
        val isEdgeDocked = snap != null && MaskGeometryCalculator.isEdgeDocked(
            snap.effectiveBounds,
            snap.screenWidth
        )
        val previous = lastSnapshot
        val wasActive = previous.hasFreeform
        val wasEdgeDocked = lastIsEdgeDocked
        val ime = if (snap != null && !isEdgeDocked) {
            if (preProbedIme != null) {
                preProbedIme
            } else if (reason == "poll_interaction") {
                imeProbe.probeImeFastPathOnly(::log) ?: ImeProbeResult(
                    visible = previous.imeVisible,
                    height = previous.imeHeight,
                    bounds = previous.imeBounds,
                    touchableBounds = previous.imeTouchableBounds,
                    source = previous.imeSource
                )
            } else if (shouldUseFastImeProbeOnMount(wasActive, wasEdgeDocked, reason)) {
                val fastIme = imeProbe.probeImeFastPathOnly(::log)
                if (fastIme != null) {
                    postMountImeFuture?.cancel(false)
                    postMountImeFuture = null
                    fastIme
                } else {
                    schedulePostMountImeCheck()
                    ImeProbeResult()
                }
            } else {
                imeProbe.probeIme(::log)
            }
        } else {
            postMountImeFuture?.cancel(false)
            postMountImeFuture = null
            ImeProbeResult()
        }
        val nowNs = System.nanoTime()
        if (snap != null && ime.visible) {
            lastImeSeenVisibleNs = nowNs
            lastImeSeenTaskId = snap.taskId
        }
        val restriction = if (snap != null && !isEdgeDocked) {
            val bgKey = "${snap.taskId}|${selection.topBackgroundPackage}|${selection.visibleBackgroundPackages.joinToString(",")}"
            val prevKey = lastRestrictionProbeKey
            val bgKeyChanged = bgKey != prevKey
            val action = resolveRestrictionProbeAction(
                wasActive = wasActive,
                wasEdgeDocked = wasEdgeDocked,
                bgKeyChanged = bgKeyChanged,
                reason = reason,
                currentlyRestricted = lastRestrictionState.restricted,
                elapsedSinceLastProbeNs = nowNs - lastRestrictionProbeNs
            )
            when (action) {
                RestrictionProbeAction.PROBE_NOW -> {
                    overlayRestrictionProbe.probe(::log).also {
                        lastRestrictionState = it
                        lastRestrictionProbeKey = bgKey
                        lastRestrictionProbeNs = nowNs
                    }
                }
                RestrictionProbeAction.DEFER_ASYNC -> {
                    if (!wasActive || wasEdgeDocked || bgKeyChanged) {
                        lastRestrictionState = OverlayRestrictionState()
                        lastRestrictionProbeKey = bgKey
                    }
                    schedulePostMountOverlayCheck()
                    lastRestrictionState
                }
                RestrictionProbeAction.SKIP -> lastRestrictionState
            }
        } else {
            postMountOverlayFuture?.cancel(false)
            postMountOverlayFuture = null
            lastRestrictionState = OverlayRestrictionState()
            lastRestrictionProbeKey = ""
            lastRestrictionProbeNs = 0L
            OverlayRestrictionState()
        }

        val snapshotTimestampMs = nextSnapshotTimestampMs(
            nowMs = System.currentTimeMillis(),
            previousTimestampMs = previous.timestampMs,
            forceBroadcast = forceBroadcast
        )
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
                visible = snap.isEffectivelyVisible,
                focused = snap.focused,
                imeVisible = ime.visible,
                imeHeight = ime.height,
                imeBounds = ime.bounds,
                imeTouchableBounds = ime.touchableBounds,
                imeSource = ime.source,
                sourceApi = sourceApi,
                timestampMs = snapshotTimestampMs,
                inScreenFreeformCount = selection.inScreenCount,
                inScreenFreeformPackages = selection.inScreenFreeforms
                    .map { it.packageName }
                    .filter { it.isNotBlank() },
                overlayForceHidden = restriction.restricted,
                overlayHiddenByPackage = restriction.hidingPackage.ifBlank {
                    if (restriction.restricted) selection.topBackgroundPackage else ""
                }
            )
        } else {
            FreeformWindowInfo(
                hasFreeform = false,
                sourceApi = sourceApi,
                timestampMs = snapshotTimestampMs
            )
        }

        val geometryChanged = !info.sameOverlayGeometryAs(previous)
        val visualChanged = geometryChanged || !info.sameVisualStateAs(previous)
        val shouldBroadcast = forceBroadcast || if (logStreamingEnabled) visualChanged else geometryChanged

        lastSnapshot = info
        lastIsEdgeDocked = isEdgeDocked

        if (snap == null && selection.hasOpeningFreeform) {
            if (reason == "openingTransitionWatch") {
                openingRecheckAttempts++
            }
            if (openingRecheckAttempts < MAX_OPENING_RECHECK_ATTEMPTS) {
                scheduleDelayedRefreshLocked("openingTransitionWatch", OPENING_TRANSITION_RECHECK_MS)
            }
        } else {
            openingRecheckAttempts = 0
            if (snap != null && !snap.visible && snap.visibleRequested &&
                reason != "postOpeningSettle" && reason != "postDismissTask" && reason != "postMountImeCheck"
            ) {
                scheduleDelayedRefreshLocked("postOpeningSettle", OPENING_SETTLE_DELAY_MS)
            }
        }

        if (geometryChanged || !info.hasFreeform || isEdgeDocked || info.imeVisible) {
            interactionWakeUntilNs = 0L
            interactionFastTickCount = 0
            consecutiveStaticInteractionHints = 0
        }

        if (!info.hasFreeform || !isEdgeDocked) {
            edgeDockWakeUntilNs = 0L
        } else if (shouldTriggerEdgeDockWake(
                wasEdgeDocked = wasEdgeDocked,
                isEdgeDocked = isEdgeDocked,
                previousFocused = previous.focused,
                currentFocused = info.focused,
                geometryChanged = geometryChanged,
                reason = reason
            )
        ) {
            edgeDockWakeUntilNs = nowNs + EDGE_DOCK_WAKE_WINDOW_MS * 1_000_000L
        }

        if (geometryChanged ||
            reason.startsWith("TaskStackListener") ||
            reason == "resume" ||
            reason == "ime_dismissed" ||
            reason == "postImeDismissBounds"
        ) {
            lastActivityTimeNs = nowNs
        }

        if (wasActive && !info.hasFreeform) {
            imeProbe.resetCache()
        }
        if (rescheduleIfNeeded) {
            val desiredInterval = computeCurrentPollIntervalMsLocked()
            if (desiredInterval != scheduledPollIntervalMs || (desiredInterval > 0L && pollFuture == null)) {
                scheduleNextPollLocked()
            }
        }
        if (shouldBroadcast) {
            if (visualChanged) {
                log(
                    if (info.hasFreeform) {
                        val multiSuffix = if (info.inScreenFreeformCount > 1) {
                            " inScreen=${info.inScreenFreeformCount}"
                        } else {
                            ""
                        }
                        val hiddenSuffix = if (info.overlayForceHidden) {
                            " overlayHiddenBy=${info.overlayHiddenByPackage.ifBlank { "system" }}"
                        } else {
                            ""
                        }
                        val openingSuffix = if (snap != null && !snap.visible && snap.visibleRequested) {
                            " opening=true"
                        } else {
                            ""
                        }
                        "Detected Freeform ($reason): taskId=${info.taskId} pkg=${info.packageName} " +
                            "bounds=${info.bounds.toShortString()} root=${info.rootBounds.toShortString()} " +
                            "ime=${info.imeVisible}(h=${info.imeHeight}) via ${info.sourceApi}" +
                            "$multiSuffix$hiddenSuffix$openingSuffix"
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

    internal enum class RestrictionProbeAction {
        SKIP,
        DEFER_ASYNC,
        PROBE_NOW
    }

    companion object {
        internal const val DEFAULT_ACTIVE_POLL_MS = 300L
        internal const val ACTIVE_STABLE_POLL_MS = 800L
        internal const val EDGE_DOCKED_POLL_MS = 1300L
        internal const val EDGE_DOCK_WAKE_POLL_MS = 65L
        internal const val EDGE_DOCK_WAKE_WINDOW_MS = 1200L
        internal const val INTERACTION_WAKE_POLL_MS = 140L
        internal const val INTERACTION_WAKE_WINDOW_MS = 1500L
        internal const val INTERACTION_MAX_STATIC_BURSTS = 3
        internal const val INTERACTION_STATIC_STREAK_RESET_NS = 4_000_000_000L
        private const val INTERACTION_FULL_IME_MODULO = 4
        internal const val STABLE_BACKOFF_AFTER_MS = 3000L
        internal const val DEFAULT_IDLE_POLL_MS = 1500L
        internal const val IME_ACTIVE_POLL_MS = 75L
        internal const val IME_MEDIUM_POLL_MS = 120L
        internal const val IME_STABLE_POLL_MS = 220L
        internal const val IME_FAST_BACKOFF_AFTER_MS = 12_000L
        internal const val IME_STABLE_BACKOFF_AFTER_MS = 30_000L
        private const val IME_FULL_REFRESH_MODULO = 8
        private const val TASK_STACK_DEBOUNCE_ACTIVE_MS = 35L
        private const val TASK_STACK_DEBOUNCE_IDLE_MS = 12L
        private const val OPENING_TRANSITION_RECHECK_MS = 35L
        private const val OPENING_SETTLE_DELAY_MS = 180L
        private const val MAX_OPENING_RECHECK_ATTEMPTS = 12
        private const val POST_MOUNT_IME_CHECK_DELAY_MS = 65L
        private const val POST_MOUNT_OVERLAY_CHECK_DELAY_MS = 480L
        private const val IME_DISMISS_FAST_SETTLE_DELAY_MS = 60L
        private const val IME_DISMISS_SETTLE_DELAY_MS = 220L
        private const val ZOMBIE_IME_CHECK_FIRST_DELAY_MS = 180L
        private const val ZOMBIE_IME_CHECK_SECOND_DELAY_MS = 450L
        internal const val RECENT_IME_DISMISS_WINDOW_NS = 5_000_000_000L
        private const val ORPHAN_IDLE_EXIT_MS = 15_000L
        internal const val RESTRICTED_RECHECK_INTERVAL_NS = 1_500_000_000L

        internal fun shouldAllowZombieImeDumpFallback(
            dismissedTaskId: Int,
            wasImeVisible: Boolean,
            lastImeSeenTaskId: Int,
            elapsedSinceLastImeVisibleNs: Long,
            recentWindowNs: Long = RECENT_IME_DISMISS_WINDOW_NS
        ): Boolean {
            if (wasImeVisible) return true
            if (dismissedTaskId > 0 && dismissedTaskId == lastImeSeenTaskId) return true
            return elapsedSinceLastImeVisibleNs in 0L..recentWindowNs
        }

        internal fun shouldUseFastImeProbeOnMount(
            wasActive: Boolean,
            wasEdgeDocked: Boolean,
            reason: String
        ): Boolean {
            if (reason == "postMountImeCheck" || reason == "queryCurrentState") {
                return false
            }
            return !wasActive || wasEdgeDocked || reason == "resume"
        }

        internal fun resolveRestrictionProbeAction(
            wasActive: Boolean,
            wasEdgeDocked: Boolean,
            bgKeyChanged: Boolean,
            reason: String,
            currentlyRestricted: Boolean,
            elapsedSinceLastProbeNs: Long,
            restrictedRecheckIntervalNs: Long = RESTRICTED_RECHECK_INTERVAL_NS
        ): RestrictionProbeAction {
            if (reason == "postMountOverlayCheck" || reason == "queryCurrentState") {
                return RestrictionProbeAction.PROBE_NOW
            }
            if (!wasActive || wasEdgeDocked || reason == "resume" || bgKeyChanged) {
                return RestrictionProbeAction.DEFER_ASYNC
            }
            if (reason.startsWith("TaskStackListener")) {
                return RestrictionProbeAction.DEFER_ASYNC
            }
            if (currentlyRestricted &&
                (reason == "poll" || reason == "poll_ime_full") &&
                elapsedSinceLastProbeNs >= restrictedRecheckIntervalNs
            ) {
                return RestrictionProbeAction.PROBE_NOW
            }
            return RestrictionProbeAction.SKIP
        }

        internal fun computeNextPollIntervalMs(
            hasFreeform: Boolean,
            listenerRegistered: Boolean,
            imeVisible: Boolean,
            isEdgeDocked: Boolean,
            unchangedDurationMs: Long,
            edgeDockWakeActive: Boolean = false,
            interactionWakeActive: Boolean = false,
            activeFastMs: Long = DEFAULT_ACTIVE_POLL_MS,
            activeStableMs: Long = ACTIVE_STABLE_POLL_MS,
            edgeDockedMs: Long = EDGE_DOCKED_POLL_MS,
            edgeDockWakeMs: Long = EDGE_DOCK_WAKE_POLL_MS,
            interactionWakeMs: Long = INTERACTION_WAKE_POLL_MS,
            idleMs: Long = DEFAULT_IDLE_POLL_MS,
            imeActiveMs: Long = IME_ACTIVE_POLL_MS,
            imeMediumMs: Long = IME_MEDIUM_POLL_MS,
            imeStableMs: Long = IME_STABLE_POLL_MS,
            imeFastThresholdMs: Long = IME_FAST_BACKOFF_AFTER_MS,
            imeStableThresholdMs: Long = IME_STABLE_BACKOFF_AFTER_MS,
            stableThresholdMs: Long = STABLE_BACKOFF_AFTER_MS
        ): Long {
            if (!hasFreeform) {
                return if (listenerRegistered) 0L else idleMs
            }
            if (imeVisible) {
                return when {
                    unchangedDurationMs >= imeStableThresholdMs -> imeStableMs
                    unchangedDurationMs >= imeFastThresholdMs -> imeMediumMs
                    else -> imeActiveMs
                }
            }
            if (isEdgeDocked) {
                return if (edgeDockWakeActive) edgeDockWakeMs else edgeDockedMs
            }
            if (interactionWakeActive) {
                return interactionWakeMs
            }
            return if (unchangedDurationMs >= stableThresholdMs) activeStableMs else activeFastMs
        }

        internal fun shouldArmInteractionWake(
            consecutiveStaticBursts: Int,
            elapsedSinceLastHintNs: Long,
            maxStaticBursts: Int = INTERACTION_MAX_STATIC_BURSTS,
            streakResetNs: Long = INTERACTION_STATIC_STREAK_RESET_NS
        ): Boolean {
            if (elapsedSinceLastHintNs >= streakResetNs) return true
            return consecutiveStaticBursts < maxStaticBursts
        }

        internal fun shouldTriggerEdgeDockWake(
            wasEdgeDocked: Boolean,
            isEdgeDocked: Boolean,
            previousFocused: Boolean,
            currentFocused: Boolean,
            geometryChanged: Boolean,
            reason: String
        ): Boolean {
            if (!wasEdgeDocked || !isEdgeDocked) return false
            if (!previousFocused && currentFocused) return true
            if (geometryChanged) return true
            return currentFocused && reason.startsWith("TaskStackListener")
        }

        internal fun nextSnapshotTimestampMs(
            nowMs: Long,
            previousTimestampMs: Long,
            forceBroadcast: Boolean
        ): Long {
            return if (forceBroadcast && nowMs <= previousTimestampMs) {
                previousTimestampMs + 1L
            } else {
                nowMs
            }
        }
    }
}
