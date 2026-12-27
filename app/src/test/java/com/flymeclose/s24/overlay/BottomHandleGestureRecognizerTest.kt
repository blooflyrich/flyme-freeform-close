package com.flymeclose.s24.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomHandleGestureRecognizerTest {

    private fun createRecognizer(): BottomHandleGestureRecognizer {
        return BottomHandleGestureRecognizer(
            touchSlopPx = 24f,
            swipeTriggerDistancePx = 80f,
            quickFlickDistancePx = 50f,
            quickFlickMaxDurationMs = 180L,
            verticalDominanceRatio = 1.25f
        )
    }

    @Test
    fun detectsSwipeDownAndSwipeUpWithNewlyArmedEdgeTrigger() {
        val recognizer = createRecognizer()

        recognizer.onDown(500f, 1000f, 1000L)
        val initial = recognizer.onMove(505f, 1060f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.NONE, initial.armedDirection)
        assertFalse(initial.newlyArmed)

        val armed = recognizer.onMove(508f, 1085f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.DOWN, armed.armedDirection)
        assertTrue(armed.newlyArmed)

        val stayedArmed = recognizer.onMove(508f, 1110f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.DOWN, stayedArmed.armedDirection)
        assertFalse(stayedArmed.newlyArmed)

        val result = recognizer.onUp(
            rawX = 510f,
            rawY = 1120f,
            timeMs = 1320L,
            activeTaskId = 42,
            canSwipeUp = true,
            canSwipeDown = true
        )
        assertNotNull(result)
        assertEquals(42, result?.taskId)
        assertEquals(HandleSwipeDirection.DOWN, result?.direction)
        assertEquals(320L, result?.elapsedMs)
        assertEquals(120, result?.dyPx)

        // Swipe up
        recognizer.onDown(500f, 1000f, 2000L)
        val upArmed = recognizer.onMove(498f, 910f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.UP, upArmed.armedDirection)
        assertTrue(upArmed.newlyArmed)

        val upResult = recognizer.onUp(
            rawX = 496f,
            rawY = 900f,
            timeMs = 2250L,
            activeTaskId = 42,
            canSwipeUp = true,
            canSwipeDown = true
        )
        assertNotNull(upResult)
        assertEquals(HandleSwipeDirection.UP, upResult?.direction)
        assertEquals(-100, upResult?.dyPx)
    }

    @Test
    fun detectsQuickFlickBelowNormalTriggerButRejectsSlowShortDrag() {
        val recognizer = createRecognizer()

        // Fast flick: 60px in 120ms (>= 50px and <= 180ms)
        recognizer.onDown(500f, 1000f, 1000L)
        val flick = recognizer.onUp(500f, 1060f, 1120L, activeTaskId = 7, canSwipeUp = true, canSwipeDown = true)
        assertNotNull(flick)
        assertEquals(HandleSwipeDirection.DOWN, flick?.direction)

        // Slow short drag: 60px in 260ms (< 80px and > 180ms)
        recognizer.onDown(500f, 1000f, 2000L)
        assertNull(recognizer.onUp(500f, 1060f, 2260L, activeTaskId = 7, canSwipeUp = true, canSwipeDown = true))
    }

    @Test
    fun hysteresisDisarmsWhenUserSlidesBackBeforeRelease() {
        val recognizer = createRecognizer()
        recognizer.onDown(500f, 1000f, 1000L)

        // Arm at 90px (>= 80px)
        val armed = recognizer.onMove(500f, 1090f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.DOWN, armed.armedDirection)
        assertTrue(armed.newlyArmed)

        // Still armed at 60px (>= 80 * 0.7 = 56px)
        val stillArmed = recognizer.onMove(500f, 1060f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.DOWN, stillArmed.armedDirection)
        assertFalse(stillArmed.newlyArmed)

        // Disarms at 50px (< 56px)
        val disarmed = recognizer.onMove(500f, 1050f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.NONE, disarmed.armedDirection)
        assertFalse(disarmed.newlyArmed)

        assertNull(recognizer.onUp(500f, 1040f, 1400L, activeTaskId = 10, canSwipeUp = true, canSwipeDown = true))
    }

    @Test
    fun rejectsHorizontalSwipesAndDisabledDirections() {
        val recognizer = createRecognizer()

        // Horizontal-dominant swipe (dx = 120, dy = 90 -> 90 < 120 * 1.25)
        recognizer.onDown(500f, 1000f, 1000L)
        val hMove = recognizer.onMove(620f, 1090f, canSwipeUp = true, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.NONE, hMove.armedDirection)
        assertNull(recognizer.onUp(620f, 1090f, 1150L, activeTaskId = 11, canSwipeUp = true, canSwipeDown = true))

        // Disabled swipe-up direction
        recognizer.onDown(500f, 1000f, 2000L)
        val upDisabled = recognizer.onMove(500f, 880f, canSwipeUp = false, canSwipeDown = true)
        assertEquals(HandleSwipeDirection.NONE, upDisabled.armedDirection)
        assertNull(recognizer.onUp(500f, 880f, 2120L, activeTaskId = 11, canSwipeUp = false, canSwipeDown = true))

        // Disabled swipe-down direction
        recognizer.onDown(500f, 1000f, 3000L)
        val downDisabled = recognizer.onMove(500f, 1120f, canSwipeUp = true, canSwipeDown = false)
        assertEquals(HandleSwipeDirection.NONE, downDisabled.armedDirection)
        assertNull(recognizer.onUp(500f, 1120f, 3120L, activeTaskId = 11, canSwipeUp = true, canSwipeDown = false))
    }

    @Test
    fun rejectsMultiTouchCancelAndInvalidTaskId() {
        val recognizer = createRecognizer()

        recognizer.onDown(500f, 1000f, 1000L)
        recognizer.onPointerDown()
        assertNull(recognizer.onUp(500f, 1150f, 1150L, activeTaskId = 12, canSwipeUp = true, canSwipeDown = true))

        recognizer.onDown(500f, 1000f, 2000L)
        recognizer.onCancel()
        assertNull(recognizer.onUp(500f, 850f, 2150L, activeTaskId = 12, canSwipeUp = true, canSwipeDown = true))

        recognizer.onDown(500f, 1000f, 3000L)
        assertNull(recognizer.onUp(500f, 1150f, 3150L, activeTaskId = -1, canSwipeUp = true, canSwipeDown = true))
    }
}
