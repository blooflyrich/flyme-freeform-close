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
}
