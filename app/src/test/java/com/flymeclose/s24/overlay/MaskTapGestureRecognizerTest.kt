package com.flymeclose.s24.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskTapGestureRecognizerTest {

    @Test
    fun acceptsCleanTapWithinSlopAndDuration() {
        val recognizer = MaskTapGestureRecognizer(touchSlopPx = 24f, maxTapDurationMs = 300L)
        recognizer.onDown(100f, 200f, 1000L)
        recognizer.onMove(112f, 209f) // dist = 15px <= 24px
        val result = recognizer.onUp(112f, 209f, 1145L, activeTaskId = 42)

        assertNotNull(result)
        assertEquals(42, result?.taskId)
        assertEquals(145L, result?.elapsedMs)
        assertEquals(15, result?.distancePx)
    }

    @Test
    fun rejectsLongPressAtOrAboveMaxDuration() {
        val recognizer = MaskTapGestureRecognizer(touchSlopPx = 24f, maxTapDurationMs = 300L)
        recognizer.onDown(100f, 200f, 1000L)
        assertNull(recognizer.onUp(100f, 200f, 1300L, activeTaskId = 42))
    }

    @Test
    fun rejectsDragEvenIfFingerReturnsNearOriginBeforeUp() {
        val recognizer = MaskTapGestureRecognizer(touchSlopPx = 24f, maxTapDurationMs = 300L)
        recognizer.onDown(100f, 200f, 1000L)
        recognizer.onMove(140f, 200f) // exceeds slop (40 > 24)
        recognizer.onMove(102f, 201f) // returns close to origin
        assertNull(recognizer.onUp(102f, 201f, 1120L, activeTaskId = 42))
    }

    @Test
    fun rejectsUpOutsideTouchSlopWithoutPriorMove() {
        val recognizer = MaskTapGestureRecognizer(touchSlopPx = 24f, maxTapDurationMs = 300L)
        recognizer.onDown(100f, 200f, 1000L)
        assertNull(recognizer.onUp(130f, 200f, 1080L, activeTaskId = 42))
    }

    @Test
    fun rejectsMultiTouchCancelAndInvalidTaskId() {
        val recognizer = MaskTapGestureRecognizer(touchSlopPx = 24f, maxTapDurationMs = 300L)

        recognizer.onDown(100f, 200f, 1000L)
        recognizer.onPointerDown()
        assertNull(recognizer.onUp(100f, 200f, 1050L, activeTaskId = 42))

        recognizer.onDown(100f, 200f, 2000L)
        recognizer.onCancel()
        assertNull(recognizer.onUp(100f, 200f, 2050L, activeTaskId = 42))

        recognizer.onDown(100f, 200f, 3000L)
        assertNull(recognizer.onUp(100f, 200f, 3050L, activeTaskId = -1))
    }

    @Test
    fun closeCooldownTrackerBlocksSameTaskUntilExpiryOrClear() {
        val tracker = CloseCooldownTracker(cooldownMs = 450L)
        tracker.markClosed(taskId = 77, nowMs = 1000L)

        assertTrue(tracker.isInCooldown(taskId = 77, nowMs = 1000L))
        assertTrue(tracker.isInCooldown(taskId = 77, nowMs = 1449L))
        assertFalse(tracker.isInCooldown(taskId = 88, nowMs = 1100L))
        assertFalse(tracker.isInCooldown(taskId = 77, nowMs = 1450L))

        tracker.markClosed(taskId = 77, nowMs = 2000L)
        assertTrue(tracker.isInCooldown(taskId = 77, nowMs = 2100L))
        tracker.clear(taskId = 88) // clearing unrelated task does not clear 77
        assertTrue(tracker.isInCooldown(taskId = 77, nowMs = 2100L))
        tracker.clear(taskId = 77)
        assertFalse(tracker.isInCooldown(taskId = 77, nowMs = 2100L))
    }

    @Test
    fun closeCooldownTrackerReportsRemainingMsAccurately() {
        val tracker = CloseCooldownTracker(cooldownMs = 450L)
        tracker.markClosed(taskId = 77, nowMs = 1000L)

        assertEquals(450L, tracker.remainingMs(taskId = 77, nowMs = 1000L))
        assertEquals(1L, tracker.remainingMs(taskId = 77, nowMs = 1449L))
        assertEquals(0L, tracker.remainingMs(taskId = 77, nowMs = 1450L))
        assertEquals(0L, tracker.remainingMs(taskId = 88, nowMs = 1100L))

        tracker.clear(taskId = 77)
        assertEquals(0L, tracker.remainingMs(taskId = 77, nowMs = 1100L))
    }

    @Test
    fun doubleTapGateRequiresSecondTapWithinTimeoutSlopAndSameTask() {
        val gate = DoubleTapGate(doubleTapSlopPx = 80f, doubleTapTimeoutMs = 350L)

        // Single-tap mode passes through immediately
        assertTrue(gate.onCleanTap(taskId = 10, x = 100f, y = 200f, nowMs = 1000L, requireDoubleTap = false))

        // First tap in double-tap mode only arms
        assertFalse(gate.onCleanTap(taskId = 10, x = 100f, y = 200f, nowMs = 2000L, requireDoubleTap = true))
        // Second tap within 350ms and 80px slop succeeds
        assertTrue(gate.onCleanTap(taskId = 10, x = 130f, y = 240f, nowMs = 2200L, requireDoubleTap = true))

        // After confirming, state is reset and needs 2 fresh taps
        assertFalse(gate.onCleanTap(taskId = 10, x = 100f, y = 200f, nowMs = 3000L, requireDoubleTap = true))
        // Timeout exceeded (>350ms) re-arms instead of confirming
        assertFalse(gate.onCleanTap(taskId = 10, x = 100f, y = 200f, nowMs = 3351L, requireDoubleTap = true))
        // Far distance (>80px) re-arms instead of confirming
        assertFalse(gate.onCleanTap(taskId = 10, x = 300f, y = 200f, nowMs = 3450L, requireDoubleTap = true))
        // Task switch re-arms instead of confirming
        assertFalse(gate.onCleanTap(taskId = 11, x = 300f, y = 200f, nowMs = 3500L, requireDoubleTap = true))
        // Valid 2nd tap on new task confirms
        assertTrue(gate.onCleanTap(taskId = 11, x = 305f, y = 205f, nowMs = 3650L, requireDoubleTap = true))

        // Explicit reset clears armed state
        assertFalse(gate.onCleanTap(taskId = 12, x = 100f, y = 200f, nowMs = 4000L, requireDoubleTap = true))
        gate.reset()
        assertFalse(gate.onCleanTap(taskId = 12, x = 100f, y = 200f, nowMs = 4100L, requireDoubleTap = true))
    }

    @Test
    fun postDismissShieldTrackerDefersSameTaskAndNoFreeformUntilExpiryOrNewTask() {
        val tracker = PostDismissShieldTracker(shieldDurationMs = 220L)
        assertFalse(tracker.isShielding(nowMs = 1000L))
        assertFalse(tracker.shouldDeferUpdate(infoHasFreeform = false, infoTaskId = -1, nowMs = 1000L))

        tracker.arm(taskId = 55, nowMs = 1000L)
        assertTrue(tracker.isShieldingTask(55))
        assertFalse(tracker.isShieldingTask(66))
        assertTrue(tracker.isShielding(nowMs = 1000L))
        assertEquals(220L, tracker.remainingMs(nowMs = 1000L))
        assertEquals(1L, tracker.remainingMs(nowMs = 1219L))

        // While active, defer empty state and same-task updates
        assertTrue(tracker.shouldDeferUpdate(infoHasFreeform = false, infoTaskId = -1, nowMs = 1100L))
        assertTrue(tracker.shouldDeferUpdate(infoHasFreeform = true, infoTaskId = 55, nowMs = 1100L))
        // Different active freeform task breaks through immediately
        assertFalse(tracker.shouldDeferUpdate(infoHasFreeform = true, infoTaskId = 66, nowMs = 1100L))

        // Targeted clear ignores unrelated taskId and clears matching taskId
        tracker.clear(taskId = 66)
        assertTrue(tracker.isShielding(nowMs = 1100L))
        tracker.clear(taskId = 55)
        assertFalse(tracker.isShielding(nowMs = 1100L))
        assertFalse(tracker.isShieldingTask(55))

        // Expiry auto-clears
        tracker.arm(taskId = 77, nowMs = 2000L)
        assertTrue(tracker.isShielding(nowMs = 2219L))
        assertFalse(tracker.shouldDeferUpdate(infoHasFreeform = false, infoTaskId = -1, nowMs = 2220L))
        assertEquals(0L, tracker.remainingMs(nowMs = 2220L))
        assertFalse(tracker.isShieldingTask(77))

        // Wildcard clear resets any armed shield
        tracker.arm(taskId = 88, nowMs = 3000L)
        assertTrue(tracker.isShielding(nowMs = 3050L))
        tracker.clear()
        assertFalse(tracker.isShielding(nowMs = 3050L))
    }
}
