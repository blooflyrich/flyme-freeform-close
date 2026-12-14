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
        return taskId > 0 && taskId == recentlyClosedTaskId && nowMs < recentlyClosedUntilMs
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
