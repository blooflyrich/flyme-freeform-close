package com.flymeclose.s24.overlay

import kotlin.math.roundToInt
import kotlin.math.sqrt

data class TapResult(
    val taskId: Int,
    val elapsedMs: Long,
    val distancePx: Int
)

/**
 * Pure touch-gesture discriminator for mask strips: accepts only a single-finger
 * clean tap within [touchSlopPx] and [maxTapDurationMs], rejecting drags, long presses,
 * multi-touch gestures, and cancelled streams.
 */
class MaskTapGestureRecognizer(
    touchSlopPx: Float,
    private val maxTapDurationMs: Long = DEFAULT_MAX_TAP_DURATION_MS
) {
    private val touchSlopSq: Float = touchSlopPx.coerceAtLeast(0f).let { it * it }
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var downTimeMs: Long = 0L
    private var isTapCandidate: Boolean = false

    fun onDown(x: Float, y: Float, timeMs: Long) {
        downX = x
        downY = y
        downTimeMs = timeMs
        isTapCandidate = true
    }

    fun onPointerDown() {
        isTapCandidate = false
    }

    fun onMove(x: Float, y: Float) {
        if (!isTapCandidate) return
        val dx = x - downX
        val dy = y - downY
        if (dx * dx + dy * dy > touchSlopSq) {
            isTapCandidate = false
        }
    }

    fun onUp(x: Float, y: Float, timeMs: Long, activeTaskId: Int): TapResult? {
        val candidate = isTapCandidate
        isTapCandidate = false
        if (!candidate || activeTaskId <= 0) {
            return null
        }
        val elapsedMs = timeMs - downTimeMs
        if (elapsedMs < 0L || elapsedMs >= maxTapDurationMs) {
            return null
        }
        val dx = x - downX
        val dy = y - downY
        val distSq = dx * dx + dy * dy
        if (distSq > touchSlopSq) {
            return null
        }
        return TapResult(
            taskId = activeTaskId,
            elapsedMs = elapsedMs,
            distancePx = sqrt(distSq).roundToInt()
        )
    }

    fun onCancel() {
        isTapCandidate = false
    }

    companion object {
        const val DEFAULT_MAX_TAP_DURATION_MS = 300L
    }
}

/**
 * Prevents immediately re-mounting masks for a task that was just tapped closed
 * while the system finishes tearing down the freeform window.
 */
class CloseCooldownTracker(
    private val cooldownMs: Long = DEFAULT_CLOSE_COOLDOWN_MS
) {
    private var recentlyClosedTaskId: Int = -1
    private var recentlyClosedUntilMs: Long = 0L

    fun markClosed(taskId: Int, nowMs: Long) {
        if (taskId <= 0) return
        recentlyClosedTaskId = taskId
        recentlyClosedUntilMs = nowMs + cooldownMs
    }

    fun isInCooldown(taskId: Int, nowMs: Long): Boolean {
        return remainingMs(taskId, nowMs) > 0L
    }

    fun remainingMs(taskId: Int, nowMs: Long): Long {
        if (taskId <= 0 || taskId != recentlyClosedTaskId) return 0L
        return (recentlyClosedUntilMs - nowMs).coerceAtLeast(0L)
    }

    fun clear(taskId: Int) {
        if (taskId <= 0 || taskId == recentlyClosedTaskId) {
            clearAll()
        }
    }

    fun clearAll() {
        recentlyClosedTaskId = -1
        recentlyClosedUntilMs = 0L
    }

    companion object {
        const val DEFAULT_CLOSE_COOLDOWN_MS = 450L
    }
}

/**
 * Keeps overlay masks mounted briefly after a clean outside-tap dismiss so stray rapid
 * follow-up taps during the OEM close animation are absorbed instead of passing through
 * to the newly focused underlying app.
 */
class PostDismissShieldTracker(
    private val shieldDurationMs: Long = DEFAULT_POST_DISMISS_SHIELD_MS
) {
    private var shieldedTaskId: Int = -1
    private var shieldUntilMs: Long = 0L

    fun arm(taskId: Int, nowMs: Long) {
        if (taskId <= 0 || shieldDurationMs <= 0L) {
            clear()
            return
        }
        shieldedTaskId = taskId
        shieldUntilMs = nowMs + shieldDurationMs
    }

    fun isShieldingTask(taskId: Int): Boolean {
        return taskId > 0 && taskId == shieldedTaskId
    }

    fun remainingMs(nowMs: Long): Long {
        if (shieldedTaskId <= 0) return 0L
        val remaining = shieldUntilMs - nowMs
        if (remaining <= 0L) {
            clear()
            return 0L
        }
        return remaining
    }

    fun isShielding(nowMs: Long): Boolean {
        return remainingMs(nowMs) > 0L
    }

    fun shouldDeferUpdate(infoHasFreeform: Boolean, infoTaskId: Int, nowMs: Long): Boolean {
        if (!isShielding(nowMs)) return false
        return !infoHasFreeform || infoTaskId == shieldedTaskId
    }

    fun clear(taskId: Int = -1) {
        if (taskId <= 0 || taskId == shieldedTaskId) {
            shieldedTaskId = -1
            shieldUntilMs = 0L
        }
    }

    companion object {
        const val DEFAULT_POST_DISMISS_SHIELD_MS = 220L
    }
}

/**
 * Optional anti-misclick gate: when [requireDoubleTap] is true, the first clean tap arms
 * a pending tap and only a second clean tap on the same task within [doubleTapTimeoutMs]
 * and [doubleTapSlopPx] confirms dismissal.
 */
class DoubleTapGate(
    doubleTapSlopPx: Float,
    private val doubleTapTimeoutMs: Long = DEFAULT_DOUBLE_TAP_TIMEOUT_MS
) {
    private val doubleTapSlopSq: Float = doubleTapSlopPx.coerceAtLeast(0f).let { it * it }
    private var pendingTaskId: Int = -1
    private var pendingX: Float = 0f
    private var pendingY: Float = 0f
    private var pendingTimeMs: Long = 0L

    fun onCleanTap(
        taskId: Int,
        x: Float,
        y: Float,
        nowMs: Long,
        requireDoubleTap: Boolean
    ): Boolean {
        if (!requireDoubleTap) {
            reset()
            return true
        }
        if (taskId <= 0) {
            reset()
            return false
        }
        val elapsedMs = nowMs - pendingTimeMs
        val dx = x - pendingX
        val dy = y - pendingY
        if (pendingTaskId == taskId &&
            elapsedMs in 0L..doubleTapTimeoutMs &&
            dx * dx + dy * dy <= doubleTapSlopSq
        ) {
            reset()
            return true
        }
        pendingTaskId = taskId
        pendingX = x
        pendingY = y
        pendingTimeMs = nowMs
        return false
    }

    fun reset() {
        pendingTaskId = -1
        pendingX = 0f
        pendingY = 0f
        pendingTimeMs = 0L
    }

    companion object {
        const val DEFAULT_DOUBLE_TAP_TIMEOUT_MS = 350L
    }
}
