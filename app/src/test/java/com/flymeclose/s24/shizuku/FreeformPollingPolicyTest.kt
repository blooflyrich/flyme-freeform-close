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

        // Interaction wake burst speeds up normal in-screen freeform polling to 140ms
        assertEquals(
            140L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 5000L,
                interactionWakeActive = true
            )
        )

        // Higher-priority states supersede interactionWakeActive
        assertEquals(
            0L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = false,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = false,
                unchangedDurationMs = 0L,
                interactionWakeActive = true
            )
        )
        assertEquals(
            75L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 100L,
                interactionWakeActive = true
            )
        )
        assertEquals(
            1300L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = false,
                isEdgeDocked = true,
                unchangedDurationMs = 0L,
                edgeDockWakeActive = false,
                interactionWakeActive = true
            )
        )

        // IME visible 3-tier backoff: 0..11_999ms -> 75ms, 12_000..29_999ms -> 120ms, >=30_000ms -> 220ms
        assertEquals(
            75L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 500L
            )
        )
        assertEquals(
            75L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 11_999L
            )
        )
        assertEquals(
            120L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 12_000L
            )
        )
        assertEquals(
            120L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 29_999L
            )
        )
        assertEquals(
            220L,
            FreeformUserService.computeNextPollIntervalMs(
                hasFreeform = true,
                listenerRegistered = true,
                imeVisible = true,
                isEdgeDocked = false,
                unchangedDurationMs = 30_000L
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

    @Test
    fun defersOverlayRestrictionProbeOffMountCriticalPathAndRecoversSamePackageTransitions() {
        assertEquals(
            FreeformUserService.RestrictionProbeAction.DEFER_ASYNC,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = false,
                wasEdgeDocked = false,
                bgKeyChanged = true,
                reason = "TaskStackListener(tx=12)",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 0L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.DEFER_ASYNC,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = true,
                bgKeyChanged = false,
                reason = "poll",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 0L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.DEFER_ASYNC,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "resume",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 0L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.DEFER_ASYNC,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = true,
                reason = "poll",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 0L
            )
        )
        // Same-package TaskStackListener events must schedule async recheck even inside 400ms
        assertEquals(
            FreeformUserService.RestrictionProbeAction.DEFER_ASYNC,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "TaskStackListener(tx=18)",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 50_000_000L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.PROBE_NOW,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "postMountOverlayCheck",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 220_000_000L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.PROBE_NOW,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "queryCurrentState",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 10_000_000L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.SKIP,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "poll",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 2_000_000_000L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.SKIP,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "poll",
                currentlyRestricted = true,
                elapsedSinceLastProbeNs = 1_499_999_999L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.PROBE_NOW,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "poll",
                currentlyRestricted = true,
                elapsedSinceLastProbeNs = 1_500_000_000L
            )
        )
        assertEquals(
            FreeformUserService.RestrictionProbeAction.SKIP,
            FreeformUserService.resolveRestrictionProbeAction(
                wasActive = true,
                wasEdgeDocked = false,
                bgKeyChanged = false,
                reason = "postMountImeCheck",
                currentlyRestricted = false,
                elapsedSinceLastProbeNs = 65_000_000L
            )
        )
        listOf(
            "ime_dismissed",
            "postImeDismissSettleFast",
            "postImeDismissBounds"
        ).forEach { imeReason ->
            assertEquals(
                "IME transition reason $imeReason should skip heavy overlay restriction dump",
                FreeformUserService.RestrictionProbeAction.SKIP,
                FreeformUserService.resolveRestrictionProbeAction(
                    wasActive = true,
                    wasEdgeDocked = false,
                    bgKeyChanged = false,
                    reason = imeReason,
                    currentlyRestricted = false,
                    elapsedSinceLastProbeNs = 2_000_000_000L
                )
            )
        }
    }

    @Test
    fun usesFastImeProbeOnlyOnInitialMountOrResume() {
        assertTrue(
            FreeformUserService.shouldUseFastImeProbeOnMount(
                wasActive = false,
                wasEdgeDocked = false,
                reason = "TaskStackListener(tx=10)"
            )
        )
        assertTrue(
            FreeformUserService.shouldUseFastImeProbeOnMount(
                wasActive = true,
                wasEdgeDocked = true,
                reason = "poll"
            )
        )
        assertTrue(
            FreeformUserService.shouldUseFastImeProbeOnMount(
                wasActive = true,
                wasEdgeDocked = false,
                reason = "resume"
            )
        )
        assertFalse(
            FreeformUserService.shouldUseFastImeProbeOnMount(
                wasActive = true,
                wasEdgeDocked = false,
                reason = "poll"
            )
        )
        assertFalse(
            FreeformUserService.shouldUseFastImeProbeOnMount(
                wasActive = false,
                wasEdgeDocked = false,
                reason = "postMountImeCheck"
            )
        )
        assertFalse(
            FreeformUserService.shouldUseFastImeProbeOnMount(
                wasActive = false,
                wasEdgeDocked = false,
                reason = "queryCurrentState"
            )
        )
    }

    @Test
    fun allowsZombieImeDumpFallbackOnlyWhenImeActiveSameTaskOrRecent() {
        assertTrue(
            FreeformUserService.shouldAllowZombieImeDumpFallback(
                dismissedTaskId = 100,
                wasImeVisible = true,
                lastImeSeenTaskId = -1,
                elapsedSinceLastImeVisibleNs = Long.MAX_VALUE
            )
        )
        assertTrue(
            FreeformUserService.shouldAllowZombieImeDumpFallback(
                dismissedTaskId = 100,
                wasImeVisible = false,
                lastImeSeenTaskId = 100,
                elapsedSinceLastImeVisibleNs = 30_000_000_000L
            )
        )
        assertTrue(
            FreeformUserService.shouldAllowZombieImeDumpFallback(
                dismissedTaskId = 200,
                wasImeVisible = false,
                lastImeSeenTaskId = 100,
                elapsedSinceLastImeVisibleNs = FreeformUserService.RECENT_IME_DISMISS_WINDOW_NS
            )
        )
        assertFalse(
            FreeformUserService.shouldAllowZombieImeDumpFallback(
                dismissedTaskId = 200,
                wasImeVisible = false,
                lastImeSeenTaskId = 100,
                elapsedSinceLastImeVisibleNs = FreeformUserService.RECENT_IME_DISMISS_WINDOW_NS + 1L
            )
        )
        assertFalse(
            FreeformUserService.shouldAllowZombieImeDumpFallback(
                dismissedTaskId = 200,
                wasImeVisible = false,
                lastImeSeenTaskId = 100,
                elapsedSinceLastImeVisibleNs = -1L
            )
        )
        assertFalse(
            FreeformUserService.shouldAllowZombieImeDumpFallback(
                dismissedTaskId = -1,
                wasImeVisible = false,
                lastImeSeenTaskId = -1,
                elapsedSinceLastImeVisibleNs = Long.MAX_VALUE
            )
        )
    }

    @Test
    fun capsConsecutiveStaticInteractionWakeBurstsUntilQuietReset() {
        assertTrue(
            FreeformUserService.shouldArmInteractionWake(
                consecutiveStaticBursts = 0,
                elapsedSinceLastHintNs = Long.MAX_VALUE
            )
        )
        assertTrue(
            FreeformUserService.shouldArmInteractionWake(
                consecutiveStaticBursts = FreeformUserService.INTERACTION_MAX_STATIC_BURSTS - 1,
                elapsedSinceLastHintNs = 1_000_000_000L
            )
        )
        assertFalse(
            FreeformUserService.shouldArmInteractionWake(
                consecutiveStaticBursts = FreeformUserService.INTERACTION_MAX_STATIC_BURSTS,
                elapsedSinceLastHintNs = FreeformUserService.INTERACTION_STATIC_STREAK_RESET_NS - 1L
            )
        )
        assertTrue(
            FreeformUserService.shouldArmInteractionWake(
                consecutiveStaticBursts = FreeformUserService.INTERACTION_MAX_STATIC_BURSTS,
                elapsedSinceLastHintNs = FreeformUserService.INTERACTION_STATIC_STREAK_RESET_NS
            )
        )
    }
}
