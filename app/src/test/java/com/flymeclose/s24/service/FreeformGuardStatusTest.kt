package com.flymeclose.s24.service

import androidx.core.content.ContextCompat
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.overlay.MaskPauseReason
import com.flymeclose.s24.shizuku.ServiceConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformGuardStatusTest {

    @Test
    fun resumesOnScreenOnOnlyWhenKeyguardIsUnlocked() {
        assertFalse(FreeformGuardService.shouldResumeOnScreenOn(isKeyguardLocked = true))
        assertTrue(FreeformGuardService.shouldResumeOnScreenOn(isKeyguardLocked = false))
    }

    @Test
    fun registersScreenReceiverAsExportedSoSystemUiUserPresentIsDelivered() {
        assertEquals(ContextCompat.RECEIVER_EXPORTED, FreeformGuardService.SCREEN_RECEIVER_FLAGS)
    }

    @Test
    fun resolvesSummaryStateAcrossScreenConnectionAndPauseStates() {
        val idleInfo = FreeformWindowInfo(hasFreeform = false)
        val activeInfo = FreeformWindowInfo(
            hasFreeform = true,
            taskId = 15,
            packageName = "com.tencent.mm",
            inScreenFreeformCount = 1
        )
        val multiInfo = activeInfo.copy(inScreenFreeformCount = 2)
        val imeInfo = activeInfo.copy(imeVisible = true)
        val restrictedInfo = activeInfo.copy(
            overlayForceHidden = true,
            overlayHiddenByPackage = "com.android.settings"
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.ScreenPaused,
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = true
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.ShizukuNotRunning,
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.SHIZUKU_NOT_RUNNING,
                info = idleInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.Disconnected,
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.DISCONNECTED,
                info = idleInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.MultiFreeform(2),
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = multiInfo,
                pauseReason = MaskPauseReason.MULTI_FREEFORM,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.Whitelisted("com.tencent.mm"),
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.WHITELISTED,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.SystemOverlayHidden("com.android.settings"),
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = restrictedInfo,
                pauseReason = MaskPauseReason.SYSTEM_OVERLAY_HIDDEN,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.EdgeDocked("com.tencent.mm"),
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.EDGE_DOCKED,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.ImeAvoiding("com.tencent.mm"),
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = imeInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.Active("com.tencent.mm"),
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.GuardSummaryState.Idle,
            FreeformGuardService.resolveGuardSummaryState(
                connectionState = ServiceConnectionState.CONNECTED,
                info = idleInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            )
        )

        assertEquals(
            FreeformGuardService.DisconnectedMaskState.BINDING,
            FreeformGuardService.resolveDisconnectedMaskState(ServiceConnectionState.BINDING)
        )
        assertEquals(
            FreeformGuardService.DisconnectedMaskState.PERMISSION_REQUIRED,
            FreeformGuardService.resolveDisconnectedMaskState(ServiceConnectionState.PERMISSION_REQUIRED)
        )
    }

    @Test
    fun evaluatesAutoStartEligibilityAcrossPreferencesAndPermissions() {
        assertTrue(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = false,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = false,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = true,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = false,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = false
            )
        )
    }
}
