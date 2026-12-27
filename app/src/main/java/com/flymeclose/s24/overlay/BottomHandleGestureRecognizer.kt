package com.flymeclose.s24.overlay

import kotlin.math.abs
import kotlin.math.roundToInt

enum class HandleSwipeDirection {
    NONE,
    UP,
    DOWN
}

data class HandleDragUpdate(
    val rawDyPx: Float,
    val armedDirection: HandleSwipeDirection,
    val newlyArmed: Boolean
)

data class HandleSwipeResult(
    val taskId: Int,
    val direction: HandleSwipeDirection,
    val elapsedMs: Long,
    val dyPx: Int
)

/**
 * Pure vertical swipe recognizer for the optional bottom handle bar.
 * Distinguishes clean upward/downward drags (or fast flicks) from horizontal
 * gestures, multi-touch streams, and cancelled touches.
 */
class BottomHandleGestureRecognizer(
    touchSlopPx: Float,
    swipeTriggerDistancePx: Float,
    quickFlickDistancePx: Float,
    private val quickFlickMaxDurationMs: Long = DEFAULT_QUICK_FLICK_MAX_DURATION_MS,
    private val verticalDominanceRatio: Float = DEFAULT_VERTICAL_DOMINANCE_RATIO
) {
    private val touchSlop = touchSlopPx.coerceAtLeast(0f)
    private val triggerDistance = swipeTriggerDistancePx.coerceAtLeast(touchSlop + 1f)
    private val disarmDistance = triggerDistance * DISARM_HYSTERESIS_RATIO
    private val quickFlickDistance = quickFlickDistancePx.coerceAtLeast(touchSlop + 1f)

    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var tracking = false
    private var armedDirection = HandleSwipeDirection.NONE

    fun onDown(rawX: Float, rawY: Float, timeMs: Long) {
        downX = rawX
        downY = rawY
        downTimeMs = timeMs
        tracking = true
        armedDirection = HandleSwipeDirection.NONE
    }

    fun onPointerDown() {
        onCancel()
    }

    fun onMove(
        rawX: Float,
        rawY: Float,
        canSwipeUp: Boolean,
        canSwipeDown: Boolean
    ): HandleDragUpdate {
        if (!tracking) {
            return HandleDragUpdate(
                rawDyPx = 0f,
                armedDirection = HandleSwipeDirection.NONE,
                newlyArmed = false
            )
        }
        val dx = rawX - downX
        val dy = rawY - downY
        val absDx = abs(dx)
        val absDy = abs(dy)
        val previous = armedDirection

        val direction = when {
            dy < 0f && canSwipeUp -> HandleSwipeDirection.UP
            dy > 0f && canSwipeDown -> HandleSwipeDirection.DOWN
            else -> HandleSwipeDirection.NONE
        }
        val isVerticalDominant = absDy > 0f && absDy >= absDx * verticalDominanceRatio

        val nextArmed = when {
            direction == HandleSwipeDirection.NONE || !isVerticalDominant -> HandleSwipeDirection.NONE
            absDy >= triggerDistance -> direction
            previous == direction && absDy >= disarmDistance -> direction
            else -> HandleSwipeDirection.NONE
        }
        armedDirection = nextArmed
        return HandleDragUpdate(
            rawDyPx = dy,
            armedDirection = nextArmed,
            newlyArmed = nextArmed != HandleSwipeDirection.NONE && nextArmed != previous
        )
    }

    fun onUp(
        rawX: Float,
        rawY: Float,
        timeMs: Long,
        activeTaskId: Int,
        canSwipeUp: Boolean,
        canSwipeDown: Boolean
    ): HandleSwipeResult? {
        val wasTracking = tracking
        tracking = false
        armedDirection = HandleSwipeDirection.NONE
        if (!wasTracking || activeTaskId <= 0) {
            return null
        }
        val elapsedMs = timeMs - downTimeMs
        if (elapsedMs < 0L) {
            return null
        }
        val dx = rawX - downX
        val dy = rawY - downY
        val absDx = abs(dx)
        val absDy = abs(dy)

        if (absDy <= touchSlop || absDy < absDx * verticalDominanceRatio) {
            return null
        }
        val direction = when {
            dy < 0f && canSwipeUp -> HandleSwipeDirection.UP
            dy > 0f && canSwipeDown -> HandleSwipeDirection.DOWN
            else -> return null
        }
        val passedTrigger = absDy >= triggerDistance
        val passedQuickFlick = elapsedMs <= quickFlickMaxDurationMs && absDy >= quickFlickDistance
        if (!passedTrigger && !passedQuickFlick) {
            return null
        }
        return HandleSwipeResult(
            taskId = activeTaskId,
            direction = direction,
            elapsedMs = elapsedMs,
            dyPx = dy.roundToInt()
        )
    }

    fun onCancel() {
        tracking = false
        armedDirection = HandleSwipeDirection.NONE
    }

    companion object {
        const val DEFAULT_QUICK_FLICK_MAX_DURATION_MS = 180L
        const val DEFAULT_VERTICAL_DOMINANCE_RATIO = 1.25f
        private const val DISARM_HYSTERESIS_RATIO = 0.7f
    }
}
