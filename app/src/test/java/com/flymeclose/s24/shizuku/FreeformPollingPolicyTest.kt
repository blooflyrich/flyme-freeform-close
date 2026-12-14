package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformPollingPolicyTest {

    @Test
    fun selectsExpectedAdaptivePollIntervalsAcrossStates() {
        // Idle with ITaskStackListener registered -> polling suspended (0ms)
        assertEquals(
            0L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = false,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 0L
            )
        )

        // Idle fallback without listener -> 1500ms
        assertEquals(
            1500L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = false,
                listenerRegistered = false,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 0L
            )
        )

        // Active in-screen freeform right after change -> 300ms
        assertEquals(
            300L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 500L
            )
        )

        // Active in-screen freeform stationary >= 3000ms -> 800ms backoff
        assertEquals(
            800L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 3000L
            )
        )

        // Edge-docked freeform (idle) -> 1300ms regardless of stationary duration
        assertEquals(
            1300L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = true,
                unchangedDurationMs = 0L,
                edgeDockWakeActive = false
            )
        )

        // Edge-docked wake burst window after TaskStackListener event -> 65ms
        assertEquals(
            65L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = true,
                unchangedDurationMs = 5000L,
                edgeDockWakeActive = true
            )
        )

        // Normal in-screen freeform ignores stale edgeDockWakeActive flag
        assertEquals(
            300L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 100L,
                edgeDockWakeActive = true
            )
        )

        // IME visible initial active period -> 85ms
        assertEquals(
            85L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 500L
            )
        )

        // IME visible stationary typing >= 3000ms -> 220ms backoff
        assertEquals(
            220L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 10000L
            )
        )
    }

    @Test
    fun triggersEdgeDockWakeOnlyOnDockedTaskInteraction() {
        // Unfocused edge-docked task should ignore unrelated TaskStackListener events and resume
        assertFalse(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = false,
                currentFocused = false,
                geometryChanged = false,
                reason = "TaskStackListener(tx=12)"
            )
        )
        assertFalse(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = false,
                currentFocused = false,
                geometryChanged = false,
                reason = "resume"
            )
        )

        // Initial transition into edge-dock or leaving edge-dock must not arm wake burst
        assertFalse(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = false,
                isEdgeDocked = true,
                previousFocused = false,
                currentFocused = true,
                geometryChanged = false,
                reason = "TaskStackListener(tx=12)"
            )
        )
        assertFalse(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = false,
                previousFocused = false,
                currentFocused = true,
                geometryChanged = true,
                reason = "TaskStackListener(tx=12)"
            )
        )

        // Periodic poll while already focused with unchanged geometry must not self-extend wake burst
        assertFalse(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = true,
                currentFocused = true,
                geometryChanged = false,
                reason = "poll"
            )
        )

        // Gaining focus arms wake burst regardless of trigger reason
        assertTrue(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = false,
                currentFocused = true,
                geometryChanged = false,
                reason = "TaskStackListener(tx=12)"
            )
        )
        assertTrue(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = false,
                currentFocused = true,
                geometryChanged = false,
                reason = "poll"
            )
        )

        // Already-focused edge-docked task receiving TaskStackListener arms wake burst
        assertTrue(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = true,
                currentFocused = true,
                geometryChanged = false,
                reason = "TaskStackListener(tx=12)"
            )
        )

        // Geometry change while edge-docked arms wake burst even if unfocused
        assertTrue(
            FreeformUserService.shouldTriggerEdgeDockWake(
                wasEdgeDocked = true,
                isEdgeDocked = true,
                previousFocused = false,
                currentFocused = false,
                geometryChanged = true,
                reason = "poll"
            )
        )
    }

    @Test
    fun advancesTimestampOnForceBroadcastToPreventStateFlowDeduplication() {
        assertEquals(
            1001L,
            FreeformUserService.nextSnapshotTimestampMs(
                nowMs = 1000L,
                previousTimestampMs = 1000L,
                forceBroadcast = true
            )
        )
        assertEquals(
            1001L,
            FreeformUserService.nextSnapshotTimestampMs(
                nowMs = 950L,
                previousTimestampMs = 1000L,
                forceBroadcast = true
            )
        )
        assertEquals(
            1050L,
            FreeformUserService.nextSnapshotTimestampMs(
                nowMs = 1050L,
                previousTimestampMs = 1000L,
                forceBroadcast = true
            )
        )
        assertEquals(
            950L,
            FreeformUserService.nextSnapshotTimestampMs(
                nowMs = 950L,
                previousTimestampMs = 1000L,
                forceBroadcast = false
            )
        )
    }
}
